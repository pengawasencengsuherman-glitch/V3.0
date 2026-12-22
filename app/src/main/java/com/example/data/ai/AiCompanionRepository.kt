package com.example.data.ai

import androidx.compose.runtime.Immutable
import com.example.core.EngineSnapshot
import com.example.core.SignalRecapSummary
import java.util.Locale

@Immutable
data class AiInsightResult(
    val title: String,
    val body: String,
    val isPlaceholder: Boolean,
    val notice: String
)

/**
 * Optional, secondary AI companion interface decoupled from the 5 core quantitative engines.
 * Even when AI is disconnected, disabled, or quota-exhausted, the core 24/5 signal engines keep running uninterrupted.
 */
interface AiCompanionRepository {
    val isConnected: Boolean
    suspend fun reviewPerformance(recap: SignalRecapSummary): AiInsightResult
    suspend fun summarizeMacroRisk(snapshot: EngineSnapshot): AiInsightResult
}

/**
 * Placeholder implementation used when Firebase AI Logic is not enabled.
 * Clearly labels every output as a sample placeholder and reminds the user that live Gemini requires Firebase.
 */
class PlaceholderAiCompanionRepository : AiCompanionRepository {
    override val isConnected: Boolean = false

    override suspend fun reviewPerformance(recap: SignalRecapSummary): AiInsightResult {
        val sampleStats = String.format(
            Locale.US,
            "(%s: %d selesai, WR %.0f%%, Net %+.2fR)",
            recap.period.label, recap.closedCount, recap.winRatePct, recap.totalNetR
        )
        return AiInsightResult(
            title = "CONTOH · Review Jurnal AI",
            body = "Contoh keluaran placeholder $sampleStats:\n" +
                "• Fokuskan eksekusi pada Playbook dengan Profit Factor ≥ 1.20 dan disiplin geser SL ke BE saat +1.0R.\n" +
                "• Tinjau ulang jam rugi di tab Kalkulator (Backtest WIB) sebelum menambah risiko.\n" +
                "• Catatan: 5 mesin sinyal utama tetap berjalan normal 24/5 tanpa fitur AI.",
            isPlaceholder = true,
            notice = "Fitur AI membutuhkan Firebase (Firebase AI Logic). Saat ini menampilkan contoh placeholder."
        )
    }

    override suspend fun summarizeMacroRisk(snapshot: EngineSnapshot): AiInsightResult {
        val newsText = snapshot.nextHighImpactNews?.title ?: "tidak ada berita Tier-1 terdekat"
        return AiInsightResult(
            title = "CONTOH · Ringkasan Risiko Makro AI",
            body = "Contoh keluaran placeholder (sesi ${snapshot.session.label}):\n" +
                "• Agenda USD berikutnya: $newsText.\n" +
                "• Saat mendekati berita merah USD, biarkan filter gate & mode dingin melindungi akun.\n" +
                "• Catatan: Keputusan entry/SL/TP tetap murni dari 5 mesin kuantitatif.",
            isPlaceholder = true,
            notice = "Fitur AI membutuhkan Firebase (Firebase AI Logic). Saat ini menampilkan contoh placeholder."
        )
    }
}
