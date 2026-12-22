package com.example.core

import androidx.compose.runtime.Immutable
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.abs

enum class RecapPeriod(val label: String) {
    TODAY("Hari Ini"),
    DAYS_7("7 Hari"),
    DAYS_30("30 Hari"),
    ALL("Semua")
}

@Immutable
data class PlaybookRecapRow(
    val playbook: PlaybookType,
    val totalClosed: Int,
    val wins: Int,
    val losses: Int,
    val breakevens: Int,
    val timeStops: Int,
    val winRatePct: Double,
    val netR: Double
)

@Immutable
data class SignalRecapSummary(
    val period: RecapPeriod,
    val totalSignals: Int = 0,
    val activeCount: Int = 0,
    val closedCount: Int = 0,
    val wins: Int = 0,
    val losses: Int = 0,
    val breakevens: Int = 0,
    val timeStops: Int = 0,
    val expiredCount: Int = 0,
    val winRatePct: Double = 0.0,
    val profitFactor: Double = 0.0,
    val totalNetR: Double = 0.0,
    val expectancyR: Double = 0.0,
    val maxDrawdownR: Double = 0.0,
    val bestWinStreak: Int = 0,
    val worstLossStreak: Int = 0,
    val buyClosed: Int = 0,
    val buyNetR: Double = 0.0,
    val sellClosed: Int = 0,
    val sellNetR: Double = 0.0,
    val playbookRows: List<PlaybookRecapRow> = emptyList(),
    val equityCurveR: List<Double> = emptyList()
)

/**
 * Pure Kotlin calculator computing auditable signal performance recaps from Room history.
 * Zero external API calls, zero approximations — uses exact realizedR (or fallback netRr / -1.0 / -0.15).
 */
object SignalRecapCalculator {

    private val CLOSED_STATUSES = setOf(
        SignalStatus.WIN,
        SignalStatus.LOSS,
        SignalStatus.BREAKEVEN,
        SignalStatus.TIME_STOP
    )

    fun startOfPeriodMs(period: RecapPeriod, nowMs: Long): Long {
        return when (period) {
            RecapPeriod.ALL -> 0L
            RecapPeriod.DAYS_7 -> nowMs - 7L * 24L * 60L * 60L * 1000L
            RecapPeriod.DAYS_30 -> nowMs - 30L * 24L * 60L * 60L * 1000L
            RecapPeriod.TODAY -> {
                val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Jakarta")).apply {
                    timeInMillis = nowMs
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                cal.timeInMillis
            }
        }
    }

    fun compute(
        signals: List<TradingSignal>,
        period: RecapPeriod,
        nowMs: Long
    ): SignalRecapSummary {
        val cutoffMs = startOfPeriodMs(period, nowMs)
        val scoped = signals
            .filter { it.timestampMs >= cutoffMs }
            .sortedBy { it.timestampMs }

        val activeCount = scoped.count { it.status == SignalStatus.ACTIVE || it.status == SignalStatus.EXECUTED }
        val expiredCount = scoped.count { it.status == SignalStatus.EXPIRED }
        val closed = scoped.filter { it.status in CLOSED_STATUSES }

        var wins = 0
        var losses = 0
        var breakevens = 0
        var timeStops = 0
        var sumWinR = 0.0
        var sumLossR = 0.0
        var equityR = 0.0
        var peakR = 0.0
        var maxDdR = 0.0
        var curWinStreak = 0
        var bestWinStreak = 0
        var curLossStreak = 0
        var worstLossStreak = 0
        var buyClosed = 0
        var buyNetR = 0.0
        var sellClosed = 0
        var sellNetR = 0.0

        val curve = ArrayList<Double>(closed.size + 1)
        curve.add(0.0)

        closed.forEach { sig ->
            val r = realizedRFor(sig)
            when (sig.status) {
                SignalStatus.WIN -> {
                    wins++
                    sumWinR += abs(r)
                    curWinStreak++
                    curLossStreak = 0
                    if (curWinStreak > bestWinStreak) bestWinStreak = curWinStreak
                }
                SignalStatus.LOSS -> {
                    losses++
                    sumLossR += abs(r)
                    curLossStreak++
                    curWinStreak = 0
                    if (curLossStreak > worstLossStreak) worstLossStreak = curLossStreak
                }
                SignalStatus.BREAKEVEN -> {
                    breakevens++
                    curWinStreak = 0
                    curLossStreak = 0
                }
                SignalStatus.TIME_STOP -> {
                    timeStops++
                    if (r >= 0.0) sumWinR += r else sumLossR += abs(r)
                    curWinStreak = 0
                    curLossStreak = 0
                }
                else -> Unit
            }

            if (sig.direction == SignalDirection.BUY) {
                buyClosed++
                buyNetR += r
            } else {
                sellClosed++
                sellNetR += r
            }

            equityR += r
            if (equityR > peakR) peakR = equityR
            val dd = peakR - equityR
            if (dd > maxDdR) maxDdR = dd
            curve.add(equityR)
        }

        val decisive = wins + losses
        val winRatePct = if (decisive > 0) (wins.toDouble() / decisive.toDouble()) * 100.0 else 0.0
        val profitFactor = when {
            sumLossR > 1e-6 -> sumWinR / sumLossR
            sumWinR > 0.0 -> 9.99
            else -> 0.0
        }
        val expectancyR = if (closed.isNotEmpty()) equityR / closed.size.toDouble() else 0.0

        val playbookRows = PlaybookType.entries.map { pb ->
            val pbClosed = closed.filter { it.playbook == pb }
            val pbWins = pbClosed.count { it.status == SignalStatus.WIN }
            val pbLosses = pbClosed.count { it.status == SignalStatus.LOSS }
            val pbBe = pbClosed.count { it.status == SignalStatus.BREAKEVEN }
            val pbTs = pbClosed.count { it.status == SignalStatus.TIME_STOP }
            val pbDecisive = pbWins + pbLosses
            val pbWr = if (pbDecisive > 0) (pbWins.toDouble() / pbDecisive.toDouble()) * 100.0 else 0.0
            val pbNetR = pbClosed.sumOf { realizedRFor(it) }
            PlaybookRecapRow(
                playbook = pb,
                totalClosed = pbClosed.size,
                wins = pbWins,
                losses = pbLosses,
                breakevens = pbBe,
                timeStops = pbTs,
                winRatePct = pbWr,
                netR = pbNetR
            )
        }

        return SignalRecapSummary(
            period = period,
            totalSignals = scoped.size,
            activeCount = activeCount,
            closedCount = closed.size,
            wins = wins,
            losses = losses,
            breakevens = breakevens,
            timeStops = timeStops,
            expiredCount = expiredCount,
            winRatePct = winRatePct,
            profitFactor = profitFactor,
            totalNetR = equityR,
            expectancyR = expectancyR,
            maxDrawdownR = maxDdR,
            bestWinStreak = bestWinStreak,
            worstLossStreak = worstLossStreak,
            buyClosed = buyClosed,
            buyNetR = buyNetR,
            sellClosed = sellClosed,
            sellNetR = sellNetR,
            playbookRows = playbookRows,
            equityCurveR = curve
        )
    }

    private fun realizedRFor(sig: TradingSignal): Double {
        val explicit = sig.realizedR
        if (explicit != null && explicit.isFinite()) return explicit
        return when (sig.status) {
            SignalStatus.WIN -> sig.netRr.coerceAtLeast(0.0)
            SignalStatus.LOSS -> -1.0
            SignalStatus.TIME_STOP -> -0.15
            else -> 0.0
        }
    }
}
