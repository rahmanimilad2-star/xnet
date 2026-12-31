package com.milad.vpn.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

/**
 * Connection timer for the connect pill (v4.3.14): MM:SS while the session is
 * under one hour, HH:MM:SS once it reaches one hour; always two digits per
 * segment. Digits follow the app language: Persian digits in Persian,
 * Latin digits in English.
 */
internal fun formatConnectionDuration(connectedSince: Long?, english: Boolean): String {
    val elapsed = ((System.currentTimeMillis() - (connectedSince ?: System.currentTimeMillis())) / 1000L)
        .coerceAtLeast(0L)
    val hours = elapsed / 3600
    val minutes = (elapsed % 3600) / 60
    val seconds = elapsed % 60
    val segments = if (hours > 0) listOf(hours, minutes, seconds) else listOf(minutes, seconds)
    return segments.joinToString(":") { twoDigit(it, english) }
}

private fun twoDigit(n: Long, english: Boolean): String =
    if (english) String.format(Locale.US, "%02d", n) else Format.num(n).padStart(2, '۰')

/**
 * Real per-second speed (v4.3.14): 1 decimal place, KB/s below 1 MB/s and
 * MB/s at or above. Digits follow the app language: Persian digits in
 * Persian, Latin digits in English. A whole value shows without a decimal
 * part, so 450 KB/s and 1.2 MB/s match the reference.
 */
internal fun formatSpeedBytesPerSecond(bytesPerSecond: Long, english: Boolean): String {
    val mb = 1024.0 * 1024.0
    val value = bytesPerSecond.coerceAtLeast(0L).toDouble()
    return if (value >= mb) {
        "${formatSpeedNumber(Math.round(value / mb * 10) / 10.0, english)} MB/s"
    } else {
        "${formatSpeedNumber(Math.round(value / 1024.0 * 10) / 10.0, english)} KB/s"
    }
}

private fun formatSpeedNumber(rounded: Double, english: Boolean): String {
    if (rounded % 1.0 == 0.0) {
        return if (english) rounded.toInt().toString() else Format.num(rounded.toInt())
    }
    return if (english) String.format(Locale.US, "%.1f", rounded) else Format.num(rounded)
}

/**
 * Glassy connect/disconnect pill (v4.3.14), matching the home-screen
 * reference: a wide rounded pill below the globe, frosted-glass dark fill
 * with a glowing cyan-to-green gradient border. RTL: power icon + label on
 * the right, a thin vertical divider in the middle, and a status dot +
 * connection timer on the left. Disconnected: the same pill, a grey dot and
 * no timer. The globe is untouched; haptics live at the call site.
 */
@Composable
internal fun HomeGlassyConnectPill(
    connected: Boolean,
    busy: Boolean,
    lit: Boolean,
    reducedMotion: Boolean,
    english: Boolean,
    timerText: String?,
    onPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = if (connected) XnetConnected else if (busy) XnetConnecting else muted()
    val label = if (busy) {
        if (english) "Connecting…" else "در حال اتصال…"
    } else if (connected) {
        if (english) "Disconnect" else "قطع اتصال"
    } else {
        if (english) "Connect" else "اتصال"
    }
    val stateDescription = if (busy) {
        if (english) "Connecting" else "در حال اتصال"
    } else if (connected) {
        if (english) "Connected" else "متصل"
    } else {
        if (english) "Disconnected" else "قطع"
    }
    val targetScale = if (lit) 1.03f else 1f
    val connectProgress by animateFloatAsState(
        targetValue = targetScale,
        animationSpec = if (reducedMotion) tween(0) else spring(
            stiffness = Spring.StiffnessMediumLow,
            dampingRatio = Spring.DampingRatioMediumBouncy,
        ),
        label = "homeConnectScale",
    )
    val gradientBorder = Brush.linearGradient(listOf(Color(0xFF22D3EE), XnetConnected))
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(56.dp)
            .scale(connectProgress)
            .clip(XnetPillShape)
            .background(Color(0xFF0E2233).copy(alpha = if (lit) 0.72f else 0.58f))
            .border(BorderStroke(1.5.dp, gradientBorder), XnetPillShape)
            .semantics(mergeDescendants = true) {
                contentDescription = if (english) "Connection" else "اتصال"
                this.stateDescription = stateDescription
            }
            .clickable(role = Role.Button, onClickLabel = label, onClick = onPress),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Filled.PowerSettingsNew,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(24.dp),
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = label,
                color = XnetWhite,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
            Spacer(Modifier.weight(1f))
            Box(
                Modifier.width(1.dp).height(24.dp)
                    .background(Color.White.copy(alpha = 0.25f)),
            )
            Spacer(Modifier.width(16.dp))
            Box(
                Modifier.size(9.dp).clip(CircleShape)
                    .background(if (connected) XnetConnected else muted()),
            )
            if (connected && timerText != null) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = timerText,
                    color = XnetWhite,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * Live speeds line below the connect pill (v4.3.14): green up arrow + upload
 * speed, a "•" separator, green down arrow + download speed. The speeds are
 * real measured rates: the session totals are sampled every second and the
 * rate is the byte delta per second. Digits follow the app language.
 */
@Composable
internal fun HomeSpeedsLine(
    trafficFlow: StateFlow<VpnTrafficState>,
    active: Boolean,
    english: Boolean,
) {
    var upBytesPerSecond by remember { mutableLongStateOf(0L) }
    var downBytesPerSecond by remember { mutableLongStateOf(0L) }
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        var prevRx = -1L
        var prevTx = -1L
        var prevAt = 0L
        while (true) {
            delay(1000)
            val now = System.currentTimeMillis()
            val current = trafficFlow.value
            if (prevRx >= 0 && prevAt > 0) {
                val seconds = ((now - prevAt) / 1000.0).coerceAtLeast(0.5)
                upBytesPerSecond = ((current.sessionTxBytes - prevTx).coerceAtLeast(0L) / seconds).toLong()
                downBytesPerSecond = ((current.sessionRxBytes - prevRx).coerceAtLeast(0L) / seconds).toLong()
            }
            prevRx = current.sessionRxBytes
            prevTx = current.sessionTxBytes
            prevAt = now
        }
    }
    Text(
        text = buildAnnotatedString {
            withStyle(SpanStyle(color = XnetConnected)) { append("↑ ") }
            withStyle(SpanStyle(color = XnetWhite)) {
                append(formatSpeedBytesPerSecond(upBytesPerSecond, english))
            }
            withStyle(SpanStyle(color = muted())) { append(" • ") }
            withStyle(SpanStyle(color = XnetConnected)) { append("↓ ") }
            withStyle(SpanStyle(color = XnetWhite)) {
                append(formatSpeedBytesPerSecond(downBytesPerSecond, english))
            }
        },
        fontSize = 14.sp,
        fontWeight = FontWeight.Medium,
        textAlign = TextAlign.Center,
        maxLines = 1,
        modifier = Modifier.fillMaxWidth(),
    )
}
