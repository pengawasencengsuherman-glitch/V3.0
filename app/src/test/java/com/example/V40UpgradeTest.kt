package com.example

import com.example.core.BackupPayload
import com.example.core.BackupSerializer
import com.example.core.Candle
import com.example.core.FeedSource
import com.example.core.LiveQuote
import com.example.core.MarketRegime
import com.example.core.MarketSession
import com.example.core.PlaybookType
import com.example.core.SignalAutoResolver
import com.example.core.SignalDirection
import com.example.core.SignalStatus
import com.example.core.SmtDivergenceState
import com.example.core.TradingSignal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class V40UpgradeTest {

    private fun sampleSignal(
        key: String = "SIG-001",
        dir: SignalDirection = SignalDirection.BUY,
        entry: Double = 2650.0,
        sl: Double = 2640.0,
        tp1: Double = 2670.0,
        netRr: Double = 1.9,
        ts: Long = 1_700_000_000_000L,
        status: SignalStatus = SignalStatus.ACTIVE
    ) = TradingSignal(
        idempotencyKey = key,
        timestampMs = ts,
        expiresAtMs = ts + 15 * 60_000L,
        playbook = PlaybookType.A_TREND,
        direction = dir,
        entryPrice = entry,
        stopLoss = sl,
        tp1Price = tp1,
        tp2Price = if (dir == SignalDirection.BUY) tp1 + 10.0 else tp1 - 10.0,
        netRr = netRr,
        grossRr = netRr + 0.1,
        suggestedLots = 0.05,
        riskPctUsed = 0.5,
        atrM15 = 5.0,
        spreadAtSignal = 0.25,
        sRawAtSignal = 0.8,
        sNormAtSignal = 0.4,
        regime = MarketRegime.TRENDING,
        session = MarketSession.LDN_NY_OVERLAP,
        htfBias = "BULLISH",
        smtState = SmtDivergenceState.NONE,
        status = status,
        rationale = "Test setup"
    )

    private fun quoteAt(bid: Double, ask: Double, ts: Long) = LiveQuote(
        bid = bid,
        ask = ask,
        mid = (bid + ask) / 2.0,
        spreadPrice = ask - bid,
        quoteTimestampMs = ts,
        receivedAtMs = ts,
        source = FeedSource.SWISSQUOTE_BBO
    )

    @Test
    fun autoResolverDetectsTp1WinFromLiveBid() {
        val sig = sampleSignal()
        val outcome = SignalAutoResolver.evaluateSignal(
            signal = sig,
            quote = quoteAt(bid = 2670.5, ask = 2670.8, ts = sig.timestampMs + 60_000L),
            candlesM15AfterSignal = emptyList(),
            nowMs = sig.timestampMs + 60_000L,
            alreadyMovedToBe = false
        )
        assertNotNull(outcome)
        assertEquals(SignalStatus.WIN, outcome?.newStatus)
        assertEquals(1.9, outcome?.realizedR ?: 0.0, 0.001)
    }

    @Test
    fun autoResolverArmsBeAtOneRAndClosesBreakeven() {
        val sig = sampleSignal()
        val beArm = SignalAutoResolver.evaluateSignal(
            signal = sig,
            quote = quoteAt(bid = 2660.2, ask = 2660.5, ts = sig.timestampMs + 60_000L),
            candlesM15AfterSignal = emptyList(),
            nowMs = sig.timestampMs + 60_000L,
            alreadyMovedToBe = false
        )
        assertNotNull(beArm)
        assertEquals("BE_ARMED", beArm?.reason)
        assertTrue(beArm?.crossedOneR == true)

        val beClose = SignalAutoResolver.evaluateSignal(
            signal = sig,
            quote = quoteAt(bid = 2649.8, ask = 2650.1, ts = sig.timestampMs + 120_000L),
            candlesM15AfterSignal = emptyList(),
            nowMs = sig.timestampMs + 120_000L,
            alreadyMovedToBe = true
        )
        assertNotNull(beClose)
        assertEquals(SignalStatus.BREAKEVEN, beClose?.newStatus)
        assertEquals(0.0, beClose?.realizedR ?: 99.0, 0.001)
    }

    @Test
    fun autoResolverUsesConservativeSlFirstOnSameCatchupBar() {
        val sig = sampleSignal()
        val wildBar = Candle(
            timestampMs = sig.timestampMs + 15 * 60_000L,
            open = 2650.0,
            high = 2675.0,
            low = 2635.0,
            close = 2660.0,
            volume = 100.0
        )
        val outcome = SignalAutoResolver.evaluateSignal(
            signal = sig,
            quote = null,
            candlesM15AfterSignal = listOf(wildBar),
            nowMs = sig.timestampMs + 20 * 60_000L,
            alreadyMovedToBe = false
        )
        assertNotNull(outcome)
        assertEquals(SignalStatus.LOSS, outcome?.newStatus)
        assertEquals(-1.0, outcome?.realizedR ?: 0.0, 0.001)
    }

    @Test
    fun autoResolverTriggersTimeStopAfterMaxBars() {
        val sig = sampleSignal()
        val afterTimeStop = sig.timestampMs + (sig.playbook.timeStopBars + 1) * 15L * 60_000L
        val outcome = SignalAutoResolver.evaluateSignal(
            signal = sig,
            quote = quoteAt(bid = 2654.0, ask = 2654.3, ts = afterTimeStop),
            candlesM15AfterSignal = emptyList(),
            nowMs = afterTimeStop,
            alreadyMovedToBe = false
        )
        assertNotNull(outcome)
        assertEquals(SignalStatus.TIME_STOP, outcome?.newStatus)
        assertEquals(0.4, outcome?.realizedR ?: 0.0, 0.01)
    }

    @Test
    fun backupSerializerRoundTripsPayload() {
        val original = BackupPayload(
            version = 1,
            exportedAtMs = 1_700_000_123_456L,
            signals = listOf(
                sampleSignal(key = "SIG-W", status = SignalStatus.WIN).copy(realizedR = 1.9),
                sampleSignal(key = "SIG-L", dir = SignalDirection.SELL, entry = 2660.0, sl = 2670.0, tp1 = 2640.0, status = SignalStatus.LOSS).copy(realizedR = -1.0)
            ),
            adaptiveWeightsJson = "{\"ZF_CORE\":1.15,\"APEX_Q\":0.92}",
            shadowWins = 7,
            shadowLosses = 4,
            shadowNetR = 4.65,
            equityUsd = 2500.0,
            baseRiskPct = 0.75,
            brokerSpreadOffsetUsd = 0.4,
            minConfluenceAlerts = 4
        )
        val json = BackupSerializer.encode(original)
        val decoded = BackupSerializer.decode(json)

        assertNotNull(decoded)
        assertEquals(2, decoded!!.signals.size)
        assertEquals("SIG-W", decoded.signals[0].idempotencyKey)
        assertEquals(SignalStatus.WIN, decoded.signals[0].status)
        assertEquals(1.9, decoded.signals[0].realizedR ?: 0.0, 0.001)
        assertEquals(SignalDirection.SELL, decoded.signals[1].direction)
        assertEquals(original.adaptiveWeightsJson, decoded.adaptiveWeightsJson)
        assertEquals(7, decoded.shadowWins)
        assertEquals(4, decoded.shadowLosses)
        assertEquals(4.65, decoded.shadowNetR, 0.001)
        assertEquals(2500.0, decoded.equityUsd, 0.001)
        assertEquals(0.75, decoded.baseRiskPct, 0.001)
        assertEquals(0.4, decoded.brokerSpreadOffsetUsd, 0.001)
        assertEquals(4, decoded.minConfluenceAlerts)

        assertNull(BackupSerializer.decode("{\"app\":\"OtherApp\"}"))
    }
}
