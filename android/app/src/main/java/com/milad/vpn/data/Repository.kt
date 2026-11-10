package com.milad.vpn.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Process-wide access to session + API (used by both UI and the VPN service). */
object Repository {
    private const val TAG = "XnetRepository"
    lateinit var session: SessionStore
        private set
    lateinit var api: ApiClient
        private set

    fun init(ctx: Context) {
        session = SessionStore(ctx.applicationContext)
        api = ApiClient { session.token }
    }

    val isLoggedIn get() = session.token != null

    /** Latest account from ANY successful /api/v1/configs refresh (UI or VPN service). */
    private val _account = MutableStateFlow<Account?>(null)
    val account: StateFlow<Account?> = _account
    fun publishAccount(a: Account) { _account.value = a }

    /** In-memory signal for live snapshots only; the encrypted disk copy is hydrated by the ViewModel as stale. */
    private val snapshotState = SubscriptionSnapshotState()
    val subscriptionSnapshot: StateFlow<SubscriptionSnapshot?> = snapshotState.state

    fun publishSubscriptionSnapshot(account: Account, bundle: ConfigBundle): SnapshotPublishResult {
        return try {
            if (session.token == null || session.username != account.username) return SnapshotPublishResult.SESSION_MISMATCH
            val ownerId = account.id ?: return SnapshotPublishResult.IDENTITY_UNAVAILABLE
            if (session.userId == null) session.userId = ownerId
            if (session.userId != ownerId) return SnapshotPublishResult.SESSION_MISMATCH

            val snapshot = SubscriptionSnapshot(account, bundle.subscriptionUsage, System.currentTimeMillis())
            val persistResult = persistSubscriptionSnapshot(
                write = { session.saveSubscriptionSnapshot(snapshot) },
                onFailure = { cause ->
                    if (cause == null) Log.e(TAG, "Snapshot persistence returned false; keeping VPN/config refresh independent")
                    else Log.e(TAG, "Could not persist subscription snapshot; keeping VPN/config refresh independent", cause)
                },
            )
            if (persistResult != SnapshotPublishResult.SAVED) return persistResult
            _account.value = account
            snapshotState.publish(snapshot)
            SnapshotPublishResult.SAVED
        } catch (e: Exception) {
            Log.e(TAG, "Could not persist subscription snapshot; keeping VPN/config refresh independent", e)
            SnapshotPublishResult.STORAGE_FAILED
        }
    }

    fun logout() {
        clearSessionOnLogout(
            clearEncryptedSession = { session.clear() },
            onFailure = { Log.e(TAG, "Could not clear encrypted session storage during logout", it) },
        ) {
            _account.value = null
            snapshotState.clear()
        }
    }
}

enum class SnapshotPublishResult { SAVED, IDENTITY_UNAVAILABLE, SESSION_MISMATCH, STORAGE_FAILED }

internal class SubscriptionSnapshotState {
    private val mutableState = MutableStateFlow<SubscriptionSnapshot?>(null)
    val state: StateFlow<SubscriptionSnapshot?> = mutableState
    fun publish(snapshot: SubscriptionSnapshot) { mutableState.value = snapshot }
    fun clear() { mutableState.value = null }
}

internal fun persistSubscriptionSnapshot(
    write: () -> Boolean,
    onFailure: (Exception?) -> Unit,
): SnapshotPublishResult = try {
    if (write()) SnapshotPublishResult.SAVED
    else {
        onFailure(null)
        SnapshotPublishResult.STORAGE_FAILED
    }
} catch (e: Exception) {
    onFailure(e)
    SnapshotPublishResult.STORAGE_FAILED
}

internal fun clearSessionOnLogout(
    clearEncryptedSession: () -> Unit,
    onFailure: (Exception) -> Unit,
    clearMemory: () -> Unit,
) {
    try {
        clearEncryptedSession()
    } catch (e: Exception) {
        onFailure(e)
    } finally {
        clearMemory()
    }
}
