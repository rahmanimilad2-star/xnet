package com.milad.vpn.ui

import com.milad.vpn.data.VpnConfig
import org.junit.Assert.assertEquals
import org.junit.Test

class SubscriptionRefreshDiffTest {
    private fun config(
        id: Long,
        name: String,
        address: String = "edge.example",
        country: String = "DE",
    ) = VpnConfig(
        id = id,
        name = name,
        country = country,
        protocol = "vless",
        priority = 0,
        outbound = """{"protocol":"vless","settings":{"vnext":[{"address":"$address","port":443}]}}""",
    )

    @Test
    fun identicalSubscriptionIsNotReportedAsChanged() {
        val old = config(1, "Server")
        val fresh = config(99, "Server")
        assertEquals(0, countChangedSubscriptionConfigs(listOf(old), listOf(fresh)))
    }

    @Test
    fun addedAndRemovedServersAreCounted() {
        val old = listOf(config(1, "Old"))
        val fresh = listOf(config(2, "New", address = "new.example"))
        assertEquals(1, countChangedSubscriptionConfigs(old, fresh))
    }

    @Test
    fun metadataChangesAreCountedEvenWhenOutboundIsStable() {
        val old = config(1, "Old", country = "DE")
        val fresh = config(2, "New", country = "NL")
        assertEquals(1, countChangedSubscriptionConfigs(listOf(old), listOf(fresh)))
    }
}
