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
import com.example.core.SignalDirection
import com.example.core.SpectraQuantSignal
import com.example.core.TradingSignal
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

class SignalNotifier(private val context: Context) {

    companion object {
        const val CHANNEL_STATUS = "zuhri_status_24_5"
        const val CHANNEL_SIGNAL = "zuhri_signal_alerts"
        const val CHANNEL_CONFLUENCE = "zuhri_dual_confluence"
        const val NOTIFICATION_ID_STATUS = 3001
        private val signalNotifCounter = AtomicInteger(0)

        private fun nextNotifId(): Int = 3100 + (signalNotifCounter.getAndIncrement() % 25)
    }

    private val manager: NotificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private val voiceSpeaker = VoiceAlertSpeaker(context)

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
        manager.notify(nextNotifId(), notif)
    }

    fun notifyDualConfluence(
        mainSignal: TradingSignal?,
        companion: ApexQuantSignal?,
        thirdEngine: com.example.core.StratStructSignal?,
        fourthEngine: com.example.core.PulseVolSignal?,
        fifthEngine: com.example.core.MacroEngineSignal?,
        comparison: DualEngineComparison,
        sixthEngine: SpectraQuantSignal? = null
    ) {
        if (!canPostNotifications()) return
        val dir = comparison.direction?.label
            ?: mainSignal?.direction?.label
            ?: companion?.direction?.label
            ?: thirdEngine?.direction?.label
            ?: fourthEngine?.direction?.label
            ?: fifthEngine?.direction?.label
            ?: sixthEngine?.direction?.label
            ?: return
        val entry = mainSignal?.entryPrice
            ?: companion?.takeIf { it.isActionable }?.entryPrice
            ?: thirdEngine?.takeIf { it.isActionable }?.entryPrice
            ?: fourthEngine?.takeIf { it.isActionable }?.entryPrice
            ?: sixthEngine?.takeIf { it.isActionable }?.entryPrice ?: return
        val sl = mainSignal?.stopLoss
            ?: companion?.takeIf { it.isActionable }?.stopLoss
            ?: thirdEngine?.takeIf { it.isActionable }?.stopLoss
            ?: fourthEngine?.takeIf { it.isActionable }?.stopLoss
            ?: sixthEngine?.takeIf { it.isActionable }?.stopLoss ?: return
        val tp1 = mainSignal?.tp1Price
            ?: companion?.takeIf { it.isActionable }?.tp1Price
            ?: thirdEngine?.takeIf { it.isActionable }?.tp1Price
            ?: fourthEngine?.takeIf { it.isActionable }?.tp1Price
            ?: sixthEngine?.takeIf { it.isActionable }?.tp1Price ?: return

        val title = when {
            comparison.isHexaConfluence -> "SEMPURNA MUTLAK 6/6 SEARAH $dir · XAUUSD"
            comparison.isPentaConfluence -> "MUTLAK 5/${comparison.totalEngines} SEARAH $dir · XAUUSD"
            comparison.isQuadConfluence -> "SEMPURNA 4/${comparison.totalEngines} SEARAH $dir · XAUUSD"
            comparison.isTripleConfluence -> "SUPER KUAT 3/${comparison.totalEngines} SEARAH $dir · XAUUSD"
            else -> "KONFLUENSI ${comparison.agreementCount}/${comparison.totalEngines} SEARAH $dir · XAUUSD"
        }
        val parts = buildList {
            mainSignal?.let { add("ZF-Core (${it.playbook.code})") }
            companion?.takeIf { it.isActionable }?.let { add("APEX-Q ${it.convictionPct}%") }
            thirdEngine?.takeIf { it.isActionable }?.let { add("STRAT-X ${it.convictionPct}%") }
            fourthEngine?.takeIf { it.isActionable }?.let { add("PULSE-V ${it.convictionPct}%") }
            fifthEngine?.takeIf { it.isActionable }?.let { add("MACRO-X ${it.convictionPct}%") }
            sixthEngine?.takeIf { it.isActionable }?.let { add("SPECTRA-Z ${it.convictionPct}%") }
        }.joinToString(" + ")
        val body = String.format(
            Locale.US,
            "%s (%d%% bobot) | Entry %.2f · SL %.2f · TP1 %.2f",
            parts,
            comparison.weightedConfidencePct,
            entry,
            sl,
            tp1
        )
        val extra = if (mainSignal != null && mainSignal.suggestedLots > 0.0) {
            "\nLot Aman: ${String.format(Locale.US, "%.2f", mainSignal.suggestedLots)} | Net RR ZF: ${String.format(Locale.US, "%.2f", mainSignal.netRr)}R"
        } else {
            "\nKonfluensi aman lolos gate berita & spread — wajib patuhi SL."
        }
        val notif = NotificationCompat.Builder(context, CHANNEL_CONFLUENCE)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setColor(0xFFE5B54D.toInt())
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$body$extra"))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVibrate(longArrayOf(0, 220, 120, 220, 120, 400))
            .setAutoCancel(true)
            .setContentIntent(launchPendingIntent())
            .build()
        manager.notify(nextNotifId(), notif)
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
        manager.notify(nextNotifId(), notif)
    }

    fun speakConfluence(
        mainSignal: TradingSignal?,
        comparison: DualEngineComparison
    ) {
        val dir = comparison.direction ?: mainSignal?.direction ?: return
        voiceSpeaker.speakConfluence(
            direction = dir,
            playbookCode = mainSignal?.playbook?.code ?: "pendamping",
            agreementCount = comparison.agreementCount,
            totalEngines = comparison.totalEngines
        )
    }

    fun testVoiceAlert(direction: SignalDirection) {
        voiceSpeaker.speakTest(direction)
    }

    fun notifyTradeMilestone(title: String, detail: String) {
        if (!canPostNotifications()) return
        val notif = NotificationCompat.Builder(context, CHANNEL_SIGNAL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setColor(0xFFE5B54D.toInt())
            .setContentTitle(title)
            .setContentText(detail)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(launchPendingIntent())
            .build()
        manager.notify(nextNotifId(), notif)
    }

    fun speakTradeMilestone(idText: String, enText: String) {
        voiceSpeaker.speakTradeMilestone(idText, enText)
    }
}