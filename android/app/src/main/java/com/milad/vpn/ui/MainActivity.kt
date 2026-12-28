package com.milad.vpn.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.milad.vpn.vpn.AppVpnService

class MainActivity : ComponentActivity() {
    // Exported (launcher): never trust intent extras. Tile toggles arrive via
    // the non-exported ToggleVpnActivity's in-process one-shot flag.
    private var autoConnectHandled = false
    private var notificationPermissionRequested = false

    private val vm: MainViewModel by viewModels()

    private val vpnPermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        if (res.resultCode == RESULT_OK) AppVpnService.start(this)
    }

    // Notification permission is optional: continue to the VPN consent flow whether it is
    // granted or denied, so declining notifications never blocks the connection itself.
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        startVpnWithSystemPermission()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // UI preferences (not sensitive) -> plain SharedPreferences
        val prefs = getSharedPreferences("ui_prefs", Context.MODE_PRIVATE)
        setContent {
            var english by remember { mutableStateOf(prefs.getBoolean("english", false)) }
            var darkMode by remember { mutableStateOf(prefs.getBoolean("dark_mode", true)) }
            // Draw behind system bars; bar icons follow the in-app dark mode.
            DisposableEffect(darkMode) {
                val transparent = android.graphics.Color.TRANSPARENT
                val style = if (darkMode) SystemBarStyle.dark(transparent) else SystemBarStyle.light(transparent, transparent)
                this@MainActivity.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose { }
            }
            val configuration = LocalConfiguration.current
            val fontScale = LocalDensity.current.fontScale
            val compactLayout = isCompactLayout(
                widthDp = configuration.screenWidthDp,
                heightDp = configuration.screenHeightDp,
                fontScale = fontScale,
            )
            val reducedMotion = try {
                android.provider.Settings.Global.getFloat(contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
            } catch (e: Exception) { false }
            CompositionLocalProvider(
                LocalXnetCompact provides compactLayout,
                LocalReducedMotion provides reducedMotion,
                LocalXnetWindowClass provides xnetWindowClass(configuration.screenWidthDp),
                LocalLayoutDirection provides if (english) LayoutDirection.Ltr else LayoutDirection.Rtl,
            ) {
              AppTheme(darkTheme = darkMode) {
                var showOnboarding by remember {
                    mutableStateOf(!com.milad.vpn.data.Repository.session.onboardingSeen)
                }
                if (showOnboarding) {
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = {
                            com.milad.vpn.data.Repository.session.onboardingSeen = true
                            showOnboarding = false
                        },
                        title = { androidx.compose.material3.Text(if (english) "Welcome to XNET" else "به XNET خوش آمدی") },
                        text = {
                            androidx.compose.material3.Text(
                                if (english)
                                    "Tap the XNET logo to connect. Auto mode picks the fastest healthy server and reconnects after network changes. DNS and IPv6 stay inside the tunnel; split tunneling and Always-on VPN are in Account settings."
                                else
                                    "برای اتصال لوگوی XNET را لمس کن. حالت خودکار سریع‌ترین سرور سالم را انتخاب می‌کند و بعد از تغییر شبکه دوباره وصل می‌شود. DNS و IPv6 داخل تونل می‌مانند؛ split tunneling و Always-on در تنظیمات حساب هستند.",
                            )
                        },
                        confirmButton = {
                            androidx.compose.material3.TextButton(shape = androidx.compose.foundation.shape.RoundedCornerShape(percent = 50), onClick = {
                                com.milad.vpn.data.Repository.session.onboardingSeen = true
                                showOnboarding = false
                            }) { androidx.compose.material3.Text(if (english) "Start" else "شروع") }
                        },
                        containerColor = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(32.dp),
                    )
                }
                AppRoot(
                    vm = vm,
                    onStartVpn = ::startVpn,
                    english = english,
                    onLanguageChange = { english = it; prefs.edit().putBoolean("english", it).apply() },
                    darkMode = darkMode,
                    onDarkModeChange = { darkMode = it; prefs.edit().putBoolean("dark_mode", it).apply() },
                )
              }
            }
        }
        // Consume unconditionally so a request can never go stale and fire
        // on a later, unrelated launch.
        val wantsToggle = ToggleVpnActivity.consumeToggleRequest()
        if (savedInstanceState == null && !autoConnectHandled) {
            autoConnectHandled = true
            if (wantsToggle) {
                vm.toggle(::startVpn)
            } else if (com.milad.vpn.data.Repository.session.autoConnectOnLaunch &&
                com.milad.vpn.vpn.VpnState.status.value.phase == com.milad.vpn.vpn.Phase.DISCONNECTED) {
                vm.toggle(::startVpn)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (ToggleVpnActivity.consumeToggleRequest()) vm.toggle(::startVpn)
    }

    private fun startVpn() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !notificationPermissionRequested &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionRequested = true
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        startVpnWithSystemPermission()
    }

    private fun startVpnWithSystemPermission() {
        val intent = VpnService.prepare(this)
        if (intent != null) vpnPermission.launch(intent) else AppVpnService.start(this)
    }
}
