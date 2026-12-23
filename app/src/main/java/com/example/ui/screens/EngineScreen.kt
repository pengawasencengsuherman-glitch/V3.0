package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.EngineSnapshot
import com.example.core.MarketRegime
import com.example.core.ZfCoreEngine
import com.example.ui.components.MetricCell
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.TerminalCard
import com.example.ui.components.regimeColor
import com.example.ui.components.stressTierColor
import com.example.ui.theme.AmberDim
import com.example.ui.theme.AmberGate
import com.example.ui.theme.BullionGold
import com.example.ui.theme.CrimsonDim
import com.example.ui.theme.CrimsonSell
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
fun EngineScreen(snapshot: EngineSnapshot) {
    val stress = snapshot.stress
    val tierColor = stressTierColor(stress.tier)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("engine_screen_list"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Adaptive Stress Index (Unclamped S_raw + tanh S_norm)
        item {
            TerminalCard {
                SectionHeader(
                    title = "Indeks Stres Adaptif (Bab 3.2)",
                    badge = "${stress.tier.riskCapPct}% CAP",
                    badgeColor = tierColor
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stress.tier.label,
                    style = MaterialTheme.typography.titleSmall,
                    color = tierColor,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(8.dp))

                LinearProgressIndicator(
                    progress = { stress.sNorm.toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(6.dp)),
                    color = tierColor,
                    trackColor = ElevatedGraphite
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("S_norm = tanh(S_raw/P90): ${String.format(Locale.US, "%.3f", stress.sNorm)}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont), color = InkSecondary)
                    Text("Unclamped S_raw: ${String.format(Locale.US, "%.2f", stress.sRaw)}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont), color = InkPrimary)
                }

                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MetricCell("P50", String.format(Locale.US, "%.2f", stress.p50), Modifier.weight(1f), EmeraldBuy)
                    MetricCell("P80", String.format(Locale.US, "%.2f", stress.p80), Modifier.weight(1f), IceCyan)
                    MetricCell("P90 (k)", String.format(Locale.US, "%.2f", stress.p90), Modifier.weight(1f), BullionGold)
                    MetricCell("P95", String.format(Locale.US, "%.2f", stress.p95), Modifier.weight(1f), CrimsonSell)
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetricCell("z_drift", String.format(Locale.US, "%+.2f", stress.zDrift), Modifier.weight(1f), InkPrimary, "unit ATR_M15")
                    MetricCell("V_ratio", String.format(Locale.US, "%.2f×", stress.vRatio), Modifier.weight(1f), IceCyan, "vs median jam")
                    MetricCell("StressImpulse", String.format(Locale.US, "%.2f", stress.stressImpulse), Modifier.weight(1f), BullionGold, "α = 0.85")
                }
            }
        }

        // 2. 2x2 Regime Switcher Matrix with 3-bar hysteresis
        item {
            TerminalCard {
                SectionHeader(
                    title = "Matriks Rezim 2×2 (Bab 3.4)",
                    badge = "HISTERESIS ${snapshot.regimeStreak}/${ZfCoreEngine.HYSTERESIS_BARS_REQUIRED}",
                    badgeColor = BullionGold
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = String.format(
                        Locale.US,
                        "ADX_14 = %.1f  ·  ER_14 = %.2f  ·  Aktif: %s",
                        snapshot.indicators.adx14, snapshot.indicators.er14, snapshot.regime.label
                    ),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                    color = InkSecondary
                )
                Spacer(modifier = Modifier.height(10.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    RegimeMatrixCell(
                        title = "CHOPPY",
                        cond = "ADX≥25 · ER≤0.25",
                        sub = "Sweep A+ (25%)",
                        isActive = snapshot.regime == MarketRegime.CHOPPY,
                        color = regimeColor(MarketRegime.CHOPPY),
                        modifier = Modifier.weight(1f)
                    )
                    RegimeMatrixCell(
                        title = "TRENDING",
                        cond = "ADX≥25 · ER≥0.35",
                        sub = "Playbook A & D",
                        isActive = snapshot.regime == MarketRegime.TRENDING,
                        color = regimeColor(MarketRegime.TRENDING),
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    RegimeMatrixCell(
                        title = "RANGING",
                        cond = "ADX<20 · ER≤0.25",
                        sub = "Playbook B & C",
                        isActive = snapshot.regime == MarketRegime.RANGING,
                        color = regimeColor(MarketRegime.RANGING),
                        modifier = Modifier.weight(1f)
                    )
                    RegimeMatrixCell(
                        title = "EARLY EXP.",
                        cond = "ADX<25 · ER≥0.35",
                        sub = "Playbook D (50%)",
                        isActive = snapshot.regime == MarketRegime.EARLY_EXPANSION,
                        color = regimeColor(MarketRegime.EARLY_EXPANSION),
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                RegimeMatrixCell(
                    title = "ZONA TRANSISI",
                    cond = "0.25 < ER < 0.35 atau 20 ≤ ADX < 25",
                    sub = "Seleksi ketat A+ (pengali risiko ×0.50)",
                    isActive = snapshot.regime == MarketRegime.TRANSITION,
                    color = regimeColor(MarketRegime.TRANSITION),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // 3. Corrected Calculus Momentum Exhaustion (Bab 3.5)
        item {
            val mom = snapshot.momentum
            TerminalCard {
                SectionHeader(
                    title = "Deselerasi Momentum (Bab 3.5)",
                    badge = if (mom.isDecelerating) "DESELERASI" else "NORMAL",
                    badgeColor = if (mom.isDecelerating) AmberGate else InkSecondary
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetricCell("v_t (kecepatan)", String.format(Locale.US, "%+.3f", mom.velocity), Modifier.weight(1f), if (mom.velocity >= 0) EmeraldBuy else CrimsonSell)
                    MetricCell("a_t (percepatan)", String.format(Locale.US, "%+.3f", mom.acceleration), Modifier.weight(1f), IceCyan)
                    MetricCell("RSI(14)", String.format(Locale.US, "%.1f", snapshot.indicators.rsi14), Modifier.weight(1f), BullionGold)
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Koreksi ZF-V3: d²P/dt² = 0 adalah titik belok (kecepatan maksimum), bukan sinyal balik pasti. Entry tetap wajib menunggu BOS/CHoCH body candle.",
                    style = MaterialTheme.typography.labelSmall,
                    color = InkTertiary
                )
            }
        }

        // 3b. Independent Companion Engine (APEX-Q V1)
        item {
            val apex = snapshot.apexSignal
            TerminalCard(
                borderColor = when (apex?.direction) {
                    com.example.core.ApexDirection.BUY -> EmeraldBuy.copy(alpha = 0.55f)
                    com.example.core.ApexDirection.SELL -> CrimsonSell.copy(alpha = 0.55f)
                    else -> HairlineBorder
                }
            ) {
                SectionHeader(
                    title = "Pendamping APEX-Q V1 (Independen)",
                    badge = apex?.let { "${it.direction.label} ${it.convictionPct}%" } ?: "MEMUAT",
                    badgeColor = when (apex?.direction) {
                        com.example.core.ApexDirection.BUY -> EmeraldBuy
                        com.example.core.ApexDirection.SELL -> CrimsonSell
                        else -> IceCyan
                    }
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Murni terpisah dari ZF-Core V3: tanpa VWAP z_drift, tanpa S_raw, tanpa ADX/ER. Membaca OHLCV mentah secara mandiri.",
                    style = MaterialTheme.typography.labelSmall,
                    color = InkTertiary
                )
                if (apex != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        apex.factors.forEach { f ->
                            val fc = when {
                                f.vote > 0 -> EmeraldBuy
                                f.vote < 0 -> CrimsonSell
                                else -> InkSecondary
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(fc.copy(alpha = 0.12f))
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(f.name, style = MaterialTheme.typography.bodySmall, color = InkPrimary, fontWeight = FontWeight.Medium)
                                    Text(f.readout, style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont), color = InkSecondary)
                                }
                                StatusPill(
                                    text = when {
                                        f.vote > 0 -> "BULL"
                                        f.vote < 0 -> "BEAR"
                                        else -> "NETRAL"
                                    },
                                    color = fc,
                                    bgColor = fc.copy(alpha = 0.18f)
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        MetricCell("ENTRY", String.format(Locale.US, "%.2f", apex.entryPrice), Modifier.weight(1f), InkPrimary)
                        MetricCell("SL (ST/ATR)", String.format(Locale.US, "%.2f", apex.stopLoss), Modifier.weight(1f), CrimsonSell)
                        MetricCell("TP1 (1.8R)", String.format(Locale.US, "%.2f", apex.tp1Price), Modifier.weight(1f), EmeraldBuy)
                    }
                }
            }
        }

        // 3c. Third Independent Companion Engine (STRAT-X V1)
        item {
            val strat = snapshot.stratSignal
            TerminalCard(
                borderColor = when (strat?.direction) {
                    com.example.core.ApexDirection.BUY -> EmeraldBuy.copy(alpha = 0.55f)
                    com.example.core.ApexDirection.SELL -> CrimsonSell.copy(alpha = 0.55f)
                    else -> HairlineBorder
                }
            ) {
                SectionHeader(
                    title = "Pendamping STRAT-X V1 (Struktur)",
                    badge = strat?.let { "${it.direction.label} ${it.convictionPct}%" } ?: "MEMUAT",
                    badgeColor = when (strat?.direction) {
                        com.example.core.ApexDirection.BUY -> EmeraldBuy
                        com.example.core.ApexDirection.SELL -> CrimsonSell
                        else -> BullionGold
                    }
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Murni terpisah dari ZF-Core V3 & APEX-Q V1: tanpa VWAP/S_raw/ADX/ER maupun Supertrend/HMA/LinReg/Donchian/CLV.",
                    style = MaterialTheme.typography.labelSmall,
                    color = InkTertiary
                )
                if (strat != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        strat.factors.forEach { f ->
                            val fc = when {
                                f.vote > 0 -> EmeraldBuy
                                f.vote < 0 -> CrimsonSell
                                else -> InkSecondary
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(fc.copy(alpha = 0.12f))
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(f.name, style = MaterialTheme.typography.bodySmall, color = InkPrimary, fontWeight = FontWeight.Medium)
                                    Text(f.readout, style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont), color = InkSecondary)
                                }
                                StatusPill(
                                    text = when {
                                        f.vote > 0 -> "BULL"
                                        f.vote < 0 -> "BEAR"
                                        else -> "NETRAL"
                                    },
                                    color = fc,
                                    bgColor = fc.copy(alpha = 0.18f)
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        MetricCell("ENTRY", String.format(Locale.US, "%.2f", strat.entryPrice), Modifier.weight(1f), InkPrimary)
                        MetricCell("SL (1.6 ATR)", String.format(Locale.US, "%.2f", strat.stopLoss), Modifier.weight(1f), CrimsonSell)
                        MetricCell("TP1 (1.75R)", String.format(Locale.US, "%.2f", strat.tp1Price), Modifier.weight(1f), EmeraldBuy)
                    }
                }
            }
        }

        // 3d. Fourth Independent Companion Engine (PULSE-V V1)
        item {
            val pulse = snapshot.pulseSignal
            TerminalCard(
                borderColor = when (pulse?.direction) {
                    com.example.core.ApexDirection.BUY -> EmeraldBuy.copy(alpha = 0.55f)
                    com.example.core.ApexDirection.SELL -> CrimsonSell.copy(alpha = 0.55f)
                    else -> HairlineBorder
                }
            ) {
                SectionHeader(
                    title = "Pendamping PULSE-V V1 (Vol/FVG)",
                    badge = pulse?.let { "${it.direction.label} ${it.convictionPct}%" } ?: "MEMUAT",
                    badgeColor = when (pulse?.direction) {
                        com.example.core.ApexDirection.BUY -> EmeraldBuy
                        com.example.core.ApexDirection.SELL -> CrimsonSell
                        else -> IceCyan
                    }
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Murni terpisah dari 3 mesin lain: fokus kompresi TTM Squeeze, imbalance FVG institusional, ROC(10), impuls body 3-bar, & ekspansi ATR H1.",
                    style = MaterialTheme.typography.labelSmall,
                    color = InkTertiary
                )
                if (pulse != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        pulse.factors.forEach { f ->
                            val fc = when {
                                f.vote > 0 -> EmeraldBuy
                                f.vote < 0 -> CrimsonSell
                                else -> InkSecondary
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(fc.copy(alpha = 0.12f))
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(f.name, style = MaterialTheme.typography.bodySmall, color = InkPrimary, fontWeight = FontWeight.Medium)
                                    Text(f.readout, style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont), color = InkSecondary)
                                }
                                StatusPill(
                                    text = when {
                                        f.vote > 0 -> "BULL"
                                        f.vote < 0 -> "BEAR"
                                        else -> "NETRAL"
                                    },
                                    color = fc,
                                    bgColor = fc.copy(alpha = 0.18f)
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        MetricCell("ENTRY", String.format(Locale.US, "%.2f", pulse.entryPrice), Modifier.weight(1f), InkPrimary)
                        MetricCell("SL (1.45 ATR)", String.format(Locale.US, "%.2f", pulse.stopLoss), Modifier.weight(1f), CrimsonSell)
                        MetricCell("TP1 (1.70R)", String.format(Locale.US, "%.2f", pulse.tp1Price), Modifier.weight(1f), EmeraldBuy)
                    }
                }
            }
        }

        // 3e. Fifth Truly Orthogonal Engine (MACRO-X V1)
        item {
            val macro = snapshot.macroSignal
            TerminalCard(
                borderColor = when (macro?.direction) {
                    com.example.core.ApexDirection.BUY -> EmeraldBuy.copy(alpha = 0.55f)
                    com.example.core.ApexDirection.SELL -> CrimsonSell.copy(alpha = 0.55f)
                    else -> HairlineBorder
                }
            ) {
                SectionHeader(
                    title = "Pendamping MACRO-X V1 (Makro)",
                    badge = macro?.let { "${it.direction.label} ${it.convictionPct}%" } ?: "MEMUAT",
                    badgeColor = when (macro?.direction) {
                        com.example.core.ApexDirection.BUY -> EmeraldBuy
                        com.example.core.ApexDirection.SELL -> CrimsonSell
                        else -> BullionGold
                    }
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "SUMBER DATA BERBEDA TOTAL (nol candle emas): murni membaca DXY, imbal hasil US10Y, Silver (SI=F), divergensi SMT, & kualitas spread live.",
                    style = MaterialTheme.typography.labelSmall,
                    color = InkTertiary
                )
                if (macro != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        macro.factors.forEach { f ->
                            val isLiq = f.id == "liq"
                            val fc = when {
                                isLiq -> if (macro.isLiquidityHealthy) EmeraldBuy else AmberGate
                                f.vote > 0 -> EmeraldBuy
                                f.vote < 0 -> CrimsonSell
                                else -> InkSecondary
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(fc.copy(alpha = 0.12f))
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(f.name, style = MaterialTheme.typography.bodySmall, color = InkPrimary, fontWeight = FontWeight.Medium)
                                    Text(f.readout, style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont), color = InkSecondary)
                                }
                                StatusPill(
                                    text = when {
                                        isLiq -> if (macro.isLiquidityHealthy) "AMAN" else "LEBAR"
                                        f.vote > 0 -> "BULL"
                                        f.vote < 0 -> "BEAR"
                                        else -> "NETRAL"
                                    },
                                    color = fc,
                                    bgColor = fc.copy(alpha = 0.18f)
                                )
                            }
                        }
                    }
                }
            }
        }

        // 3f. Sixth Independent Engine (SPECTRA-Z V1 — Tri-Timeframe Auction & Gaussian)
        item {
            val spectra = snapshot.spectraSignal
            TerminalCard(
                borderColor = when (spectra?.direction) {
                    com.example.core.ApexDirection.BUY -> EmeraldBuy.copy(alpha = 0.55f)
                    com.example.core.ApexDirection.SELL -> CrimsonSell.copy(alpha = 0.55f)
                    else -> HairlineBorder
                }
            ) {
                SectionHeader(
                    title = "Pendamping SPECTRA-Z V1 (M5/Lelang)",
                    badge = spectra?.let { "${it.direction.label} ${it.convictionPct}%" } ?: "MEMUAT",
                    badgeColor = when (spectra?.direction) {
                        com.example.core.ApexDirection.BUY -> EmeraldBuy
                        com.example.core.ApexDirection.SELL -> CrimsonSell
                        else -> IceCyan
                    }
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Mesin ortogonal ke-6: memadukan Aroon(25), CCI(20), Ehlers Fisher Gaussian(10), Ekilibrium Harian (PDH/PDL), & konfirmasi mikro M5.",
                    style = MaterialTheme.typography.labelSmall,
                    color = InkTertiary
                )
                if (spectra != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        spectra.factors.forEach { f ->
                            val fc = when {
                                f.vote > 0 -> EmeraldBuy
                                f.vote < 0 -> CrimsonSell
                                else -> InkSecondary
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(fc.copy(alpha = 0.12f))
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(f.name, style = MaterialTheme.typography.bodySmall, color = InkPrimary, fontWeight = FontWeight.Medium)
                                    Text(f.readout, style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont), color = InkSecondary)
                                }
                                StatusPill(
                                    text = when {
                                        f.vote > 0 -> "BULL"
                                        f.vote < 0 -> "BEAR"
                                        else -> "NETRAL"
                                    },
                                    color = fc,
                                    bgColor = fc.copy(alpha = 0.18f)
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        MetricCell("ENTRY", String.format(Locale.US, "%.2f", spectra.entryPrice), Modifier.weight(1f), InkPrimary)
                        MetricCell("SL (1.5 ATR)", String.format(Locale.US, "%.2f", spectra.stopLoss), Modifier.weight(1f), CrimsonSell)
                        MetricCell("TP1 (1.75R)", String.format(Locale.US, "%.2f", spectra.tp1Price), Modifier.weight(1f), EmeraldBuy)
                    }
                }
            }
        }

        // 4. Execution Realism Gate Checklist (7 gates)
        item {
            TerminalCard {
                SectionHeader(
                    title = "Gerbang Execution Realism (7 Gate)",
                    badge = snapshot.gate.status,
                    badgeColor = if (snapshot.gate.passed) EmeraldBuy else AmberGate
                )
                Spacer(modifier = Modifier.height(10.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    snapshot.gate.items.forEach { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (item.passed) EmeraldDim.copy(alpha = 0.35f) else CrimsonDim.copy(alpha = 0.45f))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (item.passed) Icons.Rounded.CheckCircle else Icons.Rounded.Cancel,
                                contentDescription = null,
                                tint = if (item.passed) EmeraldBuy else CrimsonSell,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.title, style = MaterialTheme.typography.bodySmall, color = InkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("Ambang: ${item.thresholdText}", style = MaterialTheme.typography.labelSmall, color = InkTertiary)
                            }
                            Text(
                                text = item.valueText,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                color = if (item.passed) EmeraldBuy else CrimsonSell,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        // 5. Feed Health & Failover Diagnostics + Vault Checksum
        item {
            TerminalCard {
                SectionHeader(
                    title = "Feed Gratis & Archival Vault",
                    badge = "${snapshot.vaultSessionsCount} SESI",
                    badgeColor = if (snapshot.vaultSessionsCount >= ZfCoreEngine.MIN_WARMUP_SESSIONS) EmeraldBuy else IceCyan
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(ElevatedGraphite)
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = BullionGold, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "SHA-256 Vault: ${snapshot.vaultChecksum}  ·  Target ≥ 120 sesi",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                        color = InkPrimary
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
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
                        text = "Kalibrasi Basis OHLCV → Spot",
                        style = MaterialTheme.typography.labelSmall,
                        color = InkSecondary
                    )
                    val basisStr = if (kotlin.math.abs(snapshot.basisOffsetUsd) > 0.01) {
                        String.format(Locale.US, "%+.2f USD", snapshot.basisOffsetUsd)
                    } else "$0.00 (selaras)"
                    Text(
                        text = basisStr,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                        color = if (kotlin.math.abs(snapshot.basisOffsetUsd) > 0.05) BullionGold else EmeraldBuy,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    snapshot.feedHealthList.forEach { fh ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(ElevatedGraphite)
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(fh.name, style = MaterialTheme.typography.bodySmall, color = InkPrimary, fontWeight = FontWeight.Medium)
                                Text(
                                    text = fh.lastError ?: fh.role,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (fh.lastError != null) CrimsonSell else InkTertiary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (fh.latencyMs > 0L) {
                                    Text(
                                        text = "${fh.latencyMs}ms",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                        color = InkSecondary
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                }
                                StatusPill(
                                    text = when {
                                        fh.isActive -> "AKTIF"
                                        fh.isHealthy -> "SIAP"
                                        else -> "WAIT"
                                    },
                                    color = when {
                                        fh.isActive -> EmeraldBuy
                                        fh.isHealthy -> IceCyan
                                        else -> AmberGate
                                    },
                                    bgColor = when {
                                        fh.isActive -> EmeraldDim
                                        fh.isHealthy -> GoldContainer
                                        else -> AmberDim
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(8.dp)) }
    }
}

@Composable
private fun RegimeMatrixCell(
    title: String,
    cond: String,
    sub: String,
    isActive: Boolean,
    color: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = if (isActive) color.copy(alpha = 0.16f) else ElevatedGraphite,
        border = BorderStroke(if (isActive) 1.5.dp else 1.dp, if (isActive) color else HairlineBorder)
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isActive) color else InkPrimary,
                    fontWeight = FontWeight.Bold
                )
                if (isActive) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(color)
                    )
                }
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(cond, style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont), color = InkTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, style = MaterialTheme.typography.labelSmall, color = InkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}