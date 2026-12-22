package com.example.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.data.local.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Automatically resumes the 24/5 signal service after device reboot, app update,
 * or watchdog alarm when monitoring is enabled by the user.
 */
class BootRestartReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_WATCHDOG_RESTART = "com.example.action.WATCHDOG_RESTART"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED &&
            action != ACTION_WATCHDOG_RESTART
        ) return

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val enabled = SettingsStore(context.applicationContext).configFlow.first().serviceEnabled
                if (enabled) {
                    ZuhriSignalService.start(context.applicationContext)
                }
            } catch (_: Exception) {
                // Ignore safely on restricted OEM background start states
            } finally {
                pendingResult.finish()
            }
        }
    }
}
