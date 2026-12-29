package com.milad.vpn.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.milad.vpn.data.Account
import com.milad.vpn.data.Announcement
import com.milad.vpn.data.ApiException
import com.milad.vpn.data.Repository
import com.milad.vpn.data.VpnConfig
import com.milad.vpn.vpn.AppVpnService
import com.milad.vpn.vpn.Phase
import com.milad.vpn.vpn.VpnState
import com.milad.vpn.vpn.VpnStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.delay
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class UiState(
    val loggedIn: Boolean = Repository.isLoggedIn,
    val loading: Boolean = false,
    val loginError: String? = null,
    val loginErrorCode: String? = null, // xnet-single-device-v1
    val account: Account? = Repository.account.value,
    val announcements: List<Announcement> = emptyList(),
    val configs: List<VpnConfig> = Repository.session.loadConfigs()?.configs.orEmpty(),
    val manualConfigIds: Set<Long> = Repository.session.loadManualConfigs().map { it.id }.toSet(),
    val manualSubscriptions: List<com.milad.vpn.data.ManualSubscription> = Repository.session.loadManualSubscriptions(),
    val subscriptionUsage: List<com.milad.vpn.data.SubscriptionItemUsage> = Repository.session.loadConfigs()?.subscriptionUsage.orEmpty(),
    val supportTelegram: String = Repository.session.loadConfigs()?.supportTelegram ?: "@rahmani208",
    val isRefreshing: Boolean = false,
    val selectedConfigId: Long = Repository.session.selectedConfigId,
    /** message for the subscription/config problem (quota, expiry, no config…) */
    val blockMessage: String? = null,
    /** backend code behind [blockMessage] (QUOTA_EXCEEDED / EXPIRED / BLOCKED / NO_CONFIG) */
    val blockCode: String? = null,
    val info: String? = null,
)


/** Fine-grained UI slices: a traffic/account/ping tick must not recompose every retained page. */
@Immutable
data class ShellUiState(val loggedIn: Boolean = false, val info: String? = null)

@Immutable
data class LoginUiState(
    val loggedIn: Boolean = false,
    val loading: Boolean = false,
    val loginError: String? = null,
    val loginErrorCode: String? = null,
)

@Immutable
data class HomeUiState(
    val account: Account? = null,
    val announcements: List<Announcement> = emptyList(),
    val selectedConfigId: Long = -1L,
)

@Immutable
data class ServersUiState(
    val selectedConfigId: Long = -1L,
    val manualConfigIds: Set<Long> = emptySet(),
    val blockMessage: String? = null,
    val isRefreshing: Boolean = false,
)

@Immutable
data class AccountUiState(
    val account: Account? = null,
    val supportTelegram: String = "@rahmani208",
)

@Immutable
data class VpnShellState(
    val error: String? = null,
    val stopCode: String? = null,
    val isQuotaExceeded: Boolean = false,
)

@Immutable
data class VpnHomeState(
    val phase: Phase = Phase.DISCONNECTED,
    val configId: Long? = null,
    val connectedSince: Long? = null,
    val pingMs: Long? = null,
    val detail: String? = null,
    val isError: Boolean = false,
    val isQuotaExceeded: Boolean = false,
)

@Immutable
data class VpnTrafficState(val sessionRxBytes: Long = 0L, val sessionTxBytes: Long = 0L)

@Immutable
data class VpnServersState(val connectedId: Long? = null, val pingMs: Long? = null)

private val DENIAL_CODES = setOf("QUOTA_EXCEEDED", "EXPIRED", "BLOCKED", "NO_CONFIG")

internal fun countChangedSubscriptionConfigs(previous: List<VpnConfig>, fresh: List<VpnConfig>): Int {
    val oldByOutbound = previous.associateBy { it.outbound }
    val newByOutbound = fresh.associateBy { it.outbound }
    val added = newByOutbound.keys - oldByOutbound.keys
    val removed = oldByOutbound.keys - newByOutbound.keys
    val metadataChanged = (oldByOutbound.keys intersect newByOutbound.keys).count { outbound ->
        val old = oldByOutbound.getValue(outbound)
        val new = newByOutbound.getValue(outbound)
        old.name != new.name || old.country != new.country ||
            old.protocol != new.protocol || old.priority != new.priority
    }
    return maxOf(added.size, removed.size) + metadataChanged
}

private data class SubscriptionRefreshResult(
    val changedServers: Int,
    val successfulSubscriptions: Int,
    val failedSubscriptions: Int,
    val failureDetail: String?,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui
    val vpn = VpnState.status

    val shellUi: StateFlow<ShellUiState> = _ui
        .map { ShellUiState(it.loggedIn, it.info) }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, ShellUiState(_ui.value.loggedIn, _ui.value.info))
    val loginUi: StateFlow<LoginUiState> = _ui
        .map { LoginUiState(it.loggedIn, it.loading, it.loginError, it.loginErrorCode) }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, LoginUiState(_ui.value.loggedIn, _ui.value.loading, _ui.value.loginError, _ui.value.loginErrorCode))
    val homeUi: StateFlow<HomeUiState> = _ui
        .map { HomeUiState(it.account, it.announcements, it.selectedConfigId) }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, HomeUiState(_ui.value.account, _ui.value.announcements, _ui.value.selectedConfigId))
    val serversUi: StateFlow<ServersUiState> = _ui
        .map { ServersUiState(it.selectedConfigId, it.manualConfigIds, it.blockMessage, it.isRefreshing) }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, ServersUiState(_ui.value.selectedConfigId, _ui.value.manualConfigIds, _ui.value.blockMessage, _ui.value.isRefreshing))
    val accountUi: StateFlow<AccountUiState> = _ui
        .map { AccountUiState(it.account, it.supportTelegram) }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, AccountUiState(_ui.value.account, _ui.value.supportTelegram))
    val configs: StateFlow<List<VpnConfig>> = _ui
        .map { it.configs }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, _ui.value.configs)

    val vpnShell: StateFlow<VpnShellState> = vpn
        .map { VpnShellState(it.error, it.stopCode, it.isQuotaExceeded) }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, VpnShellState(vpn.value.error, vpn.value.stopCode, vpn.value.isQuotaExceeded))
    val vpnHome: StateFlow<VpnHomeState> = vpn
        .map { VpnHomeState(it.phase, it.configId, it.connectedSince, it.pingMs, it.detail, it.isError, it.isQuotaExceeded) }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, VpnHomeState(vpn.value.phase, vpn.value.configId, vpn.value.connectedSince, vpn.value.pingMs, vpn.value.detail, vpn.value.isError, vpn.value.isQuotaExceeded))
    val vpnTraffic: StateFlow<VpnTrafficState> = vpn
        .map { VpnTrafficState(it.sessionRxBytes, it.sessionTxBytes) }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, VpnTrafficState(vpn.value.sessionRxBytes, vpn.value.sessionTxBytes))
    val vpnServers: StateFlow<VpnServersState> = vpn
        .map { VpnServersState(if (it.phase == Phase.CONNECTED) it.configId else null, it.pingMs) }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, VpnServersState(if (vpn.value.phase == Phase.CONNECTED) vpn.value.configId else null, vpn.value.pingMs))
    private var syncJob: Job? = null
    private var manualRefreshJob: Job? = null
    private var returnToGuestAfterLoginScreen = false

    val canReturnToGuest: Boolean get() = returnToGuestAfterLoginScreen

    init {
        if (Repository.session.offlineMode || Repository.session.guestMode) {
            val cached = Repository.session.loadConfigs()
            _ui.value = _ui.value.copy(
                loggedIn = true,
                account = Repository.session.loadAccount(),
                configs = cached?.configs.orEmpty(),
                subscriptionUsage = cached?.subscriptionUsage.orEmpty(),
                supportTelegram = cached?.supportTelegram ?: "@rahmani208",
                info = if (Repository.session.guestMode) "حالت کانفیگ شخصی فعال است؛ حساب و اشتراک مرکزی متصل نیست." else "حالت آفلاین فعال است؛ اطلاعات اشتراک و اعتبار کانفیگ‌ها به‌روز نمی‌شوند.",
            )
        } else if (Repository.isLoggedIn) startSync() else viewModelScope.launch { flushPendingRelease() }
        // the VPN service refreshes /api/v1/configs too (every sync_after_seconds); show its account data
        viewModelScope.launch { Repository.account.collect { a -> if (a != null && _ui.value.loggedIn) _ui.value = _ui.value.copy(account = a) } }
    }

    val canContinueOffline: Boolean get() = Repository.session.canContinueOffline()

    fun continueOffline() {
        if (!Repository.session.canContinueOffline()) {
            _ui.value = _ui.value.copy(loginError = "اطلاعات آفلاین معتبر یا کانفیگ ذخیره‌شده‌ای پیدا نشد.")
            return
        }
        Repository.session.offlineMode = true
        val cached = Repository.session.loadConfigs()
        val account = Repository.session.loadAccount()
        if (account != null) Repository.publishAccount(account)
        _ui.value = _ui.value.copy(
            loggedIn = true, loading = false, loginError = null, loginErrorCode = null,
            account = account, configs = cached?.configs.orEmpty(),
            subscriptionUsage = cached?.subscriptionUsage.orEmpty(),
            supportTelegram = cached?.supportTelegram ?: "@rahmani208",
            info = "حالت آفلاین فعال شد؛ وضعیت اشتراک و حجم ممکن است به‌روز نباشد.",
        )
    }

    suspend fun importConfig(raw: String): String? {
        return try {
            val input = raw.trim()
            val isUrl = input.startsWith("http://", true) || input.startsWith("https://", true)
            val parsed = if (isUrl) {
                var result: List<VpnConfig>? = null
                var lastError: Exception? = null
                for (candidate in subscriptionCandidates(input)) {
                    try {
                        val candidateConfigs = com.milad.vpn.data.ShareLinkParser.parseMany(fetchSubscription(candidate))
                        if (candidateConfigs.isNotEmpty()) {
                            result = candidateConfigs
                            break
                        }
                        lastError = IllegalArgumentException("این آدرس پاسخ داد، اما کانفیگ قابل‌استفاده‌ای در آن نبود.")
                    } catch (e: Exception) {
                        lastError = e
                    }
                }
                result ?: throw (lastError ?: IllegalArgumentException("اشتراک قابل‌خواندن نیست."))
            } else {
                com.milad.vpn.data.ShareLinkParser.parseMany(input)
            }
            val imported = if (isUrl) {
                Repository.session.replaceManualSubscription(input, parsed)
            } else {
                parsed.forEach { Repository.session.saveManualConfig(it) }
                parsed
            }
            // Enter Guest mode before reading the merged list: guest must see local imports only,
            // never the last signed-in account's cached server configs.
            val wasLoggedIn = _ui.value.loggedIn && !Repository.session.guestMode
            if (!wasLoggedIn) Repository.session.guestMode = true
            val all = Repository.session.loadConfigs()?.configs.orEmpty()
            val selected = all.firstOrNull { it.outbound == imported.first().outbound } ?: imported.first()
            Repository.session.selectedConfigId = selected.id
            _ui.value = _ui.value.copy(
                loggedIn = true, loading = false, loginError = null, loginErrorCode = null,
                configs = all,
                manualConfigIds = Repository.session.loadManualConfigs().map { it.id }.toSet(),
                manualSubscriptions = Repository.session.loadManualSubscriptions(),
                selectedConfigId = selected.id,
                info = if (wasLoggedIn) "${imported.size} کانفیگ به فهرست سرورها اضافه شد."
                    else "${imported.size} کانفیگ اشتراک وارد شد؛ حساب مرکزی XNET متصل نیست.",
            )
            if (vpn.value.phase != Phase.DISCONNECTED) AppVpnService.reload(getApplication())
            null
        } catch (e: Exception) { e.message ?: "لینک اشتراک یا کانفیگ معتبر نیست." }
    }

    /**
     * Rain subscription endpoints offer explicit raw-link and Base64-link formats.
     * The generic /sub/{token} response depends on User-Agent; use deterministic formats first.
     */
    private fun subscriptionCandidates(address: String): List<String> {
        val url = URL(address)
        if (!url.host.equals("api.rain.fail", ignoreCase = true)) return listOf(address)
        val parts = url.path.trimEnd('/').split('/').filter { it.isNotBlank() }
        if (parts.size != 2 || parts[0] != "sub" || parts[1].isBlank()) return listOf(address)
        val base = "${url.protocol}://${url.authority}${url.path.trimEnd('/')}"
        val query = url.query?.let { "?$it" }.orEmpty()
        return listOf("$base/links$query", "$base/links_base64$query", address).distinct()
    }

    private suspend fun fetchSubscription(address: String): String = withContext(Dispatchers.IO) {
        val url = URL(address)
        require(url.protocol.equals("https", true)) { "برای حفظ امنیت، لینک اشتراک باید HTTPS باشد." }
        val connection = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 12_000
            readTimeout = 18_000
            instanceFollowRedirects = true
            requestMethod = "GET"
            useCaches = false
            ifModifiedSince = 0L
            setRequestProperty("User-Agent", "XNET-Android/${com.milad.vpn.BuildConfig.VERSION_NAME}")
            setRequestProperty("Accept", "text/plain, */*")
            setRequestProperty("Cache-Control", "no-cache, no-store, max-age=0")
            setRequestProperty("Pragma", "no-cache")
        }
        try {
            val status = connection.responseCode
            require(status in 200..299) { "دریافت اشتراک ناموفق بود (HTTP $status)." }
            require(connection.contentLengthLong <= 2L * 1024L * 1024L || connection.contentLengthLong < 0L) { "حجم فایل اشتراک بیش از ۲ مگابایت است." }
            val output = ByteArrayOutputStream()
            connection.inputStream.use { input ->
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= 2 * 1024 * 1024) { "حجم فایل اشتراک بیش از ۲ مگابایت است." }
                    output.write(buffer, 0, count)
                }
            }
            String(output.toByteArray(), Charsets.UTF_8).removePrefix("\uFEFF")
        } finally { connection.disconnect() }
    }

    /** Open account login from guest mode while retaining a reversible return path. */
    fun openLogin() {
        returnToGuestAfterLoginScreen = Repository.session.guestMode
        syncJob?.cancel()
        Repository.session.guestMode = false
        _ui.value = _ui.value.copy(loggedIn = false, loading = false, loginError = null,
            loginErrorCode = null, account = null, configs = emptyList(), info = null)
    }

    /** Back navigation restores guest mode and its local configs without deleting anything. */
    fun returnToGuest() {
        if (!returnToGuestAfterLoginScreen) return
        returnToGuestAfterLoginScreen = false
        Repository.session.guestMode = true
        Repository.session.offlineMode = false
        val cached = Repository.session.loadConfigs()
        _ui.value = _ui.value.copy(
            loggedIn = true, loading = false, loginError = null, loginErrorCode = null,
            account = null, configs = cached?.configs.orEmpty(),
            manualConfigIds = Repository.session.loadManualConfigs().map { it.id }.toSet(),
            subscriptionUsage = cached?.subscriptionUsage.orEmpty(),
            supportTelegram = cached?.supportTelegram ?: "@rahmani208",
            selectedConfigId = Repository.session.selectedConfigId,
            info = "حالت کانفیگ شخصی فعال است؛ حساب مرکزی متصل نیست.",
        )
    }

    /** Delete only a config imported on this device. */
    fun deleteManualConfig(id: Long) {
        if (!Repository.session.deleteManualConfig(id)) return
        val remaining = Repository.session.loadConfigs()?.configs.orEmpty()
        val wasSelected = Repository.session.selectedConfigId == id
        if (wasSelected) Repository.session.selectedConfigId = -1L
        _ui.value = _ui.value.copy(
            configs = remaining,
            manualConfigIds = Repository.session.loadManualConfigs().map { it.id }.toSet(),
            selectedConfigId = Repository.session.selectedConfigId,
            info = "کانفیگ شخصی حذف شد.",
        )
        if (wasSelected && vpn.value.phase != Phase.DISCONNECTED) {
            if (remaining.isEmpty()) AppVpnService.stop(getApplication())
            else AppVpnService.reload(getApplication())
        }
    }

    fun login(username: String, password: String) {
        if (username.isBlank() || password.isBlank()) { _ui.value = _ui.value.copy(loginError = "نام کاربری و رمز عبور را وارد کنید"); return }
        _ui.value = _ui.value.copy(loading = true, loginError = null, loginErrorCode = null)
        viewModelScope.launch {
            try {
                flushPendingRelease() // free this phone's previous session first, if a sign-out was offline
                val (token, acc) = Repository.api.login(username.trim(), password)
                Repository.session.offlineMode = false
                Repository.session.token = token
                Repository.session.username = acc.username
                Repository.session.password = password
                Repository.session.saveOfflineCredential(acc.username, password)
                Repository.session.saveAccount(acc)
                Repository.publishAccount(acc)
                _ui.value = UiState(loggedIn = true, account = acc)
                startSync()
            } catch (e: ApiException) {
                val serverUnavailable = e.code == "NETWORK" || e.httpStatus in 500..599
                if (serverUnavailable && Repository.session.verifyOfflineCredential(username, password)) {
                    if (Repository.session.canContinueOfflineFor(username)) {
                        // Bind the offline session to the identity whose verifier and cache were checked.
                        Repository.session.username = username.trim()
                        Repository.session.offlineMode = true
                        val cached = Repository.session.loadConfigs()
                        val account = Repository.session.loadAccount()
                        if (account != null) Repository.publishAccount(account)
                        _ui.value = _ui.value.copy(
                            loggedIn = true, loading = false, loginError = null, loginErrorCode = null,
                            account = account, configs = cached?.configs.orEmpty(),
                            subscriptionUsage = cached?.subscriptionUsage.orEmpty(),
                            supportTelegram = cached?.supportTelegram ?: "@rahmani208",
                            info = "ورود آفلاین انجام شد؛ اعتبار اشتراک و حجم از سرور قابل بررسی نیست.",
                        )
                    } else {
                        _ui.value = _ui.value.copy(loading = false, loginError = "اطلاعات ذخیره‌شده حساب یا کانفیگ معتبر نیست؛ ورود آفلاین ممکن نیست.")
                    }
                } else {
                    _ui.value = _ui.value.copy(
                        loading = false,
                        loginError = if (serverUnavailable) "سرور در دسترس نیست و اطلاعات ورود آفلاین معتبری روی این گوشی ذخیره نشده است." else e.message,
                        loginErrorCode = e.code,
                    )
                }
            }
        }
    }


    fun register(username: String, password: String) {
        val normalized = username.trim()
        if (!normalized.matches(Regex("^[a-zA-Z0-9._-]{3,32}$"))) {
            _ui.value = _ui.value.copy(loginError = "نام کاربری باید ۳ تا ۳۲ کاراکتر انگلیسی، عدد یا . _ - باشد")
            return
        }
        if (password.length < 8) {
            _ui.value = _ui.value.copy(loginError = "رمز عبور باید حداقل ۸ کاراکتر باشد")
            return
        }
        _ui.value = _ui.value.copy(loading = true, loginError = null, loginErrorCode = null)
        viewModelScope.launch {
            try {
                flushPendingRelease()
                val (token, acc) = Repository.api.register(normalized, password)
                Repository.session.offlineMode = false
                Repository.session.token = token
                Repository.session.username = acc.username
                Repository.session.password = password
                Repository.session.saveOfflineCredential(acc.username, password)
                Repository.session.saveAccount(acc)
                Repository.publishAccount(acc)
                _ui.value = UiState(loggedIn = true, account = acc)
                startSync()
            } catch (e: ApiException) {
                _ui.value = _ui.value.copy(
                    loading = false,
                    loginError = e.message,
                    loginErrorCode = e.code,
                )
            } catch (e: Exception) {
                _ui.value = _ui.value.copy(loading = false, loginError = e.message ?: "ثبت‌نام ناموفق بود.")
            }
        }
    }

    /** Refresh account + configs now, then every sync_after_seconds (server-defined). */
    private fun startSync() {
        syncJob?.cancel()
        syncJob = viewModelScope.launch {
            while (isActive) {
                val wait = refresh()
                delay(wait * 1000L)
            }
        }
    }

    fun refreshNow() {
        if (Repository.session.offlineMode || Repository.session.guestMode) { _ui.value = _ui.value.copy(info = "در حالت محلی امکان بروزرسانی اطلاعات سرور وجود ندارد."); return }
        viewModelScope.launch { refresh() }
    }

    /** Refresh account data and every saved personal subscription from its original URL. */
    fun refreshAccountNow() {
        if (manualRefreshJob?.isActive == true) return
        manualRefreshJob = viewModelScope.launch {
            val refreshStartedAt = System.currentTimeMillis()
            _ui.value = _ui.value.copy(isRefreshing = true, info = null)
            var accountError: String? = null
            var accountRefreshSucceeded = false
            try {
                if (!Repository.session.guestMode) {
                    if (Repository.session.offlineMode) {
                        val username = Repository.session.username ?: Repository.session.loadAccount()?.username
                        val password = Repository.session.password
                        if (username.isNullOrBlank() || password.isNullOrBlank()) {
                            accountError = "اطلاعات ورود ذخیره‌شده برای اتصال مجدد موجود نیست."
                        } else {
                            flushPendingRelease()
                            val (token, account) = Repository.api.login(username, password)
                            Repository.session.token = token
                            Repository.session.offlineMode = false
                            Repository.session.guestMode = false
                            Repository.session.saveAccount(account)
                            Repository.publishAccount(account)
                            _ui.value = _ui.value.copy(account = account)
                            accountRefreshSucceeded = true
                            startSync()
                        }
                    } else {
                        Repository.api.refreshSubscription()
                        refresh()
                        // refresh() handles API failures internally; detect its error/block state
                        // so a failed refresh is never reported as a successful one.
                        accountRefreshSucceeded = _ui.value.info == null && _ui.value.blockMessage == null
                        if (!accountRefreshSucceeded) accountError = _ui.value.info
                    }
                }
            } catch (e: ApiException) {
                if (e.code == "UNAUTHORIZED") logout(releaseOnServer = false)
                accountError = if (e.code == "NETWORK") "سرور حساب در دسترس نیست؛ اشتراک‌های شخصی جداگانه بررسی می‌شوند." else e.message
            } catch (e: Exception) {
                accountError = e.message ?: "بروزرسانی حساب ناموفق بود."
            }

            try {
                val subscriptions = Repository.session.loadManualSubscriptions()
                if (subscriptions.isNotEmpty()) {
                    val result = refreshSavedSubscriptions()
                    val summary = when {
                        result.failedSubscriptions == 0 && result.changedServers == 0 ->
                            "لینک اشتراک دریافت شد، اما ارائه‌دهنده هیچ تغییر تازه‌ای در سرورها ارسال نکرده است."
                        result.failedSubscriptions == 0 ->
                            "${result.changedServers} سرور با اطلاعات تازه بروزرسانی شد."
                        result.successfulSubscriptions > 0 ->
                            "${result.changedServers} سرور تغییر کرد؛ ${result.failedSubscriptions} اشتراک ناموفق بود و اطلاعات قبلی آن حفظ شد. ${result.failureDetail.orEmpty()}"
                        else ->
                            "بروزرسانی اشتراک‌های شخصی ناموفق بود؛ سرورهای قبلی حفظ شدند. ${result.failureDetail.orEmpty()}"
                    }
                    _ui.value = _ui.value.copy(info = listOfNotNull(accountError, summary).filter { it.isNotBlank() }.joinToString(" "))
                } else if (Repository.session.loadManualConfigs().isNotEmpty()) {
                    val message = "برای بروزرسانی خودکار این کانفیگ‌ها، لینک اشتراک را یک‌بار دیگر از «افزودن لینک» وارد کنید."
                    _ui.value = _ui.value.copy(info = listOfNotNull(accountError, message).joinToString(" "))
                } else if (Repository.session.guestMode) {
                    _ui.value = _ui.value.copy(info = accountError ?: "لینک سابسکریپشن ذخیره‌شده‌ای برای بروزرسانی وجود ندارد.")
                } else if (accountError != null) {
                    _ui.value = _ui.value.copy(info = accountError)
                } else if (accountRefreshSucceeded) {
                    _ui.value = _ui.value.copy(info = "اطلاعات حساب و کانفیگ‌ها با موفقیت بروزرسانی شد.")
                }
            } catch (e: Exception) {
                _ui.value = _ui.value.copy(info = listOfNotNull(accountError, e.message ?: "بروزرسانی اشتراک‌های شخصی انجام نشد.").joinToString(" "))
            } finally {
                withContext(NonCancellable) {
                    val remaining = 700L - (System.currentTimeMillis() - refreshStartedAt)
                    if (remaining > 0L) delay(remaining)
                    _ui.value = _ui.value.copy(isRefreshing = false)
                }
            }
        }
    }

    /** Each URL is fetched and parsed before its old configs are replaced. Failed URLs keep their cache. */
    private suspend fun refreshSavedSubscriptions(): SubscriptionRefreshResult {
        val subscriptions = Repository.session.loadManualSubscriptions()
        var changedServers = 0
        var successfulSubscriptions = 0
        var failedSubscriptions = 0
        var failureDetail: String? = null
        var selectedOutbound: String? = null
        val selectedId = Repository.session.selectedConfigId

        for (subscription in subscriptions) {
            try {
                val previousConfigs = Repository.session.loadManualConfigs()
                    .filter { it.id in subscription.configIds }
                if (selectedId in subscription.configIds) {
                    selectedOutbound = previousConfigs.firstOrNull { it.id == selectedId }?.outbound
                }
                var bestParsed: List<VpnConfig>? = null
                var lastError: Exception? = null
                // Check every supported representation: one endpoint may return a partial list.
                for (candidate in subscriptionCandidates(subscription.url)) {
                    try {
                        val candidateConfigs = com.milad.vpn.data.ShareLinkParser.parseMany(fetchSubscription(candidate))
                        if (candidateConfigs.isNotEmpty() &&
                            (bestParsed == null || candidateConfigs.size > bestParsed.size)) {
                            bestParsed = candidateConfigs
                        } else if (candidateConfigs.isEmpty()) {
                            lastError = IllegalArgumentException("پاسخ لینک دریافت شد، اما کانفیگ قابل‌استفاده‌ای در آن نبود.")
                        }
                    } catch (e: Exception) {
                        lastError = e
                    }
                }
                val fresh = bestParsed ?: throw (lastError ?: IllegalArgumentException("اشتراک قابل‌خواندن نیست."))
                require(fresh.isNotEmpty()) { "اشتراک جدید خالی است؛ اطلاعات قبلی حفظ شد." }
                changedServers += countChangedSubscriptionConfigs(previousConfigs, fresh)
                Repository.session.replaceManualSubscription(subscription.url, fresh)
                successfulSubscriptions++
            } catch (e: Exception) {
                failedSubscriptions++
                if (failureDetail == null) failureDetail = e.message
            }
        }

        val currentManual = Repository.session.loadManualConfigs()
        if (selectedOutbound != null) {
            val replacement = currentManual.firstOrNull { it.outbound == selectedOutbound }
            Repository.session.selectedConfigId = replacement?.id ?: -1L
        } else if (currentManual.none { it.id == selectedId }) {
            // If a selected personal config disappeared, safely return to automatic selection.
            Repository.session.selectedConfigId = -1L
        }
        val cached = Repository.session.loadConfigs()
        _ui.value = _ui.value.copy(
            configs = cached?.configs.orEmpty(),
            manualConfigIds = currentManual.map { it.id }.toSet(),
            manualSubscriptions = Repository.session.loadManualSubscriptions(),
            selectedConfigId = Repository.session.selectedConfigId,
        )
        if (changedServers > 0 && vpn.value.phase != Phase.DISCONNECTED) {
            runCatching { AppVpnService.reload(getApplication()) }
        }
        return SubscriptionRefreshResult(changedServers, successfulSubscriptions, failedSubscriptions, failureDetail)
    }

    private suspend fun refresh(): Int {
        try {
            val announcements = runCatching { Repository.api.announcements() }.getOrDefault(_ui.value.announcements)
            val (acc, bundle) = Repository.api.configs()
            val oldVersion = Repository.session.loadConfigs()?.version
            val replaced = Repository.session.saveConfigs(bundle, acc.username)
            Repository.session.saveAccount(acc)
            Repository.publishAccount(acc)
            _ui.value = _ui.value.copy(
                account = acc,
                announcements = announcements,
                configs = Repository.session.loadConfigs()?.configs ?: bundle.configs,
                subscriptionUsage = if (replaced) bundle.subscriptionUsage else _ui.value.subscriptionUsage,
                supportTelegram = if (replaced) bundle.supportTelegram else _ui.value.supportTelegram,
                blockMessage = null,
                blockCode = null,
                info = null,
                // the service may have switched a removed manual location back to Auto
                selectedConfigId = Repository.session.selectedConfigId,
            )
            if (oldVersion != null && oldVersion != bundle.version && vpn.value.phase != Phase.DISCONNECTED) {
                // Only a signal: the service compares with the RUNNING config and reconnects only if it changed/was removed.
                runCatching { AppVpnService.reload(getApplication()) }
            }
            return bundle.syncAfterSeconds.coerceIn(30, 3600)
        } catch (e: ApiException) {
            when (e.code) {
                "UNAUTHORIZED" -> { logout(releaseOnServer = false) } // server already ended this session
                "NETWORK" -> _ui.value = _ui.value.copy(info = e.message)
                in DENIAL_CODES -> {
                    // QUOTA_EXCEEDED / EXPIRED / BLOCKED / NO_CONFIG
                    val acc = e.account ?: runCatching { Repository.api.account() }.getOrNull()
                    if (acc != null) {
                        Repository.session.saveAccount(acc)
                        Repository.publishAccount(acc)
                    }
                    val msg = if (e.code == "QUOTA_EXCEEDED") e.message.ifBlank { VpnStatus.QUOTA_MESSAGE_FA } else e.message
                    _ui.value = _ui.value.copy(account = acc ?: _ui.value.account, configs = emptyList(), blockMessage = msg, blockCode = e.code)
                    if (vpn.value.phase != Phase.DISCONNECTED) AppVpnService.stop(getApplication())
                }
                // 5xx / proxy / unexpected answers are transient: never stop a working tunnel for them
                else -> _ui.value = _ui.value.copy(info = e.message)
            }
            return 60
        }
    }

    fun selectConfig(id: Long) {
        Repository.session.selectedConfigId = id
        _ui.value = _ui.value.copy(selectedConfigId = id)
        if (vpn.value.phase != Phase.DISCONNECTED) AppVpnService.reload(getApplication())
    }

    fun toggle(startWithPermission: () -> Unit) {
        when (vpn.value.phase) {
            Phase.DISCONNECTED -> {
                val s = _ui.value
                when {
                    s.blockMessage != null -> _ui.value = s.copy(info = if (s.blockCode == "QUOTA_EXCEEDED") VpnStatus.QUOTA_MESSAGE_FA else s.blockMessage)
                    s.configs.isEmpty() -> _ui.value = s.copy(info = "سرور فعالی برای حساب شما وجود ندارد.")
                    else -> startWithPermission()
                }
            }
            else -> AppVpnService.stop(getApplication())
        }
    }

    fun logout(releaseOnServer: Boolean = true) {
        val token = if (releaseOnServer && !Repository.session.offlineMode) Repository.session.token else null
        AppVpnService.stop(getApplication())
        manualRefreshJob?.cancel()
        syncJob?.cancel()
        Repository.logout()
        returnToGuestAfterLoginScreen = false
        _ui.value = UiState(loggedIn = false, configs = emptyList())
        if (token != null) {
            Repository.session.pendingRelease = token
            viewModelScope.launch { flushPendingRelease() }
        }
    }

    /** Tell the server this phone signed out, so the account can be used on another device. */
    private suspend fun flushPendingRelease() {
        val t = Repository.session.pendingRelease ?: return
        if (Repository.api.logout(t)) Repository.session.pendingRelease = null
    }
}
