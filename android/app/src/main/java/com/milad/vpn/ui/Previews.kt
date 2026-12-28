package com.milad.vpn.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

@Composable
private fun PreviewScaffold(dark: Boolean, english: Boolean) {
    AppTheme(darkTheme = dark) {
        CompositionLocalProvider(LocalLayoutDirection provides if (english) LayoutDirection.Ltr else LayoutDirection.Rtl) {
            Column(Modifier.padding(16.dp)) {
                Text(if (english) "Download, install, connect" else "دانلود کن، نصب کن، وصل شو")
                Text(if (english) "Support @rahmani208" else "پشتیبانی @rahmani208", color = accentText())
            }
        }
    }
}

@Preview(name = "320 fa dark", widthDp = 320, heightDp = 640, fontScale = 1.0f)
@Composable fun Preview320() = PreviewScaffold(true, false)
@Preview(name = "360 fa light", widthDp = 360, heightDp = 800, fontScale = 1.0f)
@Composable fun Preview360() = PreviewScaffold(false, false)
@Preview(name = "412 en dark font1.3", widthDp = 412, heightDp = 915, fontScale = 1.3f)
@Composable fun Preview412() = PreviewScaffold(true, true)
@Preview(name = "tablet 800 fa", widthDp = 800, heightDp = 1280, fontScale = 1.0f)
@Composable fun PreviewTablet() = PreviewScaffold(true, false)
@Preview(name = "landscape fa font2", widthDp = 915, heightDp = 412, fontScale = 2.0f)
@Composable fun PreviewLandscape() = PreviewScaffold(false, false)
