package com.example.core

import androidx.compose.runtime.Immutable
import kotlin.math.abs

enum class SimpleActionVerdict(val headline: String, val badge: String) {
    STRONG_BUY("BUY KUAT (2/2)", "SEARAH"),
    STRONG_SELL("SELL KUAT (2/2)", "SEARAH"),
    SINGLE_BUY("BUY (1/2 MESIN)", "MODERAT"),
    SINGLE_SELL("SELL (1/2 MESIN)", "MODERAT"),
    AVOID_CONFLICT("HINDARI (KONFLIK)", "BERLAWANAN"),
    WAIT("TUNGGU", "BELUM AMAN")
}

@Immutable
data class SimpleSignalCardState(
    val verdict: SimpleActionVerdict = SimpleActionVerdict.WAIT,
    val oneLineReason: String = "Menunggu data live dan konfirmasi arah pasar.",
    val entryPrice: Double? = null,
    val stopLoss: Double? = null,
    val takeProfit: Double? = null,
    val safeLots: Double? = null,
    val netRr: Double? = null,
    val checklistSummary: String = "ZF: — · APEX: —"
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
        // Only apply when offset is meaningful (>= $0.05) and within realistic futures/proxy basis bounds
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
        // If last candle is still forming (within 95% of bar duration), exclude it from structural triggers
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
        val conf = snapshot.confluence

        val zfSummary = main?.let { "ZF: ${it.direction.label} (PB ${it.playbook.code})" }
            ?: if (!snapshot.gate.passed) "ZF: DITAHAN (${snapshot.gate.status})" else "ZF: TUNGGU (${snapshot.indicators.htfBias})"
        val apexSummary = apex?.let {
            if (it.isActionable) "APEX: ${it.direction.label} ${it.convictionPct}%"
            else "APEX: NETRAL ${it.convictionPct}%"
        } ?: "APEX: —"
        val checkLine = "$zfSummary  ·  $apexSummary"

        return when {
            conf.status == ConfluenceStatus.CONFLUENCE_BUY && main != null -> SimpleSignalCardState(
                verdict = SimpleActionVerdict.STRONG_BUY,
                oneLineReason = "Kedua mesin independen SEARAH BUY. Peluang konfluensi tertinggi.",
                entryPrice = main.entryPrice,
                stopLoss = main.stopLoss,
                takeProfit = main.tp1Price,
                safeLots = main.suggestedLots,
                netRr = main.netRr,
                checklistSummary = checkLine
            )
            conf.status == ConfluenceStatus.CONFLUENCE_SELL && main != null -> SimpleSignalCardState(
                verdict = SimpleActionVerdict.STRONG_SELL,
                oneLineReason = "Kedua mesin independen SEARAH SELL. Peluang konfluensi tertinggi.",
                entryPrice = main.entryPrice,
                stopLoss = main.stopLoss,
                takeProfit = main.tp1Price,
                safeLots = main.suggestedLots,
                netRr = main.netRr,
                checklistSummary = checkLine
            )
            conf.status == ConfluenceStatus.CONFLICT -> SimpleSignalCardState(
                verdict = SimpleActionVerdict.AVOID_CONFLICT,
                oneLineReason = "Mesin utama & pendamping berbeda arah. Lebih aman jangan entry dulu.",
                checklistSummary = checkLine
            )
            main != null -> SimpleSignalCardState(
                verdict = if (main.direction == SignalDirection.BUY) SimpleActionVerdict.SINGLE_BUY else SimpleActionVerdict.SINGLE_SELL,
                oneLineReason = "Sinyal ZF-Core aktif (gunakan setengah risiko jika APEX-Q belum ikut searah).",
                entryPrice = main.entryPrice,
                stopLoss = main.stopLoss,
                takeProfit = main.tp1Price,
                safeLots = main.suggestedLots,
                netRr = main.netRr,
                checklistSummary = checkLine
            )
            apex != null && apex.isActionable -> SimpleSignalCardState(
                verdict = SimpleActionVerdict.WAIT,
                oneLineReason = "APEX-Q condong ${apex.direction.label} (${apex.convictionPct}%), tunggu konfirmasi entry ZF-Core.",
                entryPrice = apex.entryPrice,
                stopLoss = apex.stopLoss,
                takeProfit = apex.tp1Price,
                netRr = apex.netRr,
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
