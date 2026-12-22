package com.example.core

import androidx.compose.runtime.Immutable

@Immutable
data class Candle(
    val timestampMs: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Double
)

enum class ChartTimeframe(val label: String, val yahooInterval: String, val binanceInterval: String, val yahooRange: String) {
    M5("M5", "5m", "5m", "1d"),
    M15("M15", "15m", "15m", "5d"),
    H1("H1", "1h", "1h", "1mo")
}

enum class FeedSource(val displayName: String, val shortLabel: String) {
    SWISSQUOTE_BBO("Swissquote MT5 BBO", "SQ-BBO"),
    GOLD_API("Gold-API Spot", "GOLD-API"),
    BINANCE_PAXG("Binance PAXG Proxy", "PAXG"),
    YAHOO_GCF("Yahoo COMEX GC=F", "GC=F"),
    CACHE("Cache Lokal Vault", "CACHE")
}

@Immutable
data class LiveQuote(
    val bid: Double,
    val ask: Double,
    val mid: Double = (bid + ask) / 2.0,
    val spreadPrice: Double = (ask - bid).coerceAtLeast(0.0),
    val quoteTimestampMs: Long,
    val receivedAtMs: Long,
    val source: FeedSource,
    val spreadProfile: String = "prime",
    val latencyMs: Long = 0L,
    val isEstimatedSpread: Boolean = false
)

@Immutable
data class MacroSnapshot(
    val dxyPrice: Double? = null,
    val dxyChangePct: Double? = null,
    val dxyCandles: List<Candle> = emptyList(),
    val xagPrice: Double? = null,
    val xagChangePct: Double? = null,
    val us10yYield: Double? = null,
    val us10yChangePct: Double? = null,
    val smtDivergence: SmtDivergenceState = SmtDivergenceState.NONE,
    val updatedAtMs: Long = 0L
)

enum class SmtDivergenceState(val label: String) {
    NONE("Selaras"),
    BEARISH_SMT("SMT Bearish (XAU gagal HH)"),
    BULLISH_SMT("SMT Bullish (XAU gagal LL)"),
    UNAVAILABLE("Data DXY belum cukup")
}

@Immutable
data class EconomicEvent(
    val title: String,
    val country: String,
    val timestampMs: Long,
    val impact: String,
    val forecast: String,
    val previous: String
) {
    val isHighImpactUsd: Boolean
        get() = country.equals("USD", ignoreCase = true) && impact.equals("High", ignoreCase = true)
}

enum class MarketSession(val label: String, val isTradable: Boolean, val description: String) {
    WEEKEND_STANDBY("TUTUP AKHIR PEKAN", false, "Pasar tutup Jum 17:00 – Min 18:00 ET"),
    ROLLOVER_BLACKOUT("ROLLOVER BLACKOUT", false, "Blokir entry baru 16:50 – 18:15 ET"),
    ASIA_ACCUMULATION("ASIA (AKUMULASI)", true, "Tandai Asian H/L; hanya Playbook C bersih"),
    LONDON_KILLZONE("LONDON KILLZONE", true, "Fokus Playbook B (Sweep) & awal tren"),
    LDN_NY_OVERLAP("LDN–NY OVERLAP", true, "Jendela utama likuiditas terdalam (A/B/D)"),
    NY_LATE_DRAIN("NY AKHIR / DRAIN", true, "Prioritas manajemen trailing & Time-Stop"),
    INTER_SESSION("TRANSISI SESI", true, "Likuiditas sedang; seleksi ketat A+")
}

enum class StressTier(val label: String, val riskCapPct: Double) {
    NORMAL("Laminar / Normal (< P50)", 1.00),
    MODERATE("Moderat / Expansion (P50–P80)", 0.50),
    DEFENSIVE("Tinggi / Defensive (P80–P95)", 0.25),
    FRACTURE("Topological Fracture (≥ P95)", 0.00)
}

enum class MarketRegime(val label: String, val shortLabel: String, val riskMultiplier: Double, val allowedPlaybooks: List<PlaybookType>) {
    TRENDING("TRENDING BERSIH", "TREND", 1.00, listOf(PlaybookType.A_TREND, PlaybookType.B_SWEEP, PlaybookType.D_BREAKOUT)),
    RANGING("RANGING BERSIH", "RANGE", 1.00, listOf(PlaybookType.B_SWEEP, PlaybookType.C_MEAN_REV)),
    CHOPPY("CHOPPY / WHIPSAW", "CHOPPY", 0.25, listOf(PlaybookType.B_SWEEP)),
    EARLY_EXPANSION("EARLY EXPANSION", "EXPAND", 0.50, listOf(PlaybookType.D_BREAKOUT)),
    TRANSITION("ZONA TRANSISI", "TRANSISI", 0.50, listOf(PlaybookType.A_TREND, PlaybookType.B_SWEEP))
}

enum class SystemState(val label: String, val shortLabel: String) {
    WARMUP("WARMUP", "WARMUP"),
    ACTIVE("ACTIVE", "ACTIVE"),
    PAUSED_GATE("PAUSED GATE", "PAUSED"),
    COOLDOWN("MODE DINGIN", "DINGIN"),
    HALTED_LOCK("HALTED LOCK", "HALTED"),
    WEEKEND_STANDBY("STANDBY 24/5", "STANDBY")
}

enum class PlaybookType(val code: String, val title: String, val ttlMinutes: Int, val timeStopBars: Int) {
    A_TREND("A", "Trend Continuation", 90, 8),
    B_SWEEP("B", "Liquidity Sweep", 60, 8),
    C_MEAN_REV("C", "Mean Reversion", 10, 6),
    D_BREAKOUT("D", "Breakout & Retest", 120, 8)
}

enum class SignalDirection(val label: String) {
    BUY("BUY"),
    SELL("SELL")
}

enum class SignalStatus(val label: String) {
    ACTIVE("AKTIF"),
    EXECUTED("DIEKSEKUSI"),
    WIN("WIN"),
    LOSS("LOSS"),
    BREAKEVEN("BE"),
    TIME_STOP("TIME-STOP"),
    EXPIRED("KEDALUWARSA")
}

@Immutable
data class StressMetrics(
    val zDrift: Double = 0.0,
    val vRatio: Double = 1.0,
    val sRaw: Double = 0.0,
    val sNorm: Double = 0.0,
    val stressImpulse: Double = 0.0,
    val p50: Double = 0.0,
    val p80: Double = 0.0,
    val p90: Double = 0.0,
    val p95: Double = 0.0,
    val tier: StressTier = StressTier.NORMAL,
    val historyCount: Int = 0
)

@Immutable
data class MomentumState(
    val velocity: Double = 0.0,
    val prevVelocity: Double = 0.0,
    val acceleration: Double = 0.0,
    val isDecelerating: Boolean = false,
    val directionSign: Int = 0 // 1 naik, -1 turun, 0 datar
)

@Immutable
data class GateCheckItem(
    val id: String,
    val title: String,
    val valueText: String,
    val thresholdText: String,
    val passed: Boolean,
    val isCritical: Boolean = false
)

@Immutable
data class ExecutionGateResult(
    val passed: Boolean,
    val status: String,
    val items: List<GateCheckItem>,
    val blockingReasons: List<String>
)

@Immutable
data class TradingSignal(
    val idempotencyKey: String,
    val timestampMs: Long,
    val expiresAtMs: Long,
    val playbook: PlaybookType,
    val direction: SignalDirection,
    val entryPrice: Double,
    val stopLoss: Double,
    val tp1Price: Double,
    val tp2Price: Double,
    val netRr: Double,
    val grossRr: Double,
    val suggestedLots: Double,
    val riskPctUsed: Double,
    val atrM15: Double,
    val spreadAtSignal: Double,
    val sRawAtSignal: Double,
    val sNormAtSignal: Double,
    val regime: MarketRegime,
    val session: MarketSession,
    val htfBias: String,
    val smtState: SmtDivergenceState,
    val status: SignalStatus = SignalStatus.ACTIVE,
    val rationale: String = "",
    val realizedR: Double? = null
)

@Immutable
data class IndicatorSnapshot(
    val pAnchorVwap: Double = 0.0,
    val atrM5: Double = 0.0,
    val atrM15: Double = 0.0,
    val adx14: Double = 0.0,
    val er14: Double = 0.0,
    val rsi14: Double = 50.0,
    val bbUpper: Double = 0.0,
    val bbMid: Double = 0.0,
    val bbLower: Double = 0.0,
    val ema50Htf: Double = 0.0,
    val ema200Htf: Double = 0.0,
    val htfBias: String = "NETRAL",
    val asianHigh: Double = 0.0,
    val asianLow: Double = 0.0,
    val medianSpreadSameHour: Double = 0.25,
    val medianVolumeSameHour: Double = 100.0,
    val currentVolumeM15: Double = 100.0,
    val zDriftHistory90thRanging: Double = 1.8
)

@Immutable
data class LotCalculationResult(
    val effectiveRiskPct: Double,
    val riskBudgetUsd: Double,
    val slDistancePrice: Double,
    val costPerLotUsd: Double,
    val rawLots: Double,
    val safeLots: Double,
    val remainingCorrCapPct: Double,
    val isSkippedBelowMinLot: Boolean,
    val warning: String? = null
)

@Immutable
data class MonteCarloResult(
    val iterations: Int,
    val tradesPerRun: Int,
    val medianFinalEquityPct: Double,
    val p5FinalEquityPct: Double,
    val p95FinalEquityPct: Double,
    val maxDdP95Pct: Double,
    val riskOfRuin10Pct: Double,
    val profitFactor2xCost: Double,
    val passesReleaseGates: Boolean,
    val sampleCurves: List<List<Double>> // normalized equity curves (start = 100.0)
)

@Immutable
data class ResonanceMismatchResult(
    val oosWinRatePct: Double,
    val liveWinRatePct: Double,
    val liveTradesCount: Int,
    val zScore: Double,
    val isAlertTriggered: Boolean
)

@Immutable
data class FeedSourceHealth(
    val name: String,
    val role: String,
    val lastSuccessMs: Long,
    val latencyMs: Long,
    val isHealthy: Boolean,
    val isActive: Boolean,
    val lastError: String? = null
)

@Immutable
data class EngineConfig(
    val equityUsd: Double = 1000.0,
    val baseRiskPct: Double = 1.0,
    val contractSizeOz: Double = 100.0,
    val commissionRtPerLot: Double = 7.0,
    val slippageBufferUsd: Double = 0.20,
    val lotStep: Double = 0.01,
    val minLot: Double = 0.01,
    val openCorrelatedRiskPct: Double = 0.0,
    val oosBenchmarkWrPct: Double = 52.0,
    val pollingIntervalSec: Int = 3,
    val serviceEnabled: Boolean = true,
    val notifyOnSignal: Boolean = true,
    val notifyOnConfluence: Boolean = true,
    val voiceAlertOnConfluence: Boolean = true,
    val brokerPreset: String = "ECN_RAW",
    val dailyStartEquityUsd: Double = 1000.0,
    val weeklyStartEquityUsd: Double = 1000.0,
    val monthlyStartEquityUsd: Double = 1000.0,
    val currentFloatingPnlUsd: Double = 0.0,
    val dailyRealizedPnlUsd: Double = 0.0,
    val weeklyRealizedPnlUsd: Double = 0.0,
    val monthlyRealizedPnlUsd: Double = 0.0,
    val cooldownUntilMs: Long = 0L,
    val consecutiveLosses: Int = 0,
    val brokerSpreadOffsetUsd: Double = 0.0,
    val minConfluenceAlerts: Int = 3,
    val quietHoursEnabled: Boolean = true,
    val quietStartHourWib: Int = 23,
    val quietEndHourWib: Int = 7
)

@Immutable
data class KeyPriceLevels(
    val asianHigh: Double? = null,
    val asianLow: Double? = null,
    val prevDayHigh: Double? = null,
    val prevDayLow: Double? = null
)

@Immutable
data class AuditLogItem(
    val id: Long = 0,
    val timestampMs: Long,
    val level: String, // INFO, GATE, SIGNAL, COOLDOWN, ERROR
    val title: String,
    val detail: String,
    val checksum: String = ""
)

@Immutable
data class EngineSnapshot(
    val quote: LiveQuote? = null,
    val prevMidPrice: Double? = null,
    val macro: MacroSnapshot = MacroSnapshot(),
    val indicators: IndicatorSnapshot = IndicatorSnapshot(),
    val stress: StressMetrics = StressMetrics(),
    val momentum: MomentumState = MomentumState(),
    val rawRegime: MarketRegime = MarketRegime.TRANSITION,
    val regime: MarketRegime = MarketRegime.TRANSITION,
    val regimeStreak: Int = 0,
    val systemState: SystemState = SystemState.WARMUP,
    val session: MarketSession = MarketSession.INTER_SESSION,
    val gate: ExecutionGateResult = ExecutionGateResult(false, "WARMUP", emptyList(), emptyList()),
    val activeSignal: TradingSignal? = null,
    val apexSignal: ApexQuantSignal? = null,
    val stratSignal: StratStructSignal? = null,
    val pulseSignal: PulseVolSignal? = null,
    val macroSignal: MacroEngineSignal? = null,
    val globalSafety: GlobalSafetyCheck = GlobalSafetyCheck(true, null),
    val pullbackZone: PullbackEntryZone? = null,
    val keyLevels: KeyPriceLevels? = null,
    val shadowSummary: String = "Belum ada catatan shadow live.",
    val adaptiveWeightsSummary: String = "Bobot adaptif: 1.00× netral (menunggu ≥3 shadow/mesin).",
    val confluence: DualEngineComparison = DualEngineComparison(),
    val simpleVerdict: SimpleSignalCardState = SimpleSignalCardState(),
    val basisOffsetUsd: Double = 0.0,
    val zfDiagnosticNote: String = "Memindai setup candle M15…",
    val nextHighImpactNews: EconomicEvent? = null,
    val minutesToNextNews: Double? = null,
    val economicEvents: List<EconomicEvent> = emptyList(),
    val candlesM5: List<Candle> = emptyList(),
    val candlesM15: List<Candle> = emptyList(),
    val candlesH1: List<Candle> = emptyList(),
    val ohlcvSource: FeedSource = FeedSource.YAHOO_GCF,
    val feedHealthList: List<FeedSourceHealth> = emptyList(),
    val ntpDriftMs: Long = 18L,
    val staleTickSec: Double = 0.0,
    val vaultSessionsCount: Int = 0,
    val vaultChecksum: String = "-",
    val stableBarsSinceCooldown: Int = 0,
    val lastUpdatedMs: Long = 0L,
    val isSyncing: Boolean = false,
    val lastError: String? = null
)
