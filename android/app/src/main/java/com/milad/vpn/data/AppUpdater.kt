package com.milad.vpn.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile

class AppUpdateException(val code: String, message: String) : Exception(message)

/**
 * In-app self-update (the APK itself, not VPN configs).
 *
 * Flow: panel metadata -> choose Lite/Universal by ABI -> HTTPS download with
 * progress -> size + optional SHA-256 -> archive package/version/signature/ABI
 * verification -> Android package installer. Android still asks the user to
 * confirm installation; no silent install is attempted.
 */
object AppUpdater {
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.MINUTES)
        .retryOnConnectionFailure(true)
        .build()

    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            context.packageManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings(context: Context): Boolean = runCatching {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    suspend fun downloadAndVerify(
        context: Context,
        info: AppVersionInfo,
        installedVersionCode: Int,
        onProgress: (downloaded: Long, total: Long) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val (variant, artifact) = info.artifactFor(Build.SUPPORTED_ABIS.toList())
            ?: throw AppUpdateException(
                "NO_APK_URL",
                "لینک مستقیم دانلود این نسخه هنوز در پنل تنظیم نشده است.",
            )
        if (!artifact.isUsable) {
            throw AppUpdateException("BAD_APK_URL", "لینک دانلود بروزرسانی معتبر نیست.")
        }

        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        // Keep only the newest candidate; old partials must not be installed.
        dir.listFiles()?.forEach { it.delete() }
        val safeVersion = info.latestVersion.replace(Regex("[^0-9A-Za-z._-]"), "_")
            .ifBlank { info.latestVersionCode.toString() }
        val target = File(dir, "XNET-$variant-$safeVersion.apk")
        val partial = File(dir, target.name + ".part")

        val request = Request.Builder()
            .url(artifact.url)
            .header("Accept", "application/vnd.android.package-archive")
            .header("User-Agent", "XNET-Android-Updater")
            .build()
        val call = http.newCall(request)
        val job = currentCoroutineContext()[kotlinx.coroutines.Job]
        val cancellation = job?.invokeOnCompletion { cause ->
            if (cause is CancellationException) call.cancel()
        }
        try {
            val response = try {
                call.execute()
            } catch (e: IOException) {
                if (job?.isCancelled == true) throw CancellationException("cancelled")
                throw AppUpdateException(
                    "NETWORK",
                    "دانلود بروزرسانی انجام نشد. اینترنت را بررسی و دوباره تلاش کنید.",
                )
            }
            response.use {
                if (!it.isSuccessful) {
                    throw AppUpdateException(
                        "HTTP_${it.code}",
                        "سرور دانلود بروزرسانی پاسخ ${it.code} داد. دوباره تلاش کنید.",
                    )
                }
                val finalUrl = it.request.url
                if (!finalUrl.isHttps) {
                    throw AppUpdateException("INSECURE_REDIRECT", "دانلود بروزرسانی به لینک ناامن هدایت شد و متوقف شد.")
                }
                val body = it.body ?: throw AppUpdateException("EMPTY", "فایل بروزرسانی خالی است.")
                val total = when {
                    artifact.sizeBytes > 0 -> artifact.sizeBytes
                    body.contentLength() > 0 -> body.contentLength()
                    else -> 0L
                }
                if (total > 300L * 1024 * 1024) {
                    throw AppUpdateException("TOO_LARGE", "حجم فایل بروزرسانی غیرعادی است و دانلود متوقف شد.")
                }
                var downloaded = 0L
                body.byteStream().use { input ->
                    partial.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            downloaded += read
                            if (downloaded > 300L * 1024 * 1024) {
                                throw AppUpdateException("TOO_LARGE", "حجم فایل بروزرسانی غیرعادی است و دانلود متوقف شد.")
                            }
                            output.write(buffer, 0, read)
                            onProgress(downloaded, total)
                        }
                    }
                }
                if (downloaded <= 0L) throw AppUpdateException("EMPTY", "فایل بروزرسانی خالی است.")
                if (artifact.sizeBytes > 0 && downloaded != artifact.sizeBytes) {
                    throw AppUpdateException("SIZE_MISMATCH", "حجم فایل دانلودشده با نسخه رسمی یکی نیست.")
                }
            }
        } catch (e: CancellationException) {
            partial.delete()
            throw e
        } catch (e: Exception) {
            partial.delete()
            throw e
        } finally {
            cancellation?.dispose()
        }

        if (artifact.sha256.isNotBlank()) {
            val actual = sha256(partial)
            if (!actual.equals(artifact.sha256, ignoreCase = true)) {
                partial.delete()
                throw AppUpdateException("SHA_MISMATCH", "بررسی امنیتی فایل بروزرسانی ناموفق بود.")
            }
        }
        if (!partial.renameTo(target)) {
            partial.copyTo(target, overwrite = true)
            partial.delete()
        }
        try {
            verifyArchive(context, target, info, installedVersionCode)
        } catch (e: Exception) {
            target.delete()
            throw e
        }
        target
    }

    fun launchInstaller(context: Context, apk: File): Boolean {
        if (!apk.isFile) return false
        return runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apk,
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun verifyArchive(
        context: Context,
        apk: File,
        info: AppVersionInfo,
        installedVersionCode: Int,
    ) {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
        }
        val archive: PackageInfo = pm.getPackageArchiveInfo(apk.absolutePath, flags)
            ?: throw AppUpdateException("BAD_APK", "فایل دانلودشده APK معتبر XNET نیست.")
        if (archive.packageName != context.packageName) {
            throw AppUpdateException("PACKAGE_MISMATCH", "فایل دانلودشده متعلق به XNET نیست.")
        }
        val archiveCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            archive.longVersionCode
        } else {
            @Suppress("DEPRECATION") archive.versionCode.toLong()
        }
        if (archiveCode != info.latestVersionCode.toLong() || archiveCode <= installedVersionCode) {
            throw AppUpdateException("VERSION_MISMATCH", "نسخه فایل دانلودشده با نسخه اعلام‌شده یکی نیست.")
        }
        val installed = pm.getPackageInfo(context.packageName, flags)
        if (signingDigests(installed) != signingDigests(archive) || signingDigests(archive).isEmpty()) {
            throw AppUpdateException("SIGNATURE_MISMATCH", "امضای فایل بروزرسانی با اپ نصب‌شده یکی نیست.")
        }
        // If native libraries are bundled, at least one must match this phone.
        val nativeAbis = runCatching {
            ZipFile(apk).use { zip ->
                zip.entries().asSequence()
                    .map { it.name }
                    .filter { it.startsWith("lib/") && it.endsWith(".so") }
                    .mapNotNull { it.split('/').getOrNull(1) }
                    .toSet()
            }
        }.getOrDefault(emptySet())
        if (nativeAbis.isNotEmpty() && nativeAbis.intersect(Build.SUPPORTED_ABIS.toSet()).isEmpty()) {
            throw AppUpdateException("ABI_MISMATCH", "این فایل با پردازنده گوشی شما سازگار نیست.")
        }
    }

    private fun signingDigests(info: PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners?.toList().orEmpty()
        } else {
            @Suppress("DEPRECATION") info.signatures?.toList().orEmpty()
        }
        return signatures.map { signature ->
            MessageDigest.getInstance("SHA-256").digest(signature.toByteArray())
                .joinToString("") { "%02x".format(it) }
        }.toSet()
    }
}
