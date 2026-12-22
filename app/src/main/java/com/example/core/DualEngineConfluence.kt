package com.example.core

import androidx.compose.runtime.Immutable

enum class ConfluenceStatus(val label: String, val shortLabel: String) {
    CONFLUENCE_BUY("KONFLUENSI GANDA · BUY", "SEARAH BUY"),
    CONFLUENCE_SELL("KONFLUENSI GANDA · SELL", "SEARAH SELL"),
    CONFLICT("ARAH BERLAWANAN", "KONFLIK"),
    ALIGNED_BIAS_WAIT("BIAS SEARAH (TUNGGU TRIGGER ZF)", "BIAS SEARAH"),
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
    val agreementCount: Int = 0,
    val totalEngines: Int = 3,
    val summary: String = "Membandingkan ZF-Core V3.0, APEX-Q V1, dan STRAT-X V1 secara independen."
) {
    val isStrongConfluence: Boolean
        get() = status == ConfluenceStatus.CONFLUENCE_BUY || status == ConfluenceStatus.CONFLUENCE_SELL

    val isTripleConfluence: Boolean
        get() = isStrongConfluence && agreementCount >= 3
}

object DualEngineConfluence {

    fun compare(
        mainSignal: TradingSignal?,
        mainHtfBias: String,
        companion: ApexQuantSignal?,
        thirdEngine: StratStructSignal? = null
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

        val mainText = mainSignal?.let { "${it.direction.label} (${it.playbook.code})" } ?: "HTF $mainHtfBias"
        val apexText = companion?.let {
            if (it.direction == ApexDirection.NEUTRAL) "NETRAL (${it.convictionPct}%)"
            else "${it.direction.label} (${it.convictionPct}%)"
        } ?: "OFFLINE"
        val stratText = thirdEngine?.let {
            if (it.direction == ApexDirection.NEUTRAL) "NETRAL (${it.convictionPct}%)"
            else "${it.direction.label} (${it.convictionPct}%)"
        } ?: "OFFLINE"

        val buyVotes = listOfNotNull(mainDir, apexDir, stratDir).count { it == SignalDirection.BUY }
        val sellVotes = listOfNotNull(mainDir, apexDir, stratDir).count { it == SignalDirection.SELL }
        val hasDirectConflict = buyVotes > 0 && sellVotes > 0

        val totalPresent = if (thirdEngine != null) 3 else 2

        return when {
            // 3/3 Super Confluence (ZF-Core + APEX-Q + STRAT-X all actionable & aligned!)
            mainDir != null && apexDir == mainDir && stratDir == mainDir -> {
                val status = if (mainDir == SignalDirection.BUY) ConfluenceStatus.CONFLUENCE_BUY else ConfluenceStatus.CONFLUENCE_SELL
                DualEngineComparison(
                    status = status,
                    direction = mainDir,
                    pairIdempotencyKey = "${mainSignal.idempotencyKey}|${companion!!.idempotencyKey}|${thirdEngine!!.idempotencyKey}",
                    mainLabel = mainText,
                    companionLabel = apexText,
                    stratLabel = stratText,
                    agreementCount = 3,
                    totalEngines = 3,
                    summary = "SUPER KUAT 3/3! ZF-Core (${mainSignal.playbook.code}), APEX-Q (${companion.convictionPct}%), & STRAT-X (${thirdEngine.convictionPct}%) SEPAKAT ${mainDir.label}!"
                )
            }

            // Direct conflict between any active engines
            hasDirectConflict -> DualEngineComparison(
                status = ConfluenceStatus.CONFLICT,
                direction = null,
                pairIdempotencyKey = null,
                mainLabel = mainText,
                companionLabel = apexText,
                stratLabel = stratText,
                agreementCount = maxOf(buyVotes, sellVotes),
                totalEngines = totalPresent,
                summary = "Peringatan Konflik: ${buyVotes} mesin BUY vs ${sellVotes} mesin SELL. Sebaiknya hindari entry sampai searah."
            )

            // 2/3 or 2/2 Strong Confluence (ZF-Core aligned with at least one companion)
            mainDir != null && (apexDir == mainDir || stratDir == mainDir) -> {
                val status = if (mainDir == SignalDirection.BUY) ConfluenceStatus.CONFLUENCE_BUY else ConfluenceStatus.CONFLUENCE_SELL
                val partnerKey = if (apexDir == mainDir) companion!!.idempotencyKey else thirdEngine!!.idempotencyKey
                val partnerName = if (apexDir == mainDir) "APEX-Q (${companion!!.convictionPct}%)" else "STRAT-X (${thirdEngine!!.convictionPct}%)"
                DualEngineComparison(
                    status = status,
                    direction = mainDir,
                    pairIdempotencyKey = "${mainSignal.idempotencyKey}|$partnerKey",
                    mainLabel = mainText,
                    companionLabel = apexText,
                    stratLabel = stratText,
                    agreementCount = 2,
                    totalEngines = totalPresent,
                    summary = "SEARAH 2/$totalPresent! ZF-Core (${mainSignal.playbook.code}) & $partnerName sepakat ${mainDir.label}."
                )
            }

            // Single main signal (ZF-Core only)
            mainDir != null -> DualEngineComparison(
                status = ConfluenceStatus.SINGLE_MAIN,
                direction = mainDir,
                pairIdempotencyKey = null,
                mainLabel = mainText,
                companionLabel = apexText,
                stratLabel = stratText,
                agreementCount = 1,
                totalEngines = totalPresent,
                summary = "Hanya ZF-Core (${mainSignal.playbook.code}) aktif ${mainDir.label}. Pendamping belum mengonfirmasi (gunakan risiko lebih kecil)."
            )

            // Both companions aligned without ZF trigger yet
            apexDir != null && stratDir == apexDir -> DualEngineComparison(
                status = ConfluenceStatus.ALIGNED_BIAS_WAIT,
                direction = apexDir,
                pairIdempotencyKey = null,
                mainLabel = mainText,
                companionLabel = apexText,
                stratLabel = stratText,
                agreementCount = 2,
                totalEngines = 3,
                summary = "APEX-Q & STRAT-X sepakat ${apexDir.label}! Menunggu trigger entry ZF-Core V3.0."
            )

            // Single companion + matching HTF bias
            (apexDir != null && ((apexDir == SignalDirection.BUY && mainHtfBias == "BULLISH") || (apexDir == SignalDirection.SELL && mainHtfBias == "BEARISH"))) ||
                (stratDir != null && ((stratDir == SignalDirection.BUY && mainHtfBias == "BULLISH") || (stratDir == SignalDirection.SELL && mainHtfBias == "BEARISH"))) -> {
                val leadDir = apexDir ?: stratDir!!
                val leadName = if (apexDir != null) "APEX-Q (${companion!!.convictionPct}%)" else "STRAT-X (${thirdEngine!!.convictionPct}%)"
                DualEngineComparison(
                    status = ConfluenceStatus.ALIGNED_BIAS_WAIT,
                    direction = leadDir,
                    pairIdempotencyKey = null,
                    mainLabel = mainText,
                    companionLabel = apexText,
                    stratLabel = stratText,
                    agreementCount = 1,
                    totalEngines = totalPresent,
                    summary = "$leadName searah HTF $mainHtfBias. Menunggu konfirmasi trigger Playbook ZF-Core."
                )
            }

            // Companion active alone
            apexDir != null || stratDir != null -> {
                val leadDir = apexDir ?: stratDir!!
                val leadName = if (apexDir != null) "APEX-Q (${companion!!.convictionPct}%)" else "STRAT-X (${thirdEngine!!.convictionPct}%)"
                DualEngineComparison(
                    status = ConfluenceStatus.SINGLE_COMPANION,
                    direction = leadDir,
                    pairIdempotencyKey = null,
                    mainLabel = mainText,
                    companionLabel = apexText,
                    stratLabel = stratText,
                    agreementCount = 1,
                    totalEngines = totalPresent,
                    summary = "$leadName mendeteksi ${leadDir.label} secara mandiri, menunggu validasi mesin lain."
                )
            }

            else -> DualEngineComparison(
                status = ConfluenceStatus.NEUTRAL_WAIT,
                direction = null,
                pairIdempotencyKey = null,
                mainLabel = mainText,
                companionLabel = apexText,
                stratLabel = stratText,
                agreementCount = 0,
                totalEngines = totalPresent,
                summary = "Ketiga mesin belum menunjukkan konfirmasi entry searah."
            )
        }
    }
}
