package com.milad.vpn.data

import org.json.JSONArray
import org.json.JSONObject

data class SubscriptionUsage(
    val totalBytes: Long,
    val usedBytes: Long,
    val remainingBytes: Long?,
    val unlimited: Boolean,
)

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
    /** Stable backend user id used to bind an encrypted display snapshot to its owner. */
    val id: Long? = null,
) {
    val isActive get() = status == "ACTIVE"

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
            id = if (j.isNull("id") || !j.has("id")) null else j.optLong("id"),
            subscriptionUsage = j.optJSONObject("subscription_usage")?.let {
                SubscriptionUsage(
                    totalBytes = it.optLong("total"), usedBytes = it.optLong("used"),
                    remainingBytes = if (it.isNull("remaining")) null else it.optLong("remaining"),
                    unlimited = it.optBoolean("unlimited"),
                )
            },
        )
    }
}

/** Display-only last-known account/subscription values; never an authorization input. */
data class SubscriptionSnapshot(
    val account: Account,
    val subscriptions: List<SubscriptionItemUsage>,
    val fetchedAtMillis: Long,
) {
    val ownerId: Long? get() = account.id
    fun belongsTo(username: String, userId: Long? = null): Boolean =
        account.username == username && (userId == null || ownerId == userId)

    fun freshness(nowMillis: Long, backendOnline: Boolean?, maxAgeMillis: Long = 60 * 60 * 1000L): SnapshotFreshness {
        val age = nowMillis - fetchedAtMillis
        return if (backendOnline == true && age >= 0L && age <= maxAgeMillis) SnapshotFreshness.FRESH else SnapshotFreshness.STALE
    }

    fun toJson(): JSONObject = JSONObject()
        .put("fetched_at", fetchedAtMillis)
        .put("account", account.toSnapshotJson())
        .put("subscriptions", JSONArray().apply { subscriptions.forEach { put(it.toSnapshotJson()) } })

    companion object {
        fun from(j: JSONObject): SubscriptionSnapshot {
            val items = j.optJSONArray("subscriptions") ?: JSONArray()
            return SubscriptionSnapshot(
                account = Account.from(j.getJSONObject("account")),
                subscriptions = (0 until items.length()).map { SubscriptionItemUsage.from(items.getJSONObject(it)) },
                fetchedAtMillis = j.getLong("fetched_at"),
            )
        }
    }
}

enum class SnapshotFreshness { FRESH, STALE }

private fun Account.toSnapshotJson() = JSONObject()
    .put("id", id ?: JSONObject.NULL)
    .put("username", username).put("status", status).put("status_message", statusMessage)
    .put("quota_bytes", quotaBytes).put("unlimited", unlimited).put("used_bytes", usedBytes)
    .put("upload_bytes", uploadBytes).put("download_bytes", downloadBytes)
    .put("remaining_bytes", remainingBytes ?: JSONObject.NULL).put("expires_at", expiresAt ?: JSONObject.NULL)
    .put("days_left", daysLeft ?: JSONObject.NULL).put("usage_synced_at", usageSyncedAt ?: JSONObject.NULL)
    .put("usage_known", usageKnown)
    .put("subscription_userinfo", subscriptionUserinfo?.toSnapshotJson() ?: JSONObject.NULL)
    .put("subscription_usage", subscriptionUsage?.let {
        JSONObject().put("total", it.totalBytes).put("used", it.usedBytes)
            .put("remaining", it.remainingBytes ?: JSONObject.NULL).put("unlimited", it.unlimited)
    } ?: JSONObject.NULL)

private fun SubscriptionUserinfo.toSnapshotJson() = JSONObject()
    .put("used_bytes", usedBytes).put("total_bytes", totalBytes).put("unlimited", unlimited)
    .put("remaining_bytes", remainingBytes ?: JSONObject.NULL).put("expire_at", expireAt ?: JSONObject.NULL)
    .put("days_left", daysLeft ?: JSONObject.NULL).put("updated_at", updatedAt ?: JSONObject.NULL)

private fun SubscriptionItemUsage.toSnapshotJson() = JSONObject()
    .put("id", id).put("name", name)
    .put("upload_bytes", uploadBytes ?: JSONObject.NULL).put("download_bytes", downloadBytes ?: JSONObject.NULL)
    .put("total_bytes", totalBytes ?: JSONObject.NULL).put("expire_at", expireAt ?: JSONObject.NULL)
    .put("updated_at", updatedAt ?: JSONObject.NULL)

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
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("country", country)
        .put("protocol", protocol).put("priority", priority).put("outbound", JSONObject(outbound))

    companion object {
        fun from(j: JSONObject) = VpnConfig(
            id = j.getLong("id"),
            name = j.optString("name"),
            country = j.optString("country"),
            protocol = j.optString("protocol"),
            priority = j.optInt("priority"),
            outbound = j.getJSONObject("outbound").toString(),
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

    companion object {
        fun from(j: JSONObject) = SubscriptionItemUsage(
            id = j.getLong("id"),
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
    val supportTelegram: String = "@Xnetservice2",
)
/** Server-side error with a machine readable [code] (e.g. QUOTA_EXCEEDED, NO_CONFIG, UNAUTHORIZED). */
class ApiException(val httpStatus: Int, val code: String, override val message: String, val account: Account? = null) : Exception(message)
