package com.example.core

import androidx.compose.runtime.Immutable
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

@Immutable
data class OverextensionCheck(
    val isOverextended: Boolean,
    val distanceAtr: Double,
    val reason: String? = null
)

@Immutable
data class PullbackEntryZone(
    val zoneLow: Double,
    val zoneHigh: Double,
    val invalidationPrice: Double,
    val label: String
)

@Immutable
data class GlobalSafetyCheck(
    val isSafeForConfluenceAlert: Boolean,
    val blockingReason: String? = null
)

/**
 * Shared institutional safety & anti-chasing guards across ALL 5 independent engines.
 */
object MarketGuards {

    /**
     * Prevents companion engines (APEX-Q, STRAT-X, PULSE-V) from screaming BUY/SELL
     * right after a blow-off spike candle or a sharp rejection wick (trap at top/bottom),
     * while still permitting healthy sustained trends.
     */
    fun checkOverextension(
        candlesM15: List<Candle>,
        entryPrice: Double,
        direction: ApexDirection,
        atr: Double,
        maxBlowoffRangeAtr: Double = 2.4
    ): OverextensionCheck {
        if (candlesM15.size < 22 || !atr.isFinite() || atr <= 0.1 || !entryPrice.isFinite() || direction == ApexDirection.NEUTRAL) {
            return OverextensionCheck(false, 0.0, null)
        }
        val closes = candlesM15.map { it.close }
        val ema20 = Indicators.emaLast(closes, 20)
        val signedDistAtr = (entryPrice - ema20) / atr

        val last = candlesM15.last()
        val liveJumpAtr = abs(entryPrice - last.close) / atr
        if (liveJumpAtr > 1.8) {
            return OverextensionCheck(
                true, abs(signedDistAtr),
                String.format(Locale.US, "Lonjakan live %.1f× ATR dari close M15 — rawan spike berita, tunggu retest!", liveJumpAtr)
            )
        }

        val range = max(last.high - last.low, 0.05)
        val body = abs(last.close - last.open)
        val upperWickRatio = (last.high - max(last.open, last.close)) / range
        val lowerWickRatio = (min(last.open, last.close) - last.low) / range

        val isBlowoffUp = direction == ApexDirection.BUY && last.close > last.open &&
            range >= atr * maxBlowoffRangeAtr && body >= atr * 1.8
        val isBlowoffDn = direction == ApexDirection.SELL && last.close < last.open &&
            range >= atr * maxBlowoffRangeAtr && body >= atr * 1.8

        if (isBlowoffUp || isBlowoffDn) {
            return OverextensionCheck(
                true, abs(signedDistAtr),
                String.format(Locale.US, "Candle lonjakan ekstrem (%.1f× ATR) — rawan koreksi tajam, tunggu retest!", range / atr)
            )
        }

        if (direction == ApexDirection.BUY && upperWickRatio > 0.58 && range > atr * 0.9) {
            return OverextensionCheck(
                true, abs(signedDistAtr),
                "Ekor penolakan atas ${(upperWickRatio * 100).toInt()}% — rawan jebakan pucuk!"
            )
        }
        if (direction == ApexDirection.SELL && lowerWickRatio > 0.58 && range > atr * 0.9) {
            return OverextensionCheck(
                true, abs(signedDistAtr),
                "Ekor penolakan bawah ${(lowerWickRatio * 100).toInt()}% — rawan jebakan dasar!"
            )
        }

        return OverextensionCheck(false, abs(signedDistAtr), null)
    }

    /**
     * Two-stage institutional entry zone: computes a realistic pullback discount band
     * so the trader does not chase market tops/bottoms blindly.
     */
    fun buildPullbackZone(
        direction: SignalDirection,
        entryPrice: Double,
        stopLoss: Double,
        atrM15: Double
    ): PullbackEntryZone {
        val safeAtr = atrM15.coerceAtLeast(1.5)
        return if (direction == SignalDirection.BUY) {
            val low = max(stopLoss + safeAtr * 0.35, entryPrice - safeAtr * 0.55)
            val high = entryPrice + safeAtr * 0.10
            PullbackEntryZone(
                zoneLow = min(low, high),
                zoneHigh = max(low, high),
                invalidationPrice = stopLoss,
                label = String.format(Locale.US, "Area BUY ideal: %.2f – %.2f", min(low, high), max(low, high))
            )
        } else {
            val low = entryPrice - safeAtr * 0.10
            val high = min(stopLoss - safeAtr * 0.35, entryPrice + safeAtr * 0.55)
            PullbackEntryZone(
                zoneLow = min(low, high),
                zoneHigh = max(low, high),
                invalidationPrice = stopLoss,
                label = String.format(Locale.US, "Area SELL ideal: %.2f – %.2f", min(low, high), max(low, high))
            )
        }
    }

    /**
     * Hard Global Safety Gate applied to ALL confluence push/voice alerts (including companion-only).
     * Eliminates false-alarm signals during NFP/CPI news spikes, rollover, weekend, cooldown, or wide spreads.
     */
    fun evaluateGlobalAlertSafety(
        session: MarketSession,
        minutesToHighImpactNews: Double?,
        spreadPrice: Double,
        atrM5: Double,
        systemState: SystemState,
        stressTier: StressTier
    ): GlobalSafetyCheck {
        return when {
            session == MarketSession.WEEKEND_STANDBY ->
                GlobalSafetyCheck(false, "Pasar tutup akhir pekan (Standby 24/5).")
            session == MarketSession.ROLLOVER_BLACKOUT ->
                GlobalSafetyCheck(false, "Jam Rollover Blackout — alert ditahan agar bebas spread ekstrem.")
            systemState == SystemState.COOLDOWN || systemState == SystemState.HALTED_LOCK ->
                GlobalSafetyCheck(false, "Proteksi ${systemState.label} aktif — alert baru dibekukan.")
            stressTier == StressTier.FRACTURE ->
                GlobalSafetyCheck(false, "Stres pasar ekstrem (Fracture ≥ P95) — alert dibekukan.")
            minutesToHighImpactNews != null && minutesToHighImpactNews in -15.0..15.0 ->
                GlobalSafetyCheck(false, String.format(Locale.US, "Berita USD High-Impact (%.0f mnt) — alert ditahan!", minutesToHighImpactNews))
            atrM5 > 0.25 && (spreadPrice / atrM5) > 0.22 ->
                GlobalSafetyCheck(false, String.format(Locale.US, "Spread melebar (%.0f%% ATR_M5) — alert ditahan.", (spreadPrice / atrM5) * 100.0))
            else -> GlobalSafetyCheck(true, null)
        }
    }
}
