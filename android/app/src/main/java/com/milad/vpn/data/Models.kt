package com.milad.vpn.data

import org.json.JSONObject

data class Announcement(
    val id: Long,
    val title: String,
    val body: String,
    val kind: String,
    val createdAt: Long,
) {
    companion object {
        fun from(j: JSONObject) = Announcement(
            id = j.getLong("id"),
            title = j.optString("title").take(100),
            body = j.optString("body").take(4000),
            kind = j.optString("kind", "info").takeIf { it in setOf("info", "update", "offer", "urgent") } ?: "info",
            createdAt = j.optLong("created_at"),
        )
    }
}

data class SubscriptionUsage(
    val totalBytes: Long,
    val usedBytes: Long,
    val remainingBytes: Long?,
    val unlimited: Boolean,
) {
    // Compatibility aliases for older UI/API call sites. These are internal
    // model values only; remaining volume/days are not rendered to users.
    val isActive: Boolean get() = unlimited || totalBytes <= 0L || usedBytes < totalBytes
    val expiryDate: Long? get() = null
    val daysLeft: Int? get() = null
}

data class VolumeUsage(
    val known: Boolean,
    val totalBytes: Long?,
    val usedBytes: Long?,
    val remainingBytes: Long?,
    val unlimited: Boolean,
    val source: String = "panel",
) {
    fun toJson(): JSONObject = JSONObject()
        .put("known", known)
        .put("total_bytes", totalBytes ?: JSONObject.NULL)
        .put("used_bytes", usedBytes ?: JSONObject.NULL)
        .put("remaining_bytes", remainingBytes ?: JSONObject.NULL)
        .put("unlimited", unlimited)
        .put("source", source)

    companion object {
        fun from(j: JSONObject) = VolumeUsage(
            known = j.optBoolean("known", false),
            totalBytes = if (j.isNull("total_bytes")) null else j.optLong("total_bytes"),
            usedBytes = if (j.isNull("used_bytes")) null else j.optLong("used_bytes"),
            remainingBytes = if (j.isNull("remaining_bytes")) null else j.optLong("remaining_bytes"),
            unlimited = j.optBoolean("unlimited", false),
            source = j.optString("source", "panel"),
        )
    }
}

data class Account(
    val username: String,
    val status: String,            // ACTIVE | BLOCKED | EXPIRED | QUOTA_EXCEEDED
    val statusMessage: String,
    val quotaBytes: Long,
    val unlimited: Boolean,
    val usedBytes: Long,
    val uploadBytes: Long,
    val downloadBytes: Long,
    val remainingBytes: Long?,
    val expiresAt: Long?,
    val daysLeft: Int?,
    val usageSyncedAt: Long?,
    /** false when traffic isn't measured (manual / subscription configs) -> UI shows «حجم نامشخص», connect stays enabled */
    val usageKnown: Boolean = true,
    /** Backend-computed, display-only upstream Subscription-Userinfo; only sent when usage_known is false. */
    val subscriptionUserinfo: SubscriptionUserinfo? = null,
    val subscriptionUsage: SubscriptionUsage? = null,
    /** Backend account classification; unknown keeps compatibility with older servers. */
    val accountType: String = "unknown",
    val volumeUsage: VolumeUsage? = null,
) {
    val isActive get() = status == "ACTIVE"
    val totalBytes: Long get() = quotaBytes
    val expiryDate: Long? get() = expiresAt

    fun toJson(): JSONObject = JSONObject()
        .put("username", username)
        .put("status", status)
        .put("status_message", statusMessage)
        .put("quota_bytes", quotaBytes)
        .put("unlimited", unlimited)
        .put("used_bytes", usedBytes)
        .put("upload_bytes", uploadBytes)
        .put("download_bytes", downloadBytes)
        .put("remaining_bytes", remainingBytes ?: JSONObject.NULL)
        .put("expires_at", expiresAt ?: JSONObject.NULL)
        .put("days_left", daysLeft ?: JSONObject.NULL)
        .put("usage_synced_at", usageSyncedAt ?: JSONObject.NULL)
        .put("usage_known", usageKnown)
        .put("subscription_userinfo", subscriptionUserinfo?.toJson() ?: JSONObject.NULL)
        .put("subscription_usage", subscriptionUsage?.let {
            JSONObject().put("total_bytes", it.totalBytes).put("used_bytes", it.usedBytes)
                .put("remaining_bytes", it.remainingBytes ?: JSONObject.NULL).put("unlimited", it.unlimited)
        } ?: JSONObject.NULL)
        .put("account_type", accountType)
        .put("volume_usage", volumeUsage?.toJson() ?: JSONObject.NULL)

    companion object {
        fun from(j: JSONObject) = Account(
            username = j.getString("username"),
            status = j.getString("status"),
            statusMessage = j.optString("status_message"),
            quotaBytes = j.optLong("quota_bytes"),
            unlimited = j.optBoolean("unlimited"),
            usedBytes = j.optLong("used_bytes"),
            uploadBytes = j.optLong("upload_bytes"),
            downloadBytes = j.optLong("download_bytes"),
            remainingBytes = if (j.isNull("remaining_bytes")) null else j.getLong("remaining_bytes"),
            expiresAt = if (j.isNull("expires_at")) null else j.getLong("expires_at"),
            daysLeft = if (j.isNull("days_left")) null else j.getInt("days_left"),
            usageSyncedAt = if (j.isNull("usage_synced_at")) null else j.getLong("usage_synced_at"),
            usageKnown = j.optBoolean("usage_known", true),
            subscriptionUserinfo = j.optJSONObject("subscription_userinfo")?.let(SubscriptionUserinfo::from),
            subscriptionUsage = j.optJSONObject("subscription_usage")?.let { u ->
                SubscriptionUsage(
                    totalBytes = u.optLong("total_bytes"),
                    usedBytes = u.optLong("used_bytes"),
                    remainingBytes = if (u.isNull("remaining_bytes")) null else u.getLong("remaining_bytes"),
                    unlimited = u.optBoolean("unlimited"),
                )
            },
            accountType = j.optString("account_type", "unknown").takeIf { it == "free" || it == "paid" } ?: "unknown",
            volumeUsage = j.optJSONObject("volume_usage")?.let(VolumeUsage::from),
        )
    }
}

/** account.subscription_userinfo: values computed by the backend from the stored Subscription-Userinfo header. */
data class SubscriptionUserinfo(
    val usedBytes: Long,
    val totalBytes: Long,
    val unlimited: Boolean,
    val remainingBytes: Long?,
    val expireAt: Long?,
    val daysLeft: Int?,
    val updatedAt: Long?,
) {
    val expiryDate: Long? get() = expireAt
    val isActive: Boolean get() = daysLeft?.let { it > 0 } ?: true

    fun toJson(): JSONObject = JSONObject()
        .put("used_bytes", usedBytes)
        .put("total_bytes", totalBytes)
        .put("unlimited", unlimited)
        .put("remaining_bytes", remainingBytes ?: JSONObject.NULL)
        .put("expire_at", expireAt ?: JSONObject.NULL)
        .put("days_left", daysLeft ?: JSONObject.NULL)
        .put("updated_at", updatedAt ?: JSONObject.NULL)

    companion object {
        fun from(j: JSONObject) = SubscriptionUserinfo(
            usedBytes = j.optLong("used_bytes"),
            totalBytes = j.optLong("total_bytes"),
            unlimited = j.optBoolean("unlimited"),
            remainingBytes = if (j.isNull("remaining_bytes")) null else j.getLong("remaining_bytes"),
            expireAt = if (j.isNull("expire_at")) null else j.getLong("expire_at"),
            daysLeft = if (j.isNull("days_left")) null else j.getInt("days_left"),
            updatedAt = if (j.isNull("updated_at")) null else j.getLong("updated_at"),
        )
    }
}

/** A server config delivered by the backend. [outbound] is a ready Xray outbound JSON (tag "proxy"). */
data class VpnConfig(
    val id: Long,
    val name: String,
    val country: String,
    val protocol: String,
    val priority: Int,
    val outbound: String,
    /** Server load percent (0-100) from the panel monitoring feed; null when unknown. */
    val loadPercent: Double? = null,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("country", country)
        .put("protocol", protocol).put("priority", priority).put("outbound", JSONObject(outbound)).put("load_percent", loadPercent ?: JSONObject.NULL)

    companion object {
        fun from(j: JSONObject) = VpnConfig(
            id = j.optLong("id"),
            name = j.optString("name"),
            country = j.optString("country"),
            protocol = j.optString("protocol"),
            priority = j.optInt("priority"),
            outbound = j.getJSONObject("outbound").toString(),
            loadPercent = if (j.isNull("load_percent")) null else j.optDouble("load_percent").takeIf { it.isFinite() }?.coerceIn(0.0, 100.0),
        )
    }
}

data class SubscriptionItemUsage(
    val id: Long,
    val name: String,
    val uploadBytes: Long?,
    val downloadBytes: Long?,
    val totalBytes: Long?,
    val expireAt: Long?,
    val updatedAt: Long?,
) {
    val usedBytes: Long?
        get() {
            val upload = uploadBytes ?: return null
            val download = downloadBytes ?: return null
            return upload + download
        }

    val remainingBytes: Long?
        get() {
            val total = totalBytes ?: return null
            val used = usedBytes ?: return null
            return (total - used).coerceAtLeast(0L)
        }

    val expiryDate: Long? get() = expireAt
    val daysLeft: Int?
        get() = expireAt?.let { expiry ->
            val remainingMs = expiry - System.currentTimeMillis()
            if (remainingMs <= 0L) 0 else ((remainingMs + 86_399_999L) / 86_400_000L).toInt()
        }
    val isActive: Boolean get() = daysLeft?.let { it > 0 } ?: true

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("name", name)
        .put("upload_bytes", uploadBytes ?: JSONObject.NULL)
        .put("download_bytes", downloadBytes ?: JSONObject.NULL)
        .put("total_bytes", totalBytes ?: JSONObject.NULL)
        .put("expire_at", expireAt ?: JSONObject.NULL)
        .put("updated_at", updatedAt ?: JSONObject.NULL)

    companion object {
        fun from(j: JSONObject) = SubscriptionItemUsage(
            id = j.optLong("id"),
            name = j.optString("name"),
            uploadBytes = if (j.isNull("upload_bytes")) null else j.getLong("upload_bytes"),
            downloadBytes = if (j.isNull("download_bytes")) null else j.getLong("download_bytes"),
            totalBytes = if (j.isNull("total_bytes")) null else j.getLong("total_bytes"),
            expireAt = if (j.isNull("expire_at")) null else j.getLong("expire_at"),
            updatedAt = if (j.isNull("updated_at")) null else j.getLong("updated_at"),
        )
    }
}

data class ConfigBundle(
    val configs: List<VpnConfig>,
    val version: String,
    val syncAfterSeconds: Int,
    val subscriptionUsage: List<SubscriptionItemUsage> = emptyList(),
    val supportTelegram: String = "@rahmani208",
)
/** Server-side error with a machine readable [code] (e.g. QUOTA_EXCEEDED, NO_CONFIG, UNAUTHORIZED). */
class ApiException(val httpStatus: Int, val code: String, override val message: String, val account: Account? = null) : Exception(message)

data class AppUpdateArtifact(
    val url: String = "",
    val sha256: String = "",
    val sizeBytes: Long = 0,
) {
    val isUsable: Boolean get() = url.startsWith("https://", ignoreCase = true) &&
        url.substringBefore('?').endsWith(".apk", ignoreCase = true)
    companion object {
        fun from(j: JSONObject?) = AppUpdateArtifact(
            url = j?.optString("url").orEmpty().trim(),
            sha256 = j?.optString("sha256").orEmpty().trim().lowercase(),
            sizeBytes = (j?.optLong("size_bytes") ?: 0L).coerceAtLeast(0L),
        )
    }
}

data class AppVersionInfo(
    val latestVersion: String,
    val latestVersionCode: Int,
    val channelUrl: String,
    val mandatory: Boolean = false,
    val universal: AppUpdateArtifact = AppUpdateArtifact(),
    val lite: AppUpdateArtifact = AppUpdateArtifact(),
    val notes: String = "",
) {
    fun isNewerThan(installedVersionCode: Int): Boolean =
        latestVersionCode > installedVersionCode

    /** arm64 phones get the smaller Lite APK; every other ABI gets Universal. */
    fun artifactFor(supportedAbis: List<String>): Pair<String, AppUpdateArtifact>? = when {
        "arm64-v8a" in supportedAbis && lite.isUsable -> "lite" to lite
        universal.isUsable -> "universal" to universal
        "arm64-v8a" in supportedAbis && lite.isUsable -> "lite" to lite
        else -> null
    }

    companion object {
        fun from(j: JSONObject) = AppVersionInfo(
            latestVersion = j.optString("latest_version").trim(),
            latestVersionCode = j.optInt("latest_version_code"),
            channelUrl = j.optString("channel_url", "https://t.me/xnet3")
                .takeIf { it.startsWith("https://", ignoreCase = true) } ?: "https://t.me/xnet3",
            mandatory = j.optBoolean("mandatory"),
            universal = AppUpdateArtifact.from(j.optJSONObject("universal")),
            lite = AppUpdateArtifact.from(j.optJSONObject("lite")),
            notes = j.optString("notes").trim().take(1000),
        )
    }
}
