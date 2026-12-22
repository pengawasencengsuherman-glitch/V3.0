package com.example.core

import kotlin.math.abs

data class AutoResolveOutcome(
    val signalKey: String,
    val newStatus: SignalStatus,
    val realizedR: Double,
    val reason: String,
    val crossedOneR: Boolean = false
)

/**
 * Pure Kotlin automatic signal outcome resolver using realistic Bid (BUY) / Ask (SELL) prices
 * plus closed M15 candle high/low catch-up when the app returns from background or offline gaps.
 * Conservative rule: if both SL and TP1 are touched in the same catch-up candle, SL triggers first.
 */
object SignalAutoResolver {

    fun evaluateSignal(
        signal: TradingSignal,
        quote: LiveQuote?,
        candlesM15AfterSignal: List<Candle>,
        nowMs: Long,
        alreadyMovedToBe: Boolean
    ): AutoResolveOutcome? {
        if (signal.status != SignalStatus.ACTIVE && signal.status != SignalStatus.EXECUTED) {
            return null
        }

        val isBuy = signal.direction == SignalDirection.BUY
        val slDist = abs(signal.entryPrice - signal.stopLoss)
        if (slDist < 0.25) return null

        var movedToBe = alreadyMovedToBe
        var activeSl = if (movedToBe) signal.entryPrice else signal.stopLoss
        val oneRPrice = if (isBuy) signal.entryPrice + slDist else signal.entryPrice - slDist

        // 1. Check closed M15 candles formed after signal entry (offline catch-up, conservative SL-first)
        for (bar in candlesM15AfterSignal) {
            if (bar.timestampMs <= signal.timestampMs) continue
            val hitSl = if (isBuy) bar.low <= activeSl else bar.high >= activeSl
            val hitTp = if (isBuy) bar.high >= signal.tp1Price else bar.low <= signal.tp1Price
            if (hitSl) {
                return if (movedToBe) {
                    AutoResolveOutcome(
                        signalKey = signal.idempotencyKey,
                        newStatus = SignalStatus.BREAKEVEN,
                        realizedR = 0.0,
                        reason = "Otomatis BE (0.00R) setelah harga sempat mencapai +1.0R.",
                        crossedOneR = true
                    )
                } else {
                    AutoResolveOutcome(
                        signalKey = signal.idempotencyKey,
                        newStatus = SignalStatus.LOSS,
                        realizedR = -1.0,
                        reason = "Otomatis LOSS (-1.00R): SL tersentuh pada candle M15.",
                        crossedOneR = false
                    )
                }
            }
            if (hitTp) {
                return AutoResolveOutcome(
                    signalKey = signal.idempotencyKey,
                    newStatus = SignalStatus.WIN,
                    realizedR = signal.netRr.coerceAtLeast(0.1),
                    reason = "Otomatis WIN (+${String.format(java.util.Locale.US, "%.2f", signal.netRr)}R): TP1 tersentuh.",
                    crossedOneR = true
                )
            }
            if (!movedToBe) {
                val hitOneR = if (isBuy) bar.high >= oneRPrice else bar.low <= oneRPrice
                if (hitOneR) {
                    movedToBe = true
                    activeSl = signal.entryPrice
                }
            }
        }

        // 2. Check live Bid (BUY) / Ask (SELL) tick
        if (quote != null) {
            val exitPrice = if (isBuy) quote.bid else quote.ask
            val hitSl = if (isBuy) exitPrice <= activeSl else exitPrice >= activeSl
            val hitTp = if (isBuy) exitPrice >= signal.tp1Price else exitPrice <= signal.tp1Price
            if (hitSl) {
                return if (movedToBe) {
                    AutoResolveOutcome(
                        signalKey = signal.idempotencyKey,
                        newStatus = SignalStatus.BREAKEVEN,
                        realizedR = 0.0,
                        reason = String.format(java.util.Locale.US, "Otomatis BE (0.00R): harga exit %.2f kembali ke entry %.2f.", exitPrice, signal.entryPrice),
                        crossedOneR = true
                    )
                } else {
                    AutoResolveOutcome(
                        signalKey = signal.idempotencyKey,
                        newStatus = SignalStatus.LOSS,
                        realizedR = -1.0,
                        reason = String.format(java.util.Locale.US, "Otomatis LOSS (-1.00R): harga exit %.2f menyentuh SL %.2f.", exitPrice, signal.stopLoss),
                        crossedOneR = false
                    )
                }
            }
            if (hitTp) {
                return AutoResolveOutcome(
                    signalKey = signal.idempotencyKey,
                    newStatus = SignalStatus.WIN,
                    realizedR = signal.netRr.coerceAtLeast(0.1),
                    reason = String.format(java.util.Locale.US, "Otomatis WIN (+%.2fR): harga exit %.2f mencapai TP1 %.2f.", signal.netRr, exitPrice, signal.tp1Price),
                    crossedOneR = true
                )
            }
            if (!movedToBe) {
                val hitOneR = if (isBuy) exitPrice >= oneRPrice else exitPrice <= oneRPrice
                if (hitOneR) {
                    movedToBe = true
                }
            }
        }

        // 3. Time-stop expiration check (prevent signals hanging ACTIVE forever in Recap)
        val timeStopMs = signal.playbook.timeStopBars.coerceAtLeast(4) * 15L * 60_000L
        if (nowMs >= signal.timestampMs + timeStopMs) {
            val exitRef = if (quote != null) (if (isBuy) quote.bid else quote.ask) else candlesM15AfterSignal.lastOrNull()?.close ?: signal.entryPrice
            val rawR = (if (isBuy) exitRef - signal.entryPrice else signal.entryPrice - exitRef) / slDist
            val boundedR = rawR.coerceIn(-1.0, signal.netRr.coerceAtLeast(1.0))
            return AutoResolveOutcome(
                signalKey = signal.idempotencyKey,
                newStatus = SignalStatus.TIME_STOP,
                realizedR = boundedR,
                reason = String.format(java.util.Locale.US, "Otomatis TIME-STOP (%+.2fR) setelah %d bar M15.", boundedR, signal.playbook.timeStopBars),
                crossedOneR = movedToBe
            )
        }

        // Signal still open — report if it newly crossed +1.0R so caller can persist BE protection
        if (movedToBe && !alreadyMovedToBe) {
            return AutoResolveOutcome(
                signalKey = signal.idempotencyKey,
                newStatus = signal.status,
                realizedR = 0.0,
                reason = "BE_ARMED",
                crossedOneR = true
            )
        }
        return null
    }
}
