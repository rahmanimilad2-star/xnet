package com.milad.vpn

import com.milad.vpn.data.Account
import com.milad.vpn.data.SnapshotFreshness
import com.milad.vpn.data.SubscriptionItemUsage
import com.milad.vpn.data.SubscriptionSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubscriptionSnapshotTest {
    private fun snapshot() = SubscriptionSnapshot(
        account = Account(
            username = "xnet-user", status = "ACTIVE", statusMessage = "Active", quotaBytes = 1024,
            unlimited = false, usedBytes = 256, uploadBytes = 100, downloadBytes = 156,
            remainingBytes = 768, expiresAt = 1_900_000_000_000, daysLeft = 12,
            usageSyncedAt = 1_700_000_000_000,
            subscriptionUserinfo = com.milad.vpn.data.SubscriptionUserinfo(256, 1024, false, 768, 1_900_000_000_000, 12, 1_700_000_000_000),
            subscriptionUsage = com.milad.vpn.data.SubscriptionUsage(1024, 256, 768, false),
            id = 42,
        ),
        subscriptions = listOf(SubscriptionItemUsage(7, "Primary", 100, 156, 1024, 1_900_000_000_000, 1_700_000_000_000)),
        fetchedAtMillis = 1_700_000_100_000,
    )

    @Test fun snapshotPayloadRoundTripsAllDisplayFields() {
        val original = snapshot()
        val restored = SubscriptionSnapshot.from(original.toJson())
        assertEquals(original, restored)
    }

    @Test fun snapshotBelongsOnlyToMatchingUserAndBackendId() {
        val value = snapshot()
        assertTrue(value.belongsTo("xnet-user", 42))
        assertFalse(value.belongsTo("another-user", 42))
        assertFalse(value.belongsTo("xnet-user", 43))
    }

    @Test fun cachedSnapshotIsStaleUntilBackendConfirmsItAndWhenTooOld() {
        val value = snapshot()
        val now = value.fetchedAtMillis + 60_000
        assertEquals(SnapshotFreshness.STALE, value.freshness(now, null))
        assertEquals(SnapshotFreshness.STALE, value.freshness(now, false))
        assertEquals(SnapshotFreshness.FRESH, value.freshness(now, true))
        assertEquals(SnapshotFreshness.STALE, value.freshness(value.fetchedAtMillis + 61L * 60_000L, true))
        assertEquals(SnapshotFreshness.STALE, value.freshness(value.fetchedAtMillis - 1, true))
    }
}
