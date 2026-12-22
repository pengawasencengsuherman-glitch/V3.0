package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.RecapPeriod
import com.example.core.SignalRecapSummary
import com.example.data.ai.AiInsightResult
import com.example.ui.components.MetricCell
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.TerminalCard
import com.example.ui.theme.AmberDim
import com.example.ui.theme.AmberGate
import com.example.ui.theme.BullionGold
import com.example.ui.theme.CrimsonSell
import com.example.ui.theme.ElevatedGraphite
import com.example.ui.theme.EmeraldBuy
import com.example.ui.theme.GoldContainer
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.IceCyan
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.InkTertiary
import com.example.ui.theme.MonoFont
import java.util.Locale

@Composable
fun SignalRecapCard(
    recap: SignalRecapSummary,
    selectedPeriod: RecapPeriod,
    shadowSummary: String,
    onSelectPeriod: (RecapPeriod) -> Unit
) {
    val netColor = when {
        recap.closedCount == 0 -> InkSecondary
        recap.totalNetR > 0.0 -> EmeraldBuy
        recap.totalNetR < 0.0 -> CrimsonSell
        else -> BullionGold
    }

    TerminalCard(
        borderColor = BullionGold.copy(alpha = 0.35f),
        modifier = Modifier.testTag("signal_recap_card")
    ) {
        SectionHeader(
            title = "Rekap Capaian Sinyal",
            badge = "${recap.closedCount} SELESAI",
            badgeColor = if (recap.closedCount > 0) netColor else BullionGold
        )
        Spacer(modifier = Modifier.height(8.dp))

        // Period Selector Chips
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            RecapPeriod.entries.forEach { period ->
                val selected = period == selectedPeriod
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onSelectPeriod(period) }
                        .testTag("recap_period_${period.name.lowercase()}"),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(8.dp),
                        color = if (selected) GoldContainer else ElevatedGraphite,
                        border = BorderStroke(1.dp, if (selected) BullionGold else HairlineBorder)
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 8.dp, horizontal = 2.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = period.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) BullionGold else InkSecondary,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Top KPI Grid
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            MetricCell(
                label = "WIN RATE",
                value = if (recap.wins + recap.losses > 0) String.format(Locale.US, "%.0f%%", recap.winRatePct) else "—",
                valueColor = if (recap.winRatePct >= 50.0 && recap.wins + recap.losses > 0) EmeraldBuy else InkPrimary,
                subtext = "${recap.wins}W/${recap.losses}L",
                modifier = Modifier.weight(1f)
            )
            MetricCell(
                label = "NET R",
                value = if (recap.closedCount > 0) String.format(Locale.US, "%+.2fR", recap.totalNetR) else "0.00R",
                valueColor = netColor,
                subtext = "DD ${String.format(Locale.US, "%.1fR", recap.maxDrawdownR)}",
                modifier = Modifier.weight(1f)
            )
            MetricCell(
                label = "PROFIT F.",
                value = if (recap.closedCount > 0) String.format(Locale.US, "%.2f", recap.profitFactor) else "—",
                valueColor = when {
                    recap.closedCount == 0 -> InkSecondary
                    recap.profitFactor >= 1.25 -> EmeraldBuy
                    recap.profitFactor >= 1.0 -> BullionGold
                    else -> CrimsonSell
                },
                subtext = "Exp ${String.format(Locale.US, "%+.2fR", recap.expectancyR)}",
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Secondary breakdown strip: BUY vs SELL, BE/TS, Streaks
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(ElevatedGraphite)
                .padding(horizontal = 10.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = String.format(
                    Locale.US,
                    "BUY %d (%+.1fR) · SELL %d (%+.1fR)",
                    recap.buyClosed, recap.buyNetR, recap.sellClosed, recap.sellNetR
                ),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                color = InkPrimary
            )
            Text(
                text = "BE ${recap.breakevens} · TS ${recap.timeStops}",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                color = InkSecondary
            )
        }

        // Cumulative Equity R Mini Sparkline
        if (recap.equityCurveR.size >= 2) {
            Spacer(modifier = Modifier.height(8.dp))
            EquityRSparkline(
                curve = recap.equityCurveR,
                lineColor = netColor
            )
        }

        // Playbook A-D Breakdown
        if (recap.closedCount > 0) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                recap.playbookRows.forEach { row ->
                    val pbColor = when {
                        row.totalClosed == 0 -> InkTertiary
                        row.netR > 0.0 -> EmeraldBuy
                        row.netR < 0.0 -> CrimsonSell
                        else -> BullionGold
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(ElevatedGraphite)
                            .padding(vertical = 6.dp, horizontal = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "PB ${row.playbook.code}",
                            style = MaterialTheme.typography.labelSmall,
                            color = InkSecondary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (row.totalClosed > 0) String.format(Locale.US, "%+.1fR", row.netR) else "—",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                            color = pbColor,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (row.totalClosed > 0) "${row.wins}W/${row.losses}L" else "0t",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                            color = InkTertiary
                        )
                    }
                }
            }
        } else {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Belum ada sinyal selesai pada periode ${selectedPeriod.label.lowercase()}. Tandai WIN / BE / LOSS / T-STOP pada sinyal di bawah untuk mengisi rekap.",
                style = MaterialTheme.typography.labelSmall,
                color = InkTertiary
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Shadow Live: $shadowSummary",
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
            color = IceCyan
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = "Evaluasi otomatis TP1 / BE (+1.0R) / SL / Time-Stop aktif dari harga live & catch-up M15.",
            style = MaterialTheme.typography.labelSmall,
            color = InkTertiary
        )
    }
}

@Composable
private fun EquityRSparkline(
    curve: List<Double>,
    lineColor: androidx.compose.ui.graphics.Color
) {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(ElevatedGraphite)
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        val minV = curve.minOrNull() ?: 0.0
        val maxV = curve.maxOrNull() ?: 0.0
        val span = (maxV - minV).coerceAtLeast(0.5)
        val zeroY = size.height - (((0.0 - minV) / span) * size.height).toFloat().coerceIn(0f, size.height)

        // Baseline 0.0R dashed-style subtle line
        drawLine(
            color = InkTertiary.copy(alpha = 0.35f),
            start = Offset(0f, zeroY),
            end = Offset(size.width, zeroY),
            strokeWidth = 1.5f
        )

        val path = Path()
        curve.forEachIndexed { idx, v ->
            val x = (idx.toFloat() / (curve.size - 1).coerceAtLeast(1)) * size.width
            val y = size.height - (((v - minV) / span) * size.height).toFloat().coerceIn(0f, size.height)
            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(
            path = path,
            color = lineColor,
            style = Stroke(width = 3.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
fun AiCompanionOptionalCard(
    insight: AiInsightResult?,
    onRequestReview: () -> Unit,
    onRequestMacro: () -> Unit,
    onDismissInsight: () -> Unit
) {
    TerminalCard(
        borderColor = AmberGate.copy(alpha = 0.35f),
        modifier = Modifier.testTag("ai_companion_card")
    ) {
        SectionHeader(
            title = "Asisten AI Pendamping (Opsional)",
            badge = "BUTUH FIREBASE",
            badgeColor = AmberGate
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(AmberDim.copy(alpha = 0.55f))
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Info,
                contentDescription = null,
                tint = AmberGate,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "Fitur AI membutuhkan Firebase (saat ini hanya contoh placeholder). Mesin sinyal 24/5 tetap berjalan normal tanpa AI.",
                style = MaterialTheme.typography.labelSmall,
                color = InkPrimary
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onRequestReview,
                border = BorderStroke(1.dp, BullionGold.copy(alpha = 0.6f)),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("ai_review_button")
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = BullionGold, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(5.dp))
                Text("Contoh Review", color = BullionGold, maxLines = 1)
            }
            OutlinedButton(
                onClick = onRequestMacro,
                border = BorderStroke(1.dp, IceCyan.copy(alpha = 0.6f)),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("ai_macro_button")
            ) {
                Text("Contoh Risiko", color = IceCyan, maxLines = 1)
            }
        }

        if (insight != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                color = ElevatedGraphite,
                border = BorderStroke(1.dp, HairlineBorder)
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusPill(
                            text = if (insight.isPlaceholder) "CONTOH PLACEHOLDER" else "AI AKTIF",
                            color = if (insight.isPlaceholder) AmberGate else EmeraldBuy,
                            bgColor = if (insight.isPlaceholder) AmberDim else GoldContainer
                        )
                        IconButton(
                            onClick = onDismissInsight,
                            modifier = Modifier.testTag("ai_dismiss_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Tutup contoh AI",
                                tint = InkSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Text(
                        text = insight.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = InkPrimary,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = insight.body,
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary
                    )
                }
            }
        }
    }
}
