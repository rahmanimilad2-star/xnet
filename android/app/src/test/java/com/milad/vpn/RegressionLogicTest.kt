package com.milad.vpn

import com.milad.vpn.data.AppVersionInfo
import com.milad.vpn.data.SubscriptionItemUsage
import com.milad.vpn.data.sanitizeDiagnostic
import com.milad.vpn.data.VpnConfig
import com.milad.vpn.ui.cleanServerCountry
import com.milad.vpn.ui.cleanServerDisplayName
import com.milad.vpn.ui.serverLocation
import com.milad.vpn.ui.remainingVolumeFraction
import com.milad.vpn.ui.serverKey
import com.milad.vpn.vpn.ServerSelector
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RegressionLogicTest {
    @Test fun modelCompatibilityFieldsRemainAvailable() {
        val version = AppVersionInfo.from(
            JSONObject("""{"latest_version":"4.2.5","latest_version_code":91}""")
        )
        assertEquals("4.2.5", version.latestVersion)
        assertEquals(91, version.latestVersionCode)
        assertEquals("https://t.me/xnet3", version.channelUrl)
        val update = AppVersionInfo.from(
            JSONObject(
                """{"latest_version":"4.3.2","latest_version_code":98,"mandatory":false,
                    "universal":{"url":"https://example.com/XNET-Stable-4.3.2.apk","sha256":"abc","size_bytes":100},
                    "lite":{"url":"https://example.com/XNET-Lite-arm64-4.3.2.apk","sha256":"def","size_bytes":50},
                    "notes":"speed"}"""
            )
        )
        assertTrue(update.isNewerThan(97))
        assertFalse(update.isNewerThan(98))
        assertEquals("lite", update.artifactFor(listOf("arm64-v8a"))?.first)
        assertEquals("universal", update.artifactFor(listOf("x86_64"))?.first)
        assertEquals(50L, update.artifactFor(listOf("arm64-v8a"))?.second?.sizeBytes)

        val usage = SubscriptionItemUsage(
            id = 1,
            name = "location",
            uploadBytes = 10,
            downloadBytes = 20,
            totalBytes = 100,
            expireAt = System.currentTimeMillis() + 86_400_000L,
            updatedAt = null,
        )
        assertEquals(30L, usage.usedBytes)
        assertEquals(100L, usage.totalBytes)
        assertEquals(usage.expireAt, usage.expiryDate)
        assertEquals(1, usage.daysLeft)
        assertTrue(usage.isActive)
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
    @Test fun splitTunnelBypassPlanChangesWhenPackageAdded() {
        val bypassEmpty = ServerSelector.splitTunnelPlan("bypass_selected", emptySet(), "com.milad.vpn")
        val bypassOne = ServerSelector.splitTunnelPlan("bypass_selected", setOf("com.bmi.hamrahbank"), "com.milad.vpn")
        assertNotEquals(bypassEmpty, bypassOne)
        assertTrue(bypassOne.disallowed.contains("com.bmi.hamrahbank"))
        assertEquals(bypassOne, ServerSelector.splitTunnelPlan("bypass_selected", setOf("com.bmi.hamrahbank"), "com.milad.vpn"))
    }

    @Test fun serverDisplayNameHidesUpstreamMetadata() {
        assertEquals("Netherlands", cleanServerDisplayName("🇳🇱 NETHERLANDS || TUNNEL", "Netherlands"))
        assertEquals("سرور XNET", cleanServerDisplayName("حجم باقی‌مانده: 14.69 GB subscription · VLESS"))
        assertEquals("سرور XNET", cleanServerDisplayName("USERNAME : xnetfree"))
        assertEquals("سرور XNET", cleanServerDisplayName("91.18 GB | 92 DAY"))
    }

    @Test fun serverDisplayNameStripsSensitiveUpstreamText() {
        // Persian digits: quota/days written in Persian script are still stripped.
        assertEquals("سرور XNET", cleanServerDisplayName("حجم باقی‌مانده: ۱۴.۶۹ گیگ · ۹۲ روز"))
        assertEquals("Germany", cleanServerDisplayName("Germany ۱۴۰۳/۰۱/۰۱"))
        // Email, UUID, IP, dates and tokens never survive into a display name.
        assertEquals("Frankfurt", cleanServerDisplayName("Frankfurt user@example.com"))
        assertEquals(
            "Amsterdam",
            cleanServerDisplayName("Amsterdam 123e4567-e89b-12d3-a456-426614174000"),
        )
        assertEquals("Helsinki", cleanServerDisplayName("Helsinki 185.10.20.30:443"))
        assertEquals("London", cleanServerDisplayName("London [2001:db8::1]:8443"))
        assertEquals("Paris", cleanServerDisplayName("Paris expires 2027-01-15"))
        assertEquals("Toronto", cleanServerDisplayName("Toronto 15/01/2027"))
        assertEquals(
            "Zurich",
            cleanServerDisplayName("Zurich token=abcdef0123456789abcdef0123456789"),
        )
        assertEquals(
            "Istanbul",
            cleanServerDisplayName("Istanbul eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.signaturepart"),
        )
        assertEquals("سرور XNET", cleanServerDisplayName("user@example.com 10.0.0.1"))
        // Unknown cities prove the sanitizer itself works; known-city extraction
        // must not be what hides a UUID/handle/host from the user.
        assertEquals("Oslo", cleanServerDisplayName("Oslo {123E4567-E89B-12D3-A456-426614174000}"))
        assertEquals("Oslo", cleanServerDisplayName("Oslo @xnetfree"))
        assertEquals("Oslo", cleanServerDisplayName("Oslo node.example.com:443/sub"))
        assertEquals("Oslo", cleanServerDisplayName("Oslo token=\"abcdef0123456789\""))
        assertEquals("سرور XNET", cleanServerDisplayName("حجم باقی‌مانده: ۱۴٫۶۹ گیگ · ۹۲ روز"))
        assertEquals("سرور XNET", cleanServerDisplayName("14.69 GB remaining"))
        assertEquals("سرور XNET", cleanServerDisplayName("92 days left"))
    }

    @Test fun serverLocationOnlyShowsLocationAndFlag() {
        assertEquals("هلند", serverLocation("Subscription 14.69 GB", "NL").title)
        assertEquals("", serverLocation("Subscription 14.69 GB", "NL").subtitle)
        assertEquals("آمستردام", serverLocation("Amsterdam subscription", "NL").title)
        assertEquals("🇳🇱", serverLocation("Subscription", "Netherlands").flag)
        assertEquals("فرانکفورت", serverLocation("🇩🇪 Frankfurt subscription", "").title)
        assertEquals("آلمان", serverLocation("🇩🇪 Frankfurt subscription", "").subtitle)
        assertEquals("لوکیشن XNET", serverLocation("Subscription 92 days", "").title)
        assertFalse(serverLocation("سابسکریپشن آمستردام", "NL").title.contains("سابسکریپشن"))
        assertEquals("آمریکا Muse", serverLocation("USA Muse subscription 14.69 GB 92 days", "US").title)
        assertEquals("🇺🇸", serverLocation("Muse", "US").flag)
        assertEquals("فرانکفورت Premium", serverLocation("Frankfurt Premium username: milad token=secretvalue", "DE").title)
        assertEquals("آمریکا Muse", serverLocation("آمریکا Muse حجم باقی‌مانده ۱۰ گیگ ۳۰ روز", "").title)
        assertFalse(serverLocation("USA Muse user@example.com 185.10.20.30", "US").title.contains("@"))
    }

    @Test fun serverCountryIsSanitized() {
        assertEquals("Germany", cleanServerCountry("Germany"))
        assertEquals("DE", cleanServerCountry("DE"))
        assertEquals("آلمان", cleanServerCountry("آلمان"))
        assertEquals("", cleanServerCountry("user@example.com"))
        assertEquals("", cleanServerCountry("185.10.20.30"))
        assertEquals("", cleanServerCountry("123e4567-e89b-12d3-a456-426614174000"))
        assertEquals("", cleanServerCountry("2027-01-15"))
        assertEquals("", cleanServerCountry("token=abcdef0123456789abcdef"))
        assertEquals("", cleanServerCountry("۱۴.۶۹ گیگ"))
    }

    @Test fun serverKeyIsStableAndLeaksNothing() {
        val a = VpnConfig(7, "A", "DE", "vless", 1, "{\"id\":\"secret-uuid-value\"}")
        val same = VpnConfig(7, "renamed", "NL", "vless", 9, "{\"id\":\"secret-uuid-value\"}")
        val other = VpnConfig(7, "A", "DE", "vless", 1, "{\"id\":\"different-value\"}")
        assertEquals(serverKey(a), serverKey(same))
        assertFalse(serverKey(a) == serverKey(other))
        assertFalse(serverKey(a).contains("secret"))
        assertTrue(serverKey(a).startsWith("7:"))
    }

    @Test fun diagnosticsRedactLongSecrets() {
        val clean = sanitizeDiagnostic("token abcdefghijklmnopqrstuvwxyz0123456789 failed")
        assertFalse(clean.contains("abcdefghijklmnopqrstuvwxyz"))
        assertTrue(clean.contains("[redacted]"))
    }

    @Test fun remainingVolumeFractionIsClamped() {
        assertEquals(0.5f, remainingVolumeFraction(40L, 80L), 0.0001f)
        assertEquals(1f, remainingVolumeFraction(90L, 80L), 0.0001f)
        assertEquals(0f, remainingVolumeFraction(-5L, 80L), 0.0001f)
        assertEquals(0f, remainingVolumeFraction(40L, 0L), 0.0001f)
        assertEquals(0f, remainingVolumeFraction(0L, 80L), 0.0001f)
    }
}
