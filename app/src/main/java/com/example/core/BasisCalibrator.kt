package com.example.core

import androidx.compose.runtime.Immutable
import kotlin.math.abs

enum class SimpleActionVerdict(val headline: String, val badge: String) {
    TRIPLE_BUY("BUY SUPER KUAT (3/3)", "3/3 SEPAKAT"),
    TRIPLE_SELL("SELL SUPER KUAT (3/3)", "3/3 SEPAKAT"),
    STRONG_BUY("BUY KUAT (2/3)", "2/3 SEARAH"),
    STRONG_SELL("SELL KUAT (2/3)", "2/3 SEARAH"),
    SINGLE_BUY("BUY (1/3 MESIN)", "MODERAT"),
    SINGLE_SELL("SELL (1/3 MESIN)", "MODERAT"),
    AVOID_CONFLICT("HINDARI (KONFLIK)", "BERLAWANAN"),
    WAIT("TUNGGU", "BELUM AMAN")
}

@Immutable
data class SimpleSignalCardState(
    val verdict: SimpleActionVerdict = SimpleActionVerdict.WAIT,
    val oneLineReason: String = "Menunggu data live dan konfirmasi 3 mesin independen.",
    val entryPrice: Double? = null,
    val stopLoss: Double? = null,
    val takeProfit: Double? = null,
    val safeLots: Double? = null,
    val netRr: Double? = null,
    val checklistSummary: String = "ZF: — · APEX: — · STRAT: —"
)

/**
 * Normalizes futures/proxy OHLCV candles (e.g., COMEX GC=F) onto the live Spot XAUUSD price scale.
 * Eliminates the $10-$45 futures contango basis distortion that corrupts z_drift, VWAP, Supertrend, and SL/TP.
 */
object BasisCalibrator {

    data class CalibrationResult(
        val candles: List<Candle>,
        val offsetUsd: Double,
        val wasApplied: Boolean
    )

    fun alignToSpot(candles: List<Candle>, spotQuote: LiveQuote?, maxReasonableOffsetUsd: Double = 150.0): CalibrationResult {
        if (candles.isEmpty() || spotQuote == null || spotQuote.mid <= 100.0) {
            return CalibrationResult(candles, 0.0, false)
        }
        val refClose = candles.last().close
        val rawOffset = spotQuote.mid - refClose
        if (abs(rawOffset) < 0.05 || abs(rawOffset) > maxReasonableOffsetUsd) {
            return CalibrationResult(candles, 0.0, false)
        }
        val shifted = candles.map { c ->
            c.copy(
                open = c.open + rawOffset,
                high = c.high + rawOffset,
                low = c.low + rawOffset,
                close = c.close + rawOffset
            )
        }
        return CalibrationResult(shifted, rawOffset, true)
    }

    /**
     * Returns only closed candles (drops the currently forming unclosed bar to prevent wick/signal repainting).
     */
    fun closedBarsOnly(candles: List<Candle>, barDurationMs: Long, nowMs: Long): List<Candle> {
        if (candles.size < 3) return candles
        val last = candles.last()
        val elapsedSinceOpen = nowMs - last.timestampMs
        return if (elapsedSinceOpen in 0L until (barDurationMs * 95L / 100L)) {
            candles.dropLast(1)
        } else {
            candles
        }
    }

    fun buildSimpleVerdict(
        snapshot: EngineSnapshot
    ): SimpleSignalCardState {
        val main = snapshot.activeSignal
        val apex = snapshot.apexSignal
        val strat = snapshot.stratSignal
        val conf = snapshot.confluence

        val zfSummary = main?.let { "ZF:${it.direction.label}" }
            ?: if (!snapshot.gate.passed) "ZF:TAHAN" else "ZF:TUNGGU"
        val apexSummary = apex?.let {
            if (it.isActionable) "APEX:${it.direction.label} ${it.convictionPct}%"
            else "APEX:${it.convictionPct}%"
        } ?: "APEX:—"
        val stratSummary = strat?.let {
            if (it.isActionable) "STRAT:${it.direction.label} ${it.convictionPct}%"
            else "STRAT:${it.convictionPct}%"
        } ?: "STRAT:—"
        val checkLine = "$zfSummary · $apexSummary · $stratSummary"

        return when {
            conf.isTripleConfluence && main != null -> SimpleSignalCardState(
                verdict = if (main.direction == SignalDirection.BUY) SimpleActionVerdict.TRIPLE_BUY else SimpleActionVerdict.TRIPLE_SELL,
                oneLineReason = "SEMUA 3 MESIN INDEPENDEN SEPAKAT ${main.direction.label}! Konfluensi akurasi tertinggi.",
                entryPrice = main.entryPrice,
                stopLoss = main.stopLoss,
                takeProfit = main.tp1Price,
                safeLots = main.suggestedLots,
                netRr = main.netRr,
                checklistSummary = checkLine
            )
            conf.status == ConfluenceStatus.CONFLUENCE_BUY && main != null -> SimpleSignalCardState(
                verdict = SimpleActionVerdict.STRONG_BUY,
                oneLineReason = "2 dari 3 mesin independen SEARAH BUY. Peluang konfluensi kuat.",
                entryPrice = main.entryPrice,
                stopLoss = main.stopLoss,
                takeProfit = main.tp1Price,
                safeLots = main.suggestedLots,
                netRr = main.netRr,
                checklistSummary = checkLine
            )
            conf.status == ConfluenceStatus.CONFLUENCE_SELL && main != null -> SimpleSignalCardState(
                verdict = SimpleActionVerdict.STRONG_SELL,
                oneLineReason = "2 dari 3 mesin independen SEARAH SELL. Peluang konfluensi kuat.",
                entryPrice = main.entryPrice,
                stopLoss = main.stopLoss,
                takeProfit = main.tp1Price,
                safeLots = main.suggestedLots,
                netRr = main.netRr,
                checklistSummary = checkLine
            )
            conf.status == ConfluenceStatus.CONFLICT -> SimpleSignalCardState(
                verdict = SimpleActionVerdict.AVOID_CONFLICT,
                oneLineReason = "Ada mesin yang berbeda arah. Lebih aman jangan entry dulu.",
                checklistSummary = checkLine
            )
            main != null -> SimpleSignalCardState(
                verdict = if (main.direction == SignalDirection.BUY) SimpleActionVerdict.SINGLE_BUY else SimpleActionVerdict.SINGLE_SELL,
                oneLineReason = "Baru ZF-Core aktif (gunakan setengah lot jika pendamping belum ikut searah).",
                entryPrice = main.entryPrice,
                stopLoss = main.stopLoss,
                takeProfit = main.tp1Price,
                safeLots = main.suggestedLots,
                netRr = main.netRr,
                checklistSummary = checkLine
            )
            conf.status == ConfluenceStatus.ALIGNED_BIAS_WAIT && conf.direction != null && apex != null && strat != null && apex.isActionable && strat.isActionable -> SimpleSignalCardState(
                verdict = SimpleActionVerdict.WAIT,
                oneLineReason = "APEX-Q & STRAT-X sudah sepakat ${conf.direction.label}! Menunggu trigger entry ZF-Core.",
                entryPrice = apex.entryPrice,
                stopLoss = apex.stopLoss,
                takeProfit = apex.tp1Price,
                netRr = apex.netRr,
                checklistSummary = checkLine
            )
            apex != null && apex.isActionable -> SimpleSignalCardState(
                verdict = SimpleActionVerdict.WAIT,
                oneLineReason = "APEX-Q condong ${apex.direction.label} (${apex.convictionPct}%), tunggu konfirmasi ZF-Core / STRAT-X.",
                entryPrice = apex.entryPrice,
                stopLoss = apex.stopLoss,
                takeProfit = apex.tp1Price,
                netRr = apex.netRr,
                checklistSummary = checkLine
            )
            strat != null && strat.isActionable -> SimpleSignalCardState(
                verdict = SimpleActionVerdict.WAIT,
                oneLineReason = "STRAT-X condong ${strat.direction.label} (${strat.convictionPct}%), tunggu konfirmasi ZF-Core / APEX-Q.",
                entryPrice = strat.entryPrice,
                stopLoss = strat.stopLoss,
                takeProfit = strat.tp1Price,
                netRr = strat.netRr,
                checklistSummary = checkLine
            )
            !snapshot.gate.passed -> SimpleSignalCardState(
                verdict = SimpleActionVerdict.WAIT,
                oneLineReason = snapshot.gate.blockingReasons.firstOrNull() ?: "Filter keamanan menahan entry baru.",
                checklistSummary = checkLine
            )
            else -> SimpleSignalCardState(
                verdict = SimpleActionVerdict.WAIT,
                oneLineReason = "Pasar aman, belum ada setup harga yang memenuhi syarat akurasi.",
                checklistSummary = checkLine
            )
        }
    }
}
