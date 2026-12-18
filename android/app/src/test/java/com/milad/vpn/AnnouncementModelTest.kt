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
        assertEquals(2, bundle.unreadCount)
        assertFalse(bundle.announcements[0].isRead)
        assertTrue(bundle.announcements[1].isRead)
    }

    @Test fun missingAnnouncementListIsAnEmptySnapshot() {
        val bundle = AnnouncementBundle.from(JSONObject("""{"unread_count":3}"""))
        assertTrue(bundle.announcements.isEmpty())
        assertEquals(0, bundle.unreadCount)
    }
}
