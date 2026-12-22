package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.Candle
import com.example.core.Indicators
import com.example.core.PullbackEntryZone
import com.example.core.KeyPriceLevels
import com.example.core.TradingSignal
import com.example.ui.theme.AmberGate
import com.example.ui.theme.BullionGold
import com.example.ui.theme.CrimsonSell
import com.example.ui.theme.DeepSlate
import com.example.ui.theme.EmeraldBuy
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.IceCyan
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.InkTertiary
import com.example.ui.theme.MonoFont
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

@Composable
fun LiveCandlestickChart(
    candles: List<Candle>,
    livePrice: Double?,
    activeSignal: TradingSignal?,
    modifier: Modifier = Modifier,
    pullbackZone: PullbackEntryZone? = null,
    refEntry: Double? = activeSignal?.entryPrice,
    refSl: Double? = activeSignal?.stopLoss,
    refTp1: Double? = activeSignal?.tp1Price,
    keyLevels: KeyPriceLevels? = null,
    showKeyLevels: Boolean = true
) {
    val desc = stringResource(R.string.cd_chart_canvas)
    val visibleCandles = remember(candles) { candles.takeLast(52) }
    val vwapSeries = remember(visibleCandles) { Indicators.sessionVwapSeries(visibleCandles) }
    val ema20 = remember(visibleCandles) { Indicators.emaSeries(visibleCandles.map { it.close }, 20) }

    var selectedIdx by remember(visibleCandles.size) { mutableIntStateOf(-1) }
    val inspected = if (selectedIdx in visibleCandles.indices) visibleCandles[selectedIdx] else visibleCandles.lastOrNull()

    val plotBounds = remember(visibleCandles, livePrice, refEntry, refSl, refTp1, pullbackZone, keyLevels, showKeyLevels) {
        if (visibleCandles.isEmpty()) 0.0 to 1.0
        else {
            var lo = visibleCandles.minOf { it.low }
            var hi = visibleCandles.maxOf { it.high }
            val candleSpan = max(hi - lo, 2.0)
            if (livePrice != null) {
                lo = min(lo, livePrice)
                hi = max(hi, livePrice)
            }
            if (refEntry != null) {
                lo = min(lo, refEntry)
                hi = max(hi, refEntry)
            }
            if (refSl != null) {
                lo = min(lo, refSl)
                hi = max(hi, refSl)
            }
            if (refTp1 != null) {
                lo = min(lo, refTp1)
                hi = max(hi, refTp1)
            }
            if (pullbackZone != null) {
                lo = min(lo, pullbackZone.zoneLow)
                hi = max(hi, pullbackZone.zoneHigh)
            }
            // Only expand chart bounds for nearby key levels so candles stay readable
            if (showKeyLevels && keyLevels != null) {
                val maxExpand = candleSpan * 0.9
                listOfNotNull(keyLevels.asianHigh, keyLevels.asianLow, keyLevels.prevDayHigh, keyLevels.prevDayLow).forEach { lvl ->
                    if (lvl >= lo - maxExpand && lvl <= hi + maxExpand) {
                        lo = min(lo, lvl)
                        hi = max(hi, lvl)
                    }
                }
            }
            val pad = max((hi - lo) * 0.08, 0.5)
            (lo - pad) to (hi + pad)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(DeepSlate)
            .padding(10.dp)
    ) {
        // OHLC Readout Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (inspected != null) {
                Text(
                    text = String.format(
                        Locale.US,
                        "O %.2f  H %.2f  L %.2f  C %.2f",
                        inspected.open, inspected.high, inspected.low, inspected.close
                    ),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                    color = if (inspected.close >= inspected.open) EmeraldBuy else CrimsonSell
                )
            } else {
                Text(
                    text = "Menunggu candle live…",
                    style = MaterialTheme.typography.labelSmall,
                    color = InkTertiary
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                LegendDot(color = BullionGold, label = "VWAP")
                Spacer(modifier = Modifier.width(6.dp))
                LegendDot(color = IceCyan, label = "EMA20")
                if (pullbackZone != null) {
                    Spacer(modifier = Modifier.width(6.dp))
                    LegendDot(color = BullionGold.copy(alpha = 0.5f), label = "PB")
                }
                if (showKeyLevels && keyLevels != null) {
                    Spacer(modifier = Modifier.width(6.dp))
                    LegendDot(color = AmberGate.copy(alpha = 0.85f), label = "PD")
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp)
                .semantics { contentDescription = desc }
        ) {
            if (visibleCandles.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "Memuat data candlestick COMEX GC=F / PAXG…",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary
                    )
                }
            } else {
                val minP = plotBounds.first
                val maxP = plotBounds.second
                val span = max(maxP - minP, 1e-4)

                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(visibleCandles.size) {
                            detectTapGestures { offset ->
                                val plotW = (size.width - 62.dp.toPx()).coerceAtLeast(10f)
                                val idx = ((offset.x / plotW) * visibleCandles.size)
                                    .toInt()
                                    .coerceIn(0, visibleCandles.lastIndex)
                                selectedIdx = idx
                            }
                        }
                        .pointerInput(visibleCandles.size) {
                            detectHorizontalDragGestures(
                                onDragEnd = { selectedIdx = -1 },
                                onDragCancel = { selectedIdx = -1 }
                            ) { change, _ ->
                                val plotW = (size.width - 62.dp.toPx()).coerceAtLeast(10f)
                                val idx = ((change.position.x / plotW) * visibleCandles.size)
                                    .toInt()
                                    .coerceIn(0, visibleCandles.lastIndex)
                                selectedIdx = idx
                            }
                        }
                ) {
                    val priceRightGutter = 62.dp.toPx()
                    val chartW = (size.width - priceRightGutter).coerceAtLeast(10f)
                    val chartH = size.height - 8f

                    fun yOf(price: Double): Float {
                        return (chartH - ((price - minP) / span) * chartH).toFloat()
                    }

                    // Horizontal gridlines
                    val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                    for (step in 0..4) {
                        val y = (chartH / 4f) * step
                        drawLine(
                            color = HairlineBorder.copy(alpha = 0.6f),
                            start = Offset(0f, y),
                            end = Offset(chartW, y),
                            strokeWidth = 1f,
                            pathEffect = dashEffect
                        )
                    }

                    // Shaded Pullback Entry Zone band (behind candles)
                    if (pullbackZone != null) {
                        val topY = yOf(pullbackZone.zoneHigh).coerceIn(0f, chartH)
                        val botY = yOf(pullbackZone.zoneLow).coerceIn(0f, chartH)
                        drawRect(
                            color = BullionGold.copy(alpha = 0.14f),
                            topLeft = Offset(0f, topY),
                            size = Size(chartW, max(botY - topY, 3f))
                        )
                    }

                    // Key reference levels: Previous Day H/L (PDH/PDL) & Asian H/L (ASH/ASL)
                    if (showKeyLevels && keyLevels != null) {
                        val fineDash = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                        val dotDash = PathEffect.dashPathEffect(floatArrayOf(3f, 5f), 0f)
                        listOfNotNull(keyLevels.prevDayHigh, keyLevels.prevDayLow).forEach { lvl ->
                            if (lvl in minP..maxP) {
                                val y = yOf(lvl)
                                drawLine(
                                    color = AmberGate.copy(alpha = 0.55f),
                                    start = Offset(0f, y),
                                    end = Offset(chartW, y),
                                    strokeWidth = 1.4f,
                                    pathEffect = fineDash
                                )
                            }
                        }
                        listOfNotNull(keyLevels.asianHigh, keyLevels.asianLow).forEach { lvl ->
                            if (lvl in minP..maxP) {
                                val y = yOf(lvl)
                                drawLine(
                                    color = InkSecondary.copy(alpha = 0.55f),
                                    start = Offset(0f, y),
                                    end = Offset(chartW, y),
                                    strokeWidth = 1.2f,
                                    pathEffect = dotDash
                                )
                            }
                        }
                    }

                    val slotW = chartW / visibleCandles.size.toFloat()
                    val bodyW = (slotW * 0.64f).coerceIn(2f, 14f)

                    // Candles
                    visibleCandles.forEachIndexed { idx, c ->
                        val cx = idx * slotW + slotW / 2f
                        val isBull = c.close >= c.open
                        val color = if (isBull) EmeraldBuy else CrimsonSell
                        val wickTop = yOf(c.high)
                        val wickBot = yOf(c.low)
                        drawLine(
                            color = color.copy(alpha = 0.85f),
                            start = Offset(cx, wickTop),
                            end = Offset(cx, wickBot),
                            strokeWidth = 1.6f
                        )
                        val topY = yOf(max(c.open, c.close))
                        val botY = yOf(min(c.open, c.close))
                        drawRect(
                            color = color,
                            topLeft = Offset(cx - bodyW / 2f, topY),
                            size = Size(bodyW, max(botY - topY, 2f))
                        )
                    }

                    // VWAP line (BullionGold)
                    if (vwapSeries.size == visibleCandles.size && vwapSeries.size >= 2) {
                        val path = Path()
                        vwapSeries.forEachIndexed { idx, v ->
                            val x = idx * slotW + slotW / 2f
                            val y = yOf(v)
                            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }
                        drawPath(path, color = BullionGold, style = Stroke(width = 2.2f, cap = StrokeCap.Round))
                    }

                    // EMA20 line (IceCyan)
                    if (ema20.size == visibleCandles.size && ema20.size >= 2) {
                        val path = Path()
                        ema20.forEachIndexed { idx, v ->
                            val x = idx * slotW + slotW / 2f
                            val y = yOf(v)
                            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }
                        drawPath(path, color = IceCyan.copy(alpha = 0.85f), style = Stroke(width = 1.8f, cap = StrokeCap.Round))
                    }

                    // Entry / SL / TP1 overlays (works for ZF-Core AND confluence setups)
                    if (refEntry != null) {
                        drawLine(
                            color = IceCyan.copy(alpha = 0.9f),
                            start = Offset(0f, yOf(refEntry)),
                            end = Offset(chartW, yOf(refEntry)),
                            strokeWidth = 1.8f,
                            pathEffect = dashEffect
                        )
                    }
                    if (refSl != null) {
                        drawLine(
                            color = CrimsonSell,
                            start = Offset(0f, yOf(refSl)),
                            end = Offset(chartW, yOf(refSl)),
                            strokeWidth = 2f,
                            pathEffect = dashEffect
                        )
                    }
                    if (refTp1 != null) {
                        drawLine(
                            color = EmeraldBuy,
                            start = Offset(0f, yOf(refTp1)),
                            end = Offset(chartW, yOf(refTp1)),
                            strokeWidth = 2f,
                            pathEffect = dashEffect
                        )
                    }

                    // Live price reference line
                    if (livePrice != null) {
                        val ly = yOf(livePrice)
                        drawLine(
                            color = BullionGold.copy(alpha = 0.7f),
                            start = Offset(0f, ly),
                            end = Offset(chartW, ly),
                            strokeWidth = 1.4f,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f), 0f)
                        )
                    }

                    // Selected crosshair
                    if (selectedIdx in visibleCandles.indices) {
                        val cx = selectedIdx * slotW + slotW / 2f
                        drawLine(
                            color = Color.White.copy(alpha = 0.45f),
                            start = Offset(cx, 0f),
                            end = Offset(cx, chartH),
                            strokeWidth = 1.2f
                        )
                    }
                }

                // Right price scale labels aligned to actual plotted bounds (includes SL/TP/Pullback)
                val midLabel = (minP + maxP) / 2.0
                Column(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(vertical = 4.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.End
                ) {
                    Text(
                        text = String.format(Locale.US, "%.1f", maxP),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                        color = InkTertiary
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = String.format(Locale.US, "%.1f", midLabel),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                        color = InkSecondary
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Text(
                        text = String.format(Locale.US, "%.1f", minP),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                        color = InkTertiary
                    )
                }
            }
        }

        // Compact Entry / SL / TP1 / Pullback readout strip below chart when active
        if (refEntry != null && refSl != null && refTp1 != null) {
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = String.format(Locale.US, "E %.2f", refEntry),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                    color = IceCyan
                )
                Text(
                    text = String.format(Locale.US, "SL %.2f", refSl),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                    color = CrimsonSell
                )
                Text(
                    text = String.format(Locale.US, "TP1 %.2f", refTp1),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                    color = EmeraldBuy
                )
            }
        }
        if (showKeyLevels && keyLevels != null &&
            (keyLevels.prevDayHigh != null || keyLevels.asianHigh != null)
        ) {
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                if (keyLevels.prevDayHigh != null && keyLevels.prevDayLow != null) {
                    Text(
                        text = String.format(Locale.US, "PDH %.1f · PDL %.1f", keyLevels.prevDayHigh, keyLevels.prevDayLow),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                        color = AmberGate
                    )
                }
                if (keyLevels.asianHigh != null && keyLevels.asianLow != null) {
                    Text(
                        text = String.format(Locale.US, "ASH %.1f · ASL %.1f", keyLevels.asianHigh, keyLevels.asianLow),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                        color = InkSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .width(10.dp)
                .height(3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(color)
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = InkTertiary)
    }
}

@Composable
fun MonteCarloFanChart(
    curves: List<List<Double>>,
    modifier: Modifier = Modifier
) {
    val desc = stringResource(R.string.cd_monte_carlo_chart)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(150.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(DeepSlate)
            .padding(10.dp)
            .semantics { contentDescription = desc }
    ) {
        if (curves.isEmpty()) {
            Text(
                text = "Jalankan simulasi Monte Carlo untuk melihat kurva ekuitas.",
                style = MaterialTheme.typography.bodySmall,
                color = InkSecondary,
                modifier = Modifier.align(Alignment.Center)
            )
        } else {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val allVals = curves.flatten()
                val minY = min(allVals.minOrNull() ?: 85.0, 88.0)
                val maxY = max(allVals.maxOrNull() ?: 120.0, 108.0)
                val span = max(maxY - minY, 1.0)
                val w = size.width
                val h = size.height

                fun yOf(v: Double): Float = (h - ((v - minY) / span) * h).toFloat()

                // 100% baseline & 90% ruin threshold
                drawLine(
                    color = InkTertiary.copy(alpha = 0.45f),
                    start = Offset(0f, yOf(100.0)),
                    end = Offset(w, yOf(100.0)),
                    strokeWidth = 1.2f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                )
                drawLine(
                    color = CrimsonSell.copy(alpha = 0.55f),
                    start = Offset(0f, yOf(90.0)),
                    end = Offset(w, yOf(90.0)),
                    strokeWidth = 1.4f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f), 0f)
                )

                curves.forEachIndexed { idx, curve ->
                    if (curve.size < 2) return@forEachIndexed
                    val path = Path()
                    val stepX = w / (curve.size - 1).toFloat()
                    curve.forEachIndexed { i, v ->
                        val x = i * stepX
                        val y = yOf(v)
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    val last = curve.last()
                    val col = when {
                        idx == 0 -> BullionGold
                        last >= 100.0 -> EmeraldBuy.copy(alpha = 0.45f)
                        else -> CrimsonSell.copy(alpha = 0.42f)
                    }
                    drawPath(
                        path = path,
                        color = col,
                        style = Stroke(width = if (idx == 0) 2.5f else 1.4f)
                    )
                }
            }
            Text(
                text = "Garis merah putus = batas ruin −10%",
                style = MaterialTheme.typography.labelSmall,
                color = CrimsonSell.copy(alpha = 0.85f),
                fontWeight = FontWeight.Medium,
                modifier = Modifier.align(Alignment.BottomStart)
            )
        }
    }
}
