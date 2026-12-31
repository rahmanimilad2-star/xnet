package com.milad.vpn.ui

import com.milad.vpn.data.VpnConfig
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PreparedServersTest {
    private fun config(
        id: Long,
        name: String,
        country: String,
        priority: Int = 0,
        outbound: String = """{"id":"secret-$id"}""",
    ) = VpnConfig(id, name, country, "vless", priority, outbound)

    @Test
    fun prepareDeduplicatesAndPrecomputesSafePresentation() {
        val america = config(1, "🇺🇸 United States Muse subscription 20 GB", "US")
        val prepared = prepareServers(
            listOf(
                america,
                america.copy(name = "duplicate"),
                config(2, "Frankfurt Premium", "DE"),
            ),
            english = false,
        )

        assertTrue(prepared.ready)
        assertEquals(2, prepared.items.size)
        assertEquals("آمریکا Muse", prepared.items[0].location.title)
        assertEquals("US", prepared.items[0].location.countryCode)
        assertTrue(prepared.items[0].searchText.contains("muse"))
        assertFalse(prepared.items[0].key.contains("secret"))
        assertEquals(prepared.items[0].key, prepareServers(listOf(america), false).items[0].key)
    }

    @Test
    fun filterUsesPrecomputedSearchAndSortKeys() {
        val prepared = prepareServers(
            listOf(
                config(1, "Frankfurt Premium", "DE", priority = 2),
                config(2, "United States Muse", "US", priority = 1),
                config(3, "Amsterdam Fast", "NL", priority = 3),
            ),
            english = true,
        ).items

        assertEquals(
            listOf(2L),
            filterPreparedServers(prepared, "muse", ServerSort.DEFAULT, emptySet(), emptyMap())
                .map { it.config.id },
        )
        assertEquals(
            listOf(3L, 1L, 2L),
            filterPreparedServers(
                prepared,
                "",
                ServerSort.FASTEST,
                emptySet(),
                mapOf(prepared[0].key to 80L, prepared[2].key to 20L),
            ).map { it.config.id },
        )
        assertEquals(
            2L,
            filterPreparedServers(
                prepared,
                "",
                ServerSort.FAVORITES,
                setOf(prepared[1].legacyKey),
                emptyMap(),
            ).first().config.id,
        )
        assertEquals(
            listOf(3L, 1L, 2L),
            filterPreparedServers(prepared, "", ServerSort.NAME, emptySet(), emptyMap())
                .map { it.config.id },
        )
    }

    @Test
    fun chipFiltersUsePingFavoritesAndSharedName() {
        val prepared = prepareServers(
            listOf(
                config(1, "Frankfurt Premium", "DE", priority = 2),
                config(2, "United States Muse", "US", priority = 1),
                config(3, "Amsterdam Fast", "NL", priority = 3),
                config(4, "Oslo - اشتراکی", "NO", priority = 4),
            ),
            english = true,
        ).items
        val pings = mapOf(
            prepared[0].key to 80L,
            prepared[1].key to 30L,
            prepared[2].key to 20L,
        )
        assertEquals(
            listOf(3L, 2L, 1L),
            applyServerFilter(prepared, ServerFilter.RECOMMENDED, emptySet(), pings).map { it.config.id },
        )
        assertEquals(
            listOf(1L, 2L, 3L),
            applyServerFilter(prepared, ServerFilter.RECOMMENDED, emptySet(), emptyMap()).map { it.config.id },
        )
        assertEquals(
            listOf(2L, 3L),
            applyServerFilter(prepared, ServerFilter.GAMING, emptySet(), pings).map { it.config.id },
        )
        assertEquals(
            listOf(2L),
            applyServerFilter(prepared, ServerFilter.FAVORITES, setOf(prepared[1].key), pings).map { it.config.id },
        )
        assertEquals(
            listOf(1L, 2L, 3L),
            applyServerFilter(prepared, ServerFilter.STATIC_IP, emptySet(), pings).map { it.config.id },
        )
        assertEquals(
            listOf(1L, 2L, 3L, 4L),
            applyServerFilter(prepared, ServerFilter.ALL, emptySet(), pings).map { it.config.id },
        )
    }

    @Test
    fun vpnConfigParsesLoadPercent() {
        val withLoad = VpnConfig.from(
            JSONObject(
                """{"id":1,"name":"Test","country":"DE","protocol":"vless","priority":0,"outbound":{},"load_percent":28.5}""",
            ),
        )
        assertEquals(28.5, withLoad.loadPercent!!, 0.0)
        assertEquals(28.5, withLoad.toJson().optDouble("load_percent"), 0.0)
        val withoutLoad = VpnConfig.from(
            JSONObject(
                """{"id":2,"name":"Test","country":"DE","protocol":"vless","priority":0,"outbound":{}}""",
            ),
        )
        assertEquals(null, withoutLoad.loadPercent)
        val nullLoad = VpnConfig.from(
            JSONObject(
                """{"id":3,"name":"Test","country":"DE","protocol":"vless","priority":0,"outbound":{},"load_percent":null}""",
            ),
        )
        assertEquals(null, nullLoad.loadPercent)
    }
}
