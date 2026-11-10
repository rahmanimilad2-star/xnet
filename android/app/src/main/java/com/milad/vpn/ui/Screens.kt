package com.milad.vpn.ui

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.milad.vpn.R
import com.milad.vpn.vpn.Phase
import com.milad.vpn.vpn.VpnStatus
import kotlinx.coroutines.delay

// ------------------------------------------------------------------------------------ tokens
internal const val DEVELOPER_NAME = "M.R"
private const val APP_TITLE = "Xnet"

internal val CardShape = RoundedCornerShape(22.dp)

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
    val ui by vm.ui.collectAsStateWithLifecycle()
    AppTheme(darkTheme = darkMode) {
        if (!ui.loggedIn) {
            LoginScreen(loading = ui.loading, error = if (english && ui.loginErrorCode == "ALREADY_ACTIVE") "This account is already active on another device." else ui.loginError, english = english, onLogin = vm::login)
        } else {
            MainScaffold(vm, ui, onStartVpn, english, darkMode, onLanguageChange, onDarkModeChange)
        }
    }
}

// ------------------------------------------------------------------------------------ login
@Composable
fun LoginScreen(loading: Boolean, error: String?, english: Boolean, onLogin: (String, String) -> Unit) {
    var user by rememberSaveable { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    LaunchedEffect(loading, error) { if (!loading) submitting = false }
    val submit = {
        if (!loading && !submitting) {
            submitting = true
            keyboard?.hide()
            vibrate(context)
            onLogin(user, pass)
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val compact = maxHeight < 700.dp
        HomeBackdrop(Cyan, 0.42f)
        Column(
            Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(if (compact) 16.dp else 30.dp))
            Box(
                Modifier
                    .size(if (compact) 76.dp else 84.dp)
                    .clip(CircleShape)
                    .background(Brush.radialGradient(listOf(Cyan.copy(alpha = if (isDarkTheme()) .30f else .16f), MaterialTheme.colorScheme.surface)))
                    .border(1.5.dp, Cyan.copy(alpha = .65f), CircleShape),
                contentAlignment = Alignment.Center,
            ) { Image(painterResource(R.drawable.xnet_logo), contentDescription = "XNET", modifier = Modifier.size(if (compact) 46.dp else 52.dp)) }
            Spacer(Modifier.height(10.dp))
            Text(APP_TITLE.uppercase(), color = MaterialTheme.colorScheme.onSurface, fontSize = 27.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = if (english) 6.sp else 2.sp)
            Text(
                if (english) "SECURE PRIVATE ACCESS" else "دسترسی امن و خصوصی",
                color = muted(), fontSize = 10.sp, letterSpacing = if (english) 1.7.sp else 0.sp,
            )
            Spacer(Modifier.height(if (compact) 18.dp else 24.dp))

            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, if (isDarkTheme()) Cyan.copy(alpha = .20f) else MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth().widthIn(max = 440.dp),
            ) {
                Column(Modifier.padding(if (compact) 18.dp else 22.dp), verticalArrangement = Arrangement.spacedBy(if (compact) 11.dp else 13.dp)) {
                    Text(if (english) "Welcome back" else "به XNET خوش آمدید", fontSize = 21.sp, fontWeight = FontWeight.ExtraBold)
                    Text(
                        if (english) "Sign in with your XNET account." else "با حساب کاربری XNET خود وارد شوید.",
                        color = muted(), fontSize = 13.sp,
                    )
                    OutlinedTextField(
                        value = user, onValueChange = { user = it },
                        label = { Text(if (english) "Username" else "نام کاربری") },
                        leadingIcon = { Icon(Icons.Filled.PersonOutline, null, tint = if (error != null) Bad else MaterialTheme.colorScheme.primary) },
                        singleLine = true, enabled = !loading, shape = RoundedCornerShape(15.dp), colors = xnetFieldColors(isError = error != null),
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next),
                    )
                    OutlinedTextField(
                        value = pass, onValueChange = { pass = it },
                        label = { Text(if (english) "Password" else "رمز عبور") },
                        leadingIcon = { Icon(Icons.Filled.Lock, null, tint = if (error != null) Bad else MaterialTheme.colorScheme.primary) },
                        singleLine = true, enabled = !loading, shape = RoundedCornerShape(15.dp), colors = xnetFieldColors(isError = error != null),
                        modifier = Modifier.fillMaxWidth(),
                        visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { submit() }),
                        trailingIcon = {
                            IconButton(enabled = !loading, onClick = { vibrate(context); show = !show }) {
                                Icon(if (show) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, null)
                            }
                        },
                    )
                    AnimatedVisibility(visible = error != null, enter = fadeIn(tween(180)), exit = fadeOut(tween(120))) {
                        Surface(color = Bad.copy(alpha = if (isDarkTheme()) .13f else .08f), shape = RoundedCornerShape(13.dp), border = BorderStroke(1.dp, Bad.copy(alpha = .28f)), modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.ErrorOutline, null, tint = Bad, modifier = Modifier.size(19.dp))
                                Spacer(Modifier.width(9.dp))
                                Text(error.orEmpty(), color = if (isDarkTheme()) Color(0xFFFFB4B4) else Color(0xFF9B1C1C), fontSize = 13.sp, lineHeight = 18.sp)
                            }
                        }
                    }
                    GradientButton(
                        text = if (english) "Sign in" else "ورود",
                        loading = loading,
                        onClick = submit,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Shield, null, tint = muted(), modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (english) "Your connection stays private" else "اطلاعات ورود شما امن می‌ماند", color = muted(), fontSize = 11.sp)
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun GradientButton(text: String, loading: Boolean = false, onClick: () -> Unit) {
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed && !loading) .985f else 1f, tween(110), label = "login-button-press")
    Box(
        Modifier
            .fillMaxWidth()
            .height(52.dp)
            .scale(scale)
            .clip(RoundedCornerShape(16.dp))
            .background(Brush.horizontalGradient(listOf(Cyan, Brand)))
            .clickable(interactionSource = interaction, indication = null, enabled = !loading, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (loading) CircularProgressIndicator(Modifier.size(22.dp), color = Color(0xFF061321), strokeWidth = 2.dp)
        else Text(text, color = Color(0xFF061321), fontWeight = FontWeight.Bold, fontSize = 16.sp)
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
    val pageStateHolder = rememberSaveableStateHolder()
    val vpn by vm.vpn.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    val context = LocalContext.current

    LaunchedEffect(ui.info) { ui.info?.let { snack.showSnackbar(it) } }
    LaunchedEffect(vpn.error) {
        vpn.error?.let { snack.showSnackbar(if (vpn.isQuotaExceeded) (if (english) VpnStatus.QUOTA_MESSAGE_EN else VpnStatus.QUOTA_MESSAGE_FA) else it) }
    }
    LaunchedEffect(vpn.stopCode) { if (vpn.stopCode != null) vm.refreshNow() }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = {
            SnackbarHost(snack) { data ->
                Snackbar(
                    data, shape = RoundedCornerShape(14.dp),
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    actionColor = MaterialTheme.colorScheme.primary,
                )
            }
        },
        // xnet-ui-polish-v1: we handle system bars ourselves (edge-to-edge)
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = { XnetBottomBar(tab, english) { index -> if (tab != index) { vibrate(context); tab = index } } },
    ) { pad ->
        Box(
            Modifier.padding(pad).fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                // Home paints its background behind the status bar and pads its own content
                .then(if (tab == 0) Modifier else Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))),
        ) {
            if (tab != 0) HomeBackdrop(Cyan, 0.4f)
            AnimatedContent(
                    targetState = tab,
                    transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                    label = "xnet-page-transition",
                ) { page -> pageStateHolder.SaveableStateProvider(page) {
                when (page) {
                0 -> HomeScreen(ui, vpn, english, onOpenServers = { tab = 1 }, onOpenAccount = { tab = 2 }) { vm.toggle(onStartVpn) }
                1 -> ServersScreen(ui, english, vm::selectConfig, connectedId = if (vpn.phase == Phase.CONNECTED) vpn.configId else null, pingMs = vpn.pingMs, onRefresh = vm::refreshAccountNow, onProbe = vm::probeServer, canProbe = vpn.phase == Phase.DISCONNECTED)
                2 -> SubscriptionScreen(ui, english, onRefresh = vm::refreshAccountNow)
                else -> AccountScreen(
                    acc = ui.subscriptionSnapshot?.account ?: ui.account, english = english, darkMode = darkMode,
                    snapshotFresh = ui.subscriptionSnapshot?.freshness(System.currentTimeMillis(), ui.backendOnline == true && ui.subscriptionFresh) == com.milad.vpn.data.SnapshotFreshness.FRESH,
                    snapshotFetchedAt = ui.subscriptionSnapshot?.fetchedAtMillis,
                    supportTelegram = ui.supportTelegram,
                    password = remember(ui.account?.username) { com.milad.vpn.data.Repository.session.password },
                    onLanguageChange = onLanguageChange, onDarkModeChange = onDarkModeChange,
                    onLogout = vm::logout,
                )
                }
                } }
        }
    }
}

/** Compact navigation rail with an active cyan signal, not a stock Material bar. */
@Composable
private fun XnetBottomBar(tab: Int, english: Boolean, onSelect: (Int) -> Unit) {
    val labels = if (english) listOf("Home", "Servers", "Usage", "Account") else listOf("خانه", "سرورها", "مصرف", "حساب")
    val filled = listOf(Icons.Filled.Home, Icons.Filled.Public, Icons.Filled.DataUsage, Icons.Filled.Person)
    // Keep the same stable icons in both states. The current project dependency set
    // does not expose the outlined Home/Public variants on GitHub Actions.
    val outlined = filled
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background)) {
        HorizontalDivider(color = xnetBorder().copy(alpha = .8f))
        Box(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                .padding(horizontal = 18.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
          Box(Modifier.widthIn(max = 560.dp).fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .96f)).border(1.dp, xnetBorder(), RoundedCornerShape(22.dp))) {
            Row(Modifier.height(64.dp).padding(horizontal = 7.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                labels.forEachIndexed { i, label ->
                    val sel = tab == i
                    val tint by animateColorAsState(if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, tween(220), label = "navTint")
                    val pill by animateColorAsState(
                        if (sel) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else Color.Transparent, tween(220), label = "navPill",
                    )
                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(16.dp))
                            .selectable(selected = sel, role = Role.Tab, onClick = { onSelect(i) }),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Box(
                            Modifier
                                .size(width = 62.dp, height = 29.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(pill)
                                .border(1.dp, if (sel) tint.copy(alpha = 0.55f) else Color.Transparent, RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                if (sel) filled[i] else outlined[i],
                                contentDescription = null,
                                tint = tint,
                                modifier = Modifier.size(if (sel) 24.dp else 21.dp),
                            )
                        }
                        Spacer(Modifier.height(1.dp))
                        Text(
                            label,
                            color = tint,
                            fontSize = 11.sp,
                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
            }
          }
        }
    }
}



@Composable
internal fun StatusChip(status: String, english: Boolean, onDark: Boolean = false, stateColor: Color? = null) {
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
