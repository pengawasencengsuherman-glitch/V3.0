package com.example.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import com.example.ZuhriApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * Play-Policy compliant dataSync Foreground Service keeping all 5 orthogonal engines live 24/5,
 * including when the phone screen is locked/off (auto-renewing PARTIAL_WAKE_LOCK + START_STICKY + swipe-away restart).
 */
class ZuhriSignalService : Service() {

    companion object {
        const val ACTION_START = "com.example.action.START_ZUHRI_24_5"
        const val ACTION_STOP = "com.example.action.STOP_ZUHRI_24_5"
        private const val WAKELOCK_TAG = "ZuhriXau:SignalWatch245"
        private const val RESTART_REQUEST_CODE = 4205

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

    private var wakeLock: PowerManager.WakeLock? = null
    private var wakeRenewJob: Job? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var userStopped = false

    private fun registerNetworkCallback() {
        if (networkCallback != null) return
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    if (!userStopped) {
                        (application as ZuhriApp).repository.onNetworkReconnected()
                    }
                }
            }
            cm.registerNetworkCallback(req, cb)
            networkCallback = cb
        } catch (_: Exception) {
            // Never crash on restricted OEM connectivity managers
        }
    }

    private fun unregisterNetworkCallback() {
        val cb = networkCallback ?: return
        networkCallback = null
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            cm?.unregisterNetworkCallback(cb)
        } catch (_: Exception) {
        }
    }

    private fun acquireWakeLock() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            if (wakeLock == null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKELOCK_TAG).apply {
                    setReferenceCounted(false)
                }
            }
            // Refresh with a 6-hour cap; renewed every 4 hours by wakeRenewJob so overnight Doze never kills alerts
            wakeLock?.acquire(6L * 60L * 60L * 1000L)
        } catch (_: Exception) {
            // Never crash on strict OEM power managers
        }
    }

    private fun startWakeLockRenewalLoop() {
        wakeRenewJob?.cancel()
        wakeRenewJob = serviceScope.launch {
            while (isActive && !userStopped) {
                delay(4L * 60L * 60L * 1000L)
                if (!userStopped) {
                    acquireWakeLock()
                }
            }
        }
    }

    private fun releaseWakeLock() {
        wakeRenewJob?.cancel()
        wakeRenewJob = null
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Exception) {
        }
    }

    private fun scheduleWatchdogRestart() {
        try {
            val restartIntent = Intent(applicationContext, BootRestartReceiver::class.java).apply {
                action = BootRestartReceiver.ACTION_WATCHDOG_RESTART
            }
            val pending = PendingIntent.getBroadcast(
                applicationContext,
                RESTART_REQUEST_CODE,
                restartIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val am = getSystemService(Context.ALARM_SERVICE) as AlarmManager
            am.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + 3_000L,
                pending
            )
        } catch (_: Exception) {
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as ZuhriApp
        if (intent?.action == ACTION_STOP) {
            userStopped = true
            unregisterNetworkCallback()
            releaseWakeLock()
            app.repository.stopEngineLoop()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        userStopped = false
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

        acquireWakeLock()
        startWakeLockRenewalLoop()
        registerNetworkCallback()
        app.repository.startEngineLoop()
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        val shouldRestart = !userStopped && runCatching {
            val app = application as ZuhriApp
            runBlocking { app.settingsStore.configFlow.first().serviceEnabled }
        }.getOrDefault(false)
        if (shouldRestart) {
            scheduleWatchdogRestart()
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        releaseWakeLock()
        val app = application as ZuhriApp
        app.repository.stopEngineLoop()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(startId)
        if (!userStopped) {
            scheduleWatchdogRestart()
        }
    }

    override fun onDestroy() {
        unregisterNetworkCallback()
        releaseWakeLock()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
