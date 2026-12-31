package com.milad.vpn.ui

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.zIndex
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.activity.compose.BackHandler
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke as DrawStroke
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.milad.vpn.R
import com.milad.vpn.data.Account
import com.milad.vpn.data.AppUpdateException
import com.milad.vpn.data.AppUpdater
import com.milad.vpn.data.AppVersionInfo
import com.milad.vpn.data.Repository
import com.milad.vpn.data.VpnConfig
import com.milad.vpn.data.Announcement
import com.milad.vpn.vpn.Phase
import com.milad.vpn.vpn.VpnStatus
import com.milad.vpn.vpn.XrayCore
import com.milad.vpn.vpn.AppVpnService
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

// ------------------------------------------------------------------------------------ tokens
private const val DEVELOPER_NAME = "M.R"
private const val APP_TITLE = "Xnet"
private const val SUPPORT_TELEGRAM = "@rahmani208"

// Corner shape tokens (audit 12): Shape-typed, distinct from the Dp radius tokens
// (RadiusSm/Md/Lg/Xl in XnetDesign.kt) so RoundedCornerShape overloads stay unambiguous.
private val CornerShapeSm = RoundedCornerShape(RadiusSm)
private val CornerShapeMd = RoundedCornerShape(RadiusMd)
private val CornerShapeLg = RoundedCornerShape(RadiusLg)
private val CornerShapeXl = RoundedCornerShape(RadiusXl)
private val CardShape = CornerShapeLg

/**
 * Reduced motion (audit 4): true when the system animator duration scale is 0
 * (Developer options / accessibility "remove animations"). Decorative infinite
 * animations become static; state animations (colour, press, progress) stay.
 * If the design branch lands LocalReducedMotion in XnetDesign, swap this body for it.
 */
@Composable
private fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        try {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        } catch (_: Exception) {
            false
        }
    }
}

// ---------------------------------------------------------------------------------- haptics
private var lastVibrationAt = 0L

/** Short, subtle tick; [strong] only for connect/disconnect. Rate-limited, never continuous. */
internal fun vibrate(context: Context, strong: Boolean = false) {
    val now = SystemClock.elapsedRealtime()
    if (now - lastVibrationAt < 80) return
    lastVibrationAt = now
    try {
        val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        if (vibrator == null || !vibrator.hasVibrator()) return
        val amplitude = if (vibrator.hasAmplitudeControl()) (if (strong) 120 else 60) else VibrationEffect.DEFAULT_AMPLITUDE
        vibrator.vibrate(VibrationEffect.createOneShot(if (strong) 35L else 15L, amplitude))
    } catch (_: Exception) {
    }
}

// ------------------------------------------------------------------------------------- root
@Composable
fun AppRoot(
    vm: MainViewModel,
    onStartVpn: () -> Unit,
    english: Boolean,
    onLanguageChange: (Boolean) -> Unit,
    darkMode: Boolean,
    onDarkModeChange: (Boolean) -> Unit,
) {
    val loginUi by vm.loginUi.collectAsStateWithLifecycle()
    AppTheme(darkTheme = darkMode) {
        if (!loginUi.loggedIn) {
            LoginScreen(
                loading = loginUi.loading,
                error = if (english && loginUi.loginErrorCode == "ALREADY_ACTIVE") "This account is already active on another device." else loginUi.loginError,
                english = english,
                offlineAvailable = vm.canContinueOffline,
                onLogin = vm::login,
                onRegister = vm::register,
                onImportConfig = vm::importConfig,
                canReturnToGuest = vm.canReturnToGuest,
                onReturnToGuest = vm::returnToGuest,
            )
        } else {
            MainScaffold(vm, onStartVpn, english, darkMode, onLanguageChange, onDarkModeChange)
        }
    }
}

// ------------------------------------------------------------------------------------ login
@Composable
fun LoginScreen(
    loading: Boolean,
    error: String?,
    english: Boolean,
    offlineAvailable: Boolean = false,
    onLogin: (String, String) -> Unit,
    onRegister: (String, String) -> Unit = { _, _ -> },
    onContinueOffline: () -> Unit = {},
    onImportConfig: suspend (String) -> String? = { "Import is unavailable" },
    canReturnToGuest: Boolean = false,
    onReturnToGuest: () -> Unit = {},
) {
    BackHandler(enabled = canReturnToGuest) { onReturnToGuest() }
    var user by rememberSaveable { mutableStateOf(com.milad.vpn.data.Repository.session.username.orEmpty()) }
    var pass by remember { mutableStateOf("") }
    // Visibility choice survives rotation (the password itself never does),
    // but a shown password auto-hides so it is never left on screen.
    var show by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(show) { if (show) { delay(15_000); show = false } }
    LaunchedEffect(loading) { if (loading) show = false }
    var registerMode by rememberSaveable { mutableStateOf(false) }
    var showImport by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }
    val context = LocalContext.current
    val compact = LocalXnetCompact.current

    if (showImport) {
        ConfigImportDialog(
            english = english, value = importText,
            onValueChange = { importText = it },
            onDismiss = { showImport = false; importText = "" },
            onImport = { onImportConfig(importText) },
        )
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(
            Modifier
                .fillMaxHeight()
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .systemBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = if (compact) 16.dp else 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (canReturnToGuest) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
                    TextButton(onClick = onReturnToGuest, modifier = Modifier.heightIn(min = 48.dp), shape = XnetPillShape, colors = ButtonDefaults.textButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, contentColor = MaterialTheme.colorScheme.onSurface)) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (english) "Back to guest mode" else "بازگشت به حالت مهمان")
                    }
                }
            }
            Spacer(Modifier.height(if (compact) 22.dp else 42.dp))
            XnetLogo(
                size = if (compact) 78.dp else 92.dp,
                borderColor = MaterialTheme.colorScheme.outlineVariant,
                contentDescription = "XNET",
            )
            Spacer(Modifier.height(if (compact) 10.dp else 14.dp))
            Text("XNET", color = MaterialTheme.colorScheme.onSurface, fontSize = if (compact) 23.sp else 25.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 2.sp, lineHeight = 27.sp)
            Text(
                if (english) "PRIVATE NETWORK" else "شبکه خصوصی",
                color = muted(), fontSize = 11.5.sp, fontWeight = FontWeight.Medium,
                letterSpacing = if (english) 1.2.sp else 0.sp, lineHeight = 14.sp,
            )
            Spacer(Modifier.height(if (compact) 18.dp else 26.dp))

            Surface(
                shape = CornerShapeXl,
                color = XnetTransparent,
                modifier = Modifier.fillMaxWidth().widthIn(max = 420.dp),
            ) {
                Column(Modifier.padding(if (compact) 16.dp else 22.dp), verticalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 14.dp)) {
                    Text(if (registerMode) { if (english) "Create your account" else "ساخت حساب رایگان" } else { if (english) "Enter the network" else "ورود به شبکه" }, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                    Text(
                        if (registerMode) { if (english) "Create an account to get free XNET access." else "حساب بساز تا دسترسی رایگان XNET به‌صورت خودکار فعال شود." } else { if (english) "Sign in with your XNET account." else "با حساب کاربری XNET خود وارد شوید." },
                        color = muted(), fontSize = 13.sp,
                    )
                    OutlinedTextField(
                        value = user, onValueChange = { user = it },
                        label = { Text(if (english) "Username" else "نام کاربری") },
                        leadingIcon = { Icon(Icons.Filled.Person, null) },
                        singleLine = true, shape = XnetPillShape, colors = xnetFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next),
                    )
                    OutlinedTextField(
                        value = pass, onValueChange = { pass = it },
                        label = { Text(if (english) "Password" else "رمز عبور") },
                        leadingIcon = { Icon(Icons.Filled.Lock, null) },
                        singleLine = true, shape = XnetPillShape, colors = xnetFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                        visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                        trailingIcon = {
                            IconButton(onClick = { vibrate(context); show = !show }) {
                                Icon(
                                    if (show) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = if (show) {
                                        if (english) "Hide password" else "پنهان‌کردن رمز عبور"
                                    } else {
                                        if (english) "Show password" else "نمایش رمز عبور"
                                    },
                                )
                            }
                        },
                    )
                    AnimatedVisibility(visible = error != null, enter = fadeIn(), exit = fadeOut()) {
                        Surface(color = Bad.copy(alpha = 0.12f), shape = CornerShapeSm, modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.ErrorOutline, null, tint = badText(), modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(error.orEmpty(), color = badText(), fontSize = 13.sp)
                            }
                        }
                    }
                    GradientButton(
                        english = english,
                        text = if (registerMode) { if (english) "Create account" else "ایجاد حساب" } else { if (english) "Sign in" else "ورود" },
                        loading = loading,
                        onClick = { vibrate(context); show = false; if (registerMode) onRegister(user, pass) else onLogin(user, pass) },
                    )
                    TextButton(
                        onClick = { registerMode = !registerMode; show = false },
                        enabled = !loading,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        shape = XnetPillShape,
                        colors = ButtonDefaults.textButtonColors(contentColor = accentText()),
                    ) {
                        Text(if (registerMode) { if (english) "Already have an account? Sign in" else "حساب داری؟ وارد شو" }
                            else { if (english) "New to XNET? Create a free account" else "حساب نداری؟ ثبت‌نام رایگان" })
                    }
                    Button(
                        onClick = { vibrate(context); showImport = true },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = XnetPillShape,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest, contentColor = MaterialTheme.colorScheme.onSurface),
                    ) {
                        Icon(Icons.Filled.AddLink, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (english) "Use my own VPN config" else "ورود با کانفیگ شخصی", fontWeight = FontWeight.Bold)
                    }
                    AnimatedVisibility(visible = offlineAvailable) {
                        Text(
                            if (english) "If the server is offline, your saved username and password will be checked securely on this device." else "اگر سرور خاموش باشد، نام کاربری و رمز ذخیره‌شده شما به‌صورت امن روی همین گوشی بررسی می‌شود.",
                            color = muted(), fontSize = 11.sp,
                        )
                    }
                }
            }
            Spacer(Modifier.height(if (compact) 14.dp else 24.dp))
        }
    }
}

/** Unified dialog (audit 16): one radius/surface, scrollable body for large fonts/landscape, 48dp buttons. */
@Composable
private fun XnetDialog(
    title: String,
    confirmText: String,
    onConfirm: () -> Unit,
    dismissText: String,
    onDismiss: () -> Unit,
    confirmEnabled: Boolean = true,
    confirmColor: Color? = null,
    icon: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = icon,
        title = { Text(title, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(
                Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
            ) { content() }
        },
        confirmButton = {
            Button(
                onClick = onConfirm, enabled = confirmEnabled, shape = XnetPillShape,
                modifier = Modifier.heightIn(min = 48.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = confirmColor ?: MaterialTheme.colorScheme.primary,
                    contentColor = if (confirmColor == null) MaterialTheme.colorScheme.onPrimary else XnetWhite,
                ),
            ) { Text(confirmText, fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss, shape = XnetPillShape,
                modifier = Modifier.heightIn(min = 48.dp),
                colors = ButtonDefaults.textButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
            ) { Text(dismissText, fontWeight = FontWeight.SemiBold) }
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = CornerShapeXl,
    )
}

@Composable
private fun ConfigImportDialog(
    english: Boolean, value: String, onValueChange: (String) -> Unit,
    onDismiss: () -> Unit, onImport: suspend () -> String?,
) {
    val scope = rememberCoroutineScope()
    var importing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    XnetDialog(
        title = if (english) "Import VPN subscription" else "واردکردن اشتراک VPN",
        confirmText = if (english) "Import and continue" else "ذخیره و ادامه",
        confirmEnabled = value.isNotBlank() && !importing,
        onConfirm = {
            scope.launch {
                importing = true
                val result = runCatching { onImport() }.getOrElse { it.message ?: "Import failed" }
                importing = false
                if (result == null) onDismiss() else error = result
            }
        },
        dismissText = if (english) "Cancel" else "انصراف",
        onDismiss = { if (!importing) onDismiss() },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                if (english) "Paste a subscription URL, a Base64 subscription, or one or more VLESS, VMess, Trojan or Shadowsocks links. Imported servers stay on this device."
                else "لینک سابسکریپشن، متن Base64 اشتراک یا یک/چند لینک VLESS، VMess، Trojan و Shadowsocks را وارد کن. سرورها فقط روی همین گوشی ذخیره می‌شوند.",
                color = muted(), fontSize = 12.sp,
            )
            OutlinedTextField(value = value, onValueChange = { onValueChange(it); error = null },
                modifier = Modifier.fillMaxWidth(), minLines = 3, maxLines = 6,
                placeholder = { Text("https://…  یا  vless://…") }, shape = CornerShapeLg, colors = xnetFieldColors(), enabled = !importing)
            if (error != null) Text(error!!, color = badText(), fontSize = 12.sp)
            if (importing) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator(Modifier.size(17.dp), strokeWidth = 2.dp)
                Text(if (english) "Downloading and reading subscription…" else "در حال دریافت و خواندن اشتراک…", color = muted(), fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun GradientButton(text: String, loading: Boolean = false, english: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .height(if (LocalXnetCompact.current) 48.dp else 52.dp)
            .clip(XnetPillShape)
            .background(MaterialTheme.colorScheme.primary.copy(alpha = if (loading) 0.6f else 1f))
            .semantics(mergeDescendants = true) {
                contentDescription = text
                if (loading) stateDescription = if (english) "Loading" else "در حال بارگذاری"
            }
            .clickable(enabled = !loading, role = Role.Button, onClickLabel = text, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (loading) CircularProgressIndicator(Modifier.size(22.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp)
        else Text(text, color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold, fontSize = 14.5.sp, maxLines = 2, textAlign = TextAlign.Center)
    }
}

// ------------------------------------------------------------------------------------ shell

/**
 * The approved blue-hexagon X is the full XNET identity mark for login, headers,
 * drawer, account and purchase. The VPN power control intentionally uses only
 * a drawn animated X, so identity artwork and the switch stay distinct.
 * Decorative by default; interactive parents provide the accessible label.
 */
@Composable
internal fun XnetLogo(
    size: Dp,
    modifier: Modifier = Modifier,
    alpha: Float = 1f,
    saturation: Float = 1f,
    rotationDegrees: Float = 0f,
    borderColor: Color? = null,
    contentDescription: String? = null,
    stateColor: Color = Brand,
) {
    Box(
        modifier.size(size).then(if (contentDescription != null) Modifier.semantics { this.contentDescription = contentDescription } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        HexagonSlashMark(
            fill = if (saturation < 0.5f) XnetIdle else Color(0xFF0B1D33),
            edge = borderColor ?: stateColor,
            slash = XnetWhite.copy(alpha = alpha.coerceIn(0f, 1f)),
            cross = stateColor.copy(alpha = 0.55f * alpha.coerceIn(0f, 1f)),
            modifier = Modifier.fillMaxSize().graphicsLayer { rotationZ = rotationDegrees },
        )
    }
}

@Composable
internal fun HexagonSlashMark(fill: Color, edge: Color, slash: Color, cross: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.clearAndSetSemantics { }) {
        val w = size.width; val h = size.height
        val path = Path().apply {
            moveTo(w * .50f, h * .035f); lineTo(w * .90f, h * .255f); lineTo(w * .90f, h * .745f)
            lineTo(w * .50f, h * .965f); lineTo(w * .10f, h * .745f); lineTo(w * .10f, h * .255f); close()
        }
        drawPath(path, brush = Brush.linearGradient(listOf(fill.copy(alpha=.82f), fill, fill.copy(alpha=.72f)), Offset(0f,0f), Offset(w,h)))
        drawPath(path, color = edge, style = DrawStroke(width = size.minDimension * .035f))
        val inner = Path().apply {
            moveTo(w*.50f,h*.10f); lineTo(w*.84f,h*.29f); lineTo(w*.84f,h*.71f); lineTo(w*.50f,h*.90f); lineTo(w*.16f,h*.71f); lineTo(w*.16f,h*.29f); close()
        }
        drawPath(inner, color = edge.copy(alpha=.28f), style = DrawStroke(width = size.minDimension * .012f))
        drawLine(cross, Offset(w*.34f,h*.70f), Offset(w*.66f,h*.30f), strokeWidth=size.minDimension*.105f, cap=StrokeCap.Round)
        drawLine(slash, Offset(w*.34f,h*.30f), Offset(w*.66f,h*.70f), strokeWidth=size.minDimension*.125f, cap=StrokeCap.Round)
    }
}

@Composable
private fun HamburgerButton(english: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .semantics { contentDescription = if (english) "Settings" else "تنظیمات" }
            .clickable(role = Role.Button, onClickLabel = if (english) "Open settings" else "بازکردن تنظیمات", onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.width(18.dp).height(2.dp).clip(XnetPillShape).background(MaterialTheme.colorScheme.onSurface))
            Box(Modifier.width(18.dp).height(2.dp).clip(XnetPillShape).background(MaterialTheme.colorScheme.onSurface))
        }
    }
}

@Composable
private fun BrandLockup(english: Boolean, compact: Boolean = false) {
    Row(Modifier.height(48.dp), verticalAlignment = Alignment.CenterVertically) {
        XnetLogo(
            size = 44.dp,
            borderColor = MaterialTheme.colorScheme.outlineVariant,
        )
        Spacer(Modifier.width(10.dp))
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Column(
                Modifier.height(48.dp),
                horizontalAlignment = Alignment.Start,
                verticalArrangement = Arrangement.Center,
            ) {
                Text("XNET", fontSize = if (compact) 20.sp else 21.sp, lineHeight = 22.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.6.sp, maxLines = 1)
                Text(
                    if (english) "PRIVATE NETWORK" else "شبکه خصوصی",
                    color = muted(), fontSize = 11.sp, lineHeight = 14.sp,
                    letterSpacing = if (english) 1.sp else 0.sp, maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun XnetTopBar(tab: Int, english: Boolean, onMenu: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HamburgerButton(english, onMenu)
        Spacer(Modifier.width(12.dp))
        Text(navLabels(english)[tab], fontSize = if (tab == 2) 24.sp else 21.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
        Spacer(Modifier.weight(1f))
        XnetLogo(size = 42.dp, borderColor = MaterialTheme.colorScheme.outlineVariant)
    }
}

internal enum class AccountDestination { SPLIT_TUNNEL, PRIVACY, APP_UPDATE }

@Composable
private fun SettingsDrawer(
    english: Boolean, darkMode: Boolean, currentTab: Int,
    onNavigate: (Int) -> Unit,
    onAccountDestination: (AccountDestination) -> Unit = {},
    onLanguageChange: (Boolean) -> Unit,
    onDarkModeChange: (Boolean) -> Unit,
    onClose: () -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    var query by rememberSaveable { mutableStateOf("") }
    var autoConnect by remember { mutableStateOf(Repository.session.autoConnectOnLaunch) }
    // section: 0 = connection, 1 = support. selectedTab is set only for the entry
    // that canonically represents a tab, so the highlight is never faked.
    data class DrawerEntry(
        val fa: String, val en: String, val icon: ImageVector,
        val section: Int, val selectedTab: Int? = null, val action: () -> Unit,
    )
    val latestNavigate = rememberUpdatedState(onNavigate)
    val latestAccountDestination = rememberUpdatedState(onAccountDestination)
    val latestClose = rememberUpdatedState(onClose)
    // Memoized so tab changes / drawer animation frames do not rebuild and
    // re-filter the entry list; actions always call the latest callbacks.
    val entries = remember(english, query, uriHandler) {
        listOf(
            DrawerEntry("حساب کاربری", "Account", Icons.Filled.Person, section = 0, selectedTab = 3) { latestNavigate.value(3) },
            DrawerEntry("تقسیم تونل", "Split tunneling", Icons.Filled.CallSplit, section = 0) { latestAccountDestination.value(AccountDestination.SPLIT_TUNNEL) },
            DrawerEntry("حریم خصوصی", "Privacy", Icons.Filled.Shield, section = 0) { latestAccountDestination.value(AccountDestination.PRIVACY) },
            DrawerEntry("اعلان‌ها", "Notifications", Icons.Filled.NotificationsNone, section = 1) { latestNavigate.value(0) },
            DrawerEntry("بررسی آپدیت", "Check for updates", Icons.Filled.Refresh, section = 1) { latestAccountDestination.value(AccountDestination.APP_UPDATE) },
            DrawerEntry("پشتیبانی", "Support", Icons.Filled.ChatBubbleOutline, section = 1) {
                runCatching { uriHandler.openUri("https://t.me/rahmani208") }; latestClose.value()
            },
        ).filter { query.isBlank() || (if (english) it.en else it.fa).contains(query, ignoreCase = true) }
    }
    ModalDrawerSheet(
        modifier = Modifier.widthIn(max = 340.dp).fillMaxHeight(),
        drawerContainerColor = MaterialTheme.colorScheme.background,
        drawerContentColor = MaterialTheme.colorScheme.onSurface,
        drawerShape = RoundedCornerShape(topEnd = RadiusXl, bottomEnd = RadiusXl),
    ) {
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 20.dp, vertical = 18.dp),
        ) {
            // Scrollable entries; the search/language footer stays pinned below.
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                BrandLockup(english)
                Spacer(Modifier.height(28.dp))
                if (entries.isEmpty()) {
                    Text(
                        if (english) "No settings match your search." else "تنظیمی با این جست‌وجو پیدا نشد.",
                        color = muted(), fontSize = 13.sp,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                var lastSection = -1
                entries.forEach { entry ->
                    if (entry.section != lastSection) {
                        if (lastSection != -1) Spacer(Modifier.height(18.dp))
                        Text(
                            if (entry.section == 0) {
                                if (english) "CONNECTION" else "اتصال"
                            } else if (english) "SUPPORT" else "پشتیبانی",
                            color = muted(), fontSize = 11.sp, fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(8.dp))
                        lastSection = entry.section
                    }
                    val selected = entry.selectedTab != null && entry.selectedTab == currentTab
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(CornerShapeSm)
                            .background(if (selected) MaterialTheme.colorScheme.surfaceContainerHigh else XnetTransparent)
                            .semantics(mergeDescendants = true) {
                                contentDescription = if (english) entry.en else entry.fa
                                this.selected = selected
                            }
                            .clickable(role = Role.Button, onClick = entry.action)
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(entry.icon, null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(14.dp))
                        Text(if (english) entry.en else entry.fa, fontSize = 15.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Bolt, null, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(14.dp))
                    Text(if (english) "Auto-connect" else "اتصال خودکار", Modifier.weight(1f), fontSize = 15.sp)
                    Switch(
                        checked = autoConnect,
                        onCheckedChange = {
                            autoConnect = it; Repository.session.autoConnectOnLaunch = it
                        },
                        modifier = Modifier.semantics {
                            contentDescription = if (english) "Auto-connect" else "اتصال خودکار"
                        },
                    )
                }
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(if (darkMode) Icons.Filled.DarkMode else Icons.Filled.LightMode, null, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(14.dp))
                    Text(if (english) "Dark mode" else "حالت تاریک", Modifier.weight(1f), fontSize = 15.sp)
                    Switch(
                        checked = darkMode, onCheckedChange = onDarkModeChange,
                        modifier = Modifier.semantics {
                            contentDescription = if (english) "Dark mode" else "حالت تاریک"
                        },
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = query, onValueChange = { query = it },
                    modifier = Modifier.weight(1f).semantics {
                        contentDescription = if (english) "Search settings" else "جست‌وجوی تنظیمات"
                    },
                    singleLine = true,
                    shape = XnetPillShape, colors = xnetFieldColors(),
                    placeholder = { Text(if (english) "Search" else "جست‌وجو", fontSize = 13.sp) },
                    leadingIcon = { Icon(Icons.Filled.Search, null, Modifier.size(19.dp)) },
                    trailingIcon = if (query.isNotEmpty()) {
                        {
                            IconButton(onClick = { query = "" }, modifier = Modifier.size(48.dp)) {
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = if (english) "Clear search" else "پاک‌کردن جست‌وجو",
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    } else null,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                )
                Spacer(Modifier.width(10.dp))
                Box(
                    Modifier.size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .semantics(mergeDescendants = true) {
                            contentDescription = if (english) "Language" else "زبان"
                            stateDescription = if (english) "English" else "فارسی"
                        }
                        .clickable(
                            role = Role.Button,
                            onClickLabel = if (english) "Switch to Persian" else "تغییر زبان به انگلیسی",
                        ) { onLanguageChange(!english) },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.Translate, null, Modifier.size(21.dp)) }
            }
        }
    }
}

/** Persian/Arabic-Indic digits -> Latin, so numeric patterns match in either script. */
internal fun normalizeDigits(raw: String): String = buildString(raw.length) {
    for (c in raw) append(
        when (c) {
            in '۰'..'۹' -> '0' + (c - '۰')
            in '٠'..'٩' -> '0' + (c - '٠')
            '٫' -> '.'
            '٬' -> ','
            else -> c
        },
    )
}

/**
 * Strip anything that must never be shown in a server name/country: emails,
 * UUIDs, IPs, dates, URLs/hosts, labelled secrets and long token-like runs.
 * Applied before any display, search or sort use of upstream-provided text.
 */
// Compiled once for the process: server presentation is prepared in the
// background and must never allocate dozens of Regex objects per config.
private object ServerTextRegex {
    val r1 = Regex("(?i)\\b[a-z][a-z0-9+.-]*://\\S+")
    val r2 = Regex("(?i)\\b[\\w.+-]+@[\\w-]+(\\.[\\w-]+)+\\b")
    val r3 = Regex("(?<![\\w.])@[A-Za-z0-9_]{3,32}\\b")
    val r4 = Regex("(?i)\\{?\\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\b\\}?")
    val r5 = Regex("\\b\\d{1,3}(\\.\\d{1,3}){3}(:\\d{1,5})?\\b")
    val r6 = Regex("(?i)\\[[0-9a-f:]+(?:%[a-z0-9_-]+)?](:\\d{1,5})?")
    val r7 = Regex("(?i)\\b(?:[0-9a-f]{1,4}:){2,7}[0-9a-f]{1,4}\\b")
    val r8 = Regex("\\b\\d{4}[-/.]\\d{1,2}[-/.]\\d{1,2}([T ]\\d{1,2}:\\d{2}(:\\d{2})?)?\\b")
    val r9 = Regex("\\b\\d{1,2}[-/.]\\d{1,2}[-/.]\\d{2,4}\\b")
    val r10 = Regex("(?i)\\b\\d{1,2}\\s+(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\\s+\\d{4}\\b")
    val r11 = Regex("(?i)\\b(jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\\s+\\d{1,2},?\\s+\\d{4}\\b")
    val r12 = Regex("(?i)\\b(token|password|passwd|secret|uuid|guid|api[-_ ]?key|auth|session|username|user|id)\\s*[:：=#]?\\s*[\"']?\\S+[\"']?")
    val r13 = Regex("(?:نام\\s*کاربری|یوزرنیم|رمز(?:\\s*عبور)?|توکن)\\s*[:：=#]?\\s*[\"']?\\S+[\"']?")
    val r14 = Regex("\\b[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}(\\.[A-Za-z0-9_-]{4,})?\\b")
    val r15 = Regex("(?i)\\b(?=[a-z0-9.-]*[a-z])[a-z0-9-]+(\\.[a-z0-9-]+)+\\b(?::\\d{1,5})?(?:/\\S*)?")
    val r16 = Regex("\\b[A-Za-z0-9+/=_-]{16,}\\b")
    val r17 = Regex("(?i)\\b[0-9a-f]{8}([-_][0-9a-f]{4,})+\\b")
    val r18 = Regex("[\\uD83C-\\uDBFF\\uDC00-\\uDFFF\\u2600-\\u27BF\\uFE0F]")
    val r19 = Regex("(?i)(remaining|quota|volume|حجم\\s*باقی.?مانده|باقی.?مانده)\\s*[:：]?\\s*[\\d.,]+\\s*(?:gb|mb|tb|gib|mib|tib|گیگابایت|گیگ|مگابایت|مگ|ترابایت|ترا)?")
    val r20 = Regex("(?i)[\\d.,]+\\s*(?:gb|mb|tb|gib|mib|tib|kb)\\b")
    val r21 = Regex("[\\d.,]+\\s*(?:گیگابایت|گیگ|مگابایت|مگ|ترابایت|ترا|کیلوبایت)")
    val r22 = Regex("(?i)[\\d.,]+\\s*(?:day|days)\\b")
    val r23 = Regex("[\\d.,]+\\s*روز")
    val r24 = Regex("(?i)\\b(remaining|quota|volume|expires?|expiry|left|subscription|subsc[ri]ption|vless|vmess|trojan|shadowsocks|ss|direct|tunnel)\\b")
    val r25 = Regex("حجم|باقی.?مانده|انقضا|اعتبار")
    val r26 = Regex("[|/\\\\_\\-–—:：]+")
    val r27 = Regex("\\s+")
    val r28 = Regex("(?i)[\\d.,]+\\s*(?:gb|mb|tb|gib|mib|tib|day|days)\\b")
    val r29 = Regex("[\\d.,]+\\s*(?:روز|گیگابایت|گیگ|مگابایت|مگ|ترابایت|ترا)")
    val r30 = Regex("(?i)\\b(gb|mb|tb|day|days)\\b|گیگابایت|گیگ|روز|حجم|باقی.?مانده")
    val r31 = Regex("[\uD83C-\uDBFF\uDC00-\uDFFF\u2600-\u27BF\uFE0F]")
    val r32 = Regex("(?i)(remaining|quota|volume|traffic|data|used|total|حجم\\s*باقی.?مانده|باقی.?مانده|مصرف.?شده)\\s*[:：]?\\s*[\\d.,]+\\s*(?:gb|mb|tb|gib|mib|tib|kb|گیگابایت|گیگ|مگابایت|مگ|ترابایت|ترا)?")
    val r33 = Regex("(?i)[\\d.,]+\\s*(?:gb|mb|tb|gib|mib|tib|kb|day|days)\\b")
    val r34 = Regex("[\\d.,]+\\s*(?:گیگابایت|گیگ|مگابایت|مگ|ترابایت|ترا|کیلوبایت|روز)")
    val r35 = Regex("(?i)\\b(remaining|quota|volume|traffic|expires?|expiry|left|used|total|subscription|subsc[ri]ption|account|server|config|tunnel|direct|vless|vmess|trojan|shadowsocks|ss)\\b")
    val r36 = Regex("سابسکریپشن|اشتراک|سرور|کانفیگ|حجم|باقی.?مانده|انقضا|اعتبار")
    val r37 = Regex("[|/\\\\_\\-–—:：()\\[\\]{}]+")
    val r38 = Regex("(?i)subscription|subsc[ri]ption|سابسکریپشن|اشتراک|server|سرور|xnet|config|کانفیگ|tunnel|direct|vless|vmess|trojan|shadowsocks")
}
internal fun stripSensitiveServerText(raw: String): String {
    var value = normalizeDigits(raw)
    value = value
        // URLs and scheme links (vless://… etc.)
        .replace(ServerTextRegex.r1, " ")
        // Emails and standalone @handles
        .replace(ServerTextRegex.r2, " ")
        .replace(ServerTextRegex.r3, " ")
        // UUIDs, including the braced form some panels emit
        .replace(ServerTextRegex.r4, " ")
        // IPv4 (with optional port) and bracketed / bare IPv6
        .replace(ServerTextRegex.r5, " ")
        .replace(ServerTextRegex.r6, " ")
        .replace(ServerTextRegex.r7, " ")
        // Dates: ISO, slashed/dotted numeric, and month-name forms
        .replace(ServerTextRegex.r8, " ")
        .replace(ServerTextRegex.r9, " ")
        .replace(
            ServerTextRegex.r10,
            " ",
        )
        .replace(
            ServerTextRegex.r11,
            " ",
        )
        // Labelled secrets: token/password/uuid/id/… followed by a value
        .replace(
            ServerTextRegex.r12,
            " ",
        )
        // Persian labels have no ASCII word boundary, so keep them separate.
        .replace(
            ServerTextRegex.r13,
            " ",
        )
        // JWTs and other dotted token runs
        .replace(ServerTextRegex.r14, " ")
        // Hostnames / domains (letter-bearing, so decimals like 14.69 survive
        // for the quota stripping in cleanServerDisplayName)
        .replace(ServerTextRegex.r15, " ")
        // Long token-like runs (hex/base64/ids), incl. separated groups
        .replace(ServerTextRegex.r16, " ")
        .replace(ServerTextRegex.r17, " ")
    return value
}

/** Display-only cleanup: never expose upstream quota, expiry, username or protocol in a server name. */
internal fun cleanServerDisplayName(raw: String, country: String = "", english: Boolean = false): String {
    var value = stripSensitiveServerText(raw)
        .replace(ServerTextRegex.r18, " ")
        .replace(ServerTextRegex.r19, " ")
        .replace(ServerTextRegex.r20, " ")
        .replace(ServerTextRegex.r21, " ")
        .replace(ServerTextRegex.r22, " ")
        // Java/Kotlin \b is ASCII-only by default: it never matches after روز.
        .replace(ServerTextRegex.r23, " ")
        .replace(ServerTextRegex.r24, " ")
        .replace(ServerTextRegex.r25, " ")
        .replace(ServerTextRegex.r26, " ")
        .replace(ServerTextRegex.r27, " ").trim()
    val known = listOf(
        "Frankfurt", "Germany", "Amsterdam", "Netherlands", "Helsinki", "Finland", "London", "England",
        "Zurich", "Switzerland", "Turkey", "Istanbul", "France", "Paris", "Canada", "Toronto",
        "فرانکفورت", "آلمان", "آمستردام", "هلند", "هلسینکی", "فنلاند", "لندن", "انگلستان", "زوریخ", "سوئیس", "ترکیه",
    )
    val found = known.filter { value.contains(it, ignoreCase = true) }
    if (found.isNotEmpty()) value = found.distinctBy { it.lowercase(Locale.ROOT) }.joinToString(" · ")
    value = value.trim(' ', '·', '.', ',')
    if (value.isBlank() || value.none { it.isLetterOrDigit() } ||
        value.all { it.isDigit() || it == '.' || it == ',' }
    ) {
        value = cleanServerCountry(country, english)
            .ifBlank { if (english) "XNET server" else "سرور XNET" }
    }
    return value.take(42).trim()
}

/**
 * Country as shown under a server name: same sensitive-text stripping, then
 * only short letter/space text survives (a name or a 2-letter code). Anything
 * else (IPs, emails, tokens, dates, quota text) becomes blank.
 */
internal fun cleanServerCountry(raw: String, english: Boolean = false): String {
    val value = stripSensitiveServerText(raw)
        .replace(ServerTextRegex.r18, " ")
        .replace(ServerTextRegex.r28, " ")
        .replace(ServerTextRegex.r29, " ")
        .replace(ServerTextRegex.r30, " ")
        .replace(ServerTextRegex.r26, " ")
        .replace(ServerTextRegex.r27, " ").trim()
    if (value.isBlank() || value.length > 32) return ""
    if (!value.all { it.isLetter() || it == ' ' || it == '·' }) return ""
    if (value.none { it.isLetter() }) return ""
    return value
}

@Immutable
internal data class ServerLocation(val title: String, val subtitle: String, val flag: String, val countryCode: String)
private data class LocationSpec(val cityEn:String,val cityFa:String,val countryEn:String,val countryFa:String,val code:String,val aliases:List<String>,val cityAliases:List<String> = emptyList())
private val locationSpecs=listOf(
 LocationSpec("Amsterdam","آمستردام","Netherlands","هلند","NL",listOf("amsterdam","netherlands","holland","آمستردام","هلند")),
 LocationSpec("Frankfurt","فرانکفورت","Germany","آلمان","DE",listOf("frankfurt","germany","deutschland","فرانکفورت","آلمان")),
 LocationSpec("Helsinki","هلسینکی","Finland","فنلاند","FI",listOf("helsinki","finland","هلسینکی","فنلاند")),
 LocationSpec("London","لندن","United Kingdom","بریتانیا","GB",listOf("london","england","united kingdom","britain","لندن","انگلستان","بریتانیا")),
 LocationSpec("Paris","پاریس","France","فرانسه","FR",listOf("paris","france","پاریس","فرانسه")),
 LocationSpec("Zurich","زوریخ","Switzerland","سوئیس","CH",listOf("zurich","zürich","switzerland","زوریخ","سوئیس"),listOf("zürich")),
 LocationSpec("Istanbul","استانبول","Turkey","ترکیه","TR",listOf("istanbul","turkey","türkiye","استانبول","ترکیه")),
 LocationSpec("Toronto","تورنتو","Canada","کانادا","CA",listOf("toronto","canada","تورنتو","کانادا")),
 LocationSpec("Vienna","وین","Austria","اتریش","AT",listOf("vienna","wien","austria","وین","اتریش"),listOf("wien")),
 LocationSpec("Warsaw","ورشو","Poland","لهستان","PL",listOf("warsaw","poland","ورشو","لهستان")),
 LocationSpec("Stockholm","استکهلم","Sweden","سوئد","SE",listOf("stockholm","sweden","استکهلم","سوئد")),
 LocationSpec("Madrid","مادرید","Spain","اسپانیا","ES",listOf("madrid","spain","مادرید","اسپانیا")),
 LocationSpec("Milan","میلان","Italy","ایتالیا","IT",listOf("milan","milano","italy","میلان","ایتالیا"),listOf("milano")),
 LocationSpec("Prague","پراگ","Czechia","چک","CZ",listOf("prague","czechia","czech","پراگ","چک")),
 LocationSpec("Dublin","دوبلین","Ireland","ایرلند","IE",listOf("dublin","ireland","دوبلین","ایرلند")),
 LocationSpec("Dubai","دبی","UAE","امارات","AE",listOf("dubai","uae","emirates","دبی","امارات")),
 LocationSpec("Singapore","سنگاپور","Singapore","سنگاپور","SG",listOf("singapore","سنگاپور")),
 LocationSpec("Tokyo","توکیو","Japan","ژاپن","JP",listOf("tokyo","japan","توکیو","ژاپن")),
 LocationSpec("Sydney","سیدنی","Australia","استرالیا","AU",listOf("sydney","australia","سیدنی","استرالیا")),
 LocationSpec("New York","نیویورک","United States","آمریکا","US",listOf("new york","united states","usa","america","نیویورک","آمریکا")),
 LocationSpec("Los Angeles","لس‌آنجلس","United States","آمریکا","US",listOf("los angeles","united states","usa","america","لس آنجلس","لس‌آنجلس","آمریکا"),listOf("لس آنجلس")),
 LocationSpec("Tehran","تهران","Iran","ایران","IR",listOf("tehran","iran","تهران","ایران")),
)
private val locationAliasRegexes = locationSpecs
    .flatMap { it.aliases + listOf(it.cityEn, it.cityFa, it.countryEn, it.countryFa, it.code) }
    .distinct().sortedByDescending { it.length }
    .map { alias -> Regex("(?i)(?<![\\p{L}\\p{N}])" + Regex.escape(alias) + "(?![\\p{L}\\p{N}])") }
private fun flagEmojiCode(raw:String):String {
 var i=0
 while(i+1<raw.length){
  if(raw[i].code==0xD83C && raw[i+1].code in 0xDDE6..0xDDFF && i+3<raw.length && raw[i+2].code==0xD83C && raw[i+3].code in 0xDDE6..0xDDFF){
   return "${'A'+(raw[i+1].code-0xDDE6)}${'A'+(raw[i+3].code-0xDDE6)}"
  }; i++
 }; return ""
}
private fun safeConfigLabel(rawName:String, spec:LocationSpec?):String {
 var value=stripSensitiveServerText(rawName)
  .replace(ServerTextRegex.r31," ")
  .replace(ServerTextRegex.r32," ")
  .replace(ServerTextRegex.r33," ")
  .replace(ServerTextRegex.r34," ")
  .replace(ServerTextRegex.r35," ")
  .replace(ServerTextRegex.r36," ")
 // Remove every known location word; what remains is the owner's safe label (e.g. Muse).
 locationAliasRegexes.forEach { aliasRegex -> value = value.replace(aliasRegex, " ") }
 value=value.replace(ServerTextRegex.r37," ")
  .replace(ServerTextRegex.r27," ").trim()
 val tokens=value.split(' ').filter{it.isNotBlank()}.filter { token ->
  token.length<=18 && token.any{it.isLetter()} &&
  token.all{it.isLetterOrDigit()||it=='·'||it=='.'} &&
  !(token.length>=10 && token.any{it.isDigit()} && token.any{it.isLetter()})
 }
 return tokens.take(3).joinToString(" ").take(28).trim()
}
internal fun serverLocation(rawName:String, rawCountry:String="", english:Boolean=false):ServerLocation {
 val cleanName=cleanServerDisplayName(rawName,rawCountry,english)
 val cleanCountry=cleanServerCountry(rawCountry,english)
 val hay=(normalizeDigits(rawName)+" "+normalizeDigits(rawCountry)+" "+cleanName+" "+cleanCountry).lowercase(Locale.ROOT)
 val emojiCode=flagEmojiCode(rawName+" "+rawCountry)
 val explicitCode=listOf(rawCountry.trim(),cleanCountry.trim()).firstOrNull{it.length==2&&it.all(Char::isLetter)}?.uppercase(Locale.ROOT).orEmpty()
 val spec=locationSpecs.firstOrNull{sp->sp.aliases.any{it in hay}} ?: locationSpecs.firstOrNull{it.code==emojiCode||it.code==explicitCode}
 val label=safeConfigLabel(rawName,spec)
 if(spec!=null){
  // Only an actual city mention may promote the title to the city. Country
  // aliases (e.g. "united states") must stay country-level: آمریکا Muse,
  // not an invented نیویورک Muse.
  val cityMentioned=(listOf(spec.cityEn.lowercase(Locale.ROOT),spec.cityFa)+spec.cityAliases).any{it in hay}
  val location=if(cityMentioned) (if(english)spec.cityEn else spec.cityFa) else (if(english)spec.countryEn else spec.countryFa)
  return ServerLocation(
   title=listOf(location,label).filter{it.isNotBlank()}.joinToString(" "),
   subtitle=if(cityMentioned) (if(english)spec.countryEn else spec.countryFa) else "",
   flag=flagOf(spec.code), countryCode=spec.code)
 }
 val generic=ServerTextRegex.r38
 val title=when{
  label.isNotBlank() && cleanCountry.isNotBlank() && !label.equals(cleanCountry,true) -> "$cleanCountry $label"
  label.isNotBlank() -> label
  cleanName.isBlank()||generic.containsMatchIn(cleanName) -> if(english)"XNET location" else "لوکیشن XNET"
  else -> cleanName
 }
 val code=emojiCode.ifBlank{explicitCode}
 return ServerLocation(title, cleanCountry.takeUnless{it.equals(title,true)||title.startsWith(it+" ")}.orEmpty(), flagOf(code), code)
}


/**
 * Immutable, UI-ready server row. All expensive work (SHA-256 identity,
 * sensitive-name cleanup, location/flag lookup and lowercase search/sort
 * text) is done once in [prepareServers], off the main thread. A tab tap
 * therefore only reveals already-composed rows; it never parses configs.
 */
@Immutable
internal data class PreparedServer(
    val config: VpnConfig,
    val key: String,
    val legacyKey: String,
    val location: ServerLocation,
    val searchText: String,
    val sortTitle: String,
    val sortSubtitle: String,
    val sortName: String,
)

@Immutable
internal data class PreparedServers(
    val items: List<PreparedServer> = emptyList(),
    val english: Boolean = false,
    val ready: Boolean = false,
)

internal fun prepareServers(configs: List<VpnConfig>, english: Boolean): PreparedServers {
    val items = configs.distinctBy { it.id to it.outbound }.map { config ->
        val location = serverLocation(config.name, config.country, english)
        PreparedServer(
            config = config,
            key = serverKey(config),
            legacyKey = legacyServerKey(config),
            location = location,
            searchText = listOf(location.title, location.subtitle, location.countryCode)
                .joinToString(" ").lowercase(Locale.ROOT),
            sortTitle = location.title.lowercase(Locale.ROOT),
            sortSubtitle = location.subtitle.lowercase(Locale.ROOT),
            sortName = config.name.lowercase(Locale.ROOT),
        )
    }
    return PreparedServers(items = items, english = english, ready = true)
}

@Composable
private fun RetainedPage(
    active: Boolean,
    directionSign: Float,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val reducedMotion = LocalReducedMotion.current
    val density = LocalDensity.current
    val progress = remember { Animatable(if (active) 1f else 0f) }
    var firstEffect by remember { mutableStateOf(true) }
    LaunchedEffect(active, reducedMotion) {
        if (firstEffect) {
            // The initially visible page must not spring on app entry; a
            // pre-built inactive page still springs on its first real tap.
            firstEffect = false
            progress.snapTo(if (active) 1f else 0f)
        } else if (active) {
            if (reducedMotion) progress.snapTo(1f)
            else {
                // Spring is preserved, but it now moves an already-composed
                // page in the draw/layer phase instead of coinciding with a
                // full Home/Servers rebuild on the tap frame.
                progress.snapTo(0f)
                progress.animateTo(1f, spring(dampingRatio = 0.86f, stiffness = 460f))
            }
        } else {
            progress.snapTo(0f)
        }
    }
    var widthPx by remember { mutableIntStateOf(0) }
    Box(
        modifier.fillMaxSize()
            .onSizeChanged { widthPx = it.width }
            .zIndex(if (active) 1f else 0f)
            .then(if (active) Modifier else Modifier.clearAndSetSemantics { })
            .graphicsLayer {
                val value = progress.value
                alpha = if (active) (0.55f + 0.45f * value).coerceIn(0f, 1f) else 0f
                // Inactive retained pages are translated fully off-screen:
                // alpha alone would leave them hit-testable over the active
                // page, while consuming touches could block the active page.
                translationX = if (active) {
                    directionSign * (1f - value) * with(density) { 16.dp.toPx() }
                } else {
                    widthPx.toFloat().coerceAtLeast(1f)
                }
            },
    ) { content() }
}

@Composable
fun MainScaffold(
    vm: MainViewModel,
    onStartVpn: () -> Unit,
    english: Boolean,
    darkMode: Boolean,
    onLanguageChange: (Boolean) -> Unit,
    onDarkModeChange: (Boolean) -> Unit,
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var accountDestination by remember { mutableStateOf<AccountDestination?>(null) }
    var accountDestinationRequest by remember { mutableLongStateOf(0L) }
    var visitedMask by rememberSaveable { mutableIntStateOf((1 shl 0) or (1 shl tab)) }
    val shellUi by vm.shellUi.collectAsStateWithLifecycle()
    val vpnShell by vm.vpnShell.collectAsStateWithLifecycle()
    val configs by vm.configs.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    val context = LocalContext.current
    val compact = LocalXnetCompact.current
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val drawerScope = rememberCoroutineScope()
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current

    // Prepare every server row once, off the main thread, as soon as cached
    // configs are available. Keeping the previous ready list during a config
    // refresh preserves the instant-cache behaviour; only a language change
    // clears it because titles/flags are language-specific.
    var preparedServers by remember { mutableStateOf(PreparedServers(english = english)) }
    LaunchedEffect(configs, english) {
        if (preparedServers.english != english) {
            preparedServers = PreparedServers(english = english)
        }
        preparedServers = withContext(Dispatchers.Default) { prepareServers(configs, english) }
    }

    LaunchedEffect(tab) {
        visitedMask = visitedMask or (1 shl tab)
        focusManager.clearFocus()
    }
    // Pre-compose Servers shortly after Home is interactive and its rows are
    // prepared, so even the first Home -> Servers tap only reveals the page.
    LaunchedEffect(preparedServers.ready) {
        if (preparedServers.ready && visitedMask and (1 shl 1) == 0) {
            delay(700)
            visitedMask = visitedMask or (1 shl 1)
        }
    }

    val latestInfo = rememberUpdatedState(shellUi.info)
    val latestVpnError = rememberUpdatedState(
        vpnShell.error?.let {
            if (vpnShell.isQuotaExceeded) {
                if (english) VpnStatus.QUOTA_MESSAGE_EN else VpnStatus.QUOTA_MESSAGE_FA
            } else it
        },
    )
    LaunchedEffect(snack) {
        launch {
            snapshotFlow { latestInfo.value }
                .filterNotNull()
                .collect { message ->
                    snack.showSnackbar(
                        message = message,
                        withDismissAction = false,
                        duration = SnackbarDuration.Indefinite,
                    )
                }
        }
        launch {
            snapshotFlow { latestVpnError.value }
                .filterNotNull()
                .collect { message ->
                    snack.showSnackbar(
                        message = message,
                        withDismissAction = false,
                        duration = SnackbarDuration.Indefinite,
                    )
                }
        }
    }
    LaunchedEffect(vpnShell.stopCode) { if (vpnShell.stopCode != null) vm.refreshNow() }

    val openServers = remember { { tab = 1 } }
    val openAccount = remember { { tab = 3 } }
    val openSettings = remember(drawerScope, drawerState) {
        { drawerScope.launch { drawerState.open() }; Unit }
    }
    val toggleVpn = remember(vm, onStartVpn) { { vm.toggle(onStartVpn) } }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = true,
        drawerContent = {
            SettingsDrawer(
                english = english, darkMode = darkMode, currentTab = tab,
                onNavigate = { index -> tab = index; drawerScope.launch { drawerState.close() } },
                onAccountDestination = { destination ->
                    accountDestination = destination
                    accountDestinationRequest++
                    tab = 3
                    drawerScope.launch { drawerState.close() }
                },
                onLanguageChange = onLanguageChange,
                onDarkModeChange = onDarkModeChange,
                onClose = { drawerScope.launch { drawerState.close() } },
            )
        },
    ) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val containerMaxWidth = this.maxWidth
        val expanded = containerMaxWidth >= 840.dp
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { XnetSystemSnackbarHost(snack, english) },
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                if (!expanded) XnetBottomBar(tab, english, compact) { index ->
                    if (tab != index) { vibrate(context); tab = index }
                }
            },
        ) { pad ->
            Row(Modifier.padding(pad).fillMaxSize()) {
                if (expanded) {
                    XnetNavigationRail(tab, english) { index ->
                        if (tab != index) { vibrate(context); tab = index }
                    }
                }
                Box(
                    Modifier.weight(1f).fillMaxHeight()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                        .then(if (expanded) Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)) else Modifier),
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                        Box(
                            Modifier.fillMaxHeight()
                                .widthIn(max = if (expanded) 840.dp else 560.dp)
                                .fillMaxWidth(),
                        ) {
                            val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
                            var previousTab by remember { mutableIntStateOf(tab) }
                            // Captured once per destination so updating
                            // previousTab cannot flip the spring mid-flight.
                            val pageSign = remember(tab, rtl) {
                                val forward = tab >= previousTab
                                if (forward xor rtl) 1f else -1f
                            }
                            SideEffect { previousTab = tab }

                            // Retained pages: Home and Servers stay composed
                            // after first use/pre-build. Inactive pages are
                            // invisible, non-touchable and semantics-free;
                            // their decorative animations receive active=false.
                            if (visitedMask and (1 shl 0) != 0) {
                                RetainedPage(active = tab == 0, directionSign = pageSign) {
                                    val homeUi by vm.homeUi.collectAsStateWithLifecycle()
                                    val vpnHome by vm.vpnHome.collectAsStateWithLifecycle()
                                    HomeScreen(
                                        ui = homeUi,
                                        vpn = vpnHome,
                                        trafficFlow = vm.vpnTraffic,
                                        preparedServers = preparedServers,
                                        active = tab == 0,
                                        english = english,
                                        onOpenServers = openServers,
                                        onOpenAccount = openAccount,
                                        announcements = homeUi.announcements,
                                        onOpenSettings = openSettings,
                                        onToggle = toggleVpn,
                                    )
                                }
                            }
                            if (visitedMask and (1 shl 1) != 0) {
                                RetainedPage(active = tab == 1, directionSign = pageSign, modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)).padding(top = 64.dp)) {
                                    val serversUi by vm.serversUi.collectAsStateWithLifecycle()
                                    val vpnServers by vm.vpnServers.collectAsStateWithLifecycle()
                                    ServersScreen(
                                        ui = serversUi,
                                        preparedServers = preparedServers,
                                        active = tab == 1,
                                        english = english,
                                        onSelect = vm::selectConfig,
                                        connectedId = vpnServers.connectedId,
                                        pingMs = vpnServers.pingMs,
                                        onRefresh = vm::refreshAccountNow,
                                        onImportConfig = vm::importConfig,
                                        onDeleteConfig = vm::deleteManualConfig,
                                    )
                                }
                            }
                            if (visitedMask and (1 shl 2) != 0) {
                                RetainedPage(active = tab == 2, directionSign = pageSign, modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)).padding(top = 64.dp)) {
                                    PurchaseScreen(english = english, active = tab == 2)
                                }
                            }
                            if (visitedMask and (1 shl 3) != 0) {
                                RetainedPage(active = tab == 3, directionSign = pageSign, modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)).padding(top = 64.dp)) {
                                    val accountUi by vm.accountUi.collectAsStateWithLifecycle()
                                    val usernameFallback = remember {
                                        com.milad.vpn.data.Repository.session.username
                                    }
                                    val password = remember {
                                        com.milad.vpn.data.Repository.session.password
                                    }
                                    val guestMode = remember {
                                        com.milad.vpn.data.Repository.session.guestMode
                                    }
                                    AccountScreen(
                                        acc = accountUi.account, english = english, darkMode = darkMode,
                                        supportTelegram = accountUi.supportTelegram,
                                        usernameFallback = usernameFallback,
                                        password = password,
                                        onLanguageChange = onLanguageChange, onDarkModeChange = onDarkModeChange,
                                        guestMode = guestMode,
                                        onOpenLogin = vm::openLogin,
                                        onLogout = vm::logout,
                                        destination = accountDestination,
                                        destinationRequest = accountDestinationRequest,
                                        onDestinationHandled = { request ->
                                            if (accountDestinationRequest == request) accountDestination = null
                                        },
                                        active = tab == 3,
                                    )
                                }
                            }
                            if (tab != 0) {
                                Box(
                                    Modifier.align(Alignment.TopCenter).fillMaxWidth()
                                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                                        .background(MaterialTheme.colorScheme.background)
                                        .zIndex(2f),
                                ) {
                                    XnetTopBar(tab, english) { drawerScope.launch { drawerState.open() } }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun XnetSystemSnackbarHost(hostState: SnackbarHostState, english: Boolean = false) {
    SnackbarHost(hostState) { data ->
        val message = data.visuals.message.lowercase()
        val isError = listOf("خطا", "ناموفق", "error", "failed", "failure").any(message::contains)
        val isSuccess = listOf("موفق", "success", "connected", "اتصال برقرار", "ذخیره شد", "به‌روزرسانی شد", "بروزرسانی شد").any(message::contains)
        // Errors stay long enough to read in full; the close button dismisses sooner.
        // Timing starts only once the message is actually visible, including queued messages.
        LaunchedEffect(data) {
            delay(if (isError) 9_000 else 5_500)
            data.dismiss()
        }
        val accent = when {
            isError -> badText()
            isSuccess -> okText()
            else -> MaterialTheme.colorScheme.primary
        }
        val statusIcon: ImageVector = when {
            isError -> Icons.Filled.ErrorOutline
            isSuccess -> Icons.Filled.CheckCircle
            else -> Icons.Filled.Info
        }
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
            shape = CornerShapeLg,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shadowElevation = 3.dp,
        ) {
            Row(
                modifier = Modifier.padding(start = 13.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(statusIcon, contentDescription = null, tint = accent, modifier = Modifier.size(21.dp))
                }
                Spacer(Modifier.width(11.dp))
                Text(
                    text = data.visuals.message,
                    modifier = Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 19.sp,
                )
                Spacer(Modifier.width(4.dp))
                IconButton(onClick = data::dismiss, modifier = Modifier.size(48.dp)) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = if (english) "Dismiss message" else "بستن پیام",
                        tint = muted(), modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun AccountIdentityFallback(username: String?, english: Boolean, onClick: () -> Unit = {}, guestMode: Boolean = false) {
    Surface(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics(mergeDescendants = true) {}.clickable(role = Role.Button, onClickLabel = if (english) "Open account" else "بازکردن حساب", onClick = onClick),
        shape = CardShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 2.dp,
    ) {
        Row(
            Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            XnetLogo(size = 48.dp, borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.42f))
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f)) {
                Text(if (guestMode) (if (english) "XNET account" else "حساب XNET") else (if (english) "Signed-in account" else "حساب واردشده"), fontWeight = FontWeight.Bold)
                Text(
                    username?.takeIf { it.isNotBlank() } ?: if (guestMode) (if (english) "Guest mode · local VPN" else "حالت مهمان · اتصال محلی") else (if (english) "Username unavailable" else "نام کاربری در دسترس نیست"),
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (guestMode) (if (english) "Tap to sign in to your XNET account." else "برای ورود به حساب XNET لمس کنید.") else (if (english) "Tap to manage your account." else "برای مدیریت حساب لمس کنید."),
                    color = muted(), fontSize = 11.sp,
                )
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.primary)
        }
    }
}

private fun navLabels(english: Boolean): List<String> =
    if (english) listOf("Home", "Servers", "Buy", "Account") else listOf("خانه", "سرورها", "خرید اشتراک", "حساب")

private val navIcons: List<ImageVector>
    get() = listOf(Icons.Filled.Home, Icons.Filled.Dns, Icons.Filled.ShoppingCart, Icons.Filled.AccountCircle)

/** Expanded-width navigation (audit 9): same destinations/labels as the bottom bar. */
@Composable
private fun XnetNavigationRail(tab: Int, english: Boolean, onSelect: (Int) -> Unit) {
    val labels = navLabels(english)
    NavigationRail(
        modifier = Modifier
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(
                    WindowInsetsSides.Start + WindowInsetsSides.Top + WindowInsetsSides.Bottom,
                ),
            )
            .width(88.dp),
        containerColor = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onSurface,
        header = {
            XnetLogo(
                size = 48.dp,
                modifier = Modifier.padding(vertical = 12.dp),
                borderColor = MaterialTheme.colorScheme.outlineVariant,
                contentDescription = "XNET",
            )
        },
    ) {
        labels.forEachIndexed { i, label ->
            NavigationRailItem(
                selected = tab == i,
                onClick = { onSelect(i) },
                icon = { Icon(navIcons[i], contentDescription = label) },
                label = { Text(label, maxLines = 1) },
                alwaysShowLabel = true,
                colors = NavigationRailItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.onSurface,
                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                    indicatorColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            )
        }
    }
}

/** Muse-style floating charcoal capsule. Row order is logical; Compose mirrors it in RTL. */
@Composable
private fun XnetBottomBar(tab: Int, english: Boolean, compact: Boolean, onSelect: (Int) -> Unit) {
    val labels = navLabels(english)
    val icons = navIcons
    val reducedMotion = LocalReducedMotion.current
    // BoxWithConstraints is a SubcomposeLayout: asking it for intrinsic height
    // throws IllegalStateException during the first layout pass and crashed
    // 4.2.2 on entry. Give it an explicit height instead, growing with the
    // user's font scale for the labels.
    val fontScale = LocalDensity.current.fontScale
    val barHeight = ((if (compact) 66f else 70f) * fontScale.coerceIn(1f, 1.5f)).dp
    Box(
        Modifier.fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
            .padding(horizontal = if (compact) 18.dp else 22.dp, vertical = if (compact) 8.dp else 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth(),
            shape = XnetPillShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 0.dp,
        ) {
            BoxWithConstraints(
                Modifier.fillMaxWidth().height(barHeight)
                    .padding(horizontal = 6.dp, vertical = 5.dp),
            ) {
                val slotWidth = maxWidth / labels.size
                // offset() is start-relative: in RTL tab 0 is already at the physical right.
                // Reversing it here was the old bug that highlighted the opposite destination.
                val indicatorOffset = animateDpAsState(
                    targetValue = slotWidth * tab,
                    animationSpec = if (reducedMotion) tween(0) else spring(dampingRatio = 0.78f, stiffness = 420f),
                    label = "navIndicatorOffset",
                )
                val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
                val density = LocalDensity.current
                Box(
                    Modifier.width(slotWidth).fillMaxHeight()
                        .graphicsLayer {
                            val px = with(density) { indicatorOffset.value.toPx() }
                            translationX = if (rtl) -px else px
                        }
                        .clip(XnetPillShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f), XnetPillShape),
                )
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                    labels.forEachIndexed { i, label ->
                        val selected = tab == i
                        val tint by animateColorAsState(
                            if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            if (reducedMotion) tween(0) else tween(140),
                            label = "navTint",
                        )
                        Column(
                            Modifier.weight(1f).heightIn(min = 56.dp)
                                .clip(XnetPillShape)
                                .semantics(mergeDescendants = true) { contentDescription = label }
                                .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(i) })
                                .padding(vertical = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Icon(icons[i], contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
                            Text(label, color = tint, fontSize = 10.sp, lineHeight = 12.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
                            Box(Modifier.size(4.dp).clip(CircleShape).background(if (selected) MaterialTheme.colorScheme.primary else XnetTransparent))
                        }
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------------------------- home
/** Compact session traffic (↓/↑ under the connection duration); never quota/remaining volume. */
private fun formatSessionBytes(bytes: Long, english: Boolean): String {
    val safe = bytes.coerceAtLeast(0L)
    val units = listOf("B", "KB", "MB", "GB", "TB")
    var value = safe.toDouble()
    var unit = 0
    while (value >= 1024.0 && unit < units.lastIndex) { value /= 1024.0; unit++ }
    val number = if (unit == 0) {
        if (english) safe.toString() else Format.num(safe)
    } else {
        val rounded = Math.round(value * 10) / 10.0
        if (english) {
            if (rounded % 1.0 == 0.0) rounded.toInt().toString()
            else String.format(Locale.US, "%.1f", rounded)
        } else Format.num(rounded)
    }
    return "$number ${units[unit]}"
}

private data class PhaseLook(val label: String, val color: Color, val deep: Color)

@Composable
private fun phaseLook(vpn: VpnHomeState, english: Boolean): PhaseLook = if (vpn.phase == Phase.DISCONNECTED && vpn.isQuotaExceeded) {
    PhaseLook(if (english) "Renewal needed" else "نیاز به تمدید", XnetWarning, BadDeep)
} else if (vpn.isError) {
    PhaseLook(if (english) "Error" else "خطا", XnetWarning, BadDeep)
} else when (vpn.phase) {
    Phase.CONNECTED -> PhaseLook(if (english) "Connected" else "متصل", XnetConnected, Color(0xFF063B28))
    Phase.CONNECTING -> PhaseLook(if (english) "Connecting…" else "در حال اتصال…", XnetConnecting, Color(0xFF07384A))
    Phase.RECONNECTING -> PhaseLook(if (english) "Reconnecting…" else "در حال اتصال مجدد…", XnetConnecting, Color(0xFF07384A))
    Phase.DISCONNECTED -> PhaseLook(if (english) "Disconnected" else "قطع", muted(), SteelDeep)
}

/** Remaining-volume fraction for the home hero and the volume card (0..1). */
internal fun remainingVolumeFraction(remainingBytes: Long, quotaBytes: Long): Float =
    if (quotaBytes <= 0L) 0f else (remainingBytes.toFloat() / quotaBytes.toFloat()).coerceIn(0f, 1f)

/** Approximate country centroids (latitude, longitude) for the home map dots. */
private val HomeMapCountryCoords = mapOf(
    "NL" to (52.37f to 4.90f),
    "DE" to (50.11f to 8.68f),
    "FI" to (60.17f to 24.94f),
    "GB" to (51.51f to -0.13f),
    "FR" to (48.86f to 2.35f),
    "CH" to (47.38f to 8.54f),
    "TR" to (41.01f to 28.98f),
    "CA" to (43.65f to -79.38f),
    "AT" to (48.21f to 16.37f),
    "PL" to (52.23f to 21.01f),
    "SE" to (59.33f to 18.07f),
    "ES" to (40.42f to -3.70f),
    "IT" to (45.46f to 9.19f),
    "CZ" to (50.08f to 14.44f),
    "IE" to (53.35f to -6.26f),
    "AE" to (25.20f to 55.27f),
    "SG" to (1.35f to 103.82f),
    "JP" to (35.68f to 139.69f),
    "AU" to (-33.87f to 151.21f),
    "US" to (40.71f to -74.01f),
    "IR" to (35.69f to 51.39f),
)

private fun homeMapCoord(countryCode: String): Pair<Float, Float> {
    val known = HomeMapCountryCoords[countryCode.trim().uppercase(Locale.US)]
    if (known != null) return known
    val hash = countryCode.hashCode()
    val lon = ((hash % 360) + 360) % 360 - 180
    val lat = (((hash / 360) % 140) + 140) % 140 - 70
    return lat.toFloat() to lon.toFloat()
}

/** Legacy coarse continents, superseded by HomeMapLandDetailed in HomeMapData.kt. Kept for reference. */
private val HomeMapLand = listOf(
    listOf(-168f to 66f, -150f to 70f, -130f to 71f, -110f to 68f, -90f to 69f, -75f to 72f, -65f to 62f, -55f to 47f, -65f to 44f, -75f to 38f, -80f to 32f, -81f to 26f, -90f to 21f, -97f to 16f, -105f to 20f, -114f to 29f, -124f to 40f, -124f to 48f, -135f to 58f, -155f to 60f),
    listOf(-58f to 64f, -45f to 70f, -30f to 76f, -22f to 70f, -25f to 60f, -45f to 60f),
    listOf(-79f to 9f, -64f to 10f, -55f to 5f, -50f to 0f, -38f to -5f, -35f to -8f, -41f to -22f, -52f to -33f, -65f to -41f, -70f to -53f, -73f to -37f, -70f to -20f, -77f to -8f, -81f to 2f),
    listOf(-17f to 15f, -10f to 28f, 0f to 36f, 11f to 34f, 25f to 32f, 34f to 28f, 43f to 12f, 51f to 10f, 41f to 0f, 36f to -18f, 28f to -32f, 20f to -35f, 14f to -22f, 9f to -4f, 9f to 4f, -10f to 6f),
    listOf(-10f to 36f, -9f to 43f, 0f to 50f, 8f to 58f, 18f to 56f, 25f to 60f, 32f to 68f, 52f to 68f, 72f to 72f, 95f to 75f, 120f to 73f, 145f to 72f, 170f to 66f, 178f to 65f, 162f to 60f, 150f to 48f, 140f to 40f, 135f to 34f, 127f to 30f, 120f to 22f, 108f to 12f, 100f to 8f, 92f to 21f, 80f to 13f, 75f to 10f, 65f to 25f, 55f to 27f, 48f to 30f, 42f to 38f, 36f to 36f, 30f to 36f, 23f to 40f, 15f to 44f, 5f to 43f, -2f to 37f),
    listOf(113f to -22f, 122f to -14f, 135f to -12f, 142f to -11f, 150f to -22f, 153f to -27f, 150f to -37f, 140f to -38f, 132f to -32f, 124f to -33f, 115f to -35f, 113f to -26f),
)

private class GlobeBridge(
    private val onReady: () -> Unit,
    private val onError: (String) -> Unit,
) {
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    @android.webkit.JavascriptInterface
    fun onGlobeReady() {
        mainHandler.post { onReady() }
    }

    @android.webkit.JavascriptInterface
    fun onGlobeError(message: String) {
        mainHandler.post { onError(message) }
    }
}

private fun String.jsQuoted(): String {
    val escaped = replace("\\", "\\\\").replace("'", "\\'").replace("\n", "\\n").replace("\r", "\\r")
    return "'$escaped'"
}

// Interactive 3D holographic globe (v4.3.10): a transparent WebView running the
// bundled Three.js scene in android/app/src/main/assets/globe.html. The globe
// renders only while the home screen is visible; it is paused when the home
// screen is left or the app goes to the background, its pixel ratio is capped
// at 1.5, and the Canvas globe below stays as the fallback when the WebView
// cannot load (no three.js, no WebGL, load error or timeout).
@Composable
private fun HomeGlobe(
    mapSize: Dp,
    phase: Phase,
    isError: Boolean,
    servers: List<PreparedServer>,
    selectedCountryCode: String?,
    selectedName: String,
    glowTrigger: Int,
    reducedMotion: Boolean,
    active: Boolean,
    english: Boolean,
    onPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    // null = loading, true = WebView globe ready, false = failed, use fallback.
    var webGlobeState by remember { mutableStateOf<Boolean?>(null) }
    // Detailed continent polygons, serialised once for the WebView globe.
    val landJson = remember {
        buildString {
            append('[')
            HomeMapLandDetailed.forEachIndexed { polygonIndex, polygon ->
                if (polygonIndex > 0) append(',')
                append('[')
                polygon.forEachIndexed { pointIndex, point ->
                    if (pointIndex > 0) append(',')
                    append('[').append(point.first).append(',').append(point.second).append(']')
                }
                append(']')
            }
            append(']')
        }
    }
    val serverPoints = remember(servers) {
        servers.distinctBy { it.location.countryCode }.take(12).map { server ->
            homeMapCoord(server.location.countryCode)
        }
    }
    val targetCoord = selectedCountryCode?.let { homeMapCoord(it) }
    val targetNameFa = selectedCountryCode?.let { code ->
        locationSpecs.firstOrNull { it.code.equals(code, ignoreCase = true) }?.countryFa
    } ?: selectedName
    val stateName = when (phase) {
        Phase.CONNECTED -> "connected"
        Phase.CONNECTING, Phase.RECONNECTING -> "connecting"
        else -> "disconnected"
    }
    val webViewHolder = remember { arrayOfNulls<android.webkit.WebView>(1) }
    val activeState = rememberUpdatedState(active)
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current

    fun setRunning(running: Boolean) {
        val view = webViewHolder[0] ?: return
        if (running) {
            view.onResume()
            view.evaluateJavascript("window.XNET && XNET.resume()", null)
        } else {
            view.evaluateJavascript("window.XNET && XNET.pause()", null)
            view.onPause()
        }
    }

    // If the WebView globe never reports ready, fall back to the Canvas globe.
    LaunchedEffect(Unit) {
        delay(6000)
        if (webGlobeState == null) webGlobeState = false
    }
    // Push the current state into the globe whenever it changes.
    LaunchedEffect(webGlobeState, stateName, targetCoord, targetNameFa, serverPoints, reducedMotion) {
        val view = webViewHolder[0] ?: return@LaunchedEffect
        if (webGlobeState != true) return@LaunchedEffect
        val (targetLat, targetLon) = targetCoord ?: (0f to 0f)
        val serversJson = serverPoints.joinToString(",", "[", "]") { (lat, lon) -> "[$lat,$lon]" }
        view.evaluateJavascript(
            "window.XNET && XNET.setState('$stateName');" +
                "window.XNET && XNET.setTarget($targetLat, $targetLon, ${targetNameFa.jsQuoted()}, ${targetCoord != null});" +
                "window.XNET && XNET.setServers($serversJson);" +
                "window.XNET && XNET.setReducedMotion($reducedMotion);",
            null,
        )
    }
    // Render only while the home screen is visible; pause when it is left.
    LaunchedEffect(active, webGlobeState) {
        if (webGlobeState == true) setRunning(active)
    }
    // Pause when the app goes to the background, resume when it returns.
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> if (activeState.value) setRunning(true)
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> setRunning(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Box(modifier.size(mapSize), contentAlignment = Alignment.Center) {
        androidx.compose.ui.viewinterop.AndroidView(
            factory = { ctx ->
                android.webkit.WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.allowFileAccess = true
                    settings.allowFileAccessFromFileURLs = true
                    settings.allowUniversalAccessFromFileURLs = true
                    settings.domStorageEnabled = false
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
                    isVerticalScrollBarEnabled = false
                    isHorizontalScrollBarEnabled = false
                    overScrollMode = android.view.View.OVER_SCROLL_NEVER
                    addJavascriptInterface(
                        GlobeBridge(
                            onReady = { webGlobeState = true },
                            onError = { webGlobeState = false },
                        ),
                        "Android",
                    )
                    webViewClient = object : android.webkit.WebViewClient() {
                        override fun onReceivedError(
                            view: android.webkit.WebView,
                            request: android.webkit.WebResourceRequest,
                            error: android.webkit.WebResourceError,
                        ) {
                            if (request.isForMainFrame) webGlobeState = false
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onReceivedError(
                            view: android.webkit.WebView,
                            errorCode: Int,
                            description: String,
                            failingUrl: String,
                        ) {
                            webGlobeState = false
                        }
                    }
                    val html = runCatching {
                        ctx.assets.open("globe.html").bufferedReader().readText()
                            .replace("/*__LAND__*/", "LAND = $landJson;")
                    }.getOrNull()
                    if (html == null) {
                        webGlobeState = false
                    } else {
                        loadDataWithBaseURL("file:///android_asset/", html, "text/html", "utf-8", null)
                    }
                    webViewHolder[0] = this
                }
            },
            onRelease = { it.destroy() },
            modifier = Modifier.fillMaxSize(),
        )
        if (webGlobeState != true) {
            // Canvas globe as the loading placeholder and the fallback.
            HomeWorldMap(mapSize, phase, isError, servers, selectedCountryCode, selectedName, glowTrigger, reducedMotion, active, english, onPress)
        } else {
            Box(
                Modifier.fillMaxSize().clickable(
                    role = Role.Button,
                    onClickLabel = if (english) "Connect" else "اتصال",
                    onClick = onPress,
                ),
            )
        }
    }
}

@Composable
private fun HomeWorldMap(
    mapSize: Dp,
    phase: Phase,
    isError: Boolean,
    servers: List<PreparedServer>,
    selectedCountryCode: String?,
    selectedName: String,
    glowTrigger: Int,
    reducedMotion: Boolean,
    active: Boolean,
    english: Boolean,
    onPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isConnected = phase == Phase.CONNECTED
    val isBusy = phase == Phase.CONNECTING || phase == Phase.RECONNECTING
    val stateAccent = when {
        isError -> Bad
        isBusy -> XnetConnecting
        isConnected -> XnetConnected
        else -> Steel
    }
    val pressPulse = remember { Animatable(0f) }
    LaunchedEffect(glowTrigger) {
        if (glowTrigger > 0) {
            pressPulse.snapTo(0f)
            pressPulse.animateTo(1f, tween(600))
        }
    }
    val dotPulse = remember { Animatable(0f) }
    LaunchedEffect(isConnected, active, reducedMotion) {
        if (isConnected && active && !reducedMotion) {
            while (true) {
                dotPulse.snapTo(0f)
                dotPulse.animateTo(1f, tween(1600, easing = FastOutSlowInEasing))
            }
        } else {
            dotPulse.snapTo(0f)
        }
    }
    val sweep = remember { Animatable(0f) }
    LaunchedEffect(isBusy, active, reducedMotion) {
        if (isBusy && active && !reducedMotion) {
            while (true) {
                sweep.snapTo(0f)
                sweep.animateTo(360f, tween(1400, easing = LinearEasing))
            }
        } else {
            sweep.snapTo(0f)
        }
    }
    // Slow connect transition (4.3.10): the globe eases into its connected look
    // over about 1.4s instead of snapping; reduced motion jumps straight to the end.
    val connectProgress = remember { Animatable(0f) }
    LaunchedEffect(isConnected, active, reducedMotion) {
        if (isConnected && active) {
            if (reducedMotion) connectProgress.snapTo(1f)
            else connectProgress.animateTo(1f, tween(1400, easing = FastOutSlowInEasing))
        } else {
            connectProgress.snapTo(0f)
        }
    }
    // Slow orbital rotation and arc pulse (cheap infinite transitions, frozen
    // when the page is inactive or reduced motion is on).
    val ringRotationState: State<Float> = if (active && !reducedMotion) {
        val motion = rememberInfiniteTransition(label = "globeRingMotion")
        motion.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(90000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "globeRingRotation",
        )
    } else remember { mutableFloatStateOf(0f) }
    val arcTravelState: State<Float> = if (active && !reducedMotion) {
        val motion = rememberInfiniteTransition(label = "globeArcMotion")
        motion.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(4200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "globeArcTravel",
        )
    } else remember { mutableFloatStateOf(0.5f) }
    val ringRotation = ringRotationState.value
    val arcTravel = arcTravelState.value
    val progress = connectProgress.value
    val mapScale = 1.18f
    val selectedCoord = selectedCountryCode?.let { homeMapCoord(it) }
    val selectedFraction = selectedCoord?.let { (lat, lon) ->
        Offset(
            x = (1f - mapScale) / 2f + (lon + 180f) / 360f * mapScale,
            y = (1f - mapScale / 2f) / 2f + (90f - lat) / 180f * (mapScale / 2f),
        )
    }
    val pillX = selectedFraction?.let { ((it.x - 0.5f) * mapSize.value).dp.coerceIn(-mapSize / 2 + 52.dp, mapSize / 2 - 52.dp) } ?: 0.dp
    val pillY = selectedFraction?.let { ((it.y - 0.5f) * mapSize.value).dp - 30.dp } ?: 0.dp
    Box(
        modifier.size(mapSize),
        contentAlignment = Alignment.Center,
    ) {
        // Soft glow beneath the globe and thin orbital rings around the sphere.
        // Drawn outside the clipped globe so the rings can extend past it.
        Canvas(Modifier.fillMaxSize()) {
            val px = size.width
            val center = Offset(px / 2f, px / 2f)
            val radius = px / 2f
            val pi = kotlin.math.PI.toFloat()
            drawOval(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF4A90D9).copy(alpha = 0.30f),
                        Color.Transparent,
                    ),
                    center = Offset(center.x, center.y + radius * 0.82f),
                    radius = radius,
                ),
                topLeft = Offset(center.x - radius, center.y + radius * 0.64f),
                size = Size(radius * 2f, radius * 0.36f),
            )
            fun ringPoint(rx: Float, ry: Float, tiltDeg: Float, angleDeg: Float): Offset {
                val tilt = tiltDeg * pi / 180f
                val t = angleDeg * pi / 180f
                val ex = rx * kotlin.math.cos(t)
                val ey = ry * kotlin.math.sin(t)
                val cosT = kotlin.math.cos(tilt)
                val sinT = kotlin.math.sin(tilt)
                return Offset(
                    center.x + ex * cosT - ey * sinT,
                    center.y + ex * sinT + ey * cosT,
                )
            }
            fun ringPath(rx: Float, ry: Float, tiltDeg: Float): Path {
                val path = Path()
                for (i in 0..72) {
                    val point = ringPoint(rx, ry, tiltDeg, i * 5f)
                    if (i == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
                }
                path.close()
                return path
            }
            val ringColor = Color(0xFF7FB8E6).copy(alpha = 0.45f)
            drawPath(
                ringPath(radius * 1.04f, radius * 0.26f, -18f),
                ringColor,
                style = Stroke(width = 1.dp.toPx()),
            )
            drawPath(
                ringPath(radius * 1.04f, radius * 0.28f, 24f),
                ringColor.copy(alpha = 0.30f),
                style = Stroke(width = 1.dp.toPx()),
            )
            val satellite = ringPoint(radius * 1.04f, radius * 0.26f, -18f, ringRotation)
            drawCircle(
                color = Color(0xFFBFE0F7).copy(alpha = 0.35f),
                radius = 5.dp.toPx(),
                center = satellite,
            )
            drawCircle(
                color = Color(0xFFD6EBFB),
                radius = 2.5.dp.toPx(),
                center = satellite,
            )
        }
        // The globe itself: a clipped circle, tappable like before.
        Box(
            Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .border(
                    BorderStroke(
                        1.dp,
                        stateAccent.copy(alpha = if (isConnected) 0.10f + 0.24f * progress else 0.18f),
                    ),
                    CircleShape,
                )
                .clickable(
                    role = Role.Button,
                    onClickLabel = if (english) "Connect" else "اتصال",
                    onClick = onPress,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val px = size.width
                val mapW = px * mapScale
                val mapH = mapW / 2f
                val offsetX = (px - mapW) / 2f
                val offsetY = (px - mapH) / 2f
                fun project(lon: Float, lat: Float): Offset =
                    Offset(offsetX + (lon + 180f) / 360f * mapW, offsetY + (90f - lat) / 180f * mapH)
                // Glossy 3D glass sphere: radial shading, highlight offset top-left.
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF8FC0E4),
                            Color(0xFF3E6E96),
                            Color(0xFF0A1B2C),
                        ),
                        center = Offset(center.x - px * 0.18f, center.y - px * 0.20f),
                        radius = px * 0.68f,
                    ),
                    radius = px / 2f,
                    center = center,
                )
                if (isConnected) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                XnetConnected.copy(alpha = 0.16f * (0.3f + 0.7f * progress)),
                                Color.Transparent,
                            ),
                            center = center,
                            radius = px / 2f,
                        ),
                        radius = px / 2f,
                        center = center,
                    )
                }
                val pressValue = pressPulse.value
                if (pressValue > 0f) {
                    drawCircle(
                        color = stateAccent,
                        alpha = (1f - pressValue) * 0.45f,
                        radius = px / 2f * (0.55f + pressValue * 0.55f),
                        center = center,
                        style = Stroke(width = 2.dp.toPx()),
                    )
                }
                val landColor = Color(0xFF42607A).copy(alpha = if (isConnected || isBusy) 1f else if (isError) 0.7f else 0.5f)
                val landEdgeColor = Color(0xFF9CC3E5).copy(alpha = if (isConnected || isBusy) 0.9f else if (isError) 0.6f else 0.45f)
                for (polygon in HomeMapLandDetailed) {
                    val path = Path().apply {
                        polygon.forEachIndexed { index, point ->
                            val at = project(point.first, point.second)
                            if (index == 0) moveTo(at.x, at.y) else lineTo(at.x, at.y)
                        }
                        close()
                    }
                    drawPath(path, landColor); drawPath(path, landEdgeColor, style = Stroke(width = 1.dp.toPx()))
                }
                // Night-side shading towards the bottom-right of the sphere.
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color(0xFF04101C).copy(alpha = 0.55f),
                        ),
                        center = Offset(center.x + px * 0.22f, center.y + px * 0.25f),
                        radius = px * 0.55f,
                    ),
                    radius = px / 2f,
                    center = center,
                )
                // Glass highlight arc on the upper-left rim.
                drawArc(
                    color = Color.White.copy(alpha = 0.35f),
                    startAngle = 200f,
                    sweepAngle = 70f,
                    useCenter = false,
                    topLeft = Offset(center.x - px * 0.41f, center.y - px * 0.41f),
                    size = Size(px * 0.82f, px * 0.82f),
                    style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round),
                )
                drawCircle(color = stateAccent, alpha = 0.07f, radius = px / 2f, center = center)
                val dotRadius = 2.5.dp.toPx()
                val dotAlpha = if (isConnected || isBusy) 1f else 0.45f
                for (server in servers.take(48)) {
                    val (lat, lon) = homeMapCoord(server.location.countryCode)
                    drawCircle(color = XnetConnecting, alpha = dotAlpha, radius = dotRadius, center = project(lon, lat))
                }
                if (isConnected && selectedCoord != null) {
                    val (lat, lon) = selectedCoord
                    val at = project(lon, lat)
                    // Glowing connection arcs from the connected server to the other dots.
                    for (server in servers.take(48)) {
                        val (otherLat, otherLon) = homeMapCoord(server.location.countryCode)
                        val end = project(otherLon, otherLat)
                        if ((end - at).getDistance() < 1f) continue
                        val mid = Offset((at.x + end.x) / 2f, (at.y + end.y) / 2f)
                        val chord = (end - at).getDistance()
                        val lift = (chord * 0.35f).coerceAtLeast(10.dp.toPx())
                        val dir = (end - at) / chord
                        val normal = Offset(-dir.y, -dir.x)
                        val away = if ((mid + normal * lift - center).getDistance() > (mid - center).getDistance()) normal else -normal
                        val control = mid + away * lift
                        val arcPath = Path().apply {
                            moveTo(at.x, at.y)
                            quadraticBezierTo(control.x, control.y, end.x, end.y)
                        }
                        drawPath(
                            arcPath,
                            Color(0xFF6FC3FF).copy(alpha = 0.25f * progress),
                            style = Stroke(width = 5.dp.toPx(), cap = StrokeCap.Round),
                        )
                        drawPath(
                            arcPath,
                            Color(0xFF8FD0FF).copy(alpha = 0.90f * progress),
                            style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round),
                        )
                        val phase = ((server.location.countryCode.hashCode() and 0x7fffffff) % 10) / 10f
                        val tt = (arcTravel + phase) % 1f
                        val bx = (1f - tt) * (1f - tt) * at.x + 2f * (1f - tt) * tt * control.x + tt * tt * end.x
                        val by = (1f - tt) * (1f - tt) * at.y + 2f * (1f - tt) * tt * control.y + tt * tt * end.y
                        drawCircle(
                            color = Color.White.copy(alpha = 0.35f * progress),
                            radius = 4.5.dp.toPx(),
                            center = Offset(bx, by),
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = progress),
                            radius = 2.dp.toPx(),
                            center = Offset(bx, by),
                        )
                    }
                    val pulseValue = dotPulse.value
                    if (pulseValue > 0f) {
                        drawCircle(color = XnetConnected, alpha = (1f - pulseValue) * 0.55f, radius = dotRadius * (1f + pulseValue * 3f), center = at)
                    }
                    drawCircle(color = XnetConnected, radius = 3.5.dp.toPx(), center = at)
                    drawCircle(color = Color.White, radius = 1.5.dp.toPx(), center = at)
                    // Green location pin above the connected server.
                    val pinScale = 0.6f + 0.4f * progress
                    val pinH = 14.dp.toPx() * pinScale
                    val pinW = 9.dp.toPx() * pinScale
                    val pinTop = Offset(at.x, at.y - pinH - 4.dp.toPx())
                    val pinPath = Path().apply {
                        moveTo(pinTop.x, pinTop.y)
                        quadraticBezierTo(pinTop.x + pinW, pinTop.y + pinW * 0.6f, pinTop.x + pinW * 0.55f, pinTop.y + pinH * 0.62f)
                        quadraticBezierTo(pinTop.x + pinW * 0.3f, pinTop.y + pinH * 0.8f, pinTop.x, pinTop.y + pinH)
                        quadraticBezierTo(pinTop.x - pinW * 0.3f, pinTop.y + pinH * 0.8f, pinTop.x - pinW * 0.55f, pinTop.y + pinH * 0.62f)
                        quadraticBezierTo(pinTop.x - pinW, pinTop.y + pinW * 0.6f, pinTop.x, pinTop.y)
                        close()
                    }
                    drawPath(pinPath, Color(0xFF2FBF71).copy(alpha = progress))
                    drawCircle(
                        color = Color.White.copy(alpha = progress),
                        radius = 2.2.dp.toPx(),
                        center = Offset(pinTop.x, pinTop.y + pinH * 0.32f),
                    )
                }
                if (isBusy && active) {
                    val arcSize = px - 6.dp.toPx()
                    drawArc(
                        color = XnetConnecting,
                        startAngle = sweep.value - 90f,
                        sweepAngle = 110f,
                        useCenter = false,
                        topLeft = Offset(center.x - arcSize / 2f, center.y - arcSize / 2f),
                        size = Size(arcSize, arcSize),
                        style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
                    )
                }
            }
        }
        if (isConnected && selectedFraction != null) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = XnetPillShape,
                border = BorderStroke(1.dp, XnetConnected.copy(alpha = 0.34f)),
                shadowElevation = 0.dp,
                modifier = Modifier
                    .align(Alignment.Center)
                    .offset(x = pillX, y = pillY)
                    .graphicsLayer { alpha = progress },
            ) {
                Text(
                    text = selectedName,
                    color = XnetConnected,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun HomeConnectPill(
    connected: Boolean,
    busy: Boolean,
    lit: Boolean,
    reducedMotion: Boolean,
    english: Boolean,
    onPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = if (connected) XnetConnected else XnetConnecting
    // Slow, gentle connect transition (4.3.10): the pill eases into its
    // connected look over about 1.2s instead of snapping; reduced motion
    // jumps straight to the end state.
    val connectProgress by animateFloatAsState(
        targetValue = if (connected) 1f else 0f,
        animationSpec = if (reducedMotion) tween(0) else tween(1200, easing = FastOutSlowInEasing),
        label = "connectPillProgress",
    )
    val fill by animateColorAsState(
        targetValue = if (lit) accent.copy(alpha = 0.28f) else if (connected) accent.copy(alpha = 0.18f) else accent.copy(alpha = 0.08f),
        animationSpec = if (reducedMotion) tween(0) else tween(900, easing = FastOutSlowInEasing),
        label = "connectPillFill",
    )
    Button(
        onClick = onPress,
        modifier = modifier.graphicsLayer {
            val scale = 1f + connectProgress * 0.03f
            scaleX = scale
            scaleY = scale
        },
        shape = XnetPillShape,
        colors = ButtonDefaults.buttonColors(containerColor = fill, contentColor = accent),
        border = BorderStroke(1.5.dp, accent),
        contentPadding = PaddingValues(vertical = 11.dp, horizontal = 32.dp),
    ) {
        Icon(Icons.Filled.PowerSettingsNew, null, Modifier.size(17.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            text = if (connected) (if (english) "Disconnect" else "قطع اتصال") else if (busy) (if (english) "Connecting…" else "در حال اتصال…") else if (english) "Connect" else "اتصال",
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HomeScreen(
    ui: HomeUiState,
    vpn: VpnHomeState,
    trafficFlow: kotlinx.coroutines.flow.StateFlow<VpnTrafficState>,
    preparedServers: PreparedServers,
    active: Boolean,
    english: Boolean,
    onOpenServers: () -> Unit,
    onOpenAccount: () -> Unit = {},
    announcements: List<Announcement> = emptyList(),
    onOpenSettings: () -> Unit = {},
    onToggle: () -> Unit,
) {
    val look = phaseLook(vpn, english)
    // Read only by HomeBackdrop's Canvas, so colour animation does not
    // recompose the retained Home page.
    val accent = animateColorAsState(look.color, tween(220), label = "homeAccent")
    val homeScrollState = rememberScrollState()
    val homeReducedMotion = rememberReducedMotion()
    // Soft animated scrolling (4.3.10): when the VPN connects, gently ease the
    // home page back to the top so the globe and connect control are centred
    // instead of jumping. Reduced motion jumps straight to the top.
    LaunchedEffect(vpn.phase, active) {
        if (active && vpn.phase == Phase.CONNECTED && homeScrollState.value > 0) {
            if (homeReducedMotion) homeScrollState.scrollTo(0)
            else homeScrollState.animateScrollTo(0, animationSpec = tween(800, easing = FastOutSlowInEasing))
        }
    }
    val shown = remember(preparedServers, ui.selectedConfigId, vpn.phase, vpn.configId) {
        preparedServers.items.firstOrNull { it.config.id == ui.selectedConfigId }
            ?: if (vpn.phase == Phase.CONNECTED) preparedServers.items.firstOrNull { it.config.id == vpn.configId } else null
    }
    val location = shown?.location
    val name = location?.title ?: if (ui.selectedConfigId < 0) (if (english) "Auto select" else "انتخاب خودکار") else (if (english) "Selected location" else "لوکیشن انتخاب‌شده")
    val details = location?.subtitle.orEmpty()
    var showAnnouncementList by remember { mutableStateOf(false) }
    LaunchedEffect(active) { if (!active) showAnnouncementList = false }
    var readRevision by remember { mutableIntStateOf(0) }
    val unreadAnnouncements = remember(announcements, readRevision) {
        announcements.count { !com.milad.vpn.data.Repository.session.isAnnouncementRead(it.id) }
    }
    val tickerAnnouncement = remember(announcements, readRevision) {
        announcements.firstOrNull { !com.milad.vpn.data.Repository.session.isAnnouncementRead(it.id) }
            ?: announcements.firstOrNull()
    }
    LaunchedEffect(announcements, active) {
        if (!active) return@LaunchedEffect
        val urgent = announcements.firstOrNull {
            it.kind == "urgent" && !com.milad.vpn.data.Repository.session.isAnnouncementRead(it.id)
        }
        if (urgent != null) {
            com.milad.vpn.data.Repository.session.markAnnouncementRead(urgent.id)
            readRevision++
            showAnnouncementList = true
        }
    }
    val hint = when (vpn.phase) {
        Phase.CONNECTED -> if (english) "Your traffic is protected" else "ترافیک شما محافظت می‌شود"
        Phase.CONNECTING, Phase.RECONNECTING -> vpn.detail?.takeIf { !english } ?: if (english) "Negotiating secure tunnel" else "در حال برقراری تونل امن"
        Phase.DISCONNECTED -> if (vpn.isError) (if (english) "Tap Connect to try again" else "برای تلاش دوباره «اتصال» را لمس کنید") else if (english) "Tap Connect to get started" else "برای شروع، «اتصال» را لمس کنید"
    }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        HomeBackdrop(accent, if (vpn.phase == Phase.CONNECTED) 1f else 0.55f)
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val containerMaxWidth = this.maxWidth
            val containerMaxHeight = this.maxHeight
            val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
            val compact = LocalXnetCompact.current || containerMaxHeight < 720.dp || fontScale >= 1.15f
            val mapSize = run { val byWidth = containerMaxWidth - (if (containerMaxWidth < 360.dp) 12.dp else 16.dp) * 2; val reserved = if (compact) 470.dp else 520.dp; val byHeight = (containerMaxHeight - reserved).coerceAtLeast(150.dp); minOf(byWidth, byHeight).coerceIn(150.dp, 300.dp) }
            val horizontalPadding = if (containerMaxWidth < 360.dp) 12.dp else 16.dp
            Column(
                Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                    .verticalScroll(homeScrollState).padding(horizontal = horizontalPadding),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
            Column(Modifier.widthIn(max = if (containerMaxWidth >= 760.dp) 760.dp else 540.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(if (compact) 8.dp else 14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HamburgerButton(english, onOpenSettings)
                    Spacer(Modifier.width(12.dp))
                    BrandLockup(english, compact)
                    Spacer(Modifier.weight(1f))
                    if (announcements.isNotEmpty()) {
                        NotificationBell(
                            unreadCount = unreadAnnouncements,
                            active = active,
                            english = english,
                            onClick = { showAnnouncementList = true },
                        )
                    }
                }
                Spacer(Modifier.height(if (compact) 6.dp else 12.dp))
                Column(Modifier.fillMaxWidth().padding(top = if (compact) 10.dp else 16.dp, bottom = if (compact) 4.dp else 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    val context = LocalContext.current
                    val reducedMotion = rememberReducedMotion()
                    val isConnected = vpn.phase == Phase.CONNECTED
                    val isBusy = vpn.phase == Phase.CONNECTING || vpn.phase == Phase.RECONNECTING
                    var timerTick by remember { mutableIntStateOf(0) }
                    var glowTrigger by remember { mutableIntStateOf(0) }
                    var buttonLit by remember { mutableStateOf(false) }
                    LaunchedEffect(active, isConnected) { if (active && isConnected) { while (true) { delay(1000); timerTick++ } } }
                    LaunchedEffect(buttonLit) { if (buttonLit) { delay(700); buttonLit = false } }
                    val timerText = remember(timerTick, vpn.connectedSince) { val elapsed = ((System.currentTimeMillis() - (vpn.connectedSince ?: 0L)) / 1000L).coerceAtLeast(0L); String.format(Locale.US, "%02d:%02d:%02d", elapsed / 3600, (elapsed % 3600) / 60, elapsed % 60) }
                    // 4.3.9 home polish: big headline removed; status is shown by the globe colour, the status dot and the connect button.
                    val onConnectPress = { vibrate(context, strong = true); glowTrigger++; buttonLit = true; onToggle() }
                    // (headline line removed in 4.3.9)
                    // (headline line removed in 4.3.9)
                    Spacer(Modifier.height(8.dp))
                    if (isConnected) { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) { Text(text = if (english) "Encrypted connection" else "اتصال رمزنگاری‌شده", color = muted(), fontSize = 14.5.sp, fontWeight = FontWeight.Medium); Text(text = " · ", color = muted(), fontSize = 14.5.sp); Text(text = timerText, color = muted(), fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold) } } else { Text(text = hint, color = muted(), fontSize = 14.5.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, maxLines = 2, modifier = Modifier.fillMaxWidth()) }
                    Spacer(Modifier.height(12.dp))
                    HomeGlobe(mapSize = mapSize, phase = vpn.phase, isError = vpn.isError, servers = preparedServers.items, selectedCountryCode = location?.countryCode, selectedName = name, glowTrigger = glowTrigger, reducedMotion = reducedMotion, active = active, english = english, onPress = onConnectPress)
                    Spacer(Modifier.height(14.dp))
                    HomeConnectPill(connected = isConnected, busy = isBusy, lit = buttonLit, reducedMotion = reducedMotion, english = english, onPress = onConnectPress)
                    Spacer(Modifier.height(8.dp))
                    if (vpn.phase == Phase.CONNECTED) { SessionTrafficText(connectedSince = vpn.connectedSince, trafficFlow = trafficFlow, active = active, english = english) }
                }
                Spacer(Modifier.height(if (compact) 5.dp else 8.dp))
                val reducedMotion = rememberReducedMotion()
                AnimatedVisibility(
                    visible = unreadAnnouncements > 0,
                    enter = if (reducedMotion) fadeIn(tween(0)) else fadeIn(tween(220)) + expandVertically(tween(220)),
                    exit = if (reducedMotion) fadeOut(tween(0)) else fadeOut(tween(160)) + shrinkVertically(tween(160)),
                ) {
                    AnnouncementTicker(
                        announcement = tickerAnnouncement,
                        active = active,
                        english = english,
                        onClick = { showAnnouncementList = true },
                    )
                }
                if (unreadAnnouncements > 0) Spacer(Modifier.height(if (compact) 5.dp else 8.dp))
                val serverCard: @Composable () -> Unit = {
                    HomeServerSelector(
                        location?.flag ?: "🌐", name,
                        details.ifBlank { if (english) "Secure location" else "لوکیشن امن" },
                        vpn.pingMs?.let { if (english) "$it ms" else "${Format.num(it)} ms" },
                        vpn.phase == Phase.CONNECTED, english, onOpenServers,
                    )
                }
                serverCard()
                Spacer(Modifier.height(if (compact) 8.dp else 10.dp))
                HomeUsageChart(ui.account, english, compact, active, vpn.phase)
                Spacer(Modifier.height(if (compact) 8.dp else 14.dp))
            }
            }
        }
        if (showAnnouncementList) {
            ModalBottomSheet(
                onDismissRequest = { showAnnouncementList = false },
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(topStart = RadiusXl, topEnd = RadiusXl),
            ) {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 560.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp).padding(bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(if (english) "XNET ANNOUNCEMENTS" else "اطلاعیه‌های XNET", fontSize = 15.5.sp, fontWeight = FontWeight.ExtraBold)
                    Text(if (english) "Service news and important updates" else "آخرین اخبار و اطلاع‌رسانی‌های سرویس", color = muted(), fontSize = 12.sp)
                    announcements.forEach { item ->
                        val isRead = com.milad.vpn.data.Repository.session.isAnnouncementRead(item.id)
                        Surface(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics(mergeDescendants = true) {}.clickable(
                                role = Role.Button,
                                onClickLabel = if (english) "Mark announcement as read" else "خوانده‌شده علامت بزن",
                            ) {
                                if (!isRead) {
                                    com.milad.vpn.data.Repository.session.markAnnouncementRead(item.id)
                                    readRevision++
                                }
                            },
                            shape = CardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, if (isRead) MaterialTheme.colorScheme.outlineVariant else MaterialTheme.colorScheme.primary.copy(alpha = .42f)),
                        ) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        Modifier.size(36.dp).clip(CornerShapeSm)
                                            .background(MaterialTheme.colorScheme.primary.copy(alpha = .12f)),
                                        contentAlignment = Alignment.Center,
                                    ) { Icon(Icons.Filled.Campaign, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(19.dp)) }
                                    Spacer(Modifier.width(10.dp))
                                    Text(item.title, modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    if (!isRead) {
                                        Box(Modifier.size(8.dp).clip(CircleShape).background(Bad).semantics { contentDescription = if (english) "Unread" else "خوانده‌نشده" })
                                    }
                                }
                                Text(
                                    item.body,
                                    color = muted(),
                                    fontSize = 13.sp,
                                    lineHeight = 20.sp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}


@Composable
private fun SessionTrafficText(
    connectedSince: Long?,
    trafficFlow: kotlinx.coroutines.flow.StateFlow<VpnTrafficState>,
    active: Boolean,
    english: Boolean,
) {
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(active) {
        if (active) while (true) { delay(1000); tick++ }
    }
    // Only this small text collects the 2-second traffic flow, and only while
    // Home is visible; retained inactive Home does no traffic work.
    val traffic = if (active) {
        trafficFlow.collectAsStateWithLifecycle().value
    } else {
        VpnTrafficState()
    }
    key(tick) {
        Text(
            Format.duration(connectedSince),
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
    val rxText = formatSessionBytes(traffic.sessionRxBytes, english)
    val txText = formatSessionBytes(traffic.sessionTxBytes, english)
    Text(
        "↓ $rxText  ·  ↑ $txText",
        color = muted(), fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1,
        modifier = Modifier.semantics {
            contentDescription = if (english) "Downloaded $rxText, uploaded $txText this session"
                else "دانلود این اتصال $rxText، آپلود $txText"
        },
    )
}

@Composable
private fun NotificationBell(unreadCount: Int, active: Boolean, english: Boolean, onClick: () -> Unit) {
    val reducedMotion = rememberReducedMotion()
    var pulse by remember(unreadCount) { mutableStateOf(false) }
    LaunchedEffect(unreadCount, reducedMotion, active) {
        if (active && unreadCount > 0 && !reducedMotion) repeat(3) {
            pulse = true
            delay(170)
            pulse = false
            delay(230)
        }
    }
    val scale by animateFloatAsState(if (pulse) 1.10f else 1f, tween(180), label = "announcementBellScale")
    val rotation by animateFloatAsState(if (pulse) 9f else 0f, tween(180), label = "announcementBellRotation")
    val accent = MaterialTheme.colorScheme.primary
    val label = if (english) "Announcements" else "اطلاعیه‌ها"
    // 48dp touch target (audit 3) around the unchanged 38dp visual circle.
    Box(
        Modifier.size(48.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = label
                stateDescription = when {
                    unreadCount == 0 -> if (english) "No unread announcements" else "اطلاعیه خوانده‌نشده‌ای نیست"
                    english -> "$unreadCount unread"
                    else -> "${Format.num(unreadCount)} خوانده‌نشده"
                }
            }
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(38.dp).graphicsLayer { scaleX = scale; scaleY = scale; rotationZ = rotation }
                .clip(CircleShape)
                .background(accent.copy(alpha = if (unreadCount > 0) .13f else .07f))
                .border(1.dp, accent.copy(alpha = if (unreadCount > 0) .55f else .22f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (unreadCount > 0) Icons.Filled.NotificationsActive else Icons.Filled.NotificationsNone,
                contentDescription = null,
                tint = if (unreadCount > 0) accent else muted(),
                modifier = Modifier.size(20.dp),
            )
        }
        if (unreadCount > 0) {
            Box(
                Modifier.align(Alignment.TopCenter).offset(y = 2.dp)
                    .defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
                    .clip(CircleShape)
                    .background(Bad)
                    .border(1.5.dp, MaterialTheme.colorScheme.background, CircleShape)
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (unreadCount > 9) "9+" else if (english) unreadCount.toString() else Format.num(unreadCount),
                    color = XnetWhite,
                    fontSize = 9.sp,
                    lineHeight = 10.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun AnnouncementTicker(announcement: Announcement?, active: Boolean, english: Boolean, onClick: () -> Unit) {
    if (announcement == null) return
    val reducedMotion = rememberReducedMotion()
    // No infinite transition exists at all while Home is retained inactive.
    val iconTiltAnimated: State<Float> = if (active && !reducedMotion) {
        val motion = rememberInfiniteTransition(label = "announcementTickerMotion")
        motion.animateFloat(
            initialValue = -4f,
            targetValue = 4f,
            animationSpec = infiniteRepeatable(tween(1700, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "announcementTickerIcon",
        )
    } else remember { mutableFloatStateOf(0f) }
    val textDriftAnimated: State<Float> = if (active && !reducedMotion) {
        val motion = rememberInfiniteTransition(label = "announcementTickerTextMotion")
        motion.animateFloat(
            initialValue = -3f,
            targetValue = 3f,
            animationSpec = infiniteRepeatable(tween(2600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "announcementTickerTextDrift",
        )
    } else remember { mutableFloatStateOf(0f) }
    val unread = !com.milad.vpn.data.Repository.session.isAnnouncementRead(announcement.id)
    val animateTicker = active && unread && !reducedMotion
    val accent = MaterialTheme.colorScheme.primary
    Surface(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .clip(CornerShapeMd)
            .semantics(mergeDescendants = true) {
                contentDescription = announcement.title
                stateDescription = if (unread) {
                    if (english) "Unread announcement" else "اطلاعیه خوانده‌نشده"
                } else {
                    if (english) "Announcement" else "اطلاعیه"
                }
            }
            .clickable(
                role = Role.Button,
                onClickLabel = if (english) "Open announcements" else "بازکردن اطلاعیه‌ها",
                onClick = onClick,
            ),
        shape = CardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, accent.copy(alpha = if (unread) .30f else .18f)),
        shadowElevation = 0.dp,
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(28.dp).clip(CornerShapeSm)
                    .background(accent.copy(alpha = .10f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.Campaign,
                    null,
                    tint = accent,
                    modifier = Modifier.size(18.dp).graphicsLayer {
                        rotationZ = if (animateTicker) iconTiltAnimated.value else 0f
                    },
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                announcement.title,
                modifier = Modifier.weight(1f).graphicsLayer {
                    translationX = if (animateTicker) textDriftAnimated.value * density else 0f
                },
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (unread) {
                Spacer(Modifier.width(5.dp))
                Box(Modifier.size(5.dp).clip(CircleShape).background(accent))
            }
            Spacer(Modifier.width(4.dp))
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                null,
                tint = muted().copy(alpha = .82f),
                modifier = Modifier.size(17.dp),
            )
        }
    }
}


@Composable
private fun HomeUsageChart(account: Account?, english: Boolean, compact: Boolean, active: Boolean, phase: Phase) {
    val volume = account?.let { SubscriptionUsage.volume(it) } ?: SubscriptionUsage.Volume.Unknown
    val remainingFraction = when (volume) {
        is SubscriptionUsage.Volume.Limited -> if (volume.quotaBytes > 0) {
            (volume.remainingBytes.toDouble() / volume.quotaBytes).coerceIn(0.0, 1.0).toFloat()
        } else 0f
        is SubscriptionUsage.Volume.Unlimited -> 1f
        SubscriptionUsage.Volume.Unknown -> 0f
    }
    val reducedMotion = rememberReducedMotion()
    val animatedFractionState = animateFloatAsState(
        targetValue = remainingFraction,
        animationSpec = if (reducedMotion) tween(0) else spring(dampingRatio = 0.82f, stiffness = 90f),
        label = "homeUsageRemaining",
    )
    val usedText = when (volume) {
        is SubscriptionUsage.Volume.Limited -> formatSessionBytes(volume.usedBytes, english)
        is SubscriptionUsage.Volume.Unlimited -> formatSessionBytes(volume.usedBytes, english)
        SubscriptionUsage.Volume.Unknown -> "—"
    }
    val remainingText = when (volume) {
        is SubscriptionUsage.Volume.Limited -> formatSessionBytes(volume.remainingBytes, english)
        is SubscriptionUsage.Volume.Unlimited -> if (english) "Unlimited" else "نامحدود"
        SubscriptionUsage.Volume.Unknown -> if (english) "Unknown" else "نامشخص"
    }
    val totalText = when (volume) {
        is SubscriptionUsage.Volume.Limited -> formatSessionBytes(volume.quotaBytes, english)
        is SubscriptionUsage.Volume.Unlimited -> if (english) "Unlimited" else "نامحدود"
        SubscriptionUsage.Volume.Unknown -> "—"
    }
    val connected = phase == Phase.CONNECTED
    val connecting = phase == Phase.CONNECTING || phase == Phase.RECONNECTING
    val accent = when {
        connected -> XnetConnected
        connecting -> XnetConnecting
        else -> Steel
    }
    val description = if (english) {
        "Volume used $usedText, remaining $remainingText"
    } else {
        "حجم مصرف‌شده $usedText، حجم باقی‌مانده $remainingText"
    }
    Surface(
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = description },
        shape = CardShape,
        color = XnetSurface,
        border = BorderStroke(1.dp, accent.copy(alpha = if (connected) 0.4f else 0.22f)),
        shadowElevation = 0.dp,
    ) {
        Column(
            Modifier.background(
                Brush.horizontalGradient(
                    listOf(
                        XnetSurface,
                        accent.copy(alpha = if (connected) 0.12f else 0.045f),
                        XnetSurfaceSecondary,
                    ),
                ),
            ).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(if (english) "Volume" else "حجم اشتراک", fontSize = 13.5.sp, fontWeight = FontWeight.ExtraBold)
                Spacer(Modifier.weight(1f))
                Text(
                    if (english) "$remainingText left" else "$remainingText مانده",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = accent,
                    maxLines = 1,
                )
            }
            Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)).background(Steel.copy(alpha = 0.22f))) {
                val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
                Box(
                    Modifier.fillMaxWidth().fillMaxHeight()
                        .graphicsLayer {
                            scaleX = animatedFractionState.value.coerceIn(0f, 1f)
                            transformOrigin = TransformOrigin(if (rtl) 1f else 0f, 0.5f)
                        }
                        .clip(RoundedCornerShape(50))
                        .background(
                            Brush.horizontalGradient(
                                if (connected) listOf(OkDeep, XnetConnected, Color(0xFF8DFFC7))
                                else if (connecting) listOf(Color(0xFF075985), XnetConnecting, Color(0xFF7DD3FC))
                                else listOf(Steel.copy(alpha = 0.72f), Steel)
                            ),
                        ),
                )
            }
            Row(Modifier.fillMaxWidth()) {
                Text(
                    if (english) "Used $usedText" else "مصرف $usedText",
                    fontSize = 11.5.sp,
                    color = muted(),
                    maxLines = 1,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    if (english) "Total $totalText" else "کل $totalText",
                    fontSize = 11.5.sp,
                    color = muted(),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun HomeUsagePercentText(
    fraction: State<Float>,
    volume: SubscriptionUsage.Volume,
    english: Boolean,
    compact: Boolean,
) {
    val percent = Math.round(fraction.value * 100f).toInt()
    val text = when (volume) {
        is SubscriptionUsage.Volume.Unlimited -> "∞"
        SubscriptionUsage.Volume.Unknown -> "—"
        else -> if (english) "$percent%" else "${Format.num(percent)}٪"
    }
    Text(
        text,
        fontSize = if (compact) 19.sp else 22.sp,
        fontWeight = FontWeight.ExtraBold,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

@Composable
private fun UsageLegendRow(color: Color, label: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(9.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(8.dp))
        Text(label, modifier = Modifier.weight(1f), color = muted(), fontSize = 12.sp, maxLines = 1)
        Text(value, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun HomeServerSelector(flag: String, title: String, sub: String, ping: String?, connected: Boolean, english: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    Surface(
        modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = title
                stateDescription = listOfNotNull(sub.takeIf { it.isNotBlank() }, ping).joinToString(" · ")
            }
            .clickable(role = Role.Button, onClickLabel = if (english) "Choose server" else "انتخاب سرور") {
                vibrate(context); onClick()
            },
        shape = CardShape,
        color = XnetSurface,
        border = BorderStroke(1.dp, (if (connected) XnetConnected else Steel).copy(alpha = if (connected) 0.34f else 0.18f)),
        shadowElevation = 0.dp,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (flag == "🌐") Icon(Icons.Filled.Language, null, tint = muted(), modifier = Modifier.size(26.dp))
            else Text(flag, fontSize = 24.sp, lineHeight = 28.sp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(if (english) "Selected server" else "سرور منتخب", color = muted(), fontSize = 11.sp, maxLines = 1)
                Text(
                    listOf(title, sub).filter { it.isNotBlank() }.distinct().joinToString(" · "),
                    color = XnetPrimaryText, fontSize = 15.sp,
                    fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (ping != null) Box(Modifier.clip(XnetPillShape).background(if (connected) XnetConnected.copy(alpha = 0.16f) else Steel.copy(alpha = 0.16f)).padding(horizontal = 8.dp, vertical = 3.dp)) { Text(ping, color = if (connected) XnetConnected else muted(), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
        }
    }
}

// The old X connect control was replaced by the home map hero and connect pill.
// AnimatedXMark was only used by the removed X connect control.
// ------------------------------------------------------------ subscription (xnet-subscription-v1)
// All values come from the signed-in user's /account response; the password is the one this
// device logged in with (encrypted in SessionStore). Nothing here is hard-coded.
/**
 * Plan name only: the remaining volume is shown in the account card (v4.3.12)
 * from the same home-screen usage data; filtering/enforcement stays in the backend.
 */
private fun planLabel(acc: Account, english: Boolean, withVip: Boolean = false): String {
    val sub = acc.subscriptionUsage
    val upstream = acc.subscriptionUserinfo
    val unlimited = sub?.unlimited ?: upstream?.unlimited ?: acc.unlimited
    val total = sub?.totalBytes ?: upstream?.totalBytes ?: acc.quotaBytes
    return if (unlimited || total <= 0L) {
        (if (english) "Unlimited plan" else "پلن نامحدود") + if (withVip) " (VIP)" else ""
    } else {
        if (english) "Subscription plan" else "پلن اشتراک"
    }
}

@Composable
private fun statusColor(status: String): Color = when (status) {
    "ACTIVE" -> okText()
    "BLOCKED" -> badText()
    else -> warnText()
}

private fun statusShort(status: String, english: Boolean): String = when (status) {
    "ACTIVE" -> if (english) "Active" else "فعال"
    "EXPIRED" -> if (english) "Expired" else "منقضی‌شده"
    "QUOTA_EXCEEDED" -> if (english) "Renewal needed" else "نیاز به تمدید"
    "BLOCKED" -> if (english) "Blocked" else "مسدود"
    else -> status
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
private fun StatusChip(status: String, english: Boolean, stateColor: Color? = null) {
    val c = stateColor ?: statusColor(status)
    Surface(
        color = c.copy(alpha = 0.14f),
        shape = XnetPillShape,
    ) {
        Row(Modifier.padding(horizontal = 11.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(c))
            Spacer(Modifier.width(6.dp))
            Text(
                statusShort(status, english), fontSize = 12.sp, fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface, maxLines = 2,
            )
        }
    }
}

@Composable
private fun SubscriptionHairline() {
    HorizontalDivider(
        color = MaterialTheme.colorScheme.outlineVariant,
        thickness = 1.dp,
    )
}

/** Account: one intentional block replacing the old profile header + traffic cards. */
@Composable
fun SubscriptionPanel(acc: Account, password: String?, english: Boolean, active: Boolean = true) {
    val context = LocalContext.current
    // Never saveable: a revealed password must not survive rotation/process
    // death, and it auto-hides after 15 seconds on screen.
    var reveal by remember { mutableStateOf(false) }
    LaunchedEffect(reveal, active) {
        if (!active) reveal = false
        else if (reveal) { delay(15_000); reveal = false }
    }
    LaunchedEffect(password) { reveal = false }

    Surface(
        Modifier.fillMaxWidth(),
        shape = CardShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
        shadowElevation = 1.dp,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {

            // Premium identity header
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp, vertical = 10.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    XnetLogo(
                        size = if (LocalXnetCompact.current) 44.dp else 50.dp,
                        borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
                    )

                    Spacer(Modifier.width(13.dp))

                    Column(
                        Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            if (english) "Account: ${acc.username}" else "حساب کاربری: ${acc.username}",
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        
                            
                    }

                    StatusChip(acc.status, english)
                }
            }

            SubscriptionHairline()

            // Clean information cards
            Column(
                Modifier.padding(horizontal = 2.dp),
                verticalArrangement = Arrangement.spacedBy(0.dp)
            ) {

                // Password
                Surface(
                    Modifier.fillMaxWidth(),
                    shape = CornerShapeMd,
                    color = XnetTransparent
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 2.dp, vertical = 8.dp),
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
                                    modifier = Modifier.size(48.dp),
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
                                modifier = Modifier.size(48.dp),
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

                SubscriptionHairline()

                // Plan
                Surface(
                    Modifier.fillMaxWidth(),
                    shape = CornerShapeMd,
                    color = XnetTransparent
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 2.dp, vertical = 12.dp),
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
                                planLabel(acc, english, withVip = true),
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                SubscriptionHairline()

                // Status row; the remaining volume is shown below it (v4.3.12).
                Surface(
                    Modifier.fillMaxWidth(),
                    shape = CornerShapeMd,
                    color = XnetTransparent
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .padding(horizontal = 2.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Filled.VerifiedUser,
                            contentDescription = null,
                            tint = statusColor(acc.status),
                            modifier = Modifier.size(21.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (english) "Subscription status" else "وضعیت اشتراک",
                                color = muted(),
                                fontSize = 11.sp
                            )
                            Text(
                                (if (acc.status == "ACTIVE") statusShort(acc.status, english) + if (english) " · Auto-renewal" else " · تمدید خودکار" else statusShort(acc.status, english)),
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                            )
                        }
                    }
                }
                SubscriptionHairline()
                SubscriptionVolumeBlock(acc, english)
            }
        }
    }
}
@Composable private fun SubscriptionVolumeBlock(acc: Account, english: Boolean) { val volume = SubscriptionUsage.volume(acc); val fraction = if (volume is SubscriptionUsage.Volume.Unlimited) 1f else if (volume is SubscriptionUsage.Volume.Limited) remainingVolumeFraction(volume.remainingBytes, volume.quotaBytes) else 0f; val remainingText = if (volume is SubscriptionUsage.Volume.Unlimited) (if (english) "Unlimited" else "نامحدود") else if (volume is SubscriptionUsage.Volume.Limited) formatSessionBytes(volume.remainingBytes, english) else if (english) "Unknown" else "نامشخص"; val usedText = if (volume is SubscriptionUsage.Volume.Unlimited) formatSessionBytes(volume.usedBytes, english) else if (volume is SubscriptionUsage.Volume.Limited) formatSessionBytes(volume.usedBytes, english) else if (english) "Unknown" else "نامشخص"; val totalText = if (volume is SubscriptionUsage.Volume.Limited) formatSessionBytes(volume.quotaBytes, english) else ""; val remainingLabel = if (volume is SubscriptionUsage.Volume.Unknown) (if (english) "Unknown" else "نامشخص") else if (volume is SubscriptionUsage.Volume.Unlimited) (if (english) "Unlimited (used: $usedText)" else "نامحدود (مصرف: $usedText)") else remainingText; Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) { Text(if (english) "Remaining volume" else "حجم باقی‌مانده", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface); Text(remainingLabel, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary) }; Box(Modifier.fillMaxWidth().padding(top = 10.dp).height(8.dp).clip(XnetPillShape).background(MaterialTheme.colorScheme.surfaceVariant)) { Box(Modifier.fillMaxWidth(fraction).height(8.dp).clip(XnetPillShape).background(Brush.horizontalGradient(listOf(Color(0xFF0A84FF), Color(0xFF29D3EE), XnetConnected)))) }; if (volume is SubscriptionUsage.Volume.Limited) { Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) { Text(if (english) "Used: $usedText" else "مصرف: $usedText", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.70f)); Text(if (english) "Total: $totalText" else "کل: $totalText", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.70f)) } } } } /** Home subscription card: status and plan only (audit 1). Tap opens Account. */
@Composable
fun SubscriptionStrip(
    acc: Account,
    english: Boolean,
    onOpen: () -> Unit,
) {
    val context = LocalContext.current
    val reducedMotion = rememberReducedMotion()
    val usageMotion = rememberInfiniteTransition(label = "subscriptionCardMotion")
    val badgeBreathAnimated = usageMotion.animateFloat(
        initialValue = 1f,
        targetValue = 1.045f,
        animationSpec = infiniteRepeatable(tween(2200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "subscriptionBadgeBreath",
    )
        val accent = MaterialTheme.colorScheme.onSurfaceVariant
    val title = if (english) "Subscription" else "اشتراک"
    val subtitle = planLabel(acc, english)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(CornerShapeLg)
            .semantics(mergeDescendants = true) {
                contentDescription = title
                stateDescription = "${statusShort(acc.status, english)} · $subtitle"
            }
            .clickable(
                role = Role.Button,
                onClickLabel = if (english) "Open account" else "بازکردن حساب",
            ) { vibrate(context); onOpen() },
        shape = CornerShapeLg,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.32f)),
        shadowElevation = 0.dp,
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusChip(acc.status, english)
                Spacer(Modifier.width(13.dp))
                Column(
                    Modifier.weight(1f),
                    horizontalAlignment = Alignment.Start,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        title,
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Start,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium.copy(
                            textDirection = androidx.compose.ui.text.style.TextDirection.ContentOrLtr,
                        ),
                    )
                    Text(
                        subtitle,
                        modifier = Modifier.fillMaxWidth(),
                        color = muted(),
                        fontSize = 12.sp,
                        textAlign = TextAlign.Start,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall.copy(
                            textDirection = androidx.compose.ui.text.style.TextDirection.ContentOrLtr,
                        ),
                    )
                }
                Spacer(Modifier.width(13.dp))
                Box(
                    Modifier.size(50.dp).graphicsLayer { val b = if (reducedMotion) 1f else badgeBreathAnimated.value; scaleX = b; scaleY = b }
                        .clip(CornerShapeMd)
                        .background(accent.copy(alpha = 0.10f))
                        .border(1.dp, accent.copy(alpha = 0.30f), CornerShapeMd),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.WorkspacePremium,
                        null,
                        tint = accent,
                        modifier = Modifier.size(25.dp),
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------- servers
/** Persian digits in Persian UI, plain digits in English UI (Format.num always emits Persian digits). */
private fun localNum(n: Number, english: Boolean): String = if (english) n.toString() else Format.num(n)

internal enum class ServerSort { DEFAULT, FASTEST, FAVORITES, NAME, COUNTRY }

/** Filter chips on the servers screen (reference design): all, recommended (lowest ping),
 * favourites, gaming (ping under 50 ms) and static IP (not a shared server). */
internal enum class ServerFilter { ALL, RECOMMENDED, FAVORITES, GAMING, STATIC_IP }

/** Horizontally scrollable filter chips under the servers search field (reference design). */
@Composable
private fun ServerFilterChipsRow(
    filter: ServerFilter,
    english: Boolean,
    onSelect: (ServerFilter) -> Unit,
) {
    val context = LocalContext.current
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ServerFilter.values().forEach { option ->
            val selected = filter == option
            val label = when (option) {
                ServerFilter.ALL -> if (english) "All" else "همه"
                ServerFilter.RECOMMENDED -> if (english) "Recommended" else "توصیه شده"
                ServerFilter.FAVORITES -> if (english) "Favorites" else "محبوب‌ها"
                ServerFilter.GAMING -> if (english) "Gaming" else "گیمینگ"
                ServerFilter.STATIC_IP -> if (english) "Static IP" else "آی‌پی ثابت"
            }
            val icon = when (option) {
                ServerFilter.FAVORITES -> Icons.Filled.Star
                ServerFilter.GAMING -> Icons.Filled.SportsEsports
                else -> null
            }
            val accent = MaterialTheme.colorScheme.primary
            Surface(
                shape = XnetPillShape,
                color = if (selected) accent.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, if (selected) accent else MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .heightIn(min = 36.dp)
                    .semantics(mergeDescendants = true) {
                        contentDescription = label
                        this.selected = selected
                    }
                    .clickable(role = Role.Button, onClickLabel = label) {
                        vibrate(context)
                        if (!selected) onSelect(option)
                    },
            ) {
                Row(
                    Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    if (icon != null) {
                        Icon(icon, null, tint = if (selected) accent else muted(), modifier = Modifier.size(16.dp))
                    }
                    Text(
                        label,
                        color = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.5.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** Chip filtering over precomputed rows; the search/sort pass in [filterPreparedServers] runs first. */
internal fun applyServerFilter(
    items: List<PreparedServer>,
    filter: ServerFilter,
    favorites: Set<String>,
    pingResults: Map<String, Long>,
): List<PreparedServer> = when (filter) {
    ServerFilter.ALL -> items
    ServerFilter.RECOMMENDED -> {
        val measured = items.filter { (pingResults[it.key] ?: -1L) > 0L }
            .sortedBy { pingResults[it.key] }
        if (measured.isNotEmpty()) measured.take(3) else items.take(3)
    }
    ServerFilter.FAVORITES -> items.filter { it.key in favorites || it.legacyKey in favorites }
    ServerFilter.GAMING -> items.filter { (pingResults[it.key] ?: -1L) in 1L..49L }
    ServerFilter.STATIC_IP -> items.filter { item ->
        val name = item.config.name.lowercase(Locale.ROOT)
        "اشتراکی" !in name && "shared" !in name
    }
}

/**
 * Stable favorite/ping/list identity: deterministic across processes and list
 * reordering (no index, no identity hash), changes with the outbound, and
 * never contains any part of the outbound itself.
 */
internal fun serverKey(config: VpnConfig): String {
    val digest = java.security.MessageDigest.getInstance("SHA-256")
        .digest(config.outbound.toByteArray(Charsets.UTF_8))
    val hex = digest.take(8).joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
    return "${config.id}:$hex"
}

/** Pre-hash favorite key format, still honoured so saved favorites survive. */
private fun legacyServerKey(config: VpnConfig): String = "${config.id}:${config.outbound.hashCode()}"

/** Pure filtering/sorting over precomputed rows; no parsing or hashing here. */
internal fun filterPreparedServers(
    items: List<PreparedServer>,
    needle: String,
    sort: ServerSort,
    favorites: Set<String>,
    pingResults: Map<String, Long>,
): List<PreparedServer> {
    val filtered = if (needle.isEmpty()) items else items.filter { needle in it.searchText }
    return when (sort) {
        ServerSort.DEFAULT -> filtered
        ServerSort.FASTEST -> filtered.sortedWith(
            compareBy<PreparedServer> { pingResults[it.key]?.takeIf { ms -> ms > 0 } ?: Long.MAX_VALUE }
                .thenBy { it.config.priority }
                .thenBy { it.sortName },
        )
        ServerSort.FAVORITES -> filtered.sortedByDescending {
            it.key in favorites || it.legacyKey in favorites
        }
        ServerSort.NAME -> filtered.sortedBy { it.sortTitle }
        ServerSort.COUNTRY -> filtered.sortedWith(
            compareBy<PreparedServer> { it.sortSubtitle }.thenBy { it.sortTitle },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ServersScreen(
    ui: ServersUiState,
    preparedServers: PreparedServers,
    active: Boolean,
    english: Boolean,
    onSelect: (Long) -> Unit,
    connectedId: Long? = null, pingMs: Long? = null,
    onRefresh: () -> Unit = {},
    onImportConfig: suspend (String) -> String? = { "Import is unavailable" },
    onDeleteConfig: (Long) -> Unit = {},
) {
    val context = LocalContext.current
    val serversSurface = MaterialTheme.colorScheme.background
    val serversCardSurface = MaterialTheme.colorScheme.surfaceContainerHigh
    var showImport by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }
    LaunchedEffect(active) { if (!active) showImport = false }
    if (showImport) {
        ConfigImportDialog(
            english = english, value = importText,
            onValueChange = { importText = it },
            onDismiss = { showImport = false; importText = "" },
            onImport = { onImportConfig(importText) },
        )
    }
    // Rows arrive fully prepared from Dispatchers.Default. This composition
    // never distincts, hashes, regex-parses or lowercases the config list.
    val preparedItems = preparedServers.items
    val connectedConfig = remember(preparedItems, connectedId) {
        preparedItems.firstOrNull { it.config.id == connectedId }
    }
    val serverListState = rememberLazyListState()
    val compact = LocalXnetCompact.current

    var query by rememberSaveable { mutableStateOf("") }
    var sortName by rememberSaveable { mutableStateOf(ServerSort.DEFAULT.name) }
    var filterName by rememberSaveable { mutableStateOf(ServerFilter.ALL.name) }
    val filter = runCatching { ServerFilter.valueOf(filterName) }.getOrDefault(ServerFilter.ALL)
    val sort = runCatching { ServerSort.valueOf(sortName) }.getOrDefault(ServerSort.DEFAULT)
    var favorites by remember { mutableStateOf(Repository.session.favoriteConfigKeys) }
    // key -> ms, -1 = probed with no reply, absent = not probed yet.
    val pingResults = remember { mutableStateMapOf<String, Long>() }
    var pinging by remember { mutableStateOf(false) }
    var pingTargets by remember { mutableStateOf<Set<String>>(emptySet()) }
    var pingDone by remember { mutableIntStateOf(0) }
    var pingTotal by remember { mutableIntStateOf(0) }
    var pingJob by remember { mutableStateOf<Job?>(null) }
    var pingGeneration by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    DisposableEffect(Unit) { onDispose { pingJob?.cancel() } }
    LaunchedEffect(active) {
        if (!active && pinging) {
            pingJob?.cancel()
            pinging = false
            pingTargets = emptySet()
        }
    }
    val latestSelect = rememberUpdatedState(onSelect)
    val latestDelete = rememberUpdatedState(onDeleteConfig)

    fun isFavorite(item: PreparedServer): Boolean =
        item.key in favorites || item.legacyKey in favorites

    val needle = normalizeDigits(query.trim()).lowercase(Locale.ROOT)
        val visibleServers by remember(preparedItems, needle, sort, filter, favorites) {
        derivedStateOf {
            applyServerFilter(
                filterPreparedServers(preparedItems, needle, sort, favorites, pingResults),
                filter, favorites, pingResults,
            )
        }
    }

        /** Fastest measured server, for the auto-select card ping/load. */
    val autoBest = remember(preparedItems, pingResults) {
        preparedItems.filter { (pingResults[it.key] ?: -1L) > 0L }
            .minByOrNull { pingResults[it.key] ?: Long.MAX_VALUE }
    }
    val autoPingMs = autoBest?.let { pingResults[it.key] }
        ?: if (ui.selectedConfigId < 0) pingMs else null
    val autoLoadPercent = autoBest?.config?.loadPercent
        ?: if (ui.selectedConfigId < 0) connectedConfig?.config?.loadPercent else null
    fun toggleFavorite(item: PreparedServer) {
        val key = item.key
        val next = if (isFavorite(item)) {
            favorites - key - item.legacyKey
        } else favorites + key
        favorites = next
        Repository.session.favoriteConfigKeys = next
    }

    fun pingVisible() {
        if (pinging) {
            pingJob?.cancel()
            pinging = false
            pingTargets = emptySet()
            return
        }
        val targets = visibleServers.take(80)
        if (targets.isEmpty()) return
        val generation = ++pingGeneration
        pinging = true
        pingDone = 0
        pingTotal = targets.size
        pingTargets = targets.mapTo(mutableSetOf()) { it.key }
        targets.forEach { pingResults.remove(it.key) }
        pingJob = scope.launch {
            try {
                val gate = Semaphore(6)
                coroutineScope {
                    targets.map { item ->
                        async(Dispatchers.IO) {
                            gate.withPermit {
                                ensureActive()
                                // Native probe is not interruptible; a cancel while it
                                // runs discards the result instead of publishing it.
                                val delay = runCatching { XrayCore.probe(item.config.outbound) }.getOrNull()
                                ensureActive()
                                withContext(Dispatchers.Main) {
                                    if (generation == pingGeneration) {
                                        pingResults[item.key] = delay?.ms?.takeIf { it > 0 } ?: -1L
                                        pingDone++
                                    }
                                }
                            }
                        }
                    }.awaitAll()
                }
            } finally {
                if (generation == pingGeneration) {
                    pinging = false
                    pingTargets = emptySet()
                }
            }
        }
    }

    LazyColumn(
        state = serverListState,
        modifier = Modifier.fillMaxSize().background(serversSurface),
        contentPadding = PaddingValues(horizontal = if (compact) 14.dp else 18.dp, vertical = if (compact) 8.dp else 10.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 6.dp),
    ) {
        item(key = "server_controls", contentType = "controls") {
            var actionsOpen by remember { mutableStateOf(false) }
            LaunchedEffect(active) { if (!active) actionsOpen = false }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box {
                        Box(
                            Modifier.size(48.dp).clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .semantics { contentDescription = if (english) "Server actions" else "اقدام‌های سرور" }
                                .clickable(role = Role.Button, onClickLabel = if (english) "Server actions" else "اقدام‌های سرور") { actionsOpen = true },
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Filled.Add, null, modifier = Modifier.size(24.dp)) }
                        DropdownMenu(expanded = actionsOpen, onDismissRequest = { actionsOpen = false }, modifier = Modifier.widthIn(min = 248.dp, max = 304.dp).clip(CornerShapeMd).background(MaterialTheme.colorScheme.surfaceContainerHigh).border(1.dp, MaterialTheme.colorScheme.outlineVariant, CornerShapeMd), offset = androidx.compose.ui.unit.DpOffset(0.dp, 8.dp)) {
                            DropdownMenuItem(
                                text = { Text(if (english) "Refresh account" else "به‌روزرسانی حساب") },
                                leadingIcon = { Icon(Icons.Filled.Refresh, null) },
                                onClick = { actionsOpen = false; vibrate(context); onRefresh() },
                            )
                            DropdownMenuItem(
                                text = { Text(if (english) "Add subscription link" else "افزودن لینک اشتراک") },
                                leadingIcon = { Icon(Icons.Filled.AddLink, null) },
                                onClick = { actionsOpen = false; vibrate(context); showImport = true },
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        when {
                                            pinging -> if (english) "Cancel ping ${localNum(pingDone, english)}/${localNum(pingTotal, english)}" else "لغو تست پینگ ${localNum(pingDone, english)} از ${localNum(pingTotal, english)}"
                                            else -> if (english) "Ping visible servers" else "تست پینگ سرورهای نمایان"
                                        },
                                    )
                                },
                                leadingIcon = { Icon(Icons.Filled.Speed, null) },
                                enabled = pinging || visibleServers.isNotEmpty(),
                                onClick = { actionsOpen = false; vibrate(context); pingVisible() },
                            )
                            HorizontalDivider()
                            listOf(
                                ServerSort.DEFAULT to if (english) "Default order" else "ترتیب پیش‌فرض",
                                ServerSort.FASTEST to if (english) "Fastest first" else "سریع‌ترین اول",
                                ServerSort.FAVORITES to if (english) "Favorites first" else "علاقه‌مندی‌ها اول",
                                ServerSort.NAME to if (english) "Sort by name" else "مرتب‌سازی با نام",
                                ServerSort.COUNTRY to if (english) "Sort by country" else "مرتب‌سازی با کشور",
                            ).forEach { (option, label) ->
                                DropdownMenuItem(
                                    modifier = Modifier.semantics { selected = sort == option },
                                    text = { Text(label) },
                                    leadingIcon = {
                                        Icon(
                                            if (sort == option) Icons.Filled.Check else Icons.Filled.Sort,
                                            null,
                                            tint = if (sort == option) MaterialTheme.colorScheme.primary else muted(),
                                        )
                                    },
                                    onClick = { actionsOpen = false; vibrate(context); sortName = option.name },
                                )
                            }
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Text(if (english) "Locations" else "لوکیشن‌ها", color = muted(), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                OutlinedTextField(
                    value = query, onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth().semantics {
                        contentDescription = if (english) "Search servers" else "جست‌وجوی سرور"
                    },
                    singleLine = true, shape = XnetPillShape, colors = xnetFieldColors(),
                    placeholder = { Text(if (english) "Search servers..." else "جستجوی سرور...", fontSize = 13.sp) },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(20.dp)) },
                    trailingIcon = if (query.isNotEmpty()) {
                        {
                            IconButton(onClick = { query = "" }, modifier = Modifier.size(48.dp)) {
                                Icon(Icons.Filled.Close, contentDescription = if (english) "Clear search" else "پاک‌کردن جست‌وجو", modifier = Modifier.size(18.dp))
                            }
                        }
                                    } else {
                    {
                        IconButton(onClick = { vibrate(context); actionsOpen = true }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Filled.Tune, contentDescription = if (english) "Filter and sort" else "فیلتر و مرتبسازی", modifier = Modifier.size(20.dp))
                        }
                    }
                },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                )
            ServerFilterChipsRow(filter = filter, english = english, onSelect = { filterName = it.name })
            }
        }
        item(key = "auto_connection", contentType = "action") {
            AutoConnectionCard(
                english = english, selected = ui.selectedConfigId < 0,
                active = connectedId != null && ui.selectedConfigId < 0,
                viaName = connectedConfig?.location?.title,
            pingMs = autoPingMs,
            loadPercent = autoLoadPercent,
                cardSurface = serversCardSurface,
            ) { onSelect(-1) }
        }
        itemsIndexed(
            items = visibleServers,
            key = { _, item -> item.key },
            contentType = { _, _ -> "server" },
        ) { _, item ->
            val c = item.config
            val key = item.key
            val probed = pingResults[key]
            val loc = item.location
            // Stable row callbacks: a ping/selection tick does not allocate
            // fresh lambdas for every visible row or defeat row skipping.
            val rowSelect = remember(key) { { latestSelect.value(c.id) } }
            val rowDelete = remember(key) { { latestDelete.value(c.id) } }
            val rowFavorite = remember(key, favorites) { { toggleFavorite(item) } }
            ServerRow(
                flag = loc.flag,
                title = loc.title,
                sub = loc.subtitle,
                selected = ui.selectedConfigId == c.id,
                connectedLabel = if (connectedId == c.id) (if (english) "Connected" else "متصل") else null,
                pingText = when {
                    probed != null && probed > 0 -> "${localNum(probed, english)} ms"
                    probed != null -> if (english) "No reply" else "بدون پاسخ"
                    pinging && key in pingTargets -> "…"
                    connectedId == c.id -> pingMs?.let { "${localNum(it, english)} ms" }
                    else -> null
                },
                selectedLabel = if (english) "SELECTED" else "انتخاب‌شده",
                spaced = english, english = english,
                deletable = c.id in ui.manualConfigIds,
                onDelete = rowDelete,
                loadPercent = c.loadPercent,
                favorite = isFavorite(item),
                onToggleFavorite = rowFavorite,
                active = active,
                onClick = rowSelect,
            )
        }
        if (preparedServers.ready && preparedItems.isNotEmpty() && visibleServers.isEmpty()) {
            item(key = "servers_no_match", contentType = "empty_state") {
                Text(
                    if (english) "No server matches your search." else "سروری با این جست‌وجو پیدا نشد.",
                    color = muted(), fontSize = 13.sp,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    textAlign = TextAlign.Center,
                )
            }
        }
        if (!preparedServers.ready && preparedItems.isEmpty()) {
            item(key = "servers_preparing", contentType = "loading") {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 18.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(if (english) "Preparing servers…" else "در حال آماده‌سازی سرورها…", color = muted(), fontSize = 13.sp)
                }
            }
        }
        if (preparedServers.ready && preparedItems.isEmpty()) item(key = "servers_empty", contentType = "empty_state") {
            ServersEmptyState(ui.blockMessage, english, refreshing = ui.isRefreshing, onRefresh = { vibrate(context); onRefresh() })
        }
    }
}

/**
 * Shared compact action-card geometry for the server screen.
 * The actions remain separate so each keeps its original callback and state behavior.
 */
@Composable
private fun RefreshAccountCard(english: Boolean, loading: Boolean = false, cardSurface: Color, onClick: () -> Unit) {
    val reducedMotion = rememberReducedMotion()
    val shape = CornerShapeLg
    val transition = rememberInfiniteTransition(label = "refreshAccountIcon")
    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(850, easing = LinearEasing)),
        label = "refreshLoadingRotation",
    )
    ServerActionSurface(
        cardSurface = cardSurface,
        shape = shape,
        enabled = !loading,
        onClick = onClick,
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = if (LocalXnetCompact.current) 50.dp else 56.dp).padding(horizontal = if (LocalXnetCompact.current) 12.dp else 14.dp, vertical = if (LocalXnetCompact.current) 8.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ServerActionIcon(Icons.Filled.Refresh, loading = loading, rotation = if (loading && !reducedMotion) rotation else 0f)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    if (loading) (if (english) "Refreshing account…" else "در حال به‌روزرسانی حساب…")
                    else if (english) "Refresh account" else "به‌روزرسانی حساب",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (loading) (if (english) "Please wait…" else "لطفاً صبر کنید…")
                    else if (english) "Get the latest account information" else "دریافت آخرین اطلاعات حساب",
                    color = muted(),
                    fontSize = 11.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (loading) {
                CircularProgressIndicator(Modifier.size(19.dp), color = MaterialTheme.colorScheme.primary, strokeWidth = 2.dp)
            } else {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = muted(), modifier = Modifier.size(21.dp))
            }
        }
    }
}

@Composable
private fun AddLinkCard(english: Boolean, cardSurface: Color, onClick: () -> Unit) {
    ServerActionSurface(cardSurface = cardSurface, onClick = onClick) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = if (LocalXnetCompact.current) 50.dp else 56.dp).padding(horizontal = if (LocalXnetCompact.current) 12.dp else 14.dp, vertical = if (LocalXnetCompact.current) 8.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ServerActionIcon(Icons.Filled.AddLink)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(if (english) "Add subscription link" else "افزودن لینک اشتراک", color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(if (english) "Import a link to add servers" else "با وارد کردن لینک، سرورها را اضافه کنید", color = muted(), fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = muted(), modifier = Modifier.size(21.dp))
        }
    }
}

@Composable
private fun AutoConnectionCard(english: Boolean, selected: Boolean, active: Boolean, viaName: String?, cardSurface: Color, pingMs: Long? = null, loadPercent: Double? = null, onClick: () -> Unit) {
    val context = LocalContext.current
    val status = when {
        active -> if (english) "ACTIVE" else "فعال"
        selected -> if (english) "ENABLED" else "فعال"
        else -> if (english) "OFF" else "خاموش"
    }
    val statusTint = if (selected || active) okText() else muted()
    ServerActionSurface(
        cardSurface = cardSurface,
        contentDescription = if (english) "Auto select" else "انتخاب خودکار",
        stateDescription = status,
        selected = selected,
        glowBorder = BorderStroke(
            1.5.dp,
            Brush.linearGradient(listOf(Color(0xFF22D3EE), XnetConnected)),
        ),
        onClick = { vibrate(context); onClick() },
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = if (LocalXnetCompact.current) 50.dp else 56.dp).padding(horizontal = if (LocalXnetCompact.current) 12.dp else 14.dp, vertical = if (LocalXnetCompact.current) 8.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ServerActionIcon(Icons.Filled.Bolt, selected = selected || active)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(if (english) "Auto select" else "انتخاب خودکار", color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    when {
                        active && !viaName.isNullOrBlank() -> if (english) "Connected through $viaName" else "متصل از طریق $viaName"

                        else -> if (english) "Fastest smart server" else "سریع‌ترین سرور هوشمند"
                    },
                    color = muted(), fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (pingMs != null) {
                    Box(
                        Modifier
                            .background(XnetConnected.copy(alpha = 0.16f), XnetPillShape)
                            .border(1.dp, XnetConnected.copy(alpha = 0.45f), XnetPillShape)
                            .padding(horizontal = 9.dp, vertical = 3.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "${localNum(pingMs, english)} ms",
                            color = XnetConnected, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                        )
                    }
                }
                if (loadPercent != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(Icons.Filled.SignalCellularAlt, null, tint = XnetConnected, modifier = Modifier.size(14.dp))
                        Text(
                            if (english) "Load: ${localNum(Math.round(loadPercent).toInt(), english)}%" else "بار: ${localNum(Math.round(loadPercent).toInt(), english)}٪",
                            color = muted(), fontSize = 11.sp, maxLines = 1,
                        )
                    }
                }
            }
            Box(Modifier.size(8.dp).clip(CircleShape).background(statusTint))
        }
    }
}

@Composable
private fun ServerActionSurface(
    cardSurface: Color,
    shape: RoundedCornerShape = CornerShapeLg,
    enabled: Boolean = true,
    contentDescription: String? = null,
    stateDescription: String? = null,
    selected: Boolean? = null,
    glowBorder: BorderStroke? = null,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(shape)
            .semantics(mergeDescendants = true) {
                if (contentDescription != null) this.contentDescription = contentDescription
                if (stateDescription != null) this.stateDescription = stateDescription
                if (selected != null) this.selected = selected
            }
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        shape = shape,
        color = cardSurface,
                border = glowBorder ?: BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 0.dp,
    ) { content() }
}

@Composable
private fun ServerActionIcon(
    icon: ImageVector,
    loading: Boolean = false,
    rotation: Float = 0f,
    selected: Boolean = false,
) {
    val accent = MaterialTheme.colorScheme.primary
    Box(
        Modifier.size(if (LocalXnetCompact.current) 36.dp else 40.dp).clip(CornerShapeSm)
            .background(accent.copy(alpha = if (selected) .18f else .10f))
            .border(1.dp, accent.copy(alpha = .24f), CornerShapeSm),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = accent, modifier = Modifier.size(21.dp).graphicsLayer { rotationZ = rotation })
    }
}

/** Empty list: error card when the backend sent a blockMessage, otherwise the neutral empty state.
 * Always offers a way out (audit 15): refresh the account or contact support. */
@Composable
private fun ServersEmptyState(blockMessage: String?, english: Boolean, refreshing: Boolean = false, onRefresh: () -> Unit = {}) {
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    val isError = blockMessage != null
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().clip(CornerShapeLg)
            .background(if (isError) scheme.error.copy(alpha = 0.10f) else scheme.surfaceContainerHigh)
            .border(1.dp, if (isError) scheme.error.copy(alpha = 0.45f) else scheme.outlineVariant, CornerShapeLg)
            .padding(if (LocalXnetCompact.current) 18.dp else 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(if (LocalXnetCompact.current) 56.dp else 64.dp).clip(CircleShape)
                .background(if (isError) scheme.error.copy(alpha = 0.14f) else scheme.surfaceContainerHighest)
                .border(1.dp, if (isError) scheme.error.copy(alpha = 0.45f) else scheme.outlineVariant, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (isError) Icons.Filled.Warning else Icons.Filled.CloudOff, null,
                tint = if (isError) scheme.error else scheme.primary, modifier = Modifier.size(30.dp),
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            blockMessage ?: if (english) "No server available yet" else "فعلاً سروری در دسترس نیست",
            color = if (isError) scheme.error else scheme.onSurface,
            fontSize = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            if (english) "Refresh your account, or message support if it stays empty."
            else "حساب را به‌روزرسانی کن؛ اگر باز هم خالی بود به پشتیبانی پیام بده.",
            color = muted(), fontSize = 12.sp, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = onRefresh,
            enabled = !refreshing,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            shape = XnetPillShape,
        ) {
            if (refreshing) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = scheme.onPrimary)
                Spacer(Modifier.width(8.dp))
            } else {
                Icon(Icons.Filled.Refresh, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(
                if (refreshing) (if (english) "Refreshing…" else "در حال به‌روزرسانی…")
                else if (english) "Update account" else "به‌روزرسانی حساب",
                fontWeight = FontWeight.Bold, maxLines = 2, textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = { uriHandler.openUri("https://t.me/${SUPPORT_TELEGRAM.removePrefix("@")}") },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            shape = XnetPillShape,
            colors = ButtonDefaults.buttonColors(containerColor = scheme.surfaceContainerHighest, contentColor = scheme.onSurface),
        ) {
            Icon(Icons.Filled.Send, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                if (english) "Support $SUPPORT_TELEGRAM" else "پشتیبانی $SUPPORT_TELEGRAM",
                fontWeight = FontWeight.Bold, maxLines = 2, textAlign = TextAlign.Center,
            )
        }
    }
}

private fun flagOf(country: String): String {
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
    connectedLabel: String? = null, pingText: String? = null, loadPercent: Double? = null,
    selectedLabel: String? = null, spaced: Boolean = false,
    english: Boolean = false, deletable: Boolean = false,
    onDelete: () -> Unit = {},
    favorite: Boolean = false,
    onToggleFavorite: (() -> Unit)? = null,
    active: Boolean = true,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val connected = connectedLabel != null
    // Drag the card left to reveal a fixed delete action on the physical right.
    val revealWidth = 68.dp
    val revealPx = with(androidx.compose.ui.platform.LocalDensity.current) { revealWidth.toPx() }
    var swipeOffset by remember { mutableFloatStateOf(0f) }
    val swipeScope = rememberCoroutineScope()
    var settleJob by remember { mutableStateOf<Job?>(null) }
    val dragState = androidx.compose.foundation.gestures.rememberDraggableState { delta ->
        settleJob?.cancel()
        swipeOffset = (swipeOffset + delta).coerceIn(-revealPx, 0f)
    }
    fun settleSwipe(target: Float) {
        settleJob?.cancel()
        settleJob = swipeScope.launch {
            animate(
                initialValue = swipeOffset,
                targetValue = target,
                animationSpec = tween(220),
            ) { value, _ -> swipeOffset = value }
        }
    }
    val deleteIconProgress by animateFloatAsState(
        targetValue = (swipeOffset / -revealPx).coerceIn(0f, 1f),
        animationSpec = tween(110),
        label = "deleteIconReveal",
    )
    var confirmDelete by remember { mutableStateOf(false) }
    LaunchedEffect(active) { if (!active) confirmDelete = false }
    val accent = if (connected) XnetConnected else scheme.primary
    val cardSurface = when {
        connected -> XnetConnected.copy(alpha = if (isDarkTheme()) 0.16f else 0.10f)
        selected -> scheme.surfaceContainerHighest
        else -> scheme.surfaceContainerHigh
    }
    val cardBorder = when {
        connected -> XnetConnected
        selected -> scheme.primary
        else -> XnetTransparent
    }

    val cardShape = CornerShapeLg
    Box(
        Modifier.fillMaxWidth().heightIn(min = if (LocalXnetCompact.current) 64.dp else 72.dp)
            .clip(cardShape)
            .background(cardSurface)
            .border(1.dp, cardBorder.copy(alpha = .9f), cardShape)
    ) {
        // Solid delete action stays pinned to the physical right edge while the row slides left.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            if (deletable) {
                // Hidden until swiped open: no touch target and no semantics node
                // while covered, so TalkBack cannot activate an invisible delete.
                val deleteRevealed = swipeOffset <= -revealPx * 0.5f
                Box(
                    Modifier.fillMaxSize().background(Bad)
                        .then(if (deleteRevealed) Modifier else Modifier.clearAndSetSemantics {}),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    Box(
                        Modifier.width(revealWidth).fillMaxHeight().heightIn(min = 48.dp)
                            .clickable(
                                enabled = deleteRevealed,
                                role = Role.Button,
                                onClickLabel = if (english) "Delete $title" else "حذف $title",
                            ) { confirmDelete = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = if (english) "Delete" else "حذف",
                            tint = XnetWhite,
                            modifier = Modifier.size(25.dp).scale(0.72f + 0.28f * deleteIconProgress),
                        )
                    }
                }
            }

            // Physical Muse layout in both languages: star + ping left,
            // aligned city/country column, flag at the right edge.
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(
                Modifier.fillMaxWidth()
                    .graphicsLayer { translationX = swipeOffset }
                    .then(
                        if (deletable) {
                            Modifier.draggable(
                                orientation = androidx.compose.foundation.gestures.Orientation.Horizontal,
                                state = dragState,
                                onDragStarted = { settleJob?.cancel() },
                                onDragStopped = { velocity ->
                                    val reveal = swipeOffset <= -revealPx * 0.35f || velocity < -700f
                                    settleSwipe(if (reveal) -revealPx else 0f)
                                },
                            )
                        } else Modifier
                    )
                    .background(cardSurface)
                    .semantics(mergeDescendants = true) {
                        contentDescription = title
                        stateDescription = listOfNotNull(
                            sub.takeIf { it.isNotBlank() },
                            connectedLabel,
                        pingText,
                        loadPercent?.let { if (english) "Load ${localNum(Math.round(it).toInt(), english)}%" else "بارگذاری: ${localNum(Math.round(it).toInt(), english)}٪" },
                        ).joinToString(" · ")
                    }
                    .selectable(
                        selected = selected,
                        role = Role.RadioButton,
                        onClick = {
                            if (swipeOffset < -revealPx * 0.25f) settleSwipe(0f)
                            else { vibrate(context); onClick() }
                        },
                    )
                    .padding(start = if (onToggleFavorite != null) 52.dp else 14.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                            Column(
                modifier = Modifier.width(84.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                val pingOk = pingText != null && pingText.trim().endsWith("ms")
                if (pingOk) {
                    Box(
                        Modifier
                            .background(XnetConnected.copy(alpha = 0.16f), XnetPillShape)
                            .border(1.dp, XnetConnected.copy(alpha = 0.45f), XnetPillShape)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            pingText?.trim().orEmpty(),
                            color = XnetConnected, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                            maxLines = 1, softWrap = false,
                        )
                    }
                } else if (pingText != null) {
                    Text(
                        pingText.trim(),
                        color = if (connected) accent else muted(),
                        fontSize = 12.sp, fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Left, maxLines = 1, softWrap = false,
                    )
                }
                if (loadPercent != null) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Box(
                            Modifier.fillMaxWidth().height(4.dp)
                                .clip(XnetPillShape)
                                .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth((loadPercent / 100.0).toFloat().coerceIn(0f, 1f))
                                    .height(4.dp)
                                    .clip(XnetPillShape)
                                    .background(XnetConnected),
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            Icon(Icons.Filled.SignalCellularAlt, null, tint = muted(), modifier = Modifier.size(12.dp))
                            Text(
                                if (english) "Load: ${localNum(Math.round(loadPercent).toInt(), english)}%" else "بارگذاری: ${localNum(Math.round(loadPercent).toInt(), english)}٪",
                                color = muted(), fontSize = 10.sp, maxLines = 1, softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
                Column(
                    Modifier.weight(1f).padding(horizontal = 8.dp),
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        title,
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Right, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        listOfNotNull(sub.takeIf { it.isNotBlank() }, connectedLabel).joinToString(" · "),
                        modifier = Modifier.fillMaxWidth(),
                        color = if (connected) accent else muted(),
                        fontSize = 11.sp, lineHeight = 14.sp,
                        textAlign = TextAlign.Right, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest).border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape), contentAlignment = Alignment.Center) {
                    if (flag == "🌐") Icon(Icons.Filled.Language, null, tint = muted(), modifier = Modifier.size(24.dp))
                    else Text(flag, fontSize = 25.sp, lineHeight = 29.sp, maxLines = 1)
                }
            }
            }
        }
        // Sibling overlay (not inside the merged-semantics row) so TalkBack can
        // reach it as its own button; slides with the row during delete-swipe.
        if (onToggleFavorite != null) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            IconButton(
                onClick = { vibrate(context); onToggleFavorite() },
                modifier = Modifier.align(Alignment.CenterStart)
                    .padding(start = 2.dp)
                    .size(48.dp)
                    .graphicsLayer { translationX = swipeOffset },
            ) {
                Icon(
                    if (favorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                    contentDescription = if (favorite) {
                        if (english) "Remove $title from favorites" else "حذف $title از علاقه‌مندی‌ها"
                    } else {
                        if (english) "Add $title to favorites" else "افزودن $title به علاقه‌مندی‌ها"
                    },
                    tint = if (favorite) MaterialTheme.colorScheme.primary else muted().copy(alpha = .75f),
                    modifier = Modifier.size(24.dp),
                )
            }
            }
        }
    }
    Spacer(Modifier.height(1.dp))

    if (confirmDelete) {
        XnetDialog(
            title = if (english) "Delete personal config?" else "حذف کانفیگ شخصی؟",
            confirmText = if (english) "Delete" else "حذف",
            confirmColor = Bad,
            onConfirm = { confirmDelete = false; onDelete() },
            dismissText = if (english) "Cancel" else "انصراف",
            onDismiss = { confirmDelete = false },
            icon = { Icon(Icons.Filled.DeleteOutline, null, tint = badText()) },
        ) {
            Text(
                if (english) "This removes the imported config from this device only."
                else "این کانفیگ فقط از همین گوشی حذف می‌شود و به حساب مرکزی دست زده نمی‌شود.",
                maxLines = 4,
            )
        }
    }
}

// ---------------------------------------------------------------------------------- account
@Composable
internal fun AccountScreen(
    acc: Account?,
    english: Boolean,
    darkMode: Boolean,
    onLanguageChange: (Boolean) -> Unit,
    onDarkModeChange: (Boolean) -> Unit,
    guestMode: Boolean = false,
    onOpenLogin: () -> Unit = {},
    onLogout: () -> Unit,
    supportTelegram: String = "@rahmani208",
    password: String? = null,
    usernameFallback: String? = null,
    destination: AccountDestination? = null,
    destinationRequest: Long = 0L,
    onDestinationHandled: (Long) -> Unit = {},
    active: Boolean = true,
) {
    var confirm by remember { mutableStateOf(false) }
    LaunchedEffect(active) { if (!active) confirm = false }
    val context = LocalContext.current
    val accountListState = rememberLazyListState()
    val compact = LocalXnetCompact.current
    LaunchedEffect(active, destination, destinationRequest) {
        if (active && destination != null) {
            // Let the drawer finish closing and the retained page spring in,
            // then reveal the VPN settings card that owns all three targets.
            delay(380)
            accountListState.animateScrollToItem(4)
        }
    }

    LazyColumn(
        state = accountListState,
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(horizontal = if (compact) 14.dp else 16.dp, vertical = if (compact) 12.dp else 18.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp),
    ) {
        item(key = "account_heading", contentType = "heading") {
            Text(if (english) "Account & subscription" else "حساب و اشتراک", fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
        }
        if (acc != null) {
            item(key = "subscription_panel", contentType = "card") { SubscriptionPanel(acc, password, english, active) }
        } else {
            item(key = "account_fallback", contentType = "card") {
                AccountIdentityFallback(usernameFallback, english, onOpenLogin, guestMode)
            }
        }

        item(key = "settings_heading", contentType = "heading") {
            Text(if (english) "Settings" else "تنظیمات", fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(top = 6.dp))
        }
        item(key = "account_settings", contentType = "card") {
            AccountSettingsCard {
                SettingRow(icon = if (darkMode) Icons.Filled.DarkMode else Icons.Filled.LightMode, title = if (english) "Dark mode" else "حالت تاریک", subtitle = if (english) "Premium dark interface" else "ظاهر تیره و حرفه‌ای") {
                    Switch(
                        checked = darkMode, onCheckedChange = { vibrate(context); onDarkModeChange(it) },
                        modifier = Modifier.semantics {
                            contentDescription = if (english) "Dark mode" else "حالت تاریک"
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = MaterialTheme.colorScheme.onPrimary, checkedTrackColor = MaterialTheme.colorScheme.primary,
                            uncheckedThumbColor = muted(), uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant, uncheckedBorderColor = MaterialTheme.colorScheme.outline,
                        ),
                    )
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
                SettingRow(icon = Icons.Filled.Code, title = if (english) "Developer" else "توسعه‌دهنده") {
                    Text(DEVELOPER_NAME, fontWeight = FontWeight.Bold)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingRow(
                    icon = Icons.Filled.Info,
                    title = if (english) "App version" else "نسخهٔ برنامه",
                    subtitle = if (english) "Installed application version" else "شماره نسخه نصب‌شده",
                ) {
                    Text(
                        com.milad.vpn.BuildConfig.VERSION_NAME,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                    )
                }
            }
        }

        item(key = "vpn_settings", contentType = "card") {
            VpnSettingsCard(
                english = english,
                active = active,
                destination = destination,
                destinationRequest = destinationRequest,
                onDestinationHandled = onDestinationHandled,
            )
        }

        item(key = "support_card", contentType = "card") {
            SupportCard(english)
        }

        if (!guestMode) {
            item(key = "logout_card", contentType = "card") {
                AccountSettingsCard {
                    HorizontalDivider(
                        Modifier.padding(start = 54.dp),
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f),
                    )
                    AccountActionRow(
                        icon = Icons.AutoMirrored.Filled.Logout,
                        title = if (english) "Sign out" else "خروج از حساب",
                        subtitle = if (english) "Remove this account from this device" else "خروج امن از این دستگاه",
                        tint = badText(),
                        onClick = { vibrate(context); confirm = true },
                    )
                }
            }
        }
        item(key = "account_bottom_space", contentType = "spacer") { Spacer(Modifier.height(8.dp)) }
    }

    if (confirm) {
        XnetDialog(
            title = if (english) "Sign out?" else "خروج از حساب؟",
            confirmText = if (english) "Sign out" else "خروج",
            confirmColor = Bad,
            onConfirm = { confirm = false; vibrate(context); onLogout() },
            dismissText = if (english) "Cancel" else "انصراف",
            onDismiss = { confirm = false; vibrate(context) },
            icon = { Icon(Icons.AutoMirrored.Filled.Logout, null, tint = badText()) },
        ) {
            Text(
                if (english) "The VPN will disconnect and this device will return to the login screen. Saved personal configs stay available."
                else "اتصال قطع می‌شود و به صفحه ورود برمی‌گردید؛ کانفیگ‌های شخصی ذخیره‌شده باقی می‌مانند.",
            )
        }
    }
}

@Composable
private fun AccountScreenHeader(english: Boolean) {
    Row(Modifier.fillMaxWidth().padding(bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(if (english) "IDENTITY" else "هویت کاربر", color = MaterialTheme.colorScheme.onSurface, fontSize = if (LocalXnetCompact.current && androidx.compose.ui.platform.LocalDensity.current.fontScale < 1.15f) 18.sp else 20.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = if (english) 3.2.sp else 0.sp)
            Text(if (english) "Your secure XNET profile" else "پروفایل امن XNET شما", color = muted(), fontSize = 12.sp)
        }
        XnetLogo(size = 42.dp, borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
    }
}

@Composable
private fun AccountSettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = CardShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 1.dp,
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
            .heightIn(min = if (LocalXnetCompact.current) 60.dp else 66.dp)
            .clip(CornerShapeMd)
            .semantics(mergeDescendants = true) { contentDescription = title; stateDescription = subtitle }
            .clickable(role = Role.Button, onClickLabel = title, onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(19.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
            Text(subtitle, fontSize = 12.sp, color = muted(), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = muted())
    }
}


// ------------------------------------------------------------------ VPN settings card
private data class InstalledApp(val label: String, val packageName: String)

/** Sanitized diagnostics: app/device/split summary + local event trail. No secrets, configs or links. */
private fun buildDiagnosticsReport(english: Boolean, splitMode: String, splitAppCount: Int, autoConnect: Boolean): String {
    val lines = Repository.session.diagnostics().map { line ->
        line
            .replace(Regex("(?i)(vless|vmess|trojan|ss)://\\S+"), "[redacted]")
            .replace(Regex("[A-Za-z0-9_\\-]{24,}"), "[redacted]")
            .take(200)
    }
    return buildString {
        appendLine("XNET diagnostics")
        appendLine("App: ${com.milad.vpn.BuildConfig.VERSION_NAME} (${com.milad.vpn.BuildConfig.VERSION_CODE})")
        appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
        appendLine("Auto-connect on launch: $autoConnect")
        appendLine("Split tunneling: $splitMode ($splitAppCount apps)")
        appendLine("Support: https://t.me/${SUPPORT_TELEGRAM.removePrefix("@")}")
        appendLine("Channel: https://t.me/xnet3")
        appendLine(if (english) "Recent events:" else "رویدادهای اخیر:")
        if (lines.isEmpty()) appendLine("-") else lines.forEach { appendLine(it) }
    }.trim()
}

@Composable
private fun VpnSettingsCard(
    english: Boolean,
    active: Boolean = true,
    destination: AccountDestination? = null,
    destinationRequest: Long = 0L,
    onDestinationHandled: (Long) -> Unit = {},
) {
    val context = LocalContext.current
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var autoConnect by remember { mutableStateOf(Repository.session.autoConnectOnLaunch) }
    var splitMode by remember {
        mutableStateOf(
            Repository.session.splitTunnelMode.takeIf { it in setOf("all", "bypass_selected", "only_selected") } ?: "all",
        )
    }
    var splitPackages by remember { mutableStateOf(Repository.session.splitTunnelPackages) }
    var splitHighlighted by remember { mutableStateOf(false) }
    var showAppPicker by remember { mutableStateOf(false) }
    var showPrivacy by remember { mutableStateOf(false) }
    var diagnosticsCopied by remember { mutableStateOf(false) }
    var updateChecking by remember { mutableStateOf(false) }
    var updateInfo by remember { mutableStateOf<AppVersionInfo?>(null) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var updateUpToDate by remember { mutableStateOf(false) }
    var updateError by remember { mutableStateOf<String?>(null) }
    var updateDownloading by remember { mutableStateOf(false) }
    var updateDownloadedBytes by remember { mutableLongStateOf(0L) }
    var updateTotalBytes by remember { mutableLongStateOf(0L) }
    var updateReadyPath by remember { mutableStateOf<String?>(null) }
    var updateJob by remember { mutableStateOf<Job?>(null) }
    val latestActive = rememberUpdatedState(active)
    LaunchedEffect(active) {
        if (!active) {
            showAppPicker = false
            showPrivacy = false
            showUpdateDialog = false
        }
    }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, updateReadyPath) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            val path = updateReadyPath
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME && path != null && AppUpdater.canInstall(context)) {
                if (AppUpdater.launchInstaller(context, java.io.File(path))) {
                    updateReadyPath = null
                    showUpdateDialog = false
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    fun checkAppUpdate() {
        if (updateChecking || updateDownloading) return
        updateChecking = true
        updateError = null
        updateUpToDate = false
        scope.launch {
            try {
                val info = Repository.api.appVersion()
                if (info.latestVersionCode <= 0) {
                    updateError = if (english) "Update source is not configured yet." else "منبع بروزرسانی هنوز در پنل تنظیم نشده است."
                    showUpdateDialog = latestActive.value
                } else if (info.isNewerThan(com.milad.vpn.BuildConfig.VERSION_CODE)) {
                    updateInfo = info
                    showUpdateDialog = latestActive.value
                    Repository.session.appendDiagnostic("app_update_available code=${info.latestVersionCode}")
                } else {
                    updateInfo = null
                    updateUpToDate = true
                    showUpdateDialog = latestActive.value
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                updateError = if (english) {
                    "Could not check for an app update. Check your internet and try again."
                } else {
                    "بررسی بروزرسانی اپ انجام نشد. اینترنت را بررسی و دوباره تلاش کنید."
                }
                showUpdateDialog = latestActive.value
                Repository.session.appendDiagnostic("app_update_check_failed")
            } finally {
                updateChecking = false
            }
        }
    }
    fun downloadAppUpdate() {
        val info = updateInfo ?: return
        if (updateDownloading) return
        updateDownloading = true
        updateError = null
        updateDownloadedBytes = 0L
        updateTotalBytes = info.artifactFor(Build.SUPPORTED_ABIS.toList())?.second?.sizeBytes ?: 0L
        updateJob = scope.launch {
            try {
                val apk = AppUpdater.downloadAndVerify(
                    context = context,
                    info = info,
                    installedVersionCode = com.milad.vpn.BuildConfig.VERSION_CODE,
                ) { downloaded, total ->
                    updateDownloadedBytes = downloaded
                    if (total > 0) updateTotalBytes = total
                }
                updateReadyPath = apk.absolutePath
                Repository.session.appendDiagnostic("app_update_download_verified code=${info.latestVersionCode}")
                if (AppUpdater.canInstall(context)) {
                    if (AppUpdater.launchInstaller(context, apk)) {
                        updateReadyPath = null
                        showUpdateDialog = false
                    } else {
                        updateError = if (english) "Android installer could not be opened." else "نصب‌کننده اندروید باز نشد."
                    }
                }
            } catch (e: CancellationException) {
                updateError = if (english) "Download cancelled." else "دانلود بروزرسانی لغو شد."
            } catch (e: AppUpdateException) {
                updateError = e.message
                Repository.session.appendDiagnostic("app_update_failed code=${e.code}")
            } catch (_: Exception) {
                updateError = if (english) "App update failed. Try again." else "بروزرسانی اپ ناموفق بود. دوباره تلاش کنید."
                Repository.session.appendDiagnostic("app_update_failed")
            } finally {
                updateDownloading = false
                updateJob = null
            }
        }
    }

    LaunchedEffect(active, destination, destinationRequest) {
        if (!active || destination == null) return@LaunchedEffect
        delay(520)
        when (destination) {
            AccountDestination.SPLIT_TUNNEL -> {
                splitHighlighted = true
                delay(1_800)
                splitHighlighted = false
            }
            AccountDestination.PRIVACY -> {
                Repository.session.onboardingSeen = true
                showPrivacy = true
            }
            AccountDestination.APP_UPDATE -> {
                if (updateInfo != null || updateUpToDate || updateError != null) {
                    showUpdateDialog = true
                } else {
                    checkAppUpdate()
                }
            }
        }
        onDestinationHandled(destinationRequest)
    }

    AccountSettingsCard {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(if (english) "VPN settings" else "تنظیمات VPN", fontWeight = FontWeight.ExtraBold, fontSize = 14.5.sp)
                Text(
                    if (english) "Connection behaviour on this device" else "رفتار اتصال روی همین گوشی",
                    color = muted(), fontSize = 12.sp,
                )
            }
            Icon(Icons.Filled.VpnLock, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        SettingRow(
            icon = Icons.Filled.Bolt,
            title = if (english) "Auto-connect on launch" else "اتصال خودکار هنگام بازشدن",
            subtitle = if (english) "Connect when XNET opens" else "با بازشدن XNET خودکار وصل شود",
        ) {
            Switch(
                checked = autoConnect,
                onCheckedChange = { value ->
                    vibrate(context)
                    autoConnect = value
                    Repository.session.autoConnectOnLaunch = value
                },
                modifier = Modifier.semantics {
                    contentDescription = if (english) "Auto-connect on launch" else "اتصال خودکار هنگام بازشدن برنامه"
                },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = MaterialTheme.colorScheme.onPrimary, checkedTrackColor = MaterialTheme.colorScheme.primary,
                    uncheckedThumbColor = muted(), uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant, uncheckedBorderColor = MaterialTheme.colorScheme.outline,
                ),
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Column(
            Modifier
                .fillMaxWidth()
                .clip(CornerShapeMd)
                .background(
                    if (splitHighlighted) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                    else XnetTransparent,
                )
                .padding(horizontal = if (splitHighlighted) 8.dp else 0.dp),
        ) {
        SettingRow(
            icon = Icons.Filled.CallSplit,
            title = if (english) "Split tunneling" else "تفکیک ترافیک برنامه‌ها",
            subtitle = when (splitMode) {
                "bypass_selected" -> if (english) "Selected apps bypass the VPN" else "برنامه‌های انتخابی بدون VPN کار می‌کنند"
                "only_selected" -> if (english) "Only selected apps use the VPN" else "فقط برنامه‌های انتخابی از VPN استفاده می‌کنند"
                else -> if (english) "All apps use the VPN" else "همهٔ برنامه‌ها از VPN استفاده می‌کنند"
            },
        ) {
            if (splitMode != "all") {
                Text(
                    localNum(splitPackages.size, english),
                    color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, fontSize = 13.sp,
                )
            }
        }
        Segmented(
            options = if (english) listOf("All", "Bypass", "Only these") else listOf("همه", "بدون VPN", "فقط این‌ها"),
            selected = when (splitMode) { "bypass_selected" -> 1; "only_selected" -> 2; else -> 0 },
            onSelect = { index ->
                vibrate(context)
                splitMode = when (index) { 1 -> "bypass_selected"; 2 -> "only_selected"; else -> "all" }
                Repository.session.splitTunnelMode = splitMode
                AppVpnService.reload(context)
            },
            height = 48.dp,
            fillWidth = true,
        )
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = { vibrate(context); showAppPicker = true },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            shape = XnetPillShape,
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest, contentColor = MaterialTheme.colorScheme.onSurface),
        ) {
            Icon(Icons.Filled.Apps, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                if (english) "Choose apps (${localNum(splitPackages.size, english)} selected)"
                else "انتخاب برنامه‌ها (${localNum(splitPackages.size, english)} انتخاب‌شده)",
                fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1,
            )
        }
        Text(
            if (english) "Changing split tunneling briefly reconnects the VPN to apply it."
else "با تغییر تفکیک ترافیک، برای اعمال آن اتصال VPN لحظه‌ای قطع و وصل می‌شود.",
            color = muted(), fontSize = 11.sp,
            modifier = Modifier.padding(top = 6.dp, bottom = 4.dp),
        )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        AccountActionRow(
            icon = Icons.Filled.Shield,
            title = if (english) "Always-on VPN / Kill switch" else "اتصال همیشگی / قطع اضطراری",
            subtitle = if (english) {
                "Enable Always-on VPN + “Block connections without VPN” for XNET"
            } else {
                "«VPN همیشه روشن» و «مسدودکردن بدون VPN» را برای XNET فعال کنید"
            },
            tint = MaterialTheme.colorScheme.primary,
            onClick = {
                vibrate(context)
                val opened = runCatching {
                    context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS))
                }.isSuccess || runCatching {
                    context.startActivity(Intent(Settings.ACTION_SETTINGS))
                }.isSuccess
                if (!opened) {
                    android.widget.Toast.makeText(
                        context,
                        if (english) "Could not open system VPN settings" else "تنظیمات VPN گوشی باز نشد",
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                }
            },
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        AccountActionRow(
            icon = Icons.Filled.BugReport,
            title = if (english) "Copy diagnostics for support" else "کپی گزارش عیب‌یابی برای پشتیبانی",
            subtitle = if (diagnosticsCopied) {
                if (english) "Copied — send it to $SUPPORT_TELEGRAM" else "کپی شد — برای $SUPPORT_TELEGRAM بفرستید"
            } else {
                if (english) "No password, config or token is included" else "رمز، کانفیگ یا توکنی در آن نیست"
            },
            tint = MaterialTheme.colorScheme.primary,
            onClick = {
                vibrate(context)
                copyToClipboard(
                    context, "XNET diagnostics",
                    buildDiagnosticsReport(english, splitMode, splitPackages.size, autoConnect),
                    sensitive = false, english = english,
                )
                diagnosticsCopied = true
                Repository.session.appendDiagnostic("diagnostics_copied")
            },
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        AccountActionRow(
            icon = Icons.Filled.PrivacyTip,
            title = if (english) "Privacy & getting started" else "حریم خصوصی و شروع کار",
            subtitle = if (english) "What XNET stores on this device" else "XNET چه چیزی روی این گوشی نگه می‌دارد",
            tint = MaterialTheme.colorScheme.primary,
            onClick = {
                vibrate(context)
                Repository.session.onboardingSeen = true
                showPrivacy = true
            },
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        AccountActionRow(
            icon = Icons.Filled.SystemUpdate,
            title = if (english) "App update" else "بروزرسانی اپ",
            subtitle = when {
                updateChecking -> if (english) "Checking for a new app version…" else "در حال بررسی نسخه جدید اپ…"
                updateDownloading -> if (english) "Downloading the new app version…" else "در حال دانلود نسخه جدید اپ…"
                updateInfo != null -> if (english) {
                    "Version ${updateInfo!!.latestVersion} is ready to download"
                } else {
                    "نسخهٔ ${updateInfo!!.latestVersion} آماده دانلود است"
                }
                updateUpToDate -> if (english) {
                    "Latest app version installed (${com.milad.vpn.BuildConfig.VERSION_NAME})"
                } else {
                    "آخرین نسخه اپ نصب است (${com.milad.vpn.BuildConfig.VERSION_NAME})"
                }
                updateError != null -> if (english) "Update failed — tap to retry" else "بروزرسانی ناموفق بود — برای تلاش دوباره لمس کنید"
                else -> if (english) {
                    "Installed app: ${com.milad.vpn.BuildConfig.VERSION_NAME} — not config refresh"
                } else {
                    "نسخه نصب‌شده اپ: ${com.milad.vpn.BuildConfig.VERSION_NAME} — جدا از بروزرسانی کانفیگ"
                }
            },
            tint = MaterialTheme.colorScheme.primary,
            onClick = {
                vibrate(context)
                if (updateInfo != null || updateUpToDate || updateError != null) showUpdateDialog = latestActive.value
                else checkAppUpdate()
            },
        )
    }

    if (showUpdateDialog) {
        val info = updateInfo
        val artifact = info?.artifactFor(Build.SUPPORTED_ABIS.toList())
        val progress = if (updateTotalBytes > 0) {
            (updateDownloadedBytes.toFloat() / updateTotalBytes.toFloat()).coerceIn(0f, 1f)
        } else null
        XnetDialog(
            title = if (english) "App update" else "بروزرسانی اپ",
            confirmText = when {
                updateDownloading -> if (english) "Cancel download" else "لغو دانلود"
                updateReadyPath != null && !AppUpdater.canInstall(context) ->
                    if (english) "Allow installs" else "اجازه نصب بده"
                info != null && artifact != null -> if (english) "Download & install" else "دانلود و نصب"
                info != null -> if (english) "Open @xnet3" else "باز کردن کانال"
                else -> if (english) "Check again" else "بررسی دوباره"
            },
            onConfirm = {
                when {
                    updateDownloading -> updateJob?.cancel()
                    updateReadyPath != null && !AppUpdater.canInstall(context) ->
                        AppUpdater.openInstallPermissionSettings(context)
                    info != null && artifact != null -> downloadAppUpdate()
                    info != null -> runCatching { uriHandler.openUri(info.channelUrl) }
                    else -> checkAppUpdate()
                }
            },
            dismissText = if (english) "Close" else "بستن",
            onDismiss = { if (!updateDownloading) showUpdateDialog = false },
            confirmEnabled = !updateChecking,
            icon = { Icon(Icons.Filled.SystemUpdate, null, tint = MaterialTheme.colorScheme.primary) },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (english) {
                        "This updates the XNET app itself. It does not refresh VPN configs."
                    } else {
                        "این دکمه خودِ اپ XNET را بروزرسانی می‌کند و با بروزرسانی کانفیگ‌ها فرق دارد."
                    },
                    fontSize = 13.sp,
                )
                Text(
                    if (english) {
                        "Installed: ${com.milad.vpn.BuildConfig.VERSION_NAME} (${com.milad.vpn.BuildConfig.VERSION_CODE})"
                    } else {
                        "نسخه نصب‌شده: ${com.milad.vpn.BuildConfig.VERSION_NAME} (${com.milad.vpn.BuildConfig.VERSION_CODE})"
                    },
                    fontSize = 13.sp,
                )
                when {
                    updateChecking -> Text(if (english) "Checking…" else "در حال بررسی…", fontSize = 13.sp)
                    updateDownloading -> {
                        if (progress != null) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                        else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(
                            if (progress != null) {
                                "${(progress * 100).toInt()}٪ — ${updateDownloadedBytes / 1024 / 1024} / ${updateTotalBytes / 1024 / 1024} MB"
                            } else if (english) "Downloading…" else "در حال دانلود…",
                            fontSize = 13.sp,
                        )
                    }
                    updateReadyPath != null -> Text(
                        if (english) {
                            "Download verified. Allow XNET to install apps, then Android will open the installer."
                        } else {
                            "دانلود بررسی شد. اجازه نصب از XNET را فعال کنید تا نصب‌کننده اندروید باز شود."
                        },
                        fontSize = 13.sp,
                    )
                    info != null -> {
                        Text(
                            if (english) "New version: ${info.latestVersion} (${info.latestVersionCode})"
                            else "نسخه جدید: ${info.latestVersion} (${info.latestVersionCode})",
                            fontWeight = FontWeight.Bold, fontSize = 14.sp,
                        )
                        if (info.notes.isNotBlank()) Text(info.notes, fontSize = 13.sp)
                        Text(
                            when {
                                artifact == null -> if (english) {
                                    "Direct APK download is not configured yet; use the channel for now."
                                } else {
                                    "لینک مستقیم APK هنوز در پنل تنظیم نشده؛ فعلاً از کانال دانلود کنید."
                                }
                                artifact.first == "lite" -> if (english) {
                                    "Lite APK will be downloaded for this arm64 phone."
                                } else {
                                    "برای این گوشی arm64 نسخه سبک دانلود می‌شود."
                                }
                                else -> if (english) "Universal APK will be downloaded for this phone."
                                else "برای این گوشی نسخه عمومی دانلود می‌شود."
                            },
                            fontSize = 13.sp,
                        )
                        if (artifact != null && artifact.second.sizeBytes > 0) {
                            Text(
                                if (english) "Size: ${artifact.second.sizeBytes / 1024 / 1024} MB"
                                else "حجم: ${artifact.second.sizeBytes / 1024 / 1024} مگابایت",
                                fontSize = 13.sp,
                            )
                        }
                        Text(
                            if (english) {
                                "After download, XNET verifies the file and Android asks you to confirm installation."
                            } else {
                                "بعد از دانلود، فایل بررسی می‌شود و اندروید برای نصب از شما تأیید می‌گیرد."
                            },
                            fontSize = 13.sp,
                        )
                    }
                    updateUpToDate -> Text(
                        if (english) "You already have the latest app version."
                        else "همین حالا آخرین نسخه اپ را دارید.",
                        fontSize = 13.sp,
                    )
                }
                updateError?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
            }
        }
    }
    if (showAppPicker) {
        SplitTunnelAppPickerDialog(
            english = english,
            initialPackages = splitPackages,
            onDismiss = { showAppPicker = false },
            onSave = { packages ->
                splitPackages = packages
                Repository.session.splitTunnelPackages = packages
                AppVpnService.reload(context)
                Repository.session.appendDiagnostic("split_tunnel_saved count=${packages.size}")
                showAppPicker = false
            },
        )
    }
    if (showPrivacy) {
        XnetDialog(
            title = if (english) "Privacy & getting started" else "حریم خصوصی و شروع کار",
            confirmText = if (english) "Got it" else "متوجه شدم",
            onConfirm = { showPrivacy = false },
            dismissText = if (english) "Close" else "بستن",
            onDismiss = { showPrivacy = false },
            icon = { Icon(Icons.Filled.PrivacyTip, null, tint = MaterialTheme.colorScheme.primary) },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (english) "Download, install, connect: pick a server (or Auto) on the Servers tab, then tap the X on Home."
                    else "دانلود کن، نصب کن، وصل شو: در بخش سرورها یک سرور (یا حالت خودکار) انتخاب کنید و در خانه X را لمس کنید.",
                    fontSize = 13.sp,
                )
                Text(
                    if (english) "• Your account session and imported personal configs stay on this device."
                    else "• نشست حساب و کانفیگ‌های شخصی واردشده روی همین گوشی می‌مانند.",
                    fontSize = 13.sp,
                )
                Text(
                    if (english) "• While connected, traffic of the apps covered by split tunneling goes through the selected server."
                    else "• هنگام اتصال، ترافیک برنامه‌های مشمول تفکیک ترافیک از سرور انتخاب‌شده عبور می‌کند.",
                    fontSize = 13.sp,
                )
                Text(
                    if (english) "• Diagnostics you copy for support contain no password, token or server config."
                    else "• گزارش عیب‌یابی که برای پشتیبانی کپی می‌کنید رمز، توکن یا کانفیگ سرور ندارد.",
                    fontSize = 13.sp,
                )
                Text(
                    if (english) "• Support: $SUPPORT_TELEGRAM · Channel: @xnet3"
                    else "• پشتیبانی: $SUPPORT_TELEGRAM · کانال: @xnet3",
                    fontSize = 13.sp,
                )
            }
        }
    }
}

@Composable
private fun SplitTunnelAppPickerDialog(
    english: Boolean,
    initialPackages: Set<String>,
    onDismiss: () -> Unit,
    onSave: (Set<String>) -> Unit,
) {
    val context = LocalContext.current
    var selected by remember(initialPackages) { mutableStateOf(initialPackages) }
    var query by remember { mutableStateOf("") }
    var apps by remember { mutableStateOf<List<InstalledApp>?>(null) }
    var loadFailed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // Launchable apps only (MAIN/LAUNCHER); QUERY_ALL_PACKAGES is not requested.
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val pm = context.packageManager
                val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.queryIntentActivities(intent, 0)
                }
                resolved.mapNotNull { info ->
                    val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                    if (pkg == context.packageName) return@mapNotNull null
                    val label = runCatching { info.loadLabel(pm).toString() }.getOrDefault(pkg)
                    InstalledApp(label.ifBlank { pkg }, pkg)
                }.associateBy { it.packageName }.values
                    .sortedBy { it.label.lowercase(Locale.ROOT) }
            }
        }
        loaded.onSuccess { apps = it }.onFailure { loadFailed = true; apps = emptyList() }
    }
    val needle = query.trim().lowercase(Locale.ROOT)
    val visibleApps = apps.orEmpty().filter { app ->
        needle.isEmpty() ||
            needle in app.label.lowercase(Locale.ROOT) ||
            needle in app.packageName.lowercase(Locale.ROOT)
    }
    XnetDialog(
        title = if (english) "Choose apps" else "انتخاب برنامه‌ها",
        confirmText = if (english) "Save (${localNum(selected.size, english)})" else "ذخیره (${localNum(selected.size, english)})",
        confirmEnabled = apps != null,
        onConfirm = { onSave(selected) },
        dismissText = if (english) "Cancel" else "انصراف",
        onDismiss = onDismiss,
        icon = { Icon(Icons.Filled.Apps, null, tint = MaterialTheme.colorScheme.primary) },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                if (english) {
                    "Only apps with a launcher icon are listed. Saving briefly reconnects the VPN to apply the change."
                } else {
"فقط برنامههای دارای آیکن در فهرست برنامهها نشان داده میشوند. با ذخیره، برای اعمال تغییر اتصال VPN لحظه‌ای قطع و وصل  می‌شود."
                },
                color = muted(), fontSize = 12.sp,
            )
            OutlinedTextField(
                value = query, onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().semantics {
                    contentDescription = if (english) "Search apps" else "جست‌وجوی برنامه"
                },
                singleLine = true, shape = XnetPillShape, colors = xnetFieldColors(),
                placeholder = { Text(if (english) "Search apps" else "جست‌وجوی برنامه", fontSize = 13.sp) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(20.dp)) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            )
            when {
                apps == null -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    CircularProgressIndicator(Modifier.size(17.dp), strokeWidth = 2.dp)
                    Text(if (english) "Loading apps…" else "در حال خواندن برنامه‌ها…", color = muted(), fontSize = 12.sp)
                }
                loadFailed -> Text(
                    if (english) "Could not read the app list." else "فهرست برنامه‌ها خوانده نشد.",
                    color = badText(), fontSize = 13.sp,
                )
                visibleApps.isEmpty() -> Text(
                    if (english) "No app matches your search." else "برنامه‌ای با این جست‌وجو پیدا نشد.",
                    color = muted(), fontSize = 13.sp,
                )
                else -> LazyColumn(Modifier.fillMaxWidth().height(300.dp)) {
                    items(visibleApps, key = { it.packageName }) { app ->
                        val checked = app.packageName in selected
                        fun toggle() {
                            selected = if (checked) selected - app.packageName else selected + app.packageName
                        }
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .clip(CornerShapeSm)
                                .semantics(mergeDescendants = true) {
                                    contentDescription = app.label
                                    stateDescription = if (checked) {
                                        if (english) "Selected" else "انتخاب‌شده"
                                    } else {
                                        if (english) "Not selected" else "انتخاب‌نشده"
                                    }
                                }
                                .clickable(role = Role.Checkbox, onClickLabel = app.label) { toggle() }
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = checked, onCheckedChange = null)
                            Column(Modifier.weight(1f)) {
                                Text(app.label, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(app.packageName, color = muted(), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SupportCard(english: Boolean) {
    // Owner-fixed support handle (SUPPORT_TELEGRAM); never server-provided.
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    val title = if (english) "Contact support" else "ارتباط با پشتیبانی"
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .semantics(mergeDescendants = true) { contentDescription = title; stateDescription = SUPPORT_TELEGRAM }
            .clickable(role = Role.Button, onClickLabel = title) {
                uriHandler.openUri("https://t.me/${SUPPORT_TELEGRAM.removePrefix("@")}")
            },
        shape = CardShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 3.dp,
    ) {
        Row(
            Modifier.padding(horizontal = if (LocalXnetCompact.current) 12.dp else 16.dp, vertical = if (LocalXnetCompact.current) 10.dp else 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CornerShapeSm)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.13f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Send, null, tint = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    SUPPORT_TELEGRAM,
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                )
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = muted())
        }
    }
}

@Composable
private fun SettingRow(icon: ImageVector, title: String, subtitle: String? = null, trailing: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = if (LocalXnetCompact.current) 52.dp else 56.dp).padding(vertical = if (LocalXnetCompact.current) 4.dp else 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, fontWeight = FontWeight.Medium)
            if (subtitle != null) Text(subtitle, color = muted(), fontSize = 12.sp, lineHeight = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        trailing()
    }
}

@Composable
private fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, height: Dp = 54.dp, fillWidth: Boolean = false) {
    Row(
        Modifier
            .heightIn(min = 48.dp)
            .height(height)
            .clip(XnetPillShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, XnetPillShape)
            .padding(3.dp),
    ) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            val reducedMotion = LocalReducedMotion.current
            val segmentBg = animateColorAsState(
                if (on) MaterialTheme.colorScheme.primary else XnetTransparent,
                if (reducedMotion) tween(0) else tween(140),
                label = "segmentBg",
            )
            val segmentScale = animateFloatAsState(
                if (on && !reducedMotion) 1.02f else 1f,
                if (reducedMotion) tween(0) else spring(dampingRatio = 0.68f, stiffness = 500f),
                label = "segmentScale",
            )
            Box(
                Modifier
                    .then(if (fillWidth) Modifier.weight(1f) else Modifier)
                    .fillMaxHeight()
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .graphicsLayer { scaleX = segmentScale.value; scaleY = segmentScale.value }
                    .clip(XnetPillShape)
                    .background(segmentBg.value)
                    .semantics(mergeDescendants = true) { contentDescription = label }
                    .selectable(selected = on, role = Role.RadioButton) { if (!on) onSelect(i) }
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    color = if (on) MaterialTheme.colorScheme.onPrimary else muted(),
                    maxLines = 2, textAlign = TextAlign.Center,
                )
            }
        }
    }
}

