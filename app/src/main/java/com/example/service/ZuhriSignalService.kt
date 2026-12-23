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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Play-Policy compliant dataSync Foreground Service keeping all 5 orthogonal engines live 24/5,
 * safely handling Android 14/15/16+ background start limits without ANR or UI loop freeze.
 */
class ZuhriSignalService : Service() {

    companion object {
        const val ACTION_START = "com.example.action.START_ZUHRI_24_5"
        const val ACTION_STOP = "com.example.action.STOP_ZUHRI_24_5"
        private const val WAKELOCK_TAG = "ZuhriXau:SignalWatch245"
        private const val RESTART_REQUEST_CODE = 4205

        @Volatile
        private var isManuallyStopped: Boolean = false

        fun start(context: Context) {
            isManuallyStopped = false
            val intent = Intent(context, ZuhriSignalService::class.java).apply {
                action = ACTION_START
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (_: Exception) {
                // Gracefully avoid crash if OS restricts background FGS start (Android 12/15+)
            }
        }

        fun stop(context: Context) {
            isManuallyStopped = true
            try {
                context.stopService(Intent(context, ZuhriSignalService::class.java))
            } catch (_: Exception) {
            }
        }
    }

    private var wakeLock: PowerManager.WakeLock? = null
    private var wakeRenewJob: Job? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private fun registerNetworkCallback() {
        if (networkCallback != null) return
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    if (!isManuallyStopped) {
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
            wakeLock?.acquire(6L * 60L * 60L * 1000L)
        } catch (_: Exception) {
            // Never crash on strict OEM power managers
        }
    }

    private fun startWakeLockRenewalLoop() {
        wakeRenewJob?.cancel()
        wakeRenewJob = serviceScope.launch {
            while (isActive && !isManuallyStopped) {
                delay(4L * 60L * 60L * 1000L)
                if (!isManuallyStopped) {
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

    private fun scheduleWatchdogRestart(delayMs: Long = 5_000L) {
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
                SystemClock.elapsedRealtime() + delayMs,
                pending
            )
        } catch (_: Exception) {
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as ZuhriApp
        if (intent?.action == ACTION_STOP) {
            isManuallyStopped = true
            unregisterNetworkCallback()
            releaseWakeLock()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        isManuallyStopped = false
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
        // Non-blocking check (never use runBlocking on Main Thread to prevent ANR)
        if (!isManuallyStopped) {
            scheduleWatchdogRestart(delayMs = 5_000L)
        }
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Android 15+ enforces a 6-hour/24h dataSync quota; stop cleanly and warn without crashing
        releaseWakeLock()
        unregisterNetworkCallback()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(startId)
        if (!isManuallyStopped) {
            val app = application as? ZuhriApp
            app?.notifier?.notifyTradeMilestone(
                "Batas 6 Jam Latar Belakang Android",
                "Sistem Android menjeda service 24/5. Ketuk notifikasi ini untuk melanjutkan pemantauan penuh."
            )
        }
    }

    override fun onDestroy() {
        unregisterNetworkCallback()
        releaseWakeLock()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}