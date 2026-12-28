package com.milad.vpn.ui

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Non-exported trampoline for the Quick Settings tile.
 *
 * MainActivity is exported (launcher), so it must never act on intent extras:
 * any app could forge a "toggle_vpn" extra and start/stop the VPN. The tile
 * instead launches this activity, which only our own process (or a
 * PendingIntent we created) can reach. The toggle request is handed over
 * through an in-process one-shot flag that no external intent can set, then
 * MainActivity is brought to the front to run the consent flow.
 */
class ToggleVpnActivity : Activity() {
    companion object {
        private val pendingToggle = AtomicBoolean(false)

        /** Returns true exactly once per tile tap; MainActivity consumes it. */
        fun consumeToggleRequest(): Boolean = pendingToggle.getAndSet(false)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingToggle.set(true)
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
        finish()
    }
}
