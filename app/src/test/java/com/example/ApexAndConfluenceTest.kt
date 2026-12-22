package com.example

import com.example.core.ApexDirection
import com.example.core.ApexQuantEngine
import com.example.core.Candle
import com.example.core.ConfluenceStatus
import com.example.core.DualEngineConfluence
import com.example.core.LiveQuote
import com.example.core.FeedSource
import com.example.core.MarketRegime
import com.example.core.MarketSession
import com.example.core.PlaybookType
import com.example.core.SignalDirection
import com.example.core.SmtDivergenceState
import com.example.core.TradingSignal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApexAndConfluenceTest {

    private fun buildTrendCandles(count: Int, startPrice: Double, step: Double): List<Candle> {
        var price = startPrice
        val out = ArrayList<Candle>(count)
        for (i in 0 until count) {
            val open = price
            val close = price + step
            val high = maxOf(open, close) + 0.6
            val low = minOf(open, close) - 0.3
            out.add(Candle(i * 900_000L, open, high, low, close, volume = 150.0 + i))
            price = close
        }
        return out
    }

    @Test
    fun apexEngine_detectsStrongBullishTrendIndependently() {
        val m15 = buildTrendCandles(40, 2900.0, 1.2)
        val h1 = buildTrendCandles(30, 2880.0, 2.0)
        val quote = LiveQuote(
            bid = m15.last().close,
            ask = m15.last().close + 0.25,
            quoteTimestampMs = m15.last().timestampMs,
            receivedAtMs = m15.last().timestampMs,
            source = FeedSource.SWISSQUOTE_BBO
        )
        val sig = ApexQuantEngine.evaluate(System.currentTimeMillis(), quote, m15, h1)
        assertNotNull(sig)
        assertEquals(ApexDirection.BUY, sig!!.direction)
        assertTrue(sig.isActionable)
        assertTrue(sig.convictionPct >= 68)
        assertTrue(sig.tp1Price > sig.entryPrice)
        assertTrue(sig.stopLoss < sig.entryPrice)
    }

    @Test
    fun dualConfluence_triggersAlignedBuyAndDetectsConflict() {
        val m15 = buildTrendCandles(40, 2900.0, 1.2)
        val h1 = buildTrendCandles(30, 2880.0, 2.0)
        val apexBuy = ApexQuantEngine.evaluate(1000L, null, m15, h1)!!

        val zfBuy = TradingSignal(
            idempotencyKey = "ZF-A-test1",
            timestampMs = 1000L,
            expiresAtMs = 500_000L,
            playbook = PlaybookType.A_TREND,
            direction = SignalDirection.BUY,
            entryPrice = 2948.0,
            stopLoss = 2942.0,
            tp1Price = 2958.0,
            tp2Price = 2965.0,
            netRr = 1.6,
            grossRr = 1.67,
            suggestedLots = 0.05,
            riskPctUsed = 0.5,
            atrM15 = 3.0,
            spreadAtSignal = 0.25,
            sRawAtSignal = 0.8,
            sNormAtSignal = 0.4,
            regime = MarketRegime.TRENDING,
            session = MarketSession.LDN_NY_OVERLAP,
            htfBias = "BULLISH",
            smtState = SmtDivergenceState.NONE
        )
        val aligned = DualEngineConfluence.compare(zfBuy, "BULLISH", apexBuy)
        assertEquals(ConfluenceStatus.CONFLUENCE_BUY, aligned.status)
        assertTrue(aligned.isStrongConfluence)
        assertNotNull(aligned.pairIdempotencyKey)

        val zfSell = zfBuy.copy(idempotencyKey = "ZF-B-test2", direction = SignalDirection.SELL)
        val conflict = DualEngineConfluence.compare(zfSell, "BEARISH", apexBuy)
        assertEquals(ConfluenceStatus.CONFLICT, conflict.status)
    }
}
