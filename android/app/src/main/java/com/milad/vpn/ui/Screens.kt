package com.milad.vpn.ui

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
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
import com.milad.vpn.data.Announcement
import com.milad.vpn.data.VpnConfig
import com.milad.vpn.vpn.Phase
import com.milad.vpn.vpn.VpnStatus
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

// ------------------------------------------------------------------------------------ tokens
private const val DEVELOPER_NAME = "M.R"
private const val APP_TITLE = "Xnet"

private val CardShape = RoundedCornerShape(18.dp)
private val HomeCardShape = RoundedCornerShape(20.dp)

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
                    TextButton(onClick = onReturnToGuest) {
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
                    .background(Brush.radialGradient(listOf(BrandDeep.copy(alpha = .75f), MaterialTheme.colorScheme.surface)))
                    .border(1.5.dp, Cyan.copy(alpha = 0.72f), CircleShape),
                contentAlignment = Alignment.Center,
            ) { Image(painterResource(R.drawable.xnet_logo), contentDescription = null, modifier = Modifier.size(if (compact) 46.dp else 54.dp)) }
            Spacer(Modifier.height(if (compact) 10.dp else 14.dp))
            Text(APP_TITLE.uppercase(), color = MaterialTheme.colorScheme.onSurface, fontSize = if (compact) 27.sp else 30.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = if (english) 7.sp else 2.sp)
            Text(
                if (english) "PRIVATE NETWORK ACCESS" else "دسترسی به شبکه خصوصی",
                color = muted(), fontSize = 11.sp, letterSpacing = if (english) 2.sp else 0.sp,
            )
            Spacer(Modifier.height(if (compact) 18.dp else 26.dp))

            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth().widthIn(max = 420.dp),
            ) {
                Column(Modifier.padding(if (compact) 16.dp else 22.dp), verticalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 14.dp)) {
                    Text(if (registerMode) { if (english) "Create your account" else "ساخت حساب رایگان" } else { if (english) "Enter the network" else "ورود به شبکه" }, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                    Text(
                        if (registerMode) { if (english) "Create an account to get free XNET access." else "حساب بساز تا دسترسی رایگان XNET به‌صورت خودکار فعال شود." } else { if (english) "Sign in with your XNET account." else "با حساب کاربری XNET خود وارد شوید." },
                        color = muted(), fontSize = 13.sp,
                    )
                    OutlinedTextField(
                        value = user, onValueChange = { user = it },
                        label = { Text(if (english) "Username" else "نام کاربری") },
                        leadingIcon = { Icon(Icons.Filled.Person, null) },
                        singleLine = true, shape = RoundedCornerShape(14.dp), colors = xnetFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next),
                    )
                    OutlinedTextField(
                        value = pass, onValueChange = { pass = it },
                        label = { Text(if (english) "Password" else "رمز عبور") },
                        leadingIcon = { Icon(Icons.Filled.Lock, null) },
                        singleLine = true, shape = RoundedCornerShape(14.dp), colors = xnetFieldColors(),
                        modifier = Modifier.fillMaxWidth(),
                        visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                        trailingIcon = {
                            IconButton(onClick = { vibrate(context); show = !show }) {
                                Icon(if (show) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, null)
                            }
                        },
                    )
                    AnimatedVisibility(visible = error != null, enter = fadeIn(), exit = fadeOut()) {
                        Surface(color = Bad.copy(alpha = 0.12f), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.ErrorOutline, null, tint = Bad, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(error.orEmpty(), color = Bad, fontSize = 13.sp)
                            }
                        }
                    }
                    GradientButton(
                        text = if (registerMode) { if (english) "Create account" else "ایجاد حساب" } else { if (english) "Sign in" else "ورود" },
                        loading = loading,
                        onClick = { vibrate(context); if (registerMode) onRegister(user, pass) else onLogin(user, pass) },
                    )
                    TextButton(
                        onClick = { registerMode = !registerMode },
                        enabled = !loading,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (registerMode) { if (english) "Already have an account? Sign in" else "حساب داری؟ وارد شو" }
                            else { if (english) "New to XNET? Create a free account" else "حساب نداری؟ ثبت‌نام رایگان" })
                    }
                    OutlinedButton(
                        onClick = { vibrate(context); showImport = true },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(15.dp),
                        border = BorderStroke(1.dp, Cyan.copy(alpha = 0.65f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Cyan),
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

@Composable
private fun ConfigImportDialog(
    english: Boolean, value: String, onValueChange: (String) -> Unit,
    onDismiss: () -> Unit, onImport: suspend () -> String?,
) {
    val scope = rememberCoroutineScope()
    var importing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = { if (!importing) onDismiss() },
        title = { Text(if (english) "Import VPN subscription" else "واردکردن اشتراک VPN", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (english) "Paste a subscription URL, a Base64 subscription, or one or more VLESS, VMess, Trojan or Shadowsocks links. Imported servers stay on this device."
                    else "لینک سابسکریپشن، متن Base64 اشتراک یا یک/چند لینک VLESS، VMess، Trojan و Shadowsocks را وارد کن. سرورها فقط روی همین گوشی ذخیره می‌شوند.",
                    color = muted(), fontSize = 12.sp,
                )
                OutlinedTextField(value = value, onValueChange = { onValueChange(it); error = null },
                    modifier = Modifier.fillMaxWidth(), minLines = 3, maxLines = 6,
                    placeholder = { Text("https://…  یا  vless://…") }, shape = RoundedCornerShape(14.dp), enabled = !importing)
                if (error != null) Text(error!!, color = Bad, fontSize = 12.sp)
                if (importing) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(Modifier.size(17.dp), strokeWidth = 2.dp)
                    Text(if (english) "Downloading and reading subscription…" else "در حال دریافت و خواندن اشتراک…", color = muted(), fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = value.isNotBlank() && !importing, onClick = {
                scope.launch {
                    importing = true
                    val result = runCatching { onImport() }.getOrElse { it.message ?: "Import failed" }
                    importing = false
                    if (result == null) onDismiss() else error = result
                }
            }) { Text(if (english) "Import and continue" else "ذخیره و ادامه") }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !importing) { Text(if (english) "Cancel" else "انصراف") } },
    )
}

@Composable
private fun GradientButton(text: String, loading: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(if (LocalXnetCompact.current) 48.dp else 52.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.primary.copy(alpha = if (loading) 0.6f else 1f))
            .clickable(enabled = !loading, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (loading) CircularProgressIndicator(Modifier.size(22.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp)
        else Text(text, color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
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

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = {
            XnetSystemSnackbarHost(snack)
        },
        // xnet-ui-polish-v1: we handle system bars ourselves (edge-to-edge)
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = { XnetBottomBar(tab, english, compact) { index -> if (tab != index) { vibrate(context); tab = index } } },
    ) { pad ->
        Box(
            Modifier.padding(pad).fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                // Home paints its background behind the status bar and pads its own content
                .then(if (tab == 0) Modifier else Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))),
        ) {
            if (tab != 0) HomeBackdrop(Cyan, 0.4f)
            // Keep all primary page content within a consistent readable width.
            // On phones this remains edge-to-edge; on wider devices it is centered.
            Box(
                Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter,
            ) {
                Box(
                    Modifier.fillMaxHeight().widthIn(max = 560.dp).fillMaxWidth(),
                ) {
                    when (tab) {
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

@Composable
private fun XnetSystemSnackbarHost(hostState: SnackbarHostState) {
    SnackbarHost(hostState) { data ->
        // The host uses an indefinite Material snackbar and dismisses it after exactly 3 seconds.
        // Timing starts only once the message is actually visible, including queued messages.
        LaunchedEffect(data) {
            delay(3_000)
            data.dismiss()
        }

        val message = data.visuals.message.lowercase()
        val isError = listOf("خطا", "ناموفق", "error", "failed", "failure").any(message::contains)
        val isSuccess = listOf("موفق", "success", "connected", "اتصال برقرار", "ذخیره شد", "به‌روزرسانی شد", "بروزرسانی شد").any(message::contains)
        val accent = when {
            isError -> Bad
            isSuccess -> Ok
            else -> Cyan
        }
        val statusIcon: ImageVector = when {
            isError -> Icons.Filled.ErrorOutline
            isSuccess -> Icons.Filled.CheckCircle
            else -> Icons.Filled.Info
        }

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            shape = RoundedCornerShape(17.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(
                1.dp,
                Brush.linearGradient(
                    listOf(accent.copy(alpha = 0.62f), MaterialTheme.colorScheme.outlineVariant, accent.copy(alpha = 0.24f)),
                ),
            ),
            shadowElevation = 12.dp,
        ) {
            Row(
                modifier = Modifier.padding(start = 13.dp, end = 7.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(accent.copy(alpha = 0.13f))
                        .border(1.dp, accent.copy(alpha = 0.28f), RoundedCornerShape(12.dp)),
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
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(4.dp))
                IconButton(onClick = data::dismiss, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Filled.Close, contentDescription = "Dismiss message", tint = muted(), modifier = Modifier.size(17.dp))
                }
            }
        }
    }
}

@Composable
private fun AccountIdentityFallback(username: String?, english: Boolean, onClick: () -> Unit = {}, guestMode: Boolean = false) {
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick),
        shape = CardShape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            Modifier.padding(16.dp),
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

/** High-contrast XNET navigation with clear labels and distinctive section icons. */
@Composable
private fun XnetBottomBar(tab: Int, english: Boolean, compact: Boolean, onSelect: (Int) -> Unit) {
    val labels = if (english) listOf("Home", "Servers", "Buy", "Account") else listOf("خانه", "سرورها", "خرید", "حساب")
    val icons = listOf(Icons.Filled.Home, Icons.Filled.Dns, Icons.Filled.ShoppingCart, Icons.Filled.AccountCircle)
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background)) {
        HorizontalDivider(color = xnetBorder().copy(alpha = .8f))
        Box(Modifier.fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
            .padding(horizontal = if (compact) 12.dp else 16.dp, vertical = if (compact) 6.dp else 8.dp), contentAlignment = Alignment.Center) {
            Row(Modifier.widthIn(max = 560.dp).fillMaxWidth().height(if (compact) 66.dp else 76.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .98f))
                .border(1.dp, xnetBorder(), RoundedCornerShape(22.dp))
                .padding(horizontal = 6.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                labels.forEachIndexed { i, label ->
                    val selected = tab == i
                    val tint by animateColorAsState(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = .82f), tween(220), label = "navTint")
                    Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(16.dp))
                        .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(i) }),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Icon(icons[i], contentDescription = label, tint = tint, modifier = Modifier.size(if (compact) 22.dp else 25.dp))
                        Spacer(Modifier.height(3.dp))
                        Text(label, color = tint, fontSize = if (compact && androidx.compose.ui.platform.LocalDensity.current.fontScale < 1.15f) 11.sp else 12.sp,
                            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold, maxLines = 1, lineHeight = 15.sp)
                        Spacer(Modifier.height(3.dp))
                        Box(Modifier.width(if (selected) 20.dp else 5.dp).height(3.dp)
                            .clip(RoundedCornerShape(50)).background(if (selected) tint else tint.copy(alpha = .35f)))
                    }
                }
            }
        }
    }
}


// ------------------------------------------------------------------------------------- home
private data class PhaseLook(val label: String, val color: Color, val deep: Color)

private fun phaseLook(vpn: VpnStatus, english: Boolean): PhaseLook = if (vpn.phase == Phase.DISCONNECTED && vpn.isQuotaExceeded) {
    PhaseLook(if (english) "Data used up" else "حجم تمام شد", Bad, Color(0xFFB91C1C))
} else if (vpn.isError) {
    PhaseLook(if (english) "Error" else "خطا", Bad, Color(0xFFB91C1C))
} else when (vpn.phase) {
    Phase.CONNECTED -> PhaseLook(if (english) "Connected" else "متصل", Ok, OkDeep)
    Phase.CONNECTING -> PhaseLook(if (english) "Connecting…" else "در حال اتصال…", Warn, Color(0xFFEA580C))
    Phase.RECONNECTING -> PhaseLook(if (english) "Reconnecting…" else "در حال اتصال مجدد…", Warn, Color(0xFFEA580C))
    Phase.DISCONNECTED -> PhaseLook(if (english) "Disconnected" else "قطع", Steel, SteelDeep)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(ui: UiState, vpn: VpnStatus, english: Boolean, onOpenServers: () -> Unit, onOpenAccount: () -> Unit = {}, announcements: List<Announcement> = emptyList(), onToggle: () -> Unit) {
    val look = phaseLook(vpn, english)
    val accent by animateColorAsState(look.color, tween(420), label = "homeAccent")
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
        HomeBackdrop(accent, if (vpn.phase == Phase.CONNECTED) .95f else .34f)
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
            val compact = LocalXnetCompact.current || maxHeight < 720.dp || fontScale >= 1.15f
            val orbSize = when {
                maxHeight < 600.dp -> 168.dp
                maxHeight < 680.dp -> 188.dp
                maxWidth < 340.dp -> 190.dp
                fontScale >= 1.30f -> 190.dp
                maxHeight < 740.dp || LocalXnetCompact.current -> 215.dp
                else -> 250.dp
            }
            val horizontalPadding = if (maxWidth < 360.dp) 14.dp else 20.dp
            Column(
                Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
                    .verticalScroll(rememberScrollState()).padding(horizontal = horizontalPadding),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
            Column(Modifier.widthIn(max = 540.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(if (compact) 8.dp else 18.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = if (compact) 68.dp else 83.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Match the supplied reference at 80% scale: glowing logo, divider, then stacked wordmark.
                    Box(
                        Modifier
                            .size(if (compact) 52.dp else 64.dp)
                            .clip(RoundedCornerShape(if (compact) 18.dp else 22.dp))
                            .background(
                                Brush.radialGradient(
                                    listOf(accent.copy(alpha = .24f), MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = .96f)),
                                ),
                            )
                            .border(1.2.dp, accent.copy(alpha = .72f), RoundedCornerShape(if (compact) 18.dp else 22.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            painter = painterResource(R.drawable.xnet_logo),
                            contentDescription = "XNET",
                            modifier = Modifier.size(if (compact) 42.dp else 50.dp),
                        )
                    }
                    Spacer(Modifier.width(if (compact) 9.dp else 13.dp))
                    Box(
                        Modifier
                            .width(1.dp)
                            .height(if (compact) 38.dp else 46.dp)
                            .background(accent.copy(alpha = .72f)),
                    )
                    Spacer(Modifier.width(if (compact) 10.dp else 16.dp))
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.Start,
                    ) {
                        Text(
                            if (english) "PRIVATE NETWORK" else "شبکه خصوصی",
                            color = muted(),
                            fontSize = if (compact) 12.sp else 14.5.sp,
                            fontWeight = FontWeight.Medium,
                            letterSpacing = if (english) 1.5.sp else 0.sp,
                            lineHeight = 19.sp,
                        )
                        Text(
                            "XNET",
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = if (compact) 26.sp else 30.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 4.sp,
                            lineHeight = 35.sp,
                        )
                    }
                    if (announcements.isNotEmpty()) {
                        NotificationBell(
                            unreadCount = unreadAnnouncements,
                            english = english,
                            onClick = { showAnnouncementList = true },
                        )
                        Spacer(Modifier.width(7.dp))
                    }
                    StatusChip(look.label, english, onDark = true, stateColor = accent)
                }
                Spacer(Modifier.height(if (compact) 9.dp else 18.dp))
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(MaterialTheme.colorScheme.surface.copy(alpha = .94f)).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(28.dp)).padding(top = if (compact) 12.dp else 20.dp, bottom = if (compact) 10.dp else 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (english) "CONNECTION STATUS" else "وضعیت اتصال", color = muted(), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                    Spacer(Modifier.height(5.dp))
                    Text(if (english) look.label.uppercase() else look.label, color = accent, fontSize = 19.sp, fontWeight = FontWeight.Bold, letterSpacing = if (english) 2.3.sp else 0.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(hint, color = muted(), fontSize = 12.sp, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(if (compact) 5.dp else 10.dp))
                    ConnectionOrb(vpn.phase, look, onToggle, orbSize)
                    if (vpn.phase == Phase.CONNECTED) {
                        var tick by remember { mutableIntStateOf(0) }
                        LaunchedEffect(Unit) { while (true) { delay(1000); tick++ } }
                        key(tick) { Text(Format.duration(vpn.connectedSince), color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
                    }
                }
                Spacer(Modifier.height(if (compact) 7.dp else 12.dp))
                AnimatedVisibility(
                    visible = announcements.isNotEmpty(),
                    enter = fadeIn(tween(220)) + expandVertically(tween(220)),
                    exit = fadeOut(tween(160)) + shrinkVertically(tween(160)),
                ) {
                    AnnouncementTicker(
                        announcement = tickerAnnouncement,
                        english = english,
                        onClick = { showAnnouncementList = true },
                    )
                }
                if (announcements.isNotEmpty()) Spacer(Modifier.height(if (compact) 7.dp else 12.dp))
                HomeServerSelector(flagOf(shown?.country ?: ""), name, details.ifBlank { if (english) "Automatic selection" else "انتخاب خودکار" }, accent, vpn.pingMs?.let { "${Format.num(it)} ms" }, vpn.phase == Phase.CONNECTED, onOpenServers)
                if (ui.account != null) {
                    Spacer(Modifier.height(if (compact) 9.dp else 16.dp))
                    SubscriptionStrip(ui.account, ui.subscriptionUsage, english, onOpenAccount)
                } else {
                    com.milad.vpn.data.Repository.session.username?.let { username ->
                        Spacer(Modifier.height(if (compact) 9.dp else 16.dp))
                        AccountIdentityFallback(username, english, onOpenAccount, com.milad.vpn.data.Repository.session.guestMode)
                    }
                }
                Spacer(Modifier.height(if (compact) 12.dp else 22.dp))
            }
            }
        }
        if (showAnnouncementList) {
            ModalBottomSheet(
                onDismissRequest = { showAnnouncementList = false },
                containerColor = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
            ) {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 560.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp).padding(bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(if (english) "XNET ANNOUNCEMENTS" else "اطلاعیه‌های XNET", fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
                    Text(if (english) "Service news and important updates" else "آخرین اخبار و اطلاع‌رسانی‌های سرویس", color = muted(), fontSize = 12.sp)
                    announcements.forEach { item ->
                        val isRead = com.milad.vpn.data.Repository.session.isAnnouncementRead(item.id)
                        Surface(
                            modifier = Modifier.fillMaxWidth().clickable {
                                if (!isRead) {
                                    com.milad.vpn.data.Repository.session.markAnnouncementRead(item.id)
                                    readRevision++
                                }
                            },
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, if (isRead) MaterialTheme.colorScheme.outlineVariant else Cyan.copy(alpha = .42f)),
                        ) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        Modifier.size(36.dp).clip(RoundedCornerShape(11.dp))
                                            .background(Cyan.copy(alpha = .12f)),
                                        contentAlignment = Alignment.Center,
                                    ) { Icon(Icons.Filled.Campaign, null, tint = Cyan, modifier = Modifier.size(19.dp)) }
                                    Spacer(Modifier.width(10.dp))
                                    Text(item.title, modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold)
                                    if (!isRead) {
                                        Box(Modifier.size(8.dp).clip(CircleShape).background(Bad))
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
    var pulse by remember(unreadCount) { mutableStateOf(false) }
    LaunchedEffect(unreadCount) {
        if (unreadCount > 0) repeat(3) {
            pulse = true
            delay(170)
            pulse = false
            delay(230)
        }
    }
    val scale by animateFloatAsState(if (pulse) 1.10f else 1f, tween(180), label = "announcementBellScale")
    val rotation by animateFloatAsState(if (pulse) 9f else 0f, tween(180), label = "announcementBellRotation")
    Box(
        Modifier.size(38.dp).graphicsLayer { scaleX = scale; scaleY = scale; rotationZ = rotation }
            .clip(CircleShape)
            .background(Cyan.copy(alpha = if (unreadCount > 0) .13f else .07f))
            .border(1.dp, Cyan.copy(alpha = if (unreadCount > 0) .55f else .22f), CircleShape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (unreadCount > 0) Icons.Filled.NotificationsActive else Icons.Filled.NotificationsNone,
            contentDescription = if (english) "Announcements" else "اطلاعیه‌ها",
            tint = if (unreadCount > 0) Cyan else muted(),
            modifier = Modifier.size(20.dp),
        )
        if (unreadCount > 0) {
            // Center the red count just above the bell icon.
            Box(
                Modifier.align(Alignment.TopCenter).offset(y = 1.dp)
                    .defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
                    .clip(CircleShape)
                    .background(Bad)
                    .border(1.5.dp, MaterialTheme.colorScheme.background, CircleShape)
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (unreadCount > 9) "9+" else unreadCount.toString(),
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
    val motion = rememberInfiniteTransition(label = "announcementTickerMotion")
    val glow by motion.animateFloat(
        initialValue = 0.18f,
        targetValue = 0.42f,
        animationSpec = infiniteRepeatable(tween(1900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "announcementTickerGlow",
    )
    val iconTilt by motion.animateFloat(
        initialValue = -4f,
        targetValue = 4f,
        animationSpec = infiniteRepeatable(tween(1700, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "announcementTickerIcon",
    )
    val textDrift by motion.animateFloat(
        initialValue = -3f,
        targetValue = 3f,
        animationSpec = infiniteRepeatable(tween(2600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "announcementTickerTextDrift",
    )
    val unread = !com.milad.vpn.data.Repository.session.isAnnouncementRead(announcement.id)
    Surface(
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)
            .clip(RoundedCornerShape(15.dp))
            .clickable(role = Role.Button, onClick = onClick),
        shape = RoundedCornerShape(15.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = .82f),
        border = BorderStroke(1.dp, Cyan.copy(alpha = if (unread) glow else .18f)),
        shadowElevation = if (unread && isDarkTheme()) 3.dp else 0.dp,
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // RTL layout places the announcement icon at the right edge.
            Box(
                Modifier.size(28.dp).clip(RoundedCornerShape(9.dp))
                    .background(Cyan.copy(alpha = .10f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.Campaign,
                    null,
                    tint = Cyan,
                    modifier = Modifier.size(18.dp).graphicsLayer {
                        rotationZ = if (unread) iconTilt else 0f
                    },
                )
            }
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    announcement.title,
                    modifier = Modifier.fillMaxWidth().graphicsLayer {
                        translationX = textDrift * density
                    },
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (unread) {
                Spacer(Modifier.width(5.dp))
                Box(Modifier.size(5.dp).clip(CircleShape).background(Cyan))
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
private fun HomeSectionLabel(text: String) { Text(text, Modifier.fillMaxWidth(), color = muted(), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.8.sp) }

@Composable
private fun ServerSelector(flag: String, title: String, sub: String, accent: Color, ping: String?, connected: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    Surface(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable { vibrate(context); onClick() }, shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, accent.copy(alpha = .28f)), shadowElevation = 0.dp) {
        Row(Modifier.padding(horizontal = 15.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(accent.copy(alpha = .11f)).border(1.dp, accent.copy(alpha = .36f), RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) { if (flag == "🌐") Icon(Icons.Filled.Language, null, tint = accent, modifier = Modifier.size(23.dp)) else Text(flag, fontSize = 20.sp) }; Spacer(Modifier.width(12.dp)); Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) { Text(title, color = MaterialTheme.colorScheme.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(sub, color = muted(), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) { ping?.let { Text(it, color = muted(), fontSize = 11.sp) }; if (connected) { Box(Modifier.size(6.dp).clip(CircleShape).background(Ok)); Text("LIVE", color = Ok, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp) } } }; Icon(Icons.Filled.Tune, null, tint = accent, modifier = Modifier.size(19.dp)) }
    }
}

@Composable
private fun HomeServerSelector(flag: String, title: String, sub: String, accent: Color, ping: String?, connected: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    val liveGreen = Ok
    val serverAccent = Cyan
    val serverMotion = rememberInfiniteTransition(label = "homeServerMotion")
    val serverGlow by serverMotion.animateFloat(
        initialValue = 0.24f,
        targetValue = 0.52f,
        animationSpec = infiniteRepeatable(tween(2100, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "homeServerGlow",
    )
    val serverBreath by serverMotion.animateFloat(
        initialValue = 1f,
        targetValue = 1.035f,
        animationSpec = infiniteRepeatable(tween(1900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "homeServerBreath",
    )
    val cardShape = RoundedCornerShape(20.dp)
    Surface(
        modifier = Modifier.fillMaxWidth().clip(cardShape).clickable { vibrate(context); onClick() },
        shape = cardShape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, serverAccent.copy(alpha = if (connected) serverGlow else .28f)),
        shadowElevation = 0.dp,
    ) {
        // Keep the same physical card layout in both app languages. Text direction is
        // resolved from each string, so English stays LTR even inside the Persian UI.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 15.dp, vertical = 14.dp),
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
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Start,
                        maxLines = 1,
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
                        maxLines = 1,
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
                                "LIVE",
                                color = liveGreen,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.sp,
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
                        .clip(RoundedCornerShape(15.dp))
                        .background(serverAccent.copy(alpha = .10f))
                        .border(1.dp, serverAccent.copy(alpha = .30f), RoundedCornerShape(15.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (flag == "🌐") {
                        Icon(Icons.Filled.Language, null, tint = serverAccent, modifier = Modifier.size(25.dp))
                    } else {
                        Text(flag, fontSize = 28.sp, lineHeight = 32.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun ConnectionOrb(phase: Phase, look: PhaseLook, onClick: () -> Unit, buttonSize: Dp = 250.dp) {
    val context = LocalContext.current
    val c1 by animateColorAsState(look.color, tween(420), label = "buttonAccent")
    val c2 by animateColorAsState(look.deep, tween(420), label = "buttonDeep")
    val busy = phase == Phase.CONNECTING || phase == Phase.RECONNECTING
    val connected = phase == Phase.CONNECTED
    val transition = rememberInfiniteTransition(label = "connectionRings")
    val phaseSweep by transition.animateFloat(0f, 360f, infiniteRepeatable(tween(2400, easing = LinearEasing)), label = "phaseSweep")
    val ripple by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "ripple")
    var pressed by remember { mutableStateOf(false) }
    val pressScale by animateFloatAsState(if (pressed) 0.94f else 1f, tween(120), label = "pressScale")
    LaunchedEffect(pressed) { if (pressed) { delay(140); pressed = false } }
    Box(Modifier.size(buttonSize), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val outer = size.minDimension * 0.47f
            val inner = size.minDimension * 0.31f
            drawCircle(Brush.radialGradient(listOf(c1.copy(alpha = if (connected) 0.28f else 0.10f), Color.Transparent), center, outer * 1.75f), outer * 1.75f, center)
            drawCircle(c1.copy(alpha = 0.10f), outer * 1.28f, center, style = Stroke(1.5f))
            drawCircle(c1.copy(alpha = if (connected) 0.64f else 0.28f), outer * 1.06f, center, style = Stroke(2.5f))
            drawCircle(c1.copy(alpha = 0.18f), outer * 0.88f, center, style = Stroke(1f))
            if (busy) {
                drawArc(c1.copy(alpha = 0.9f), phaseSweep, 85f, false, Offset(center.x - outer, center.y - outer), androidx.compose.ui.geometry.Size(outer * 2f, outer * 2f), style = Stroke(4f, cap = StrokeCap.Round))
                drawCircle(c1.copy(alpha = (1f - ripple) * 0.35f), inner + (outer - inner) * ripple, center, style = Stroke(2f))
            }
        }
        Box(
            Modifier.size(buttonSize * 0.62f).scale(pressScale).clip(CircleShape)
                .background(Brush.radialGradient(listOf(c2.copy(alpha = if (connected) 0.96f else 0.72f), MaterialTheme.colorScheme.surface)))
                .border(if (connected) 3.dp else 2.dp, c1.copy(alpha = if (connected) 1f else 0.72f), CircleShape)
                .clickable { pressed = true; vibrate(context, strong = true); onClick() },
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (busy) CircularProgressIndicator(Modifier.size(buttonSize * 0.21f), color = c1, strokeWidth = 3.dp)
                else Icon(if (connected) Icons.Filled.VerifiedUser else Icons.Filled.PowerSettingsNew, null, tint = if (connected) MaterialTheme.colorScheme.onSurface else c1, modifier = Modifier.size(buttonSize * 0.25f))
                Text(if (busy) "SYNCING" else if (connected) "PROTECTED" else if (phase == Phase.DISCONNECTED) "CONNECT" else "RETRY", color = if (connected) MaterialTheme.colorScheme.onSurface else c1, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
            }
        }
    }
}

@Composable
private fun StatCard(title: String, value: String, icon: ImageVector, tint: Color, modifier: Modifier) {
    Row(modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(tint.copy(alpha = 0.13f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(17.dp))
        }
        Spacer(Modifier.width(9.dp))
        Column {
            Text(title, fontSize = 11.sp, color = muted(), lineHeight = 14.sp, maxLines = 1)
            Text(value, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, lineHeight = 19.sp)
        }
    }
}

// ------------------------------------------------------------ subscription (xnet-subscription-v1)
// All values come from the signed-in user's /account response; the password is the one this
// device logged in with (encrypted in SessionStore). Nothing here is hard-coded.
private fun planLabel(acc: Account, english: Boolean): String {
    val sub = acc.subscriptionUsage
    val upstream = acc.subscriptionUserinfo
    val unlimited = sub?.unlimited ?: upstream?.unlimited ?: acc.unlimited
    val total = sub?.totalBytes ?: upstream?.totalBytes ?: acc.quotaBytes
    return if (unlimited || total <= 0L) {
        if (english) "Unlimited" else "نامحدود"
    } else {
        "${Format.bytes(total)} · ${if (english) "Data plan" else "حجمی"}"
    }
}

private fun statusColor(status: String): Color = when (status) {
    "ACTIVE" -> Ok
    "BLOCKED" -> Bad
    else -> Warn
}

private fun statusShort(status: String, english: Boolean): String = when (status) {
    "ACTIVE" -> if (english) "Active" else "فعال"
    "EXPIRED" -> if (english) "Expired" else "منقضی"
    "QUOTA_EXCEEDED" -> if (english) "Limit reached" else "اتمام حجم"
    "BLOCKED" -> if (english) "Blocked" else "مسدود"
    else -> status
}

private fun expiryLine(acc: Account, english: Boolean): String {
    val expiry = acc.subscriptionUserinfo?.expireAt ?: acc.expiresAt
    if (expiry == null) return if (english) "No expiry" else "بدون محدودیت زمانی"
    val d = acc.subscriptionUserinfo?.daysLeft ?: acc.daysLeft
    val left = when {
        d == null -> ""
        acc.status == "EXPIRED" || d <= 0 -> if (english) " · expired" else " · منقضی شده"
        else -> if (english) " · $d days left" else " · ${Format.num(d)} روز مانده"
    }
    return "${if (english) "Expires" else "انقضا"} ${Format.date(expiry)}$left"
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
private fun StatusChip(status: String, english: Boolean, onDark: Boolean = false, stateColor: Color? = null) {
    val c = stateColor ?: statusColor(status)
    Surface(
        color = if (onDark) c.copy(alpha = 0.16f) else c.copy(alpha = 0.14f),
        shape = RoundedCornerShape(50),
    ) {
        Row(Modifier.padding(horizontal = 11.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(c))
            Spacer(Modifier.width(6.dp))
            Text(
                statusShort(status, english), fontSize = 12.sp, fontWeight = FontWeight.Bold,
                color = if (onDark) Color.White else c,
            )
        }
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
    val expiryDays = acc.subscriptionUserinfo?.daysLeft ?: acc.daysLeft
    val expiresSoon = expiryDays != null && expiryDays <= 3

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
                Modifier.padding(if (LocalXnetCompact.current) 12.dp else 14.dp),
                verticalArrangement = Arrangement.spacedBy(if (LocalXnetCompact.current) 8.dp else 10.dp)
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
                            .padding(horizontal = 14.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Filled.Event,
                            contentDescription = null,
                            tint = if (expiresSoon) Bad else MaterialTheme.colorScheme.primary,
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
                                color = if (expiresSoon) Bad else MaterialTheme.colorScheme.onSurface,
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
) {
    val context = LocalContext.current
    val usageMotion = rememberInfiniteTransition(label = "subscriptionCardMotion")
    val badgeBreath by usageMotion.animateFloat(
        initialValue = 1f,
        targetValue = 1.045f,
        animationSpec = infiniteRepeatable(tween(2200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "subscriptionBadgeBreath",
    )

    // Prefer the live list, then the encrypted account snapshot saved on this device.
    // This keeps known subscription data visible while the backend is temporarily offline.
    val sub = subscriptionUsage.singleOrNull()
    val savedSub = acc.subscriptionUsage
    val upstream = acc.subscriptionUserinfo
    val isUnlimited = sub?.totalBytes?.let { it <= 0L }
        ?: savedSub?.unlimited
        ?: upstream?.unlimited
        ?: acc.unlimited
    val totalBytes = sub?.totalBytes ?: savedSub?.totalBytes ?: upstream?.totalBytes
        ?: acc.quotaBytes.takeIf { it > 0L && !isUnlimited }
        ?: if (isUnlimited) 0L else null
    val usedBytes = sub?.usedBytes ?: savedSub?.usedBytes ?: upstream?.usedBytes
        ?: if (acc.usageKnown) acc.usedBytes else null
    val savedRemaining = sub?.remainingBytes ?: savedSub?.remainingBytes
        ?: upstream?.remainingBytes ?: acc.remainingBytes
    val expireAt = sub?.expireAt ?: upstream?.expireAt ?: acc.expiresAt
    val savedDaysLeft = upstream?.daysLeft ?: acc.daysLeft

    val volume = when {
        totalBytes != null && totalBytes <= 0L ->
            SubscriptionUsage.Volume.Unlimited(usedBytes ?: 0L)
        totalBytes != null && usedBytes != null -> {
            val remainingBytes = savedRemaining ?: (totalBytes - usedBytes).coerceAtLeast(0L)
            SubscriptionUsage.Volume.Limited(
                usedBytes = usedBytes,
                quotaBytes = totalBytes,
                remainingBytes = remainingBytes,
            )
        }
        else -> SubscriptionUsage.Volume.Unknown
    }

    val time = expireAt?.let { expiry ->
        val now = System.currentTimeMillis()
        if (expiry <= now) {
            SubscriptionUsage.Time.Expired
        } else {
            val days = kotlin.math.ceil(
                (expiry - now) / 86_400_000.0
            ).toInt().coerceAtLeast(1)
            SubscriptionUsage.Time.DaysLeft(days)
        }
    } ?: savedDaysLeft?.let { days ->
        if (days <= 0) SubscriptionUsage.Time.Expired else SubscriptionUsage.Time.DaysLeft(days)
    } ?: SubscriptionUsage.Time.NoLimit

    val hasLimitedVolume = volume is SubscriptionUsage.Volume.Limited
    val usedFraction = (volume as? SubscriptionUsage.Volume.Limited)?.usedFraction ?: 0f
    val animatedUsageFraction by animateFloatAsState(
        targetValue = usedFraction.coerceIn(0f, 1f),
        animationSpec = tween(950, easing = FastOutSlowInEasing),
        label = "subscriptionUsageProgress",
    )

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

    // Keep the usage card at exactly the same compact height and outer geometry
    // as HomeServerSelector: 50dp trailing icon, 15dp/14dp row padding, 20dp corners.
    val accent = Cyan
    val cardShape = RoundedCornerShape(20.dp)
    val compactSubtitle = buildList {
        if (volumeSubtitle.isNotBlank()) add(volumeSubtitle)
        daysText?.let { add(it) }
    }.joinToString(" · ")

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .clickable {
                vibrate(context)
                onOpen()
            },
        shape = cardShape,
        color = MaterialTheme.colorScheme.surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, accent.copy(alpha = 0.32f)),
        shadowElevation = 0.dp,
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 15.dp, vertical = 14.dp),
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
                        if (english) "Subscription usage" else "مصرف اشتراک",
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Start,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium.copy(
                            textDirection = androidx.compose.ui.text.style.TextDirection.ContentOrLtr,
                        ),
                    )
                    Text(
                        compactSubtitle,
                        modifier = Modifier.fillMaxWidth(),
                        color = muted(),
                        fontSize = 12.sp,
                        textAlign = TextAlign.Start,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall.copy(
                            textDirection = androidx.compose.ui.text.style.TextDirection.ContentOrLtr,
                        ),
                    )
                    if (hasLimitedVolume) {
                        Spacer(Modifier.height(2.dp))
                        Box(
                            Modifier.fillMaxWidth().height(3.dp).clip(CircleShape)
                                .background(accent.copy(alpha = .12f)),
                        ) {
                            Box(
                                Modifier.fillMaxWidth(animatedUsageFraction).fillMaxHeight()
                                    .clip(CircleShape)
                                    .background(
                                        Brush.horizontalGradient(
                                            listOf(CyanDeep, Cyan),
                                        ),
                                    ),
                            )
                        }
                    }
                }
                Spacer(Modifier.width(13.dp))
                Box(
                    Modifier.size(50.dp).graphicsLayer { scaleX = badgeBreath; scaleY = badgeBreath }
                        .clip(RoundedCornerShape(15.dp))
                        .background(accent.copy(alpha = 0.10f))
                        .border(1.dp, accent.copy(alpha = 0.30f), RoundedCornerShape(15.dp)),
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

// ---------------------------------------------------------------------------------- servers
/** Persian digits in Persian UI, plain digits in English UI (Format.num always emits Persian digits). */
private fun localNum(n: Number, english: Boolean): String = if (english) n.toString() else Format.num(n)

@Composable
fun ServersScreen(
    ui: UiState, english: Boolean, onSelect: (Long) -> Unit,
    connectedId: Long? = null, pingMs: Long? = null,
    onRefresh: () -> Unit = {},
    onImportConfig: suspend (String) -> String? = { "Import is unavailable" },
    onDeleteConfig: (Long) -> Unit = {},
) {
    val context = LocalContext.current
    val serversSurface = if (isDarkTheme()) Color(0xFF071522) else MaterialTheme.colorScheme.background
    val serversCardSurface = if (isDarkTheme()) Color(0xFF0D2231) else MaterialTheme.colorScheme.surfaceContainerHigh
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
        item(key = "auto_connection", contentType = "action") {
            AutoConnectionCard(
                english = english, selected = ui.selectedConfigId < 0,
                active = connectedId != null && ui.selectedConfigId < 0,
                viaName = connectedConfig?.name,
                cardSurface = serversCardSurface,
            ) { onSelect(-1) }
        }
        itemsIndexed(
            items = serverConfigs,
            key = { index, config -> "${config.id}:${config.outbound.hashCode()}:$index" },
            contentType = { _, _ -> "server" },
        ) { _, c ->
            ServerRow(
                flag = flagOf(c.country), title = c.name,
                sub = listOf(c.country, c.protocol.uppercase()).filter { it.isNotBlank() }.joinToString(" · "),
                selected = ui.selectedConfigId == c.id,
                connectedLabel = if (connectedId == c.id) (if (english) "Connected" else "متصل") else null,
                pingText = if (connectedId == c.id) pingMs?.let { "${localNum(it, english)} ms" } else null,
                selectedLabel = if (english) "SELECTED" else "انتخاب‌شده",
                spaced = english, english = english,
                deletable = c.id in ui.manualConfigIds,
                onDelete = { onDeleteConfig(c.id) },
            ) { onSelect(c.id) }
        }
        if (serverConfigs.isEmpty()) item(key = "servers_empty", contentType = "empty_state") { ServersEmptyState(ui, english) }
    }
}

/**
 * Shared compact action-card geometry for the server screen.
 * The actions remain separate so each keeps its original callback and state behavior.
 */
@Composable
private fun RefreshAccountCard(english: Boolean, loading: Boolean = false, cardSurface: Color, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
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
            Modifier.fillMaxWidth().heightIn(min = if (LocalXnetCompact.current) 60.dp else 68.dp).padding(horizontal = if (LocalXnetCompact.current) 12.dp else 14.dp, vertical = if (LocalXnetCompact.current) 8.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ServerActionIcon(Icons.Filled.Refresh, loading = loading, rotation = if (loading) rotation else 0f)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    if (loading) (if (english) "Refreshing account…" else "در حال به‌روزرسانی حساب…")
                    else if (english) "Refresh account" else "به‌روزرسانی حساب",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (loading) (if (english) "Please wait…" else "لطفاً صبر کنید…")
                    else if (english) "Get the latest account information" else "دریافت آخرین اطلاعات حساب",
                    color = muted(),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (loading) {
                CircularProgressIndicator(Modifier.size(19.dp), color = Cyan, strokeWidth = 2.dp)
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
            Modifier.fillMaxWidth().heightIn(min = if (LocalXnetCompact.current) 60.dp else 68.dp).padding(horizontal = if (LocalXnetCompact.current) 12.dp else 14.dp, vertical = if (LocalXnetCompact.current) 8.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ServerActionIcon(Icons.Filled.AddLink)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(if (english) "Add subscription link" else "افزودن لینک اشتراک", color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (english) "Import a link to add servers" else "با وارد کردن لینک، سرورها را اضافه کنید", color = muted(), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
            Modifier.fillMaxWidth().heightIn(min = if (LocalXnetCompact.current) 60.dp else 68.dp).padding(horizontal = if (LocalXnetCompact.current) 12.dp else 14.dp, vertical = if (LocalXnetCompact.current) 8.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ServerActionIcon(Icons.Filled.Autorenew, selected = selected || active)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(if (english) "Automatic connection" else "اتصال خودکار", color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    when {
                        active && !viaName.isNullOrBlank() -> if (english) "Connected through $viaName" else "متصل از طریق $viaName"
                        selected -> if (english) "Automatically select the best server" else "انتخاب خودکار بهترین سرور"
                        else -> if (english) "Tap to enable automatic selection" else "برای فعال‌سازی انتخاب خودکار لمس کنید"
                    },
                    color = muted(), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Surface(color = statusTint.copy(alpha = .12f), shape = RoundedCornerShape(50)) {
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
    shape: RoundedCornerShape = RoundedCornerShape(18.dp),
    enabled: Boolean = true,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().clip(shape).clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        shape = shape,
        color = cardSurface,
        border = BorderStroke(1.dp, Cyan.copy(alpha = .34f)),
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
    Box(
        Modifier.size(if (LocalXnetCompact.current) 36.dp else 40.dp).clip(RoundedCornerShape(if (LocalXnetCompact.current) 12.dp else 13.dp))
            .background(Cyan.copy(alpha = if (selected) .18f else .10f))
            .border(1.dp, Cyan.copy(alpha = .24f), RoundedCornerShape(13.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = Cyan, modifier = Modifier.size(21.dp).graphicsLayer { rotationZ = rotation })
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
            .border(1.dp, if (isError) p.errBorder else p.cardBorder, shape).padding(if (LocalXnetCompact.current) 18.dp else 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(if (LocalXnetCompact.current) 56.dp else 64.dp).clip(CircleShape).background(if (isError) p.errChip else p.iconTile)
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
    onDelete: () -> Unit = {}, onClick: () -> Unit,
) {
    val context = LocalContext.current
    val p = serverPalette()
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
    val accent = if (connected) p.okText else p.accent
    // Keep the familiar server-card surface; use green only as a restrained live/connected state.
    val cardSurface = when {
        connected -> p.okChip.copy(alpha = if (isDarkTheme()) 0.42f else 0.62f)
        selected -> p.selectedSurface
        else -> p.cardSurface
    }
    val cardBorder = when {
        connected -> p.okBorder
        selected -> p.selectedBorder
        else -> p.cardBorder
    }

    val cardShape = RoundedCornerShape(18.dp)
    Box(
        Modifier.fillMaxWidth().heightIn(min = if (LocalXnetCompact.current) 76.dp else 88.dp)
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
                        Modifier.width(revealWidth).fillMaxHeight()
                            .clickable { confirmDelete = true },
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
                    .clickable(role = Role.Button) {
                        if (swipeOffset < -revealPx * 0.25f) {
                            settleSwipe(0f)
                        } else {
                            vibrate(context)
                            onClick()
                        }
                    }
                    .padding(horizontal = if (LocalXnetCompact.current) 12.dp else 15.dp, vertical = if (LocalXnetCompact.current) 9.dp else 12.dp),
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
                                    fontSize = if (LocalXnetCompact.current && androidx.compose.ui.platform.LocalDensity.current.fontScale < 1.15f) 18.sp else 20.sp,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Left,
                                    maxLines = 1,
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
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    textDirection = androidx.compose.ui.text.style.TextDirection.Ltr,
                                ),
                            )
                        }
                if (connected && connectedLabel != null) {
                    Text(
                        connectedLabel,
                        color = p.okText,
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
                                color = if (connected) p.okText else muted(),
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
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = muted().copy(alpha = .8f),
                        modifier = Modifier.size(25.dp),
                    )
                }
            }
        }
        if (selected || connected) {
            Icon(
                if (connected) Icons.Filled.Verified else Icons.Filled.Star,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 10.dp).size(16.dp),
            )
        }
    }
    Spacer(Modifier.height(1.dp))

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            icon = { Icon(Icons.Filled.DeleteOutline, null, tint = Bad) },
            title = { Text(if (english) "Delete personal config?" else "حذف کانفیگ شخصی؟") },
            text = { Text(if (english) "This removes the imported config from this device only." else "این کانفیگ فقط از همین گوشی حذف می‌شود و به حساب مرکزی دست زده نمی‌شود.") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; onDelete() }) {
                    Text(if (english) "Delete" else "حذف", color = Bad, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(if (english) "Cancel" else "انصراف") } },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(22.dp),
        )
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
            .background(
                Brush.linearGradient(
                    listOf(
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                        MaterialTheme.colorScheme.secondary.copy(alpha = 0.035f),
                        MaterialTheme.colorScheme.background,
                    ),
                ),
            ),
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

        item(key = "support_card", contentType = "card") {
            SupportCard(english, supportTelegram)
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
        AlertDialog(
            onDismissRequest = { confirm = false },
            modifier = Modifier.border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f), RoundedCornerShape(24.dp)),
            icon = { Icon(Icons.AutoMirrored.Filled.Logout, null, tint = Bad) },
            title = { Text(if (english) "Sign out?" else "خروج از حساب؟") },
            text = {
                Text(
                    if (english) "The VPN will disconnect and this device will return to the login screen. Saved personal configs stay available."
                    else "اتصال قطع می‌شود و به صفحه ورود برمی‌گردید؛ کانفیگ‌های شخصی ذخیره‌شده باقی می‌مانند.",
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
            Text(if (english) "IDENTITY" else "هویت کاربر", color = MaterialTheme.colorScheme.onSurface, fontSize = if (LocalXnetCompact.current && androidx.compose.ui.platform.LocalDensity.current.fontScale < 1.15f) 20.sp else 22.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = if (english) 3.2.sp else 0.sp)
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
            Modifier.padding(horizontal = if (LocalXnetCompact.current) 12.dp else 16.dp, vertical = if (LocalXnetCompact.current) 10.dp else 14.dp),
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
                    supportTelegram.trim().ifBlank { "@rahmani208" },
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
    Row(Modifier.fillMaxWidth().heightIn(min = if (LocalXnetCompact.current) 52.dp else 56.dp).padding(vertical = if (LocalXnetCompact.current) 4.dp else 6.dp), verticalAlignment = Alignment.CenterVertically) {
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