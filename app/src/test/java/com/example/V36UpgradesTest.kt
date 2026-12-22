package com.example

import com.example.core.ApexDirection
import com.example.core.ApexQuantEngine
import com.example.core.BacktestEngine
import com.example.core.BasisCalibrator
import com.example.core.Candle
import com.example.core.DualEngineConfluence
import com.example.core.EngineSnapshot
import com.example.core.FeedSource
import com.example.core.LiveQuote
import com.example.core.MacroIntermarketEngine
import com.example.core.MacroSnapshot
import com.example.core.MarketGuards
import com.example.core.MarketRegime
import com.example.core.MarketSession
import com.example.core.PlaybookType
import com.example.core.PulseVolEngine
import com.example.core.SignalDirection
import com.example.core.SimpleActionVerdict
import com.example.core.SmtDivergenceState
import com.example.core.StratStructEngine
import com.example.core.StressTier
import com.example.core.SystemState
import com.example.core.TradingSignal
import com.example.core.ZfCoreEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class V36UpgradesTest {

    private fun buildTrendCandles(count: Int, startPrice: Double, step: Double): List<Candle> {
        var price = startPrice
        val out = ArrayList<Candle>(count)
        for (i in 0 until count) {
            val open = price
            val wave = if (i % 6 == 3) -step * 0.6 else 0.0
            val close = price + step + wave
            val high = maxOf(open, close) + 0.7
            val low = minOf(open, close) - 0.35
            out.add(Candle(i * 900_000L, open, high, low, close, volume = 150.0 + i))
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
            out.add(Candle(i * 900_000L, open, high, low, close, volume = 120.0 + (i % 20) * 5.0))
            price = close
        }
        return out
    }

    @Test
    fun macroEngine_detectsBullishAndBearishWithZeroGoldCandles() {
        val quote = LiveQuote(
            bid = 2950.0,
            ask = 2950.25,
            mid = 2950.125,
            spreadPrice = 0.25,
            quoteTimestampMs = 1_000L,
            receivedAtMs = 1_000L,
            source = FeedSource.SWISSQUOTE_BBO
        )
        val fallingDxy = List(8) { i ->
            Candle(i * 900_000L, 104.5 - i * 0.08, 104.55 - i * 0.08, 104.38 - i * 0.08, 104.42 - i * 0.08, 10.0)
        }
        val bullMacro = MacroSnapshot(
            dxyPrice = 103.85,
            dxyChangePct = -0.45,
            us10yYield = 4.18,
            us10yChangePct = -1.10,
            xagPrice = 33.40,
            xagChangePct = 0.85,
            dxyCandles = fallingDxy,
            smtDivergence = SmtDivergenceState.BULLISH_SMT
        )
        val bullSignal = MacroIntermarketEngine.evaluate(
            nowMs = 120_000L,
            macro = bullMacro,
            quote = quote,
            atrM5 = 2.5,
            session = MarketSession.LDN_NY_OVERLAP
        )
        assertEquals(ApexDirection.BUY, bullSignal.direction)
        assertTrue(bullSignal.isActionable)
        assertTrue(bullSignal.convictionPct >= MacroIntermarketEngine.ACTIONABLE_CONVICTION_THRESHOLD)

        val risingDxy = List(8) { i ->
            Candle(i * 900_000L, 103.5 + i * 0.08, 103.6 + i * 0.08, 103.48 + i * 0.08, 103.58 + i * 0.08, 10.0)
        }
        val bearMacro = MacroSnapshot(
            dxyPrice = 104.90,
            dxyChangePct = 0.55,
            us10yYield = 4.52,
            us10yChangePct = 1.25,
            xagPrice = 31.80,
            xagChangePct = -0.95,
            dxyCandles = risingDxy,
            smtDivergence = SmtDivergenceState.BEARISH_SMT
        )
        val bearSignal = MacroIntermarketEngine.evaluate(
            nowMs = 180_000L,
            macro = bearMacro,
            quote = quote,
            atrM5 = 2.5,
            session = MarketSession.LDN_NY_OVERLAP
        )
        assertEquals(ApexDirection.SELL, bearSignal.direction)
        assertTrue(bearSignal.isActionable)
    }

    @Test
    fun pentaConfluence_fiveOfFiveWeighted100AndSimpleVerdictPentaBuy() {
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
        val apex = ApexQuantEngine.evaluate(1_000L, bullQuote, bullM15, bullH1)!!
        val strat = StratStructEngine.evaluate(1_000L, bullQuote, bullM15, bullH1)!!
        val pulse = PulseVolEngine.evaluate(1_000L, bullQuote, bullM15, bullH1)!!
        val macro = MacroIntermarketEngine.evaluate(
            nowMs = 1_000L,
            macro = MacroSnapshot(
                dxyPrice = 103.5,
                dxyChangePct = -0.5,
                us10yYield = 4.10,
                us10yChangePct = -1.2,
                xagPrice = 33.8,
                xagChangePct = 1.1,
                smtDivergence = SmtDivergenceState.BULLISH_SMT
            ),
            quote = bullQuote,
            atrM5 = 2.4,
            session = MarketSession.LDN_NY_OVERLAP
        )
        val zfBuy = TradingSignal(
            idempotencyKey = "ZF-PENTA-1",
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
            smtState = SmtDivergenceState.BULLISH_SMT
        )

        val penta = DualEngineConfluence.compare(
            mainSignal = zfBuy,
            mainHtfBias = "BULLISH",
            companion = apex,
            thirdEngine = strat,
            fourthEngine = pulse,
            fifthEngine = macro,
            regime = MarketRegime.TRENDING
        )
        assertTrue(penta.isPentaConfluence)
        assertEquals(5, penta.agreementCount)
        assertEquals(5, penta.totalEngines)
        assertEquals(100, penta.weightedConfidencePct)

        val verdict = BasisCalibrator.buildSimpleVerdict(
            EngineSnapshot(
                activeSignal = zfBuy,
                apexSignal = apex,
                stratSignal = strat,
                pulseSignal = pulse,
                macroSignal = macro,
                confluence = penta
            )
        )
        assertEquals(SimpleActionVerdict.PENTA_BUY, verdict.verdict)
    }

    @Test
    fun marketGuards_blocksNewsRolloverSpreadAndBlowoffSpikes() {
        val newsBlock = MarketGuards.evaluateGlobalAlertSafety(
            session = MarketSession.LDN_NY_OVERLAP,
            minutesToHighImpactNews = 5.0,
            spreadPrice = 0.25,
            atrM5 = 2.5,
            systemState = SystemState.ACTIVE,
            stressTier = StressTier.NORMAL
        )
        assertFalse(newsBlock.isSafeForConfluenceAlert)
        assertNotNull(newsBlock.blockingReason)

        val rolloverBlock = MarketGuards.evaluateGlobalAlertSafety(
            session = MarketSession.ROLLOVER_BLACKOUT,
            minutesToHighImpactNews = null,
            spreadPrice = 0.25,
            atrM5 = 2.5,
            systemState = SystemState.ACTIVE,
            stressTier = StressTier.NORMAL
        )
        assertFalse(rolloverBlock.isSafeForConfluenceAlert)

        val wideSpreadBlock = MarketGuards.evaluateGlobalAlertSafety(
            session = MarketSession.LDN_NY_OVERLAP,
            minutesToHighImpactNews = 60.0,
            spreadPrice = 0.70,
            atrM5 = 2.5,
            systemState = SystemState.ACTIVE,
            stressTier = StressTier.NORMAL
        )
        assertFalse(wideSpreadBlock.isSafeForConfluenceAlert)

        val clean = MarketGuards.evaluateGlobalAlertSafety(
            session = MarketSession.LDN_NY_OVERLAP,
            minutesToHighImpactNews = 90.0,
            spreadPrice = 0.25,
            atrM5 = 2.5,
            systemState = SystemState.ACTIVE,
            stressTier = StressTier.NORMAL
        )
        assertTrue(clean.isSafeForConfluenceAlert)

        val base = buildTrendCandles(25, 2900.0, 0.5).toMutableList()
        val lastClose = base.last().close
        // Blow-off candle: range 10.0 (> 2.4 * 3.0), body 8.0 (> 1.8 * 3.0)
        base.add(Candle(base.size * 900_000L, lastClose, lastClose + 9.0, lastClose - 1.0, lastClose + 8.0, 400.0))
        val blowoff = MarketGuards.checkOverextension(base, lastClose + 8.0, ApexDirection.BUY, atr = 3.0)
        assertTrue(blowoff.isOverextended)

        // Rejection wick candle: upper wick = 4.0 / 5.0 = 80% (> 58%)
        val wickList = buildTrendCandles(25, 2900.0, 0.5).toMutableList()
        val wc = wickList.last().close
        wickList.add(Candle(wickList.size * 900_000L, wc, wc + 4.8, wc - 0.2, wc + 0.8, 250.0))
        val wick = MarketGuards.checkOverextension(wickList, wc + 0.8, ApexDirection.BUY, atr = 3.0)
        assertTrue(wick.isOverextended)
    }

    @Test
    fun backtestEngine_runsConservativeReportWithFiniteMetrics() {
        val m15 = buildMixedMarketCandles(120, 2900.0)
        val h1 = buildMixedMarketCandles(35, 2895.0)
        val report = BacktestEngine.run(
            candlesM15 = m15,
            candlesH1 = h1,
            spreadUsd = 0.25,
            slippageUsd = 0.20,
            commissionPerOzUsd = 0.07
        )
        assertTrue(report.barsTested > 50)
        assertEquals(4, report.rows.size)
        report.rows.forEach { row ->
            assertFalse(row.winRatePct.isNaN())
            assertFalse(row.profitFactor.isNaN())
            assertFalse(row.totalNetR.isNaN())
            assertTrue(row.maxDrawdownR >= 0.0)
        }
    }

    @Test
    fun zfCore_computeSRawValue_isFiniteAndMonotonic() {
        val low = ZfCoreEngine.computeSRawValue(zDrift = 0.5, vRatio = 1.0)
        val high = ZfCoreEngine.computeSRawValue(zDrift = 2.5, vRatio = 1.8)
        assertFalse(low.isNaN())
        assertFalse(high.isInfinite())
        assertTrue(high > low)
    }

    @Test
    fun v37Audit_macroIdempotencyStaleGuardPulseStabilityAndLiveJumpBlock() {
        val quote = LiveQuote(
            bid = 2950.0,
            ask = 2950.25,
            mid = 2950.125,
            spreadPrice = 0.25,
            quoteTimestampMs = 1_000L,
            receivedAtMs = 1_000L,
            source = FeedSource.SWISSQUOTE_BBO
        )
        val freshMacro = MacroSnapshot(
            dxyPrice = 103.5,
            dxyChangePct = -0.5,
            us10yYield = 4.10,
            us10yChangePct = -1.1,
            xagPrice = 33.8,
            xagChangePct = 0.9,
            smtDivergence = SmtDivergenceState.BULLISH_SMT,
            updatedAtMs = 900_000L
        )
        // Same M15 bucket (2 minutes apart) must produce identical idempotency key (no 60s alert spam)
        val m1 = MacroIntermarketEngine.evaluate(900_000L + 60_000L, freshMacro, quote, 2.5, MarketSession.LDN_NY_OVERLAP)
        val m2 = MacroIntermarketEngine.evaluate(900_000L + 180_000L, freshMacro, quote, 2.5, MarketSession.LDN_NY_OVERLAP)
        assertEquals(m1.idempotencyKey, m2.idempotencyKey)
        assertTrue(m1.isActionable)

        // Stale macro (>20 min old) must NOT remain actionable
        val staleMacro = MacroIntermarketEngine.evaluate(900_000L + 25L * 60_000L, freshMacro, quote, 2.5, MarketSession.LDN_NY_OVERLAP)
        assertFalse(staleMacro.isActionable)

        // PulseVolEngine idempotency key must stay identical across slight live price shifts within same bar
        val bullM15 = buildTrendCandles(45, 2900.0, 1.4)
        val bullH1 = buildTrendCandles(28, 2880.0, 2.4)
        val p1 = PulseVolEngine.evaluate(1_000L, quote.copy(bid = bullM15.last().close, ask = bullM15.last().close + 0.25, mid = bullM15.last().close + 0.125), bullM15, bullH1)!!
        val p2 = PulseVolEngine.evaluate(5_000L, quote.copy(bid = bullM15.last().close + 0.6, ask = bullM15.last().close + 0.85, mid = bullM15.last().close + 0.725), bullM15, bullH1)!!
        assertEquals(p1.idempotencyKey, p2.idempotencyKey)

        // Live intra-bar jump > 1.8x ATR from closed M15 close must be blocked by MarketGuards
        val calmBase = buildTrendCandles(25, 2900.0, 0.4)
        val jumpedLive = MarketGuards.checkOverextension(calmBase, calmBase.last().close + 6.5, ApexDirection.BUY, atr = 3.0)
        assertTrue(jumpedLive.isOverextended)
    }
}
