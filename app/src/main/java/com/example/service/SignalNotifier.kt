package com.example.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.core.ApexQuantSignal
import com.example.core.DualEngineComparison
import com.example.core.EngineSnapshot
import com.example.core.TradingSignal
import java.util.Locale

class SignalNotifier(private val context: Context) {

    companion object {
        const val CHANNEL_STATUS = "zuhri_status_24_5"
        const val CHANNEL_SIGNAL = "zuhri_signal_alerts"
        const val CHANNEL_CONFLUENCE = "zuhri_dual_confluence"
        const val NOTIFICATION_ID_STATUS = 3001
        private var signalNotifCounter = 3100
    }

    private val manager: NotificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    init {
        createChannels()
    }

    private fun createChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val statusChannel = NotificationChannel(
                CHANNEL_STATUS,
                context.getString(R.string.channel_status_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = context.getString(R.string.channel_status_desc)
                setShowBadge(false)
            }

            val signalChannel = NotificationChannel(
                CHANNEL_SIGNAL,
                context.getString(R.string.channel_signal_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(R.string.channel_signal_desc)
                enableVibration(true)
            }

            val confluenceChannel = NotificationChannel(
                CHANNEL_CONFLUENCE,
                context.getString(R.string.channel_confluence_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = context.getString(R.string.channel_confluence_desc)
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 220, 120, 220, 120, 400)
                enableLights(true)
                lightColor = 0xFFE5B54D.toInt()
            }

            manager.createNotificationChannel(statusChannel)
            manager.createNotificationChannel(signalChannel)
            manager.createNotificationChannel(confluenceChannel)
        }
    }

    private fun canPostNotifications(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun launchPendingIntent(): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun buildStatusNotification(snapshot: EngineSnapshot): Notification {
        val priceText = snapshot.quote?.let {
            String.format(Locale.US, "XAUUSD $%.2f (Spd $%.2f)", it.mid, it.spreadPrice)
        } ?: "Menghubungkan feed live XAUUSD…"
        val subtitle = "${snapshot.systemState.shortLabel} · ${snapshot.regime.shortLabel} · ${snapshot.session.label}"
        return NotificationCompat.Builder(context, CHANNEL_STATUS)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(priceText)
            .setContentText(subtitle)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(launchPendingIntent())
            .build()
    }

    fun updateStatus(snapshot: EngineSnapshot) {
        if (!canPostNotifications()) return
        manager.notify(NOTIFICATION_ID_STATUS, buildStatusNotification(snapshot))
    }

    fun notifyNewSignal(signal: TradingSignal) {
        if (!canPostNotifications()) return
        val title = "SINYAL ${signal.direction.label} XAUUSD · Playbook ${signal.playbook.code}"
        val body = String.format(
            Locale.US,
            "Entry %.2f | SL %.2f | TP1 %.2f | Lot %.2f | Net RR %.2fR",
            signal.entryPrice, signal.stopLoss, signal.tp1Price, signal.suggestedLots, signal.netRr
        )
        val notif = NotificationCompat.Builder(context, CHANNEL_SIGNAL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$body\n${signal.rationale}"))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(launchPendingIntent())
            .build()
        manager.notify(++signalNotifCounter, notif)
    }

    fun notifyDualConfluence(
        mainSignal: TradingSignal,
        companion: ApexQuantSignal,
        comparison: DualEngineComparison
    ) {
        if (!canPostNotifications()) return
        val dir = comparison.direction?.label ?: mainSignal.direction.label
        val title = "KONFLUENSI GANDA SEARAH $dir · XAUUSD"
        val body = String.format(
            Locale.US,
            "ZF-Core %s (PB %s) + APEX-Q %s (%d%%) | Entry %.2f · SL %.2f · TP1 %.2f",
            mainSignal.direction.label,
            mainSignal.playbook.code,
            companion.direction.label,
            companion.convictionPct,
            mainSignal.entryPrice,
            mainSignal.stopLoss,
            mainSignal.tp1Price
        )
        val notif = NotificationCompat.Builder(context, CHANNEL_CONFLUENCE)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setColor(0xFFE5B54D.toInt())
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "$body\nLot Aman: ${"%.2f".format(mainSignal.suggestedLots)} | Net RR ZF: ${"%.2f".format(mainSignal.netRr)}R | RR APEX: ${"%.2f".format(companion.netRr)}R"
                )
            )
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVibrate(longArrayOf(0, 220, 120, 220, 120, 400))
            .setAutoCancel(true)
            .setContentIntent(launchPendingIntent())
            .build()
        manager.notify(++signalNotifCounter, notif)
    }

    fun notifyCircuitBreaker(title: String, detail: String) {
        if (!canPostNotifications()) return
        val notif = NotificationCompat.Builder(context, CHANNEL_SIGNAL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(detail)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(launchPendingIntent())
            .build()
        manager.notify(++signalNotifCounter, notif)
    }
}
