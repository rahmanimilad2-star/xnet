package com.milad.vpn

import com.milad.vpn.data.SnapshotPublishResult
import com.milad.vpn.data.Account
import com.milad.vpn.data.SubscriptionSnapshot
import com.milad.vpn.data.SubscriptionSnapshotState
import com.milad.vpn.data.clearSessionOnLogout
import com.milad.vpn.data.persistSubscriptionSnapshot
import com.milad.vpn.ui.ProbeGate
import com.milad.vpn.vpn.ServerSelector
import java.security.GeneralSecurityException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubscriptionConnectionPolicyTest {
    @Test fun snapshotStorageFailureIsReportedWithoutEscaping() {
        val result = persistSubscriptionSnapshot(
            write = { throw IllegalStateException("serialization failed") },
            onFailure = {},
        )
        assertEquals(SnapshotPublishResult.STORAGE_FAILED, result)
    }

    @Test fun snapshotEncryptionFailureIsReportedWithoutEscaping() {
        val result = persistSubscriptionSnapshot(
            write = { throw GeneralSecurityException("keystore unavailable") },
            onFailure = {},
        )
        assertEquals(SnapshotPublishResult.STORAGE_FAILED, result)
    }

    @Test fun logoutClearsSnapshotStateEvenWhenEncryptedStorageClearFails() {
        val state = SubscriptionSnapshotState()
        val snapshot = SubscriptionSnapshot(
            account = Account("owner", "ACTIVE", "Active", 0L, true, 0L, 0L, 0L, null, null, null, null),
            subscriptions = emptyList(),
            fetchedAtMillis = 123L,
        )
        state.publish(snapshot)
        assertEquals(snapshot, state.state.value)
        var failureLogged = false
        clearSessionOnLogout(
            clearEncryptedSession = { throw IllegalStateException("storage failure") },
            onFailure = { failureLogged = true },
            clearMemory = { state.clear() },
        )
        assertTrue(failureLogged)
        assertEquals(null, state.state.value)
    }

    @Test fun explicitBackendDenialNeverUsesCachedConfigs() {
        for (code in listOf("BLOCKED", "EXPIRED", "QUOTA_EXCEEDED", "NO_CONFIG")) {
            assertEquals(ServerSelector.RefreshFailureAction.DENY, ServerSelector.refreshFailureAction(code, true))
        }
        assertEquals(ServerSelector.RefreshFailureAction.LOGOUT, ServerSelector.refreshFailureAction("UNAUTHORIZED", true))
    }

    @Test fun snapshotWriteFailureDoesNotStopVpnRefreshButIdentityMismatchDoes() {
        assertFalse(ServerSelector.mustStopForSnapshotResult(SnapshotPublishResult.STORAGE_FAILED))
        assertFalse(ServerSelector.mustStopForSnapshotResult(SnapshotPublishResult.IDENTITY_UNAVAILABLE))
        assertTrue(ServerSelector.mustStopForSnapshotResult(SnapshotPublishResult.SESSION_MISMATCH))
    }

    @Test fun transientNetworkFailureIsDistinctAndUsesOnlyExistingCachePolicy() {
        assertEquals(ServerSelector.RefreshFailureAction.USE_CACHE, ServerSelector.refreshFailureAction("NETWORK", true))
        assertEquals(ServerSelector.RefreshFailureAction.STOP, ServerSelector.refreshFailureAction("NETWORK", false))
        assertEquals(ServerSelector.RefreshFailureAction.DENY, ServerSelector.refreshFailureAction("EXPIRED", true))
    }

    @Test fun probeGateAllowsOnlyOneConcurrentProbe() {
        val gate = ProbeGate()
        val executor = Executors.newFixedThreadPool(8)
        val ready = CountDownLatch(8)
        val release = CountDownLatch(1)
        val active = AtomicInteger()
        val peak = AtomicInteger()
        val accepted = AtomicInteger()
        repeat(8) {
            executor.submit {
                ready.countDown()
                release.await()
                if (gate.acquire()) {
                    accepted.incrementAndGet()
                    val now = active.incrementAndGet()
                    peak.updateAndGet { old -> maxOf(old, now) }
                    Thread.sleep(20)
                    active.decrementAndGet()
                    gate.release()
                }
            }
        }
        assertTrue(ready.await(2, TimeUnit.SECONDS))
        release.countDown()
        executor.shutdown()
        assertTrue(executor.awaitTermination(3, TimeUnit.SECONDS))
        assertEquals(1, accepted.get())
        assertEquals(1, peak.get())
        assertTrue(gate.acquire())
        gate.release()
    }
}
