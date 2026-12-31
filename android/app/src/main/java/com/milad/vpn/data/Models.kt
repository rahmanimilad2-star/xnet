package com.milad.vpn.data

import org.json.JSONObject
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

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

data class PurchasePlan(
    val id: String, val titleFa: String, val quotaGb: Int?,
    val durationDays: Int, val unlimited: Boolean, val priceToman: Long?,
    val durationMonths: Double? = if (durationDays % 30 == 0) durationDays / 30.0 else null,
    val active: Boolean = true, val sortOrder: Int = 0,
) {
    val name: String get() = titleFa
    val isActive: Boolean get() = active
    companion object {
        fun from(j: JSONObject) = PurchasePlan(
            id = j.getString("id"),
            titleFa = j.optString("name").ifBlank { j.optString("title_fa") },
            quotaGb = if (j.isNull("quota_gb")) null else j.optInt("quota_gb"),
            durationDays = j.optInt("duration_days"), unlimited = j.optBoolean("unlimited"),
            priceToman = if (j.isNull("price_toman")) null else j.optLong("price_toman"),
            durationMonths = if (j.isNull("duration_months")) null else j.optDouble("duration_months").takeIf { it > 0 },
            active = if (j.has("active")) j.optBoolean("active", true) else j.optBoolean("enabled", true),
            sortOrder = j.optInt("sort_order"),
        )
    }
}

data class CustomDurationPricing(
    val durationDays: Int,
    val multiplierPercent: Int,
    val durationMonths: Double? = if (durationDays % 30 == 0) durationDays / 30.0 else null,
    val active: Boolean = true,
    val sortOrder: Int = 0,
) {
    val isActive: Boolean get() = active

    companion object {
        fun from(j: JSONObject) = CustomDurationPricing(
            durationDays = j.optInt("duration_days"),
            multiplierPercent = j.optInt("multiplier_percent", 100),
            durationMonths = if (j.isNull("duration_months")) null else j.optDouble("duration_months").takeIf { it > 0 },
            active = j.optBoolean("active", true),
            sortOrder = j.optInt("sort_order"),
        )
    }
}

data class PaymentInfo(
    val method: String, val cardNumber: String, val cardHolder: String,
    val supportTelegram: String, val configured: Boolean, val instructionsFa: String,
) {
    companion object {
        fun from(j: JSONObject) = PaymentInfo(
            method = j.optString("method", "card_to_card"),
            cardNumber = j.optString("card_number"), cardHolder = j.optString("card_holder"),
            supportTelegram = j.optString("support_telegram", "@rahmani208"),
            configured = j.optBoolean("configured"), instructionsFa = j.optString("instructions_fa"),
        )
    }
}

data class PlansResponse(
    val pricePerGbToman: Long,
    val plans: List<PurchasePlan>,
    val payment: PaymentInfo,
    val customDurations: List<CustomDurationPricing> = PurchaseMath.DEFAULT_DURATIONS,
    val customMinGb: Int = PurchaseMath.MIN_GB,
    val customMaxGb: Int = PurchaseMath.MAX_GB,
    val customStepGb: Int = PurchaseMath.STEP_GB,
) {
    companion object {
        fun from(j: JSONObject): PlansResponse {
            val arr = j.optJSONArray("plans")
            val plans = if (arr == null) emptyList() else (0 until arr.length())
                .mapNotNull { runCatching { PurchasePlan.from(arr.getJSONObject(it)) }.getOrNull() }
                .filter { it.active && (it.priceToman ?: 0) > 0 && it.durationDays > 0 }
                .sortedWith(compareBy<PurchasePlan> { it.sortOrder }.thenBy { it.id })
            val custom = j.optJSONObject("custom_plan") ?: JSONObject()
            val durationArr = custom.optJSONArray("durations")
            val durations = if (durationArr == null) {
                val days = custom.optJSONArray("durations_days")
                if (days == null) PurchaseMath.DEFAULT_DURATIONS else (0 until days.length()).mapNotNull { i ->
                    days.optInt(i).takeIf { it > 0 }?.let { CustomDurationPricing(it, it * 100 / 30, sortOrder = i * 10) }
                }
            } else {
                (0 until durationArr.length()).mapNotNull {
                    runCatching { CustomDurationPricing.from(durationArr.getJSONObject(it)) }.getOrNull()
                }.filter { it.active && it.durationDays > 0 && it.multiplierPercent > 0 }
                    .sortedWith(compareBy<CustomDurationPricing> { it.sortOrder }.thenBy { it.durationDays })
            }
            return PlansResponse(
                pricePerGbToman = j.optLong("price_per_gb_toman", 15000),
                plans = plans,
                payment = PaymentInfo.from(j.optJSONObject("payment") ?: JSONObject()),
                customDurations = durations.ifEmpty { PurchaseMath.DEFAULT_DURATIONS },
                customMinGb = custom.optInt("min_gb", PurchaseMath.MIN_GB).coerceAtLeast(1),
                customMaxGb = custom.optInt("max_gb", PurchaseMath.MAX_GB).coerceAtLeast(1),
                customStepGb = custom.optInt("step_gb", PurchaseMath.STEP_GB).coerceAtLeast(1),
            )
        }
    }
}

data class PurchaseOrder(
    val id: Long,
    val code: String,
    val username: String,
    val plan: PurchasePlan,
    val amountToman: Long,
    val status: String,
    val createdAt: Long,
    val reused: Boolean = false,
) {
    companion object {
        fun from(j: JSONObject): PurchaseOrder {
            val planJson = j.optJSONObject("plan") ?: JSONObject()
            val plan = runCatching { PurchasePlan.from(planJson) }.getOrElse {
                PurchasePlan(
                    id = planJson.optString("id", "custom"),
                    titleFa = planJson.optString("name", "اشتراک XNET"),
                    quotaGb = if (planJson.isNull("quota_gb")) null else planJson.optInt("quota_gb"),
                    durationDays = planJson.optInt("duration_days"),
                    unlimited = planJson.optBoolean("unlimited"),
                    priceToman = j.optLong("amount_toman"),
                )
            }
            return PurchaseOrder(
                id = j.optLong("id"),
                code = j.optString("code").trim().uppercase(),
                username = j.optString("username").trim(),
                plan = plan,
                amountToman = j.optLong("amount_toman", plan.priceToman ?: 0L),
                status = j.optString("status", "pending_receipt"),
                createdAt = j.optLong("created_at"),
                reused = j.optBoolean("reused"),
            )
        }
    }
}

/** Exact receipt identification text shared with Telegram support. */
fun receiptSupportText(order: PurchaseOrder, english: Boolean = false): String = if (english) {
    """
    Hello, I paid for my XNET subscription and will send the receipt.
    Order code: ${order.code}
    Username: ${order.username}
    Plan: ${order.plan.name}
    Amount: ${order.amountToman} Toman
    """.trimIndent()
} else {
    """
    سلام، پرداخت اشتراک XNET را انجام دادم و رسید را ارسال می‌کنم.
    کد سفارش: ${order.code}
    نام کاربری: ${order.username}
    پلن: ${order.plan.name}
    مبلغ: ${order.amountToman} تومان
    """.trimIndent()
}

fun telegramSupportUrl(handle: String, order: PurchaseOrder?, english: Boolean = false): String {
    val safeHandle = handle.trim().removePrefix("@")
    if (order == null || order.code.isBlank()) return "https://t.me/$safeHandle"
    val text = URLEncoder.encode(receiptSupportText(order, english), StandardCharsets.UTF_8.name())
        .replace("+", "%20")
    return "https://t.me/$safeHandle?text=$text"
}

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

/** Pure purchase math shared by UI and unit tests (backend validates again). */
object PurchaseMath {
    const val MIN_GB = 5
    const val MAX_GB = 200
    const val STEP_GB = 5
    val DEFAULT_DURATIONS = listOf(
        CustomDurationPricing(30, 100, sortOrder = 10),
        CustomDurationPricing(60, 200, sortOrder = 20),
        CustomDurationPricing(90, 300, sortOrder = 30),
    )
    val DURATIONS = DEFAULT_DURATIONS.map { it.durationDays }
    fun normalizeVolume(gb: Int): Int = ((gb.coerceIn(MIN_GB, MAX_GB) + STEP_GB / 2) / STEP_GB * STEP_GB).coerceIn(MIN_GB, MAX_GB)
    fun priceToman(gb: Int, pricePerGb: Long): Long = normalizeVolume(gb).toLong() * pricePerGb.coerceAtLeast(0)
    fun customPriceToman(gb: Int, pricePerGb: Long, multiplierPercent: Int): Long =
        (priceToman(gb, pricePerGb) * multiplierPercent.coerceAtLeast(0) + 50) / 100
    fun isValid(gb: Int, durationDays: Int): Boolean =
        gb in MIN_GB..MAX_GB && gb % STEP_GB == 0 && durationDays in DURATIONS
    fun isValid(gb: Int, pricing: CustomDurationPricing?): Boolean =
        pricing != null && pricing.active && gb in MIN_GB..MAX_GB && gb % STEP_GB == 0 &&
            pricing.durationDays > 0 && pricing.multiplierPercent > 0
}
