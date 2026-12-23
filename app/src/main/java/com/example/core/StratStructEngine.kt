package com.example.core

import androidx.compose.runtime.Immutable
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Immutable
data class StratFactorVote(
    val id: String,
    val name: String,
    val readout: String,
    val vote: Int, // +1 bullish, -1 bearish, 0 neutral
    val weight: Double
)

@Immutable
data class StratStructSignal(
    val idempotencyKey: String,
    val timestampMs: Long,
    val direction: ApexDirection,
    val convictionPct: Int, // 0..100
    val entryPrice: Double,
    val stopLoss: Double,
    val tp1Price: Double,
    val tp2Price: Double,
    val netRr: Double,
    val structureState: String,
    val ichimokuState: String,
    val macdHistogram: Double,
    val stochK: Double,
    val stochD: Double,
    val h1StructureState: String,
    val factors: List<StratFactorVote>,
    val summary: String,
    val isActionable: Boolean
)

/**
 * STRAT-X V1 — Third Strictly Independent Companion Engine (Market Structure & Oscillator).
 * Zero overlap with ZF-Core V3.0 (no VWAP z_drift, no S_raw, no ADX/ER, no RSI, no Playbooks)
 * AND zero overlap with APEX-Q V1 (no Supertrend, no HMA, no LinReg, no Donchian, no CLV).
 */
object StratStructEngine {

    const val ACTIONABLE_CONVICTION_THRESHOLD = 68
    private const val MIN_AGREEING_FACTORS = 3

    fun evaluate(
        nowMs: Long,
        quote: LiveQuote?,
        candlesM15: List<Candle>,
        candlesH1: List<Candle>
    ): StratStructSignal? {
        if (candlesM15.size < 35) return null

        val lastBar = candlesM15.last()
        val closes = candlesM15.map { it.close }
        val entry = quote?.mid ?: lastBar.close
        val spread = quote?.spreadPrice ?: 0.25

        // Pillar 1: Fractal Swing Market Structure (M15, left=2, right=2)
        val (swingVote, swingReadout, swingState) = computeSwingStructure(candlesM15, entry)

        // Pillar 2: Ichimoku Tenkan(9) / Kijun(26) & Equilibrium Cloud Proxy
        val (ichVote, ichReadout, ichState) = computeIchimoku(candlesM15, entry)

        // Pillar 3: MACD(12, 26, 9) Histogram Direction & Acceleration
        val (macdVote, macdReadout, macdHist) = computeMacd(closes)

        // Pillar 4: Stochastic %K(14,3) / %D(3) Healthy Momentum Zone
        val (stochVote, stochReadout, kVal, dVal) = computeStochastic(candlesM15)

        // Pillar 5: H1 Structure relative to 20-bar Midpoint
        val (h1Vote, h1Readout, h1State) = computeH1Structure(candlesH1, entry)

        val factors = listOf(
            StratFactorVote("bos", "Struktur Swing (BOS)", swingReadout, swingVote, 0.28),
            StratFactorVote("ichimoku", "Ichimoku TK (9/26)", ichReadout, ichVote, 0.22),
            StratFactorVote("macd", "MACD (12,26,9)", macdReadout, macdVote, 0.20),
            StratFactorVote("stoch", "Stochastic (14,3,3)", stochReadout, stochVote, 0.14),
            StratFactorVote("h1_struct", "Struktur H1", h1Readout, h1Vote, 0.16)
        )

        val rawScore = factors.sumOf { it.vote * it.weight } // -1.0 .. +1.0
        val convictionPct = (abs(rawScore) * 100.0).roundToInt().coerceIn(0, 100)
        val direction = when {
            rawScore >= 0.28 -> ApexDirection.BUY
            rawScore <= -0.28 -> ApexDirection.SELL
            else -> ApexDirection.NEUTRAL
        }

        val agreeingCount = factors.count { f ->
            (direction == ApexDirection.BUY && f.vote > 0) ||
                (direction == ApexDirection.SELL && f.vote < 0)
        }

        // Independent volatility sizing & dead-market filter
        val atr14 = max(simpleTrueRangeAvg(candlesM15, 14), 1.5)
        val isMarketAlive = entry <= 0.0 || (atr14 / entry) >= 0.0004
        val exhaust = MarketGuards.checkOverextension(candlesM15, entry, direction, atr14)
        val isActionable = direction != ApexDirection.NEUTRAL &&
            isMarketAlive &&
            !exhaust.isOverextended &&
            agreeingCount >= MIN_AGREEING_FACTORS &&
            convictionPct >= ACTIONABLE_CONVICTION_THRESHOLD

        val slDist = max(atr14 * 1.6, 2.2)
        val stopLoss = if (direction == ApexDirection.SELL) entry + slDist else entry - slDist
        val tp1Price = if (direction == ApexDirection.SELL) entry - slDist * 1.75 else entry + slDist * 1.75
        val tp2Price = if (direction == ApexDirection.SELL) entry - slDist * 2.8 else entry + slDist * 2.8
        val netRr = max(0.0, (slDist * 1.75 - spread) / max(slDist + spread, 0.1))

        val summary = when {
            exhaust.isOverextended -> exhaust.reason ?: "STRAT-X menahan entry — tunggu pullback."
            isActionable -> "STRAT-X $agreeingCount/5 pilar sepakat ${direction.label} ($convictionPct%). Struktur: $swingState."
            !isMarketAlive -> "Pasar terlalu sepi (volatilitas rendah). STRAT-X menahan sinyal."
            direction == ApexDirection.NEUTRAL -> "Struktur & osilator netral ($convictionPct%). Menunggu BOS/momentum jelas."
            else -> "Bias ${direction.label} ($convictionPct%, $agreeingCount/5) belum mencapai ambang valid $ACTIONABLE_CONVICTION_THRESHOLD%."
        }

        val key = "STRAT-${direction.name.first()}-${lastBar.timestampMs / 900_000L}"

        return StratStructSignal(
            idempotencyKey = key,
            timestampMs = nowMs,
            direction = direction,
            convictionPct = convictionPct,
            entryPrice = entry,
            stopLoss = stopLoss,
            tp1Price = tp1Price,
            tp2Price = tp2Price,
            netRr = netRr,
            structureState = swingState,
            ichimokuState = ichState,
            macdHistogram = macdHist,
            stochK = kVal,
            stochD = dVal,
            h1StructureState = h1State,
            factors = factors,
            summary = summary,
            isActionable = isActionable
        )
    }

    private fun computeSwingStructure(candles: List<Candle>, price: Double): Triple<Int, String, String> {
        val highs = mutableListOf<Double>()
        val lows = mutableListOf<Double>()
        val start = max(2, candles.size - 38)
        for (i in start until candles.size - 2) {
            val c = candles[i]
            val isHigh = c.high >= candles[i - 1].high && c.high >= candles[i - 2].high &&
                c.high >= candles[i + 1].high && c.high >= candles[i + 2].high
            val isLow = c.low <= candles[i - 1].low && c.low <= candles[i - 2].low &&
                c.low <= candles[i + 1].low && c.low <= candles[i + 2].low
            if (isHigh) highs.add(c.high)
            if (isLow) lows.add(c.low)
        }

        if (highs.size < 2 || lows.size < 2) {
            val mid = candles.takeLast(16).let { (it.maxOf { b -> b.high } + it.minOf { b -> b.low }) / 2.0 }
            val v = if (price > mid) 1 else if (price < mid) -1 else 0
            val label = if (v > 0) "Atas Mid" else if (v < 0) "Bawah Mid" else "Datar"
            return Triple(v, "Pivot terbatas · $label", label)
        }

        val lastH = highs.last()
        val prevH = highs[highs.size - 2]
        val lastL = lows.last()
        val prevL = lows[lows.size - 2]

        // Live Break of Structure (BOS) takes priority over prior HH-HL / LH-LL history
        val liveBreakBull = price > lastH
        val liveBreakBear = price < lastL
        val structBull = lastH > prevH && lastL > prevL
        val structBear = lastH < prevH && lastL < prevL

        return when {
            liveBreakBull && !liveBreakBear -> Triple(
                1,
                String.format(Locale.US, "BOS Atas (H:%.1f)", lastH),
                "BOS Atas"
            )
            liveBreakBear && !liveBreakBull -> Triple(
                -1,
                String.format(Locale.US, "BOS Bawah (L:%.1f)", lastL),
                "BOS Bawah"
            )
            structBull && !structBear -> Triple(
                1,
                String.format(Locale.US, "HH-HL (H:%.1f)", lastH),
                "HH-HL"
            )
            structBear && !structBull -> Triple(
                -1,
                String.format(Locale.US, "LH-LL (L:%.1f)", lastL),
                "LH-LL"
            )
            else -> Triple(0, "Konsolidasi", "Sideways")
        }
    }

    private fun computeIchimoku(candles: List<Candle>, price: Double): Triple<Int, String, String> {
        fun midpoint(slice: List<Candle>): Double = (slice.maxOf { it.high } + slice.minOf { it.low }) / 2.0
        val tenkan = midpoint(candles.takeLast(9))
        val kijun = midpoint(candles.takeLast(26))
        val senkouA = (tenkan + kijun) / 2.0
        val senkouB = if (candles.size >= 52) midpoint(candles.takeLast(52)) else midpoint(candles)
        val cloudTop = max(senkouA, senkouB)
        val cloudBot = min(senkouA, senkouB)

        return when {
            tenkan > kijun && price >= cloudTop -> Triple(1, "TK↑ & Atas Awan", "BULLISH")
            tenkan < kijun && price <= cloudBot -> Triple(-1, "TK↓ & Bawah Awan", "BEARISH")
            tenkan > kijun && price >= kijun -> Triple(1, "TK↑ (Tembus Kijun)", "BULL_EARLY")
            tenkan < kijun && price <= kijun -> Triple(-1, "TK↓ (Tembus Kijun)", "BEAR_EARLY")
            else -> Triple(0, "Di Dalam Awan", "NETRAL")
        }
    }

    private fun emaSeries(values: List<Double>, period: Int): List<Double> {
        if (values.isEmpty()) return emptyList()
        val k = 2.0 / (period + 1.0)
        val out = ArrayList<Double>(values.size)
        var prev = values.first()
        out.add(prev)
        for (i in 1 until values.size) {
            prev = values[i] * k + prev * (1.0 - k)
            out.add(prev)
        }
        return out
    }

    private fun computeMacd(closes: List<Double>): Triple<Int, String, Double> {
        if (closes.size < 30) return Triple(0, "Data kurang", 0.0)
        val ema12 = emaSeries(closes, 12)
        val ema26 = emaSeries(closes, 26)
        val macdLine = closes.indices.map { ema12[it] - ema26[it] }
        val signalLine = emaSeries(macdLine, 9)
        val histNow = macdLine.last() - signalLine.last()
        val histPrev = macdLine[macdLine.size - 2] - signalLine[signalLine.size - 2]
        val vote = when {
            histNow > 0 && histNow >= histPrev -> 1
            histNow < 0 && histNow <= histPrev -> -1
            histNow > 0.08 -> 1
            histNow < -0.08 -> -1
            else -> 0
        }
        val arrow = if (histNow >= histPrev) "↑" else "↓"
        return Triple(vote, String.format(Locale.US, "Hist %+.2f %s", histNow, arrow), histNow)
    }

    private data class StochResult(val vote: Int, val readout: String, val k: Double, val d: Double)

    private fun computeStochastic(candles: List<Candle>): StochResult {
        if (candles.size < 18) return StochResult(0, "Data kurang", 50.0, 50.0)
        val rawK = ArrayList<Double>()
        val window = 14
        val start = max(window - 1, candles.size - 12)
        for (i in start until candles.size) {
            val slice = candles.subList(i - window + 1, i + 1)
            val hi = slice.maxOf { it.high }
            val lo = slice.minOf { it.low }
            val span = hi - lo
            rawK.add(if (span <= 1e-6) 50.0 else ((candles[i].close - lo) / span) * 100.0)
        }
        val smoothK = ArrayList<Double>()
        for (i in 2 until rawK.size) {
            smoothK.add((rawK[i] + rawK[i - 1] + rawK[i - 2]) / 3.0)
        }
        if (smoothK.size < 3) return StochResult(0, "Data kurang", 50.0, 50.0)
        val kNow = smoothK.last()
        val dNow = smoothK.takeLast(3).average()
        val vote = when {
            kNow > dNow && kNow in 20.0..88.0 -> 1
            kNow < dNow && kNow in 12.0..80.0 -> -1
            kNow >= 55.0 && kNow > dNow -> 1
            kNow <= 45.0 && kNow < dNow -> -1
            else -> 0
        }
        return StochResult(vote, String.format(Locale.US, "K:%.0f D:%.0f", kNow, dNow), kNow, dNow)
    }

    private fun computeH1Structure(candlesH1: List<Candle>, price: Double): Triple<Int, String, String> {
        if (candlesH1.size < 12) return Triple(0, "H1 terbatas", "NETRAL")
        val slice = candlesH1.takeLast(20)
        val hi = slice.maxOf { it.high }
        val lo = slice.minOf { it.low }
        val mid = (hi + lo) / 2.0
        val recentCloses = slice.takeLast(4).map { it.close }
        val slopeUp = recentCloses.last() > recentCloses.first()
        val slopeDown = recentCloses.last() < recentCloses.first()
        return when {
            price > mid && slopeUp -> Triple(1, "Atas Mid H1 ↑", "BULLISH")
            price < mid && slopeDown -> Triple(-1, "Bawah Mid H1 ↓", "BEARISH")
            price > mid + (hi - lo) * 0.15 -> Triple(1, "Zona Atas H1", "BULL_ZONE")
            price < mid - (hi - lo) * 0.15 -> Triple(-1, "Zona Bawah H1", "BEAR_ZONE")
            else -> Triple(0, "Tengah Range H1", "NETRAL")
        }
    }

    private fun simpleTrueRangeAvg(candles: List<Candle>, period: Int): Double {
        if (candles.size < period + 1) return 2.5
        val start = candles.size - period
        var sum = 0.0
        for (i in start until candles.size) {
            val c = candles[i]
            val p = candles[i - 1].close
            val tr = max(c.high - c.low, max(abs(c.high - p), abs(c.low - p)))
            sum += tr
        }
        return sum / period
    }
}