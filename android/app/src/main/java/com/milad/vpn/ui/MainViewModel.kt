package com.milad.vpn.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.milad.vpn.data.Account
import com.milad.vpn.data.ApiException
import com.milad.vpn.data.Repository
import com.milad.vpn.data.SnapshotPublishResult
import com.milad.vpn.data.SubscriptionSnapshot
import com.milad.vpn.data.VpnConfig
import com.milad.vpn.vpn.AppVpnService
import com.milad.vpn.vpn.Phase
import com.milad.vpn.vpn.ServerSelector
import com.milad.vpn.vpn.VpnState
import com.milad.vpn.vpn.VpnStatus
import com.milad.vpn.vpn.XrayCore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class UiState(
    val loggedIn: Boolean = Repository.isLoggedIn,
    val loading: Boolean = false,
    val loginError: String? = null,
    val loginErrorCode: String? = null, // xnet-single-device-v1
    val account: Account? = null,
    val configs: List<VpnConfig> = Repository.session.loadConfigs()?.configs.orEmpty(),
    val subscriptionUsage: List<com.milad.vpn.data.SubscriptionItemUsage> = emptyList(),
    val subscriptionSnapshot: SubscriptionSnapshot? = null,
    val subscriptionFresh: Boolean = false,
    val backendOnline: Boolean? = null,
    val supportTelegram: String = "@Xnetservice2",
    val serverProbes: Map<Long, ServerProbeStatus> = emptyMap(),
    val selectedConfigId: Long = Repository.session.selectedConfigId,
    /** message for the subscription/config problem (quota, expiry, no config…) */
    val blockMessage: String? = null,
    /** backend code behind [blockMessage] (QUOTA_EXCEEDED / EXPIRED / BLOCKED / NO_CONFIG) */
    val blockCode: String? = null,
    val info: String? = null,
    val accountRefreshing: Boolean = false,
    val accountRefreshResult: Boolean? = null,
)

data class ServerProbeStatus(val checking: Boolean = false, val reachable: Boolean? = null, val pingMs: Long? = null)

private const val SERVER_PROBE_TIMEOUT_MS = 10_000L

internal class ProbeGate {
    private val active = java.util.concurrent.atomic.AtomicBoolean(false)
    fun acquire(): Boolean = active.compareAndSet(false, true)
    fun release() { active.set(false) }
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val initialSnapshot = Repository.session.loadSubscriptionSnapshot(Repository.session.username, Repository.session.userId)
    private val _ui = MutableStateFlow(
        UiState(
            account = initialSnapshot?.account,
            subscriptionUsage = initialSnapshot?.subscriptions.orEmpty(),
            subscriptionSnapshot = initialSnapshot,
        ),
    )
    val ui: StateFlow<UiState> = _ui
    val vpn = VpnState.status
    private var syncJob: Job? = null
    private var manualRefreshJob: Job? = null
    private var authGeneration = 0L
    private var serverProbeJob: Job? = null
    private val probeGate = ProbeGate()

    init {
        if (Repository.isLoggedIn) startSync() else viewModelScope.launch { flushPendingRelease() }
        // the VPN service refreshes /api/v1/configs too (every sync_after_seconds); show its account data
        viewModelScope.launch {
            Repository.account.collect { a ->
                val current = _ui.value
                if (a != null && current.loggedIn && a.username == Repository.session.username && (a.id == null || a.id == Repository.session.userId)) {
                    _ui.value = current.copy(account = a)
                }
            }
        }
        viewModelScope.launch {
            Repository.subscriptionSnapshot.collect { snapshot ->
                if (snapshot != null && _ui.value.loggedIn && snapshot.belongsTo(Repository.session.username.orEmpty(), Repository.session.userId)) {
                    _ui.value = _ui.value.copy(
                        account = snapshot.account,
                        subscriptionUsage = snapshot.subscriptions,
                        subscriptionSnapshot = snapshot,
                        subscriptionFresh = true,
                        backendOnline = true,
                    )
                }
            }
        }
    }

    fun login(username: String, password: String) {
        if (username.isBlank() || password.isBlank()) { _ui.value = _ui.value.copy(loginError = "نام کاربری و رمز عبور را وارد کنید"); return }
        val generation = ++authGeneration
        _ui.value = _ui.value.copy(loading = true, loginError = null, loginErrorCode = null)
        viewModelScope.launch {
            try {
                flushPendingRelease() // free this phone's previous session first, if a sign-out was offline
                val (token, acc) = Repository.api.login(username.trim(), password)
                if (generation != authGeneration) return@launch
                Repository.session.token = token
                Repository.session.username = acc.username
                Repository.session.userId = acc.id
                Repository.session.password = password
                val priorSnapshot = Repository.session.loadSubscriptionSnapshot(acc.username, acc.id)
                if (priorSnapshot == null) {
                    withContext(Dispatchers.IO) {
                        Repository.publishSubscriptionSnapshot(acc, com.milad.vpn.data.ConfigBundle(emptyList(), "", 300))
                    }
                }
                val cached = priorSnapshot ?: Repository.session.loadSubscriptionSnapshot(acc.username, acc.id)
                _ui.value = UiState(
                    loggedIn = true, account = cached?.account ?: acc,
                    subscriptionUsage = cached?.subscriptions.orEmpty(), subscriptionSnapshot = cached,
                    subscriptionFresh = false, backendOnline = true,
                )
                startSync()
            } catch (e: ApiException) {
                if (generation != authGeneration) return@launch
                _ui.value = _ui.value.copy(loading = false, loginError = e.message, loginErrorCode = e.code)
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

    fun refreshNow() { viewModelScope.launch { refresh() } }

    /** Only the Account button triggers upstream subscription HTTP; periodic reads remain unchanged. */
    fun refreshAccountNow() {
        if (manualRefreshJob?.isActive == true) return
        manualRefreshJob = viewModelScope.launch {
            _ui.value = _ui.value.copy(accountRefreshing = true, accountRefreshResult = null)
            try {
                Repository.api.refreshSubscription()
                refresh()
                _ui.value = _ui.value.copy(accountRefreshing = false, accountRefreshResult = _ui.value.subscriptionFresh)
            } catch (e: ApiException) {
                if (e.code == "UNAUTHORIZED") logout(releaseOnServer = false)
                else _ui.value = _ui.value.copy(info = e.message, subscriptionFresh = false, backendOnline = e.code != "NETWORK", accountRefreshing = false, accountRefreshResult = false)
            }
            delay(2200)
            _ui.value = _ui.value.copy(accountRefreshResult = null)
        }
    }

    private suspend fun refresh(): Int {
        val generation = authGeneration
        try {
            val (acc, bundle) = Repository.api.configs()
            if (generation != authGeneration || !Repository.isLoggedIn || Repository.session.username != acc.username) return 60
            val oldVersion = Repository.session.loadConfigs()?.version
            Repository.session.saveConfigs(bundle)
            val snapshotResult = withContext(Dispatchers.IO) {
                Repository.publishSubscriptionSnapshot(acc, bundle)
            }
            if (snapshotResult == SnapshotPublishResult.SESSION_MISMATCH) {
                logout(releaseOnServer = false)
                return 60
            }
            val snapshotSaved = snapshotResult == SnapshotPublishResult.SAVED
            val displaySnapshot = if (snapshotSaved) {
                Repository.subscriptionSnapshot.value?.takeIf { it.belongsTo(acc.username, acc.id) }
            } else {
                _ui.value.subscriptionSnapshot?.takeIf { it.belongsTo(acc.username, acc.id) }
            }
            _ui.value = _ui.value.copy(
                account = displaySnapshot?.account ?: acc,
                configs = bundle.configs,
                subscriptionUsage = displaySnapshot?.subscriptions.orEmpty(),
                subscriptionSnapshot = displaySnapshot,
                subscriptionFresh = snapshotSaved,
                backendOnline = true,
                supportTelegram = bundle.supportTelegram,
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
            if (generation != authGeneration) return 60
            when (ServerSelector.classifyRefreshError(e.code)) {
                ServerSelector.RefreshKind.LOGGED_OUT -> { logout(releaseOnServer = false) } // server already ended this session
                ServerSelector.RefreshKind.DENIED -> {
                    // QUOTA_EXCEEDED / EXPIRED / BLOCKED / NO_CONFIG
                    val acc = e.account ?: runCatching { Repository.api.account() }.getOrNull()
                    val msg = if (e.code == "QUOTA_EXCEEDED") e.message.ifBlank { VpnStatus.QUOTA_MESSAGE_FA } else e.message
                    _ui.value = _ui.value.copy(account = acc ?: _ui.value.account, configs = emptyList(), blockMessage = msg, blockCode = e.code, subscriptionFresh = false, backendOnline = true)
                    if (vpn.value.phase != Phase.DISCONNECTED) AppVpnService.stop(getApplication())
                }
                // 5xx / proxy / unexpected answers are transient: never stop a working tunnel for them
                ServerSelector.RefreshKind.TRANSIENT -> _ui.value = _ui.value.copy(info = e.message, subscriptionFresh = false, backendOnline = false)
            }
            return 60
        }
    }

    fun selectConfig(id: Long) {
        Repository.session.selectedConfigId = id
        _ui.value = _ui.value.copy(selectedConfigId = id)
        if (vpn.value.phase != Phase.DISCONNECTED) AppVpnService.reload(getApplication())
    }

    /** Explicit, single-server diagnostic; never feeds server selection or VPN authorization. */
    fun probeServer(id: Long) {
        if (vpn.value.phase != Phase.DISCONNECTED) return
        val config = _ui.value.configs.firstOrNull { it.id == id } ?: return
        if (!probeGate.acquire()) return
        val generation = authGeneration
        _ui.value = _ui.value.copy(serverProbes = _ui.value.serverProbes + (id to ServerProbeStatus(checking = true)))
        serverProbeJob = viewModelScope.launch {
            try {
                val result = if (vpn.value.phase != Phase.DISCONNECTED) null else runCatching {
                    withTimeoutOrNull(SERVER_PROBE_TIMEOUT_MS) {
                        withContext(Dispatchers.IO) { XrayCore.probe(config.outbound) }
                    }
                }.getOrNull()
                if (generation != authGeneration || !_ui.value.loggedIn) return@launch
                _ui.value = _ui.value.copy(
                    serverProbes = _ui.value.serverProbes + (id to ServerProbeStatus(checking = false, reachable = result?.ms != null, pingMs = result?.ms)),
                )
            } finally {
                probeGate.release()
            }
        }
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
        authGeneration++
        serverProbeJob?.cancel()
        val token = if (releaseOnServer) Repository.session.token else null
        AppVpnService.stop(getApplication())
        manualRefreshJob?.cancel()
        syncJob?.cancel()
        Repository.logout()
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
