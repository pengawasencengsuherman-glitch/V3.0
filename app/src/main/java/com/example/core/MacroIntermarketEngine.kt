package com.example.core

import androidx.compose.runtime.Immutable
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@Immutable
data class MacroFactorVote(
    val id: String,
    val name: String,
    val readout: String,
    val vote: Int, // +1 bullish gold, -1 bearish gold, 0 neutral
    val weight: Double
)

@Immutable
data class MacroEngineSignal(
    val idempotencyKey: String,
    val timestampMs: Long,
    val direction: ApexDirection,
    val convictionPct: Int, // 0..100
    val dxyVote: Int,
    val yieldVote: Int,
    val silverVote: Int,
    val smtVote: Int,
    val factors: List<MacroFactorVote>,
    val summary: String,
    val isActionable: Boolean,
    val isLiquidityHealthy: Boolean = true
)

/**
 * MACRO-X V1 — Fifth Strictly Orthogonal Engine (TRUE Data-Source Independence!).
 * Reads ZERO gold OHLCV indicators. Evaluates purely external intermarket drivers of XAUUSD:
 * 1. US Dollar Index (DXY / DX-Y.NYB) inverse pressure & short-term candle slope
 * 2. US 10-Year Treasury Yield (^TNX) real-rate headwind/tailwind
 * 3. Silver Futures (SI=F) precious-metals cross-confirmation
 * 4. XAU vs DXY SMT Institutional Divergence
 * 5. Cross-Venue Execution Quality (live spread vs ATR & active liquidity session)
 */
object MacroIntermarketEngine {

    const val ACTIONABLE_CONVICTION_THRESHOLD = 55
    private const val MIN_AGREEING_MACRO_FACTORS = 2

    fun evaluate(
        nowMs: Long,
        macro: MacroSnapshot,
        quote: LiveQuote?,
        atrM5: Double,
        session: MarketSession
    ): MacroEngineSignal {
        // 1. DXY Inverse Pressure (falling DXY => bullish XAU)
        val (dxyVote, dxyReadout) = run {
            val chg = macro.dxyChangePct
            val candles = macro.dxyCandles
            val slopeVote = if (candles.size >= 6) {
                val delta = candles.last().close - candles[candles.size - 6].close
                val pctMove = if (candles[candles.size - 6].close > 0) (delta / candles[candles.size - 6].close) * 100.0 else 0.0
                when {
                    pctMove <= -0.04 -> 1
                    pctMove >= 0.04 -> -1
                    else -> 0
                }
            } else 0

            val dayVote = when {
                chg == null -> 0
                chg <= -0.10 -> 1
                chg >= 0.10 -> -1
                else -> 0
            }

            val finalVote = when {
                slopeVote != 0 && dayVote != 0 && slopeVote == dayVote -> slopeVote
                slopeVote != 0 -> slopeVote
                else -> dayVote
            }
            val text = macro.dxyPrice?.let { p ->
                val chgTxt = chg?.let { String.format(Locale.US, "%+.2f%%", it) } ?: "—"
                String.format(Locale.US, "%.2f (%s)", p, chgTxt)
            } ?: "Data DXY offline"
            finalVote to text
        }

        // 2. US 10-Year Yield Inverse Pressure (falling yields => bullish XAU)
        val (yieldVote, yieldReadout) = run {
            val y = macro.us10yYield
            val chg = macro.us10yChangePct
            val v = when {
                chg == null -> 0
                chg <= -0.45 -> 1
                chg >= 0.45 -> -1
                else -> 0
            }
            val text = y?.let {
                val chgTxt = chg?.let { c -> String.format(Locale.US, "%+.2f%%", c) } ?: "—"
                String.format(Locale.US, "%.3f%% (%s)", it, chgTxt)
            } ?: "Data US10Y offline"
            v to text
        }

        // 3. Silver (SI=F) Precious-Metals Correlation (rising silver => confirms bullish gold)
        val (silverVote, silverReadout) = run {
            val p = macro.xagPrice
            val chg = macro.xagChangePct
            val v = when {
                chg == null -> 0
                chg >= 0.25 -> 1
                chg <= -0.25 -> -1
                else -> 0
            }
            val text = p?.let {
                val chgTxt = chg?.let { c -> String.format(Locale.US, "%+.2f%%", c) } ?: "—"
                String.format(Locale.US, "$%.2f (%s)", it, chgTxt)
            } ?: "Data XAG offline"
            v to text
        }

        // 4. Cross-Market SMT Divergence (XAU vs DXY structural non-confirmation)
        val (smtVote, smtReadout) = when (macro.smtDivergence) {
            SmtDivergenceState.BULLISH_SMT -> 1 to "SMT Bullish (DXY HH, XAU tahan LL)"
            SmtDivergenceState.BEARISH_SMT -> -1 to "SMT Bearish (DXY LL, XAU gagal HH)"
            SmtDivergenceState.NONE -> 0 to "Selaras normal"
            SmtDivergenceState.UNAVAILABLE -> 0 to "Menunggu bar DXY"
        }

        // 5. Execution Liquidity & Spread Health (acts as confidence stabilizer, directionally neutral)
        val spreadRatio = if (quote != null && atrM5 > 0.1) quote.spreadPrice / atrM5 else 1.0
        val liqHealthy = session.isTradable && quote != null && spreadRatio <= 0.18
        val liqReadout = if (quote != null) {
            "${session.label.take(10)} · ${(spreadRatio * 100).roundToInt()}% ATR"
        } else "Quote offline"

        val factors = listOf(
            MacroFactorVote("dxy", "DXY Inverse Pressure", dxyReadout, dxyVote, 0.34),
            MacroFactorVote("us10y", "US 10Y Real Yield", yieldReadout, yieldVote, 0.24),
            MacroFactorVote("silver", "Silver (SI=F) Confirm", silverReadout, silverVote, 0.22),
            MacroFactorVote("smt", "SMT Gold vs DXY", smtReadout, smtVote, 0.20)
        )

        val directionalFactors = listOf(dxyVote, yieldVote, silverVote, smtVote)
        val rawScore = factors.sumOf { it.vote * it.weight } // -1..+1
        val baseConviction = (abs(rawScore) * 100.0).roundToInt().coerceIn(0, 100)
        val convictionPct = if (liqHealthy) baseConviction else (baseConviction * 0.75).roundToInt()

        val direction = when {
            rawScore >= 0.22 -> ApexDirection.BUY
            rawScore <= -0.22 -> ApexDirection.SELL
            else -> ApexDirection.NEUTRAL
        }

        val agreeing = directionalFactors.count { v ->
            (direction == ApexDirection.BUY && v > 0) || (direction == ApexDirection.SELL && v < 0)
        }
        val opposite = directionalFactors.count { v ->
            (direction == ApexDirection.BUY && v < 0) || (direction == ApexDirection.SELL && v > 0)
        }

        val hasData = macro.dxyPrice != null || macro.xagPrice != null || macro.us10yYield != null
        val isMacroStale = macro.updatedAtMs > 0L && (nowMs - macro.updatedAtMs) > 20L * 60_000L
        val isActionable = hasData &&
            !isMacroStale &&
            direction != ApexDirection.NEUTRAL &&
            agreeing >= MIN_AGREEING_MACRO_FACTORS &&
            opposite == 0 &&
            convictionPct >= ACTIONABLE_CONVICTION_THRESHOLD

        val summary = when {
            !hasData -> "MACRO-X menunggu data eksternal DXY / US10Y / Silver."
            isMacroStale -> "Data makro usang (>20 mnt) — menunggu sinkronisasi ulang DXY/US10Y/XAG."
            isActionable -> "MACRO-X ${direction.label} ($convictionPct%): $agreeing/4 penggerak makro ($dxyReadout · $liqReadout) searah."
            direction != ApexDirection.NEUTRAL && opposite > 0 -> "MACRO-X campuran ($agreeing searah vs $opposite lawan) — validasi makro belum bersih."
            else -> "MACRO-X netral ($liqReadout). Belum ada dorongan DXY/Yield/Silver kuat."
        }

        // Bucket to M15 bar boundary (900_000 ms) so confluence alerts never spam every 60 seconds
        val bucket = nowMs / (15L * 60_000L)
        return MacroEngineSignal(
            idempotencyKey = "MAC-${direction.name.first()}-$bucket",
            timestampMs = nowMs,
            direction = direction,
            convictionPct = convictionPct,
            dxyVote = dxyVote,
            yieldVote = yieldVote,
            silverVote = silverVote,
            smtVote = smtVote,
            factors = factors + MacroFactorVote("liq", "Likuiditas & Spread", liqReadout, 0, 0.0),
            summary = summary,
            isActionable = isActionable,
            isLiquidityHealthy = liqHealthy
        )
    }
}
