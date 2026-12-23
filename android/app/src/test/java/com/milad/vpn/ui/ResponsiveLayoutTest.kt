package com.milad.vpn.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResponsiveLayoutTest {
    @Test
    fun compactPhonesUseCondensedLayout() {
        assertTrue(isCompactLayout(widthDp = 360, heightDp = 800, fontScale = 1.0f))
        assertTrue(isCompactLayout(widthDp = 400, heightDp = 720, fontScale = 1.0f))
    }

    @Test
    fun largePhonesKeepStandardLayout() {
        assertFalse(isCompactLayout(widthDp = 393, heightDp = 820, fontScale = 1.0f))
    }

    @Test
    fun enlargedSystemFontsEnableCompactSpacingWithoutChangingFontScale() {
        assertTrue(isCompactLayout(widthDp = 393, heightDp = 820, fontScale = 1.2f))
    }
}
