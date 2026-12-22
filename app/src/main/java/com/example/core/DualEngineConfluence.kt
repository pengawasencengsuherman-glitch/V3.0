package com.example.core

import androidx.compose.runtime.Immutable

enum class ConfluenceStatus(val label: String, val shortLabel: String) {
    CONFLUENCE_BUY("KONFLUENSI GANDA · BUY", "SEARAH BUY"),
    CONFLUENCE_SELL("KONFLUENSI GANDA · SELL", "SEARAH SELL"),
    CONFLICT("ARAH BERLAWANAN", "KONFLIK"),
    ALIGNED_BIAS_WAIT("BIAS SEARAH (TUNGGU TRIGGER ZF)", "BIAS SEARAH"),
    SINGLE_MAIN("SINYAL ZF-CORE SAJA", "ZF SAJA"),
    SINGLE_COMPANION("SINYAL APEX-Q SAJA", "APEX SAJA"),
    NEUTRAL_WAIT("MENUNGGU SINYAL", "NETRAL")
}

@Immutable
data class DualEngineComparison(
    val status: ConfluenceStatus = ConfluenceStatus.NEUTRAL_WAIT,
    val direction: SignalDirection? = null,
    val pairIdempotencyKey: String? = null,
    val mainLabel: String = "MENUNGGU",
    val companionLabel: String = "NETRAL",
    val summary: String = "Membandingkan ZF-Core V3.0 dan APEX-Q V1 secara independen."
) {
    val isStrongConfluence: Boolean
        get() = status == ConfluenceStatus.CONFLUENCE_BUY || status == ConfluenceStatus.CONFLUENCE_SELL
}

object DualEngineConfluence {

    fun compare(
        mainSignal: TradingSignal?,
        mainHtfBias: String,
        companion: ApexQuantSignal?
    ): DualEngineComparison {
        val mainDir = mainSignal?.direction
        val compDir = when {
            companion == null || !companion.isActionable -> null
            companion.direction == ApexDirection.BUY -> SignalDirection.BUY
            companion.direction == ApexDirection.SELL -> SignalDirection.SELL
            else -> null
        }

        val mainText = mainSignal?.let { "${it.direction.label} (${it.playbook.code})" } ?: "HTF $mainHtfBias"
        val compText = companion?.let {
            if (it.direction == ApexDirection.NEUTRAL) "NETRAL (${it.convictionPct}%)"
            else "${it.direction.label} (${it.convictionPct}%)"
        } ?: "OFFLINE"

        return when {
            // Exact actionable signal alignment (triggers SPECIAL notification!)
            mainDir != null && compDir != null && mainDir == compDir -> {
                val status = if (mainDir == SignalDirection.BUY) {
                    ConfluenceStatus.CONFLUENCE_BUY
                } else {
                    ConfluenceStatus.CONFLUENCE_SELL
                }
                DualEngineComparison(
                    status = status,
                    direction = mainDir,
                    pairIdempotencyKey = "${mainSignal.idempotencyKey}|${companion!!.idempotencyKey}",
                    mainLabel = mainText,
                    companionLabel = compText,
                    summary = "ZF-Core V3 (${mainSignal.playbook.code}) & APEX-Q V1 (${companion.convictionPct}%) SEARAH ${mainDir.label}!"
                )
            }

            // Direct conflict
            mainDir != null && compDir != null && mainDir != compDir -> {
                DualEngineComparison(
                    status = ConfluenceStatus.CONFLICT,
                    direction = null,
                    pairIdempotencyKey = null,
                    mainLabel = mainText,
                    companionLabel = compText,
                    summary = "Peringatan: ZF-Core ${mainDir.label} berlawanan dengan APEX-Q ${compDir.label}. Pertimbangkan skip/pangkas risiko."
                )
            }

            // Single main signal
            mainDir != null -> DualEngineComparison(
                status = ConfluenceStatus.SINGLE_MAIN,
                direction = mainDir,
                pairIdempotencyKey = null,
                mainLabel = mainText,
                companionLabel = compText,
                summary = "Hanya ZF-Core V3 memicu ${mainDir.label}; APEX-Q belum terkonfirmasi."
            )

            // Single companion actionable signal
            compDir != null -> {
                val htfAligned = (compDir == SignalDirection.BUY && mainHtfBias == "BULLISH") ||
                    (compDir == SignalDirection.SELL && mainHtfBias == "BEARISH")
                DualEngineComparison(
                    status = if (htfAligned) ConfluenceStatus.ALIGNED_BIAS_WAIT else ConfluenceStatus.SINGLE_COMPANION,
                    direction = compDir,
                    pairIdempotencyKey = null,
                    mainLabel = mainText,
                    companionLabel = compText,
                    summary = if (htfAligned) {
                        "APEX-Q ${compDir.label} selaras dengan bias HTF ZF ($mainHtfBias); tunggu trigger Playbook ZF."
                    } else {
                        "Hanya APEX-Q V1 yang aktif ${compDir.label} (${companion?.convictionPct ?: 0}%)."
                    }
                )
            }

            else -> DualEngineComparison(
                status = ConfluenceStatus.NEUTRAL_WAIT,
                direction = null,
                pairIdempotencyKey = null,
                mainLabel = mainText,
                companionLabel = compText,
                summary = "Kedua mesin belum mengeluarkan sinyal konfluen aktif."
            )
        }
    }
}
