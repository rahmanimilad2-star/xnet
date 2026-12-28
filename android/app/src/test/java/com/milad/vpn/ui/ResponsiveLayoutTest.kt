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

class WindowClassMatrixTest {
    @org.junit.Test fun matrix() {
        org.junit.Assert.assertEquals(XnetWindowClass.Compact, xnetWindowClass(320))
        org.junit.Assert.assertEquals(XnetWindowClass.Compact, xnetWindowClass(412))
        org.junit.Assert.assertEquals(XnetWindowClass.Medium, xnetWindowClass(600))
        org.junit.Assert.assertEquals(XnetWindowClass.Expanded, xnetWindowClass(800 + 40))
        org.junit.Assert.assertEquals(XnetWindowClass.Expanded, xnetWindowClass(1280))
    }
}
