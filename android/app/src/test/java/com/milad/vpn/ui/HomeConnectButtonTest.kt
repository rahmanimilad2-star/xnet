package com.milad.vpn.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** Unit tests for the glassy home connect pill formatters (v4.3.14): the
 * connection timer and the live upload/download speeds. Digits follow the
 * app language: Persian digits in Persian, Latin digits in English. */
class HomeConnectButtonTest {

    @Test
    fun `timer under one hour is MM SS with two digits per segment`() {
        val connectedSince = System.currentTimeMillis() - 225_000L
        assertEquals("03:45", formatConnectionDuration(connectedSince, english = true))
        assertEquals("۰۳:۴۵", formatConnectionDuration(connectedSince, english = false))
    }

    @Test
    fun `timer from one hour is HH MM SS with two digits per segment`() {
        val connectedSince = System.currentTimeMillis() - 3_825_000L
        assertEquals("01:03:45", formatConnectionDuration(connectedSince, english = true))
        assertEquals("۰۱:۰۳:۴۵", formatConnectionDuration(connectedSince, english = false))
    }

    @Test
    fun `timer without a start is zero`() {
        assertEquals("00:00", formatConnectionDuration(null, english = true))
        assertEquals("۰۰:۰۰", formatConnectionDuration(null, english = false))
    }

    @Test
    fun `speed below one megabyte per second uses KB per second`() {
        assertEquals("450 KB/s", formatSpeedBytesPerSecond(450 * 1024L, english = true))
        assertEquals("۴۵۰ KB/s", formatSpeedBytesPerSecond(450 * 1024L, english = false))
        assertEquals("0 KB/s", formatSpeedBytesPerSecond(0L, english = true))
        assertEquals("۰ KB/s", formatSpeedBytesPerSecond(0L, english = false))
    }

    @Test
    fun `speed at or above one megabyte per second uses MB per second`() {
        val onePointTwoMbPerSecond = (1.2 * 1024 * 1024).toLong()
        assertEquals("1.2 MB/s", formatSpeedBytesPerSecond(onePointTwoMbPerSecond, english = true))
        assertEquals("۱٫۲ MB/s", formatSpeedBytesPerSecond(onePointTwoMbPerSecond, english = false))
        assertEquals("1 MB/s", formatSpeedBytesPerSecond(1024 * 1024L, english = true))
        assertEquals("۱ MB/s", formatSpeedBytesPerSecond(1024 * 1024L, english = false))
    }
}
