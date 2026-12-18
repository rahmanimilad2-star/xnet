package com.milad.vpn

import com.milad.vpn.data.AnnouncementBundle
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnnouncementModelTest {
    @Test fun unreadCountIsDerivedFromAnnouncementReadFlags() {
        val bundle = AnnouncementBundle.from(JSONObject(
            """{"unread_count":99,"announcements":[
              {"id":1,"title":"New","body":"Unread","created_at":1000,"is_read":false},
              {"id":2,"title":"Old","body":"Read","created_at":900,"is_read":true},
              {"id":3,"title":"Missing flag","body":"Defaults unread","created_at":800}
            ]}"""
        ))
        assertEquals(3, bundle.announcements.size)
        assertEquals("server count includes unread announcements outside the first page", 99, bundle.unreadCount)
        assertFalse(bundle.announcements[0].isRead)
        assertTrue(bundle.announcements[1].isRead)
    }

    @Test fun missingServerUnreadCountFallsBackToLoadedReadFlags() {
        val bundle = AnnouncementBundle.from(JSONObject(
            """{"announcements":[
              {"id":1,"title":"New","body":"Unread","created_at":1000,"is_read":false},
              {"id":2,"title":"Old","body":"Read","created_at":900,"is_read":true}
            ]}"""
        ))
        assertEquals(1, bundle.unreadCount)
    }

    @Test fun missingAnnouncementListIsAnEmptySnapshot() {
        val bundle = AnnouncementBundle.from(JSONObject("""{"unread_count":3}"""))
        assertTrue(bundle.announcements.isEmpty())
        assertEquals(0, bundle.unreadCount)
    }

    @Test fun temporaryHiddenConfigsStayOutOfTheListAndChangeTheEffectiveVersion() {
        val configs = listOf(
            com.milad.vpn.data.VpnConfig(1, "One", "NL", "vless", 1, "{}"),
            com.milad.vpn.data.VpnConfig(2, "Two", "DE", "vless", 2, "{}"),
        )
        val source = com.milad.vpn.data.ConfigBundle(configs, "backend-version", 300)
        val filtered = source.filteredForDevice(setOf(2L))

        assertEquals(listOf(1L), filtered.configs.map { it.id })
        assertEquals("backend-version", filtered.sourceVersion)
        assertEquals("backend-version:local-hidden:2", filtered.version)
        assertEquals(
            filtered.version,
            source.filteredForDevice(setOf(2L)).version,
            "the local filter fingerprint must be stable across refreshes",
        )
        assertEquals("backend-version", source.filteredForDevice(emptySet()).version)
    }
}
