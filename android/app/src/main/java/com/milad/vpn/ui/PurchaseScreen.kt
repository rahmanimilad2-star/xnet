package com.milad.vpn.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.milad.vpn.data.PaymentInfo
import com.milad.vpn.data.PlansResponse
import com.milad.vpn.data.PurchasePlan
import com.milad.vpn.data.PurchaseMath
import com.milad.vpn.data.Repository
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.text.NumberFormat
import java.util.Locale

private fun toman(n: Long?): String =
    if (n == null) "—" else NumberFormat.getNumberInstance(Locale("fa", "IR")).format(n)

private fun cardGrouped(card: String): String =
    card.filter { it.isDigit() }.chunked(4).joinToString(" ")

/** Instant first frame: known owner pricing/quick plans render before any network reply. */
private fun defaultPlans() = PlansResponse(
    pricePerGbToman = 15_000,
    plans = listOf(
        PurchasePlan("gb20-1m", "۲۰ گیگ — ۱ ماهه", 20, 30, false, 300_000),
        PurchasePlan("gb40-1m", "۴۰ گیگ — ۱ ماهه", 40, 30, false, 600_000),
        PurchasePlan("gb60-2m", "۶۰ گیگ — ۲ ماهه", 60, 60, false, 900_000),
    ),
    payment = PaymentInfo("card_to_card", "", "", "@rahmani208", false, ""),
)

@Composable
private fun ChoiceChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val reduced = LocalReducedMotion.current
    val scale by animateFloatAsState(if (selected) 1.04f else 1f, if (reduced) tween(0) else spring(dampingRatio = 0.72f, stiffness = 520f), label = "chipScale")
    val bg by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent,
        if (reduced) tween(0) else spring(dampingRatio = 0.9f, stiffness = 500f), label = "chipBg",
    )
    Surface(
        Modifier.heightIn(min = 48.dp).graphicsLayer { scaleX = scale; scaleY = scale }
            .semantics { role = Role.RadioButton; stateDescription = if (selected) "selected" else "" }
            .clickable(role = Role.RadioButton, onClick = onClick),
        shape = RoundedCornerShape(percent = 50),
        color = bg,
        border = null,
    ) {
        Box(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
            Text(
                label,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1,
            )
        }
    }
}

@Composable
private fun PurchasePurchaseSummaryRow(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), color = muted(), fontSize = 13.sp)
        Text(value, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
fun PurchaseScreen(english: Boolean) {
    var data by remember { mutableStateOf(Repository.cachedPlans ?: defaultPlans()) }
    var refreshing by remember { mutableStateOf(true) }
    var loadFailed by remember { mutableStateOf(false) }
    var volumeGb by rememberSaveable { mutableIntStateOf(40) }
    var durationDays by rememberSaveable { mutableIntStateOf(30) }
    var confirmed by rememberSaveable { mutableStateOf(false) }
    var paymentOpen by rememberSaveable { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val reduced = LocalReducedMotion.current

    suspend fun refresh() {
        refreshing = true
        val fresh = withTimeoutOrNull(5_000) { runCatching { Repository.api.plans() }.getOrNull() }
        if (fresh != null) {
            data = fresh
            Repository.cachedPlans = fresh
            loadFailed = false
        } else loadFailed = true
        refreshing = false
    }
    LaunchedEffect(Unit) { refresh() }
    LaunchedEffect(volumeGb, durationDays) { confirmed = false; copied = false; paymentOpen = false }

    val price = PurchaseMath.priceToman(volumeGb, data.pricePerGbToman)
    val pay = data.payment

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (refreshing || loadFailed) {
            item(key = "status") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (refreshing) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = accentText())
                        Spacer(Modifier.width(8.dp))
                        Text(if (english) "Refreshing payment details" else "به‌روزرسانی اطلاعات پرداخت", color = muted(), fontSize = 11.sp)
                    }
                    if (loadFailed) {
                        Text(
                            if (english) "Live payment details could not refresh." else "اطلاعات پرداخت به‌روز نشد؛ قیمت همچنان در دسترس است.",
                            Modifier.weight(1f), color = warnText(), fontSize = 11.sp,
                        )
                        TextButton(onClick = { scope.launch { refresh() } }, Modifier.heightIn(min = 48.dp)) {
                            Text(if (english) "Retry" else "تلاش دوباره", fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        item(key = "volume") {
            Text(if (english) "Subscription volume" else "حجم اشتراک", color = muted(), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Surface(
                Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 0.dp,
            ) {
                Row(
                    Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = { volumeGb = (volumeGb + 5).coerceAtMost(200) },
                        Modifier.size(52.dp).clip(RoundedCornerShape(percent = 50))
                            .background(MaterialTheme.colorScheme.primary)
                            .semantics { contentDescription = if (english) "Increase volume" else "زیادکردن حجم" },
                    ) { Icon(Icons.Filled.Add, null, tint = MaterialTheme.colorScheme.onPrimary) }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        AnimatedContent(
                            targetState = volumeGb,
                            transitionSpec = {
                                if (reduced) fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                                else (slideInVertically(spring(dampingRatio = 0.82f, stiffness = 460f)) { it / 2 } + fadeIn(tween(150))) togetherWith
                                    (slideOutVertically(tween(130)) { -it / 2 } + fadeOut(tween(120)))
                            },
                            label = "volume",
                        ) { gb ->
                            Text(
                                if (english) "$gb GB" else "${toman(gb.toLong())} گیگ",
                                fontSize = 27.sp, lineHeight = 32.sp, fontWeight = FontWeight.ExtraBold,
                            )
                        }
                        Text(if (english) "Custom volume" else "حجم دلخواه", color = muted(), fontSize = 11.sp)
                    }
                    IconButton(
                        onClick = { volumeGb = (volumeGb - 5).coerceAtLeast(5) },
                        Modifier.size(52.dp).clip(RoundedCornerShape(percent = 50))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                            .semantics { contentDescription = if (english) "Decrease volume" else "کم‌کردن حجم" },
                    ) { Icon(Icons.Filled.Remove, null, tint = MaterialTheme.colorScheme.onSurface) }
                }
            }
            Slider(
                value = volumeGb.toFloat(),
                onValueChange = { volumeGb = PurchaseMath.normalizeVolume(it.toInt()) },
                valueRange = 5f..200f,
                steps = 38,
                modifier = Modifier.fillMaxWidth().semantics {
                    contentDescription = if (english) "Volume in gigabytes" else "حجم به گیگابایت"
                },
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = MaterialTheme.colorScheme.primary,
                    inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant,
                ),
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(if (english) "200 GB" else "۲۰۰ گیگ", color = muted(), fontSize = 11.sp)
                Spacer(Modifier.weight(1f))
                listOf(20, 40, 60).forEach { gb ->
                    TextButton(onClick = { volumeGb = gb }, Modifier.heightIn(min = 48.dp)) {
                        Text(
                            if (english) "$gb" else toman(gb.toLong()),
                            color = if (volumeGb == gb) accentText() else muted(),
                            fontWeight = if (volumeGb == gb) FontWeight.ExtraBold else FontWeight.Medium,
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                Text(if (english) "5 GB" else "۵ گیگ", color = muted(), fontSize = 11.sp)
            }
            Text(
                if (english) "${toman(data.pricePerGbToman)} Toman / GB" else "هر گیگ ${toman(data.pricePerGbToman)} تومان",
                color = muted(), fontSize = 11.sp,
            )
        }

        item(key = "duration") {
            Text(if (english) "Duration" else "مدت", color = muted(), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Surface(
                Modifier.fillMaxWidth(), shape = RoundedCornerShape(percent = 50),
                color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 0.dp,
            ) {
                Row(Modifier.padding(5.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(30, 60, 90).forEach { days ->
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            ChoiceChip(
                                if (english) "${days / 30} mo" else "${toman((days / 30).toLong())} ماهه",
                                durationDays == days,
                            ) { durationDays = days }
                        }
                    }
                }
            }
            // Quick plans from the backend stay one tap away without chip clutter.
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                data.plans.forEach { plan ->
                    val gb = plan.quotaGb ?: return@forEach
                    TextButton(
                        onClick = { volumeGb = gb; durationDays = plan.durationDays },
                        Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            if (english) "$gb GB · ${plan.durationDays}d" else "${toman(gb.toLong())} گیگ · ${toman(plan.durationDays.toLong())} روز",
                            color = if (volumeGb == gb && durationDays == plan.durationDays) accentText() else muted(),
                            fontSize = 12.sp,
                        )
                    }
                }
            }
        }

        item(key = "summary") {
            PurchaseSummaryRow(if (english) "Volume" else "حجم", if (english) "$volumeGb GB" else "${toman(volumeGb.toLong())} گیگ")
            PurchaseSummaryRow(if (english) "Duration" else "مدت", if (english) "$durationDays days" else "${toman(durationDays.toLong())} روز")
            PurchaseSummaryRow(if (english) "Payment" else "پرداخت", if (english) "Card-to-card" else "کارت‌به‌کارت")
            Spacer(Modifier.height(16.dp))
            AnimatedContent(
                targetState = price,
                transitionSpec = {
                    if (reduced) fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                    else (slideInVertically(spring(dampingRatio = 0.82f, stiffness = 440f)) { it / 2 } + fadeIn(tween(160))) togetherWith
                        (slideOutVertically(tween(140)) { -it / 2 } + fadeOut(tween(130)))
                },
                label = "price",
            ) { amount ->
                Text(
                    "${toman(amount)} ${if (english) "Toman" else "تومان"}",
                    Modifier.fillMaxWidth(), fontSize = 25.sp, lineHeight = 32.sp,
                    fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = {
                    if (!confirmed) {
                        confirmed = true
                        scope.launch { Repository.api.orderIntentCustom(volumeGb, durationDays) }
                    }
                    paymentOpen = true
                },
                Modifier.fillMaxWidth().heightIn(min = 56.dp),
                shape = RoundedCornerShape(percent = 50),
            ) {
                Text(if (english) "Continue payment" else "ادامه پرداخت", fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
        }

        if (paymentOpen) {
            item(key = "payment") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (english) "Card-to-card payment" else "پرداخت کارت‌به‌کارت", fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
                    when {
                        pay.configured -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(cardGrouped(pay.cardNumber), Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                IconButton(
                                    modifier = Modifier.size(48.dp).semantics {
                                        contentDescription = if (english) "Copy card number" else "کپی شماره کارت"
                                    },
                                    onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        cm?.setPrimaryClip(ClipData.newPlainText("card", pay.cardNumber))
                                        copied = true
                                    },
                                ) { Icon(Icons.Filled.ContentCopy, null, tint = accentText()) }
                            }
                            if (copied) Text(if (english) "Card number copied" else "شماره کارت کپی شد", color = okText(), fontSize = 11.sp)
                            Text((if (english) "Card holder: " else "به نام: ") + pay.cardHolder, color = muted(), fontSize = 12.sp)
                        }
                        refreshing -> Text(if (english) "Loading card details…" else "در حال دریافت شماره کارت…", color = muted(), fontSize = 12.sp)
                        else -> Text(
                            if (english) "Card details are unavailable; message support." else "شماره کارت در دسترس نیست؛ به پشتیبانی پیام بده.",
                            color = warnText(), fontSize = 12.sp,
                        )
                    }
                    Text(
                        if (english) "After payment, send the receipt to support; activation is manual."
                        else "بعد از پرداخت، رسید را برای پشتیبانی بفرست؛ فعال‌سازی دستی انجام می‌شود.",
                        color = muted(), fontSize = 11.sp, lineHeight = 17.sp,
                    )
                    Button(
                        onClick = {
                            val u = pay.supportTelegram.trim().removePrefix("@").ifBlank { "rahmani208" }
                            runCatching { uriHandler.openUri("https://t.me/$u") }
                        },
                        Modifier.fillMaxWidth().heightIn(min = 54.dp),
                        shape = RoundedCornerShape(percent = 50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                    ) {
                        Icon(Icons.Filled.Send, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(7.dp))
                        Text(
                            (if (english) "Send receipt to " else "ارسال رسید به ") + pay.supportTelegram.ifBlank { "@rahmani208" },
                            fontWeight = FontWeight.Bold, fontSize = 13.sp,
                        )
                    }
                }
            }
        }
        item(key = "bottom") { Spacer(Modifier.height(8.dp)) }
    }
}
