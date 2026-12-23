package com.example.core

import androidx.compose.runtime.Immutable
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Immutable
data class SpectraFactorVote(
    val id: String,
    val name: String,
    val readout: String,
    val vote: Int, // +1 bullish, -1 bearish, 0 neutral
    val weight: Double
)

@Immutable
data class SpectraQuantSignal(
    val idempotencyKey: String,
    val timestampMs: Long,
    val direction: ApexDirection,
    val convictionPct: Int, // 0..100
    val entryPrice: Double,
    val stopLoss: Double,
    val tp1Price: Double,
    val tp2Price: Double,
    val netRr: Double,
    val aroonOsc: Double,
    val cci20: Double,
    val fisherValue: Double,
    val pivotBiasLabel: String,
    val m5MicroState: String,
    val factors: List<SpectraFactorVote>,
    val summary: String,
    val isActionable: Boolean
)

/**
 * SPECTRA-Z V1 — Sixth Strictly Orthogonal Engine (Tri-Timeframe Auction & Gaussian Quant).
 * Zero indicator overlap with ZF-Core, APEX-Q, STRAT-X, PULSE-V, or MACRO-X:
 * 1. Aroon Oscillator (25) — Time-since-High/Low dominance freshness
 * 2. CCI (20) — Typical-Price Mean Absolute Deviation drive (anti-exhaustion bounded)
 * 3. Ehlers Fisher Transform (10) — Gaussian turning-point acceleration
 * 4. Previous-Day 50% Equilibrium & Asian Range Acceptance
 * 5. M5 Micro-Momentum (EMA 8/21 + 3-bar M5 direction) for crisp execution timing
 */
object SpectraQuantEngine {

    const val ACTIONABLE_CONVICTION_THRESHOLD = 64
    private const val MIN_AGREEING_FACTORS = 3

    fun evaluate(
        nowMs: Long,
        quote: LiveQuote?,
        candlesM15: List<Candle>,
        candlesH1: List<Candle>,
        candlesM5: List<Candle> = emptyList(),
        keyLevels: KeyPriceLevels? = null
    ): SpectraQuantSignal? {
        if (candlesM15.size < 28) return null

        val lastBar = candlesM15.last()
        val refPrice = quote?.mid ?: lastBar.close
        val spread = quote?.spreadPrice ?: 0.25
        val atr14 = max(averageTrueRange(candlesM15, 14), 1.4)

        // Pillar 1: Aroon Oscillator (25)
        val (aroonVote, aroonReadout, aroonOsc) = computeAroonOsc(candlesM15, 25)

        // Pillar 2: CCI (20) Mean-Deviation Momentum
        val (cciVote, cciReadout, cci20) = computeCci(candlesM15, 20)

        // Pillar 3: Ehlers Fisher Transform (10)
        val (fishVote, fishReadout, fishVal) = computeFisherTransform(candlesM15, 10)

        // Pillar 4: Previous Day 50% Equilibrium & Asian Acceptance
        val levels = keyLevels ?: Indicators.computeKeyPriceLevels(candlesM15)
        val (pivVote, pivReadout, pivLabel) = computeDailyAcceptance(refPrice, atr14, levels, candlesH1)

        // Pillar 5: M5 Micro-Momentum Timing (with M15 fallback if M5 unavailable)
        val (m5Vote, m5Readout, m5State) = computeM5MicroTiming(candlesM5, candlesM15, atr14)

        val factors = listOf(
            SpectraFactorVote("aroon", "Aroon Osc (25)", aroonReadout, aroonVote, 0.22),
            SpectraFactorVote("cci", "CCI (20) Dev", cciReadout, cciVote, 0.20),
            SpectraFactorVote("fisher", "Fisher Gaussian (10)", fishReadout, fishVote, 0.22),
            SpectraFactorVote("pivot", "Ekilibrium & Asia", pivReadout, pivVote, 0.18),
            SpectraFactorVote("m5_micro", "Mikro M5 (EMA8/21)", m5Readout, m5Vote, 0.18)
        )

        val rawScore = factors.sumOf { it.vote * it.weight }
        val convictionPct = (abs(rawScore) * 100.0).roundToInt().coerceIn(0, 100)
        val direction = when {
            rawScore >= 0.24 -> ApexDirection.BUY
            rawScore <= -0.24 -> ApexDirection.SELL
            else -> ApexDirection.NEUTRAL
        }

        val agreeingCount = factors.count { f ->
            (direction == ApexDirection.BUY && f.vote > 0) ||
                (direction == ApexDirection.SELL && f.vote < 0)
        }

        val entry = when (direction) {
            ApexDirection.BUY -> quote?.ask ?: lastBar.close
            ApexDirection.SELL -> quote?.bid ?: lastBar.close
            ApexDirection.NEUTRAL -> quote?.mid ?: lastBar.close
        }

        val isMarketAlive = entry <= 0.0 || (atr14 / entry) >= 0.00035
        val exhaust = MarketGuards.checkOverextension(candlesM15, entry, direction, atr14)
        val isActionable = direction != ApexDirection.NEUTRAL &&
            isMarketAlive &&
            !exhaust.isOverextended &&
            agreeingCount >= MIN_AGREEING_FACTORS &&
            convictionPct >= ACTIONABLE_CONVICTION_THRESHOLD

        val slDist = max(atr14 * 1.50, 2.0)
        val stopLoss = if (direction == ApexDirection.SELL) entry + slDist else entry - slDist
        val tp1Price = if (direction == ApexDirection.SELL) entry - slDist * 1.75 else entry + slDist * 1.75
        val tp2Price = if (direction == ApexDirection.SELL) entry - slDist * 2.85 else entry + slDist * 2.85
        val netRr = max(0.0, (slDist * 1.75 - spread) / max(slDist + spread, 0.1))

        val summary = when {
            exhaust.isOverextended -> exhaust.reason ?: "SPECTRA-Z menahan entry — tunggu retest."
            isActionable -> "SPECTRA-Z ${direction.label} ($convictionPct%): $agreeingCount/5 pilar lelang & M5 searah ($pivLabel · $m5State)."
            direction != ApexDirection.NEUTRAL -> "SPECTRA-Z condong ${direction.label} ($convictionPct%), tunggu konfirmasi ≥${ACTIONABLE_CONVICTION_THRESHOLD}% & 3/5 pilar."
            else -> "SPECTRA-Z netral ($pivLabel · $m5State). Menunggu dorongan lelang & M5 searah."
        }

        val idKey = "SPC-${direction.name.first()}-${lastBar.timestampMs / 900_000L}"

        return SpectraQuantSignal(
            idempotencyKey = idKey,
            timestampMs = nowMs,
            direction = direction,
            convictionPct = convictionPct,
            entryPrice = entry,
            stopLoss = stopLoss,
            tp1Price = tp1Price,
            tp2Price = tp2Price,
            netRr = netRr,
            aroonOsc = aroonOsc,
            cci20 = cci20,
            fisherValue = fishVal,
            pivotBiasLabel = pivLabel,
            m5MicroState = m5State,
            factors = factors,
            summary = summary,
            isActionable = isActionable
        )
    }

    private fun computeAroonOsc(candles: List<Candle>, period: Int): Triple<Int, String, Double> {
        val slice = candles.takeLast(period + 1)
        var maxIdx = 0
        var minIdx = 0
        for (i in 1 until slice.size) {
            if (slice[i].high >= slice[maxIdx].high) maxIdx = i
            if (slice[i].low <= slice[minIdx].low) minIdx = i
        }
        val p = (slice.size - 1).coerceAtLeast(1)
        val aroonUp = (maxIdx.toDouble() / p) * 100.0
        val aroonDown = (minIdx.toDouble() / p) * 100.0
        val osc = aroonUp - aroonDown
        val vote = when {
            osc >= 36.0 && aroonUp >= 68.0 -> 1
            osc <= -36.0 && aroonDown >= 68.0 -> -1
            else -> 0
        }
        return Triple(vote, String.format(Locale.US, "Osc %+.0f (U:%.0f D:%.0f)", osc, aroonUp, aroonDown), osc)
    }

    private fun computeCci(candles: List<Candle>, period: Int): Triple<Int, String, Double> {
        val slice = candles.takeLast(period)
        val tp = slice.map { (it.high + it.low + it.close) / 3.0 }
        val sma = tp.average()
        val meanDev = tp.sumOf { abs(it - sma) } / tp.size.toDouble()
        val cci = if (meanDev <= 1e-6) 0.0 else (tp.last() - sma) / (0.015 * meanDev)
        // Bounded to avoid chasing extreme exhausted CCI spikes (> 230)
        val vote = when {
            cci in 55.0..230.0 -> 1
            cci in -230.0..-55.0 -> -1
            else -> 0
        }
        return Triple(vote, String.format(Locale.US, "CCI %+.0f", cci), cci)
    }

    private fun computeFisherTransform(candles: List<Candle>, period: Int): Triple<Int, String, Double> {
        val slice = candles.takeLast(max(period + 14, 24))
        var valX = 0.0
        var fish = 0.0
        var prevFish = 0.0

        for (i in slice.indices) {
            val start = max(0, i - period + 1)
            var hi = slice[start].high
            var lo = slice[start].low
            for (j in start..i) {
                if (slice[j].high > hi) hi = slice[j].high
                if (slice[j].low < lo) lo = slice[j].low
            }
            val hl2 = (slice[i].high + slice[i].low) / 2.0
            val span = max(hi - lo, 1e-4)
            val norm = ((hl2 - lo) / span - 0.5) * 2.0
            valX = (0.33 * norm + 0.67 * valX).coerceIn(-0.99, 0.99)
            prevFish = fish
            fish = 0.5 * ln((1.0 + valX) / (1.0 - valX)) + 0.5 * prevFish
        }

        val vote = when {
            fish > prevFish && fish > -1.2 && (fish > 0.20 || prevFish <= 0.0) -> 1
            fish < prevFish && fish < 1.2 && (fish < -0.20 || prevFish >= 0.0) -> -1
            else -> 0
        }
        val arrow = if (fish >= prevFish) "↑" else "↓"
        return Triple(vote, String.format(Locale.US, "%+.2f %s", fish, arrow), fish)
    }

    private fun computeDailyAcceptance(
        price: Double,
        atr: Double,
        levels: KeyPriceLevels?,
        candlesH1: List<Candle>
    ): Triple<Int, String, String> {
        val pdh = levels?.prevDayHigh
        val pdl = levels?.prevDayLow
        val ash = levels?.asianHigh
        val asl = levels?.asianLow

        if (pdh != null && pdl != null) {
            val pdMid = (pdh + pdl) / 2.0
            val bullAcc = price > pdMid && (ash == null || price >= ash - atr * 0.15)
            val bearAcc = price < pdMid && (asl == null || price <= asl + atr * 0.15)
            return when {
                bullAcc -> Triple(1, String.format(Locale.US, "Atas Eq %.1f", pdMid), "TERIMA ATAS")
                bearAcc -> Triple(-1, String.format(Locale.US, "Bawah Eq %.1f", pdMid), "TERIMA BAWAH")
                else -> Triple(0, String.format(Locale.US, "Area Eq %.1f", pdMid), "ZONA TENGAH")
            }
        }

        if (candlesH1.size >= 12) {
            val slice = candlesH1.takeLast(24)
            val eq = (slice.maxOf { it.high } + slice.minOf { it.low }) / 2.0
            return when {
                price > eq + atr * 0.25 -> Triple(1, String.format(Locale.US, "Atas H1 Eq %.1f", eq), "TERIMA ATAS")
                price < eq - atr * 0.25 -> Triple(-1, String.format(Locale.US, "Bawah H1 Eq %.1f", eq), "TERIMA BAWAH")
                else -> Triple(0, String.format(Locale.US, "Netral Eq %.1f", eq), "ZONA TENGAH")
            }
        }
        return Triple(0, "Level harian siap", "ZONA TENGAH")
    }

    private fun computeM5MicroTiming(
        candlesM5: List<Candle>,
        candlesM15: List<Candle>,
        atrM15: Double
    ): Triple<Int, String, String> {
        if (candlesM5.size >= 24) {
            val closes = candlesM5.map { it.close }
            val ema8 = Indicators.emaLast(closes, 8)
            val ema21 = Indicators.emaLast(closes, 21)
            val delta3 = candlesM5.last().close - candlesM5[candlesM5.size - 4].open
            val deadband = max(atrM15 * 0.03, 0.10)
            return when {
                ema8 > ema21 + deadband && delta3 > 0.0 -> Triple(1, String.format(Locale.US, "M5 ↑ (%+.2f)", delta3), "M5 BULL")
                ema8 < ema21 - deadband && delta3 < 0.0 -> Triple(-1, String.format(Locale.US, "M5 ↓ (%+.2f)", delta3), "M5 BEAR")
                else -> Triple(0, "M5 Konsolidasi", "M5 DATAR")
            }
        }
        // Fallback when M5 bars are absent (e.g. historical backtest): 2-bar M15 candle velocity
        val c1 = candlesM15[candlesM15.size - 2]
        val c2 = candlesM15.last()
        return when {
            c2.close > c2.open && c2.close > c1.close -> Triple(1, "M15 Dorong ↑", "MIKRO BULL")
            c2.close < c2.open && c2.close < c1.close -> Triple(-1, "M15 Dorong ↓", "MIKRO BEAR")
            else -> Triple(0, "Mikro Datar", "MIKRO DATAR")
        }
    }

    private fun averageTrueRange(candles: List<Candle>, period: Int): Double {
        if (candles.size < 2) return 0.0
        val count = min(period, candles.size - 1)
        val start = candles.size - count
        var sum = 0.0
        for (i in start until candles.size) {
            val cur = candles[i]
            val prevClose = candles[i - 1].close
            val tr = max(cur.high - cur.low, max(abs(cur.high - prevClose), abs(cur.low - prevClose)))
            sum += tr
        }
        return sum / count.toDouble()
    }
}