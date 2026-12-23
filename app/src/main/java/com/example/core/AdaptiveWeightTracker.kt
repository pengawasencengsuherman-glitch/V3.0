package com.example.core

import androidx.compose.runtime.Immutable
import org.json.JSONObject
import java.util.Locale
import kotlin.math.exp

@Immutable
data class EnginePerfStat(
    val wins: Int = 0,
    val losses: Int = 0,
    val breakevens: Int = 0,
    val netR: Double = 0.0
) {
    val totalDecisive: Int get() = wins + losses
    val totalAll: Int get() = wins + losses + breakevens
    val expectancyR: Double get() = if (totalAll > 0) netR / totalAll else 0.0

    /**
     * Bounded Multiplicative-Weights multiplier in [0.55, 1.45].
     * Stays neutral (1.00) until at least 3 decisive shadow trades exist for this engine.
     */
    fun weightMultiplier(): Double {
        if (totalDecisive < 3) return 1.0
        val winRate = wins.toDouble() / totalDecisive.toDouble()
        val sampleRamp = (totalDecisive / 12.0).coerceIn(0.25, 1.0)
        val signal = ((winRate - 0.45) * 1.4 + expectancyR * 0.45) * sampleRamp
        return exp(signal.coerceIn(-0.6, 0.4)).coerceIn(0.55, 1.45)
    }
}

/**
 * Online lightweight adaptive weighting across all 6 orthogonal engines.
 * Zero external servers, zero heavy ML libraries — pure Bayesian/multiplicative feedback.
 */
object AdaptiveWeightTracker {
    val ENGINE_IDS = listOf("ZF", "APEX", "STRAT", "PULSE", "MACRO", "SPECTRA")

    fun emptyMap(): Map<String, EnginePerfStat> = ENGINE_IDS.associateWith { EnginePerfStat() }

    fun recordOutcome(
        current: Map<String, EnginePerfStat>,
        participatingEngines: Set<String>,
        realizedR: Double
    ): Map<String, EnginePerfStat> {
        val next = current.toMutableMap()
        ENGINE_IDS.forEach { id ->
            if (id in participatingEngines) {
                val old = next[id] ?: EnginePerfStat()
                next[id] = when {
                    realizedR > 0.05 -> old.copy(wins = old.wins + 1, netR = old.netR + realizedR)
                    realizedR < -0.05 -> old.copy(losses = old.losses + 1, netR = old.netR + realizedR)
                    else -> old.copy(breakevens = old.breakevens + 1)
                }
            }
        }
        return next
    }

    fun multipliers(stats: Map<String, EnginePerfStat>): Map<String, Double> =
        ENGINE_IDS.associateWith { id -> (stats[id] ?: EnginePerfStat()).weightMultiplier() }

    fun formatSummary(stats: Map<String, EnginePerfStat>): String {
        val totalAny = stats.values.any { it.totalDecisive >= 3 }
        if (!totalAny) {
            return "Bobot adaptif: 1.00× netral (kalibrasi aktif setelah ≥3 shadow/mesin)."
        }
        return ENGINE_IDS.joinToString(" · ") { id ->
            val short = when (id) {
                "APEX" -> "APX"
                "STRAT" -> "STR"
                "PULSE" -> "PLS"
                "MACRO" -> "MAC"
                "SPECTRA" -> "SPC"
                else -> "ZF"
            }
            val m = (stats[id] ?: EnginePerfStat()).weightMultiplier()
            String.format(Locale.US, "%s %.2f×", short, m)
        }
    }

    fun serialize(stats: Map<String, EnginePerfStat>): String {
        val root = JSONObject()
        ENGINE_IDS.forEach { id ->
            val s = stats[id] ?: EnginePerfStat()
            root.put(
                id,
                JSONObject()
                    .put("w", s.wins)
                    .put("l", s.losses)
                    .put("b", s.breakevens)
                    .put("r", if (s.netR.isFinite()) s.netR else 0.0)
            )
        }
        return root.toString()
    }

    fun deserialize(raw: String?): Map<String, EnginePerfStat> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val root = JSONObject(raw)
            ENGINE_IDS.associateWith { id ->
                val obj = root.optJSONObject(id)
                if (obj == null) EnginePerfStat()
                else EnginePerfStat(
                    wins = obj.optInt("w", 0).coerceAtLeast(0),
                    losses = obj.optInt("l", 0).coerceAtLeast(0),
                    breakevens = obj.optInt("b", 0).coerceAtLeast(0),
                    netR = obj.optDouble("r", 0.0).let { if (it.isFinite()) it else 0.0 }
                )
            }
        }.getOrDefault(emptyMap())
    }
}