package com.example.core

import androidx.compose.runtime.Immutable
import kotlin.math.roundToInt

enum class ConfluenceStatus(val label: String, val shortLabel: String) {
    CONFLUENCE_BUY("KONFLUENSI SEARAH · BUY", "SEARAH BUY"),
    CONFLUENCE_SELL("KONFLUENSI SEARAH · SELL", "SEARAH SELL"),
    CONFLICT("ARAH BERLAWANAN", "KONFLIK"),
    ALIGNED_BIAS_WAIT("BIAS SEARAH (TUNGGU KONFIRMASI)", "BIAS SEARAH"),
    SINGLE_MAIN("SINYAL ZF-CORE SAJA", "ZF SAJA"),
    SINGLE_COMPANION("SINYAL PENDAMPING SAJA", "PENDAMPING"),
    NEUTRAL_WAIT("MENUNGGU SINYAL", "NETRAL")
}

@Immutable
data class DualEngineComparison(
    val status: ConfluenceStatus = ConfluenceStatus.NEUTRAL_WAIT,
    val direction: SignalDirection? = null,
    val pairIdempotencyKey: String? = null,
    val mainLabel: String = "MENUNGGU",
    val companionLabel: String = "NETRAL",
    val stratLabel: String = "NETRAL",
    val pulseLabel: String = "NETRAL",
    val macroLabel: String = "NETRAL",
    val spectraLabel: String = "NETRAL",
    val agreementCount: Int = 0,
    val totalEngines: Int = 6,
    val weightedConfidencePct: Int = 0,
    val summary: String = "Membandingkan 6 mesin ortogonal: ZF-Core, APEX-Q, STRAT-X, PULSE-V, MACRO-X, dan SPECTRA-Z."
) {
    val isStrongConfluence: Boolean
        get() = status == ConfluenceStatus.CONFLUENCE_BUY || status == ConfluenceStatus.CONFLUENCE_SELL

    val isTripleConfluence: Boolean
        get() = isStrongConfluence && agreementCount >= 3

    val isQuadConfluence: Boolean
        get() = isStrongConfluence && agreementCount >= 4

    val isPentaConfluence: Boolean
        get() = isStrongConfluence && agreementCount >= 5

    val isHexaConfluence: Boolean
        get() = isStrongConfluence && agreementCount >= 6
}

object DualEngineConfluence {

    fun compare(
        mainSignal: TradingSignal?,
        mainHtfBias: String,
        companion: ApexQuantSignal?,
        thirdEngine: StratStructSignal? = null,
        fourthEngine: PulseVolSignal? = null,
        fifthEngine: MacroEngineSignal? = null,
        regime: MarketRegime = MarketRegime.TRANSITION,
        adaptiveMultipliers: Map<String, Double> = emptyMap(),
        sixthEngine: SpectraQuantSignal? = null
    ): DualEngineComparison {
        val apexDir = when {
            companion == null || !companion.isActionable -> null
            companion.direction == ApexDirection.BUY -> SignalDirection.BUY
            companion.direction == ApexDirection.SELL -> SignalDirection.SELL
            else -> null
        }
        val stratDir = when {
            thirdEngine == null || !thirdEngine.isActionable -> null
            thirdEngine.direction == ApexDirection.BUY -> SignalDirection.BUY
            thirdEngine.direction == ApexDirection.SELL -> SignalDirection.SELL
            else -> null
        }
        val pulseDir = when {
            fourthEngine == null || !fourthEngine.isActionable -> null
            fourthEngine.direction == ApexDirection.BUY -> SignalDirection.BUY
            fourthEngine.direction == ApexDirection.SELL -> SignalDirection.SELL
            else -> null
        }
        val macroOnline = fifthEngine != null &&
            !fifthEngine.summary.startsWith("MACRO-X menunggu data", ignoreCase = true)
        val macroDir = when {
            !macroOnline || fifthEngine == null || !fifthEngine.isActionable -> null
            fifthEngine.direction == ApexDirection.BUY -> SignalDirection.BUY
            fifthEngine.direction == ApexDirection.SELL -> SignalDirection.SELL
            else -> null
        }
        val spectraDir = when {
            sixthEngine == null || !sixthEngine.isActionable -> null
            sixthEngine.direction == ApexDirection.BUY -> SignalDirection.BUY
            sixthEngine.direction == ApexDirection.SELL -> SignalDirection.SELL
            else -> null
        }

        // Mixture-of-Experts weights adapted by market regime AND online adaptive performance feedback
        val baseWeights = when (regime) {
            MarketRegime.TRENDING -> doubleArrayOf(0.20, 0.20, 0.17, 0.13, 0.13, 0.17)
            MarketRegime.RANGING -> doubleArrayOf(0.27, 0.12, 0.15, 0.13, 0.16, 0.17)
            MarketRegime.EARLY_EXPANSION -> doubleArrayOf(0.19, 0.19, 0.15, 0.20, 0.11, 0.16)
            MarketRegime.CHOPPY -> doubleArrayOf(0.26, 0.12, 0.14, 0.12, 0.22, 0.14)
            MarketRegime.TRANSITION -> doubleArrayOf(0.20, 0.17, 0.17, 0.15, 0.15, 0.16)
        }
        val wZf = baseWeights[0] * (adaptiveMultipliers["ZF"] ?: 1.0).coerceIn(0.55, 1.45)
        val wApex = baseWeights[1] * (adaptiveMultipliers["APEX"] ?: 1.0).coerceIn(0.55, 1.45)
        val wStrat = baseWeights[2] * (adaptiveMultipliers["STRAT"] ?: 1.0).coerceIn(0.55, 1.45)
        val wPulse = baseWeights[3] * (adaptiveMultipliers["PULSE"] ?: 1.0).coerceIn(0.55, 1.45)
        val wMacro = baseWeights[4] * (adaptiveMultipliers["MACRO"] ?: 1.0).coerceIn(0.55, 1.45)
        val wSpectra = baseWeights[5] * (adaptiveMultipliers["SPECTRA"] ?: 1.0).coerceIn(0.55, 1.45)

        val mainText = mainSignal?.let { "${it.direction.label} (${it.playbook.code})" } ?: "HTF $mainHtfBias"
        val apexText = companion?.let {
            if (it.direction == ApexDirection.NEUTRAL) "NETRAL (${it.convictionPct}%)"
            else "${it.direction.label} (${it.convictionPct}%)"
        } ?: "OFFLINE"
        val stratText = thirdEngine?.let {
            if (it.direction == ApexDirection.NEUTRAL) "NETRAL (${it.convictionPct}%)"
            else "${it.direction.label} (${it.convictionPct}%)"
        } ?: "OFFLINE"
        val pulseText = fourthEngine?.let {
            if (it.direction == ApexDirection.NEUTRAL) "NETRAL (${it.convictionPct}%)"
            else "${it.direction.label} (${it.convictionPct}%)"
        } ?: "OFFLINE"
        val macroText = if (!macroOnline) {
            "OFFLINE"
        } else {
            fifthEngine!!.let {
                if (it.direction == ApexDirection.NEUTRAL) "NETRAL (${it.convictionPct}%)"
                else "${it.direction.label} (${it.convictionPct}%)"
            }
        }
        val spectraText = sixthEngine?.let {
            if (it.direction == ApexDirection.NEUTRAL) "NETRAL (${it.convictionPct}%)"
            else "${it.direction.label} (${it.convictionPct}%)"
        } ?: "OFFLINE"

        data class EngineVote(val name: String, val dir: SignalDirection, val key: String, val detail: String, val weight: Double)
        val activeVotes = buildList {
            if (mainSignal != null) add(EngineVote("ZF-Core", mainSignal.direction, mainSignal.idempotencyKey, "PB ${mainSignal.playbook.code}", wZf))
            if (companion != null && apexDir != null) add(EngineVote("APEX-Q", apexDir, companion.idempotencyKey, "${companion.convictionPct}%", wApex))
            if (thirdEngine != null && stratDir != null) add(EngineVote("STRAT-X", stratDir, thirdEngine.idempotencyKey, "${thirdEngine.convictionPct}%", wStrat))
            if (fourthEngine != null && pulseDir != null) add(EngineVote("PULSE-V", pulseDir, fourthEngine.idempotencyKey, "${fourthEngine.convictionPct}%", wPulse))
            if (macroOnline && fifthEngine != null && macroDir != null) add(EngineVote("MACRO-X", macroDir, fifthEngine.idempotencyKey, "${fifthEngine.convictionPct}%", wMacro))
            if (sixthEngine != null && spectraDir != null) add(EngineVote("SPECTRA-Z", spectraDir, sixthEngine.idempotencyKey, "${sixthEngine.convictionPct}%", wSpectra))
        }

        val totalPresent = listOf(
            true,
            true,
            thirdEngine != null,
            fourthEngine != null,
            macroOnline,
            sixthEngine != null
        ).count { it }

        val activeWeightSum = activeVotes.sumOf { it.weight }
        val availWeightSum = listOf(
            wZf,
            wApex,
            if (thirdEngine != null) wStrat else 0.0,
            if (fourthEngine != null) wPulse else 0.0,
            if (macroOnline) wMacro else 0.0,
            if (sixthEngine != null) wSpectra else 0.0
        ).sum().coerceAtLeast(0.01)

        val buyVotes = activeVotes.count { it.dir == SignalDirection.BUY }
        val sellVotes = activeVotes.count { it.dir == SignalDirection.SELL }
        val hasDirectConflict = buyVotes > 0 && sellVotes > 0
        val weightedPct = ((activeWeightSum / availWeightSum) * 100.0).roundToInt().coerceIn(0, 100)

        return when {
            hasDirectConflict -> DualEngineComparison(
                status = ConfluenceStatus.CONFLICT,
                direction = null,
                pairIdempotencyKey = null,
                mainLabel = mainText,
                companionLabel = apexText,
                stratLabel = stratText,
                pulseLabel = pulseText,
                macroLabel = macroText,
                spectraLabel = spectraText,
                agreementCount = maxOf(buyVotes, sellVotes),
                totalEngines = totalPresent,
                weightedConfidencePct = 0,
                summary = "Peringatan Konflik: $buyVotes mesin BUY vs $sellVotes mesin SELL. Hindari entry sampai arah sepakat."
            )

            // 6/6 ABSOLUTE HEXA CONFLUENCE
            activeVotes.size == 6 -> {
                val dir = activeVotes.first().dir
                val status = if (dir == SignalDirection.BUY) ConfluenceStatus.CONFLUENCE_BUY else ConfluenceStatus.CONFLUENCE_SELL
                DualEngineComparison(
                    status = status,
                    direction = dir,
                    pairIdempotencyKey = "HEXA|${activeVotes.joinToString("|") { it.key }}",
                    mainLabel = mainText,
                    companionLabel = apexText,
                    stratLabel = stratText,
                    pulseLabel = pulseText,
                    macroLabel = macroText,
                    spectraLabel = spectraText,
                    agreementCount = 6,
                    totalEngines = 6,
                    weightedConfidencePct = weightedPct,
                    summary = "SEMPURNA MUTLAK 6/6 ($weightedPct%)! Seluruh 6 Mesin Independen + Makro SEPAKAT ${dir.label}!"
                )
            }

            // 5/N PENTA CONFLUENCE
            activeVotes.size == 5 -> {
                val dir = activeVotes.first().dir
                val status = if (dir == SignalDirection.BUY) ConfluenceStatus.CONFLUENCE_BUY else ConfluenceStatus.CONFLUENCE_SELL
                DualEngineComparison(
                    status = status,
                    direction = dir,
                    pairIdempotencyKey = "PENTA|${activeVotes.joinToString("|") { it.key }}",
                    mainLabel = mainText,
                    companionLabel = apexText,
                    stratLabel = stratText,
                    pulseLabel = pulseText,
                    macroLabel = macroText,
                    spectraLabel = spectraText,
                    agreementCount = 5,
                    totalEngines = totalPresent,
                    weightedConfidencePct = weightedPct,
                    summary = "MUTLAK 5/$totalPresent ($weightedPct%)! ${activeVotes.joinToString(", ") { it.name }} SEPAKAT ${dir.label}!"
                )
            }

            // 4/N QUAD CONFLUENCE
            activeVotes.size == 4 -> {
                val dir = activeVotes.first().dir
                val status = if (dir == SignalDirection.BUY) ConfluenceStatus.CONFLUENCE_BUY else ConfluenceStatus.CONFLUENCE_SELL
                val names = activeVotes.joinToString(", ") { it.name }
                DualEngineComparison(
                    status = status,
                    direction = dir,
                    pairIdempotencyKey = "QUAD|${activeVotes.joinToString("|") { it.key }}",
                    mainLabel = mainText,
                    companionLabel = apexText,
                    stratLabel = stratText,
                    pulseLabel = pulseText,
                    macroLabel = macroText,
                    spectraLabel = spectraText,
                    agreementCount = 4,
                    totalEngines = totalPresent,
                    weightedConfidencePct = weightedPct,
                    summary = "SUPER KUAT 4/$totalPresent ($weightedPct%)! $names sepakat ${dir.label}."
                )
            }

            // 3/N TRIPLE CONFLUENCE
            activeVotes.size == 3 -> {
                val dir = activeVotes.first().dir
                val status = if (dir == SignalDirection.BUY) ConfluenceStatus.CONFLUENCE_BUY else ConfluenceStatus.CONFLUENCE_SELL
                val names = activeVotes.joinToString(", ") { "${it.name} (${it.detail})" }
                DualEngineComparison(
                    status = status,
                    direction = dir,
                    pairIdempotencyKey = "TRI|${activeVotes.joinToString("|") { it.key }}",
                    mainLabel = mainText,
                    companionLabel = apexText,
                    stratLabel = stratText,
                    pulseLabel = pulseText,
                    macroLabel = macroText,
                    spectraLabel = spectraText,
                    agreementCount = 3,
                    totalEngines = totalPresent,
                    weightedConfidencePct = weightedPct,
                    summary = "KUAT 3/$totalPresent ($weightedPct%)! $names sepakat ${dir.label}."
                )
            }

            // 2/N ALIGNED CONFLUENCE
            activeVotes.size == 2 -> {
                val dir = activeVotes.first().dir
                val status = if (dir == SignalDirection.BUY) ConfluenceStatus.CONFLUENCE_BUY else ConfluenceStatus.CONFLUENCE_SELL
                val names = activeVotes.joinToString(" & ") { "${it.name} (${it.detail})" }
                DualEngineComparison(
                    status = status,
                    direction = dir,
                    pairIdempotencyKey = "DUO|${activeVotes.joinToString("|") { it.key }}",
                    mainLabel = mainText,
                    companionLabel = apexText,
                    stratLabel = stratText,
                    pulseLabel = pulseText,
                    macroLabel = macroText,
                    spectraLabel = spectraText,
                    agreementCount = 2,
                    totalEngines = totalPresent,
                    weightedConfidencePct = weightedPct,
                    summary = "SEARAH 2/$totalPresent ($weightedPct%)! $names sepakat ${dir.label}."
                )
            }

            activeVotes.size == 1 && mainSignal != null -> DualEngineComparison(
                status = ConfluenceStatus.SINGLE_MAIN,
                direction = mainSignal.direction,
                pairIdempotencyKey = null,
                mainLabel = mainText,
                companionLabel = apexText,
                stratLabel = stratText,
                pulseLabel = pulseText,
                macroLabel = macroText,
                spectraLabel = spectraText,
                agreementCount = 1,
                totalEngines = totalPresent,
                weightedConfidencePct = weightedPct,
                summary = "Baru ZF-Core (${mainSignal.playbook.code}) aktif ${mainSignal.direction.label}. Pendamping belum mengonfirmasi."
            )

            activeVotes.size == 1 && (
                (activeVotes.first().dir == SignalDirection.BUY && mainHtfBias == "BULLISH") ||
                    (activeVotes.first().dir == SignalDirection.SELL && mainHtfBias == "BEARISH")
                ) -> {
                val lead = activeVotes.first()
                DualEngineComparison(
                    status = ConfluenceStatus.ALIGNED_BIAS_WAIT,
                    direction = lead.dir,
                    pairIdempotencyKey = null,
                    mainLabel = mainText,
                    companionLabel = apexText,
                    stratLabel = stratText,
                    pulseLabel = pulseText,
                    macroLabel = macroText,
                    spectraLabel = spectraText,
                    agreementCount = 1,
                    totalEngines = totalPresent,
                    weightedConfidencePct = weightedPct,
                    summary = "${lead.name} (${lead.detail}) searah HTF $mainHtfBias. Menunggu konfirmasi mesin lain."
                )
            }

            activeVotes.size == 1 -> {
                val lead = activeVotes.first()
                DualEngineComparison(
                    status = ConfluenceStatus.SINGLE_COMPANION,
                    direction = lead.dir,
                    pairIdempotencyKey = null,
                    mainLabel = mainText,
                    companionLabel = apexText,
                    stratLabel = stratText,
                    pulseLabel = pulseText,
                    macroLabel = macroText,
                    spectraLabel = spectraText,
                    agreementCount = 1,
                    totalEngines = totalPresent,
                    weightedConfidencePct = weightedPct,
                    summary = "${lead.name} (${lead.detail}) mendeteksi ${lead.dir.label} mandiri, menunggu validasi mesin lain."
                )
            }

            else -> DualEngineComparison(
                status = ConfluenceStatus.NEUTRAL_WAIT,
                direction = null,
                pairIdempotencyKey = null,
                mainLabel = mainText,
                companionLabel = apexText,
                stratLabel = stratText,
                pulseLabel = pulseText,
                macroLabel = macroText,
                spectraLabel = spectraText,
                agreementCount = 0,
                totalEngines = totalPresent,
                weightedConfidencePct = 0,
                summary = "Ke-$totalPresent mesin belum menunjukkan konfirmasi entry searah."
            )
        }
    }
}