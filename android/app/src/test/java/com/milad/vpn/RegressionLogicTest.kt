package com.milad.vpn

import com.milad.vpn.data.PurchaseMath
import com.milad.vpn.data.sanitizeDiagnostic
import com.milad.vpn.ui.cleanServerDisplayName
import com.milad.vpn.vpn.ServerSelector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RegressionLogicTest {
    @Test fun purchaseMathClampsAndPrices() {
        assertEquals(5, PurchaseMath.normalizeVolume(1))
        assertEquals(40, PurchaseMath.normalizeVolume(41))
        assertEquals(200, PurchaseMath.normalizeVolume(999))
        assertEquals(600_000L, PurchaseMath.priceToman(40, 15_000))
        assertTrue(PurchaseMath.isValid(75, 90))
        assertFalse(PurchaseMath.isValid(12, 30))
        assertFalse(PurchaseMath.isValid(50, 45))
    }

    @Test fun splitTunnelNeverMixesAllowedAndDisallowed() {
        val only = ServerSelector.splitTunnelPlan("only_selected", setOf("com.a", "com.milad.vpn", "bad pkg"), "com.milad.vpn")
        assertEquals(listOf("com.a"), only.allowed)
        assertTrue(only.disallowed.isEmpty())
        val bypass = ServerSelector.splitTunnelPlan("bypass_selected", setOf("com.a"), "com.milad.vpn")
        assertEquals(listOf("com.milad.vpn", "com.a"), bypass.disallowed)
        val emptyOnly = ServerSelector.splitTunnelPlan("only_selected", emptySet(), "com.milad.vpn")
        assertEquals(listOf("com.milad.vpn"), emptyOnly.disallowed)
    }

    @Test fun serverDisplayNameHidesUpstreamMetadata() {
        assertEquals("Netherlands", cleanServerDisplayName("🇳🇱 NETHERLANDS || TUNNEL", "Netherlands"))
        assertEquals("سرور XNET", cleanServerDisplayName("حجم باقی‌مانده: 14.69 GB subscription · VLESS"))
        assertEquals("سرور XNET", cleanServerDisplayName("USERNAME : xnetfree"))
        assertEquals("سرور XNET", cleanServerDisplayName("91.18 GB | 92 DAY"))
    }

    @Test fun diagnosticsRedactLongSecrets() {
        val clean = sanitizeDiagnostic("token abcdefghijklmnopqrstuvwxyz0123456789 failed")
        assertFalse(clean.contains("abcdefghijklmnopqrstuvwxyz"))
        assertTrue(clean.contains("[redacted]"))
    }
}
