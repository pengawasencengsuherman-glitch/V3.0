package com.example

import com.example.core.Candle
import com.example.core.Indicators
import com.example.core.MarketRegime
import com.example.core.MarketSession
import com.example.core.MarketSessionClock
import com.example.core.PlaybookType
import com.example.core.SignalCopyFormatter
import com.example.core.SignalDirection
import com.example.core.SignalStatus
import com.example.core.SmtDivergenceState
import com.example.core.TradingSignal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class V41UpgradeTest {

    @Test
    fun quietHoursHandlesOvernightWrapAndDaytimeWindow() {
        val wib = TimeZone.getTimeZone("Asia/Jakarta")
        fun wibMs(hour: Int): Long = Calendar.getInstance(wib).apply {
            set(2026, Calendar.MAY, 12, hour, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        // Default overnight 23:00 -> 07:00 WIB
        assertTrue(MarketSessionClock.isWithinQuietHoursWib(wibMs(23), 23, 7))
        assertTrue(MarketSessionClock.isWithinQuietHoursWib(wibMs(2), 23, 7))
        assertTrue(MarketSessionClock.isWithinQuietHoursWib(wibMs(6), 23, 7))
        assertFalse(MarketSessionClock.isWithinQuietHoursWib(wibMs(7), 23, 7))
        assertFalse(MarketSessionClock.isWithinQuietHoursWib(wibMs(14), 23, 7))
        assertFalse(MarketSessionClock.isWithinQuietHoursWib(wibMs(22), 23, 7))

        // Same-day window 00:00 -> 06:00 WIB
        assertTrue(MarketSessionClock.isWithinQuietHoursWib(wibMs(0), 0, 6))
        assertTrue(MarketSessionClock.isWithinQuietHoursWib(wibMs(5), 0, 6))
        assertFalse(MarketSessionClock.isWithinQuietHoursWib(wibMs(6), 0, 6))
    }

    @Test
    fun computeKeyPriceLevelsFindsPreviousDayAndAsianBounds() {
        val ny = TimeZone.getTimeZone("America/New_York")
        val day1Base = Calendar.getInstance(ny).apply {
            set(2026, Calendar.MAY, 11, 20, 0, 0) // NY Asian session
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val candles = mutableListOf<Candle>()
        // Day 1: 48 M15 bars across Asian & NY
        for (i in 0 until 48) {
            val ts = day1Base + i * 15L * 60_000L
            val hi = if (i == 10) 2680.0 else 2660.0
            val lo = if (i == 12) 2630.0 else 2645.0
            candles.add(Candle(ts, 2650.0, hi, lo, 2652.0, 100.0))
        }
        // Day 2: next trading day Asian session (starts 19:00 ET)
        val day2Base = day1Base + 24L * 3600_000L
        for (i in 0 until 16) {
            val ts = day2Base + i * 15L * 60_000L
            val hi = if (i == 3) 2672.5 else 2662.0
            val lo = if (i == 5) 2648.5 else 2655.0
            candles.add(Candle(ts, 2658.0, hi, lo, 2660.0, 120.0))
        }

        val levels = Indicators.computeKeyPriceLevels(candles)
        assertNotNull(levels)
        assertEquals(2680.0, levels!!.prevDayHigh ?: 0.0, 0.001)
        assertEquals(2630.0, levels.prevDayLow ?: 0.0, 0.001)
        assertEquals(2672.5, levels.asianHigh ?: 0.0, 0.001)
        assertEquals(2648.5, levels.asianLow ?: 0.0, 0.001)
    }

    @Test
    fun copyFormatterIncludesMt5OrderFields() {
        val sig = TradingSignal(
            idempotencyKey = "SIG-V41",
            timestampMs = 1_700_000_000_000L,
            expiresAtMs = 1_700_003_600_000L,
            playbook = PlaybookType.B_SWEEP,
            direction = SignalDirection.BUY,
            entryPrice = 2655.40,
            stopLoss = 2647.10,
            tp1Price = 2672.00,
            tp2Price = 2684.50,
            netRr = 1.92,
            grossRr = 2.00,
            suggestedLots = 0.04,
            riskPctUsed = 0.5,
            atrM15 = 4.2,
            spreadAtSignal = 0.25,
            sRawAtSignal = 0.7,
            sNormAtSignal = 0.35,
            regime = MarketRegime.RANGING,
            session = MarketSession.LONDON_KILLZONE,
            htfBias = "BULLISH",
            smtState = SmtDivergenceState.NONE,
            status = SignalStatus.ACTIVE,
            rationale = "Sweep reclaim"
        )
        val txt = SignalCopyFormatter.formatSignal(sig)
        assertTrue(txt.contains("XAUUSD BUY"))
        assertTrue(txt.contains("Entry : 2655.40"))
        assertTrue(txt.contains("SL    : 2647.10"))
        assertTrue(txt.contains("TP1   : 2672.00"))
        assertTrue(txt.contains("TP2   : 2684.50"))
        assertTrue(txt.contains("Lot   : 0.04"))

        val verdictTxt = SignalCopyFormatter.formatLevels(
            headline = "BELI KUAT",
            entry = 2655.4,
            stopLoss = 2647.1,
            tp1 = 2672.0,
            lots = 0.04,
            netRr = 1.92
        )
        assertTrue(verdictTxt.contains("BELI KUAT"))
        assertTrue(verdictTxt.contains("2655.40"))
    }
}
