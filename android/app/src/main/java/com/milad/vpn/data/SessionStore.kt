package com.milad.vpn.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray
import org.json.JSONObject
import com.milad.vpn.data.Account

/**
 * Encrypted on-device storage (AES-256, key in Android Keystore).
 * Stores the session token and (for the in-app Subscription Details view) the user's own login
 * password, both encrypted with AES-256 (Android Keystore); wiped on sign-out. Configs are cached encrypted so a
 * reconnect works even if the backend is briefly unreachable.
 */
class SessionStore(context: Context) {
    private val prefs: SharedPreferences = EncryptedSharedPreferences.create(
        context,
        "secure_session",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )

    /** Explicit local-only mode. No server authentication is implied by this flag. */
    var offlineMode: Boolean
        get() = prefs.getBoolean("offline_mode", false)
        set(v) = prefs.edit().putBoolean("offline_mode", v).apply()

    /** Offline continuation is offered only for a previously cached, apparently usable account/config set. */
    fun canContinueOffline(nowSeconds: Long = System.currentTimeMillis() / 1000L): Boolean {
        val account = loadAccount() ?: return false
        val bundle = loadConfigs() ?: return false
        if (bundle.configs.isEmpty() || account.status != "ACTIVE") return false
        if (account.expiresAt != null && account.expiresAt <= nowSeconds) return false
        if (account.usageKnown && !account.unlimited && account.remainingBytes != null && account.remainingBytes <= 0L) return false
        return true
    }

    var token: String?
        get() = prefs.getString("token", null)
        set(v) = prefs.edit().putString("token", v).apply()

    var username: String?
        get() = prefs.getString("username", null)
        set(v) = prefs.edit().putString("username", v).apply()

    /** Login password, encrypted at rest; shown only on demand in Account (hidden by default). */
    var password: String?
        get() = prefs.getString("password", null)
        set(v) = prefs.edit().putString("password", v).apply()

    /** -1 = Auto (lowest real latency + failover); otherwise that location only */
    var selectedConfigId: Long
        get() = prefs.getLong("selected_config", -1L)
        set(v) = prefs.edit().putLong("selected_config", v).apply()

    /** Last known account snapshot, encrypted with the rest of the local session. */
    fun saveAccount(account: Account) {
        prefs.edit().putString("account", account.toJson().toString()).apply()
    }

    fun loadAccount(): Account? = prefs.getString("account", null)?.let {
        runCatching { Account.from(JSONObject(it)) }.getOrNull()
    }

    fun saveConfigs(b: ConfigBundle) {
        val arr = JSONArray().apply { b.configs.forEach { put(it.toJson()) } }
        val usage = JSONArray().apply { b.subscriptionUsage.forEach { put(it.toJson()) } }
        prefs.edit().putString(
            "configs",
            JSONObject()
                .put("version", b.version)
                .put("sync", b.syncAfterSeconds)
                .put("list", arr)
                .put("subscription_usage", usage)
                .put("support_telegram", b.supportTelegram)
                .toString(),
        ).apply()
    }

    fun loadConfigs(): ConfigBundle? = prefs.getString("configs", null)?.let {
        runCatching {
            val j = JSONObject(it)
            val arr = j.getJSONArray("list")
            val usage = j.optJSONArray("subscription_usage")
            ConfigBundle(
                configs = (0 until arr.length()).map { i -> VpnConfig.from(arr.getJSONObject(i)) },
                version = j.optString("version"),
                syncAfterSeconds = j.optInt("sync", 300),
                subscriptionUsage = if (usage == null) emptyList() else
                    (0 until usage.length()).map { i -> SubscriptionItemUsage.from(usage.getJSONObject(i)) },
                supportTelegram = j.optString("support_telegram", "@Xnetservice2"),
            )
        }.getOrNull()
    }

    /** Token of a sign-out that couldn't reach the server yet (offline); retried later. */
    var pendingRelease: String?
        get() = prefs.getString("pending_release", null)
        set(v) = prefs.edit().putString("pending_release", v).apply()

    fun clear() = prefs.edit().clear().apply()
}
