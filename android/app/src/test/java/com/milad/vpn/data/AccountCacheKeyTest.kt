package com.milad.vpn.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class AccountCacheKeyTest {
    @Test
    fun usernameNormalizationIsCaseInsensitiveAndTrimmed() {
        assertEquals(
            accountCachePreferenceKey("configs", "Milad"),
            accountCachePreferenceKey("configs", " milad "),
        )
    }

    @Test
    fun differentAccountsNeverShareCacheKeys() {
        assertNotEquals(
            accountCachePreferenceKey("account", "milad"),
            accountCachePreferenceKey("account", "sheyda"),
        )
        assertNotEquals(
            accountCachePreferenceKey("configs", "milad"),
            accountCachePreferenceKey("configs", "sheyda"),
        )
    }

    @Test
    fun preferenceKeyDoesNotExposeUsername() {
        val key = accountCachePreferenceKey("configs", "private-user")
        assertFalse(key.contains("private-user"))
        assertEquals(true, key.startsWith("configs_account_"))
    }
}
