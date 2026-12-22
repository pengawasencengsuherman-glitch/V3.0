package com.example

import com.example.core.ApexDirection
import com.example.core.ApexQuantEngine
import com.example.core.BasisCalibrator
import com.example.core.Candle
import com.example.core.ConfluenceStatus
import com.example.core.DualEngineConfluence
import com.example.core.EngineSnapshot
import com.example.core.FeedSource
import com.example.core.LiveQuote
import com.example.core.MarketRegime
import com.example.core.MarketSession
import com.example.core.PlaybookType
import com.example.core.SignalDirection
import com.example.core.SimpleActionVerdict
import com.example.core.SmtDivergenceState
import com.example.core.StratStructEngine
import com.example.core.TradingSignal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StratStructEngineTest {

    private fun buildTrendCandles(count: Int, startPrice: Double, step: Double): List<Candle> {
        var price = startPrice
        val out = ArrayList<Candle>(count)
        for (i in 0 until count) {
            val open = price
            val close = price + step
            val wave = if (i % 6 == 3) -step * 0.6 else 0.0
            val adjClose = close + wave
            val high = maxOf(open, adjClose) + 0.7
            val low = minOf(open, adjClose) - 0.35
            out.add(Candle(i * 900_000L, open, high, low, adjClose, volume = 140.0 + i))
            price = adjClose
        }
        return out
    }

    @Test
    fun stratEngine_detectsBullishAndBearishIndependently() {
        val bullM15 = buildTrendCandles(45, 2900.0, 1.3)
        val bullH1 = buildTrendCandles(28, 2880.0, 2.2)
        val bullQuote = LiveQuote(
            bid = bullM15.last().close,
            ask = bullM15.last().close + 0.25,
            quoteTimestampMs = bullM15.last().timestampMs,
            receivedAtMs = bullM15.last().timestampMs,
            source = FeedSource.SWISSQUOTE_BBO
        )
        val bull = StratStructEngine.evaluate(1_000L, bullQuote, bullM15, bullH1)
        assertNotNull(bull)
        assertEquals(ApexDirection.BUY, bull!!.direction)
        assertTrue(bull.isActionable)
        assertTrue(bull.convictionPct >= StratStructEngine.ACTIONABLE_CONVICTION_THRESHOLD)

        val bearM15 = buildTrendCandles(45, 3000.0, -1.3)
        val bearH1 = buildTrendCandles(28, 3020.0, -2.2)
        val bearQuote = bullQuote.copy(
            bid = bearM15.last().close,
            ask = bearM15.last().close + 0.25,
            mid = bearM15.last().close + 0.125
        )
        val bear = StratStructEngine.evaluate(2_000L, bearQuote, bearM15, bearH1)
        assertNotNull(bear)
        assertEquals(ApexDirection.SELL, bear!!.direction)
        assertTrue(bear.isActionable)
    }

    @Test
    fun tripleConfluence_triggersThreeOfThreeAndDetectsConflict() {
        val m15 = buildTrendCandles(45, 2900.0, 1.3)
        val h1 = buildTrendCandles(28, 2880.0, 2.2)
        val apexBuy = ApexQuantEngine.evaluate(1_000L, null, m15, h1)!!
        val stratBuy = StratStructEngine.evaluate(1_000L, null, m15, h1)!!

        val zfBuy = TradingSignal(
            idempotencyKey = "ZF-A-3x",
            timestampMs = 1_000L,
            expiresAtMs = 500_000L,
            playbook = PlaybookType.A_TREND,
            direction = SignalDirection.BUY,
            entryPrice = 2955.0,
            stopLoss = 2948.0,
            tp1Price = 2967.0,
            tp2Price = 2975.0,
            netRr = 1.65,
            grossRr = 1.72,
            suggestedLots = 0.05,
            riskPctUsed = 0.5,
            atrM15 = 3.1,
            spreadAtSignal = 0.25,
            sRawAtSignal = 0.8,
            sNormAtSignal = 0.4,
            regime = MarketRegime.TRENDING,
            session = MarketSession.LDN_NY_OVERLAP,
            htfBias = "BULLISH",
            smtState = SmtDivergenceState.NONE
        )

        val triple = DualEngineConfluence.compare(zfBuy, "BULLISH", apexBuy, stratBuy)
        assertEquals(ConfluenceStatus.CONFLUENCE_BUY, triple.status)
        assertTrue(triple.isTripleConfluence)
        assertEquals(3, triple.agreementCount)

        val snap = EngineSnapshot(
            activeSignal = zfBuy,
            apexSignal = apexBuy,
            stratSignal = stratBuy,
            confluence = triple
        )
        assertEquals(SimpleActionVerdict.TRIPLE_BUY, BasisCalibrator.buildSimpleVerdict(snap).verdict)

        val zfSell = zfBuy.copy(idempotencyKey = "ZF-B-c", direction = SignalDirection.SELL)
        val conflict = DualEngineConfluence.compare(zfSell, "BEARISH", apexBuy, stratBuy)
        assertEquals(ConfluenceStatus.CONFLICT, conflict.status)
        assertFalse(conflict.isTripleConfluence)
    }

    @Test
    fun pulseEngine_detectsBullAndBearAndFourEngineQuadConfluence() {
        val bullM15 = buildTrendCandles(45, 2900.0, 1.4)
        val bullH1 = buildTrendCandles(28, 2880.0, 2.4)
        val bullQuote = LiveQuote(
            bid = bullM15.last().close,
            ask = bullM15.last().close + 0.25,
            quoteTimestampMs = bullM15.last().timestampMs,
            receivedAtMs = bullM15.last().timestampMs,
            source = FeedSource.SWISSQUOTE_BBO
        )
        val pulseBuy = com.example.core.PulseVolEngine.evaluate(1_000L, bullQuote, bullM15, bullH1)
        assertNotNull(pulseBuy)
        assertEquals(ApexDirection.BUY, pulseBuy!!.direction)
        assertTrue(pulseBuy.isActionable)

        val bearM15 = buildTrendCandles(45, 3000.0, -1.4)
        val bearH1 = buildTrendCandles(28, 3020.0, -2.4)
        val bearQuote = bullQuote.copy(
            bid = bearM15.last().close,
            ask = bearM15.last().close + 0.25,
            mid = bearM15.last().close + 0.125
        )
        val pulseSell = com.example.core.PulseVolEngine.evaluate(2_000L, bearQuote, bearM15, bearH1)
        assertNotNull(pulseSell)
        assertEquals(ApexDirection.SELL, pulseSell!!.direction)
        assertTrue(pulseSell.isActionable)

        val apexBuy = ApexQuantEngine.evaluate(1_000L, bullQuote, bullM15, bullH1)!!
        val stratBuy = StratStructEngine.evaluate(1_000L, bullQuote, bullM15, bullH1)!!
        val zfBuy = TradingSignal(
            idempotencyKey = "ZF-A-4x",
            timestampMs = 1_000L,
            expiresAtMs = 500_000L,
            playbook = PlaybookType.A_TREND,
            direction = SignalDirection.BUY,
            entryPrice = bullQuote.mid,
            stopLoss = bullQuote.mid - 5.0,
            tp1Price = bullQuote.mid + 9.0,
            tp2Price = bullQuote.mid + 14.0,
            netRr = 1.72,
            grossRr = 1.80,
            suggestedLots = 0.05,
            riskPctUsed = 0.5,
            atrM15 = 3.0,
            spreadAtSignal = 0.25,
            sRawAtSignal = 0.7,
            sNormAtSignal = 0.35,
            regime = MarketRegime.TRENDING,
            session = MarketSession.LDN_NY_OVERLAP,
            htfBias = "BULLISH",
            smtState = SmtDivergenceState.NONE
        )

        val quad = DualEngineConfluence.compare(zfBuy, "BULLISH", apexBuy, stratBuy, pulseBuy)
        assertTrue(quad.isQuadConfluence)
        assertEquals(4, quad.agreementCount)
        assertEquals(4, quad.totalEngines)
        assertEquals(SimpleActionVerdict.QUAD_BUY, BasisCalibrator.buildSimpleVerdict(
            EngineSnapshot(activeSignal = zfBuy, apexSignal = apexBuy, stratSignal = stratBuy, pulseSignal = pulseBuy, confluence = quad)
        ).verdict)

        // Companion-only 3/4 confluence when ZF has not fired yet must still trigger actionable verdict & notification key
        val compOnly = DualEngineConfluence.compare(null, "BULLISH", apexBuy, stratBuy, pulseBuy)
        assertEquals(ConfluenceStatus.CONFLUENCE_BUY, compOnly.status)
        assertTrue(compOnly.isStrongConfluence)
        assertTrue(compOnly.isTripleConfluence)
        assertNotNull(compOnly.pairIdempotencyKey)
        assertEquals(SimpleActionVerdict.TRIPLE_BUY, BasisCalibrator.buildSimpleVerdict(
            EngineSnapshot(activeSignal = null, apexSignal = apexBuy, stratSignal = stratBuy, pulseSignal = pulseBuy, confluence = compOnly)
        ).verdict)

        // Dynamic stale-tick gate tolerance on 5s polling must NOT falsely lock out at 6.5s
        val gate = com.example.core.ZfCoreEngine.evaluateExecutionGate(
            spreadPrice = 0.25,
            atrM5 = 2.5,
            medianSpreadSameHour = 0.25,
            session = MarketSession.LONDON_KILLZONE,
            minutesToHighImpactNews = null,
            staleTickSec = 6.5,
            ntpDriftMs = 20L,
            stress = com.example.core.StressMetrics(),
            isWarmup = false,
            pollingIntervalSec = 5
        )
        assertTrue("Gate should pass 6.5s tick age under 5s polling", gate.passed)
    }
}
