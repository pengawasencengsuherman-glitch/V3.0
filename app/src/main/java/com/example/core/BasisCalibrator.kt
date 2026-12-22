package com.example.core

import androidx.compose.runtime.Immutable
import kotlin.math.abs

enum class SimpleActionVerdict(val headline: String, val badge: String) {
    PENTA_BUY("BUY MUTLAK (5/5)", "5/5 SEPAKAT"),
    PENTA_SELL("SELL MUTLAK (5/5)", "5/5 SEPAKAT"),
    QUAD_BUY("BUY SEMPURNA (4/5)", "4/5 SEPAKAT"),
    QUAD_SELL("SELL SEMPURNA (4/5)", "4/5 SEPAKAT"),
    TRIPLE_BUY("BUY SUPER KUAT (3/5)", "3/5 SEPAKAT"),
    TRIPLE_SELL("SELL SUPER KUAT (3/5)", "3/5 SEPAKAT"),
    STRONG_BUY("BUY KUAT (2/5)", "2/5 SEARAH"),
    STRONG_SELL("SELL KUAT (2/5)", "2/5 SEARAH"),
    SINGLE_BUY("BUY (1/5 MESIN)", "MODERAT"),
    SINGLE_SELL("SELL (1/5 MESIN)", "MODERAT"),
    AVOID_CONFLICT("HINDARI (KONFLIK)", "BERLAWANAN"),
    WAIT("TUNGGU", "BELUM AMAN")
}

@Immutable
data class SimpleSignalCardState(
    val verdict: SimpleActionVerdict = SimpleActionVerdict.WAIT,
    val oneLineReason: String = "Menunggu data live dan konfirmasi 5 mesin independen.",
    val entryPrice: Double? = null,
    val stopLoss: Double? = null,
    val takeProfit: Double? = null,
    val safeLots: Double? = null,
    val netRr: Double? = null,
    val zoneText: String? = null,
    val checklistSummary: String = "ZF:— · APX:— · STR:— · PLS:— · MAC:—"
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
        val pulse = snapshot.pulseSignal
        val macro = snapshot.macroSignal
        val conf = snapshot.confluence

        val zfSummary = main?.let { "ZF:${it.direction.label}" }
            ?: if (!snapshot.gate.passed) "ZF:TAHAN" else "ZF:WAIT"
        val apexSummary = apex?.let {
            if (it.isActionable) "APX:${it.direction.label}" else "APX:${it.convictionPct}%"
        } ?: "APX:—"
        val stratSummary = strat?.let {
            if (it.isActionable) "STR:${it.direction.label}" else "STR:${it.convictionPct}%"
        } ?: "STR:—"
        val pulseSummary = pulse?.let {
            if (it.isActionable) "PLS:${it.direction.label}" else "PLS:${it.convictionPct}%"
        } ?: "PLS:—"
        val macroSummary = macro?.let {
            if (it.isActionable) "MAC:${it.direction.label}" else "MAC:${it.convictionPct}%"
        } ?: "MAC:—"
        val checkLine = "$zfSummary · $apexSummary · $stratSummary · $pulseSummary · $macroSummary"

        // Hard safety gate overrides companion alerts during news / rollover / fracture
        if (!snapshot.globalSafety.isSafeForConfluenceAlert && main == null) {
            return SimpleSignalCardState(
                verdict = SimpleActionVerdict.WAIT,
                oneLineReason = snapshot.globalSafety.blockingReason ?: "Filter keamanan global menahan alert baru.",
                checklistSummary = checkLine
            )
        }

        // Pick best available execution levels in priority order: ZF -> APEX -> STRAT -> PULSE
        val refEntry = main?.entryPrice
            ?: apex?.takeIf { it.isActionable }?.entryPrice
            ?: strat?.takeIf { it.isActionable }?.entryPrice
            ?: pulse?.takeIf { it.isActionable }?.entryPrice
        val refSl = main?.stopLoss
            ?: apex?.takeIf { it.isActionable }?.stopLoss
            ?: strat?.takeIf { it.isActionable }?.stopLoss
            ?: pulse?.takeIf { it.isActionable }?.stopLoss
        val refTp = main?.tp1Price
            ?: apex?.takeIf { it.isActionable }?.tp1Price
            ?: strat?.takeIf { it.isActionable }?.tp1Price
            ?: pulse?.takeIf { it.isActionable }?.tp1Price
        val refRr = main?.netRr
            ?: apex?.takeIf { it.isActionable }?.netRr
            ?: strat?.takeIf { it.isActionable }?.netRr
            ?: pulse?.takeIf { it.isActionable }?.netRr
        val refLots = main?.suggestedLots?.takeIf { it > 0.0 }
        val zoneTxt = snapshot.pullbackZone?.label

        return when {
            conf.isPentaConfluence && conf.direction != null -> SimpleSignalCardState(
                verdict = if (conf.direction == SignalDirection.BUY) SimpleActionVerdict.PENTA_BUY else SimpleActionVerdict.PENTA_SELL,
                oneLineReason = conf.summary,
                entryPrice = refEntry,
                stopLoss = refSl,
                takeProfit = refTp,
                safeLots = refLots,
                netRr = refRr,
                zoneText = zoneTxt,
                checklistSummary = checkLine
            )
            conf.isQuadConfluence && conf.direction != null -> SimpleSignalCardState(
                verdict = if (conf.direction == SignalDirection.BUY) SimpleActionVerdict.QUAD_BUY else SimpleActionVerdict.QUAD_SELL,
                oneLineReason = conf.summary,
                entryPrice = refEntry,
                stopLoss = refSl,
                takeProfit = refTp,
                safeLots = refLots,
                netRr = refRr,
                zoneText = zoneTxt,
                checklistSummary = checkLine
            )
            conf.isTripleConfluence && conf.direction != null -> SimpleSignalCardState(
                verdict = if (conf.direction == SignalDirection.BUY) SimpleActionVerdict.TRIPLE_BUY else SimpleActionVerdict.TRIPLE_SELL,
                oneLineReason = conf.summary,
                entryPrice = refEntry,
                stopLoss = refSl,
                takeProfit = refTp,
                safeLots = refLots,
                netRr = refRr,
                zoneText = zoneTxt,
                checklistSummary = checkLine
            )
            conf.status == ConfluenceStatus.CONFLUENCE_BUY && refEntry != null -> SimpleSignalCardState(
                verdict = SimpleActionVerdict.STRONG_BUY,
                oneLineReason = conf.summary,
                entryPrice = refEntry,
                stopLoss = refSl,
                takeProfit = refTp,
                safeLots = refLots,
                netRr = refRr,
                zoneText = zoneTxt,
                checklistSummary = checkLine
            )
            conf.status == ConfluenceStatus.CONFLUENCE_SELL && refEntry != null -> SimpleSignalCardState(
                verdict = SimpleActionVerdict.STRONG_SELL,
                oneLineReason = conf.summary,
                entryPrice = refEntry,
                stopLoss = refSl,
                takeProfit = refTp,
                safeLots = refLots,
                netRr = refRr,
                zoneText = zoneTxt,
                checklistSummary = checkLine
            )
            conf.status == ConfluenceStatus.CONFLICT -> SimpleSignalCardState(
                verdict = SimpleActionVerdict.AVOID_CONFLICT,
                oneLineReason = conf.summary,
                checklistSummary = checkLine
            )
            main != null -> SimpleSignalCardState(
                verdict = if (main.direction == SignalDirection.BUY) SimpleActionVerdict.SINGLE_BUY else SimpleActionVerdict.SINGLE_SELL,
                oneLineReason = "Baru ZF-Core aktif (gunakan setengah lot sampai mesin pendamping searah).",
                entryPrice = main.entryPrice,
                stopLoss = main.stopLoss,
                takeProfit = main.tp1Price,
                safeLots = refLots,
                netRr = main.netRr,
                zoneText = zoneTxt,
                checklistSummary = checkLine
            )
            refEntry != null -> {
                val leadText = when {
                    apex != null && apex.isActionable -> "APEX-Q condong ${apex.direction.label} (${apex.convictionPct}%)"
                    strat != null && strat.isActionable -> "STRAT-X condong ${strat.direction.label} (${strat.convictionPct}%)"
                    else -> "PULSE-V condong ${pulse?.direction?.label ?: ""} (${pulse?.convictionPct ?: 0}%)"
                }
                SimpleSignalCardState(
                    verdict = SimpleActionVerdict.WAIT,
                    oneLineReason = "$leadText. ${snapshot.zfDiagnosticNote}",
                    entryPrice = refEntry,
                    stopLoss = refSl,
                    takeProfit = refTp,
                    netRr = refRr,
                    zoneText = zoneTxt,
                    checklistSummary = checkLine
                )
            }
            !snapshot.gate.passed -> SimpleSignalCardState(
                verdict = SimpleActionVerdict.WAIT,
                oneLineReason = snapshot.gate.blockingReasons.firstOrNull() ?: "Filter keamanan menahan entry baru.",
                checklistSummary = checkLine
            )
            else -> SimpleSignalCardState(
                verdict = SimpleActionVerdict.WAIT,
                oneLineReason = snapshot.zfDiagnosticNote,
                checklistSummary = checkLine
            )
        }
    }
}
