package com.milad.vpn.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.milad.vpn.data.Account



// ---------------------------------------------------------------------------------- account
@Composable
fun AccountScreen(
    acc: Account?,
    english: Boolean,
    darkMode: Boolean,
    onLanguageChange: (Boolean) -> Unit,
    onDarkModeChange: (Boolean) -> Unit,
    onLogout: () -> Unit,
    snapshotFresh: Boolean = false,
    snapshotFetchedAt: Long? = null,
    supportTelegram: String = "@Xnetservice2",
    password: String? = null,
) {
    var confirm by remember { mutableStateOf(false) }
    val context = LocalContext.current

    LazyColumn(
        Modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(
                    listOf(
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                        MaterialTheme.colorScheme.secondary.copy(alpha = 0.035f),
                        MaterialTheme.colorScheme.background,
                    ),
                ),
            ),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        item {
            AccountScreenHeader(english)
        }
        item {
            Surface(
                Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                color = (if (snapshotFresh) Cyan else Warn).copy(alpha = .08f),
                border = BorderStroke(1.dp, (if (snapshotFresh) Cyan else Warn).copy(alpha = .30f)),
            ) {
                Row(Modifier.padding(horizontal = 13.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (snapshotFresh) Icons.Filled.CloudDone else Icons.Filled.CloudOff, null, tint = if (snapshotFresh) Cyan else Warn, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(
                            when {
                                snapshotFetchedAt == null -> if (english) "No saved snapshot" else "Snapshot ذخیره‌شده‌ای وجود ندارد"
                                snapshotFresh -> if (english) "Fresh backend data" else "اطلاعات به‌روز Backend"
                                else -> if (english) "Showing last saved data" else "نمایش آخرین اطلاعات ذخیره‌شده"
                            },
                            color = if (snapshotFresh) Cyan else Warn, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                        )
                        snapshotFetchedAt?.let { Text(Format.dateTime(it), color = muted(), fontSize = 10.sp) }
                    }
                }
            }
        }
        if (acc != null) {
            item { SubscriptionPanel(acc, password, english) }
        } else {
            item {
                Text(
                    if (english) "Account" else "حساب کاربری",
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
            }
        }

        item {
            AccountSettingsCard {
                SettingRow(icon = Icons.Filled.VerifiedUser, title = if (english) "Account ID" else "شناسه حساب", subtitle = if (english) "Backend identity" else "شناسه کاربر در Backend") {
                    Text(acc?.id?.toString() ?: "—", fontWeight = FontWeight.Bold, color = Cyan, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingRow(icon = Icons.Filled.Translate, title = if (english) "Language" else "زبان", subtitle = if (english) "App language and direction" else "زبان و جهت نمایش برنامه") {
                    Segmented(
                        options = listOf("فارسی", "English"),
                        selected = if (english) 1 else 0,
                        onSelect = { i -> vibrate(context); onLanguageChange(i == 1) },
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingRow(icon = if (darkMode) Icons.Filled.DarkMode else Icons.Filled.LightMode, title = if (english) "Appearance" else "پوسته", subtitle = if (english) "Dark or light theme" else "حالت روشن یا تیره") {
                    Switch(checked = darkMode, onCheckedChange = { vibrate(context); onDarkModeChange(it) })
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingRow(icon = Icons.Filled.Code, title = if (english) "Developer" else "توسعه‌دهنده") {
                    Text(DEVELOPER_NAME, fontWeight = FontWeight.Bold)
                }
            }
        }

        item {
            SupportCard(english, supportTelegram)
        }

        item {
            AccountSettingsCard {
                HorizontalDivider(
                    Modifier.padding(start = 54.dp),
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f),
                )
                AccountActionRow(
                    icon = Icons.AutoMirrored.Filled.Logout,
                    title = if (english) "Sign out" else "خروج از حساب",
                    subtitle = if (english) "Remove this account from this device" else "خروج امن از این دستگاه",
                    tint = Bad,
                    onClick = { vibrate(context); confirm = true },
                )
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            modifier = Modifier.border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f), RoundedCornerShape(24.dp)),
            icon = { Icon(Icons.AutoMirrored.Filled.Logout, null, tint = Bad) },
            title = { Text(if (english) "Sign out?" else "خروج از حساب؟") },
            text = {
                Text(
                    if (english) "The VPN will disconnect and your login will be removed from this device."
                    else "اتصال قطع و اطلاعات ورود از این دستگاه پاک می‌شود.",
                )
            },
            confirmButton = {
                TextButton(onClick = { confirm = false; vibrate(context); onLogout() }) {
                    Text(if (english) "Sign out" else "خروج", color = Bad, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirm = false; vibrate(context) }) { Text(if (english) "Cancel" else "انصراف") }
            },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(24.dp),
        )
    }
}

@Composable
private fun AccountScreenHeader(english: Boolean) {
    Row(Modifier.fillMaxWidth().padding(bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(if (english) "IDENTITY" else "هویت کاربر", color = MaterialTheme.colorScheme.onSurface, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = if (english) 3.2.sp else 0.sp)
            Text(if (english) "Your secure XNET profile" else "پروفایل امن XNET شما", color = muted(), fontSize = 12.sp)
        }
        Box(Modifier.size(38.dp).clip(CircleShape).background(Cyan.copy(alpha = .10f)).border(1.dp, Cyan.copy(alpha = .4f), CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.VerifiedUser, null, tint = Cyan, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun AccountSectionTitle(title: String, english: Boolean) {
    Text(
        if (english) title.uppercase() else title,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
        color = muted(),
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = if (english) 0.8.sp else 0.sp,
    )
}

@Composable
private fun AccountSettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = CardShape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 0.dp,
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), content = content)
    }
}

@Composable
private fun AccountActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    tint: Color,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 66.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(tint.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(19.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold, color = tint)
            Text(subtitle, fontSize = 12.sp, color = muted(), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = muted())
    }
}

@Composable
private fun SupportCard(english: Boolean, supportTelegram: String) {
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                val username = supportTelegram.trim().removePrefix("@")
                if (username.isNotBlank()) uriHandler.openUri("https://t.me/$username")
            },
        shape = CardShape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 0.dp,
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.13f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Send, null, tint = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    if (english) "Contact support" else "ارتباط با پشتیبانی",
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    supportTelegram.trim().ifBlank { "@Xnetservice2" },
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = muted())
        }
    }
}

private fun statusText(status: String, english: Boolean): String = when (status) {
    "ACTIVE" -> if (english) "Subscription active" else "اشتراک فعال"
    "EXPIRED" -> if (english) "Subscription expired" else "اشتراک منقضی شده"
    "QUOTA_EXCEEDED" -> if (english) "Data limit reached" else "حجم تمام شده"
    "BLOCKED" -> if (english) "Account blocked" else "حساب مسدود است"
    else -> status
}

@Composable
private fun SettingRow(icon: ImageVector, title: String, subtitle: String? = null, trailing: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, fontWeight = FontWeight.Medium)
            if (subtitle != null) Text(subtitle, color = muted(), fontSize = 12.sp, lineHeight = 15.sp)
        }
        trailing()
    }
}

@Composable
private fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, height: Dp = 36.dp) {
    Row(
        Modifier
            .height(height)
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(3.dp),
    ) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(50))
                    .background(if (on) MaterialTheme.colorScheme.primary else Color.Transparent)
                    .clickable { if (!on) onSelect(i) }
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = if (on) MaterialTheme.colorScheme.onPrimary else muted())
            }
        }
    }
}
