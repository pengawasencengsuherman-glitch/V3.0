package com.example

import com.example.core.AdaptiveWeightTracker
import com.example.core.ApexQuantEngine
import com.example.core.BacktestEngine
import com.example.core.Candle
import com.example.core.DualEngineConfluence
import com.example.core.FeedSource
import com.example.core.LiveQuote
import com.example.core.MarketRegime
import com.example.core.MarketSession
import com.example.core.PlaybookType
import com.example.core.PulseVolEngine
import com.example.core.SignalDirection
import com.example.core.SmtDivergenceState
import com.example.core.StratStructEngine
import com.example.core.TradingSignal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class V38UpgradesTest {

    private fun buildTrendCandles(count: Int, startPrice: Double, step: Double): List<Candle> {
        var price = startPrice
        val out = ArrayList<Candle>(count)
        for (i in 0 until count) {
            val open = price
            val wave = if (i % 6 == 3) -step * 0.6 else 0.0
            val close = price + step + wave
            val high = maxOf(open, close) + 0.7
            val low = minOf(open, close) - 0.35
            out.add(Candle(1_700_000_000_000L + i * 900_000L, open, high, low, close, volume = 150.0 + i))
            price = close
        }
        return out
    }

    private fun buildMixedMarketCandles(count: Int, startPrice: Double): List<Candle> {
        var price = startPrice
        val out = ArrayList<Candle>(count)
        for (i in 0 until count) {
            val regimeDrift = if ((i / 25) % 2 == 0) 0.9 else -0.75
            val noise = sin(i * 0.65) * 1.1
            val open = price
            val close = price + regimeDrift + noise
            val high = maxOf(open, close) + 1.1
            val low = minOf(open, close) - 1.0
            out.add(Candle(1_700_000_000_000L + i * 900_000L, open, high, low, close, volume = 120.0 + (i % 20) * 5.0))
            price = close
        }
        return out
    }

    @Test
    fun adaptiveWeights_neutralBefore3Trades_thenAdjustsAndSerializes() {
        var stats = AdaptiveWeightTracker.emptyMap()

        // 2 decisive wins -> still neutral 1.00
        repeat(2) {
            stats = AdaptiveWeightTracker.recordOutcome(stats, setOf("APEX"), realizedR = 1.5)
        }
        assertEquals(1.0, AdaptiveWeightTracker.multipliers(stats)["APEX"]!!, 1e-6)

        // Add more wins for APEX and losses for PULSE
        repeat(6) {
            stats = AdaptiveWeightTracker.recordOutcome(stats, setOf("APEX"), realizedR = 1.6)
            stats = AdaptiveWeightTracker.recordOutcome(stats, setOf("PULSE"), realizedR = -1.0)
        }
        val mults = AdaptiveWeightTracker.multipliers(stats)
        assertTrue("Winning engine should be boosted > 1.0", mults["APEX"]!! > 1.0)
        assertTrue("Losing engine should be lowered < 1.0", mults["PULSE"]!! < 1.0)
        assertTrue("Multiplier bounded <= 1.45", mults["APEX"]!! <= 1.45)
        assertTrue("Multiplier bounded >= 0.55", mults["PULSE"]!! >= 0.55)

        // Round-trip JSON serialization
        val json = AdaptiveWeightTracker.serialize(stats)
        val restored = AdaptiveWeightTracker.deserialize(json)
        assertEquals(stats["APEX"]!!.wins, restored["APEX"]!!.wins)
        assertEquals(stats["PULSE"]!!.losses, restored["PULSE"]!!.losses)
        assertEquals(stats["APEX"]!!.netR, restored["APEX"]!!.netR, 1e-6)
        assertTrue(AdaptiveWeightTracker.formatSummary(restored).contains("APX"))
    }

    @Test
    fun backtestEngine_reportsWalkForwardBeAndWibHours() {
        val m15 = buildMixedMarketCandles(160, 2900.0)
        val h1 = buildMixedMarketCandles(45, 2895.0)
        val report = BacktestEngine.run(
            candlesM15 = m15,
            candlesH1 = h1,
            spreadUsd = 0.35,
            slippageUsd = 0.20,
            commissionPerOzUsd = 0.07
        )
        assertTrue(report.walkForwardSummary.contains("IS"))
        assertTrue(report.walkForwardSummary.contains("OOS"))
        assertTrue(report.bestHoursWib.isNotBlank())
        assertTrue(report.worstHoursWib.isNotBlank())
        report.rows.forEach { row ->
            assertFalse(row.beProtectedNetR.isNaN())
            assertFalse(row.beProtectedNetR.isInfinite())
        }
    }

    @Test
    fun dualEngineConfluence_appliesAdaptiveMultipliers() {
        val bullM15 = buildTrendCandles(45, 2900.0, 1.4)
        val bullH1 = buildTrendCandles(28, 2880.0, 2.4)
        val bullQuote = LiveQuote(
            bid = bullM15.last().close,
            ask = bullM15.last().close + 0.25,
            mid = bullM15.last().close + 0.125,
            spreadPrice = 0.25,
            quoteTimestampMs = bullM15.last().timestampMs,
            receivedAtMs = bullM15.last().timestampMs,
            source = FeedSource.SWISSQUOTE_BBO
        )
        val apex = ApexQuantEngine.evaluate(1_000L, bullQuote, bullM15, bullH1)
        val strat = StratStructEngine.evaluate(1_000L, bullQuote, bullM15, bullH1)
        val pulse = PulseVolEngine.evaluate(1_000L, bullQuote, bullM15, bullH1)
        val zfBuy = TradingSignal(
            idempotencyKey = "ZF-ADAPT-1",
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

        val lowWeight = DualEngineConfluence.compare(
            mainSignal = zfBuy,
            mainHtfBias = "BULLISH",
            companion = apex,
            thirdEngine = strat,
            fourthEngine = pulse,
            fifthEngine = null,
            regime = MarketRegime.TRENDING,
            adaptiveMultipliers = mapOf("ZF" to 0.55, "APEX" to 1.45, "STRAT" to 1.45, "PULSE" to 1.45)
        )
        val highZfWeight = DualEngineConfluence.compare(
            mainSignal = zfBuy,
            mainHtfBias = "BULLISH",
            companion = null,
            thirdEngine = strat,
            fourthEngine = pulse,
            fifthEngine = null,
            regime = MarketRegime.TRENDING,
            adaptiveMultipliers = mapOf("ZF" to 1.45, "APEX" to 0.55, "STRAT" to 1.45, "PULSE" to 1.45)
        )
        val lowZfWeight = DualEngineConfluence.compare(
            mainSignal = zfBuy,
            mainHtfBias = "BULLISH",
            companion = null,
            thirdEngine = strat,
            fourthEngine = pulse,
            fifthEngine = null,
            regime = MarketRegime.TRENDING,
            adaptiveMultipliers = mapOf("ZF" to 0.55, "APEX" to 1.45, "STRAT" to 0.55, "PULSE" to 0.55)
        )
        assertTrue(lowWeight.weightedConfidencePct > 0)
        assertTrue(
            "Boosting active engines should increase weightedConfidencePct (${highZfWeight.weightedConfidencePct} vs ${lowZfWeight.weightedConfidencePct})",
            highZfWeight.weightedConfidencePct > lowZfWeight.weightedConfidencePct
        )
    }
}
