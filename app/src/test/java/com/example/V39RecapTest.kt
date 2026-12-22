package com.example

import com.example.core.EngineSnapshot
import com.example.core.MarketRegime
import com.example.core.MarketSession
import com.example.core.PlaybookType
import com.example.core.RecapPeriod
import com.example.core.SignalDirection
import com.example.core.SignalRecapCalculator
import com.example.core.SignalStatus
import com.example.core.SmtDivergenceState
import com.example.core.TradingSignal
import com.example.data.ai.PlaceholderAiCompanionRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class V39RecapTest {

    private fun makeSignal(
        key: String,
        tsMs: Long,
        playbook: PlaybookType,
        direction: SignalDirection,
        status: SignalStatus,
        netRr: Double = 1.8,
        realizedR: Double? = null
    ) = TradingSignal(
        idempotencyKey = key,
        timestampMs = tsMs,
        expiresAtMs = tsMs + 3_600_000L,
        playbook = playbook,
        direction = direction,
        entryPrice = 2900.0,
        stopLoss = if (direction == SignalDirection.BUY) 2895.0 else 2905.0,
        tp1Price = if (direction == SignalDirection.BUY) 2909.0 else 2891.0,
        tp2Price = if (direction == SignalDirection.BUY) 2914.0 else 2886.0,
        netRr = netRr,
        grossRr = netRr + 0.1,
        suggestedLots = 0.05,
        riskPctUsed = 0.5,
        atrM15 = 3.0,
        spreadAtSignal = 0.25,
        sRawAtSignal = 0.7,
        sNormAtSignal = 0.35,
        regime = MarketRegime.TRENDING,
        session = MarketSession.LDN_NY_OVERLAP,
        htfBias = "BULLISH",
        smtState = SmtDivergenceState.NONE,
        status = status,
        realizedR = realizedR
    )

    @Test
    fun recapCalculator_computesAccurateMetricsAndPeriodFilters() {
        val now = 1_766_400_000_000L
        val dayMs = 24L * 60L * 60L * 1000L
        val signals = listOf(
            makeSignal("S1", now - 2L * 3_600_000L, PlaybookType.A_TREND, SignalDirection.BUY, SignalStatus.WIN, realizedR = 2.0),
            makeSignal("S2", now - 1L * 3_600_000L, PlaybookType.B_SWEEP, SignalDirection.SELL, SignalStatus.LOSS, realizedR = -1.0),
            makeSignal("S3", now - 3L * dayMs, PlaybookType.A_TREND, SignalDirection.BUY, SignalStatus.WIN, realizedR = 1.5),
            makeSignal("S4", now - 12L * dayMs, PlaybookType.C_MEAN_REV, SignalDirection.SELL, SignalStatus.BREAKEVEN, realizedR = 0.0),
            makeSignal("S5", now - 15L * dayMs, PlaybookType.D_BREAKOUT, SignalDirection.BUY, SignalStatus.TIME_STOP, realizedR = -0.2),
            makeSignal("S6", now - 1_000L, PlaybookType.A_TREND, SignalDirection.BUY, SignalStatus.ACTIVE)
        )

        val all = SignalRecapCalculator.compute(signals, RecapPeriod.ALL, now)
        assertEquals(6, all.totalSignals)
        assertEquals(1, all.activeCount)
        assertEquals(5, all.closedCount)
        assertEquals(2, all.wins)
        assertEquals(1, all.losses)
        assertEquals(1, all.breakevens)
        assertEquals(1, all.timeStops)
        assertEquals(2.3, all.totalNetR, 1e-6)
        assertEquals(200.0 / 3.0, all.winRatePct, 1e-4)
        assertEquals(3.5 / 1.2, all.profitFactor, 1e-4)
        assertEquals(2.3 / 5.0, all.expectancyR, 1e-4)
        assertEquals(1.0, all.maxDrawdownR, 1e-6)
        assertEquals(3, all.buyClosed)
        assertEquals(3.3, all.buyNetR, 1e-6)
        assertEquals(2, all.sellClosed)
        assertEquals(-1.0, all.sellNetR, 1e-6)
        assertEquals(6, all.equityCurveR.size)
        val pbA = all.playbookRows.first { it.playbook == PlaybookType.A_TREND }
        assertEquals(2, pbA.wins)
        assertEquals(3.5, pbA.netR, 1e-6)

        val d7 = SignalRecapCalculator.compute(signals, RecapPeriod.DAYS_7, now)
        assertEquals(3, d7.closedCount)
        assertEquals(2.5, d7.totalNetR, 1e-6)
    }

    @Test
    fun recapCalculator_handlesEmptyListGracefully() {
        val empty = SignalRecapCalculator.compute(emptyList(), RecapPeriod.DAYS_30, 1_766_400_000_000L)
        assertEquals(0, empty.closedCount)
        assertEquals(0.0, empty.winRatePct, 1e-6)
        assertEquals(0.0, empty.profitFactor, 1e-6)
        assertEquals(0.0, empty.totalNetR, 1e-6)
        assertEquals(1, empty.equityCurveR.size)
    }

    @Test
    fun placeholderAiCompanion_isDisconnectedAndClearlyLabeled() = runTest {
        val repo = PlaceholderAiCompanionRepository()
        assertFalse(repo.isConnected)
        val empty = SignalRecapCalculator.compute(emptyList(), RecapPeriod.DAYS_30, 1_766_400_000_000L)
        val review = repo.reviewPerformance(empty)
        assertTrue(review.isPlaceholder)
        assertTrue(review.title.contains("CONTOH"))
        assertTrue(review.notice.contains("Firebase"))
        val macro = repo.summarizeMacroRisk(EngineSnapshot())
        assertTrue(macro.isPlaceholder)
        assertTrue(macro.title.contains("CONTOH"))
    }
}
