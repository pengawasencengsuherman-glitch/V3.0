package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Lock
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.EngineSnapshot
import com.example.core.MarketSessionClock
import com.example.core.PlaybookType
import com.example.core.RecapPeriod
import com.example.core.SignalCopyFormatter
import com.example.core.SignalDirection
import com.example.core.SignalRecapCalculator
import com.example.core.SignalStatus
import com.example.core.TradingSignal
import kotlinx.coroutines.delay
import com.example.data.ai.AiInsightResult
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.TerminalCard
import com.example.ui.theme.AmberDim
import com.example.ui.theme.AmberGate
import com.example.ui.theme.BullionGold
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
import java.util.Locale

@Composable
fun SignalsScreen(
    snapshot: EngineSnapshot,
    signals: List<TradingSignal>,
    nowTickMs: Long,
    aiInsight: AiInsightResult?,
    onUpdateOutcome: (TradingSignal, SignalStatus, Double?) -> Unit,
    onRequestAiReview: (com.example.core.SignalRecapSummary) -> Unit,
    onRequestAiMacro: () -> Unit,
    onDismissAiInsight: () -> Unit
) {
    var filter by remember { mutableStateOf("SEMUA") }
    var recapPeriod by remember { mutableStateOf(RecapPeriod.DAYS_30) }
    val recap = remember(signals, recapPeriod, nowTickMs / 60_000L) {
        SignalRecapCalculator.compute(signals, recapPeriod, nowTickMs)
    }
    val filtered = remember(signals, filter) {
        when (filter) {
            "BUY" -> signals.filter { it.direction == SignalDirection.BUY }
            "SELL" -> signals.filter { it.direction == SignalDirection.SELL }
            "AKTIF" -> signals.filter { it.status == SignalStatus.ACTIVE || it.status == SignalStatus.EXECUTED }
            "SELESAI" -> signals.filter {
                it.status == SignalStatus.WIN || it.status == SignalStatus.LOSS ||
                    it.status == SignalStatus.BREAKEVEN || it.status == SignalStatus.TIME_STOP
            }
            "WIN" -> signals.filter { it.status == SignalStatus.WIN }
            "LOSS" -> signals.filter { it.status == SignalStatus.LOSS }
            "PB A" -> signals.filter { it.playbook == PlaybookType.A_TREND }
            "PB B" -> signals.filter { it.playbook == PlaybookType.B_SWEEP }
            "PB C" -> signals.filter { it.playbook == PlaybookType.C_MEAN_REV }
            "PB D" -> signals.filter { it.playbook == PlaybookType.D_BREAKOUT }
            else -> signals
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("signals_screen_list"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Signal Performance Recap Card (100% real data from Room Vault)
        item {
            SignalRecapCard(
                recap = recap,
                selectedPeriod = recapPeriod,
                shadowSummary = snapshot.shadowSummary,
                onSelectPeriod = { recapPeriod = it }
            )
        }

        // 2. Optional AI Companion Card (clearly labeled placeholder — requires Firebase)
        item {
            AiCompanionOptionalCard(
                insight = aiInsight,
                onRequestReview = { onRequestAiReview(recap) },
                onRequestMacro = onRequestAiMacro,
                onDismissInsight = onDismissAiInsight
            )
        }

        // Playbook A-D Live Eligibility Matrix
        item {
            TerminalCard {
                SectionHeader(
                    title = "Matriks Playbook A–D",
                    badge = snapshot.regime.shortLabel,
                    badgeColor = BullionGold
                )
                Spacer(modifier = Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PlaybookType.entries.forEach { pb ->
                        val unlocked = pb in snapshot.regime.allowedPlaybooks
                        val detail = when (pb) {
                            PlaybookType.A_TREND -> "Semua sesi aktif · searah HTF · pullback VWAP · TTL 90m"
                            PlaybookType.B_SWEEP -> "Sweep 20-bar / Asian H-L · ekor ≥35% + reclaim · TTL 60m"
                            PlaybookType.C_MEAN_REV -> "Ranging · |z_drift|≥max(1.6, 0.9×P90) · deselerasi"
                            PlaybookType.D_BREAKOUT -> "London/Overlap/Transisi · V_ratio≥1.15× / fallback range"
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (unlocked) EmeraldDim.copy(alpha = 0.5f) else ElevatedGraphite)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (unlocked) Icons.Rounded.CheckCircle else Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = if (unlocked) EmeraldBuy else InkTertiary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Playbook ${pb.code} — ${pb.title}",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (unlocked) InkPrimary else InkSecondary
                                )
                                Text(
                                    text = detail,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = InkTertiary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            StatusPill(
                                text = if (unlocked) "IZIN" else "MATI",
                                color = if (unlocked) EmeraldBuy else InkTertiary,
                                bgColor = if (unlocked) EmeraldDim else HairlineBorder
                            )
                        }
                    }
                }
            }
        }

        // Filter Chips
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("SEMUA", "AKTIF", "SELESAI", "WIN", "LOSS", "BUY", "SELL", "PB A", "PB B", "PB C", "PB D").forEach { tag ->
                    val selected = filter == tag
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { filter = tag }
                            .testTag("signal_filter_$tag"),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (selected) GoldContainer else ElevatedGraphite,
                            border = BorderStroke(1.dp, if (selected) BullionGold else HairlineBorder)
                        ) {
                            Text(
                                text = tag,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) BullionGold else InkSecondary,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }
        }

        // Signal History List
        if (filtered.isEmpty()) {
            item {
                TerminalCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoGraph,
                            contentDescription = null,
                            tint = BullionGold.copy(alpha = 0.7f),
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "Belum Ada Sinyal Terarsip",
                            style = MaterialTheme.typography.titleMedium,
                            color = InkPrimary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "ZF-Core V3.0 hanya menyimpan sinyal yang lolos seluruh 7 gerbang Execution Realism dan memiliki Net RR ≥ 1.35R.",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSecondary,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                    }
                }
            }
        } else {
            items(filtered, key = { it.idempotencyKey }) { sig ->
                SignalHistoryRow(signal = sig, onUpdateOutcome = onUpdateOutcome)
            }
        }

        item { Spacer(modifier = Modifier.height(8.dp)) }
    }
}

@Composable
private fun SignalHistoryRow(
    signal: TradingSignal,
    onUpdateOutcome: (TradingSignal, SignalStatus, Double?) -> Unit
) {
    val isBuy = signal.direction == SignalDirection.BUY
    val dirColor = if (isBuy) EmeraldBuy else CrimsonSell
    val statusColors = when (signal.status) {
        SignalStatus.WIN -> EmeraldBuy to EmeraldDim
        SignalStatus.LOSS -> CrimsonSell to CrimsonDim
        SignalStatus.ACTIVE, SignalStatus.EXECUTED -> IceCyan to CyanDim
        SignalStatus.TIME_STOP -> AmberGate to AmberDim
        else -> InkSecondary to ElevatedGraphite
    }

    TerminalCard(contentPadding = 12) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusPill(
                    text = "${signal.direction.label} ${signal.playbook.code}",
                    color = dirColor,
                    bgColor = if (isBuy) EmeraldDim else CrimsonDim
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = MarketSessionClock.formatWibShortDateTime(signal.timestampMs),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                    color = InkSecondary
                )
            }
            StatusPill(text = signal.status.label, color = statusColors.first, bgColor = statusColors.second)
        }

        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = String.format(
                Locale.US,
                "E %.2f  |  SL %.2f  |  TP1 %.2f  |  Lot %.2f  |  RR %.2fR",
                signal.entryPrice, signal.stopLoss, signal.tp1Price, signal.suggestedLots, signal.netRr
            ),
            style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFont),
            color = InkPrimary
        )
        if (signal.rationale.isNotBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = signal.rationale,
                style = MaterialTheme.typography.bodySmall,
                color = InkSecondary
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
        val copyContext = LocalContext.current
        var copied by remember(signal.idempotencyKey) { mutableStateOf(false) }
        LaunchedEffect(copied) {
            if (copied) {
                delay(1600L)
                copied = false
            }
        }
        OutlinedButton(
            onClick = {
                val cm = copyContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("Zuhri XAU Signal", SignalCopyFormatter.formatSignal(signal)))
                copied = true
            },
            border = BorderStroke(1.dp, (if (copied) EmeraldBuy else BullionGold).copy(alpha = 0.55f)),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("copy_signal_${signal.idempotencyKey}")
        ) {
            Icon(
                imageVector = if (copied) Icons.Rounded.CheckCircle else Icons.Rounded.ContentCopy,
                contentDescription = null,
                tint = if (copied) EmeraldBuy else BullionGold,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = if (copied) "Tersalin untuk MT4/MT5" else "Salin Entry / SL / TP1 / TP2 / Lot",
                color = if (copied) EmeraldBuy else BullionGold,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold
            )
        }

        if (signal.status == SignalStatus.ACTIVE || signal.status == SignalStatus.EXECUTED) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                OutcomeChip("WIN (+R)", EmeraldBuy, Modifier.weight(1f)) {
                    onUpdateOutcome(signal, SignalStatus.WIN, signal.netRr)
                }
                OutcomeChip("BE (0R)", IceCyan, Modifier.weight(1f)) {
                    onUpdateOutcome(signal, SignalStatus.BREAKEVEN, 0.0)
                }
                OutcomeChip("LOSS (-1R)", CrimsonSell, Modifier.weight(1f)) {
                    onUpdateOutcome(signal, SignalStatus.LOSS, -1.0)
                }
                OutcomeChip("T-STOP", AmberGate, Modifier.weight(1f)) {
                    onUpdateOutcome(signal, SignalStatus.TIME_STOP, -0.15)
                }
            }
        }
    }
}

@Composable
private fun OutcomeChip(
    label: String,
    color: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(8.dp),
            color = color.copy(alpha = 0.14f),
            border = BorderStroke(1.dp, color.copy(alpha = 0.55f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp, horizontal = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = color,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
        }
    }
}
