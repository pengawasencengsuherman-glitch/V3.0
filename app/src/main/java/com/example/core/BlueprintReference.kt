package com.example.core

data class BlueprintChapterSummary(
    val number: String,
    val title: String,
    val status: String,
    val summary: String
)

object BlueprintReference {
    val chapters = listOf(
        BlueprintChapterSummary("Bab 1", "Mikrostruktur OTC & Hierarki MTF", "Diperkeras", "Hierarki HTF (H4/H1 bias EMA50/200) → MTF (M15 VWAP & rezim) → LTF (trigger sweep/retest). Proksi volume COMEX GC=F."),
        BlueprintChapterSummary("Bab 2", "Execution Realism & DST-Aware", "Diperkeras", "Spread ≤ 0.15×ATR_M5 & ≤ 2.5×Median sesi. Rollover blackout terkunci ke America/New_York (16:50–18:15 ET) otomatis EST/EDT."),
        BlueprintChapterSummary("Bab 3", "Matematika Adaptif ZF-Core V3.0", "Revisi Mayor", "S_raw = V_ratio × |z_drift| tanpa clip(); S_norm = tanh(S_raw / P90). Matriks 2×2 ADX/ER dengan histeresis 3 bar & koreksi deselerasi momentum."),
        BlueprintChapterSummary("Bab 4", "Playbook Eksekusi A–D", "Diperkeras", "Trigger numerik deterministik, TTL pending order, Net RR bersih ≥ 1.35R pasca-biaya, anti-chasing & anti-martingale."),
        BlueprintChapterSummary("Bab 5", "Volatility Parity Lot Sizing", "Revisi Mayor", "Hukum tunggal invers risiko: Normal ≤1%, Moderat ≤0.5%, Defensif ≤0.25%, Fracture ≥P95 = 0%. Lot selalu dibulatkan ke bawah."),
        BlueprintChapterSummary("Bab 6", "Exit Cerdas, MAE/MFE & Time-Stop", "Diperkeras", "TP1 50% pada 1.5–2.0R lalu BE+cost. Time-Stop default 8 bar M15 (6 bar Playbook C) bila MFE < +0.5R."),
        BlueprintChapterSummary("Bab 7", "Mode Dingin & Failsafe Teknis", "Diperkeras", "Lock Daily −2%, Weekly −5%, Monthly −10%. Cooldown 30–60 mnt + 3 bar stabil. Stale-tick >5 dtk & NTP <250 ms."),
        BlueprintChapterSummary("Bab 8", "Arsitektur Data & Archival Vault", "Baru V3.0", "State Machine 6 status, checksum SHA-256 anti-korupsi, Active Memory ≥ 120 sesi di Room lokal."),
        BlueprintChapterSummary("Bab 9", "Anti-Overfitting & Resonance Alert", "Diperkeras", "Uji Monte Carlo ≥1.000 permutasi, 2× Cost Stress Test PF >1.20, Max DD P95 ≤15%, Resonance Z ≤ −2.0 pada N≥20 trade."),
        BlueprintChapterSummary("Bab 10", "Karantina Legacy V16.x", "Baru V3.0", "Memensiunkan sizing V16.0 >0.8 = volume besar, Decay_t integral salah dimensi, d²P/dt²=0 reversal, dan istilah fiktif.")
    )

    val retiredItems = listOf(
        "V16.0 Bab 5.3: ZF-Score > 0.8 = Volume Besar → DIBATALKAN (berbahaya, diganti Inverse Sizing).",
        "V2.0 clip(x, 0, 1) & k tidak terdefinisi → DIGANTI S_raw unclamped & tanh(S_raw / P90).",
        "V16.0 Bab 4.2: Decay_t integral (%·hari) → DIGANTI StressImpulse eksponensial diskret (α=0.85).",
        "V16.0 Bab 4.4: d²P/dt² = 0 sinyal pasti balik → DIKOREKSI menjadi peringatan deselerasi.",
        "V2.0 Rollover statis 04:00–05:30 WIB → DIGANTI 16:50–18:15 America/New_York (DST-aware).",
        "V16.3-AUTO pruning 30 hari → DINAIKKAN menjadi Active Memory ≥ 120 sesi."
    )
}
