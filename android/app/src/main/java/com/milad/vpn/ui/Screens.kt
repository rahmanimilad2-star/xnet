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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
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
import com.milad.vpn.data.Repository
import com.milad.vpn.data.VpnConfig
import com.milad.vpn.data.Announcement
import com.milad.vpn.vpn.Phase
import com.milad.vpn.vpn.VpnStatus
import com.milad.vpn.vpn.XrayCore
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
private val CornerShapeSm = RoundedCornerShape(18.dp)
private val CornerShapeMd = RoundedCornerShape(24.dp)
private val CornerShapeLg = RoundedCornerShape(28.dp)
private val CornerShapeXl = RoundedCornerShape(32.dp)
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
private fun vibrate(context: Context, strong: Boolean = false) {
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
    val ui by vm.ui.collectAsStateWithLifecycle()
    AppTheme(darkTheme = darkMode) {
        if (!ui.loggedIn) {
            LoginScreen(
                loading = ui.loading,
                error = if (english && ui.loginErrorCode == "ALREADY_ACTIVE") "This account is already active on another device." else ui.loginError,
                english = english,
                offlineAvailable = vm.canContinueOffline,
                onLogin = vm::login,
                onRegister = vm::register,
                onImportConfig = vm::importConfig,
                canReturnToGuest = vm.canReturnToGuest,
                onReturnToGuest = vm::returnToGuest,
            )
        } else {
            MainScaffold(vm, ui, onStartVpn, english, darkMode, onLanguageChange, onDarkModeChange)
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
    var show by remember { mutableStateOf(false) }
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
        HomeBackdrop(Cyan, 0.9f)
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
                    TextButton(onClick = onReturnToGuest, modifier = Modifier.heightIn(min = 48.dp), shape = RoundedCornerShape(percent = 50), colors = ButtonDefaults.textButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, contentColor = MaterialTheme.colorScheme.onSurface)) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (english) "Back to guest mode" else "بازگشت به حالت مهمان")
                    }
                }
            }
            Spacer(Modifier.height(if (compact) 22.dp else 42.dp))
            Box(
                Modifier
                    .size(if (compact) 78.dp else 92.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Image(painterResource(R.drawable.xnet_logo), contentDescription = null, modifier = Modifier.size(if (compact) 46.dp else 54.dp)) }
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
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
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
                        singleLine = true, shape = RoundedCornerShape(percent = 50), colors = xnetFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next),
                    )
                    OutlinedTextField(
                        value = pass, onValueChange = { pass = it },
                        label = { Text(if (english) "Password" else "رمز عبور") },
                        leadingIcon = { Icon(Icons.Filled.Lock, null) },
                        singleLine = true, shape = RoundedCornerShape(percent = 50), colors = xnetFieldColors(),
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
                                Icon(Icons.Filled.ErrorOutline, null, tint = Bad, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(error.orEmpty(), color = Bad, fontSize = 13.sp)
                            }
                        }
                    }
                    GradientButton(
                        english = english,
                        text = if (registerMode) { if (english) "Create account" else "ایجاد حساب" } else { if (english) "Sign in" else "ورود" },
                        loading = loading,
                        onClick = { vibrate(context); if (registerMode) onRegister(user, pass) else onLogin(user, pass) },
                    )
                    TextButton(
                        onClick = { registerMode = !registerMode },
                        enabled = !loading,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        shape = RoundedCornerShape(percent = 50),
                        colors = ButtonDefaults.textButtonColors(contentColor = accentText()),
                    ) {
                        Text(if (registerMode) { if (english) "Already have an account? Sign in" else "حساب داری؟ وارد شو" }
                            else { if (english) "New to XNET? Create a free account" else "حساب نداری؟ ثبت‌نام رایگان" })
                    }
                    Button(
                        onClick = { vibrate(context); showImport = true },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(percent = 50),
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
                onClick = onConfirm, enabled = confirmEnabled, shape = RoundedCornerShape(percent = 50),
                modifier = Modifier.heightIn(min = 48.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = confirmColor ?: MaterialTheme.colorScheme.primary,
                    contentColor = if (confirmColor == null) MaterialTheme.colorScheme.onPrimary else Color.White,
                ),
            ) { Text(confirmText, fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss, shape = RoundedCornerShape(percent = 50),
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
            if (error != null) Text(error!!, color = Bad, fontSize = 12.sp)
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
            .clip(RoundedCornerShape(percent = 50))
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
@Composable
fun MainScaffold(
    vm: MainViewModel,
    ui: UiState,
    onStartVpn: () -> Unit,
    english: Boolean,
    darkMode: Boolean,
    onLanguageChange: (Boolean) -> Unit,
    onDarkModeChange: (Boolean) -> Unit,
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val vpn by vm.vpn.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    val context = LocalContext.current
    val compact = LocalXnetCompact.current

    // Keep snackbar collectors alive while the underlying state is cleared by background sync.
    // The old key-based effects were cancelled by info=null / error=null updates, often before
    // the snackbar had a chance to finish showing.
    val latestInfo = rememberUpdatedState(ui.info)
    val latestVpnError = rememberUpdatedState(
        vpn.error?.let {
            if (vpn.isQuotaExceeded) {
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
    LaunchedEffect(vpn.stopCode) { if (vpn.stopCode != null) vm.refreshNow() }

    // Expanded (audit 9): >=840dp gets a NavigationRail and a wider content column;
    // phones/foldables below that keep the labelled bottom bar. Safe-area insets (10)
    // are applied on the content side so a side notch never covers cards or the rail.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val containerMaxWidth = this.maxWidth
        val expanded = containerMaxWidth >= 840.dp
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { XnetSystemSnackbarHost(snack, english) },
            // xnet-ui-polish-v1: we handle system bars ourselves (edge-to-edge)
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
                        // Home paints its background behind the status bar and pads its own content
                        .then(if (tab == 0) Modifier else Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)))
                        // With a rail there is no bottom bar to absorb the bottom inset.
                        .then(if (expanded) Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)) else Modifier),
                ) {
                    if (tab != 0) HomeBackdrop(Cyan, 0.4f)
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                        Box(
                            Modifier.fillMaxHeight()
                                .widthIn(max = if (expanded) 840.dp else 560.dp)
                                .fillMaxWidth(),
                        ) {
                                val pageReducedMotion = LocalReducedMotion.current
                                AnimatedContent(
                                    targetState = tab,
                                    transitionSpec = {
                                        if (pageReducedMotion) fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                                        else {
                                            val forward = targetState > initialState
                                            (slideInHorizontally(spring(dampingRatio = 0.86f, stiffness = 380f)) { if (forward) it / 6 else -it / 6 } +
                                                fadeIn(tween(180)) + scaleIn(spring(dampingRatio = 0.88f, stiffness = 420f), initialScale = 0.985f)) togetherWith
                                                (slideOutHorizontally(tween(170)) { if (forward) -it / 9 else it / 9 } +
                                                    fadeOut(tween(150)) + scaleOut(tween(170), targetScale = 0.99f))
                                        }
                                    },
                                    label = "pageTransition",
                                ) { currentTab ->
                                when (currentTab) {
                                    0 -> HomeScreen(ui, vpn, english, onOpenServers = { tab = 1 }, onOpenAccount = { tab = 3 }, announcements = ui.announcements) { vm.toggle(onStartVpn) }
                                    1 -> ServersScreen(
                                        ui, english, vm::selectConfig,
                                        connectedId = if (vpn.phase == Phase.CONNECTED) vpn.configId else null,
                                        pingMs = vpn.pingMs,
                                        onRefresh = vm::refreshAccountNow,
                                        onImportConfig = vm::importConfig,
                                        onDeleteConfig = vm::deleteManualConfig,
                                    )
                                    2 -> PurchaseScreen(english)
                                    else -> AccountScreen(
                                        acc = ui.account, english = english, darkMode = darkMode,
                                        supportTelegram = ui.supportTelegram,
                                        usernameFallback = com.milad.vpn.data.Repository.session.username,
                                        password = remember(ui.account?.username) { com.milad.vpn.data.Repository.session.password },
                                        onLanguageChange = onLanguageChange, onDarkModeChange = onDarkModeChange,
                                        guestMode = com.milad.vpn.data.Repository.session.guestMode,
                                        onOpenLogin = vm::openLogin,
                                        onLogout = vm::logout,
                                    )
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
            isError -> Bad
            isSuccess -> Ok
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
            shadowElevation = 8.dp,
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
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(48.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.13f))
                    .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.42f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Person, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(25.dp))
            }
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
    if (english) listOf("Home", "Servers", "Buy", "Account") else listOf("خانه", "سرورها", "خرید", "حساب")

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
            Box(
                Modifier.padding(vertical = 12.dp).size(48.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Image(painterResource(R.drawable.xnet_logo), contentDescription = "XNET", modifier = Modifier.size(30.dp))
            }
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
                    selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                    indicatorColor = MaterialTheme.colorScheme.primary,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            )
        }
    }
}

/** Muse-style floating charcoal capsule: clean VPN icon row, sliding blue selected pill. */
@Composable
private fun XnetBottomBar(tab: Int, english: Boolean, compact: Boolean, onSelect: (Int) -> Unit) {
    val labels = navLabels(english)
    val icons = navIcons
    val reducedMotion = LocalReducedMotion.current
    Box(
        Modifier.fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
            .padding(horizontal = if (compact) 18.dp else 22.dp, vertical = if (compact) 8.dp else 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth(),
            shape = RoundedCornerShape(percent = 50),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shadowElevation = 12.dp,
        ) {
            BoxWithConstraints(
                Modifier.fillMaxWidth().height(if (compact) 64.dp else 68.dp)
                    .padding(horizontal = 6.dp, vertical = 6.dp),
            ) {
                val slotWidth = maxWidth / labels.size
                val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
                val indicatorOffset by animateDpAsState(
                    targetValue = slotWidth * if (rtl) labels.lastIndex - tab else tab,
                    animationSpec = if (reducedMotion) tween(0) else spring(dampingRatio = 0.86f, stiffness = 420f),
                    label = "navIndicatorOffset",
                )
                Box(
                    Modifier.offset(x = indicatorOffset).width(slotWidth).fillMaxHeight()
                        .clip(RoundedCornerShape(percent = 50))
                        .background(MaterialTheme.colorScheme.primary),
                )
                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    labels.forEachIndexed { i, label ->
                        val selected = tab == i
                        val tint by animateColorAsState(
                            if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            if (reducedMotion) tween(0) else spring(dampingRatio = 0.9f, stiffness = 520f),
                            label = "navTint",
                        )
                        val scale by animateFloatAsState(
                            if (selected && !reducedMotion) 1.08f else 1f,
                            if (reducedMotion) tween(0) else spring(dampingRatio = 0.72f, stiffness = 520f),
                            label = "navScale",
                        )
                        Box(
                            Modifier.weight(1f).fillMaxHeight()
                                .clip(RoundedCornerShape(percent = 50))
                                .semantics(mergeDescendants = true) {
                                    contentDescription = label
                                    stateDescription = if (selected) label else ""
                                }
                                .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(i) }),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                icons[i], contentDescription = label, tint = tint,
                                modifier = Modifier.size(if (compact) 25.dp else 27.dp)
                                    .graphicsLayer { scaleX = scale; scaleY = scale },
                            )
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

private fun phaseLook(vpn: VpnStatus, english: Boolean): PhaseLook = if (vpn.phase == Phase.DISCONNECTED && vpn.isQuotaExceeded) {
    PhaseLook(if (english) "Renewal needed" else "نیاز به تمدید", Bad, Color(0xFFB91C1C))
} else if (vpn.isError) {
    PhaseLook(if (english) "Error" else "خطا", Bad, Color(0xFFB91C1C))
} else when (vpn.phase) {
    Phase.CONNECTED -> PhaseLook(if (english) "Connected" else "متصل", Cyan, CyanDeep)
    Phase.CONNECTING -> PhaseLook(if (english) "Connecting…" else "در حال اتصال…", Warn, Color(0xFFEA580C))
    Phase.RECONNECTING -> PhaseLook(if (english) "Reconnecting…" else "در حال اتصال مجدد…", Warn, Color(0xFFEA580C))
    Phase.DISCONNECTED -> PhaseLook(if (english) "Disconnected" else "قطع", Steel, SteelDeep)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(ui: UiState, vpn: VpnStatus, english: Boolean, onOpenServers: () -> Unit, onOpenAccount: () -> Unit = {}, announcements: List<Announcement> = emptyList(), onToggle: () -> Unit) {
    val look = phaseLook(vpn, english)
    val accent by animateColorAsState(look.color, spring(dampingRatio = 0.9f, stiffness = 320f), label = "homeAccent")
    val selected = ui.configs.firstOrNull { it.id == ui.selectedConfigId }
    val connected = if (vpn.phase == Phase.CONNECTED) ui.configs.firstOrNull { it.id == vpn.configId } else null
    val shown = selected ?: connected
    val name = shown?.name ?: if (ui.selectedConfigId < 0) (if (english) "Auto select" else "انتخاب خودکار") else (if (english) "Selected server" else "سرور انتخاب‌شده")
    val details = listOfNotNull(shown?.country?.takeIf { it.isNotBlank() }, shown?.protocol?.uppercase()?.takeIf { it.isNotBlank() }).joinToString(" · ")
    var showAnnouncementList by remember { mutableStateOf(false) }
    var readRevision by remember { mutableIntStateOf(0) }
    val unreadAnnouncements = remember(announcements, readRevision) {
        announcements.count { !com.milad.vpn.data.Repository.session.isAnnouncementRead(it.id) }
    }
    val tickerAnnouncement = remember(announcements, readRevision) {
        announcements.firstOrNull { !com.milad.vpn.data.Repository.session.isAnnouncementRead(it.id) }
            ?: announcements.firstOrNull()
    }
    LaunchedEffect(announcements) {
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
        Phase.DISCONNECTED -> if (vpn.isError) (if (english) "Tap the orb to try again" else "برای تلاش دوباره گوی را لمس کنید") else if (english) "Tap the orb to connect" else "برای اتصال، گوی را لمس کنید"
    }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        HomeBackdrop(look.color, if (vpn.phase == Phase.CONNECTED) .95f else .34f)
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val containerMaxWidth = this.maxWidth
            val containerMaxHeight = this.maxHeight
            val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
            val compact = LocalXnetCompact.current || containerMaxHeight < 720.dp || fontScale >= 1.15f
            val orbSize = when {
                containerMaxHeight < 600.dp -> 154.dp
                containerMaxHeight < 680.dp -> 172.dp
                containerMaxWidth < 340.dp -> 174.dp
                fontScale >= 1.30f -> 174.dp
                containerMaxHeight < 740.dp || LocalXnetCompact.current -> 196.dp
                else -> 224.dp
            }
            val horizontalPadding = if (containerMaxWidth < 360.dp) 12.dp else 16.dp
            Column(
                Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                    .verticalScroll(rememberScrollState()).padding(horizontal = horizontalPadding),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
            Column(Modifier.widthIn(max = if (containerMaxWidth >= 760.dp) 760.dp else 540.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(if (compact) 8.dp else 18.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = if (compact) 56.dp else 64.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(if (compact) 46.dp else 52.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            painter = painterResource(R.drawable.xnet_logo),
                            contentDescription = "XNET",
                            modifier = Modifier.size(if (compact) 36.dp else 41.dp),
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    // One tight physical lockup in both languages: XNET and its
                    // Persian/English subtitle share the same start edge, with no
                    // divider and almost no vertical gap.
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Column(
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.Start,
                        ) {
                            Text(
                                "XNET",
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = if (compact) 21.sp else 23.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = 2.sp,
                                lineHeight = if (compact) 23.sp else 25.sp,
                                maxLines = 1,
                                softWrap = false,
                                textAlign = TextAlign.Left,
                            )
                            Text(
                                if (english) "PRIVATE NETWORK" else "شبکه خصوصی",
                                color = muted(),
                                fontSize = if (compact) 11.sp else 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                letterSpacing = if (english) 1.2.sp else 0.sp,
                                lineHeight = if (compact) 13.sp else 14.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Left,
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    if (announcements.isNotEmpty()) {
                        NotificationBell(
                            unreadCount = unreadAnnouncements,
                            english = english,
                            onClick = { showAnnouncementList = true },
                        )
                        Spacer(Modifier.width(7.dp))
                    }
                    StatusChip(look.label, english, stateColor = accent)
                }
                Spacer(Modifier.height(if (compact) 9.dp else 18.dp))
                Column(Modifier.fillMaxWidth().clip(CornerShapeXl).background(MaterialTheme.colorScheme.surfaceContainerLow).border(1.dp, MaterialTheme.colorScheme.outlineVariant, CornerShapeXl).padding(top = if (compact) 10.dp else 14.dp, bottom = if (compact) 8.dp else 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (english) "CONNECTION" else "اتصال", color = muted(), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = if (english) 1.4.sp else 0.sp)
                    Spacer(Modifier.height(5.dp))
                    Text(if (english) look.label.uppercase() else look.label, color = accent, fontSize = 15.5.sp, fontWeight = FontWeight.Bold, letterSpacing = if (english) 2.3.sp else 0.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(hint, color = muted(), fontSize = 12.sp, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(if (compact) 5.dp else 10.dp))
                    ConnectionOrb(vpn.phase, look, english, onToggle, orbSize)
                    if (vpn.phase == Phase.CONNECTED) {
                        var tick by remember { mutableIntStateOf(0) }
                        LaunchedEffect(Unit) { while (true) { delay(1000); tick++ } }
                        key(tick) { Text(Format.duration(vpn.connectedSince), color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
                        val rxText = formatSessionBytes(vpn.sessionRxBytes, english)
                        val txText = formatSessionBytes(vpn.sessionTxBytes, english)
                        Text(
                            "↓ $rxText  ·  ↑ $txText",
                            color = muted(), fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1,
                            modifier = Modifier.semantics {
                                contentDescription = if (english) "Downloaded $rxText, uploaded $txText this session"
                                    else "دانلود این اتصال $rxText، آپلود $txText"
                            },
                        )
                    }
                }
                Spacer(Modifier.height(if (compact) 7.dp else 12.dp))
                val reducedMotion = rememberReducedMotion()
                AnimatedVisibility(
                    visible = announcements.isNotEmpty(),
                    enter = if (reducedMotion) fadeIn(tween(0)) else fadeIn(tween(220)) + expandVertically(tween(220)),
                    exit = if (reducedMotion) fadeOut(tween(0)) else fadeOut(tween(160)) + shrinkVertically(tween(160)),
                ) {
                    AnnouncementTicker(
                        announcement = tickerAnnouncement,
                        english = english,
                        onClick = { showAnnouncementList = true },
                    )
                }
                if (announcements.isNotEmpty()) Spacer(Modifier.height(if (compact) 7.dp else 12.dp))
                val serverCard: @Composable () -> Unit = {
                    HomeServerSelector(
                        flagOf(shown?.country ?: ""), name,
                        details.ifBlank { if (english) "Automatic selection" else "انتخاب خودکار" },
                        vpn.pingMs?.let { if (english) "$it ms" else "${Format.num(it)} ms" },
                        vpn.phase == Phase.CONNECTED, english, onOpenServers,
                    )
                }
                val accountCard: @Composable () -> Unit = {
                    if (ui.account != null) {
                        SubscriptionStrip(ui.account, english, onOpenAccount)
                    } else {
                        com.milad.vpn.data.Repository.session.username?.let { username ->
                            AccountIdentityFallback(username, english, onOpenAccount, com.milad.vpn.data.Repository.session.guestMode)
                        }
                    }
                }
                val hasAccountCard = ui.account != null ||
                    com.milad.vpn.data.Repository.session.username != null
                if (containerMaxWidth >= 760.dp && hasAccountCard) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Box(Modifier.weight(1f)) { serverCard() }
                        Box(Modifier.weight(1f)) { accountCard() }
                    }
                } else {
                    serverCard()
                    Spacer(Modifier.height(if (compact) 9.dp else 16.dp))
                    accountCard()
                }
                Spacer(Modifier.height(if (compact) 12.dp else 22.dp))
            }
            }
        }
        if (showAnnouncementList) {
            ModalBottomSheet(
                onDismissRequest = { showAnnouncementList = false },
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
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
                            shape = CornerShapeMd,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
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
private fun NotificationBell(unreadCount: Int, english: Boolean, onClick: () -> Unit) {
    val reducedMotion = rememberReducedMotion()
    var pulse by remember(unreadCount) { mutableStateOf(false) }
    LaunchedEffect(unreadCount, reducedMotion) {
        if (unreadCount > 0 && !reducedMotion) repeat(3) {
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
                    color = Color.White,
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
private fun AnnouncementTicker(announcement: Announcement?, english: Boolean, onClick: () -> Unit) {
    if (announcement == null) return
    val reducedMotion = rememberReducedMotion()
    val motion = rememberInfiniteTransition(label = "announcementTickerMotion")
    val glowAnimated by motion.animateFloat(
        initialValue = 0.18f,
        targetValue = 0.42f,
        animationSpec = infiniteRepeatable(tween(1900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "announcementTickerGlow",
    )
    val iconTiltAnimated by motion.animateFloat(
        initialValue = -4f,
        targetValue = 4f,
        animationSpec = infiniteRepeatable(tween(1700, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "announcementTickerIcon",
    )
    val textDriftAnimated by motion.animateFloat(
        initialValue = -3f,
        targetValue = 3f,
        animationSpec = infiniteRepeatable(tween(2600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "announcementTickerTextDrift",
    )
    val unread = !com.milad.vpn.data.Repository.session.isAnnouncementRead(announcement.id)
    val glow = if (reducedMotion || !unread) 0.30f else glowAnimated
    val iconTilt = if (reducedMotion || !unread) 0f else iconTiltAnimated
    val textDrift = if (reducedMotion || !unread) 0f else textDriftAnimated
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
        shape = CornerShapeMd,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, accent.copy(alpha = if (unread) glow else .18f)),
        shadowElevation = if (unread && isDarkTheme()) 3.dp else 0.dp,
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
                        rotationZ = if (unread) iconTilt else 0f
                    },
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                announcement.title,
                modifier = Modifier.weight(1f).graphicsLayer {
                    translationX = textDrift * density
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
private fun HomeServerSelector(flag: String, title: String, sub: String, ping: String?, connected: Boolean, english: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    val reducedMotion = rememberReducedMotion()
    val liveGreen = Cyan
    val serverAccent = if (connected) Cyan else MaterialTheme.colorScheme.onSurfaceVariant
    val serverMotion = rememberInfiniteTransition(label = "homeServerMotion")
    val serverGlowAnimated by serverMotion.animateFloat(
        initialValue = 0.24f,
        targetValue = 0.52f,
        animationSpec = infiniteRepeatable(tween(2100, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "homeServerGlow",
    )
    val serverBreathAnimated by serverMotion.animateFloat(
        initialValue = 1f,
        targetValue = 1.035f,
        animationSpec = infiniteRepeatable(tween(1900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "homeServerBreath",
    )
    val serverGlow = if (reducedMotion || !connected) 0.38f else serverGlowAnimated
    val serverBreath = if (reducedMotion || !connected) 1f else serverBreathAnimated
    Surface(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(CornerShapeLg)
            .semantics(mergeDescendants = true) {
                contentDescription = title
                stateDescription = listOfNotNull(
                    sub.takeIf { it.isNotBlank() },
                    if (connected) (if (english) "Connected" else "متصل") else null,
                    ping,
                ).joinToString(" · ")
            }
            .clickable(
                role = Role.Button,
                onClickLabel = if (english) "Choose server" else "انتخاب سرور",
            ) { vibrate(context); onClick() },
        shape = CornerShapeLg,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, serverAccent.copy(alpha = if (connected) serverGlow else .28f)),
        shadowElevation = 0.dp,
    ) {
        // Keep the same physical card layout in both app languages. Text direction is
        // resolved from each string, so English stays LTR even inside the Persian UI.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Filled.Tune,
                    null,
                    tint = serverAccent.copy(alpha = .92f),
                    modifier = Modifier.size(20.dp),
                )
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
                        sub,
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
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (connected) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(liveGreen))
                            Text(
                                if (english) "LIVE" else "زنده",
                                color = liveGreen,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = if (english) 1.sp else 0.sp,
                            )
                        }
                        ping?.let {
                            Text(
                                it,
                                color = if (connected) serverAccent.copy(alpha = .92f) else muted(),
                                fontSize = 11.sp,
                                fontWeight = if (connected) FontWeight.SemiBold else FontWeight.Normal,
                                textAlign = TextAlign.Left,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    textDirection = androidx.compose.ui.text.style.TextDirection.ContentOrLtr,
                                ),
                            )
                        }
                    }
                }
                Spacer(Modifier.width(13.dp))
                Box(
                    Modifier.size(50.dp).graphicsLayer { scaleX = if (connected) serverBreath else 1f; scaleY = if (connected) serverBreath else 1f }
                        .clip(CornerShapeMd)
                        .background(serverAccent.copy(alpha = .10f))
                        .border(1.dp, serverAccent.copy(alpha = .30f), CornerShapeMd),
                    contentAlignment = Alignment.Center,
                ) {
                    if (flag == "🌐") {
                        Icon(Icons.Filled.Language, null, tint = serverAccent, modifier = Modifier.size(25.dp))
                    } else {
                        Text(flag, fontSize = 24.sp, lineHeight = 28.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun ConnectionOrb(phase: Phase, look: PhaseLook, english: Boolean, onClick: () -> Unit, buttonSize: Dp = 250.dp) {
    val context = LocalContext.current
    val reducedMotion = rememberReducedMotion()
    val c1 by animateColorAsState(look.color, if (reducedMotion) tween(0) else spring(dampingRatio = 0.9f, stiffness = 320f), label = "buttonAccent")
    val c2 by animateColorAsState(look.deep, if (reducedMotion) tween(0) else spring(dampingRatio = 0.9f, stiffness = 320f), label = "buttonDeep")
    val busy = phase == Phase.CONNECTING || phase == Phase.RECONNECTING
    val connected = phase == Phase.CONNECTED
    val transition = rememberInfiniteTransition(label = "connectionRings")
    val phaseSweepAnimated by transition.animateFloat(0f, 360f, infiniteRepeatable(tween(2400, easing = LinearEasing)), label = "phaseSweep")
    val rippleAnimated by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "ripple")
    // Reduced motion: rings stay as a static arc, no sweep/ripple/press scaling.
    val phaseSweep = if (reducedMotion || !busy) -90f else phaseSweepAnimated
    val ripple = if (reducedMotion || !busy) 0f else rippleAnimated
    var pressed by remember { mutableStateOf(false) }
    val pressScale by animateFloatAsState(if (pressed && !reducedMotion) 0.95f else 1f, if (reducedMotion) tween(0) else spring(dampingRatio = 0.68f, stiffness = 560f), label = "pressScale")
    LaunchedEffect(pressed) { if (pressed) { delay(140); pressed = false } }
    val actionLabel = when {
        connected -> if (english) "Disconnect" else "قطع اتصال"
        busy -> if (english) "Connecting" else "در حال اتصال"
        phase == Phase.DISCONNECTED -> if (english) "Connect" else "اتصال"
        else -> if (english) "Retry connection" else "تلاش دوباره برای اتصال"
    }
    Box(Modifier.size(buttonSize), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val outer = size.minDimension * 0.47f
            val inner = size.minDimension * 0.31f
            drawCircle(Brush.radialGradient(listOf(c1.copy(alpha = if (connected) 0.16f else 0.05f), Color.Transparent), center, outer * 1.55f), outer * 1.55f, center)
            drawCircle(c1.copy(alpha = 0.10f), outer * 1.28f, center, style = Stroke(1.5f))
            drawCircle(c1.copy(alpha = if (connected) 0.64f else 0.28f), outer * 1.06f, center, style = Stroke(2.5f))
            drawCircle(c1.copy(alpha = 0.18f), outer * 0.88f, center, style = Stroke(1f))
            if (busy) {
                drawArc(c1.copy(alpha = 0.9f), phaseSweep, 85f, false, Offset(center.x - outer, center.y - outer), androidx.compose.ui.geometry.Size(outer * 2f, outer * 2f), style = Stroke(4f, cap = StrokeCap.Round))
                if (!reducedMotion) {
                    drawCircle(c1.copy(alpha = (1f - ripple) * 0.35f), inner + (outer - inner) * ripple, center, style = Stroke(2f))
                }
            }
        }
        Box(
            Modifier.size(buttonSize * 0.62f).scale(pressScale).clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                .border(if (connected) 2.5.dp else 1.5.dp, c1.copy(alpha = if (connected) 0.95f else 0.55f), CircleShape)
                .semantics(mergeDescendants = true) {
                    contentDescription = actionLabel
                    stateDescription = look.label
                }
                .clickable(role = Role.Button, onClickLabel = actionLabel) {
                    pressed = true; vibrate(context, strong = true); onClick()
                },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(horizontal = 12.dp),
            ) {
                when {
                    busy && reducedMotion -> Icon(Icons.Filled.Sync, null, tint = c1, modifier = Modifier.size(buttonSize * 0.21f))
                    busy -> CircularProgressIndicator(Modifier.size(buttonSize * 0.21f), color = c1, strokeWidth = 3.dp)
                    else -> Icon(if (connected) Icons.Filled.VerifiedUser else Icons.Filled.PowerSettingsNew, null, tint = if (connected) MaterialTheme.colorScheme.onSurface else c1, modifier = Modifier.size(buttonSize * 0.25f))
                }
                Text(
                    when {
                        busy -> if (english) "SYNCING" else "در حال اتصال"
                        connected -> if (english) "PROTECTED" else "محافظت‌شده"
                        phase == Phase.DISCONNECTED -> if (english) "CONNECT" else "اتصال"
                        else -> if (english) "RETRY" else "تلاش دوباره"
                    },
                    color = if (connected) MaterialTheme.colorScheme.onSurface else c1,
                    fontSize = if (english) 10.sp else 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = if (english) 1.4.sp else 0.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                )
            }
        }
    }
}

// ------------------------------------------------------------ subscription (xnet-subscription-v1)
// All values come from the signed-in user's /account response; the password is the one this
// device logged in with (encrypted in SessionStore). Nothing here is hard-coded.
/**
 * Plan name only (audit 1): remaining volume, quota amount, days left and expiry
 * countdown are never shown to the user; filtering/enforcement stays in the backend.
 */
private fun planLabel(acc: Account, english: Boolean): String {
    val sub = acc.subscriptionUsage
    val upstream = acc.subscriptionUserinfo
    val unlimited = sub?.unlimited ?: upstream?.unlimited ?: acc.unlimited
    val total = sub?.totalBytes ?: upstream?.totalBytes ?: acc.quotaBytes
    return if (unlimited || total <= 0L) {
        if (english) "Unlimited plan" else "پلن نامحدود"
    } else {
        if (english) "Subscription plan" else "پلن اشتراک"
    }
}

private fun statusColor(status: String): Color = when (status) {
    "ACTIVE" -> Ok
    "BLOCKED" -> Bad
    else -> Warn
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
        shape = RoundedCornerShape(percent = 50),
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
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(if (LocalXnetCompact.current) 14.dp else 18.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .size(if (LocalXnetCompact.current) 44.dp else 50.dp)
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
                            fontSize = 15.5.sp,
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
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            acc.username,
                            color = muted(),
                            fontSize = 13.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    StatusChip(acc.status, english)
                }
            }

            // Clean information cards
            Column(
                Modifier.padding(if (LocalXnetCompact.current) 12.dp else 14.dp),
                verticalArrangement = Arrangement.spacedBy(if (LocalXnetCompact.current) 8.dp else 10.dp)
            ) {

                // Password
                Surface(
                    Modifier.fillMaxWidth(),
                    shape = CornerShapeMd,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                    )
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = if (LocalXnetCompact.current) 9.dp else 12.dp),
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

                // Plan
                Surface(
                    Modifier.fillMaxWidth(),
                    shape = CornerShapeMd,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                    )
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = if (LocalXnetCompact.current) 9.dp else 13.dp),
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
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Status only: no expiry date, days left or remaining volume (audit 1).
                Surface(
                    Modifier.fillMaxWidth(),
                    shape = CornerShapeMd,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                    )
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .padding(horizontal = 14.dp, vertical = 13.dp),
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
                                statusShort(acc.status, english),
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                            )
                        }
                    }
                }
            }
        }
    }
}
/** Home subscription card: status and plan only (audit 1). Tap opens Account. */
@Composable
fun SubscriptionStrip(
    acc: Account,
    english: Boolean,
    onOpen: () -> Unit,
) {
    val context = LocalContext.current
    val reducedMotion = rememberReducedMotion()
    val usageMotion = rememberInfiniteTransition(label = "subscriptionCardMotion")
    val badgeBreathAnimated by usageMotion.animateFloat(
        initialValue = 1f,
        targetValue = 1.045f,
        animationSpec = infiniteRepeatable(tween(2200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "subscriptionBadgeBreath",
    )
    val badgeBreath = if (reducedMotion) 1f else badgeBreathAnimated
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
                    Modifier.size(50.dp).graphicsLayer { scaleX = badgeBreath; scaleY = badgeBreath }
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

private enum class ServerSort { DEFAULT, FASTEST, FAVORITES, NAME, COUNTRY }

/** Stable favorite/ping identity: survives list reordering, changes with the outbound. */
private fun serverKey(config: VpnConfig): String = "${config.id}:${config.outbound.hashCode()}"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServersScreen(
    ui: UiState, english: Boolean, onSelect: (Long) -> Unit,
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
    if (showImport) {
        ConfigImportDialog(
            english = english, value = importText,
            onValueChange = { importText = it },
            onDismiss = { showImport = false; importText = "" },
            onImport = { onImportConfig(importText) },
        )
    }
    // A malformed/legacy cache can contain repeated IDs. Keep rendering deterministic
    // and provide a unique Bundle-saveable key for every visible row.
    val serverConfigs = ui.configs.distinctBy { it.id to it.outbound }
    val connectedConfig = serverConfigs.firstOrNull { it.id == connectedId }
    val serverListState = rememberLazyListState()
    val compact = LocalXnetCompact.current

    var query by rememberSaveable { mutableStateOf("") }
    var sortName by rememberSaveable { mutableStateOf(ServerSort.DEFAULT.name) }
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

    val needle = query.trim().lowercase(Locale.ROOT)
    val filtered = if (needle.isEmpty()) serverConfigs else serverConfigs.filter { c ->
        needle in c.name.lowercase(Locale.ROOT) ||
            needle in c.country.lowercase(Locale.ROOT) ||
            needle in c.protocol.lowercase(Locale.ROOT)
    }
    val visibleConfigs = when (sort) {
        ServerSort.DEFAULT -> filtered
        ServerSort.FASTEST -> filtered.sortedWith(
            compareBy<VpnConfig> { pingResults[serverKey(it)]?.takeIf { ms -> ms > 0 } ?: Long.MAX_VALUE }
                .thenBy { it.priority }
                .thenBy { it.name.lowercase(Locale.ROOT) },
        )
        ServerSort.FAVORITES -> filtered.sortedByDescending { serverKey(it) in favorites }
        ServerSort.NAME -> filtered.sortedBy { it.name.lowercase(Locale.ROOT) }
        ServerSort.COUNTRY -> filtered.sortedWith(
            compareBy<VpnConfig> { it.country.lowercase(Locale.ROOT) }
                .thenBy { it.name.lowercase(Locale.ROOT) },
        )
    }

    fun toggleFavorite(config: VpnConfig) {
        val key = serverKey(config)
        val next = if (key in favorites) favorites - key else favorites + key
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
        val targets = visibleConfigs.take(80)
        if (targets.isEmpty()) return
        val generation = ++pingGeneration
        pinging = true
        pingDone = 0
        pingTotal = targets.size
        pingTargets = targets.mapTo(mutableSetOf()) { serverKey(it) }
        targets.forEach { pingResults.remove(serverKey(it)) }
        pingJob = scope.launch {
            try {
                val gate = Semaphore(6)
                coroutineScope {
                    targets.map { config ->
                        async(Dispatchers.IO) {
                            gate.withPermit {
                                ensureActive()
                                // Native probe is not interruptible; a cancel while it
                                // runs discards the result instead of publishing it.
                                val delay = runCatching { XrayCore.probe(config.outbound) }.getOrNull()
                                ensureActive()
                                withContext(Dispatchers.Main) {
                                    if (generation == pingGeneration) {
                                        pingResults[serverKey(config)] = delay?.ms?.takeIf { it > 0 } ?: -1L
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
        item(key = "refresh_account", contentType = "action") { RefreshAccountCard(english, loading = ui.isRefreshing, cardSurface = serversCardSurface) { vibrate(context); onRefresh() } }
        item(key = "import_config", contentType = "action") {
            AddLinkCard(english, serversCardSurface) { vibrate(context); showImport = true }
        }
        item(key = "server_controls", contentType = "controls") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = query, onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true, shape = RoundedCornerShape(percent = 50), colors = xnetFieldColors(),
                    placeholder = { Text(if (english) "Search name, country or protocol" else "جست‌وجوی نام، کشور یا پروتکل", fontSize = 13.sp) },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(20.dp)) },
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
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val sortOptions = listOf(
                        ServerSort.DEFAULT to if (english) "Default" else "پیش‌فرض",
                        ServerSort.FASTEST to if (english) "Fastest ping" else "سریع‌ترین پینگ",
                        ServerSort.FAVORITES to if (english) "Favorites" else "علاقه‌مندی‌ها",
                        ServerSort.NAME to if (english) "Name" else "نام",
                        ServerSort.COUNTRY to if (english) "Country" else "کشور",
                    )
                    sortOptions.forEach { (option, label) ->
                        FilterChip(
                            selected = sort == option,
                            onClick = { vibrate(context); sortName = option.name },
                            label = { Text(label, fontSize = 12.sp, maxLines = 1) },
                            modifier = Modifier.heightIn(min = 48.dp),
                            shape = RoundedCornerShape(percent = 50),
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = sort == option,
                                borderColor = MaterialTheme.colorScheme.outlineVariant,
                                selectedBorderColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    }
                }
                Button(
                    onClick = { vibrate(context); pingVisible() },
                    enabled = pinging || visibleConfigs.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    shape = RoundedCornerShape(percent = 50),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest, contentColor = MaterialTheme.colorScheme.onSurface),
                ) {
                    if (pinging) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (english) "Pinging ${localNum(pingDone, english)}/${localNum(pingTotal, english)} · tap to cancel"
                            else "تست پینگ ${localNum(pingDone, english)} از ${localNum(pingTotal, english)} · برای لغو لمس کنید",
                            fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1,
                        )
                    } else {
                        Icon(Icons.Filled.Speed, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (english) "Ping visible servers (${localNum(visibleConfigs.take(80).size, english)})"
                            else "تست پینگ سرورهای نمایان (${localNum(visibleConfigs.take(80).size, english)})",
                            fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1,
                        )
                    }
                }
            }
        }
        item(key = "auto_connection", contentType = "action") {
            AutoConnectionCard(
                english = english, selected = ui.selectedConfigId < 0,
                active = connectedId != null && ui.selectedConfigId < 0,
                viaName = connectedConfig?.name,
                cardSurface = serversCardSurface,
            ) { onSelect(-1) }
        }
        itemsIndexed(
            items = visibleConfigs,
            key = { index, config -> "${config.id}:${config.outbound.hashCode()}:$index" },
            contentType = { _, _ -> "server" },
        ) { _, c ->
            val key = serverKey(c)
            val probed = pingResults[key]
            ServerRow(
                flag = flagOf(c.country), title = c.name,
                sub = listOf(c.country, c.protocol.uppercase()).filter { it.isNotBlank() }.joinToString(" · "),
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
                onDelete = { onDeleteConfig(c.id) },
                favorite = key in favorites,
                onToggleFavorite = { toggleFavorite(c) },
            ) { onSelect(c.id) }
        }
        if (serverConfigs.isNotEmpty() && visibleConfigs.isEmpty()) {
            item(key = "servers_no_match", contentType = "empty_state") {
                Text(
                    if (english) "No server matches your search." else "سروری با این جست‌وجو پیدا نشد.",
                    color = muted(), fontSize = 13.sp,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    textAlign = TextAlign.Center,
                )
            }
        }
        if (serverConfigs.isEmpty()) item(key = "servers_empty", contentType = "empty_state") {
            ServersEmptyState(ui, english, refreshing = ui.isRefreshing, onRefresh = { vibrate(context); onRefresh() })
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
private fun AutoConnectionCard(english: Boolean, selected: Boolean, active: Boolean, viaName: String?, cardSurface: Color, onClick: () -> Unit) {
    val context = LocalContext.current
    val status = when {
        active -> if (english) "ACTIVE" else "فعال"
        selected -> if (english) "ENABLED" else "فعال"
        else -> if (english) "OFF" else "خاموش"
    }
    val statusTint = if (selected || active) Ok else muted()
    ServerActionSurface(cardSurface = cardSurface, onClick = { vibrate(context); onClick() }) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = if (LocalXnetCompact.current) 50.dp else 56.dp).padding(horizontal = if (LocalXnetCompact.current) 12.dp else 14.dp, vertical = if (LocalXnetCompact.current) 8.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ServerActionIcon(Icons.Filled.Autorenew, selected = selected || active)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(if (english) "Automatic connection" else "اتصال خودکار", color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    when {
                        active && !viaName.isNullOrBlank() -> if (english) "Connected through $viaName" else "متصل از طریق $viaName"
                        selected -> if (english) "Automatically select the best server" else "انتخاب خودکار بهترین سرور"
                        else -> if (english) "Tap to enable automatic selection" else "برای فعال‌سازی انتخاب خودکار لمس کنید"
                    },
                    color = muted(), fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
            Surface(color = statusTint.copy(alpha = .12f), shape = RoundedCornerShape(percent = 50)) {
                Text(status, Modifier.padding(horizontal = 9.dp, vertical = 5.dp), color = statusTint, fontSize = 9.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
            Spacer(Modifier.width(7.dp))
            Icon(if (selected) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked, null, tint = if (selected) Ok else muted().copy(alpha = .65f), modifier = Modifier.size(19.dp))
        }
    }
}

@Composable
private fun ServerActionSurface(
    cardSurface: Color,
    shape: RoundedCornerShape = CornerShapeLg,
    enabled: Boolean = true,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(shape)
            .semantics(mergeDescendants = true) {}
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        shape = shape,
        color = cardSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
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
private fun ServersEmptyState(ui: UiState, english: Boolean, refreshing: Boolean = false, onRefresh: () -> Unit = {}) {
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    val isError = ui.blockMessage != null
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
            ui.blockMessage ?: if (english) "No server available yet" else "فعلاً سروری در دسترس نیست",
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
            shape = RoundedCornerShape(percent = 50),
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
            shape = RoundedCornerShape(percent = 50),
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
    connectedLabel: String? = null, pingText: String? = null,
    selectedLabel: String? = null, spaced: Boolean = false,
    english: Boolean = false, deletable: Boolean = false,
    onDelete: () -> Unit = {},
    favorite: Boolean = false,
    onToggleFavorite: (() -> Unit)? = null,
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
    val accent = if (connected) Cyan else scheme.primary
    // Surfaces come from the theme colorScheme (audit 18); green only marks live/connected.
    val cardSurface = when {
        connected -> Cyan.copy(alpha = if (isDarkTheme()) 0.14f else 0.10f)
        selected -> scheme.surfaceContainerHighest
        else -> scheme.surfaceContainerHigh
    }
    val cardBorder = when {
        connected -> Cyan
        selected -> scheme.primary
        else -> scheme.outlineVariant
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
                Box(
                    Modifier.fillMaxSize().background(Color(0xFFF04444)),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    Box(
                        Modifier.width(revealWidth).fillMaxHeight().heightIn(min = 48.dp)
                            .clickable(
                                role = Role.Button,
                                onClickLabel = if (english) "Delete $title" else "حذف $title",
                            ) { confirmDelete = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = if (english) "Delete" else "حذف",
                            tint = Color.White,
                            modifier = Modifier.size(25.dp).scale(0.72f + 0.28f * deleteIconProgress),
                        )
                    }
                }
            }

            // Keep physical row order fixed in Persian and English. This places the
            // English server name/subtitle on the left in both app languages.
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
                            if (selected) selectedLabel else null,
                            pingText,
                        ).joinToString(" · ")
                    }
                    .clickable(
                        role = Role.Button,
                        onClickLabel = if (english) "Select $title" else "انتخاب $title",
                    ) {
                        if (swipeOffset < -revealPx * 0.25f) {
                            settleSwipe(0f)
                        } else {
                            vibrate(context)
                            onClick()
                        }
                    }
                    .padding(horizontal = if (LocalXnetCompact.current) 10.dp else 12.dp, vertical = if (LocalXnetCompact.current) 7.dp else 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Server identity is already represented by the flag in its name.
                // Do not add the crossed-out globe tile from the reference image.
                Column(
                            Modifier.weight(1f).padding(horizontal = 4.dp),
                            horizontalAlignment = Alignment.Start,
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    title,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = if (LocalXnetCompact.current && androidx.compose.ui.platform.LocalDensity.current.fontScale < 1.15f) 15.5.sp else 17.sp,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Left,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        textDirection = androidx.compose.ui.text.style.TextDirection.ContentOrLtr,
                                    ),
                                )
                        }
                        if (sub.isNotBlank()) {
                            Text(
                                sub,
                                modifier = Modifier.fillMaxWidth(),
                                color = muted(),
                                fontSize = 12.sp,
                                textAlign = TextAlign.Left,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    textDirection = androidx.compose.ui.text.style.TextDirection.Ltr,
                                ),
                            )
                        }
                if (connected && connectedLabel != null) {
                    Text(
                        connectedLabel,
                        color = Cyan,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.bodySmall.copy(
                            textDirection = androidx.compose.ui.text.style.TextDirection.ContentOrLtr,
                        ),
                    )
                }
            }
            Column(
                        Modifier.width(if (LocalXnetCompact.current) 64.dp else 76.dp),
                        horizontalAlignment = Alignment.Start,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        if (pingText != null) {
                            Text(
                                pingText.trim(),
                                modifier = Modifier.fillMaxWidth(),
                                color = if (connected) Cyan else muted(),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Left,
                                maxLines = 1,
                                softWrap = false,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    textDirection = androidx.compose.ui.text.style.TextDirection.Ltr,
                                ),
                            )
                        }
                    }
                    Spacer(Modifier.width(5.dp))
                    if (onToggleFavorite != null) {
                        // Room for the 48dp favorite button overlaid at the row end.
                        Spacer(Modifier.width(44.dp))
                    } else {
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = muted().copy(alpha = .8f),
                            modifier = Modifier.size(25.dp),
                        )
                    }
                }
            }
        }
        if (selected || connected) {
            Icon(
                if (connected) Icons.Filled.Verified else Icons.Filled.CheckCircle,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.align(Alignment.TopEnd)
                    .padding(top = 8.dp, end = if (onToggleFavorite != null) 54.dp else 10.dp)
                    .size(16.dp),
            )
        }
        // Sibling overlay (not inside the merged-semantics row) so TalkBack can
        // reach it as its own button; slides with the row during delete-swipe.
        if (onToggleFavorite != null) {
            IconButton(
                onClick = { vibrate(context); onToggleFavorite() },
                modifier = Modifier.align(Alignment.CenterEnd)
                    .padding(end = 2.dp)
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
                    tint = if (favorite) Warn else muted().copy(alpha = .75f),
                    modifier = Modifier.size(24.dp),
                )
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
            icon = { Icon(Icons.Filled.DeleteOutline, null, tint = Bad) },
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
fun AccountScreen(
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
) {
    var confirm by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val accountListState = rememberLazyListState()
    val compact = LocalXnetCompact.current

    LazyColumn(
        state = accountListState,
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(horizontal = if (compact) 14.dp else 16.dp, vertical = if (compact) 12.dp else 18.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp),
    ) {
        item(key = "account_header", contentType = "header") {
            AccountScreenHeader(english)
        }
        if (acc != null) {
            item(key = "subscription_panel", contentType = "card") { SubscriptionPanel(acc, password, english) }
        } else {
            item(key = "account_fallback", contentType = "card") {
                AccountIdentityFallback(usernameFallback, english, onOpenLogin, guestMode)
            }
        }

        item(key = "account_settings", contentType = "card") {
            AccountSettingsCard {
                SettingRow(icon = if (darkMode) Icons.Filled.DarkMode else Icons.Filled.LightMode, title = if (english) "Dark mode" else "حالت تاریک", subtitle = if (english) "Premium dark interface" else "ظاهر تیره و حرفه‌ای") {
                    Switch(
                        checked = darkMode, onCheckedChange = { vibrate(context); onDarkModeChange(it) },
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
            VpnSettingsCard(english)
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
                        tint = Bad,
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
            icon = { Icon(Icons.AutoMirrored.Filled.Logout, null, tint = Bad) },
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
        Box(Modifier.size(38.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = .10f)).border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = .4f), CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.VerifiedUser, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        }
    }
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
        Column(Modifier.padding(horizontal = if (LocalXnetCompact.current) 12.dp else 14.dp, vertical = if (LocalXnetCompact.current) 6.dp else 8.dp), content = content)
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
private fun VpnSettingsCard(english: Boolean) {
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
    var showAppPicker by remember { mutableStateOf(false) }
    var showPrivacy by remember { mutableStateOf(false) }
    var diagnosticsCopied by remember { mutableStateOf(false) }
    var updateChecking by remember { mutableStateOf(false) }
    var updateAvailableVersion by remember { mutableStateOf<String?>(null) }
    var updateUpToDate by remember { mutableStateOf(false) }
    var updateFailed by remember { mutableStateOf(false) }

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
            },
            height = 48.dp,
            fillWidth = true,
        )
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = { vibrate(context); showAppPicker = true },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            shape = RoundedCornerShape(percent = 50),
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
            if (english) "Split-tunneling changes apply on the next connection."
            else "تغییر تفکیک ترافیک از اتصال بعدی اعمال می‌شود.",
            color = muted(), fontSize = 11.sp,
            modifier = Modifier.padding(top = 6.dp, bottom = 4.dp),
        )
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
            title = if (english) "Check for updates" else "بررسی به‌روزرسانی",
            subtitle = when {
                updateChecking -> if (english) "Checking…" else "در حال بررسی…"
                updateAvailableVersion != null -> if (english) {
                    "Version $updateAvailableVersion — tap to open @xnet3"
                } else {
                    "نسخهٔ $updateAvailableVersion آماده است — لمس برای @xnet3"
                }
                updateUpToDate -> if (english) {
                    "You have the latest version (${com.milad.vpn.BuildConfig.VERSION_NAME})"
                } else {
                    "آخرین نسخه را دارید (${com.milad.vpn.BuildConfig.VERSION_NAME})"
                }
                updateFailed -> if (english) "Check failed — tap to retry" else "بررسی ناموفق بود — برای تلاش دوباره لمس کنید"
                else -> if (english) "Installed: ${com.milad.vpn.BuildConfig.VERSION_NAME}" else "نسخه نصب‌شده: ${com.milad.vpn.BuildConfig.VERSION_NAME}"
            },
            tint = MaterialTheme.colorScheme.primary,
            onClick = {
                vibrate(context)
                if (updateAvailableVersion != null) {
                    runCatching { uriHandler.openUri("https://t.me/xnet3") }
                } else if (!updateChecking) {
                    updateChecking = true
                    updateFailed = false
                    updateUpToDate = false
                    scope.launch {
                        try {
                            val info = withContext(Dispatchers.IO) { Repository.api.appVersion() }
                            if (info.latestVersionCode > com.milad.vpn.BuildConfig.VERSION_CODE) {
                                updateAvailableVersion = info.latestVersion.ifBlank { info.latestVersionCode.toString() }
                                Repository.session.appendDiagnostic("update_available")
                            } else {
                                updateUpToDate = true
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            updateFailed = true
                            Repository.session.appendDiagnostic("update_check_failed")
                        } finally {
                            updateChecking = false
                        }
                    }
                }
            },
        )
    }

    if (showAppPicker) {
        SplitTunnelAppPickerDialog(
            english = english,
            initialPackages = splitPackages,
            onDismiss = { showAppPicker = false },
            onSave = { packages ->
                splitPackages = packages
                Repository.session.splitTunnelPackages = packages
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
                    if (english) "Download, install, connect: pick a server (or Auto) on the Servers tab, then tap the orb on Home."
                    else "دانلود کن، نصب کن، وصل شو: در بخش سرورها یک سرور (یا حالت خودکار) انتخاب کنید و در خانه گوی را لمس کنید.",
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
                    "Only apps with a launcher icon are listed. Changes apply on the next connection."
                } else {
                    "فقط برنامه‌های دارای آیکن در فهرست برنامه‌ها نشان داده می‌شوند. تغییرات از اتصال بعدی اعمال می‌شود."
                },
                color = muted(), fontSize = 12.sp,
            )
            OutlinedTextField(
                value = query, onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true, shape = RoundedCornerShape(percent = 50), colors = xnetFieldColors(),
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
                    color = Bad, fontSize = 13.sp,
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
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 0.dp,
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
            .clip(RoundedCornerShape(percent = 50))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(percent = 50))
            .padding(3.dp),
    ) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            val reducedMotion = LocalReducedMotion.current
            val segmentBg by animateColorAsState(
                if (on) MaterialTheme.colorScheme.primary else Color.Transparent,
                if (reducedMotion) tween(0) else spring(dampingRatio = 0.9f, stiffness = 500f),
                label = "segmentBg",
            )
            val segmentScale by animateFloatAsState(
                if (on && !reducedMotion) 1.02f else 1f,
                if (reducedMotion) tween(0) else spring(dampingRatio = 0.74f, stiffness = 520f),
                label = "segmentScale",
            )
            Box(
                Modifier
                    .then(if (fillWidth) Modifier.weight(1f) else Modifier)
                    .fillMaxHeight()
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .graphicsLayer { scaleX = segmentScale; scaleY = segmentScale }
                    .clip(RoundedCornerShape(percent = 50))
                    .background(segmentBg)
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
