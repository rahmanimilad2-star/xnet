package com.milad.vpn.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray
import org.json.JSONObject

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

    // A swipe-hide is a temporary UI choice, never a persisted deletion.
    @Volatile private var hiddenConfigIdsInMemory: Set<Long> = emptySet()

    init {
        // Remove the old persisted hide-list once so older builds cannot keep locations hidden forever.
        prefs.edit().remove("hidden_config_ids").apply()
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

    fun saveConfigs(b: ConfigBundle) {
        val arr = JSONArray().apply { b.configs.forEach { put(it.toJson()) } }
        prefs.edit().putString("configs", JSONObject().put("version", b.version).put("source_version", b.sourceVersion).put("sync", b.syncAfterSeconds).put("list", arr).toString()).apply()
    }

    fun loadConfigs(): ConfigBundle? = prefs.getString("configs", null)?.let {
        runCatching {
            val j = JSONObject(it)
            val arr = j.getJSONArray("list")
            ConfigBundle(
                configs = (0 until arr.length()).map { i -> VpnConfig.from(arr.getJSONObject(i)) },
                version = j.optString("version"),
                syncAfterSeconds = j.optInt("sync", 300),
                sourceVersion = j.optString("source_version", j.optString("version")),
            )
        }.getOrNull()
    }

    /** Temporarily hide IDs in memory only. App restart/update or manual subscription refresh restores them. */
    var hiddenConfigIds: Set<Long>
        get() = hiddenConfigIdsInMemory
        set(value) {
            hiddenConfigIdsInMemory = value.filter { it > 0L }.toSet()
        }

    fun clearHiddenConfigIds() {
        hiddenConfigIdsInMemory = emptySet()
    }

    fun visibleBundle(bundle: ConfigBundle): ConfigBundle = bundle.filteredForDevice(hiddenConfigIds)

    fun loadVisibleConfigs(): List<VpnConfig> = visibleBundle(loadConfigs() ?: ConfigBundle(
        configs = emptyList(),
        version = "",
        syncAfterSeconds = 300,
    )).configs

    /** Cache announcement content and per-user read flags in encrypted preferences. */
    fun saveAnnouncements(bundle: AnnouncementBundle) {
        val arr = JSONArray().apply {
            bundle.announcements.forEach { a ->
                put(JSONObject()
                    .put("id", a.id)
                    .put("title", a.title)
                    .put("body", a.body)
                    .put("created_at", a.createdAt)
                    .put("is_read", a.isRead))
            }
        }
        prefs.edit().putString("announcements", JSONObject()
            .put("list", arr)
            .put("unread_count", bundle.unreadCount)
            .toString()).apply()
    }

    fun loadAnnouncements(): AnnouncementBundle? = prefs.getString("announcements", null)?.let { raw ->
        runCatching {
            val j = JSONObject(raw)
            val arr = j.optJSONArray("list") ?: JSONArray()
            val list = (0 until arr.length()).map { i -> Announcement.from(arr.getJSONObject(i)) }
            val unread = j.optInt("unread_count", list.count { !it.isRead })
            AnnouncementBundle(list, unread)
        }.getOrNull()
    }

    /** Token of a sign-out that couldn't reach the server yet (offline); retried later. */
    var pendingRelease: String?
        get() = prefs.getString("pending_release", null)
        set(v) = prefs.edit().putString("pending_release", v).apply()

    fun clear() = prefs.edit().clear().apply()
}
