package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.TrendingDown
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.ApexDirection
import com.example.core.BasisCalibrator
import com.example.core.ChartTimeframe
import com.example.core.ConfluenceStatus
import com.example.core.EngineConfig
import com.example.core.EngineSnapshot
import com.example.core.MarketSessionClock
import com.example.core.SignalCopyFormatter
import com.example.core.SignalDirection
import com.example.core.SignalStatus
import com.example.core.SimpleActionVerdict
import com.example.core.SimpleSignalCardState
import com.example.core.SmtDivergenceState
import com.example.core.TradingSignal
import com.example.ui.components.LiveCandlestickChart
import com.example.ui.components.MetricCell
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.TerminalCard
import com.example.ui.components.regimeColor
import com.example.ui.components.stressTierColor
import com.example.ui.components.systemStateColors
import com.example.ui.theme.AmberDim
import com.example.ui.theme.AmberGate
import com.example.ui.theme.BullionGold
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.CrimsonDim
import com.example.ui.theme.CrimsonSell
import com.example.ui.theme.CyanDim
import com.example.ui.theme.ElevatedGraphite
import com.example.ui.theme.EmeraldBuy
import com.example.ui.theme.EmeraldDim
import com.example.ui.theme.GoldContainer
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.IceCyan
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.InkTertiary
import com.example.ui.theme.MonoFont
import com.example.ui.theme.VoidObsidian
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
fun LiveScreen(
    snapshot: EngineSnapshot,
    config: EngineConfig,
    selectedTimeframe: ChartTimeframe,
    nowTickMs: Long,
    onSelectTimeframe: (ChartTimeframe) -> Unit,
    onMarkSignalOutcome: (TradingSignal, SignalStatus, Double?) -> Unit,
    onOpenEngineTab: () -> Unit,
    onOpenControlTab: () -> Unit
) {
    val quote = snapshot.quote
    val tickDelta = if (quote != null && snapshot.prevMidPrice != null) {
        quote.mid - snapshot.prevMidPrice
    } else 0.0

    val priceFlashColor by animateColorAsState(
        targetValue = when {
            tickDelta > 0.001 -> EmeraldBuy
            tickDelta < -0.001 -> CrimsonSell
            else -> ChampagneGold
        },
        animationSpec = tween(durationMillis = 320),
        label = "price_flash"
    )

    val (stateFg, stateBg) = systemStateColors(snapshot.systemState)
    val rawCandles = when (selectedTimeframe) {
        ChartTimeframe.M5 -> snapshot.candlesM5
        ChartTimeframe.M15 -> snapshot.candlesM15
        ChartTimeframe.H1 -> snapshot.candlesH1
    }
    val candles = remember(rawCandles, quote?.mid) {
        BasisCalibrator.alignToSpot(rawCandles, quote).candles
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("live_screen_list"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Live Hero Quote Card
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = CarbonSurface,
                border = BorderStroke(1.dp, BullionGold.copy(alpha = 0.28f))
            ) {
                Column(
                    modifier = Modifier
                        .background(
                            Brush.verticalGradient(
                                listOf(GoldContainer.copy(alpha = 0.45f), CarbonSurface)
                            )
                        )
                        .padding(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "XAUUSD",
                                style = MaterialTheme.typography.titleMedium,
                                color = ChampagneGold,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            StatusPill(
                                text = quote?.source?.shortLabel ?: "OFFLINE",
                                color = if (quote != null) EmeraldBuy else AmberGate,
                                bgColor = if (quote != null) EmeraldDim else AmberDim,
                                showDot = true
                            )
                        }
                        StatusPill(
                            text = snapshot.systemState.shortLabel,
                            color = stateFg,
                            bgColor = stateBg,
                            showDot = true,
                            modifier = Modifier.testTag("system_state_pill")
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Column {
                            Text(
                                text = quote?.let { String.format(Locale.US, "$%.2f", it.mid) } ?: "$—.—",
                                style = MaterialTheme.typography.displaySmall.copy(fontFamily = MonoFont),
                                color = priceFlashColor,
                                maxLines = 1
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = quote?.let {
                                    val profileNote = if (it.isEstimatedSpread) "est." else it.spreadProfile
                                    String.format(
                                        Locale.US,
                                        "Bid %.2f · Ask %.2f · %dms (%s)",
                                        it.bid, it.ask, it.latencyMs, profileNote
                                    )
                                } ?: "Menghubungkan ke Swissquote / Gold-API…",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                color = InkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "SPREAD",
                                style = MaterialTheme.typography.labelSmall,
                                color = InkTertiary
                            )
                            val spreadPctAtr = if (quote != null && snapshot.indicators.atrM5 > 0.0) {
                                (quote.spreadPrice / snapshot.indicators.atrM5) * 100.0
                            } else 0.0
                            Text(
                                text = quote?.let { String.format(Locale.US, "$%.2f", it.spreadPrice) } ?: "—",
                                style = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFont),
                                color = if (spreadPctAtr <= 15.0) EmeraldBuy else CrimsonSell
                            )
                            Text(
                                text = String.format(Locale.US, "%.1f%% ATR_M5", spreadPctAtr),
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                color = if (spreadPctAtr <= 15.0) InkSecondary else CrimsonSell
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    HorizontalDivider(color = HairlineBorder)
                    Spacer(modifier = Modifier.height(10.dp))

                    // DST-aware session & dual clock strip
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            Icon(
                                imageVector = Icons.Rounded.Schedule,
                                contentDescription = null,
                                tint = BullionGold,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = snapshot.session.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (snapshot.session.isTradable) BullionGold else AmberGate,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = "${MarketSessionClock.formatNyTime(nowTickMs)} ET · ${MarketSessionClock.formatWibTime(nowTickMs)} WIB",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                            color = InkSecondary,
                            maxLines = 1
                        )
                    }

                    if (snapshot.lastError != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(AmberDim)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Warning,
                                contentDescription = null,
                                tint = AmberGate,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Failover aktif: ${snapshot.lastError}",
                                style = MaterialTheme.typography.labelSmall,
                                color = AmberGate,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // 1b. 1-Second Simple Action Verdict Card ("AKSI SEKARANG")
        item {
            SimpleVerdictCard(
                state = snapshot.simpleVerdict,
                basisOffsetUsd = snapshot.basisOffsetUsd
            )
        }

        // 2. Active Signal OR Confluence Guard Card
        item {
            val sig = snapshot.activeSignal
            if (sig != null) {
                ActiveSignalCard(
                    signal = sig,
                    nowTickMs = nowTickMs,
                    onExecuted = { onMarkSignalOutcome(sig, SignalStatus.EXECUTED, null) },
                    onDismiss = { onMarkSignalOutcome(sig, SignalStatus.EXPIRED, null) }
                )
            } else {
                ConfluenceStandbyCard(
                    snapshot = snapshot,
                    config = config,
                    onOpenEngineTab = onOpenEngineTab
                )
            }
        }

        // 2b. 6-Engine Comparison Card
        item {
            DualEngineConfluenceCard(
                snapshot = snapshot,
                onOpenEngineTab = onOpenEngineTab
            )
        }

        // 3. Interactive Candlestick Chart
        item {
            var showKeyLevels by rememberSaveable { mutableStateOf(true) }
            TerminalCard(contentPadding = 12) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "GRAFIK LIVE & OVERLAY VWAP",
                            style = MaterialTheme.typography.labelLarge,
                            color = InkSecondary
                        )
                        val basisNote = if (kotlin.math.abs(snapshot.basisOffsetUsd) > 0.05) {
                            String.format(Locale.US, " · Basis %+.2f", snapshot.basisOffsetUsd)
                        } else ""
                        Text(
                            text = "Sumber OHLCV: ${snapshot.ohlcvSource.displayName}$basisNote",
                            style = MaterialTheme.typography.labelSmall,
                            color = InkTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        Box(
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { showKeyLevels = !showKeyLevels }
                                .padding(horizontal = 2.dp)
                                .testTag("toggle_key_levels_chip"),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (showKeyLevels) AmberDim else ElevatedGraphite)
                                    .padding(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = "LVL",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                    color = if (showKeyLevels) AmberGate else InkSecondary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        ChartTimeframe.entries.forEach { tf ->
                            val selected = tf == selectedTimeframe
                            Box(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onSelectTimeframe(tf) }
                                    .padding(horizontal = 2.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(if (selected) GoldContainer else ElevatedGraphite)
                                        .padding(horizontal = 8.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = tf.label,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                        color = if (selected) BullionGold else InkSecondary,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                LiveCandlestickChart(
                    candles = candles,
                    livePrice = quote?.mid,
                    activeSignal = snapshot.activeSignal,
                    pullbackZone = snapshot.pullbackZone,
                    refEntry = snapshot.activeSignal?.entryPrice ?: snapshot.simpleVerdict.entryPrice,
                    refSl = snapshot.activeSignal?.stopLoss ?: snapshot.simpleVerdict.stopLoss,
                    refTp1 = snapshot.activeSignal?.tp1Price ?: snapshot.simpleVerdict.takeProfit,
                    keyLevels = snapshot.keyLevels,
                    showKeyLevels = showKeyLevels
                )
            }
        }

        // 4. Regime & Stress Quick Strip
        item {
            TerminalCard {
                SectionHeader(
                    title = "Telemetri ZF-Core V3.0",
                    badge = snapshot.regime.shortLabel,
                    badgeColor = regimeColor(snapshot.regime)
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetricCell(
                        label = "S_raw / P95",
                        value = String.format(Locale.US, "%.2f", snapshot.stress.sRaw),
                        valueColor = stressTierColor(snapshot.stress.tier),
                        subtext = "P95: ${String.format(Locale.US, "%.2f", snapshot.stress.p95)}",
                        modifier = Modifier.weight(1f)
                    )
                    MetricCell(
                        label = "z_drift",
                        value = String.format(Locale.US, "%+.2fσ", snapshot.stress.zDrift),
                        valueColor = if (kotlin.math.abs(snapshot.stress.zDrift) >= 1.8) AmberGate else InkPrimary,
                        subtext = "V_ratio ${String.format(Locale.US, "%.2f×", snapshot.stress.vRatio)}",
                        modifier = Modifier.weight(1f)
                    )
                    MetricCell(
                        label = "HTF Bias",
                        value = snapshot.indicators.htfBias,
                        valueColor = when (snapshot.indicators.htfBias) {
                            "BULLISH" -> EmeraldBuy
                            "BEARISH" -> CrimsonSell
                            else -> InkSecondary
                        },
                        subtext = "ATR15 $${String.format(Locale.US, "%.1f", snapshot.indicators.atrM15)}",
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // 5. Macro Proxy & SMT Divergence Strip
        item {
            TerminalCard {
                SectionHeader(
                    title = "Makro & Korelasi Emas",
                    badge = if (snapshot.macro.smtDivergence == SmtDivergenceState.NONE) "SELARAS" else "SMT",
                    badgeColor = if (snapshot.macro.smtDivergence == SmtDivergenceState.NONE) EmeraldBuy else AmberGate
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetricCell(
                        label = "DXY",
                        value = snapshot.macro.dxyPrice?.let { String.format(Locale.US, "%.2f", it) } ?: "—",
                        subtext = snapshot.macro.dxyChangePct?.let { String.format(Locale.US, "%+.2f%%", it) },
                        valueColor = IceCyan,
                        modifier = Modifier.weight(1f)
                    )
                    MetricCell(
                        label = "XAGUSD",
                        value = snapshot.macro.xagPrice?.let { String.format(Locale.US, "$%.2f", it) } ?: "—",
                        subtext = snapshot.macro.xagChangePct?.let { String.format(Locale.US, "%+.2f%%", it) },
                        valueColor = InkPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    MetricCell(
                        label = "US10Y",
                        value = snapshot.macro.us10yYield?.let { String.format(Locale.US, "%.2f%%", it) } ?: "—",
                        subtext = snapshot.macro.us10yChangePct?.let { String.format(Locale.US, "%+.2f%%", it) },
                        valueColor = BullionGold,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                val nextNews = snapshot.nextHighImpactNews
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(ElevatedGraphite)
                        .clickable { onOpenControlTab() }
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "BERITA MERAH USD BERIKUTNYA",
                            style = MaterialTheme.typography.labelSmall,
                            color = InkTertiary
                        )
                        Text(
                            text = nextNews?.title ?: "Tidak ada berita Tier-1 terdekat",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    if (nextNews != null) {
                        val diffMs = (nextNews.timestampMs - nowTickMs).coerceAtLeast(0L)
                        StatusPill(
                            text = MarketSessionClock.formatCountdown(diffMs),
                            color = if (diffMs <= 30 * 60_000L) CrimsonSell else BullionGold,
                            bgColor = if (diffMs <= 30 * 60_000L) CrimsonDim else GoldContainer
                        )
                    } else {
                        StatusPill(text = "AMAN", color = EmeraldBuy, bgColor = EmeraldDim)
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(8.dp)) }
    }
}

@Composable
private fun ActiveSignalCard(
    signal: TradingSignal,
    nowTickMs: Long,
    onExecuted: () -> Unit,
    onDismiss: () -> Unit
) {
    val isBuy = signal.direction == SignalDirection.BUY
    val accent = if (isBuy) EmeraldBuy else CrimsonSell
    val accentBg = if (isBuy) EmeraldDim else CrimsonDim
    val remainingMs = (signal.expiresAtMs - nowTickMs).coerceAtLeast(0L)

    val copyContext = LocalContext.current
    var copiedActive by remember(signal.idempotencyKey) { mutableStateOf(false) }
    LaunchedEffect(copiedActive) {
        if (copiedActive) {
            delay(1600L)
            copiedActive = false
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("active_signal_card"),
        shape = RoundedCornerShape(14.dp),
        color = accentBg.copy(alpha = 0.55f),
        border = BorderStroke(1.5.dp, accent)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (isBuy) Icons.Rounded.TrendingUp else Icons.Rounded.TrendingDown,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "SINYAL ${signal.direction.label} · PLAYBOOK ${signal.playbook.code}",
                            style = MaterialTheme.typography.titleMedium,
                            color = accent,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${signal.playbook.title} · ${signal.idempotencyKey}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                            color = InkSecondary
                        )
                    }
                }
                StatusPill(
                    text = if (signal.status == SignalStatus.EXECUTED) "DIEKSEKUSI" else "TTL ${MarketSessionClock.formatCountdown(remainingMs)}",
                    color = ChampagneGold,
                    bgColor = GoldContainer
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MetricCell("ENTRY", String.format(Locale.US, "%.2f", signal.entryPrice), Modifier.weight(1f), InkPrimary)
                MetricCell("STOP LOSS", String.format(Locale.US, "%.2f", signal.stopLoss), Modifier.weight(1f), CrimsonSell)
                MetricCell("TP1 (50%)", String.format(Locale.US, "%.2f", signal.tp1Price), Modifier.weight(1f), EmeraldBuy)
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MetricCell("TP2 RUNNER", String.format(Locale.US, "%.2f", signal.tp2Price), Modifier.weight(1f), EmeraldBuy)
                MetricCell("NET RR", String.format(Locale.US, "%.2fR", signal.netRr), Modifier.weight(1f), BullionGold)
                MetricCell("LOT AMAN", String.format(Locale.US, "%.2f", signal.suggestedLots), Modifier.weight(1f), IceCyan, "${String.format(Locale.US, "%.2f%%", signal.riskPctUsed)} risk")
            }

            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = signal.rationale,
                style = MaterialTheme.typography.bodySmall,
                color = InkPrimary
            )

            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(
                onClick = {
                    val cm = copyContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("Zuhri XAU Signal", SignalCopyFormatter.formatSignal(signal)))
                    copiedActive = true
                },
                border = BorderStroke(1.dp, (if (copiedActive) EmeraldBuy else BullionGold).copy(alpha = 0.65f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("copy_active_signal_button")
            ) {
                Icon(
                    imageVector = if (copiedActive) Icons.Rounded.CheckCircle else Icons.Rounded.ContentCopy,
                    contentDescription = null,
                    tint = if (copiedActive) EmeraldBuy else BullionGold,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (copiedActive) "Tersalin untuk MT4/MT5" else "Salin Entry / SL / TP1 / TP2 / Lot",
                    color = if (copiedActive) EmeraldBuy else BullionGold,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = onExecuted,
                    enabled = signal.status != SignalStatus.EXECUTED,
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = VoidObsidian),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("mark_executed_button")
                ) {
                    Icon(Icons.Rounded.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (signal.status == SignalStatus.EXECUTED) "Sudah Dieksekusi" else "Tandai Eksekusi", fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = onDismiss,
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("dismiss_signal_button")
                ) {
                    Text("Lewati", color = InkSecondary)
                }
            }
        }
    }
}

@Composable
private fun ConfluenceStandbyCard(
    snapshot: EngineSnapshot,
    config: EngineConfig,
    onOpenEngineTab: () -> Unit
) {
    val gate = snapshot.gate
    val passedCount = gate.items.count { it.passed }
    val totalCount = gate.items.size
    val accent = when {
        gate.passed -> EmeraldBuy
        snapshot.systemState.name == "COOLDOWN" || snapshot.systemState.name == "HALTED_LOCK" -> CrimsonSell
        else -> AmberGate
    }

    TerminalCard(
        borderColor = accent.copy(alpha = 0.45f),
        modifier = Modifier.clickable { onOpenEngineTab() }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(
                    imageVector = if (gate.passed) Icons.Rounded.CheckCircle else Icons.Rounded.Shield,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text(
                        text = if (gate.passed) "SIAP EKSEKUSI · MENUNGGU TRIGGER" else "FILTER PROTEKSI AKTIF",
                        style = MaterialTheme.typography.titleSmall,
                        color = accent,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (gate.passed) {
                            snapshot.zfDiagnosticNote
                        } else {
                            gate.blockingReasons.firstOrNull() ?: "Memvalidasi kondisi pasar 24/5…"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            StatusPill(
                text = "$passedCount/$totalCount GATE",
                color = if (passedCount == totalCount) EmeraldBuy else AmberGate,
                bgColor = if (passedCount == totalCount) EmeraldDim else AmberDim
            )
        }
    }
}

@Composable
private fun DualEngineConfluenceCard(
    snapshot: EngineSnapshot,
    onOpenEngineTab: () -> Unit
) {
    val conf = snapshot.confluence
    val apex = snapshot.apexSignal
    val strat = snapshot.stratSignal
    val pulse = snapshot.pulseSignal
    val macro = snapshot.macroSignal
    val spectra = snapshot.spectraSignal
    val isHexa = conf.isHexaConfluence
    val isPenta = conf.isPentaConfluence
    val isQuad = conf.isQuadConfluence
    val isTriple = conf.isTripleConfluence
    val borderColor = when {
        (isHexa || isPenta) && conf.direction == SignalDirection.BUY -> EmeraldBuy
        (isHexa || isPenta) && conf.direction == SignalDirection.SELL -> CrimsonSell
        isTriple && conf.direction == SignalDirection.BUY -> EmeraldBuy
        isTriple && conf.direction == SignalDirection.SELL -> CrimsonSell
        conf.status == ConfluenceStatus.CONFLUENCE_BUY -> EmeraldBuy.copy(alpha = 0.85f)
        conf.status == ConfluenceStatus.CONFLUENCE_SELL -> CrimsonSell.copy(alpha = 0.85f)
        conf.status == ConfluenceStatus.CONFLICT -> AmberGate
        conf.status == ConfluenceStatus.ALIGNED_BIAS_WAIT -> BullionGold.copy(alpha = 0.65f)
        else -> HairlineBorder
    }
    val badgeColor = when (conf.status) {
        ConfluenceStatus.CONFLUENCE_BUY -> EmeraldBuy
        ConfluenceStatus.CONFLUENCE_SELL -> CrimsonSell
        ConfluenceStatus.CONFLICT -> AmberGate
        ConfluenceStatus.ALIGNED_BIAS_WAIT -> BullionGold
        ConfluenceStatus.SINGLE_COMPANION -> IceCyan
        else -> InkSecondary
    }
    val badgeBg = when (conf.status) {
        ConfluenceStatus.CONFLUENCE_BUY -> EmeraldDim
        ConfluenceStatus.CONFLUENCE_SELL -> CrimsonDim
        ConfluenceStatus.CONFLICT -> AmberDim
        ConfluenceStatus.ALIGNED_BIAS_WAIT -> GoldContainer
        ConfluenceStatus.SINGLE_COMPANION -> CyanDim
        else -> ElevatedGraphite
    }
    val dirText = conf.direction?.label ?: ""
    val badgeLabel = when {
        isHexa -> "6/6 $dirText · ${conf.weightedConfidencePct}%".trim()
        isPenta -> "5/${conf.totalEngines} $dirText · ${conf.weightedConfidencePct}%".trim()
        isQuad -> "4/${conf.totalEngines} $dirText · ${conf.weightedConfidencePct}%".trim()
        conf.isStrongConfluence -> "${conf.agreementCount}/${conf.totalEngines} $dirText · ${conf.weightedConfidencePct}%".trim()
        else -> conf.status.shortLabel
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpenEngineTab() }
            .testTag("dual_engine_confluence_card"),
        shape = RoundedCornerShape(14.dp),
        color = if (conf.isStrongConfluence) badgeBg.copy(alpha = if (isHexa) 0.90f else if (isPenta) 0.84f else if (isQuad) 0.72f else if (isTriple) 0.58f else 0.42f) else CarbonSurface,
        border = BorderStroke(if (isHexa || isPenta) 3.dp else if (isQuad) 2.5.dp else if (isTriple) 2.dp else if (conf.isStrongConfluence) 1.5.dp else 1.dp, borderColor)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "KOMPARASI 6 MESIN ORTOGONAL",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (conf.isStrongConfluence) ChampagneGold else InkSecondary
                )
                StatusPill(
                    text = badgeLabel,
                    color = badgeColor,
                    bgColor = badgeBg,
                    showDot = conf.isStrongConfluence
                )
            }

            if (!snapshot.globalSafety.isSafeForConfluenceAlert) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(AmberDim.copy(alpha = 0.65f))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = AmberGate,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = snapshot.globalSafety.blockingReason ?: "Alert global ditahan demi keamanan.",
                        style = MaterialTheme.typography.labelSmall,
                        color = AmberGate,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MetricCell(
                    label = "ZF-CORE V3 (STATISTIK)",
                    value = snapshot.activeSignal?.direction?.label ?: "TUNGGU",
                    valueColor = when (snapshot.activeSignal?.direction) {
                        SignalDirection.BUY -> EmeraldBuy
                        SignalDirection.SELL -> CrimsonSell
                        null -> BullionGold
                    },
                    subtext = snapshot.activeSignal?.let { "Playbook ${it.playbook.code}" } ?: "HTF ${snapshot.indicators.htfBias}",
                    modifier = Modifier.weight(1f)
                )
                MetricCell(
                    label = "APEX-Q V1 (TREN/CLV)",
                    value = apex?.let { if (it.isActionable) it.direction.label else "NETRAL" } ?: "—",
                    valueColor = when {
                        apex == null -> InkSecondary
                        apex.direction == ApexDirection.BUY && apex.isActionable -> EmeraldBuy
                        apex.direction == ApexDirection.SELL && apex.isActionable -> CrimsonSell
                        else -> InkSecondary
                    },
                    subtext = apex?.let { "Skor ${it.convictionPct}%" } ?: "Memuat…",
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MetricCell(
                    label = "STRAT-X V1 (STRUKTUR)",
                    value = strat?.let { if (it.isActionable) it.direction.label else "NETRAL" } ?: "—",
                    valueColor = when {
                        strat == null -> InkSecondary
                        strat.direction == ApexDirection.BUY && strat.isActionable -> EmeraldBuy
                        strat.direction == ApexDirection.SELL && strat.isActionable -> CrimsonSell
                        else -> InkSecondary
                    },
                    subtext = strat?.let { "Skor ${it.convictionPct}%" } ?: "Memuat…",
                    modifier = Modifier.weight(1f)
                )
                MetricCell(
                    label = "PULSE-V V1 (VOL/FVG)",
                    value = pulse?.let { if (it.isActionable) it.direction.label else "NETRAL" } ?: "—",
                    valueColor = when {
                        pulse == null -> InkSecondary
                        pulse.direction == ApexDirection.BUY && pulse.isActionable -> EmeraldBuy
                        pulse.direction == ApexDirection.SELL && pulse.isActionable -> CrimsonSell
                        else -> InkSecondary
                    },
                    subtext = pulse?.let { "Skor ${it.convictionPct}%" } ?: "Memuat…",
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MetricCell(
                    label = "MACRO-X V1 (MAKRO)",
                    value = macro?.let { if (it.isActionable) it.direction.label else "NETRAL" } ?: "—",
                    valueColor = when {
                        macro == null -> InkSecondary
                        macro.direction == ApexDirection.BUY && macro.isActionable -> EmeraldBuy
                        macro.direction == ApexDirection.SELL && macro.isActionable -> CrimsonSell
                        else -> InkSecondary
                    },
                    subtext = macro?.let { "Skor ${it.convictionPct}% · DXY/10Y" } ?: "Memuat…",
                    modifier = Modifier.weight(1f)
                )
                MetricCell(
                    label = "SPECTRA-Z V1 (M5/LELANG)",
                    value = spectra?.let { if (it.isActionable) it.direction.label else "NETRAL" } ?: "—",
                    valueColor = when {
                        spectra == null -> InkSecondary
                        spectra.direction == ApexDirection.BUY && spectra.isActionable -> EmeraldBuy
                        spectra.direction == ApexDirection.SELL && spectra.isActionable -> CrimsonSell
                        else -> InkSecondary
                    },
                    subtext = spectra?.let { "Skor ${it.convictionPct}% · ${it.m5MicroState}" } ?: "Memuat…",
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = conf.summary,
                style = MaterialTheme.typography.bodySmall,
                color = if (conf.isStrongConfluence) InkPrimary else InkSecondary
            )

            if (apex != null && apex.factors.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text("APEX-Q (Supertrend · HMA · LinReg · Donchian · CLV)", style = MaterialTheme.typography.labelSmall, color = InkTertiary)
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    apex.factors.forEach { f ->
                        val fc = when {
                            f.vote > 0 -> EmeraldBuy
                            f.vote < 0 -> CrimsonSell
                            else -> InkTertiary
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(6.dp))
                                .background(fc.copy(alpha = 0.14f))
                                .padding(vertical = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = when (f.id) {
                                    "supertrend" -> "ST"
                                    "hma16" -> "HMA"
                                    "linreg" -> "LR"
                                    "donchian" -> "DON"
                                    else -> "CLV"
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                color = fc,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            if (strat != null && strat.factors.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text("STRAT-X (BOS · Ichimoku · MACD · Stoch · H1)", style = MaterialTheme.typography.labelSmall, color = InkTertiary)
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    strat.factors.forEach { f ->
                        val fc = when {
                            f.vote > 0 -> EmeraldBuy
                            f.vote < 0 -> CrimsonSell
                            else -> InkTertiary
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(6.dp))
                                .background(fc.copy(alpha = 0.14f))
                                .padding(vertical = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = when (f.id) {
                                    "bos" -> "BOS"
                                    "ichimoku" -> "ICH"
                                    "macd" -> "MACD"
                                    "stoch" -> "STO"
                                    else -> "H1S"
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                color = fc,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            if (pulse != null && pulse.factors.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text("PULSE-V (Squeeze · FVG · ROC · Impuls · H1 Vol)", style = MaterialTheme.typography.labelSmall, color = InkTertiary)
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    pulse.factors.forEach { f ->
                        val fc = when {
                            f.vote > 0 -> EmeraldBuy
                            f.vote < 0 -> CrimsonSell
                            else -> InkTertiary
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(6.dp))
                                .background(fc.copy(alpha = 0.14f))
                                .padding(vertical = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = when (f.id) {
                                    "squeeze" -> "SQZ"
                                    "fvg" -> "FVG"
                                    "roc" -> "ROC"
                                    "impulse" -> "IMP"
                                    else -> "H1V"
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                color = fc,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            if (macro != null && macro.factors.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text("MACRO-X (DXY · US10Y · Silver · SMT · Likuiditas)", style = MaterialTheme.typography.labelSmall, color = InkTertiary)
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    macro.factors.forEach { f ->
                        val fc = when {
                            f.id == "liq" -> if (macro.isLiquidityHealthy) EmeraldBuy else AmberGate
                            f.vote > 0 -> EmeraldBuy
                            f.vote < 0 -> CrimsonSell
                            else -> InkTertiary
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(6.dp))
                                .background(fc.copy(alpha = 0.14f))
                                .padding(vertical = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = when (f.id) {
                                    "dxy" -> "DXY"
                                    "us10y" -> "10Y"
                                    "silver" -> "XAG"
                                    "smt" -> "SMT"
                                    else -> "LIQ"
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                color = fc,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            if (spectra != null && spectra.factors.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text("SPECTRA-Z (Aroon · CCI · Fisher · Ekilibrium · M5)", style = MaterialTheme.typography.labelSmall, color = InkTertiary)
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    spectra.factors.forEach { f ->
                        val fc = when {
                            f.vote > 0 -> EmeraldBuy
                            f.vote < 0 -> CrimsonSell
                            else -> InkTertiary
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(6.dp))
                                .background(fc.copy(alpha = 0.14f))
                                .padding(vertical = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = when (f.id) {
                                    "aroon" -> "ARN"
                                    "cci" -> "CCI"
                                    "fisher" -> "FSH"
                                    "pivot" -> "EQB"
                                    else -> "M5"
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                color = fc,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Shadow Live: ${snapshot.shadowSummary}",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                color = IceCyan
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = snapshot.adaptiveWeightsSummary,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                color = BullionGold
            )
        }
    }
}

@Composable
private fun SimpleVerdictCard(
    state: SimpleSignalCardState,
    basisOffsetUsd: Double
) {
    var showGuide by rememberSaveable { mutableStateOf(false) }

    val (accent, accentBg, icon) = when (state.verdict) {
        SimpleActionVerdict.HEXA_BUY -> Triple(EmeraldBuy, EmeraldDim, Icons.Rounded.TrendingUp)
        SimpleActionVerdict.HEXA_SELL -> Triple(CrimsonSell, CrimsonDim, Icons.Rounded.TrendingDown)
        SimpleActionVerdict.PENTA_BUY -> Triple(EmeraldBuy, EmeraldDim, Icons.Rounded.TrendingUp)
        SimpleActionVerdict.PENTA_SELL -> Triple(CrimsonSell, CrimsonDim, Icons.Rounded.TrendingDown)
        SimpleActionVerdict.QUAD_BUY -> Triple(EmeraldBuy, EmeraldDim, Icons.Rounded.TrendingUp)
        SimpleActionVerdict.QUAD_SELL -> Triple(CrimsonSell, CrimsonDim, Icons.Rounded.TrendingDown)
        SimpleActionVerdict.TRIPLE_BUY -> Triple(EmeraldBuy, EmeraldDim, Icons.Rounded.TrendingUp)
        SimpleActionVerdict.TRIPLE_SELL -> Triple(CrimsonSell, CrimsonDim, Icons.Rounded.TrendingDown)
        SimpleActionVerdict.STRONG_BUY -> Triple(EmeraldBuy, EmeraldDim, Icons.Rounded.TrendingUp)
        SimpleActionVerdict.STRONG_SELL -> Triple(CrimsonSell, CrimsonDim, Icons.Rounded.TrendingDown)
        SimpleActionVerdict.SINGLE_BUY -> Triple(EmeraldBuy, EmeraldDim.copy(alpha = 0.65f), Icons.Rounded.TrendingUp)
        SimpleActionVerdict.SINGLE_SELL -> Triple(CrimsonSell, CrimsonDim.copy(alpha = 0.65f), Icons.Rounded.TrendingDown)
        SimpleActionVerdict.AVOID_CONFLICT -> Triple(AmberGate, AmberDim, Icons.Rounded.Block)
        SimpleActionVerdict.WAIT -> Triple(BullionGold, GoldContainer.copy(alpha = 0.7f), Icons.Rounded.HourglassTop)
    }

    val isPenta = state.verdict == SimpleActionVerdict.HEXA_BUY ||
        state.verdict == SimpleActionVerdict.HEXA_SELL ||
        state.verdict == SimpleActionVerdict.PENTA_BUY ||
        state.verdict == SimpleActionVerdict.PENTA_SELL
    val isStrong = isPenta ||
        state.verdict == SimpleActionVerdict.QUAD_BUY ||
        state.verdict == SimpleActionVerdict.QUAD_SELL ||
        state.verdict == SimpleActionVerdict.TRIPLE_BUY ||
        state.verdict == SimpleActionVerdict.TRIPLE_SELL ||
        state.verdict == SimpleActionVerdict.STRONG_BUY ||
        state.verdict == SimpleActionVerdict.STRONG_SELL
    val isTriple = isPenta ||
        state.verdict == SimpleActionVerdict.QUAD_BUY ||
        state.verdict == SimpleActionVerdict.QUAD_SELL ||
        state.verdict == SimpleActionVerdict.TRIPLE_BUY ||
        state.verdict == SimpleActionVerdict.TRIPLE_SELL

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("simple_verdict_card"),
        shape = RoundedCornerShape(16.dp),
        color = accentBg.copy(alpha = if (isPenta) 0.92f else if (isTriple) 0.85f else if (isStrong) 0.72f else 0.42f),
        border = BorderStroke(if (isPenta) 3.dp else if (isTriple) 2.5.dp else if (isStrong) 2.dp else 1.2.dp, accent.copy(alpha = if (isStrong) 1f else 0.7f))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "AKSI SEKARANG",
                    style = MaterialTheme.typography.labelSmall,
                    color = InkSecondary,
                    fontWeight = FontWeight.Bold
                )
                StatusPill(
                    text = state.verdict.badge,
                    color = accent,
                    bgColor = VoidObsidian.copy(alpha = 0.55f),
                    showDot = isStrong
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(accent.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = state.verdict.headline,
                        tint = accent,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = state.verdict.headline,
                        style = MaterialTheme.typography.headlineSmall,
                        color = accent,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = state.checklistSummary,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                        color = InkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = state.oneLineReason,
                style = MaterialTheme.typography.bodyMedium,
                color = InkPrimary
            )

            if (state.entryPrice != null && state.stopLoss != null && state.takeProfit != null) {
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MetricCell(
                        label = "ENTRY",
                        value = String.format(Locale.US, "%.2f", state.entryPrice),
                        modifier = Modifier.weight(1f),
                        valueColor = InkPrimary
                    )
                    MetricCell(
                        label = "SL WAJIB",
                        value = String.format(Locale.US, "%.2f", state.stopLoss),
                        modifier = Modifier.weight(1f),
                        valueColor = CrimsonSell
                    )
                    MetricCell(
                        label = "TP1",
                        value = String.format(Locale.US, "%.2f", state.takeProfit),
                        modifier = Modifier.weight(1f),
                        valueColor = EmeraldBuy
                    )
                    MetricCell(
                        label = if (state.safeLots != null) "LOT" else "RR",
                        value = state.safeLots?.let { String.format(Locale.US, "%.2f", it) }
                            ?: state.netRr?.let { String.format(Locale.US, "%.2fR", it) } ?: "—",
                        modifier = Modifier.weight(0.9f),
                        valueColor = IceCyan
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                val copyContext = LocalContext.current
                var copiedVerdict by remember { mutableStateOf(false) }
                LaunchedEffect(copiedVerdict) {
                    if (copiedVerdict) {
                        delay(1800L)
                        copiedVerdict = false
                    }
                }
                OutlinedButton(
                    onClick = {
                        val txt = SignalCopyFormatter.formatLevels(
                            headline = state.verdict.headline,
                            entry = state.entryPrice,
                            stopLoss = state.stopLoss,
                            tp1 = state.takeProfit,
                            lots = state.safeLots,
                            netRr = state.netRr,
                            zoneText = state.zoneText
                        )
                        val cm = copyContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("Zuhri XAU Setup", txt))
                        copiedVerdict = true
                    },
                    border = BorderStroke(1.dp, (if (copiedVerdict) EmeraldBuy else BullionGold).copy(alpha = 0.65f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("copy_verdict_levels_button")
                ) {
                    Icon(
                        imageVector = if (copiedVerdict) Icons.Rounded.CheckCircle else Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        tint = if (copiedVerdict) EmeraldBuy else BullionGold,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (copiedVerdict) "Tersalin — siap tempel ke MT4/MT5" else "Salin Entry / SL / TP1 / Lot",
                        color = if (copiedVerdict) EmeraldBuy else BullionGold,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (state.zoneText != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(VoidObsidian.copy(alpha = 0.55f))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = state.zoneText,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                        color = ChampagneGold,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { showGuide = !showGuide }
                    .padding(horizontal = 4.dp)
                    .testTag("simple_guide_toggle"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.HelpOutline,
                        contentDescription = null,
                        tint = ChampagneGold,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Cara baca cepat (3 langkah)",
                        style = MaterialTheme.typography.labelLarge,
                        color = ChampagneGold
                    )
                }
                Icon(
                    imageVector = if (showGuide) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (showGuide) "Tutup panduan" else "Buka panduan",
                    tint = ChampagneGold
                )
            }

            AnimatedVisibility(visible = showGuide) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(VoidObsidian.copy(alpha = 0.55f))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GuideStepRow("1", "Lihat Judul Utama", "6/6 & 5/5 MUTLAK = Teknikal + Makro + M5 sepakat (terkuat!). 4+ = sangat kuat. 2–3 = kuat searah. 1 = setengah lot. TUNGGU / KONFLIK = jangan entry.")
                    GuideStepRow("2", "Pasang 3 Angka Wajib", "Salin ENTRY, SL WAJIB, dan TP1. Saat TP1 tercapai, ambil 50% profit lalu geser SL ke BE (modal aman).")
                    GuideStepRow("3", "Patuhi LOT & Kalibrasi", "Pakai angka LOT agar risiko tetap terkendali. Harga candle sudah dikalibrasi otomatis ke Spot (${if (kotlin.math.abs(basisOffsetUsd) > 0.05) String.format(Locale.US, "%+.2f", basisOffsetUsd) else "$0.00"}).")
                }
            }
        }
    }
}

@Composable
private fun GuideStepRow(step: String, title: String, desc: String) {
    Row(verticalAlignment = Alignment.Top) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(GoldContainer),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = step,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                color = BullionGold,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = InkPrimary,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = desc,
                style = MaterialTheme.typography.bodySmall,
                color = InkSecondary
            )
        }
    }
}