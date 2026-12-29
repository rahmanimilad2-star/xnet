package com.milad.vpn.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CacheRefreshTest {
    private val cached = listOf(VpnConfig(1, "cached", "DE", "vless", 0, "{}"))
    private val fresh = listOf(VpnConfig(2, "fresh", "US", "vless", 0, "{}"))

    @Test fun emptyResponseKeepsLastValidCache() {
        assertFalse(shouldReplaceCachedConfigs(cached, emptyList()))
    }
    @Test fun validResponseReplacesCache() {
        assertTrue(shouldReplaceCachedConfigs(cached, fresh))
        assertTrue(shouldReplaceCachedConfigs(emptyList(), fresh))
    }
    @Test fun explicitDenialMayClearCache() {
        assertTrue(shouldReplaceCachedConfigs(cached, emptyList(), allowEmpty = true))
    }
}
