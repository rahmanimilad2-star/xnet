package com.milad.vpn.ui

import android.content.Context
import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.milad.vpn.R
import com.milad.vpn.data.Account



// ------------------------------------------------------------ subscription (xnet-subscription-v1)
// All values come from the signed-in user's /account response; the password is the one this
// device logged in with (encrypted in SessionStore). Nothing here is hard-coded.
private fun planLabel(acc: Account, english: Boolean): String {
    val sub = acc.subscriptionUsage
    return if (sub != null) {
        if (sub.unlimited || sub.totalBytes <= 0) {
            if (english) "Unlimited" else "نامحدود"
        } else {
            "${Format.bytes(sub.totalBytes)} · ${if (english) "Data plan" else "حجمی"}"
        }
    } else if (acc.unlimited || acc.quotaBytes <= 0) {
        if (english) "Unlimited" else "نامحدود"
    } else {
        "${Format.bytes(acc.quotaBytes)} · ${if (english) "Data plan" else "حجمی"}"
    }
}

internal fun statusColor(status: String): Color = when (status) {
    "ACTIVE" -> Ok
    "BLOCKED" -> Bad
    else -> Warn
}

internal fun statusShort(status: String, english: Boolean): String = when (status) {
    "ACTIVE" -> if (english) "Active" else "فعال"
    "EXPIRED" -> if (english) "Expired" else "منقضی"
    "QUOTA_EXCEEDED" -> if (english) "Limit reached" else "اتمام حجم"
    "BLOCKED" -> if (english) "Blocked" else "مسدود"
    else -> status
}

private fun expiryLine(acc: Account, english: Boolean): String {
    if (acc.expiresAt == null) return if (english) "No expiry" else "بدون محدودیت زمانی"
    val d = acc.daysLeft
    val left = when {
        d == null -> ""
        acc.status == "EXPIRED" || d <= 0 -> if (english) " · expired" else " · منقضی شده"
        else -> if (english) " · $d days left" else " · ${Format.num(d)} روز مانده"
    }
    return "${if (english) "Expires" else "انقضا"} ${Format.date(acc.expiresAt)}$left"
}

private fun copyToClipboard(context: Context, label: String, text: String, sensitive: Boolean, english: Boolean) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager ?: return
    val clip = android.content.ClipData.newPlainText(label, text)
    if (sensitive) {
        clip.description.extras = android.os.PersistableBundle().apply {
            putBoolean("android.content.extra.IS_SENSITIVE", true)
        }
    }
    cm.setPrimaryClip(clip)
    // Android 13+ shows its own copy confirmation.
    if (Build.VERSION.SDK_INT < 33) {
        android.widget.Toast.makeText(context, if (english) "Copied" else "کپی شد", android.widget.Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun DetailRow(
    icon: ImageVector,
    label: String,
    value: String,
    valueColor: Color = Color.Unspecified,
    ltr: Boolean = false,
    mono: Boolean = false,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp)) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 12.sp, color = muted())
            Text(
                value,
                fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = valueColor,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontFamily = if (mono) androidx.compose.ui.text.font.FontFamily.Monospace else null,
                style = if (ltr) androidx.compose.ui.text.TextStyle(textDirection = androidx.compose.ui.text.style.TextDirection.Ltr)
                        else androidx.compose.ui.text.TextStyle.Default,
            )
        }
        if (trailing != null) Row(verticalAlignment = Alignment.CenterVertically, content = trailing)
    }
}

/** Account: one intentional block replacing the old profile header + traffic cards. */
@Composable
fun SubscriptionPanel(acc: Account, password: String?, english: Boolean) {
    val context = LocalContext.current
    var reveal by rememberSaveable { mutableStateOf(false) }

    Surface(
        Modifier.fillMaxWidth(),
        shape = CardShape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 0.dp,
    ) {
        Column(Modifier.fillMaxWidth()) {

            // Premium identity header
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                                MaterialTheme.colorScheme.secondary.copy(alpha = 0.06f),
                                Color.Transparent,
                            )
                        )
                    )
                    .padding(12.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .size(50.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
                                CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            acc.username.take(1).uppercase(),
                            color = MaterialTheme.colorScheme.primary,
                            fontSize = 21.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Spacer(Modifier.width(13.dp))

                    Column(
                        Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            if (english) "Subscription" else "اشتراک",
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            acc.username,
                            color = muted(),
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    StatusChip(acc.status, english)
                }
            }

            // Clean information cards
            Column(
                Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {

                // Password
                Surface(
                    Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f),
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                    )
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Filled.Key,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(21.dp)
                        )

                        Spacer(Modifier.width(12.dp))

                        Column(Modifier.weight(1f)) {
                            Text(
                                if (english) "Password" else "رمز عبور",
                                color = muted(),
                                fontSize = 11.sp
                            )
                            Text(
                                when {
                                    password == null ->
                                        if (english) "Sign in again to view" else "برای نمایش دوباره وارد شوید"
                                    reveal -> password
                                    else -> "••••••••"
                                },
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (password != null) {
                            if (reveal) {
                                IconButton(
                                    onClick = {
                                        vibrate(context)
                                        copyToClipboard(
                                            context,
                                            "password",
                                            password,
                                            true,
                                            english
                                        )
                                    }
                                ) {
                                    Icon(
                                        Icons.Filled.ContentCopy,
                                        contentDescription = if (english) "Copy" else "کپی",
                                        tint = muted(),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            IconButton(
                                onClick = {
                                    vibrate(context)
                                    reveal = !reveal
                                }
                            ) {
                                Icon(
                                    if (reveal) Icons.Filled.VisibilityOff
                                    else Icons.Filled.Visibility,
                                    contentDescription = if (reveal) {
                                        if (english) "Hide" else "پنهان"
                                    } else {
                                        if (english) "Show" else "نمایش"
                                    },
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }

                // Plan
                Surface(
                    Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f),
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                    )
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Filled.WorkspacePremium,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(21.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (english) "Plan" else "پلن",
                                color = muted(),
                                fontSize = 11.sp
                            )
                            Text(
                                planLabel(acc, english),
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                // Validity
                Surface(
                    Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f),
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                    )
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Filled.Event,
                            contentDescription = null,
                            tint = if (
                                acc.expiresAt != null &&
                                (acc.daysLeft ?: 99) <= 3
                            ) Bad else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(21.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (english) "Validity" else "اعتبار",
                                color = muted(),
                                fontSize = 11.sp
                            )
                            Text(
                                expiryLine(acc, english),
                                color = if (
                                    acc.expiresAt != null &&
                                    (acc.daysLeft ?: 99) <= 3
                                ) Bad else MaterialTheme.colorScheme.onSurface,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
}
/** Home: subscription usage card (no credentials). Data = the refreshed [Account]; tap opens Account. */
@Composable
fun SubscriptionStrip(
    acc: Account,
    subscriptionUsage: List<com.milad.vpn.data.SubscriptionItemUsage>,
    english: Boolean,
    onOpen: () -> Unit,
    isFresh: Boolean = true,
    fetchedAtMillis: Long? = null,
) {
    val context = LocalContext.current

    // This is the authenticated user's subscription_usage from /api/v1/configs.
    // RefreshAccountNow() refreshes this data online before calling refresh().
    val sub = subscriptionUsage.singleOrNull()

    val totalBytes = sub?.totalBytes
    val usedBytes = sub?.usedBytes
    val accountSubscription = acc.subscriptionUsage

    val volume = if (accountSubscription != null) {
        if (accountSubscription.unlimited) {
            SubscriptionUsage.Volume.Unlimited(accountSubscription.usedBytes)
        } else {
            accountSubscription.remainingBytes?.let {
                SubscriptionUsage.Volume.Limited(accountSubscription.usedBytes, accountSubscription.totalBytes, it)
            } ?: SubscriptionUsage.Volume.Unknown
        }
    } else if (totalBytes != null && usedBytes != null) {
        if (totalBytes <= 0L) {
            SubscriptionUsage.Volume.Unlimited(usedBytes)
        } else {
            val remainingBytes = sub?.remainingBytes ?: (totalBytes - usedBytes).coerceAtLeast(0L)
            SubscriptionUsage.Volume.Limited(
                usedBytes = usedBytes,
                quotaBytes = totalBytes,
                remainingBytes = remainingBytes,
            )
        }
    } else {
        SubscriptionUsage.Volume.Unknown
    }

    val time = SubscriptionUsage.time(acc)

    val hasLimitedVolume = volume is SubscriptionUsage.Volume.Limited
    val usedFraction = (volume as? SubscriptionUsage.Volume.Limited)?.usedFraction ?: 0f

    val volumeTitle = when (volume) {
        SubscriptionUsage.Volume.Unknown -> if (english) "Subscription usage" else "مصرف اشتراک"
        is SubscriptionUsage.Volume.Unlimited -> if (english) "Unlimited" else "نامحدود"
        is SubscriptionUsage.Volume.Limited -> Format.bytes(volume.remainingBytes)
    }

    val volumeSubtitle = when (volume) {
        SubscriptionUsage.Volume.Unknown -> if (english) "Usage not available" else "حجم نامشخص"
        is SubscriptionUsage.Volume.Unlimited -> if (english) "Unlimited volume" else "حجم نامحدود"
        is SubscriptionUsage.Volume.Limited ->
            if (english) "${Format.bytes(volume.remainingBytes)} remaining of ${Format.bytes(volume.quotaBytes)}"
            else "${Format.bytes(volume.remainingBytes)} باقی‌مانده از ${Format.bytes(volume.quotaBytes)}"
    }

    val daysText = when (time) {
        SubscriptionUsage.Time.NoLimit -> null
        SubscriptionUsage.Time.Expired -> if (english) "Expired" else "منقضی شده"
        is SubscriptionUsage.Time.DaysLeft ->
            if (english) "⏳ ${time.days} days left"
            else "⏳ ${Format.num(time.days)} روز باقی‌مانده"
    }

    val daysColor = when (time) {
        SubscriptionUsage.Time.Expired -> Bad
        is SubscriptionUsage.Time.DaysLeft -> if (time.days <= 3) Bad else muted()
        SubscriptionUsage.Time.NoLimit -> muted()
    }

    Surface(
        Modifier
            .fillMaxWidth()
            .widthIn(max = 300.dp)
            .wrapContentWidth(Alignment.CenterHorizontally)
            .clip(CardShape)
            .clickable {
                vibrate(context)
                onOpen()
            },
        shape = CardShape,
        color = MaterialTheme.colorScheme.surface,
        border = glassBorder(),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(Brand, BrandDeep)
                            )
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.WorkspacePremium,
                        null,
                        tint = Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }

                Spacer(Modifier.width(12.dp))

                Column(Modifier.weight(1f)) {
                    Text(
                        if (english) "Subscription usage" else "مصرف اشتراک",
                        color = muted(),
                        maxLines = 1,
                    )

                    Text(
                        volumeTitle,
                        fontWeight = FontWeight.Bold,
                        fontSize = 19.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )

                    Text(
                        volumeSubtitle,
                        fontSize = 11.sp,
                        color = muted(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        (if (fetchedAtMillis == null) { if (english) "NOT CACHED" else "ذخیره‌نشده" } else if (isFresh) { if (english) "LIVE" else "به‌روز" } else { if (english) "STALE" else "قدیمی" }) +
                            (fetchedAtMillis?.let { " · ${Format.dateTime(it)}" } ?: ""),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isFresh) Cyan else Warn,
                        maxLines = 1,
                    )
                }

                Spacer(Modifier.width(8.dp))

                StatusChip(acc.status, english)

                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    null,
                    tint = muted(),
                    modifier = Modifier
                        .padding(start = 4.dp)
                        .size(20.dp),
                )
            }

            if (hasLimitedVolume) {
                Spacer(Modifier.height(10.dp))

                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(muted().copy(alpha = 0.18f))
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(usedFraction)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(3.dp))
                            .background(
                                if (usedFraction >= 0.9f) Bad else Brand
                            ),
                    )
                }
            }

            if (daysText != null) {
                Spacer(Modifier.height(8.dp))

                Text(
                    daysText,
                    fontSize = 12.sp,
                    color = daysColor,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
internal fun SubscriptionScreen(ui: UiState, english: Boolean, onRefresh: () -> Unit) {
    val snapshot = ui.subscriptionSnapshot
    val acc = snapshot?.account ?: ui.account
    val subs = snapshot?.subscriptions.orEmpty()
    val fetchedAt = snapshot?.fetchedAtMillis
    val isFresh = snapshot?.freshness(System.currentTimeMillis(), ui.backendOnline == true && ui.subscriptionFresh) == com.milad.vpn.data.SnapshotFreshness.FRESH
    val volume = acc?.let(SubscriptionUsage::volume) ?: SubscriptionUsage.Volume.Unknown
    val usageRatio = (volume as? SubscriptionUsage.Volume.Limited)?.usedFraction ?: 0f
    val animatedRatio by animateFloatAsState(usageRatio, tween(700), label = "subscription-chart")
    val time = acc?.let(SubscriptionUsage::time) ?: SubscriptionUsage.Time.NoLimit

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (english) "SUBSCRIPTION" else "اشتراک", color = muted(), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Text(if (english) "Usage & validity" else "مصرف و اعتبار", fontSize = 25.sp, fontWeight = FontWeight.ExtraBold)
            }
            IconButton(onClick = onRefresh) {
                Icon(Icons.Filled.Refresh, if (english) "Refresh subscription" else "به‌روزرسانی اشتراک", tint = Cyan)
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = .96f), border = glassBorder(),
        ) {
            Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(118.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize()) {
                        val stroke = 11.dp.toPx()
                        drawArc(Cyan.copy(alpha = .13f), -90f, 360f, false, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round))
                        if (volume is SubscriptionUsage.Volume.Limited) {
                            drawArc(Brush.sweepGradient(listOf(Cyan, Brand, Cyan)), -90f, 360f * animatedRatio, false, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round))
                        } else if (volume is SubscriptionUsage.Volume.Unlimited) {
                            drawArc(Brush.sweepGradient(listOf(Cyan, Brand, Cyan)), -90f, 300f, false, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round))
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(if (volume is SubscriptionUsage.Volume.Limited) "${(animatedRatio * 100).toInt()}%" else if (volume is SubscriptionUsage.Volume.Unlimited) "∞" else "—", fontSize = 25.sp, fontWeight = FontWeight.ExtraBold, color = Cyan)
                        Text(if (english) "used" else "مصرف", color = muted(), fontSize = 11.sp)
                    }
                }
                Spacer(Modifier.width(18.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(if (english) "DATA BALANCE" else "مانده حجم", color = muted(), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    Text(
                        when (volume) {
                            SubscriptionUsage.Volume.Unknown -> if (english) "Unavailable" else "نامشخص"
                            is SubscriptionUsage.Volume.Unlimited -> if (english) "Unlimited" else "نامحدود"
                            is SubscriptionUsage.Volume.Limited -> Format.bytes(volume.remainingBytes)
                        },
                        fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        when (volume) {
                            SubscriptionUsage.Volume.Unknown -> if (english) "Backend has no usage value" else "اطلاعات حجم در دسترس نیست"
                            is SubscriptionUsage.Volume.Unlimited -> if (english) "Unlimited plan" else "طرح نامحدود"
                            is SubscriptionUsage.Volume.Limited -> if (english) "of ${Format.bytes(volume.quotaBytes)} total" else "از ${Format.bytes(volume.quotaBytes)} کل"
                        }, color = muted(), fontSize = 12.sp,
                    )
                }
            }
        }

        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, border = BorderStroke(1.dp, xnetBorder())) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (english) "VALIDITY" else "اعتبار اشتراک", fontSize = 11.sp, color = muted(), fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                UsageDetailRow(if (english) "Status" else "وضعیت", acc?.let { statusShort(it.status, english) } ?: "—", acc?.let { statusColor(it.status) } ?: muted())
                UsageDetailRow(if (english) "Remaining" else "زمان باقی‌مانده", when (time) {
                    SubscriptionUsage.Time.NoLimit -> if (english) "No expiry" else "بدون تاریخ انقضا"
                    SubscriptionUsage.Time.Expired -> if (english) "Expired" else "منقضی‌شده"
                    is SubscriptionUsage.Time.DaysLeft -> if (english) "${time.days} days" else "${Format.num(time.days)} روز"
                })
                UsageDetailRow(if (english) "Expires" else "تاریخ انقضا", Format.date(acc?.expiresAt ?: acc?.subscriptionUserinfo?.expireAt))
                UsageDetailRow(if (english) "Traffic updated" else "آخرین همگام‌سازی مصرف", Format.dateTime(acc?.usageSyncedAt ?: acc?.subscriptionUserinfo?.updatedAt))
            }
        }

        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), color = if (isFresh) Cyan.copy(alpha = .08f) else Warn.copy(alpha = .08f), border = BorderStroke(1.dp, (if (isFresh) Cyan else Warn).copy(alpha = .32f))) {
            Column(Modifier.padding(14.dp)) {
                Text(
                    when {
                        fetchedAt == null -> if (english) "NO SAVED SNAPSHOT" else "Snapshot ذخیره‌شده‌ای وجود ندارد"
                        isFresh -> if (english) "FRESH · Backend reachable" else "به‌روز · ارتباط با Backend برقرار است"
                        else -> if (english) "STALE · Last valid data" else "قدیمی · آخرین داده معتبر"
                    },
                    color = if (isFresh) Cyan else Warn, fontWeight = FontWeight.Bold,
                )
                Text(
                    if (fetchedAt == null) { if (english) "No saved subscription snapshot yet" else "هنوز Snapshot معتبری ذخیره نشده است" }
                    else (if (english) "Last received: " else "آخرین دریافت: ") + Format.dateTime(fetchedAt),
                    color = muted(), fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp),
                )
            }
        }

        if (subs.size > 1) {
            Text(if (english) "INDIVIDUAL SUBSCRIPTIONS" else "اشتراک‌های جداگانه", color = muted(), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.3.sp)
            subs.forEach { item ->
                Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surface, border = glassBorder(.7f)) {
                    Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(item.name.ifBlank { if (english) "Subscription ${item.id}" else "اشتراک ${item.id}" }, fontWeight = FontWeight.Bold)
                        Text(
                            if (item.totalBytes == null) { if (english) "Usage unavailable" else "مصرف نامشخص" }
                            else if (item.totalBytes <= 0L) { if (english) "${Format.bytes(item.usedBytes)} used · unlimited" else "${Format.bytes(item.usedBytes)} مصرف‌شده · نامحدود" }
                            else { if (english) "${Format.bytes(item.usedBytes)} used of ${Format.bytes(item.totalBytes)}" else "${Format.bytes(item.usedBytes)} از ${Format.bytes(item.totalBytes)} مصرف‌شده" },
                            color = muted(), fontSize = 12.sp,
                        )
                        Text((if (english) "Expires: " else "انقضا: ") + Format.date(item.expireAt), color = muted(), fontSize = 11.sp)
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun UsageDetailRow(label: String, value: String, valueColor: Color = Color.Unspecified) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = muted(), fontSize = 12.sp, modifier = Modifier.weight(1f))
        Text(value, color = valueColor, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun Banner(text: String, color: Color) {
    Surface(
        color = color.copy(alpha = 0.10f), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth(),
        border = androidx.compose.foundation.BorderStroke(1.dp, color.copy(alpha = 0.35f)),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Warning, null, tint = color)
            Spacer(Modifier.width(10.dp))
            Text(text, color = color, fontSize = 14.sp)
        }
    }
}
