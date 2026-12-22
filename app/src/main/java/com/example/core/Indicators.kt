package com.example.core

import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Canonical technical indicator math matching ZF-Core V3.0 specifications:
 * - Wilder RMA ATR(14)
 * - Wilder ADX(14)
 * - Kaufman Efficiency Ratio ER(14)
 * - Session VWAP (Volume-Weighted EMA50 fallback when volume is flat)
 * - Bollinger Bands(20, 2) & RSI(14)
 */
object Indicators {

    fun emaSeries(values: List<Double>, period: Int): List<Double> {
        if (values.isEmpty() || period <= 0) return emptyList()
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

    fun emaLast(values: List<Double>, period: Int): Double {
        if (values.isEmpty()) return 0.0
        val k = 2.0 / (period + 1.0)
        var prev = values.first()
        for (i in 1 until values.size) {
            prev = values[i] * k + prev * (1.0 - k)
        }
        return prev
    }

    fun wilderAtr(candles: List<Candle>, period: Int = 14): Double {
        if (candles.size < 2) return 0.0
        val trs = DoubleArray(candles.size - 1)
        for (i in 1 until candles.size) {
            val c = candles[i]
            val prevClose = candles[i - 1].close
            val tr1 = c.high - c.low
            val tr2 = abs(c.high - prevClose)
            val tr3 = abs(c.low - prevClose)
            trs[i - 1] = max(tr1, max(tr2, tr3))
        }
        if (trs.size < period) {
            return trs.average()
        }
        var rma = 0.0
        for (i in 0 until period) rma += trs[i]
        rma /= period.toDouble()
        for (i in period until trs.size) {
            rma = ((rma * (period - 1)) + trs[i]) / period.toDouble()
        }
        return rma
    }

    fun wilderAdx(candles: List<Candle>, period: Int = 14): Double {
        if (candles.size < period * 2 + 2) return 20.0
        val size = candles.size - 1
        val tr = DoubleArray(size)
        val plusDm = DoubleArray(size)
        val minusDm = DoubleArray(size)

        for (i in 1 until candles.size) {
            val curr = candles[i]
            val prev = candles[i - 1]
            val upMove = curr.high - prev.high
            val downMove = prev.low - curr.low
            plusDm[i - 1] = if (upMove > downMove && upMove > 0) upMove else 0.0
            minusDm[i - 1] = if (downMove > upMove && downMove > 0) downMove else 0.0
            tr[i - 1] = max(curr.high - curr.low, max(abs(curr.high - prev.close), abs(curr.low - prev.close)))
        }

        var smoothTr = 0.0
        var smoothPlus = 0.0
        var smoothMinus = 0.0
        for (i in 0 until period) {
            smoothTr += tr[i]
            smoothPlus += plusDm[i]
            smoothMinus += minusDm[i]
        }

        val dxValues = ArrayList<Double>()
        for (i in period until size) {
            smoothTr = smoothTr - (smoothTr / period) + tr[i]
            smoothPlus = smoothPlus - (smoothPlus / period) + plusDm[i]
            smoothMinus = smoothMinus - (smoothMinus / period) + minusDm[i]

            if (smoothTr > 1e-9) {
                val pdi = 100.0 * (smoothPlus / smoothTr)
                val mdi = 100.0 * (smoothMinus / smoothTr)
                val sum = pdi + mdi
                val dx = if (sum > 1e-9) 100.0 * abs(pdi - mdi) / sum else 0.0
                dxValues.add(dx)
            }
        }
        if (dxValues.isEmpty()) return 20.0
        if (dxValues.size < period) return dxValues.average()

        var adx = 0.0
        for (i in 0 until period) adx += dxValues[i]
        adx /= period.toDouble()
        for (i in period until dxValues.size) {
            adx = ((adx * (period - 1)) + dxValues[i]) / period.toDouble()
        }
        return adx.coerceIn(0.0, 100.0)
    }

    /** Kaufman Efficiency Ratio ER(14) in [0, 1]. */
    fun kaufmanEr(closes: List<Double>, period: Int = 14): Double {
        if (closes.size <= period) return 0.25
        val end = closes.lastIndex
        val netChange = abs(closes[end] - closes[end - period])
        var sumChanges = 0.0
        for (i in (end - period + 1)..end) {
            sumChanges += abs(closes[i] - closes[i - 1])
        }
        if (sumChanges <= 1e-9) return 0.0
        return (netChange / sumChanges).coerceIn(0.0, 1.0)
    }

    fun rsi14(closes: List<Double>, period: Int = 14): Double {
        if (closes.size <= period) return 50.0
        var gain = 0.0
        var loss = 0.0
        for (i in 1..period) {
            val delta = closes[i] - closes[i - 1]
            if (delta >= 0) gain += delta else loss -= delta
        }
        var avgGain = gain / period
        var avgLoss = loss / period
        for (i in (period + 1) until closes.size) {
            val delta = closes[i] - closes[i - 1]
            val g = if (delta > 0) delta else 0.0
            val l = if (delta < 0) -delta else 0.0
            avgGain = ((avgGain * (period - 1)) + g) / period
            avgLoss = ((avgLoss * (period - 1)) + l) / period
        }
        if (avgLoss <= 1e-9) return 100.0
        val rs = avgGain / avgLoss
        return (100.0 - (100.0 / (1.0 + rs))).coerceIn(0.0, 100.0)
    }

    data class BollingerBand(val upper: Double, val mid: Double, val lower: Double)

    fun bollingerBands(closes: List<Double>, period: Int = 20, stdMult: Double = 2.0): BollingerBand {
        if (closes.isEmpty()) return BollingerBand(0.0, 0.0, 0.0)
        val slice = closes.takeLast(min(period, closes.size))
        val mean = slice.average()
        val variance = slice.sumOf { (it - mean) * (it - mean) } / slice.size.toDouble()
        val std = sqrt(variance)
        return BollingerBand(upper = mean + stdMult * std, mid = mean, lower = mean - stdMult * std)
    }

    /**
     * Session VWAP anchored to the current NY trading day (17:00 ET rollover).
     * Falls back gracefully to EMA(50) when cumulative volume is unavailable.
     */
    fun sessionVwapSeries(candles: List<Candle>): List<Double> {
        if (candles.isEmpty()) return emptyList()
        val out = ArrayList<Double>(candles.size)
        var currentDay = ""
        var cumPv = 0.0
        var cumVol = 0.0
        val emaFallback = emaSeries(candles.map { it.close }, 50)

        for (i in candles.indices) {
            val c = candles[i]
            val day = MarketSessionClock.nyDayKey(c.timestampMs)
            if (day != currentDay) {
                currentDay = day
                cumPv = 0.0
                cumVol = 0.0
            }
            val typical = (c.high + c.low + c.close) / 3.0
            val vol = c.volume.coerceAtLeast(0.0)
            cumPv += typical * vol
            cumVol += vol
            if (cumVol > 0.0) {
                out.add(cumPv / cumVol)
            } else {
                out.add(emaFallback[i])
            }
        }
        return out
    }

    fun median(values: List<Double>): Double {
        if (values.isEmpty()) return 0.0
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 0) {
            (sorted[mid - 1] + sorted[mid]) / 2.0
        } else {
            sorted[mid]
        }
    }

    fun percentile(values: List<Double>, p: Double): Double {
        if (values.isEmpty()) return 0.0
        val sorted = values.sorted()
        val clamped = p.coerceIn(0.0, 100.0)
        val idx = (clamped / 100.0) * (sorted.size - 1)
        val lower = idx.toInt()
        val upper = min(lower + 1, sorted.size - 1)
        val weight = idx - lower
        return sorted[lower] * (1.0 - weight) + sorted[upper] * weight
    }

    fun medianVolumeSameHour(candles: List<Candle>, targetEpochMs: Long, lookbackSessions: Int = 20): Double {
        val targetHour = MarketSessionClock.nyHourOfDay(targetEpochMs)
        val sameHour = candles
            .filter { MarketSessionClock.nyHourOfDay(it.timestampMs) == targetHour && it.volume > 0.0 }
            .takeLast(lookbackSessions)
            .map { it.volume }
        if (sameHour.size >= 3) return max(1.0, median(sameHour))
        val allPositive = candles.map { it.volume }.filter { it > 0.0 }.takeLast(40)
        return if (allPositive.isNotEmpty()) max(1.0, median(allPositive)) else 100.0
    }

    fun asianSessionRange(candles: List<Candle>): Pair<Double, Double> {
        val asian = candles.takeLast(96).filter { MarketSessionClock.isInAsianSession(it.timestampMs) }
        val source = if (asian.size >= 4) asian.takeLast(28) else candles.takeLast(24)
        if (source.isEmpty()) return 0.0 to 0.0
        return source.maxOf { it.high } to source.minOf { it.low }
    }

    fun computeKeyPriceLevels(candlesM15: List<Candle>): KeyPriceLevels? {
        if (candlesM15.size < 16) return null
        val byDay = candlesM15.groupBy { MarketSessionClock.nyDayKey(it.timestampMs) }
        val sortedDays = byDay.keys.sorted()
        val prevDayBars = if (sortedDays.size >= 2) {
            byDay[sortedDays[sortedDays.size - 2]].orEmpty()
        } else emptyList()
        val pdh = prevDayBars.takeIf { it.size >= 4 }?.maxOf { it.high }
        val pdl = prevDayBars.takeIf { it.size >= 4 }?.minOf { it.low }

        val currentDayBars = sortedDays.lastOrNull()?.let { byDay[it] }.orEmpty()
        val asianToday = currentDayBars.filter { MarketSessionClock.isInAsianSession(it.timestampMs) }
        val asianSource = when {
            asianToday.size >= 4 -> asianToday
            prevDayBars.isNotEmpty() -> prevDayBars.filter { MarketSessionClock.isInAsianSession(it.timestampMs) }
            else -> emptyList()
        }
        val ash = asianSource.takeIf { it.size >= 4 }?.maxOf { it.high }
        val asl = asianSource.takeIf { it.size >= 4 }?.minOf { it.low }

        if (pdh == null && pdl == null && ash == null && asl == null) return null
        return KeyPriceLevels(
            asianHigh = ash,
            asianLow = asl,
            prevDayHigh = pdh,
            prevDayLow = pdl
        )
    }

    fun sha256Short(payload: String): String {
        return try {
            val digest = MessageDigest.getInstance("SHA-256").digest(payload.toByteArray(Charsets.UTF_8))
            digest.take(6).joinToString("") { "%02x".format(it) }
        } catch (_: Exception) {
            payload.hashCode().toUInt().toString(16)
        }
    }
}
