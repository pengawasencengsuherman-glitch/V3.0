package com.example.core

import androidx.compose.runtime.Immutable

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
    val agreementCount: Int = 0,
    val totalEngines: Int = 4,
    val summary: String = "Membandingkan 4 mesin independen: ZF-Core, APEX-Q, STRAT-X, dan PULSE-V."
) {
    val isStrongConfluence: Boolean
        get() = status == ConfluenceStatus.CONFLUENCE_BUY || status == ConfluenceStatus.CONFLUENCE_SELL

    val isTripleConfluence: Boolean
        get() = isStrongConfluence && agreementCount >= 3

    val isQuadConfluence: Boolean
        get() = isStrongConfluence && agreementCount >= 4
}

object DualEngineConfluence {

    fun compare(
        mainSignal: TradingSignal?,
        mainHtfBias: String,
        companion: ApexQuantSignal?,
        thirdEngine: StratStructSignal? = null,
        fourthEngine: PulseVolSignal? = null
    ): DualEngineComparison {
        val mainDir = mainSignal?.direction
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

        data class EngineVote(val name: String, val dir: SignalDirection, val key: String, val detail: String)
        val activeVotes = buildList {
            if (mainSignal != null) add(EngineVote("ZF-Core", mainSignal.direction, mainSignal.idempotencyKey, "PB ${mainSignal.playbook.code}"))
            if (companion != null && apexDir != null) add(EngineVote("APEX-Q", apexDir, companion.idempotencyKey, "${companion.convictionPct}%"))
            if (thirdEngine != null && stratDir != null) add(EngineVote("STRAT-X", stratDir, thirdEngine.idempotencyKey, "${thirdEngine.convictionPct}%"))
            if (fourthEngine != null && pulseDir != null) add(EngineVote("PULSE-V", pulseDir, fourthEngine.idempotencyKey, "${fourthEngine.convictionPct}%"))
        }

        val buyVotes = activeVotes.count { it.dir == SignalDirection.BUY }
        val sellVotes = activeVotes.count { it.dir == SignalDirection.SELL }
        val totalPresent = when {
            fourthEngine != null -> 4
            thirdEngine != null -> 3
            else -> 2
        }

        val hasDirectConflict = buyVotes > 0 && sellVotes > 0

        return when {
            // Direct conflict takes priority for safety (unless overwhelmed? No, keep strict safety!)
            hasDirectConflict -> DualEngineComparison(
                status = ConfluenceStatus.CONFLICT,
                direction = null,
                pairIdempotencyKey = null,
                mainLabel = mainText,
                companionLabel = apexText,
                stratLabel = stratText,
                pulseLabel = pulseText,
                agreementCount = maxOf(buyVotes, sellVotes),
                totalEngines = totalPresent,
                summary = "Peringatan Konflik: $buyVotes mesin BUY vs $sellVotes mesin SELL. Hindari entry sampai arah sepakat."
            )

            // 4/4 PERFECT SUPER CONFLUENCE
            activeVotes.size == 4 -> {
                val dir = activeVotes.first().dir
                val status = if (dir == SignalDirection.BUY) ConfluenceStatus.CONFLUENCE_BUY else ConfluenceStatus.CONFLUENCE_SELL
                val pairKey = activeVotes.joinToString("|") { it.key }
                DualEngineComparison(
                    status = status,
                    direction = dir,
                    pairIdempotencyKey = pairKey,
                    mainLabel = mainText,
                    companionLabel = apexText,
                    stratLabel = stratText,
                    pulseLabel = pulseText,
                    agreementCount = 4,
                    totalEngines = 4,
                    summary = "SEMPURNA 4/4! ZF-Core, APEX-Q, STRAT-X, & PULSE-V SEMUA SEPAKAT ${dir.label}!"
                )
            }

            // 3/N SUPER KUAT (any 3 agreeing engines with zero opposite votes)
            activeVotes.size == 3 -> {
                val dir = activeVotes.first().dir
                val status = if (dir == SignalDirection.BUY) ConfluenceStatus.CONFLUENCE_BUY else ConfluenceStatus.CONFLUENCE_SELL
                val names = activeVotes.joinToString(", ") { "${it.name} (${it.detail})" }
                val prefix = if (mainSignal != null) "SUPER3" else "COMP3"
                DualEngineComparison(
                    status = status,
                    direction = dir,
                    pairIdempotencyKey = "$prefix|${activeVotes.joinToString("|") { it.key }}",
                    mainLabel = mainText,
                    companionLabel = apexText,
                    stratLabel = stratText,
                    pulseLabel = pulseText,
                    agreementCount = 3,
                    totalEngines = totalPresent,
                    summary = "SUPER KUAT 3/$totalPresent! $names sepakat ${dir.label}."
                )
            }

            // 2/N KUAT (ZF + 1 companion OR any 2 independent companions agreeing)
            activeVotes.size == 2 -> {
                val dir = activeVotes.first().dir
                val status = if (dir == SignalDirection.BUY) ConfluenceStatus.CONFLUENCE_BUY else ConfluenceStatus.CONFLUENCE_SELL
                val names = activeVotes.joinToString(" & ") { "${it.name} (${it.detail})" }
                val prefix = if (mainSignal != null) "ZF2" else "COMP2"
                DualEngineComparison(
                    status = status,
                    direction = dir,
                    pairIdempotencyKey = "$prefix|${activeVotes.joinToString("|") { it.key }}",
                    mainLabel = mainText,
                    companionLabel = apexText,
                    stratLabel = stratText,
                    pulseLabel = pulseText,
                    agreementCount = 2,
                    totalEngines = totalPresent,
                    summary = "SEARAH 2/$totalPresent! $names sepakat ${dir.label}."
                )
            }

            // Single main signal (ZF-Core only)
            activeVotes.size == 1 && mainSignal != null -> DualEngineComparison(
                status = ConfluenceStatus.SINGLE_MAIN,
                direction = mainSignal.direction,
                pairIdempotencyKey = null,
                mainLabel = mainText,
                companionLabel = apexText,
                stratLabel = stratText,
                pulseLabel = pulseText,
                agreementCount = 1,
                totalEngines = totalPresent,
                summary = "Baru ZF-Core (${mainSignal.playbook.code}) aktif ${mainSignal.direction.label}. Pendamping belum mengonfirmasi (risiko kecil)."
            )

            // Single companion matching HTF bias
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
                    agreementCount = 1,
                    totalEngines = totalPresent,
                    summary = "${lead.name} (${lead.detail}) searah HTF $mainHtfBias. Menunggu konfirmasi mesin lain."
                )
            }

            // Single companion alone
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
                    agreementCount = 1,
                    totalEngines = totalPresent,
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
                agreementCount = 0,
                totalEngines = totalPresent,
                summary = "Ke-$totalPresent mesin belum menunjukkan konfirmasi entry searah."
            )
        }
    }
}
