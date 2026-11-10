package com.milad.vpn.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.milad.vpn.data.VpnConfig



// ---------------------------------------------------------------------------------- servers
/** Persian digits in Persian UI, plain digits in English UI (Format.num always emits Persian digits). */
private fun localNum(n: Number, english: Boolean): String = if (english) n.toString() else Format.num(n)

@Composable
fun ServersScreen(ui: UiState, english: Boolean, onSelect: (Long) -> Unit, connectedId: Long? = null, pingMs: Long? = null, onRefresh: () -> Unit = {}, onProbe: (Long) -> Unit = {}, canProbe: Boolean = true) {
    val context = LocalContext.current
    val connectedConfig = ui.configs.firstOrNull { it.id == connectedId }
    var query by rememberSaveable { mutableStateOf("") }
    var selectedOnly by rememberSaveable { mutableStateOf(false) }
    val visibleConfigs = ui.configs.filter { config ->
        (!selectedOnly || config.id == ui.selectedConfigId) &&
            (query.isBlank() || listOf(config.name, config.country, config.protocol).any { it.contains(query.trim(), ignoreCase = true) })
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item { RefreshAccountCard(ui, english) { vibrate(context); onRefresh() } }
        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                singleLine = true,
                placeholder = { Text(if (english) "Search country or server" else "جست‌وجوی کشور یا سرور") },
                leadingIcon = { Icon(Icons.Filled.Search, null, tint = Cyan) },
                shape = RoundedCornerShape(17.dp),
                colors = xnetFieldColors(),
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                FilterChip(selected = !selectedOnly, onClick = { selectedOnly = false }, label = { Text(if (english) "All servers" else "همه سرورها") }, leadingIcon = if (!selectedOnly) ({ Icon(Icons.Filled.Check, null, Modifier.size(16.dp)) }) else null)
                FilterChip(selected = selectedOnly, onClick = { selectedOnly = true }, label = { Text(if (english) "Selected" else "انتخاب‌شده") }, leadingIcon = if (selectedOnly) ({ Icon(Icons.Filled.Check, null, Modifier.size(16.dp)) }) else null)
            }
        }
        item {
            AutoConnectionCard(
                english = english,
                selected = ui.selectedConfigId < 0,
                active = connectedId != null && ui.selectedConfigId < 0,
                viaName = connectedConfig?.name,
            ) { onSelect(-1) }
        }
        items(visibleConfigs, key = { it.id }) { c: VpnConfig ->
            ServerRow(
                flag = flagOf(c.country),
                title = c.name,
                sub = listOf(c.country, c.protocol.uppercase()).filter { it.isNotBlank() }.joinToString(" · "),
                selected = ui.selectedConfigId == c.id,
                connectedLabel = if (connectedId == c.id) (if (english) "Connected" else "متصل") else null,
                pingText = if (connectedId == c.id) pingMs?.let { "${localNum(it, english)} ms" } else null,
                selectedLabel = if (english) "SELECTED" else "انتخاب‌شده",
                spaced = english,
            ) { onSelect(c.id) }
            val probe = ui.serverProbes[c.id]
            Row(Modifier.fillMaxWidth().padding(start = 74.dp, end = 8.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                val isConnected = connectedId == c.id
                val livePing = if (isConnected) pingMs else probe?.pingMs
                val reachable = if (isConnected) true else probe?.reachable
                Text(
                    when {
                        probe?.checking == true -> if (english) "Testing…" else "در حال بررسی…"
                        livePing != null -> "${localNum(livePing, english)} ms"
                        reachable == true -> if (english) "Online" else "آنلاین"
                        reachable == false -> if (english) "No response" else "بدون پاسخ"
                        isConnected -> if (english) "Connected" else "متصل"
                        else -> if (english) "Not checked" else "بررسی‌نشده"
                    },
                    color = when { probe?.checking == true -> Cyan; reachable == true -> Ok; reachable == false -> Bad; else -> muted() },
                    fontSize = 11.sp, modifier = Modifier.weight(1f),
                )
                TextButton(enabled = canProbe && probe?.checking != true, onClick = { onProbe(c.id) }, contentPadding = PaddingValues(horizontal = 9.dp, vertical = 0.dp)) {
                    Text(if (probe?.checking == true) "…" else if (english) "Test" else "آزمایش", fontSize = 11.sp)
                }
            }
        }
        if (ui.configs.isEmpty()) {
            item { ServersEmptyState(ui, english) }
        } else if (visibleConfigs.isEmpty()) {
            item { Text(if (english) "No server matches this filter." else "سروری با این فیلتر پیدا نشد.", color = muted(), modifier = Modifier.fillMaxWidth().padding(24.dp), textAlign = TextAlign.Center) }
        }
    }
}

/** Refresh account: solid card, gradient icon tile; the click is forwarded unchanged to onRefresh. */
@Composable
private fun RefreshAccountCard(ui: UiState, english: Boolean, onClick: () -> Unit) {
    val p = serverPalette()
    val shape = RoundedCornerShape(20.dp)
    val rotation = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(ui.accountRefreshing) {
        if (ui.accountRefreshing) while (true) rotation.animateTo(rotation.value + 360f, tween(700, easing = LinearEasing))
        else rotation.snapTo(0f)
    }
    val tint by animateColorAsState(
        when { ui.accountRefreshing -> Cyan; ui.accountRefreshResult == true -> Ok; ui.accountRefreshResult == false -> Bad; else -> MaterialTheme.colorScheme.primary },
        tween(250), label = "account-refresh-tint",
    )
    Row(
        Modifier.fillMaxWidth().clip(shape).background(p.cardSurface).border(1.dp, p.cardBorder, shape)
            .clickable(role = Role.Button, enabled = !ui.accountRefreshing, onClick = onClick).padding(horizontal = 13.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(tint.copy(alpha = if (ui.accountRefreshing) .2f else .13f)).border(1.dp, tint.copy(alpha = .42f), RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.Sync, null, tint = tint, modifier = Modifier.size(22.dp).rotate(rotation.value))
        }
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                when { ui.accountRefreshing -> if (english) "Updating account…" else "در حال به‌روزرسانی…"; ui.accountRefreshResult == true -> if (english) "Account updated" else "حساب به‌روز شد"; ui.accountRefreshResult == false -> if (english) "Update failed · Retry" else "به‌روزرسانی ناموفق · تلاش دوباره"; else -> if (english) "Refresh account" else "به‌روزرسانی حساب" }, color = MaterialTheme.colorScheme.onSurface,
                fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                when { ui.accountRefreshing -> if (english) "Loading latest details" else "دریافت اطلاعات جدید"; ui.accountRefreshResult == true -> if (english) "Your subscription is up to date" else "اطلاعات اشتراک همگام شد"; ui.accountRefreshResult == false -> ui.info?.take(80) ?: if (english) "Check your connection and try again" else "اتصال را بررسی و دوباره تلاش کنید"; else -> if (english) "Sync your latest account details" else "دریافت آخرین اطلاعات حساب" }, color = if (ui.accountRefreshResult == false) tint else muted(),
                fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        if (ui.accountRefreshing) CircularProgressIndicator(Modifier.size(16.dp), color = tint, strokeWidth = 2.dp)
        else Icon(if (ui.accountRefreshResult == true) Icons.Filled.CheckCircle else if (ui.accountRefreshResult == false) Icons.Filled.Refresh else Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = tint)
    }
}

/**
 * Automatic connection card. Its surface is a solid light-blue (Light) / deep navy-blue (Dark) colour from
 * [serverPalette], never a translucent tint. [active]/[selected]/[viaName] are plain UI state passed in by
 * ServersScreen, so no label depends on a translated title string.
 */
@Composable
private fun AutoConnectionCard(english: Boolean, selected: Boolean, active: Boolean, viaName: String?, onClick: () -> Unit) {
    val context = LocalContext.current
    val p = serverPalette()
    val shape = RoundedCornerShape(24.dp)
    val surface = if (selected) p.autoSurfaceSelected else p.autoSurface
    val stroke = if (selected) BorderStroke(2.dp, p.autoBorderSelected) else BorderStroke(1.dp, p.autoBorder)
    val status: String? = when {
        active -> if (english) "ACTIVE" + (viaName?.let { " · $it" } ?: "") else "فعال" + (viaName?.let { " · $it" } ?: "")
        selected -> if (english) "FAILOVER ENABLED" else "جابه‌جایی خودکار فعال"
        else -> null
    }
    Row(
        Modifier.fillMaxWidth().clip(shape).background(surface).border(stroke, shape)
            .clickable(role = Role.Button) { vibrate(context); onClick() }.padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(54.dp).clip(RoundedCornerShape(18.dp)).background(Brush.linearGradient(listOf(Brand, CyanDeep))),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.Bolt, null, tint = Color.White, modifier = Modifier.size(28.dp)) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                if (english) "Automatic connection" else "اتصال خودکار", color = p.autoOnSurface,
                fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (english) "Best server with automatic failover" else "بهترین سرور + جابه‌جایی خودکار در صورت قطعی",
                color = p.autoMuted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            if (status != null) {
                Row(
                    Modifier.padding(top = 4.dp).clip(RoundedCornerShape(10.dp)).background(p.autoChip)
                        .border(1.dp, p.autoBorderSelected.copy(alpha = .6f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(if (active) p.okText else p.accent))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        status, color = p.accent, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                        letterSpacing = if (english) 0.8.sp else 0.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.width(10.dp))
        Icon(
            if (selected) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked, null,
            tint = if (selected) p.autoBorderSelected else p.autoMuted, modifier = Modifier.size(26.dp),
        )
    }
}

/** Empty list: an error card when the backend sent a blockMessage, otherwise the neutral empty state. */
@Composable
private fun ServersEmptyState(ui: UiState, english: Boolean) {
    val p = serverPalette()
    val isError = ui.blockMessage != null
    val shape = RoundedCornerShape(22.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(if (isError) p.errSurface else p.cardSurface)
            .border(1.dp, if (isError) p.errBorder else p.cardBorder, shape).padding(22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(64.dp).clip(CircleShape).background(if (isError) p.errChip else p.iconTile)
                .border(1.dp, if (isError) p.errBorder else p.cardBorder, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (isError) Icons.Filled.Warning else Icons.Filled.CloudOff, null,
                tint = if (isError) p.errText else p.accent, modifier = Modifier.size(30.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            ui.blockMessage ?: if (english) "No server available yet" else "فعلاً سروری در دسترس نیست",
            color = if (isError) p.errText else muted(), fontSize = 14.sp, textAlign = TextAlign.Center,
        )
    }
}

internal fun flagOf(country: String): String {
    val code = country.trim().uppercase()
        .takeIf { it.length == 2 && it.all(Char::isLetter) }
        ?: return "🌐"

    return code.map { char ->
        String(Character.toChars(0x1F1E6 + (char.code - 'A'.code)))
    }.joinToString("")
}

@Composable
fun ServerRow(
    flag: String, title: String, sub: String, selected: Boolean,
    connectedLabel: String? = null, pingText: String? = null,
    selectedLabel: String? = null, spaced: Boolean = false,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val p = serverPalette()
    val shape = RoundedCornerShape(20.dp)
    val connected = connectedLabel != null
    val surface = if (selected) p.selectedSurface else p.cardSurface
    val stroke = when {
        connected -> BorderStroke(2.dp, p.okBorder)
        selected -> BorderStroke(1.5.dp, p.selectedBorder)
        else -> BorderStroke(1.dp, p.cardBorder)
    }
    val accent = if (connected) p.okText else p.accent
    Row(
        Modifier.fillMaxWidth().clip(shape).background(surface).border(stroke, shape)
            .clickable(role = Role.Button) { vibrate(context); onClick() }
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(p.iconTile)
                .border(1.dp, if (selected || connected) accent.copy(alpha = 0.75f) else p.cardBorder, RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (flag == "🌐") Icon(Icons.Filled.Language, null, tint = p.accent, modifier = Modifier.size(23.dp)) else Text(flag, fontSize = 22.sp)
        }
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                title, color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (sub.isNotBlank()) Text(sub, color = muted(), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (selected && !connected && selectedLabel != null) {
                Text(
                    selectedLabel, color = p.accent, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                    letterSpacing = if (spaced) 1.2.sp else 0.sp, maxLines = 1,
                )
            }
        }
        if (connected) {
            Spacer(Modifier.width(8.dp))
            Column(
                Modifier.clip(RoundedCornerShape(12.dp)).background(p.okChip).border(1.dp, p.okBorder.copy(alpha = .6f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 9.dp, vertical = 5.dp),
                horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(p.okText))
                    Spacer(Modifier.width(5.dp))
                    Text(connectedLabel!!, color = p.okText, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
        }
        if (connected && pingText != null) {
            Spacer(Modifier.width(7.dp))
            Text(
                pingText,
                color = p.okText,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
        }
        Spacer(Modifier.width(10.dp))
        Icon(
            if (selected) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked, null,
            tint = if (selected) accent else muted().copy(alpha = 0.7f), modifier = Modifier.size(23.dp),
        )
    }
}
