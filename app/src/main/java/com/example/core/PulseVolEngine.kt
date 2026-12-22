package com.example.core

import androidx.compose.runtime.Immutable
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

@Immutable
data class PulseFactorVote(
    val id: String,
    val name: String,
    val readout: String,
    val vote: Int, // +1 bullish, -1 bearish, 0 neutral
    val weight: Double
)

@Immutable
data class PulseVolSignal(
    val idempotencyKey: String,
    val timestampMs: Long,
    val direction: ApexDirection,
    val convictionPct: Int, // 0..100
    val entryPrice: Double,
    val stopLoss: Double,
    val tp1Price: Double,
    val tp2Price: Double,
    val netRr: Double,
    val squeezeState: String,
    val fvgState: String,
    val rocPct: Double,
    val impulseRatio: Double,
    val h1ExpansionState: String,
    val factors: List<PulseFactorVote>,
    val summary: String,
    val isActionable: Boolean
)

/**
 * PULSE-V V1 — Fourth Strictly Independent Companion Engine (Volatility Squeeze, FVG & Impulse Flow).
 * ZERO indicator overlap with:
 * - ZF-Core V3.0 (no VWAP z_drift, no S_raw/S_norm, no ADX/ER, no RSI, no Playbooks A–D)
 * - APEX-Q V1 (no Supertrend, no HMA, no LinReg R², no Donchian, no Volume CLV)
 * - STRAT-X V1 (no Fractal Swing BOS, no Ichimoku, no MACD, no Stochastic, no H1 Midpoint)
 *
 * 5 Orthogonal Pillars reading ONLY raw Spot-calibrated OHLC candles:
 * 1. TTM Squeeze & Release (Bollinger 20×2.0 vs Keltner 20×1.5 ATR + midline displacement)
 * 2. Institutional 3-Candle Fair Value Gap (FVG) Imbalance (recent 14 closed M15 bars)
 * 3. Price Velocity ROC(10) normalized by ATR range
 * 4. 3-Bar Signed Body Impulse Pressure (raw candle aggression ratio)
 * 5. H1 Volatility Expansion (ATR(7) vs ATR(21) aligned with recent H1 body direction)
 */
object PulseVolEngine {

    const val ACTIONABLE_CONVICTION_THRESHOLD = 62
    private const val MIN_AGREEING_FACTORS = 3

    fun evaluate(
        nowMs: Long,
        quote: LiveQuote?,
        candlesM15: List<Candle>,
        candlesH1: List<Candle>
    ): PulseVolSignal? {
        if (candlesM15.size < 30) return null

        val lastBar = candlesM15.last()
        val entry = quote?.mid ?: lastBar.close
        val spread = quote?.spreadPrice ?: 0.25
        val atr14 = max(averageTrueRange(candlesM15, 14), 1.4)

        // Pillar 1: TTM Squeeze (Bollinger 20,2.0 vs Keltner 20,1.5)
        val (sqVote, sqReadout, sqState) = computeTtmSqueeze(candlesM15)

        // Pillar 2: 3-Candle Fair Value Gap (FVG) Institutional Imbalance
        val (fvgVote, fvgReadout, fvgState) = computeFairValueGap(candlesM15, atr14)

        // Pillar 3: Rate of Change ROC(10) Velocity Burst
        val (rocVote, rocReadout, rocPct) = computeRocVelocity(candlesM15, atr14)

        // Pillar 4: 3-Bar Signed Body Impulse Pressure
        val (impVote, impReadout, impRatio) = computeBodyImpulse(candlesM15)

        // Pillar 5: H1 ATR(7) / ATR(21) Volatility Expansion Bias
        val (h1Vote, h1Readout, h1State) = computeH1Expansion(candlesH1)

        val factors = listOf(
            PulseFactorVote("squeeze", "TTM Squeeze (BB/KC)", sqReadout, sqVote, 0.24),
            PulseFactorVote("fvg", "Fair Value Gap (FVG)", fvgReadout, fvgVote, 0.24),
            PulseFactorVote("roc", "Kecepatan ROC(10)", rocReadout, rocVote, 0.18),
            PulseFactorVote("impulse", "Impuls Body 3-Bar", impReadout, impVote, 0.18),
            PulseFactorVote("h1_exp", "Ekspansi Vol. H1", h1Readout, h1Vote, 0.16)
        )

        val rawScore = factors.sumOf { it.vote * it.weight } // -1.0 .. +1.0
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

        val isMarketAlive = entry <= 0.0 || (atr14 / entry) >= 0.00035
        val exhaust = MarketGuards.checkOverextension(candlesM15, entry, direction, atr14)
        val isActionable = direction != ApexDirection.NEUTRAL &&
            isMarketAlive &&
            !exhaust.isOverextended &&
            agreeingCount >= MIN_AGREEING_FACTORS &&
            convictionPct >= ACTIONABLE_CONVICTION_THRESHOLD

        val slDist = max(atr14 * 1.45, 2.0)
        val stopLoss = if (direction == ApexDirection.SELL) entry + slDist else entry - slDist
        val tp1Price = if (direction == ApexDirection.SELL) entry - slDist * 1.70 else entry + slDist * 1.70
        val tp2Price = if (direction == ApexDirection.SELL) entry - slDist * 2.60 else entry + slDist * 2.60
        val netRr = max(0.0, (slDist * 1.70 - spread) / max(slDist + spread, 0.1))

        val summary = when {
            exhaust.isOverextended -> exhaust.reason ?: "PULSE-V menahan entry — tunggu retest."
            isActionable -> "PULSE-V ${direction.label} ($convictionPct%): $agreeingCount/5 pilar volatilitas & FVG searah ($sqState · $fvgState)."
            direction != ApexDirection.NEUTRAL -> "PULSE-V condong ${direction.label} ($convictionPct%), tunggu konfirmasi ≥${ACTIONABLE_CONVICTION_THRESHOLD}% & 3/5 pilar."
            else -> "PULSE-V netral ($sqState · $fvgState). Belum ada ledakan impuls searah."
        }

        // Anchor idempotency strictly to M15 bar + direction (never convictionPct!) so alerts never spam
        val idKey = "PULSE-${direction.name.first()}-${lastBar.timestampMs / 900_000L}"

        return PulseVolSignal(
            idempotencyKey = idKey,
            timestampMs = nowMs,
            direction = direction,
            convictionPct = convictionPct,
            entryPrice = entry,
            stopLoss = stopLoss,
            tp1Price = tp1Price,
            tp2Price = tp2Price,
            netRr = netRr,
            squeezeState = sqState,
            fvgState = fvgState,
            rocPct = rocPct,
            impulseRatio = impRatio,
            h1ExpansionState = h1State,
            factors = factors,
            summary = summary,
            isActionable = isActionable
        )
    }

    private fun computeTtmSqueeze(candles: List<Candle>): Triple<Int, String, String> {
        val period = 20
        val window = candles.takeLast(period)
        val closes = window.map { it.close }
        val sma = closes.average()
        val variance = closes.sumOf { (it - sma) * (it - sma) } / closes.size
        val sd = sqrt(max(variance, 0.0))
        val bbUpper = sma + 2.0 * sd
        val bbLower = sma - 2.0 * sd

        val atr20 = averageTrueRange(candles, period)
        val kcUpper = sma + 1.5 * atr20
        val kcLower = sma - 1.5 * atr20
        val inSqueeze = bbUpper <= kcUpper && bbLower >= kcLower

        // Check previous bar squeeze to flag fresh squeeze release
        val prevInSqueeze = if (candles.size >= period + 2) {
            val prevSlice = candles.dropLast(1)
            val pWin = prevSlice.takeLast(period).map { it.close }
            val pSma = pWin.average()
            val pSd = sqrt(max(pWin.sumOf { (it - pSma) * (it - pSma) } / pWin.size, 0.0))
            val pAtr = averageTrueRange(prevSlice, period)
            (pSma + 2.0 * pSd) <= (pSma + 1.5 * pAtr) && (pSma - 2.0 * pSd) >= (pSma - 1.5 * pAtr)
        } else false

        val lastClose = candles.last().close
        val high20 = window.maxOf { it.high }
        val low20 = window.minOf { it.low }
        val donchMid = (high20 + low20) / 2.0
        val equilibrium = (donchMid + sma) / 2.0
        val momDelta = lastClose - equilibrium

        val stateLabel = when {
            !inSqueeze && prevInSqueeze -> "LEPAS SQUEEZE"
            inSqueeze -> "KOMPRESI"
            else -> "EKSPANSI"
        }

        val deadband = max(atr20 * 0.12, 0.15)
        val vote = when {
            inSqueeze && abs(momDelta) < deadband * 1.5 -> 0
            momDelta > deadband -> 1
            momDelta < -deadband -> -1
            else -> 0
        }
        val readout = String.format(Locale.US, "%s · Δ %+.2f", stateLabel, momDelta)
        return Triple(vote, readout, stateLabel)
    }

    private fun computeFairValueGap(candles: List<Candle>, atr14: Double): Triple<Int, String, String> {
        val lookbackStart = max(2, candles.size - 14)
        val currentClose = candles.last().close
        val minGap = max(atr14 * 0.12, 0.20)

        var lastBullGapIdx = -1
        var lastBullGapMid = 0.0
        var lastBearGapIdx = -1
        var lastBearGapMid = 0.0

        for (i in lookbackStart until candles.size) {
            val c1 = candles[i - 2]
            val c3 = candles[i]
            // Bullish FVG: c3.low > c1.high
            val bullGap = c3.low - c1.high
            if (bullGap >= minGap) {
                lastBullGapIdx = i
                lastBullGapMid = (c3.low + c1.high) / 2.0
            }
            // Bearish FVG: c1.low > c3.high
            val bearGap = c1.low - c3.high
            if (bearGap >= minGap) {
                lastBearGapIdx = i
                lastBearGapMid = (c1.low + c3.high) / 2.0
            }
        }

        val hasFreshBull = lastBullGapIdx >= 0 && currentClose >= lastBullGapMid - atr14 * 0.35
        val hasFreshBear = lastBearGapIdx >= 0 && currentClose <= lastBearGapMid + atr14 * 0.35

        return when {
            hasFreshBull && (!hasFreshBear || lastBullGapIdx > lastBearGapIdx) -> {
                val age = candles.lastIndex - lastBullGapIdx
                Triple(1, "FVG Bull (${age} bar lalu)", "FVG BULL")
            }
            hasFreshBear && (!hasFreshBull || lastBearGapIdx > lastBullGapIdx) -> {
                val age = candles.lastIndex - lastBearGapIdx
                Triple(-1, "FVG Bear (${age} bar lalu)", "FVG BEAR")
            }
            else -> Triple(0, "Tidak ada FVG aktif", "FVG NETRAL")
        }
    }

    private fun computeRocVelocity(candles: List<Candle>, atr14: Double): Triple<Int, String, Double> {
        val lookback = 10
        if (candles.size <= lookback) return Triple(0, "Data ROC kurang", 0.0)
        val cur = candles.last().close
        val prev = candles[candles.size - 1 - lookback].close
        if (prev <= 0.0) return Triple(0, "ROC 0.00%", 0.0)

        val delta = cur - prev
        val rocPct = (delta / prev) * 100.0
        val atrNorm = delta / max(atr14, 0.25)

        val vote = when {
            atrNorm >= 0.65 -> 1
            atrNorm <= -0.65 -> -1
            else -> 0
        }
        val readout = String.format(Locale.US, "%+.2f%% (%+.2f ATR)", rocPct, atrNorm)
        return Triple(vote, readout, rocPct)
    }

    private fun computeBodyImpulse(candles: List<Candle>): Triple<Int, String, Double> {
        val last3 = candles.takeLast(3)
        var signedBodySum = 0.0
        var totalRangeSum = 0.0
        for (c in last3) {
            signedBodySum += (c.close - c.open)
            totalRangeSum += max(c.high - c.low, 0.01)
        }
        val ratio = signedBodySum / max(totalRangeSum, 0.01)
        val vote = when {
            ratio >= 0.30 -> 1
            ratio <= -0.30 -> -1
            else -> 0
        }
        val label = String.format(Locale.US, "%+.0f%% tekanan body", ratio * 100.0)
        return Triple(vote, label, ratio)
    }

    private fun computeH1Expansion(candlesH1: List<Candle>): Triple<Int, String, String> {
        if (candlesH1.size < 16) return Triple(0, "Data H1 kurang", "H1 NETRAL")
        val shortAtr = averageTrueRange(candlesH1, min(7, candlesH1.size - 1))
        val longAtr = averageTrueRange(candlesH1, min(21, candlesH1.size - 1))
        val expRatio = shortAtr / max(longAtr, 0.10)

        val last3 = candlesH1.takeLast(3)
        val netMove = last3.last().close - last3.first().open
        val deadband = max(longAtr * 0.15, 0.30)

        val vote = when {
            expRatio >= 0.90 && netMove > deadband -> 1
            expRatio >= 0.90 && netMove < -deadband -> -1
            else -> 0
        }
        val state = when {
            vote > 0 -> "H1 NAIK"
            vote < 0 -> "H1 TURUN"
            else -> "H1 DATAR"
        }
        return Triple(vote, String.format(Locale.US, "ATR7/21 %.2f× · %+.2f", expRatio, netMove), state)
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
