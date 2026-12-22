package com.example.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import com.example.ZuhriApp

/**
 * Play-Policy compliant dataSync Foreground Service keeping ZF-Core V3.0 live 24/5.
 * Uses START_STICKY and automatically switches to low-power Weekend Standby on Fri 17:00 ET.
 */
class ZuhriSignalService : Service() {

    companion object {
        const val ACTION_START = "com.example.action.START_ZUHRI_24_5"
        const val ACTION_STOP = "com.example.action.STOP_ZUHRI_24_5"

        fun start(context: Context) {
            val intent = Intent(context, ZuhriSignalService::class.java).apply {
                action = ACTION_START
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, ZuhriSignalService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as ZuhriApp
        if (intent?.action == ACTION_STOP) {
            app.repository.stopEngineLoop()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        val notif = app.notifier.buildStatusNotification(app.repository.snapshot.value)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                SignalNotifier.NOTIFICATION_ID_STATUS,
                notif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(SignalNotifier.NOTIFICATION_ID_STATUS, notif)
        }

        app.repository.startEngineLoop()
        return START_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        val app = application as ZuhriApp
        app.repository.stopEngineLoop()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(startId)
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
