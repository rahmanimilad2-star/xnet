package com.milad.vpn.data

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

/** Refreshes encrypted server/account cache every 30 minutes, even when UI/VPN are closed. */
class CacheRefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        Repository.init(applicationContext)
        var retry = false
        if (!Repository.session.guestMode && !Repository.session.offlineMode && Repository.session.token != null) {
            try {
                runCatching { Repository.api.refreshSubscription() }
                val (account, bundle) = Repository.api.configs()
                Repository.session.saveConfigs(bundle, account.username)
                Repository.session.saveAccount(account)
                Repository.publishAccount(account)
            } catch (e: ApiException) {
                if (e.code == "NETWORK" || e.code.startsWith("HTTP_5")) retry = true
            } catch (_: Exception) { retry = true }
        }
        for (subscription in Repository.session.loadManualSubscriptions()) {
            try {
                val parsed = ShareLinkParser.parseMany(fetch(subscription.url))
                if (parsed.isNotEmpty()) Repository.session.replaceManualSubscription(subscription.url, parsed)
                else retry = true
            } catch (_: Exception) { retry = true }
        }
        return if (retry) Result.retry() else Result.success()
    }

    private fun fetch(address: String): String {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 15_000
        connection.setRequestProperty("User-Agent", "XNET/4.3.1")
        return try {
            require(connection.responseCode in 200..299)
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally { connection.disconnect() }
    }

    companion object {
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<CacheRefreshWorker>(30, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "xnet-cache-refresh-30m", ExistingPeriodicWorkPolicy.KEEP, request,
            )
        }
    }
}
