package com.milad.vpn.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedContent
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
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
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
import com.milad.vpn.data.PurchaseOrder
import com.milad.vpn.data.telegramSupportUrl
import com.milad.vpn.data.Repository
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.text.NumberFormat
import java.util.Locale

private val faNumberFormat: NumberFormat by lazy { NumberFormat.getNumberInstance(Locale("fa", "IR")) }
private fun toman(n: Long?): String = if (n == null) "—" else faNumberFormat.format(n)

private fun durationLabel(days: Int, english: Boolean): String =
    if (days % 30 == 0) {
        val months = days / 30
        if (english) "$months mo" else "${toman(months.toLong())} ماهه"
    } else if (english) "$days days" else "${toman(days.toLong())} روزه"

private fun cardGrouped(card: String): String =
    normalizedCardDigits(card).chunked(4).joinToString(" ")

/** Latin digits only: Persian/Arabic-Indic digits from the panel are normalized, the rest dropped. */
internal fun normalizedCardDigits(card: String): String = buildString {
    for (c in card) when (c) {
        in '0'..'9' -> append(c)
        in '۰'..'۹' -> append('0' + (c - '۰'))
        in '٠'..'٩' -> append('0' + (c - '٠'))
    }
}

/** A card we may show/copy: exactly 16 digits and Luhn-valid. Anything else is treated as unconfigured. */
internal fun isValidCardNumber(card: String): Boolean {
    val digits = normalizedCardDigits(card)
    if (digits.length != 16 || digits.all { it == digits[0] }) return false
    var sum = 0
    for ((i, c) in digits.reversed().withIndex()) {
        var d = c - '0'
        if (i % 2 == 1) { d *= 2; if (d > 9) d -= 9 }
        sum += d
    }
    return sum % 10 == 0
}

/**
 * Support handle we may open as https://t.me/<handle>: a plain Telegram username
 * (5–32 chars, letters/digits/underscore, starting with a letter). Anything else
 * (URLs, paths, injection attempts) falls back to the owner-fixed handle.
 */
internal fun validSupportHandle(raw: String): String {
    val handle = raw.trim().removePrefix("@")
    return if (handle.matches(Regex("[A-Za-z][A-Za-z0-9_]{4,31}"))) handle else "rahmani208"
}

private enum class OrderState { IDLE, SENDING, SENT, FAILED, GUEST }

/** Instant first frame: known owner pricing/quick plans render before any network reply. */
private val defaultPlansCache: PlansResponse by lazy { PlansResponse(
    pricePerGbToman = 15_000,
    plans = listOf(
        PurchasePlan("gb20-1m", "۲۰ گیگ — ۱ ماهه", 20, 30, false, 300_000, sortOrder = 10),
        PurchasePlan("gb40-1m", "۴۰ گیگ — ۱ ماهه", 40, 30, false, 600_000, sortOrder = 20),
        PurchasePlan("gb60-2m", "۶۰ گیگ — ۲ ماهه", 60, 60, false, 900_000, sortOrder = 30),
    ),
    payment = PaymentInfo("card_to_card", "", "", "@rahmani208", false, ""),
) }
private fun defaultPlans(): PlansResponse = defaultPlansCache

@Composable
@Composable
private fun ChoiceChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val reduced = LocalReducedMotion.current
    val scale = animateFloatAsState(if (selected) 1.04f else 1f, if (reduced) tween(0) else spring(dampingRatio = 0.64f, stiffness = 520f), label = "chipScale")
    Surface(
        Modifier.heightIn(min = 48.dp).graphicsLayer { scaleX = scale.value; scaleY = scale.value }
            // selectable() exposes the real selected state to accessibility services.
            .semantics(mergeDescendants = true) { contentDescription = label }
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .then(
                if (selected) Modifier.background(
                    Brush.horizontalGradient(listOf(Color(0xFF0066D6), Color(0xFF0A84FF))),
                    XnetPillShape,
                ) else Modifier,
            ),
        shape = XnetPillShape,
        color = Color.Transparent,
        border = null,
    ) {
        Box(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
            Text(
                label,
                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1,
            )
        }
    }
}

@Composable
private fun PurchaseSummaryRow(label: String, value: String) {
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
fun PurchaseScreen(english: Boolean, active: Boolean = true) {
    var data by remember { mutableStateOf(Repository.cachedPlans ?: defaultPlans()) }
    var refreshing by remember { mutableStateOf(false) }
    var loadFailed by remember { mutableStateOf(false) }
    // Cached/default pricing is display-only: continuing requires a live refresh
    // in this visit, so a stale price can never be paid against.
    var livePrice by remember { mutableStateOf(false) }
    var volumeGb by rememberSaveable { mutableIntStateOf(40) }
    var durationDays by rememberSaveable { mutableIntStateOf(30) }
    var selectedPlanId by rememberSaveable { mutableStateOf<String?>(null) }
    var orderState by remember { mutableStateOf(OrderState.IDLE) }
    var orderFor by remember { mutableStateOf<String?>(null) }
    var orderDetails by remember { mutableStateOf<PurchaseOrder?>(null) }
    var copiedOrderCode by remember { mutableStateOf(false) }
    var paymentOpen by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val reduced = LocalReducedMotion.current
    val listState = rememberLazyListState()

    suspend fun refresh() {
        refreshing = true
        val fresh = withTimeoutOrNull(5_000) { runCatching { Repository.api.plans() }.getOrNull() }
        if (fresh != null && fresh.pricePerGbToman > 0) {
            data = fresh
            if (selectedPlanId != null && fresh.plans.none { it.id == selectedPlanId }) selectedPlanId = null
            if (fresh.customDurations.none { it.durationDays == durationDays }) {
                durationDays = fresh.customDurations.firstOrNull()?.durationDays ?: 30
            }
            Repository.cachedPlans = fresh
            loadFailed = false
            livePrice = true
        } else {
            loadFailed = true
            livePrice = false
        }
        refreshing = false
    }
    LaunchedEffect(active) {
        // Retained Purchase refreshes its live price on every return, while
        // cached/default catalogue still paints instantly. Network starts
        // after the spring transition so it cannot steal its first frames.
        if (active) {
            delay(if (reduced) 60 else 320)
            refresh()
        }
    }
    LaunchedEffect(volumeGb, durationDays, selectedPlanId) {
        if (orderState != OrderState.SENDING) {
            orderState = OrderState.IDLE
            orderDetails = null
            orderFor = null
        }
        copied = false; copiedOrderCode = false; paymentOpen = false
    }
    // The copied confirmation (and the sensitive-clipboard hint) resets itself.
    LaunchedEffect(copied, active) { if (active && copied) { delay(3_000); copied = false } }
    LaunchedEffect(paymentOpen, active) {
        if (active && paymentOpen) {
            // Bring the payment block into view: status? + volume + duration + summary precede it.
            val paymentIndex = (if (loadFailed) 1 else 0) + 4
            if (reduced) listState.scrollToItem(paymentIndex)
            else listState.animateScrollToItem(paymentIndex)
        } else copied = false
    }

    val selectedPlan = data.plans.firstOrNull { it.id == selectedPlanId }
    val durationPricing = data.customDurations.firstOrNull { it.durationDays == durationDays }
        ?: data.customDurations.firstOrNull()
    val orderKey = selectedPlan?.let { "plan:${it.id}" } ?: "custom:$volumeGb:$durationDays"

    fun submitOrder() {
        if (orderState == OrderState.SENDING ||
            (orderState == OrderState.SENT && orderFor == orderKey)
        ) {
            paymentOpen = true
            return
        }
        paymentOpen = true
        if (Repository.session.guestMode || Repository.session.token.isNullOrBlank()) {
            orderState = OrderState.GUEST
            return
        }
        orderState = OrderState.SENDING
        orderFor = orderKey
        val planId = selectedPlan?.id
        val gb = volumeGb
        val days = durationDays
        val key = orderKey
        scope.launch {
            val created = runCatching {
                if (planId != null) Repository.api.orderIntent(planId)
                else Repository.api.orderIntentCustom(gb, days)
            }.getOrNull()
            if (orderFor == key && created != null && created.code.isNotBlank()) {
                orderDetails = created
                copiedOrderCode = false
            }
            orderState = if (orderFor != key) {
                OrderState.IDLE
            } else if (created != null && created.code.isNotBlank()) OrderState.SENT else OrderState.FAILED
        }
    }

    val price = selectedPlan?.priceToman
        ?: PurchaseMath.customPriceToman(volumeGb, data.pricePerGbToman, durationPricing?.multiplierPercent ?: 100)
    val pay = data.payment
    val cardValid = pay.configured && isValidCardNumber(pay.cardNumber)
    val supportHandle = validSupportHandle(pay.supportTelegram)

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (loadFailed) {
            item(key = "status", contentType = "status") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (refreshing) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = accentText())
                        Spacer(Modifier.width(8.dp))
                        Text(if (english) "Refreshing payment details" else "به‌روزرسانی اطلاعات پرداخت", color = muted(), fontSize = 11.sp)
                    }
                    if (loadFailed) {
                        Text(
                            if (english) "Live price could not refresh; payment is paused until it does."
                            else "قیمت زنده به‌روز نشد؛ تا به‌روزرسانی، ادامه پرداخت ممکن نیست.",
                            Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                            color = warnText(), fontSize = 11.sp,
                        )
                        TextButton(onClick = { scope.launch { refresh() } }, Modifier.heightIn(min = 48.dp)) {
                            Text(if (english) "Retry" else "تلاش دوباره", fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        item(key = "plans", contentType = "plans") {
            Text(
                if (english) "Subscription plans" else "پلن‌های اشتراک",
                color = muted(), fontSize = 12.sp, fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(8.dp))
            if (data.plans.isEmpty()) {
                Text(
                    if (english) "No fixed plan is active; choose a custom volume below."
                    else "پلن ثابتی فعال نیست؛ حجم دلخواه را پایین انتخاب کن.",
                    color = muted(), fontSize = 12.sp,
                )
            } else {
                val sortedPlans = data.plans.sortedBy { it.sortOrder }
                Row(
                    Modifier.fillMaxWidth().padding(top = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    sortedPlans.forEachIndexed { index, plan ->
                        val selected = selectedPlanId == plan.id
                        val recommended = sortedPlans.size >= 3 && index == sortedPlans.size / 2
                        Box(Modifier.weight(1f)) {
                            Surface(
                                Modifier.fillMaxWidth()
                                    .semantics(mergeDescendants = true) {
                                        contentDescription = plan.name
                                        this.selected = selected
                                    }
                                    .selectable(selected = selected, role = Role.RadioButton) {
                                        vibrate(context)
                                        selectedPlanId = plan.id
                                        plan.quotaGb?.takeIf { it in 5..200 && it % 5 == 0 }?.let { volumeGb = it }
                                        durationDays = plan.durationDays
                                    }
                                    .then(
                                        if (selected) Modifier.background(
                                            Brush.verticalGradient(
                                                listOf(
                                                    Color(0xFF12D98C).copy(alpha = 0.20f),
                                                    Color(0xFF12D98C).copy(alpha = 0.05f),
                                                ),
                                            ),
                                            RoundedCornerShape(22.dp),
                                        ) else Modifier,
                                    ),
                                shape = RoundedCornerShape(22.dp),
                                color = if (selected) Color.Transparent else MaterialTheme.colorScheme.surfaceContainer,
                                border = BorderStroke(1.dp, if (selected) XnetConnected else MaterialTheme.colorScheme.outlineVariant),
                                shadowElevation = 0.dp,
                            ) {
                                Column(
                                    Modifier.padding(top = 16.dp, start = 8.dp, end = 8.dp, bottom = 14.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text(
                                        if (plan.unlimited) {
                                            if (english) "Unlimited" else "نامحدود"
                                        } else if (english) "${plan.quotaGb} GB"
                                        else toman(plan.quotaGb?.toLong()),
                                        fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1,
                                    )
                                    if (!plan.unlimited && !english) {
                                        Text("گیگ", color = muted(), fontSize = 13.sp)
                                    }
                                    Text(
                                        durationLabel(plan.durationDays, english),
                                        color = muted(), fontSize = 12.5.sp, maxLines = 1,
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        toman(plan.priceToman),
                                        color = if (selected) XnetConnected else MaterialTheme.colorScheme.onSurface,
                                        fontSize = 14.5.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1,
                                    )
                                    Text(
                                        if (english) "Toman" else "تومان",
                                        color = muted(), fontSize = 11.sp,
                                    )
                                }
                            }
                            if (recommended) {
                                Surface(
                                    Modifier.align(Alignment.TopCenter).offset(y = (-10).dp),
                                    shape = XnetPillShape,
                                    color = XnetConnected,
                                ) {
                                    Text(
                                        if (english) "Recommended" else "پیشنهادی",
                                        Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                        color = Color(0xFF04120b),
                                        fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        item(key = "volume", contentType = "volume") {
            Text(
                if (english) "Custom volume · ${toman(data.pricePerGbToman)} Toman / GB" else "حجم دلخواه · هر گیگ ${toman(data.pricePerGbToman)} تومان",
                color = muted(), fontSize = 12.sp, fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(8.dp))
            Surface(
                Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Color(0xFF0A84FF).copy(alpha = 0.22f), Color(0xFF12D98C).copy(alpha = 0.13f)), start = Offset(Float.POSITIVE_INFINITY, 0f), end = Offset(0f, Float.POSITIVE_INFINITY)), RoundedCornerShape(26.dp)), shape = RoundedCornerShape(26.dp),
                color = Color.Transparent, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), shadowElevation = 1.dp,
            ) {
                Row(
                    Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = { vibrate(context); selectedPlanId = null; volumeGb = (volumeGb + 5).coerceAtMost(200) },
                        Modifier.size(52.dp).clip(XnetPillShape)
                            .background(Color(0xFF0A84FF))
                            .semantics { contentDescription = if (english) "Increase volume" else "زیادکردن حجم" },
                    ) { Icon(Icons.Filled.Add, null, tint = MaterialTheme.colorScheme.onPrimary) }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        AnimatedContent(
                            targetState = volumeGb,
                            transitionSpec = {
                                if (reduced) fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                                else (slideInVertically(spring(dampingRatio = 0.78f, stiffness = 520f)) { it / 2 } + fadeIn(tween(150))) togetherWith
                                    (slideOutVertically(spring(dampingRatio = 0.86f, stiffness = 520f)) { -it / 2 } + fadeOut(tween(120)))
                            },
                            label = "volume",
                        ) { gb ->
                            Text(
                                if (english) "$gb GB" else "${toman(gb.toLong())} گیگ",
                                fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.ExtraBold,
                            )
                        }
                        Text(if (english) "From 5 to 200 GB" else "از ۵ تا ۲۰۰ گیگ", color = muted(), fontSize = 11.sp)
                    }
                    IconButton(
                        onClick = { vibrate(context); selectedPlanId = null; volumeGb = (volumeGb - 5).coerceAtLeast(5) },
                        Modifier.size(52.dp).clip(XnetPillShape)
                            .background(Color.White.copy(alpha = 0.12f))
                            .semantics { contentDescription = if (english) "Decrease volume" else "کم‌کردن حجم" },
                    ) { Icon(Icons.Filled.Remove, null, tint = MaterialTheme.colorScheme.onSurface) }
                }
            }
            Slider(
                value = volumeGb.toFloat(),
                onValueChange = { selectedPlanId = null; volumeGb = PurchaseMath.normalizeVolume(it.toInt()) },
                valueRange = 5f..200f,
                steps = 38,
                modifier = Modifier.fillMaxWidth().semantics {
                    contentDescription = if (english) "Volume in gigabytes" else "حجم به گیگابایت"
                    stateDescription = if (english) "$volumeGb GB" else "${toman(volumeGb.toLong())} گیگ"
                },
                colors = SliderDefaults.colors(
                    thumbColor = Color(0xFF0A84FF),
                    activeTrackColor = Color(0xFF0A84FF),
                    inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant,
                ),
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    onClick = { vibrate(context); selectedPlanId = null; volumeGb = 5 },
                    Modifier.heightIn(min = 48.dp).semantics {
                        contentDescription = if (english) "5 GB" else "۵ گیگ"
                        selected = volumeGb == 5
                    },
                ) {
                    Text(
                        if (english) "5 GB" else "۵ گیگ",
                        color = if (volumeGb == 5) Color(0xFF5DB2FF) else muted(),
                        fontWeight = if (volumeGb == 5) FontWeight.ExtraBold else FontWeight.Medium,
                    )
                }
                Spacer(Modifier.weight(1f))
                listOf(60, 40, 20).forEach { gb ->
                    TextButton(
                        onClick = { vibrate(context); selectedPlanId = null; volumeGb = gb },
                        Modifier.heightIn(min = 48.dp).semantics {
                            contentDescription = if (english) "$gb GB" else "${toman(gb.toLong())} گیگ"
                            selected = volumeGb == gb
                        },
                    ) {
                        Text(
                            if (english) "$gb" else toman(gb.toLong()),
                            color = if (volumeGb == gb) Color(0xFF5DB2FF) else muted(),
                            fontWeight = if (volumeGb == gb) FontWeight.ExtraBold else FontWeight.Medium,
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = { vibrate(context); selectedPlanId = null; volumeGb = 200 },
                    Modifier.heightIn(min = 48.dp).semantics {
                        contentDescription = if (english) "200 GB" else "۲۰۰ گیگ"
                        selected = volumeGb == 200
                    },
                ) {
                    Text(
                        if (english) "200 GB" else "۲۰۰ گیگ",
                        color = if (volumeGb == 200) Color(0xFF5DB2FF) else muted(),
                        fontWeight = if (volumeGb == 200) FontWeight.ExtraBold else FontWeight.Medium,
                    )
                }
            }
        }

        item(key = "duration", contentType = "duration") {
            Text(if (english) "Custom duration" else "مدت حجم دلخواه", color = muted(), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Surface(
                Modifier.fillMaxWidth(), shape = XnetPillShape,
                color = Color(0xFF0A84FF).copy(alpha = 0.12f), shadowElevation = 0.dp,
            ) {
                Row(
                    Modifier.padding(5.dp).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    data.customDurations.forEach { pricing ->
                        ChoiceChip(
                            durationLabel(pricing.durationDays, english),
                            selectedPlanId == null && durationDays == pricing.durationDays,
                        ) {
                            vibrate(context); selectedPlanId = null
                            durationDays = pricing.durationDays
                        }
                    }
                }
            }
            durationPricing?.let { pricing ->
                Spacer(Modifier.height(6.dp))
                Text(
                    if (english) {
                        "Custom price: volume × ${toman(data.pricePerGbToman)} Toman × ${pricing.multiplierPercent}% duration factor"
                    } else {
                        "قیمت دلخواه: حجم × ${toman(data.pricePerGbToman)} تومان × ضریب مدت ${toman(pricing.multiplierPercent.toLong())}٪"
                    },
                    color = muted(), fontSize = 11.sp, lineHeight = 17.sp,
                )
            }
        }

        item(key = "summary", contentType = "summary") {
          Surface(Modifier.fillMaxWidth(), shape = XnetCardShape, color = MaterialTheme.colorScheme.surfaceContainer, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), shadowElevation = 1.dp) {
           Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            PurchaseSummaryRow(
                if (english) "Plan" else "پلن",
                selectedPlan?.name ?: if (english) "Custom" else "حجم دلخواه",
            )
            PurchaseSummaryRow(
                if (english) "Volume" else "حجم",
                if (selectedPlan?.unlimited == true) {
                    if (english) "Unlimited" else "نامحدود"
                } else if (english) "${selectedPlan?.quotaGb ?: volumeGb} GB"
                else "${toman((selectedPlan?.quotaGb ?: volumeGb).toLong())} گیگ",
            )
            PurchaseSummaryRow(
                if (english) "Duration" else "مدت",
                durationLabel(selectedPlan?.durationDays ?: durationDays, english),
            )
            PurchaseSummaryRow(if (english) "Payment" else "پرداخت", if (english) "Card-to-card" else "کارت‌به‌کارت")
            Spacer(Modifier.height(16.dp))
            AnimatedContent(
                targetState = price,
                transitionSpec = {
                    if (reduced) fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                    else (slideInVertically(spring(dampingRatio = 0.78f, stiffness = 520f)) { it / 2 } + fadeIn(tween(160))) togetherWith
                        (slideOutVertically(spring(dampingRatio = 0.86f, stiffness = 520f)) { -it / 2 } + fadeOut(tween(130)))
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
                onClick = { submitOrder() },
                // A cached/default (stale) price can never continue: live refresh first.
                enabled = livePrice && !refreshing && orderState != OrderState.SENDING,
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                shape = XnetPillShape,
            ) {
                if (orderState == OrderState.SENDING) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    when {
                        orderState == OrderState.SENDING -> if (english) "Recording order…" else "در حال ثبت سفارش…"
                        !livePrice -> if (english) "Waiting for live price" else "در انتظار قیمت زنده"
                        else -> if (english) "Continue payment" else "ادامه پرداخت"
                    },
                    fontWeight = FontWeight.Bold, fontSize = 15.sp,
                )
            }
            if (!livePrice && !refreshing) {
                Spacer(Modifier.height(8.dp))
                Text(
                    if (english) "The price above may be outdated. Refresh it before paying."
                    else "قیمت بالا ممکن است قدیمی باشد؛ پیش از پرداخت آن را به‌روز کن.",
                    Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                    color = warnText(), fontSize = 11.sp, textAlign = TextAlign.Center,
                )
            }
           }
          }
        }

        if (paymentOpen) {
            item(key = "payment", contentType = "payment") {
                Surface(Modifier.fillMaxWidth(), shape = XnetCardShape, color = MaterialTheme.colorScheme.surfaceContainerHigh, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), shadowElevation = 1.dp) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (english) "Card-to-card payment" else "پرداخت کارت‌به‌کارت", fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
                    // Order result is always stated; failure offers an explicit retry,
                    // and guest mode explains why no order could be recorded.
                    when (orderState) {
                        OrderState.SENDING -> Text(
                            if (english) "Recording your order…" else "در حال ثبت سفارش…",
                            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            color = muted(), fontSize = 12.sp,
                        )
                        OrderState.SENT -> Text(
                            if (english) "Order recorded. Pay by card, then send the receipt to support."
                            else "سفارش ثبت شد؛ کارت‌به‌کارت پرداخت کن و رسید را برای پشتیبانی بفرست.",
                            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            color = okText(), fontSize = 12.sp, lineHeight = 18.sp,
                        )
                        OrderState.FAILED -> Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (english) "The order could not be recorded. Check your connection and retry."
                                else "سفارش ثبت نشد؛ اتصال را بررسی کن و دوباره تلاش کن.",
                                Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Assertive },
                                color = badText(), fontSize = 12.sp, lineHeight = 18.sp,
                            )
                            TextButton(onClick = { submitOrder() }, Modifier.heightIn(min = 48.dp)) {
                                Text(if (english) "Retry order" else "تلاش دوباره", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        OrderState.GUEST -> Text(
                            if (english) "Guest mode: no order was recorded. Sign in first so the purchase is attached to your account, or message support after paying."
                            else "حالت مهمان: سفارشی ثبت نشد. اول وارد حسابت شو تا خرید به حسابت وصل شود، یا بعد از پرداخت به پشتیبانی پیام بده.",
                            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            color = warnText(), fontSize = 12.sp, lineHeight = 18.sp,
                        )
                        OrderState.IDLE -> Unit
                    }
                    orderDetails?.takeIf { orderState == OrderState.SENT }?.let { order ->
                        Surface(
                            Modifier.fillMaxWidth(), shape = XnetCardShape,
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                        ) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    if (english) "Order code" else "کد سفارش",
                                    color = muted(), fontSize = 12.sp, fontWeight = FontWeight.Bold,
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        order.code,
                                        Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                                        fontSize = 20.sp, fontWeight = FontWeight.ExtraBold,
                                    )
                                    IconButton(
                                        modifier = Modifier.size(48.dp).semantics {
                                            contentDescription = if (english) "Copy order code" else "کپی کد سفارش"
                                        },
                                        onClick = {
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                            cm?.setPrimaryClip(ClipData.newPlainText("order-code", order.code))
                                            copiedOrderCode = true
                                        },
                                    ) { Icon(Icons.Filled.ContentCopy, null, tint = accentText()) }
                                }
                                if (copiedOrderCode) Text(
                                    if (english) "Order code copied" else "کد سفارش کپی شد",
                                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                    color = okText(), fontSize = 11.sp,
                                )
                                Text(
                                    if (english) {
                                        "Username: ${order.username} · ${order.plan.name} · ${toman(order.amountToman)} Toman"
                                    } else {
                                        "نام کاربری: ${order.username} · ${order.plan.name} · ${toman(order.amountToman)} تومان"
                                    },
                                    color = muted(), fontSize = 12.sp, lineHeight = 18.sp,
                                )
                                Text(
                                    if (english) "Send this code with your receipt so support can identify the payment."
                                    else "این کد را همراه رسید بفرست تا پشتیبانی پرداختت را سریع پیدا کند.",
                                    color = muted(), fontSize = 11.sp, lineHeight = 17.sp,
                                )
                            }
                        }
                    }
                    when {
                        cardValid -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(cardGrouped(pay.cardNumber), Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                IconButton(
                                    modifier = Modifier.size(48.dp).semantics {
                                        contentDescription = if (english) "Copy card number" else "کپی شماره کارت"
                                    },
                                    onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        val clip = ClipData.newPlainText("card", normalizedCardDigits(pay.cardNumber))
                                        // Sensitive clip: kept out of clipboard previews/history UI.
                                        clip.description.extras = android.os.PersistableBundle().apply {
                                            putBoolean("android.content.extra.IS_SENSITIVE", true)
                                        }
                                        cm?.setPrimaryClip(clip)
                                        copied = true
                                    },
                                ) { Icon(Icons.Filled.ContentCopy, null, tint = accentText()) }
                            }
                            if (copied) Text(
                                if (english) "Card number copied" else "شماره کارت کپی شد",
                                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                color = okText(), fontSize = 11.sp,
                            )
                            if (pay.cardHolder.isNotBlank()) {
                                Text((if (english) "Card holder: " else "به نام: ") + pay.cardHolder.trim(), color = muted(), fontSize = 12.sp)
                            }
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
                            runCatching { uriHandler.openUri(telegramSupportUrl(supportHandle, orderDetails?.takeIf { orderState == OrderState.SENT }, english)) }
                        },
                        Modifier.fillMaxWidth().heightIn(min = 54.dp),
                        shape = XnetPillShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                    ) {
                        Icon(Icons.Filled.Send, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(7.dp))
                        Text(
                            (if (english) "Send receipt to @" else "ارسال رسید به @") + supportHandle,
                            fontWeight = FontWeight.Bold, fontSize = 13.sp,
                        )
                    }
                }
                }
            }
        }
        item(key = "bottom") { Spacer(Modifier.height(8.dp)) }
    }
}
