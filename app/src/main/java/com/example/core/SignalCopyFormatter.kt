package com.example.core

import java.util.Locale

/**
 * Formats trading signal levels into a crisp plain-text snippet ready for
 * quick 1-tap copy/paste into MT4/MT5 or trading journals.
 */
object SignalCopyFormatter {

    fun formatSignal(signal: TradingSignal): String {
        return buildString {
            appendLine("XAUUSD ${signal.direction.label} · Playbook ${signal.playbook.code} (${signal.playbook.title})")
            appendLine(String.format(Locale.US, "Entry : %.2f", signal.entryPrice))
            appendLine(String.format(Locale.US, "SL    : %.2f", signal.stopLoss))
            appendLine(String.format(Locale.US, "TP1   : %.2f", signal.tp1Price))
            appendLine(String.format(Locale.US, "TP2   : %.2f", signal.tp2Price))
            appendLine(String.format(Locale.US, "Lot   : %.2f (Net RR %.2fR)", signal.suggestedLots, signal.netRr))
            append("Status: ${signal.status.label} · ${MarketSessionClock.formatWibShortDateTime(signal.timestampMs)}")
        }
    }

    fun formatLevels(
        headline: String,
        entry: Double,
        stopLoss: Double,
        tp1: Double,
        lots: Double? = null,
        netRr: Double? = null,
        zoneText: String? = null
    ): String {
        return buildString {
            appendLine("XAUUSD · $headline")
            appendLine(String.format(Locale.US, "Entry : %.2f", entry))
            appendLine(String.format(Locale.US, "SL    : %.2f", stopLoss))
            appendLine(String.format(Locale.US, "TP1   : %.2f", tp1))
            if (lots != null) {
                append(String.format(Locale.US, "Lot   : %.2f", lots))
                if (netRr != null) append(String.format(Locale.US, " (Net RR %.2fR)", netRr))
            } else if (netRr != null) {
                append(String.format(Locale.US, "Net RR: %.2fR", netRr))
            }
            if (!zoneText.isNullOrBlank()) {
                appendLine()
                append(zoneText)
            }
        }.trim()
    }
}
