package com.milad.vpn.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ManualSubscriptionMergeTest {
    private fun config(
        id: Long,
        name: String,
        country: String = "DE",
        priority: Int = 0,
        address: String = "edge.example",
    ) = VpnConfig(
        id = id,
        name = name,
        country = country,
        protocol = "vless",
        priority = priority,
        outbound = """{"protocol":"vless","settings":{"vnext":[{"address":"$address","port":443}]}}""",
    )

    @Test
    fun sameOutboundKeepsStableIdAndRefreshesMetadata() {
        val old = config(41, "Old name", country = "DE", priority = 1)
        val fresh = config(99, "New name", country = "NL", priority = 8)

        val (retained, stored) = mergeManualSubscriptionConfigs(
            current = listOf(old),
            previousSubscriptionIds = setOf(old.id),
            otherSubscriptionIds = emptySet(),
            incoming = listOf(fresh),
        )

        assertEquals(41L, stored.single().id)
        assertEquals("New name", stored.single().name)
        assertEquals("NL", stored.single().country)
        assertEquals(8, stored.single().priority)
        assertEquals(stored, retained)
    }

    @Test
    fun removedConfigsOwnedOnlyByThisSubscriptionAreDropped() {
        val oldA = config(1, "A", address = "a.example")
        val oldB = config(2, "B", address = "b.example")
        val unrelated = config(3, "Manual", address = "manual.example")
        val fresh = config(4, "A updated", address = "a.example")

        val (retained, stored) = mergeManualSubscriptionConfigs(
            current = listOf(oldA, oldB, unrelated),
            previousSubscriptionIds = setOf(1L, 2L),
            otherSubscriptionIds = emptySet(),
            incoming = listOf(fresh),
        )

        assertEquals(listOf(1L), stored.map { it.id })
        assertEquals(setOf(1L, 3L), retained.map { it.id }.toSet())
    }

    @Test
    fun configsSharedWithAnotherSubscriptionAreRetained() {
        val shared = config(7, "Shared", address = "shared.example")
        val fresh = config(8, "New", address = "new.example")

        val (retained, _) = mergeManualSubscriptionConfigs(
            current = listOf(shared),
            previousSubscriptionIds = setOf(7L),
            otherSubscriptionIds = setOf(7L),
            incoming = listOf(fresh),
        )

        assertTrue(retained.any { it.id == 7L && it.name == "Shared" })
        assertTrue(retained.any { it.id == 8L && it.name == "New" })
    }

    @Test
    fun accountConfigWinsWhenGuestImportedSameOutboundAndUniqueGuestConfigsRemain() {
        val account = config(10, "Account location", country = "US", address = "same.example")
        val guestDuplicate = config(90, "Guest copy", country = "US", address = "same.example")
        val guestOnly = config(91, "Guest-only location", country = "NL", address = "guest.example")

        val merged = mergeServerAndManualConfigs(
            serverConfigs = listOf(account),
            manualConfigs = listOf(guestDuplicate, guestOnly),
        )

        assertEquals(listOf(10L, 91L), merged.map { it.id })
        assertEquals("Account location", merged.first().name)
    }

    @Test
    fun accountAndGuestOutboundsWithDifferentJsonKeyOrderAreDeduplicated() {
        val account = VpnConfig(
            id = 12,
            name = "Account location",
            country = "US",
            protocol = "vless",
            priority = 1,
            outbound = """{"protocol":"vless","settings":{"vnext":[{"address":"same.example","port":443}]}}""",
        )
        val guest = VpnConfig(
            id = 92,
            name = "Guest duplicate",
            country = "US",
            protocol = "vless",
            priority = 1,
            outbound = """{ "settings" : { "vnext" : [ { "port":443, "address":"same.example" } ] }, "protocol":"vless" }""",
        )

        val merged = mergeServerAndManualConfigs(listOf(account), listOf(guest))

        assertEquals(1, merged.size)
        assertEquals(12L, merged.single().id)
    }

    @Test
    fun duplicateOutboundsInsideAccountAndGuestListsAreShownOnlyOnce() {
        val first = config(1, "First", address = "same.example")
        val second = config(2, "Second", address = "same.example")
        val guest = config(3, "Guest", address = "same.example")

        val merged = mergeServerAndManualConfigs(
            serverConfigs = listOf(first, second),
            manualConfigs = listOf(guest),
        )

        assertEquals(1, merged.size)
        assertEquals(1L, merged.single().id)
    }
}
