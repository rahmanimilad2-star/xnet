package com.milad.vpn.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.milad.vpn.data.PlansResponse
import com.milad.vpn.data.PurchasePlan
import com.milad.vpn.data.Repository
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale

private fun toman(n: Long?): String =
    if (n == null) "—" else NumberFormat.getNumberInstance(Locale("fa", "IR")).format(n)

private fun cardGrouped(card: String): String =
    card.filter { it.isDigit() }.chunked(4).joinToString(" ")

@Composable
fun PurchaseScreen(english: Boolean) {
    var data by remember { mutableStateOf<PlansResponse?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<PurchasePlan?>(null) }
    var copied by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current

    LaunchedEffect(Unit) {
        runCatching { Repository.api.plans() }
            .onSuccess { data = it }
            .onFailure { error = it.message }
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(if (english) "Buy subscription" else "خرید اشتراک",
                fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
            Text(
                if (english) "Pick a plan, pay card-to-card, send the receipt to support."
                else "پلن را انتخاب کن، کارت‌به‌کارت پرداخت کن، رسید را برای پشتیبانی بفرست.",
                color = muted(), fontSize = 13.sp,
            )
            data?.let {
                Text(
                    if (english) "Price: ${toman(it.pricePerGbToman)} Toman per GB"
                    else "قیمت هر گیگ: ${toman(it.pricePerGbToman)} تومان",
                    color = Cyan, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                )
            }
        }

        when {
            error != null -> item {
                Text(error ?: "", color = Bad)
                Button(onClick = {
                    error = null
                    scope.launch {
                        runCatching { Repository.api.plans() }
                            .onSuccess { data = it }.onFailure { error = it.message }
                    }
                }) { Text(if (english) "Retry" else "تلاش دوباره") }
            }
            data == null -> item { CircularProgressIndicator(color = Cyan) }
            else -> {
                items(data!!.plans, key = { it.id }) { plan ->
                    val isSel = selected?.id == plan.id
                    Surface(
                        Modifier.fillMaxWidth().clickable {
                            selected = plan; copied = false
                            scope.launch { Repository.api.orderIntent(plan.id) }
                        },
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(if (isSel) 2.dp else 1.dp,
                            if (isSel) Cyan else MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(plan.titleFa, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                Text(
                                    if (english) "${plan.durationDays} days" else "${plan.durationDays} روز",
                                    color = muted(), fontSize = 12.sp,
                                )
                            }
                            Text("${toman(plan.priceToman)} ${if (english) "Toman" else "تومان"}",
                                color = Cyan, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }

                selected?.let { plan ->
                    item {
                        val pay = data!!.payment
                        Surface(
                            Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, Cyan.copy(alpha = .45f)),
                        ) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    if (english) "Amount: ${toman(plan.priceToman)} Toman"
                                    else "مبلغ قابل پرداخت: ${toman(plan.priceToman)} تومان",
                                    fontWeight = FontWeight.ExtraBold, fontSize = 16.sp,
                                )
                                if (pay.configured) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(cardGrouped(pay.cardNumber), Modifier.weight(1f),
                                            fontWeight = FontWeight.Bold, fontSize = 17.sp)
                                        IconButton(onClick = {
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            cm.setPrimaryClip(ClipData.newPlainText("card", pay.cardNumber))
                                            copied = true
                                        }) { Icon(Icons.Filled.ContentCopy, null, tint = Cyan) }
                                    }
                                    if (copied) Text(if (english) "Card number copied" else "شماره کارت کپی شد",
                                        color = Ok, fontSize = 12.sp)
                                    Text(
                                        (if (english) "Card holder: " else "به نام: ") + pay.cardHolder,
                                        color = muted(), fontSize = 13.sp,
                                    )
                                } else {
                                    Text(
                                        if (english) "Card details are not set yet; message support."
                                        else "شماره کارت هنوز ثبت نشده؛ به پشتیبانی پیام بده.",
                                        color = Warn, fontSize = 13.sp,
                                    )
                                }
                                Text(
                                    if (english) "After payment, send the receipt to support; activation is manual."
                                    else "بعد از پرداخت، رسید را برای پشتیبانی بفرست؛ فعال‌سازی دستی انجام می‌شود.",
                                    color = muted(), fontSize = 13.sp,
                                )
                                Button(
                                    onClick = {
                                        val u = pay.supportTelegram.trim().removePrefix("@")
                                            .ifBlank { "rahmani208" }
                                        runCatching { uriHandler.openUri("https://t.me/$u") }
                                    },
                                    Modifier.fillMaxWidth().height(50.dp),
                                    shape = RoundedCornerShape(14.dp),
                                ) {
                                    Icon(Icons.Filled.Send, null)
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        (if (english) "Send receipt to " else "ارسال رسید به ") +
                                            pay.supportTelegram.ifBlank { "@rahmani208" },
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}
