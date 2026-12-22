package com.milad.vpn.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class AccountTypeTest {
    @Test
    fun parsesFreeAccountTypeAndPreservesItInCacheJson() {
        val account = Account.from(
            JSONObject()
                .put("username", "free-user")
                .put("status", "ACTIVE")
                .put("account_type", "free"),
        )

        assertEquals("free", account.accountType)
        assertEquals("free", Account.from(account.toJson()).accountType)
    }

    @Test
    fun parsesPaidAccountType() {
        val account = Account.from(
            JSONObject()
                .put("username", "paid-user")
                .put("status", "ACTIVE")
                .put("account_type", "paid"),
        )

        assertEquals("paid", account.accountType)
    }

    @Test
    fun oldServerPayloadDefaultsToUnknown() {
        val account = Account.from(
            JSONObject()
                .put("username", "legacy-user")
                .put("status", "ACTIVE"),
        )

        assertEquals("unknown", account.accountType)
    }
}
