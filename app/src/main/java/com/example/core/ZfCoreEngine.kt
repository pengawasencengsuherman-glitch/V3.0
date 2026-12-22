package com.example.core

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.math.tanh
import kotlin.random.Random

/**
 * Zuhri Formalism — XAUUSD Hardened (ZF-Core V3.0).
 * Zero undefined constants, zero hard clip() saturation, IANA America/New_York DST-aware,
 * single-law Inverse Volatility Parity risk sizing, 2x2 Regime Switcher with 3-bar hysteresis.
 */
object ZfCoreEngine {
    const val MAX_SPREAD_ATR_RATIO = 0.18
    const val MAX_SPREAD_MEDIAN_RATIO = 2.50
    const val MAX_STALE_TICK_SEC = 12.0
    const val MAX_NTP_DRIFT_MS = 250L
    const val MAX_HTTP_CLOCK_DRIFT_MS = 1200L
    const val MIN_NET_RR = 1.35
    const val MAX_CORR_EXPOSURE_PCT = 1.50
    const val MIN_WARMUP_SESSIONS = 60
    const val ACTIVE_MEMORY_TARGET = 120
    const val STRESS_DECAY_ALPHA = 0.85
    const val HYSTERESIS_BARS_REQUIRED = 3

    const val DAILY_DD_LOCK_PCT = -2.0
    const val WEEKLY_DD_LOCK_PCT = -5.0
    const val MONTHLY_DD_LOCK_PCT = -10.0

    /** Single source of truth for S_raw used identically by warmup, instant seed, and live loop. */
    fun computeSRawValue(zDrift: Double, vRatio: Double): Double {
        val safeVr = vRatio.coerceIn(0.25, 4.0)
        return safeVr * abs(zDrift)
    }

    /**
     * Computes unclamped S_raw (for percentile ranking), monotonic S_norm = tanh(S_raw / P90),
     * and dimensionless StressImpulse (replaces V16.0 Decay_t).
     * Uses mild winsorization (capped at 4× median) on historical ranking so one news spike
     * does not corrupt P80/P90/P95 thresholds for weeks.
     */
    fun computeStressMetrics(
        pMarket: Double,
        pAnchor: Double,
        atrSetup: Double,
        vTick: Double,
        vMedianSameHour: Double,
        sRawHistory: List<Double>,
        recentSRawSeries: List<Double>
    ): StressMetrics {
        val safeAtr = max(atrSetup, 1e-6)
        val zDrift = (pMarket - pAnchor) / safeAtr
        val vRatio = max(0.0, vTick) / max(vMedianSameHour, 1.0)
        val sRaw = computeSRawValue(zDrift, vRatio)

        val baseHistory = if (sRawHistory.size >= 10) sRawHistory else sRawHistory + listOf(sRaw)
        val medBase = max(Indicators.median(baseHistory), 0.35)
        val capOutlier = medBase * 4.5
        val effectiveHistory = baseHistory.map { it.coerceAtMost(capOutlier) }
        val p50 = Indicators.percentile(effectiveHistory, 50.0)
        val p80 = Indicators.percentile(effectiveHistory, 80.0)
        val p90 = Indicators.percentile(effectiveHistory, 90.0)
        val p95 = Indicators.percentile(effectiveHistory, 95.0)
        val kDyn = max(p90, 0.25)
        val sNorm = tanh(sRaw / kDyn).coerceIn(0.0, 0.9999)

        val tier = when {
            sRawHistory.size < MIN_WARMUP_SESSIONS -> StressTier.NORMAL
            sRaw >= p95 -> StressTier.FRACTURE
            sRaw >= p80 -> StressTier.DEFENSIVE
            sRaw >= p50 -> StressTier.MODERATE
            else -> StressTier.NORMAL
        }

        val impulse = computeStressImpulse(recentSRawSeries.takeLast(24), STRESS_DECAY_ALPHA)

        return StressMetrics(
            zDrift = zDrift,
            vRatio = vRatio,
            sRaw = sRaw,
            sNorm = sNorm,
            stressImpulse = impulse,
            p50 = p50,
            p80 = p80,
            p90 = p90,
            p95 = p95,
            tier = tier,
            historyCount = sRawHistory.size
        )
    }

    /** Discrete dimensionless exponential decay replacing V16.0 integral Decay_t. */
    fun computeStressImpulse(sRawSeries: List<Double>, alpha: Double = STRESS_DECAY_ALPHA): Double {
        if (sRawSeries.isEmpty()) return 0.0
        var sum = 0.0
        val lastIdx = sRawSeries.lastIndex
        for (i in sRawSeries.indices) {
            val lag = lastIdx - i
            sum += sRawSeries[i] * alpha.pow(lag)
        }
        return sum
    }

    /** Complete 2x2 Regime Switcher matrix with zero dead zones (ZF-AUD-08). */
    fun classifyRegime2x2(adx14: Double, er14: Double): MarketRegime {
        return when {
            adx14 >= 25.0 && er14 >= 0.35 -> MarketRegime.TRENDING
            adx14 < 20.0 && er14 <= 0.25 -> MarketRegime.RANGING
            adx14 >= 25.0 && er14 <= 0.25 -> MarketRegime.CHOPPY
            adx14 < 25.0 && er14 >= 0.35 -> MarketRegime.EARLY_EXPANSION
            else -> MarketRegime.TRANSITION
        }
    }

    /**
     * Corrected momentum deceleration check (ZF-AUD-04):
     * d²P/dt² = 0 is an inflection point (max velocity), NOT a guaranteed reversal.
     * Requires |v_t| < |v_{t-1}| AND sign(a_t) = -sign(v_t) on EMA-3 smoothed close.
     */
    fun computeMomentumState(closes: List<Double>): MomentumState {
        if (closes.size < 6) return MomentumState()
        val smooth = Indicators.emaSeries(closes, 3)
        val n = smooth.size
        val vPrev = smooth[n - 2] - smooth[n - 3]
        val vCurr = smooth[n - 1] - smooth[n - 2]
        val aCurr = vCurr - vPrev
        val isDecel = abs(vCurr) < abs(vPrev) && (aCurr * vCurr < 0.0)
        val sign = when {
            vCurr > 1e-6 -> 1
            vCurr < -1e-6 -> -1
            else -> 0
        }
        return MomentumState(
            velocity = vCurr,
            prevVelocity = vPrev,
            acceleration = aCurr,
            isDecelerating = isDecel,
            directionSign = sign
        )
    }

    /** Checks SMT Divergence between XAUUSD and DXY over last 24 bars. */
    fun computeSmtDivergence(xauCandles: List<Candle>, dxyCandles: List<Candle>): SmtDivergenceState {
        if (xauCandles.size < 24 || dxyCandles.size < 24) return SmtDivergenceState.UNAVAILABLE
        val xRecent = xauCandles.takeLast(10)
        val xPrior = xauCandles.dropLast(10).takeLast(14)
        val dRecent = dxyCandles.takeLast(10)
        val dPrior = dxyCandles.dropLast(10).takeLast(14)

        val xauHH = xRecent.maxOf { it.high } > xPrior.maxOf { it.high }
        val xauLL = xRecent.minOf { it.low } < xPrior.minOf { it.low }
        val dxyHH = dRecent.maxOf { it.high } > dPrior.maxOf { it.high }
        val dxyLL = dRecent.minOf { it.low } < dPrior.minOf { it.low }

        return when {
            dxyLL && !xauHH -> SmtDivergenceState.BEARISH_SMT
            dxyHH && !xauLL -> SmtDivergenceState.BULLISH_SMT
            else -> SmtDivergenceState.NONE
        }
    }

    /**
     * Exact Volatility Parity Lot Sizing (ZF-AUD-03).
     * Always floors to lotStep; NEVER rounds up to minLot!
     */
    fun calculateSafeLotSize(
        equityUsd: Double,
        riskPct: Double,
        entry: Double,
        stopLoss: Double,
        slippageBufferUsd: Double = 0.20,
        contractSizeOz: Double = 100.0,
        commissionRtPerLot: Double = 7.0,
        lotStep: Double = 0.01,
        minLot: Double = 0.01,
        openCorrelatedRiskPct: Double = 0.0,
        maxCorrExposurePct: Double = MAX_CORR_EXPOSURE_PCT
    ): LotCalculationResult {
        val remainingCap = max(0.0, maxCorrExposurePct - openCorrelatedRiskPct)
        val effRiskPct = min(max(0.0, riskPct), remainingCap)
        val slDist = abs(entry - stopLoss)
        val costPerLot = (slDist + max(0.0, slippageBufferUsd)) * contractSizeOz + max(0.0, commissionRtPerLot)
        val riskBudget = equityUsd * (effRiskPct / 100.0)

        if (effRiskPct <= 0.0 || costPerLot <= 0.0 || slDist <= 0.0) {
            return LotCalculationResult(
                effectiveRiskPct = effRiskPct,
                riskBudgetUsd = 0.0,
                slDistancePrice = slDist,
                costPerLotUsd = costPerLot,
                rawLots = 0.0,
                safeLots = 0.0,
                remainingCorrCapPct = remainingCap,
                isSkippedBelowMinLot = true,
                warning = "Batas risiko korelasi 1.50% penuh atau SL tidak valid."
            )
        }

        val rawLots = riskBudget / costPerLot
        val safeStep = max(lotStep, 0.001)
        val floored = floor((rawLots + 1e-12) / safeStep) * safeStep
        val isSkipped = floored < minLot
        val safeLots = if (isSkipped) 0.0 else (Math.round(floored * 10000.0) / 10000.0)

        return LotCalculationResult(
            effectiveRiskPct = effRiskPct,
            riskBudgetUsd = riskBudget,
            slDistancePrice = slDist,
            costPerLotUsd = costPerLot,
            rawLots = rawLots,
            safeLots = safeLots,
            remainingCorrCapPct = remainingCap,
            isSkippedBelowMinLot = isSkipped,
            warning = if (isSkipped) {
                "SKIP TRADE: Lot terhitung (${"%.4f".format(rawLots)}) < MinLot ($minLot). Dilarang bulatkan ke atas!"
            } else null
        )
    }

    /** Full 7-point Execution Realism Gate (Bab 2 & Bab 7.3). */
    fun evaluateExecutionGate(
        spreadPrice: Double,
        atrM5: Double,
        medianSpreadSameHour: Double,
        session: MarketSession,
        minutesToHighImpactNews: Double?,
        staleTickSec: Double,
        ntpDriftMs: Long,
        stress: StressMetrics,
        isWarmup: Boolean,
        pollingIntervalSec: Int = 3
    ): ExecutionGateResult {
        val safeAtrM5 = max(atrM5, 1e-6)
        val safeMedSpread = max(medianSpreadSameHour, 0.05)
        val maxStaleAllowed = max(MAX_STALE_TICK_SEC, pollingIntervalSec * 2.5)

        val spreadAtrOk = spreadPrice <= MAX_SPREAD_ATR_RATIO * safeAtrM5
        val spreadMedOk = spreadPrice <= MAX_SPREAD_MEDIAN_RATIO * safeMedSpread
        val sessionOk = session != MarketSession.ROLLOVER_BLACKOUT && session != MarketSession.WEEKEND_STANDBY
        val newsOk = minutesToHighImpactNews == null || minutesToHighImpactNews > 30.0 || minutesToHighImpactNews < -20.0
        val staleOk = staleTickSec.isFinite() && staleTickSec <= maxStaleAllowed
        val ntpOk = abs(ntpDriftMs) <= MAX_HTTP_CLOCK_DRIFT_MS
        val stressOk = isWarmup || (stress.sRaw.isFinite() && stress.tier != StressTier.FRACTURE)

        val items = listOf(
            GateCheckItem(
                id = "stress_p95",
                title = "Topological Fracture (S_raw < P95)",
                valueText = "%.2f / P95 %.2f".format(stress.sRaw, stress.p95),
                thresholdText = "< P95",
                passed = stressOk,
                isCritical = true
            ),
            GateCheckItem(
                id = "spread_atr",
                title = "Spread / ATR_M5(14)",
                valueText = "%.1f%%".format((spreadPrice / safeAtrM5) * 100.0),
                thresholdText = "≤ 18.0%",
                passed = spreadAtrOk
            ),
            GateCheckItem(
                id = "spread_med",
                title = "Spread / Median Sesi",
                valueText = "%.2f× ($%.2f)".format(spreadPrice / safeMedSpread, spreadPrice),
                thresholdText = "≤ 2.50×",
                passed = spreadMedOk
            ),
            GateCheckItem(
                id = "rollover_et",
                title = "Sesi & Rollover (America/New_York)",
                valueText = session.label,
                thresholdText = "Di luar 16:50–18:15 ET",
                passed = sessionOk
            ),
            GateCheckItem(
                id = "news_tier1",
                title = "Kalender Berita Merah USD",
                valueText = if (minutesToHighImpactNews == null) "Aman" else "${minutesToHighImpactNews.toInt()} mnt",
                thresholdText = "T-30 mnt s/d T+20 mnt",
                passed = newsOk
            ),
            GateCheckItem(
                id = "stale_tick",
                title = "Stale-Tick Heartbeat",
                valueText = "%.1f dtk".format(staleTickSec),
                thresholdText = "≤ %.1f dtk".format(maxStaleAllowed),
                passed = staleOk
            ),
            GateCheckItem(
                id = "ntp_drift",
                title = "Sinkronisasi Waktu Server",
                valueText = "$ntpDriftMs ms",
                thresholdText = "≤ 1200 ms",
                passed = ntpOk
            )
        )

        val blocking = items.filterNot { it.passed }.map { "${it.title}: ${it.valueText}" }
        val status = when {
            !stressOk -> "MODE_DINGIN"
            session == MarketSession.WEEKEND_STANDBY -> "WEEKEND"
            blocking.isEmpty() -> "LULUS"
            else -> "BLOKIR"
        }
        return ExecutionGateResult(
            passed = blocking.isEmpty(),
            status = status,
            items = items,
            blockingReasons = blocking
        )
    }

    /** Evaluates current drawdown lock status (Daily -2%, Weekly -5%, Monthly -10%). */
    fun checkDrawdownLock(config: EngineConfig): String? {
        val dailyPct = if (config.dailyStartEquityUsd > 0) {
            ((config.dailyRealizedPnlUsd + config.currentFloatingPnlUsd) / config.dailyStartEquityUsd) * 100.0
        } else 0.0
        val weeklyPct = if (config.weeklyStartEquityUsd > 0) {
            ((config.weeklyRealizedPnlUsd + config.currentFloatingPnlUsd) / config.weeklyStartEquityUsd) * 100.0
        } else 0.0
        val monthlyPct = if (config.monthlyStartEquityUsd > 0) {
            ((config.monthlyRealizedPnlUsd + config.currentFloatingPnlUsd) / config.monthlyStartEquityUsd) * 100.0
        } else 0.0

        return when {
            monthlyPct <= MONTHLY_DD_LOCK_PCT -> "Monthly Halt Lock (${"%.2f".format(monthlyPct)}%)"
            weeklyPct <= WEEKLY_DD_LOCK_PCT -> "Weekly Drawdown Lock (${"%.2f".format(weeklyPct)}%)"
            dailyPct <= DAILY_DD_LOCK_PCT -> "Daily Drawdown Lock (${"%.2f".format(dailyPct)}%)"
            else -> null
        }
    }

    /**
     * Deterministic ZF-Core V3.0 Playbook A–D signal evaluator.
     * Fires ONLY when all Execution Realism Gates pass, market is ACTIVE, Net RR >= 1.35R,
     * and candle structure confirms trigger (never blindly chases spikes).
     */
    data class PlaybookEvalResult(
        val signal: TradingSignal?,
        val diagnosticNote: String
    )

    fun evaluatePlaybooks(
        nowMs: Long,
        quote: LiveQuote,
        candlesM15: List<Candle>,
        indicators: IndicatorSnapshot,
        stress: StressMetrics,
        momentum: MomentumState,
        regime: MarketRegime,
        session: MarketSession,
        smt: SmtDivergenceState,
        gate: ExecutionGateResult,
        config: EngineConfig
    ): TradingSignal? = evaluatePlaybooksWithReason(
        nowMs, quote, candlesM15, indicators, stress, momentum, regime, session, smt, gate, config
    ).signal

    fun evaluatePlaybooksWithReason(
        nowMs: Long,
        quote: LiveQuote,
        candlesM15: List<Candle>,
        indicators: IndicatorSnapshot,
        stress: StressMetrics,
        momentum: MomentumState,
        regime: MarketRegime,
        session: MarketSession,
        smt: SmtDivergenceState,
        gate: ExecutionGateResult,
        config: EngineConfig
    ): PlaybookEvalResult {
        if (!gate.passed) {
            return PlaybookEvalResult(null, gate.blockingReasons.firstOrNull() ?: "Gate proteksi menahan entry.")
        }
        if (candlesM15.size < 25) {
            return PlaybookEvalResult(null, "Menunggu minimal 25 candle M15 tertutup (${candlesM15.size}/25).")
        }
        if (stress.tier == StressTier.FRACTURE || !indicators.atrM15.isFinite() || indicators.atrM15 <= 0.0 || !quote.mid.isFinite()) {
            return PlaybookEvalResult(null, "Stres ekstrem / ATR belum siap.")
        }

        val last = candlesM15.last()
        val prev = candlesM15[candlesM15.size - 2]
        val atr = indicators.atrM15
        val body = abs(last.close - last.open)
        val range = max(last.high - last.low, 0.05)
        val upperWick = last.high - max(last.open, last.close)
        val lowerWick = min(last.open, last.close) - last.low
        val isBullClose = last.close > last.open
        val isBearClose = last.close < last.open
        val vwap = indicators.pAnchorVwap
        val entry = quote.mid

        // Base risk capped inversely by S_raw tier & Regime multiplier & SMT divergence
        var riskPct = min(config.baseRiskPct, stress.tier.riskCapPct) * regime.riskMultiplier
        if (smt != SmtDivergenceState.NONE && smt != SmtDivergenceState.UNAVAILABLE) {
            riskPct *= 0.50
        }
        if (riskPct <= 0.01) {
            return PlaybookEvalResult(null, "Risk cap 0% pada tier stres ${stress.tier.label}.")
        }

        val totalCostPerOz = quote.spreadPrice + config.slippageBufferUsd +
            (config.commissionRtPerLot / max(config.contractSizeOz, 1.0))

        // Anti-chasing guard (closed M15 bar can be up to 15m old -> 1.15 ATR catches parabolic spikes without choking trends)
        val chaseDistAtr = abs(entry - last.close) / atr
        if (chaseDistAtr > 1.15) {
            return PlaybookEvalResult(
                null,
                "Anti-kejar harga aktif: harga live berjarak ${"%.2f".format(chaseDistAtr)}× ATR dari close M15."
            )
        }

        // Track last soft rejection reason so user always sees why ZF-Core waited
        var lastSoftReason = "Belum ada trigger PB A/B/C/D pada bar M15 ini (HTF ${indicators.htfBias}, Rezim ${regime.shortLabel})."

        // Playbook B — Liquidity Sweep (recent 20-bar high/low or Asian H/L, wick >= 35%)
        if (PlaybookType.B_SWEEP in regime.allowedPlaybooks) {
            val recentHigh = candlesM15.dropLast(1).takeLast(20).maxOf { it.high }
            val recentLow = candlesM15.dropLast(1).takeLast(20).minOf { it.low }
            val swingHigh = if (indicators.asianHigh > 0 && regime == MarketRegime.RANGING) max(indicators.asianHigh, recentHigh) else recentHigh
            val swingLow = if (indicators.asianLow > 0 && regime == MarketRegime.RANGING) min(indicators.asianLow, recentLow) else recentLow

            val sweptHigh = last.high >= swingHigh && last.close < swingHigh && (upperWick / range) >= 0.35 &&
                indicators.rsi14 >= 50.0
            val sweptLow = last.low <= swingLow && last.close > swingLow && (lowerWick / range) >= 0.35 &&
                indicators.rsi14 <= 50.0

            if (sweptHigh || sweptLow) {
                val dir = if (sweptLow) SignalDirection.BUY else SignalDirection.SELL
                val sl = if (dir == SignalDirection.BUY) {
                    min(last.low - 0.20 * atr, entry - atr)
                } else {
                    max(last.high + 0.20 * atr, entry + atr)
                }
                val slDist = abs(entry - sl)
                val tp1 = if (dir == SignalDirection.BUY) {
                    max(vwap, entry + 1.55 * slDist)
                } else {
                    min(vwap, entry - 1.55 * slDist)
                }
                val tp2 = if (dir == SignalDirection.BUY) entry + 2.4 * slDist else entry - 2.4 * slDist
                val sig = buildVerifiedSignal(
                    nowMs, last.timestampMs, PlaybookType.B_SWEEP, dir, entry, sl, tp1, tp2,
                    totalCostPerOz, riskPct, atr, quote, stress, regime, session, indicators.htfBias, smt, config,
                    "Sweep likuiditas + reclaim dengan ekor ${(max(upperWick, lowerWick) / range * 100).toInt()}% (≥35%)."
                )
                if (sig != null) return PlaybookEvalResult(sig, "Playbook B aktif.")
                lastSoftReason = "Setup Sweep (PB B) terdeteksi, namun Net RR < 1.35R."
            }
        }

        // Playbook C — Mean Reversion (RANGING only, adaptive |z_drift| >= max(1.6, z90 * 0.9))
        if (regime == MarketRegime.RANGING && PlaybookType.C_MEAN_REV in regime.allowedPlaybooks) {
            val zThresh = max(1.6, indicators.zDriftHistory90thRanging * 0.90)
            val stretchedUp = stress.zDrift >= zThresh && last.close < indicators.bbUpper && prev.high >= indicators.bbUpper
            val stretchedDn = stress.zDrift <= -zThresh && last.close > indicators.bbLower && prev.low <= indicators.bbLower
            val strongRejection = (stretchedUp && isBearClose) || (stretchedDn && isBullClose)

            if ((stretchedUp || stretchedDn) && (momentum.isDecelerating || strongRejection)) {
                val dir = if (stretchedDn) SignalDirection.BUY else SignalDirection.SELL
                val slDist = max(1.0 * atr, abs(entry - vwap) * 0.55)
                val sl = if (dir == SignalDirection.BUY) entry - slDist else entry + slDist
                val tp1 = if (dir == SignalDirection.BUY) max(vwap, entry + 1.50 * slDist) else min(vwap, entry - 1.50 * slDist)
                val tp2 = if (dir == SignalDirection.BUY) tp1 + 0.8 * atr else tp1 - 0.8 * atr
                val sig = buildVerifiedSignal(
                    nowMs, last.timestampMs, PlaybookType.C_MEAN_REV, dir, entry, sl, tp1, tp2,
                    totalCostPerOz, riskPct, atr, quote, stress, regime, session, indicators.htfBias, smt, config,
                    "Mean reversion adaptif |z_drift|=${"%.2f".format(abs(stress.zDrift))} ≥ ${"%.2f".format(zThresh)}."
                )
                if (sig != null) return PlaybookEvalResult(sig, "Playbook C aktif.")
                lastSoftReason = "Setup Mean Reversion (PB C) terdeteksi, namun Net RR < 1.35R."
            }
        }

        // Playbook A — Trend Continuation (active across London, Overlap, Inter-Session, NY Late, and clean Asia)
        if (PlaybookType.A_TREND in regime.allowedPlaybooks && session.isTradable) {
            val bullAligned = indicators.htfBias == "BULLISH" && isBullClose &&
                last.low <= vwap + 0.55 * atr && last.close > vwap && body >= 0.25 * atr &&
                indicators.rsi14 in 42.0..74.0
            val bearAligned = indicators.htfBias == "BEARISH" && isBearClose &&
                last.high >= vwap - 0.55 * atr && last.close < vwap && body >= 0.25 * atr &&
                indicators.rsi14 in 26.0..58.0

            if (bullAligned || bearAligned) {
                val dir = if (bullAligned) SignalDirection.BUY else SignalDirection.SELL
                val sl = if (dir == SignalDirection.BUY) {
                    min(last.low - 0.25 * atr, entry - 1.05 * atr)
                } else {
                    max(last.high + 0.25 * atr, entry + 1.05 * atr)
                }
                val slDist = abs(entry - sl)
                val tp1 = if (dir == SignalDirection.BUY) entry + 1.60 * slDist else entry - 1.60 * slDist
                val tp2 = if (dir == SignalDirection.BUY) entry + 2.60 * slDist else entry - 2.60 * slDist
                val sig = buildVerifiedSignal(
                    nowMs, last.timestampMs, PlaybookType.A_TREND, dir, entry, sl, tp1, tp2,
                    totalCostPerOz, riskPct, atr, quote, stress, regime, session, indicators.htfBias, smt, config,
                    "Pullback terkonfirmasi ke P_anchor/VWAP searah tren H1 (${indicators.htfBias})."
                )
                if (sig != null) return PlaybookEvalResult(sig, "Playbook A aktif.")
                lastSoftReason = "Setup Tren (PB A) terdeteksi, namun Net RR < 1.35R."
            }
        }

        // Playbook D — Breakout & Retest (London, Overlap, Inter-Session; range fallback if volume feed is 0)
        val hasVolumeExpansion = stress.vRatio >= 1.15 || (indicators.medianVolumeSameHour <= 1.0 && range >= 1.10 * atr)
        if (PlaybookType.D_BREAKOUT in regime.allowedPlaybooks &&
            (session == MarketSession.LONDON_KILLZONE ||
                session == MarketSession.LDN_NY_OVERLAP ||
                session == MarketSession.INTER_SESSION) &&
            hasVolumeExpansion
        ) {
            val box = candlesM15.dropLast(2).takeLast(12)
            val boxHigh = box.maxOf { it.high }
            val boxLow = box.minOf { it.low }
            val boxHeight = max(boxHigh - boxLow, atr)

            val bullRetest = (prev.close > boxHigh || last.close > boxHigh) && last.low <= boxHigh + 0.35 * atr && isBullClose
            val bearRetest = (prev.close < boxLow || last.close < boxLow) && last.high >= boxLow - 0.35 * atr && isBearClose

            if (bullRetest || bearRetest) {
                val dir = if (bullRetest) SignalDirection.BUY else SignalDirection.SELL
                val slDist = max(1.0 * atr, boxHeight * 0.50)
                val sl = if (dir == SignalDirection.BUY) entry - slDist else entry + slDist
                val tp1 = if (dir == SignalDirection.BUY) entry + max(1.55 * slDist, boxHeight * 0.85) else entry - max(1.55 * slDist, boxHeight * 0.85)
                val tp2 = if (dir == SignalDirection.BUY) entry + max(2.2 * slDist, boxHeight) else entry - max(2.2 * slDist, boxHeight)
                val sig = buildVerifiedSignal(
                    nowMs, last.timestampMs, PlaybookType.D_BREAKOUT, dir, entry, sl, tp1, tp2,
                    totalCostPerOz, riskPct, atr, quote, stress, regime, session, indicators.htfBias, smt, config,
                    "Breakout & retest terkonfirmasi (V_ratio=${"%.2f".format(stress.vRatio)}×, range=${"%.2f".format(range / atr)}× ATR)."
                )
                if (sig != null) return PlaybookEvalResult(sig, "Playbook D aktif.")
                lastSoftReason = "Setup Breakout (PB D) terdeteksi, namun Net RR < 1.35R."
            }
        }

        return PlaybookEvalResult(null, lastSoftReason)
    }

    private fun buildVerifiedSignal(
        nowMs: Long,
        barTimestampMs: Long,
        playbook: PlaybookType,
        direction: SignalDirection,
        entry: Double,
        sl: Double,
        tp1: Double,
        tp2: Double,
        totalCostPerOz: Double,
        riskPct: Double,
        atr: Double,
        quote: LiveQuote,
        stress: StressMetrics,
        regime: MarketRegime,
        session: MarketSession,
        htfBias: String,
        smt: SmtDivergenceState,
        config: EngineConfig,
        rationale: String
    ): TradingSignal? {
        val slDist = abs(entry - sl)
        val tp1Dist = abs(tp1 - entry)
        if (slDist <= 0.10) return null

        val grossRr = tp1Dist / slDist
        val swapBuffer = if (MarketSessionClock.isWednesdayTripleSwap(nowMs)) 0.15 else 0.05
        val netTpDist = tp1Dist - totalCostPerOz - swapBuffer
        val netSlDist = slDist + totalCostPerOz
        val netRr = netTpDist / max(netSlDist, 0.10)

        if (netRr < MIN_NET_RR) return null

        val lotResult = calculateSafeLotSize(
            equityUsd = config.equityUsd,
            riskPct = riskPct,
            entry = entry,
            stopLoss = sl,
            slippageBufferUsd = config.slippageBufferUsd,
            contractSizeOz = config.contractSizeOz,
            commissionRtPerLot = config.commissionRtPerLot,
            lotStep = config.lotStep,
            minLot = config.minLot,
            openCorrelatedRiskPct = config.openCorrelatedRiskPct
        )
        // Publish technical signal even on small equity ($500-$1500) with safeLots=0.00 + explicit Cent/Micro warning
        val finalRationale = if (lotResult.isSkippedBelowMinLot) {
            "$rationale  ⚠️ Lot ideal (${"%.4f".format(lotResult.rawLots)}) < ${config.minLot}: gunakan akun Cent/Mikro atau tambah modal."
        } else {
            rationale
        }

        val idem = Indicators.sha256Short("XAUUSD|M15|$barTimestampMs|${playbook.code}|${direction.name}")

        return TradingSignal(
            idempotencyKey = "ZF-${playbook.code}-$idem",
            timestampMs = nowMs,
            expiresAtMs = nowMs + playbook.ttlMinutes * 60_000L,
            playbook = playbook,
            direction = direction,
            entryPrice = entry,
            stopLoss = sl,
            tp1Price = tp1,
            tp2Price = tp2,
            netRr = netRr,
            grossRr = grossRr,
            suggestedLots = lotResult.safeLots,
            riskPctUsed = lotResult.effectiveRiskPct,
            atrM15 = atr,
            spreadAtSignal = quote.spreadPrice,
            sRawAtSignal = stress.sRaw,
            sNormAtSignal = stress.sNorm,
            regime = regime,
            session = session,
            htfBias = htfBias,
            smtState = smt,
            status = SignalStatus.ACTIVE,
            rationale = finalRationale
        )
    }

    /** Proportion Z-score test (Bab 9.2) for Resonance Mismatch Alert. */
    fun computeResonanceMismatch(
        oosWinRatePct: Double,
        liveWinRatePct: Double,
        liveTrades: Int
    ): ResonanceMismatchResult {
        val p = (oosWinRatePct / 100.0).coerceIn(0.05, 0.95)
        val pLive = (liveWinRatePct / 100.0).coerceIn(0.0, 1.0)
        val n = max(1, liveTrades)
        val se = sqrt(p * (1.0 - p) / n.toDouble())
        val z = (pLive - p) / se
        return ResonanceMismatchResult(
            oosWinRatePct = oosWinRatePct,
            liveWinRatePct = liveWinRatePct,
            liveTradesCount = liveTrades,
            zScore = z,
            isAlertTriggered = liveTrades >= 20 && z <= -2.0
        )
    }

    /**
     * Monte Carlo bootstrap simulation (>= 1,000 permutations) + 2x Cost Stress Test (Bab 9.1).
     */
    fun runMonteCarloSimulation(
        winRatePct: Double,
        avgRewardR: Double,
        riskPerTradePct: Double,
        costDragR: Double = 0.08,
        tradesPerRun: Int = 100,
        iterations: Int = 1000,
        seed: Long = 2026L
    ): MonteCarloResult {
        val rng = Random(seed)
        val wr = (winRatePct / 100.0).coerceIn(0.05, 0.95)
        val safeRisk = riskPerTradePct.coerceIn(0.1, 5.0) / 100.0
        val finalEquities = DoubleArray(iterations)
        val maxDrawdowns = DoubleArray(iterations)
        var ruinCount = 0
        var sumWin2x = 0.0
        var sumLoss2x = 0.0
        val sampleCurves = ArrayList<List<Double>>(12)
        val step2xCost = costDragR * 2.0

        for (iter in 0 until iterations) {
            var equity = 100.0
            var peak = 100.0
            var maxDd = 0.0
            var hitRuin = false
            val curve = if (iter < 12) ArrayList<Double>(tradesPerRun + 1).apply { add(100.0) } else null

            for (t in 0 until tradesPerRun) {
                val isWin = rng.nextDouble() < wr
                val rMultiple = if (isWin) (avgRewardR - step2xCost) else -(1.0 + step2xCost)
                if (isWin && rMultiple > 0) sumWin2x += rMultiple else sumLoss2x += abs(rMultiple)
                equity *= (1.0 + rMultiple * safeRisk)
                equity = max(1.0, equity)
                if (equity > peak) peak = equity
                val ddPct = ((peak - equity) / peak) * 100.0
                if (ddPct > maxDd) maxDd = ddPct
                if (equity <= 90.0) hitRuin = true
                curve?.add(equity)
            }
            finalEquities[iter] = equity
            maxDrawdowns[iter] = maxDd
            if (hitRuin) ruinCount++
            if (curve != null) sampleCurves.add(curve)
        }

        val eqList = finalEquities.toList()
        val ddList = maxDrawdowns.toList()
        val pf2x = if (sumLoss2x > 1e-6) sumWin2x / sumLoss2x else 0.0
        val maxDdP95 = Indicators.percentile(ddList, 95.0)
        val ror10 = (ruinCount.toDouble() / iterations.toDouble()) * 100.0

        return MonteCarloResult(
            iterations = iterations,
            tradesPerRun = tradesPerRun,
            medianFinalEquityPct = Indicators.percentile(eqList, 50.0),
            p5FinalEquityPct = Indicators.percentile(eqList, 5.0),
            p95FinalEquityPct = Indicators.percentile(eqList, 95.0),
            maxDdP95Pct = maxDdP95,
            riskOfRuin10Pct = ror10,
            profitFactor2xCost = pf2x,
            passesReleaseGates = pf2x > 1.20 && maxDdP95 <= 15.0 && ror10 < 2.0,
            sampleCurves = sampleCurves
        )
    }
}
