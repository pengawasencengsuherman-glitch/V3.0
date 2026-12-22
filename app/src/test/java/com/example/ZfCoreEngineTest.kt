package com.example

import com.example.core.MarketRegime
import com.example.core.MarketSession
import com.example.core.MarketSessionClock
import com.example.core.StressTier
import com.example.core.ZfCoreEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class ZfCoreEngineTest {

    @Test
    fun safeLotSize_floorsNeverRoundsUp() {
        // Small $100 equity, 1% risk = $1 budget; $5 SL on 100oz = $527 cost/lot -> 0.0018 lots -> MUST skip!
        val skipped = ZfCoreEngine.calculateSafeLotSize(
            equityUsd = 100.0,
            riskPct = 1.0,
            entry = 2900.0,
            stopLoss = 2895.0,
            slippageBufferUsd = 0.20,
            contractSizeOz = 100.0,
            commissionRtPerLot = 7.0,
            lotStep = 0.01,
            minLot = 0.01
        )
        assertTrue(skipped.isSkippedBelowMinLot)
        assertEquals(0.0, skipped.safeLots, 0.0001)

        // Larger $5000 equity, 1% risk = $50 budget; $5 SL + $0.20 slip = $520 + $7 = $527/lot -> 0.0948 -> floor 0.09
        val valid = ZfCoreEngine.calculateSafeLotSize(
            equityUsd = 5000.0,
            riskPct = 1.0,
            entry = 2900.0,
            stopLoss = 2895.0,
            slippageBufferUsd = 0.20,
            contractSizeOz = 100.0,
            commissionRtPerLot = 7.0,
            lotStep = 0.01,
            minLot = 0.01
        )
        assertFalse(valid.isSkippedBelowMinLot)
        assertEquals(0.09, valid.safeLots, 0.0001)
    }

    @Test
    fun safeLotSize_respectsCorrelationCap150Pct() {
        val res = ZfCoreEngine.calculateSafeLotSize(
            equityUsd = 10000.0,
            riskPct = 1.0,
            entry = 2900.0,
            stopLoss = 2895.0,
            openCorrelatedRiskPct = 1.25
        )
        assertEquals(0.25, res.effectiveRiskPct, 0.0001)
    }

    @Test
    fun regimeMatrix2x2_noDeadZones() {
        assertEquals(MarketRegime.TRENDING, ZfCoreEngine.classifyRegime2x2(adx14 = 30.0, er14 = 0.45))
        assertEquals(MarketRegime.RANGING, ZfCoreEngine.classifyRegime2x2(adx14 = 15.0, er14 = 0.18))
        assertEquals(MarketRegime.CHOPPY, ZfCoreEngine.classifyRegime2x2(adx14 = 30.0, er14 = 0.18))
        assertEquals(MarketRegime.EARLY_EXPANSION, ZfCoreEngine.classifyRegime2x2(adx14 = 16.0, er14 = 0.45))
        assertEquals(MarketRegime.TRANSITION, ZfCoreEngine.classifyRegime2x2(adx14 = 22.0, er14 = 0.30))
    }

    @Test
    fun stressMetrics_unclampedPercentileAndInverseSizing() {
        val history = (1..100).map { it * 0.05 } // 0.05 .. 5.00
        val spike = ZfCoreEngine.computeStressMetrics(
            pMarket = 2920.0,
            pAnchor = 2900.0,
            atrSetup = 2.0, // zDrift = 10
            vTick = 300.0,
            vMedianSameHour = 100.0, // vRatio = 3
            sRawHistory = history,
            recentSRawSeries = listOf(1.0, 2.0, 30.0)
        )
        assertEquals(30.0, spike.sRaw, 0.001) // Unclamped!
        assertTrue(spike.sNorm in 0.9..0.9999)
        assertEquals(StressTier.FRACTURE, spike.tier)
        assertEquals(0.0, spike.tier.riskCapPct, 0.0001)
    }

    @Test
    fun nyRolloverBlackout_isDstAware() {
        val ny = TimeZone.getTimeZone("America/New_York")

        // Summer EDT Wednesday 17:10 ET -> Rollover Blackout
        val summerCal = Calendar.getInstance(ny).apply {
            set(2026, Calendar.JULY, 15, 17, 10, 0)
        }
        assertEquals(MarketSession.ROLLOVER_BLACKOUT, MarketSessionClock.currentSession(summerCal.timeInMillis))
        assertTrue(MarketSessionClock.isNyRolloverBlackout(summerCal.timeInMillis))

        // Winter EST Wednesday 17:10 ET -> Rollover Blackout
        val winterCal = Calendar.getInstance(ny).apply {
            set(2026, Calendar.JANUARY, 14, 17, 10, 0)
        }
        assertEquals(MarketSession.ROLLOVER_BLACKOUT, MarketSessionClock.currentSession(winterCal.timeInMillis))

        // Saturday -> Weekend Standby
        val satCal = Calendar.getInstance(ny).apply {
            set(2026, Calendar.JANUARY, 17, 12, 0, 0)
        }
        assertEquals(MarketSession.WEEKEND_STANDBY, MarketSessionClock.currentSession(satCal.timeInMillis))
    }

    @Test
    fun resonanceMismatch_triggersAtNegative2Z() {
        val res = ZfCoreEngine.computeResonanceMismatch(
            oosWinRatePct = 55.0,
            liveWinRatePct = 30.0,
            liveTrades = 25
        )
        assertTrue(res.zScore <= -2.0)
        assertTrue(res.isAlertTriggered)
    }

    @Test
    fun monteCarlo_returns1000IterationsAndValidStats() {
        val mc = ZfCoreEngine.runMonteCarloSimulation(
            winRatePct = 55.0,
            avgRewardR = 1.7,
            riskPerTradePct = 1.0,
            costDragR = 0.06,
            tradesPerRun = 80,
            iterations = 1000
        )
        assertEquals(1000, mc.iterations)
        assertTrue(mc.profitFactor2xCost > 1.0)
        assertTrue(mc.sampleCurves.isNotEmpty())
    }
}
