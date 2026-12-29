package com.milad.vpn.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray
import org.json.JSONObject
import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import com.milad.vpn.data.Account

/** A locally imported subscription URL and the config IDs currently owned by it. */
data class ManualSubscription(
    val url: String,
    val configIds: List<Long>,
    val updatedAt: Long,
)

/**
 * Merge a freshly parsed provider subscription without losing stable config IDs.
 * Matching is based on the Xray outbound: metadata is refreshed while an existing ID
 * remains stable, and configs no longer present are removed only when owned exclusively
 * by the subscription being refreshed.
 */
internal fun mergeManualSubscriptionConfigs(
    current: List<VpnConfig>,
    previousSubscriptionIds: Set<Long>,
    otherSubscriptionIds: Set<Long>,
    incoming: List<VpnConfig>,
): Pair<List<VpnConfig>, List<VpnConfig>> {
    require(incoming.isNotEmpty()) { "اشتراک یا فهرست کانفیگ‌ها خالی است." }
    val retained = current.filterNot {
        it.id in previousSubscriptionIds && it.id !in otherSubscriptionIds
    }.toMutableList()
    val currentByOutbound = current.associateBy { it.outbound }
    val stored = incoming.map { fresh ->
        val existing = currentByOutbound[fresh.outbound]
        val replacement = fresh.copy(id = existing?.id ?: fresh.id)
        val retainedIndex = retained.indexOfFirst { it.outbound == fresh.outbound }
        if (retainedIndex >= 0) retained[retainedIndex] = replacement
        else retained.add(replacement)
        replacement
    }.distinctBy { it.outbound }
    return retained to stored
}

/**
 * Merge account-delivered configs with device-local imports.
 * Account configs win when the same outbound exists in both sources, so a link
 * imported in Guest mode cannot appear a second time after account sign-in.
 */
/** Canonicalize JSON so semantically identical Xray outbounds match even if key order/spacing differs. */
private fun canonicalJsonValue(value: Any?): String = when (value) {
    null, JSONObject.NULL -> "null"
    is JSONObject -> {
        val keys = value.keys().asSequence().toList().sorted()
        keys.joinToString(prefix = "{", postfix = "}") { key ->
            JSONObject.quote(key) + ":" + canonicalJsonValue(value.opt(key))
        }
    }
    is JSONArray -> (0 until value.length()).joinToString(prefix = "[", postfix = "]") { index ->
        canonicalJsonValue(value.opt(index))
    }
    is String -> JSONObject.quote(value)
    is Number, is Boolean -> value.toString()
    else -> JSONObject.quote(value.toString())
}

private fun canonicalOutbound(outbound: String): String =
    runCatching { canonicalJsonValue(JSONObject(outbound)) }.getOrElse { outbound.trim() }

internal fun mergeServerAndManualConfigs(
    serverConfigs: List<VpnConfig>,
    manualConfigs: List<VpnConfig>,
): List<VpnConfig> {
    val seen = HashSet<String>()
    return (serverConfigs + manualConfigs).filter { config ->
        val canonical = canonicalOutbound(config.outbound)
        val key = canonical.ifBlank { "id:${config.id}" }
        seen.add(key)
    }
}

/**
 * Account cache keys are stable across case variants but never reveal usernames in preference names.
 * Legacy global snapshots are migrated only when their stored owner matches the cached account.
 */
internal fun accountCachePreferenceKey(namespace: String, username: String): String {
    val normalized = username.trim().lowercase(Locale.ROOT)
    require(namespace.isNotBlank() && normalized.isNotBlank()) { "Cache namespace and username must not be blank." }
    val digest = MessageDigest.getInstance("SHA-256")
        .digest(normalized.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    return "${namespace}_account_${digest}"
}

/**
 * Encrypted on-device storage (AES-256, key in Android Keystore).
 * Stores the session token and (for the in-app Subscription Details view) the user's own login
 * password, both encrypted with AES-256 (Android Keystore); wiped on sign-out. Configs are cached encrypted so a
 * reconnect works even if the backend is briefly unreachable.
 */
internal fun sanitizeDiagnostic(event: String): String =
    event.replace(Regex("[A-Za-z0-9_-]{24,}"), "[redacted]").take(160)

internal fun shouldReplaceCachedConfigs(existing: List<VpnConfig>, incoming: List<VpnConfig>, allowEmpty: Boolean = false): Boolean =
    incoming.isNotEmpty() || existing.isEmpty() || allowEmpty

class SessionStore(context: Context) {
    private val prefs: SharedPreferences = EncryptedSharedPreferences.create(
        context,
        "secure_session",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )

    init {
        migrateLegacyAccountCache()
    }

    /**
     * Older builds stored account/config data globally. Migrate only the account snapshot
     * and verifier whose owner can be checked. Legacy configs and selection have no owner
     * marker, so they remain untouched and are never assigned to an account by inference.
     */
    private fun migrateLegacyAccountCache() {
        val legacyUsername = prefs.getString("username", null)?.trim().orEmpty()
        if (legacyUsername.isBlank()) return
        val legacyAccountRaw = prefs.getString("account", null) ?: return
        val legacyAccount = runCatching { Account.from(JSONObject(legacyAccountRaw)) }.getOrNull() ?: return
        if (!legacyAccount.username.equals(legacyUsername, ignoreCase = true)) return

        val accountKey = accountCachePreferenceKey("account", legacyUsername)
        val editor = prefs.edit()
        if (!prefs.contains(accountKey)) editor.putString(accountKey, legacyAccountRaw)

        // The old global config bundle and selected ID have no owner field. A login could
        // update the account snapshot before the next config refresh, leaving another
        // account's configs in that global key. Keep those legacy values untouched rather
        // than guessing which account owns them.
        // Preserve the previous build's offline verifier under the same verified account owner.
        val legacyCredentialOwner = prefs.getString("offline_username", null)?.trim().orEmpty()
        if (legacyCredentialOwner.isNotBlank() &&
            legacyCredentialOwner.equals(legacyUsername, ignoreCase = true)) {
            listOf("offline_salt", "offline_hash").forEach { field ->
                val scopedKey = accountCachePreferenceKey(field, legacyUsername)
                val value = prefs.getString(field, null)
                if (value != null && !prefs.contains(scopedKey)) editor.putString(scopedKey, value)
            }
        }
        editor.apply()
    }

    private fun loadAccountFor(owner: String): Account? =
        prefs.getString(accountCachePreferenceKey("account", owner), null)?.let {
            runCatching { Account.from(JSONObject(it)) }.getOrNull()
                ?.takeIf { account -> account.username.equals(owner.trim(), ignoreCase = true) }
        }

    private fun loadServerBundleFor(owner: String): ConfigBundle? {
        val raw = prefs.getString(accountCachePreferenceKey("configs", owner), null) ?: return null
        return runCatching {
            val j = JSONObject(raw)
            val storedOwner = j.optString("owner", owner)
            require(storedOwner.equals(owner.trim(), ignoreCase = true)) { "Cached config owner mismatch." }
            val arr = j.getJSONArray("list")
            val usage = j.optJSONArray("subscription_usage")
            ConfigBundle(
                configs = (0 until arr.length()).map { i -> VpnConfig.from(arr.getJSONObject(i)) },
                version = j.optString("version"),
                syncAfterSeconds = j.optInt("sync", 300),
                subscriptionUsage = if (usage == null) emptyList() else
                    (0 until usage.length()).map { i -> SubscriptionItemUsage.from(usage.getJSONObject(i)) },
                supportTelegram = j.optString("support_telegram", "@rahmani208"),
            )
        }.getOrNull()
    }

    /** Explicit local-only mode. No server authentication is implied by this flag. */
    var offlineMode: Boolean
        get() = prefs.getBoolean("offline_mode", false)
        set(v) = prefs.edit().putBoolean("offline_mode", v).apply()

    var guestMode: Boolean
        get() = prefs.getBoolean("guest_mode", false)
        set(v) = prefs.edit().putBoolean("guest_mode", v).apply()

    private fun derivePassword(password: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(password, salt, 160_000, 256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
        finally { spec.clearPassword() }
    }

    /** Store a salted verifier in a keyspace dedicated to this account. */
    fun saveOfflineCredential(username: String, password: String) {
        val owner = username.trim()
        require(owner.isNotBlank()) { "Username must not be blank." }
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = derivePassword(password.toCharArray(), salt)
        prefs.edit()
            .putString(accountCachePreferenceKey("offline_salt", owner), Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString(accountCachePreferenceKey("offline_hash", owner), Base64.encodeToString(hash, Base64.NO_WRAP))
            .apply()
    }

    /** Verify only when the server is unreachable; never use this to override a server rejection. */
    fun verifyOfflineCredential(username: String, password: String): Boolean {
        val requestedUsername = username.trim()
        if (requestedUsername.isBlank()) return false
        val account = loadAccountFor(requestedUsername) ?: return false
        val bundle = loadServerBundleFor(requestedUsername)
        val availableConfigs = mergeServerAndManualConfigs(bundle?.configs.orEmpty(), loadManualConfigs())
        if (availableConfigs.isEmpty() || account.status != "ACTIVE" ||
            !account.username.equals(requestedUsername, ignoreCase = true)) return false

        var saltText = prefs.getString(accountCachePreferenceKey("offline_salt", requestedUsername), null)
        var hashText = prefs.getString(accountCachePreferenceKey("offline_hash", requestedUsername), null)

        // One-time compatibility path for the previous global verifier, only for its recorded owner.
        val legacyOwner = prefs.getString("offline_username", null)?.trim().orEmpty()
        if ((saltText == null || hashText == null) &&
            legacyOwner.equals(requestedUsername, ignoreCase = true)) {
            saltText = prefs.getString("offline_salt", null)
            hashText = prefs.getString("offline_hash", null)
            if (saltText != null && hashText != null) {
                val editor = prefs.edit()
                    .putString(accountCachePreferenceKey("offline_salt", requestedUsername), saltText)
                    .putString(accountCachePreferenceKey("offline_hash", requestedUsername), hashText)
                editor.apply()
            }
        }

        if (saltText != null && hashText != null) {
            val salt = runCatching { Base64.decode(saltText, Base64.NO_WRAP) }.getOrNull() ?: return false
            val expected = runCatching { Base64.decode(hashText, Base64.NO_WRAP) }.getOrNull() ?: return false
            val actual = runCatching { derivePassword(password.toCharArray(), salt) }.getOrNull() ?: return false
            return MessageDigest.isEqual(expected, actual)
        }

        // Older installations may still have the encrypted password but no salted verifier.
        if (!this.username.equals(requestedUsername, ignoreCase = true)) return false
        val legacy = prefs.getString("password", null) ?: return false
        if (legacy != password) return false
        saveOfflineCredential(account.username, password)
        return true
    }

    private fun hasOfflineCredential(owner: String): Boolean {
        val normalized = owner.trim()
        if (normalized.isBlank()) return false
        val scopedSalt = prefs.getString(accountCachePreferenceKey("offline_salt", normalized), null)
        val scopedHash = prefs.getString(accountCachePreferenceKey("offline_hash", normalized), null)
        if (!scopedSalt.isNullOrBlank() && !scopedHash.isNullOrBlank()) return true
        val legacyOwner = prefs.getString("offline_username", null)?.trim().orEmpty()
        val legacyMatches = legacyOwner.equals(normalized, ignoreCase = true)
        val legacyVerifierValid = legacyMatches &&
            !prefs.getString("offline_salt", null).isNullOrBlank() &&
            !prefs.getString("offline_hash", null).isNullOrBlank()
        return legacyVerifierValid ||
            (this.username.equals(normalized, ignoreCase = true) && !prefs.getString("password", null).isNullOrBlank())
    }

    fun hasOfflineCredential(): Boolean =
        username?.trim()?.takeIf { it.isNotBlank() }?.let(::hasOfflineCredential) ?: false

    /** Offline continuation is offered only when this exact account has credentials and a usable cache. */
    fun canContinueOffline(nowSeconds: Long = System.currentTimeMillis() / 1000L): Boolean {
        val owner = username?.trim()?.takeIf { it.isNotBlank() } ?: return false
        return canContinueOfflineFor(owner, nowSeconds)
    }

    /** Validate a requested login identity without consulting whichever account was previously active. */
    fun canContinueOfflineFor(owner: String, nowSeconds: Long = System.currentTimeMillis() / 1000L): Boolean {
        if (!hasOfflineCredential(owner)) return false
        val account = loadAccountFor(owner) ?: return false
        val bundle = loadServerBundleFor(owner)
        val availableConfigs = mergeServerAndManualConfigs(bundle?.configs.orEmpty(), loadManualConfigs())
        if (availableConfigs.isEmpty() || account.status != "ACTIVE" ||
            !account.username.equals(owner.trim(), ignoreCase = true)) return false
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

    /** -1 = Auto (lowest real latency + failover); selection is isolated by account or Guest mode. */
    var selectedConfigId: Long
        get() {
            val key = if (guestMode) "selected_config_guest" else
                username?.trim()?.takeIf { it.isNotBlank() }?.let { accountCachePreferenceKey("selected_config", it) }
                    ?: "selected_config_guest"
            return prefs.getLong(key, -1L)
        }
        set(v) {
            val key = if (guestMode) "selected_config_guest" else
                username?.trim()?.takeIf { it.isNotBlank() }?.let { accountCachePreferenceKey("selected_config", it) }
                    ?: "selected_config_guest"
            prefs.edit().putLong(key, v).apply()
        }

    /** Read markers are local to this installation and never affect server publication. */
    fun isAnnouncementRead(id: Long): Boolean =
        prefs.getStringSet("announcement_read_ids", emptySet()).orEmpty().contains(id.toString())

    fun markAnnouncementRead(id: Long) {
        val ids = prefs.getStringSet("announcement_read_ids", emptySet()).orEmpty().toMutableSet()
        ids.add(id.toString())
        val bounded = ids.sortedByDescending { it.toLongOrNull() ?: 0L }.take(200).toSet()
        prefs.edit().putStringSet("announcement_read_ids", bounded).apply()
    }

    /** Last known account snapshot, encrypted and isolated by normalized account username. */
    fun saveAccount(account: Account) {
        val key = accountCachePreferenceKey("account", account.username)
        prefs.edit().putString(key, account.toJson().toString()).apply()
    }

    /** Guest mode has no central account snapshot; never expose the last signed-in account. */
    fun loadAccount(): Account? {
        if (guestMode) return null
        val owner = username?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return loadAccountFor(owner)
    }

    /** Cache only authenticated server bundles. Manual imports remain in their separate local store. */
    fun saveConfigs(b: ConfigBundle, accountUsername: String? = username, allowEmpty: Boolean = false): Boolean {
        if (guestMode) return false
        val owner = accountUsername?.trim()?.takeIf { it.isNotBlank() } ?: return false
        val existing = loadServerBundleFor(owner)
        if (!shouldReplaceCachedConfigs(existing?.configs.orEmpty(), b.configs, allowEmpty)) return false
        val arr = JSONArray().apply { b.configs.forEach { put(it.toJson()) } }
        val usage = JSONArray().apply { b.subscriptionUsage.forEach { put(it.toJson()) } }
        prefs.edit().putString(
            accountCachePreferenceKey("configs", owner),
            JSONObject()
                .put("owner", owner.trim())
                .put("version", b.version)
                .put("sync", b.syncAfterSeconds)
                .put("list", arr)
                .put("subscription_usage", usage)
                .put("support_telegram", b.supportTelegram)
                .toString(),
        ).apply()
        return true
    }

    fun saveManualConfig(config: VpnConfig) {
        val list = loadManualConfigs().filterNot { it.id == config.id || it.outbound == config.outbound }.toMutableList()
        list.add(config)
        val arr = JSONArray().apply { list.forEach { put(it.toJson()) } }
        prefs.edit().putString("manual_configs", arr.toString()).apply()
    }

    fun loadManualSubscriptions(): List<ManualSubscription> =
        prefs.getString("manual_subscriptions", null)?.let { raw ->
            runCatching {
                val arr = JSONArray(raw)
                (0 until arr.length()).map { i ->
                    val item = arr.getJSONObject(i)
                    val ids = item.optJSONArray("config_ids") ?: JSONArray()
                    ManualSubscription(
                        url = item.getString("url"),
                        configIds = (0 until ids.length()).map { ids.getLong(it) },
                        updatedAt = item.optLong("updated_at"),
                    )
                }
            }.getOrDefault(emptyList())
        } ?: emptyList()

    /**
     * Atomically replace only the configs belonging to this subscription.
     * Other subscriptions and manually imported configs are retained; an empty/invalid
     * parse must be rejected by the caller before this method is invoked.
     */
    fun replaceManualSubscription(url: String, configs: List<VpnConfig>): List<VpnConfig> {
        require(url.isNotBlank() && configs.isNotEmpty()) { "اشتراک یا فهرست کانفیگ‌ها خالی است." }
        val subscriptions = loadManualSubscriptions()
        val previous = subscriptions.firstOrNull { it.url == url }
        val otherOwnedIds = subscriptions.filterNot { it.url == url }.flatMap { it.configIds }.toSet()
        val current = loadManualConfigs()
        val (retained, stored) = mergeManualSubscriptionConfigs(
            current = current,
            previousSubscriptionIds = previous?.configIds.orEmpty().toSet(),
            otherSubscriptionIds = otherOwnedIds,
            incoming = configs,
        )
        val record = ManualSubscription(url, stored.map { it.id }, System.currentTimeMillis() / 1000L)
        val updatedSubscriptions = (subscriptions.filterNot { it.url == url } + record)
        val configArray = JSONArray().apply { retained.forEach { put(it.toJson()) } }
        val subscriptionArray = JSONArray().apply {
            updatedSubscriptions.forEach { item ->
                put(JSONObject().put("url", item.url)
                    .put("config_ids", JSONArray(item.configIds))
                    .put("updated_at", item.updatedAt))
            }
        }
        prefs.edit()
            .putString("manual_configs", configArray.toString())
            .putString("manual_subscriptions", subscriptionArray.toString())
            .apply()
        return stored
    }

    /** Remove one locally imported config without touching provider-managed configs. */
    fun deleteManualConfig(id: Long): Boolean {
        val current = loadManualConfigs()
        if (current.none { it.id == id }) return false
        val remaining = current.filterNot { it.id == id }
        val arr = JSONArray().apply { remaining.forEach { put(it.toJson()) } }
        val subscriptions = loadManualSubscriptions().map { it.copy(configIds = it.configIds.filterNot { configId -> configId == id }) }
        val subscriptionArray = JSONArray().apply {
            subscriptions.forEach { item ->
                put(JSONObject().put("url", item.url)
                    .put("config_ids", JSONArray(item.configIds))
                    .put("updated_at", item.updatedAt))
            }
        }
        prefs.edit().putString("manual_configs", arr.toString())
            .putString("manual_subscriptions", subscriptionArray.toString()).apply()
        return true
    }

    fun loadManualConfigs(): List<VpnConfig> = prefs.getString("manual_configs", null)?.let { raw ->
        runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i -> VpnConfig.from(arr.getJSONObject(i)) }
        }.getOrDefault(emptyList())
    } ?: emptyList()

    fun loadConfigs(): ConfigBundle? {
        // Guest mode is intentionally local-only: it must never inherit another account's server cache.
        val serverBundle = if (guestMode) null else
            username?.trim()?.takeIf { it.isNotBlank() }?.let(::loadServerBundleFor)
        val manual = loadManualConfigs()
        return when {
            serverBundle != null -> serverBundle.copy(configs = mergeServerAndManualConfigs(serverBundle.configs, manual))
            manual.isNotEmpty() -> ConfigBundle(configs = mergeServerAndManualConfigs(emptyList(), manual), version = "local", syncAfterSeconds = 300)
            else -> null
        }
    }

    /** Token of a sign-out that couldn't reach the server yet (offline); retried later. */
    var pendingRelease: String?
        get() = prefs.getString("pending_release", null)
        set(v) = prefs.edit().putString("pending_release", v).apply()

    /** Sign out remotely when possible, but retain encrypted local credentials and cached snapshot for offline re-entry. */
    var favoriteConfigKeys: Set<String>
        get() = prefs.getStringSet("favorite_configs", emptySet())?.toSet().orEmpty()
        set(v) = prefs.edit().putStringSet("favorite_configs", v).apply()

    var autoConnectOnLaunch: Boolean
        get() = prefs.getBoolean("auto_connect_launch", false)
        set(v) = prefs.edit().putBoolean("auto_connect_launch", v).apply()

    /** all | bypass_selected | only_selected */
    var splitTunnelMode: String
        get() = prefs.getString("split_tunnel_mode", "all") ?: "all"
        set(v) = prefs.edit().putString("split_tunnel_mode", v).apply()

    var splitTunnelPackages: Set<String>
        get() = prefs.getStringSet("split_tunnel_packages", emptySet())?.toSet().orEmpty()
        set(v) = prefs.edit().putStringSet("split_tunnel_packages", v).apply()

    var onboardingSeen: Boolean
        get() = prefs.getBoolean("onboarding_seen_v1", false)
        set(v) = prefs.edit().putBoolean("onboarding_seen_v1", v).apply()

    /** Sanitized local diagnostic trail (never configs, tokens, passwords or links). */
    fun appendDiagnostic(event: String) {
        val clean = sanitizeDiagnostic(event)
        val old = prefs.getString("diagnostics", "").orEmpty().lines().filter { it.isNotBlank() }
        val next = (old + "${System.currentTimeMillis()} $clean").takeLast(30)
        prefs.edit().putString("diagnostics", next.joinToString("\n")).apply()
    }

    fun diagnostics(): List<String> =
        prefs.getString("diagnostics", "").orEmpty().lines().filter { it.isNotBlank() }

    fun clearAuthenticationPreservingOfflineData() {
        prefs.edit().remove("token").remove("offline_mode").remove("guest_mode").apply()
    }

    /** Full local wipe is reserved for an explicit future "remove this device data" action. */
    fun clear() = prefs.edit().clear().apply()
}
