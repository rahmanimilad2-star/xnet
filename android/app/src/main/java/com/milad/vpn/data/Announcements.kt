package com.milad.vpn.data

import org.json.JSONObject

/** Plain-text announcement returned by the authenticated XNET API. */
data class Announcement(
    val id: Long,
    val title: String,
    val body: String,
    val createdAt: Long,
    val isRead: Boolean,
) {
    companion object {
        fun from(j: JSONObject) = Announcement(
            id = j.getLong("id"),
            title = j.optString("title"),
            body = j.optString("body"),
            createdAt = j.optLong("created_at"),
            isRead = j.optBoolean("is_read", false),
        )
    }
}

/** A cached snapshot; unread count is derived from the same list to avoid badge drift. */
data class AnnouncementBundle(
    val announcements: List<Announcement>,
    val serverUnreadCount: Int? = null,
) {
    val unreadCount: Int
        get() = serverUnreadCount?.coerceAtLeast(0) ?: announcements.count { !it.isRead }

    companion object {
        fun from(j: JSONObject): AnnouncementBundle {
            val arr = j.optJSONArray("announcements") ?: return AnnouncementBundle(emptyList(), 0)
            val list = (0 until arr.length()).map { Announcement.from(arr.getJSONObject(it)) }
            val unread = if (j.has("unread_count")) j.optInt("unread_count").coerceAtLeast(0) else null
            return AnnouncementBundle(list, unread)
        }
    }
}
