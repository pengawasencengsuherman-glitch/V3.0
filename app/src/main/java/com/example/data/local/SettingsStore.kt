package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.EngineConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "zuhri_engine_prefs_v3")

class SettingsStore(private val context: Context) {

    private object Keys {
        val EQUITY = doublePreferencesKey("equity_usd")
        val BASE_RISK = doublePreferencesKey("base_risk_pct")
        val CONTRACT_SIZE = doublePreferencesKey("contract_size_oz")
        val COMMISSION = doublePreferencesKey("commission_rt_per_lot")
        val SLIPPAGE = doublePreferencesKey("slippage_buffer_usd")
        val LOT_STEP = doublePreferencesKey("lot_step")
        val MIN_LOT = doublePreferencesKey("min_lot")
        val OPEN_CORR_RISK = doublePreferencesKey("open_corr_risk_pct")
        val OOS_WR = doublePreferencesKey("oos_benchmark_wr_pct")
        val POLL_SEC = intPreferencesKey("polling_interval_sec")
        val SERVICE_ENABLED = booleanPreferencesKey("service_enabled")
        val NOTIFY_SIGNAL = booleanPreferencesKey("notify_on_signal")
        val NOTIFY_CONFLUENCE = booleanPreferencesKey("notify_on_confluence")
        val VOICE_ALERT_CONFLUENCE = booleanPreferencesKey("voice_alert_on_confluence")
        val BROKER_PRESET = stringPreferencesKey("broker_preset")
        val DAILY_START_EQ = doublePreferencesKey("daily_start_eq")
        val WEEKLY_START_EQ = doublePreferencesKey("weekly_start_eq")
        val MONTHLY_START_EQ = doublePreferencesKey("monthly_start_eq")
        val DAILY_REALIZED = doublePreferencesKey("daily_realized_pnl")
        val WEEKLY_REALIZED = doublePreferencesKey("weekly_realized_pnl")
        val MONTHLY_REALIZED = doublePreferencesKey("monthly_realized_pnl")
        val FLOATING_PNL = doublePreferencesKey("floating_pnl")
        val COOLDOWN_UNTIL = longPreferencesKey("cooldown_until_ms")
        val CONSEC_LOSSES = intPreferencesKey("consec_losses")
        val LAST_DAY_KEY = stringPreferencesKey("last_day_key")
        val LAST_WEEK_KEY = stringPreferencesKey("last_week_key")
        val LAST_MONTH_KEY = stringPreferencesKey("last_month_key")
        val SHADOW_WINS = intPreferencesKey("shadow_wins")
        val SHADOW_LOSSES = intPreferencesKey("shadow_losses")
        val SHADOW_NET_R = doublePreferencesKey("shadow_net_r")
        val BROKER_SPREAD_OFFSET = doublePreferencesKey("broker_spread_offset_usd")
        val ADAPTIVE_WEIGHTS_JSON = stringPreferencesKey("adaptive_weights_json")
        val MIN_CONFLUENCE_ALERTS = intPreferencesKey("min_confluence_alerts")
        val BE_PROTECTED_KEYS = stringPreferencesKey("be_protected_signal_keys")
        val QUIET_HOURS_ENABLED = booleanPreferencesKey("quiet_hours_enabled")
        val QUIET_START_WIB = intPreferencesKey("quiet_start_hour_wib")
        val QUIET_END_WIB = intPreferencesKey("quiet_end_hour_wib")
    }

    val configFlow: Flow<EngineConfig> = context.dataStore.data.map { p ->
        val equity = p[Keys.EQUITY] ?: 1000.0
        EngineConfig(
            equityUsd = equity,
            baseRiskPct = p[Keys.BASE_RISK] ?: 1.0,
            contractSizeOz = p[Keys.CONTRACT_SIZE] ?: 100.0,
            commissionRtPerLot = p[Keys.COMMISSION] ?: 7.0,
            slippageBufferUsd = p[Keys.SLIPPAGE] ?: 0.20,
            lotStep = p[Keys.LOT_STEP] ?: 0.01,
            minLot = p[Keys.MIN_LOT] ?: 0.01,
            openCorrelatedRiskPct = p[Keys.OPEN_CORR_RISK] ?: 0.0,
            oosBenchmarkWrPct = p[Keys.OOS_WR] ?: 52.0,
            pollingIntervalSec = (p[Keys.POLL_SEC] ?: 3).coerceIn(2, 30),
            serviceEnabled = p[Keys.SERVICE_ENABLED] ?: true,
            notifyOnSignal = p[Keys.NOTIFY_SIGNAL] ?: true,
            notifyOnConfluence = p[Keys.NOTIFY_CONFLUENCE] ?: true,
            voiceAlertOnConfluence = p[Keys.VOICE_ALERT_CONFLUENCE] ?: true,
            brokerPreset = p[Keys.BROKER_PRESET] ?: "ECN_RAW",
            dailyStartEquityUsd = p[Keys.DAILY_START_EQ] ?: equity,
            weeklyStartEquityUsd = p[Keys.WEEKLY_START_EQ] ?: equity,
            monthlyStartEquityUsd = p[Keys.MONTHLY_START_EQ] ?: equity,
            dailyRealizedPnlUsd = p[Keys.DAILY_REALIZED] ?: 0.0,
            weeklyRealizedPnlUsd = p[Keys.WEEKLY_REALIZED] ?: 0.0,
            monthlyRealizedPnlUsd = p[Keys.MONTHLY_REALIZED] ?: 0.0,
            currentFloatingPnlUsd = p[Keys.FLOATING_PNL] ?: 0.0,
            cooldownUntilMs = p[Keys.COOLDOWN_UNTIL] ?: 0L,
            consecutiveLosses = p[Keys.CONSEC_LOSSES] ?: 0,
            brokerSpreadOffsetUsd = (p[Keys.BROKER_SPREAD_OFFSET] ?: 0.0).coerceIn(0.0, 2.0),
            minConfluenceAlerts = (p[Keys.MIN_CONFLUENCE_ALERTS] ?: 3).coerceIn(2, 5),
            quietHoursEnabled = p[Keys.QUIET_HOURS_ENABLED] ?: true,
            quietStartHourWib = (p[Keys.QUIET_START_WIB] ?: 23).coerceIn(0, 23),
            quietEndHourWib = (p[Keys.QUIET_END_WIB] ?: 7).coerceIn(0, 23)
        )
    }

    suspend fun updateConfig(transform: (EngineConfig) -> EngineConfig) {
        context.dataStore.edit { p ->
            val currEq = p[Keys.EQUITY] ?: 1000.0
            val current = EngineConfig(
                equityUsd = currEq,
                baseRiskPct = p[Keys.BASE_RISK] ?: 1.0,
                contractSizeOz = p[Keys.CONTRACT_SIZE] ?: 100.0,
                commissionRtPerLot = p[Keys.COMMISSION] ?: 7.0,
                slippageBufferUsd = p[Keys.SLIPPAGE] ?: 0.20,
                lotStep = p[Keys.LOT_STEP] ?: 0.01,
                minLot = p[Keys.MIN_LOT] ?: 0.01,
                openCorrelatedRiskPct = p[Keys.OPEN_CORR_RISK] ?: 0.0,
                oosBenchmarkWrPct = p[Keys.OOS_WR] ?: 52.0,
                pollingIntervalSec = p[Keys.POLL_SEC] ?: 3,
                serviceEnabled = p[Keys.SERVICE_ENABLED] ?: true,
                notifyOnSignal = p[Keys.NOTIFY_SIGNAL] ?: true,
                notifyOnConfluence = p[Keys.NOTIFY_CONFLUENCE] ?: true,
                voiceAlertOnConfluence = p[Keys.VOICE_ALERT_CONFLUENCE] ?: true,
                brokerPreset = p[Keys.BROKER_PRESET] ?: "ECN_RAW",
                dailyStartEquityUsd = p[Keys.DAILY_START_EQ] ?: currEq,
                weeklyStartEquityUsd = p[Keys.WEEKLY_START_EQ] ?: currEq,
                monthlyStartEquityUsd = p[Keys.MONTHLY_START_EQ] ?: currEq,
                dailyRealizedPnlUsd = p[Keys.DAILY_REALIZED] ?: 0.0,
                weeklyRealizedPnlUsd = p[Keys.WEEKLY_REALIZED] ?: 0.0,
                monthlyRealizedPnlUsd = p[Keys.MONTHLY_REALIZED] ?: 0.0,
                currentFloatingPnlUsd = p[Keys.FLOATING_PNL] ?: 0.0,
                cooldownUntilMs = p[Keys.COOLDOWN_UNTIL] ?: 0L,
                consecutiveLosses = p[Keys.CONSEC_LOSSES] ?: 0,
                brokerSpreadOffsetUsd = (p[Keys.BROKER_SPREAD_OFFSET] ?: 0.0).coerceIn(0.0, 2.0),
                minConfluenceAlerts = (p[Keys.MIN_CONFLUENCE_ALERTS] ?: 3).coerceIn(2, 5),
                quietHoursEnabled = p[Keys.QUIET_HOURS_ENABLED] ?: true,
                quietStartHourWib = (p[Keys.QUIET_START_WIB] ?: 23).coerceIn(0, 23),
                quietEndHourWib = (p[Keys.QUIET_END_WIB] ?: 7).coerceIn(0, 23)
            )
            val next = transform(current)
            p[Keys.EQUITY] = next.equityUsd
            p[Keys.BASE_RISK] = next.baseRiskPct
            p[Keys.CONTRACT_SIZE] = next.contractSizeOz
            p[Keys.COMMISSION] = next.commissionRtPerLot
            p[Keys.SLIPPAGE] = next.slippageBufferUsd
            p[Keys.LOT_STEP] = next.lotStep
            p[Keys.MIN_LOT] = next.minLot
            p[Keys.OPEN_CORR_RISK] = next.openCorrelatedRiskPct
            p[Keys.OOS_WR] = next.oosBenchmarkWrPct
            p[Keys.POLL_SEC] = next.pollingIntervalSec
            p[Keys.SERVICE_ENABLED] = next.serviceEnabled
            p[Keys.NOTIFY_SIGNAL] = next.notifyOnSignal
            p[Keys.NOTIFY_CONFLUENCE] = next.notifyOnConfluence
            p[Keys.VOICE_ALERT_CONFLUENCE] = next.voiceAlertOnConfluence
            p[Keys.BROKER_PRESET] = next.brokerPreset
            p[Keys.DAILY_START_EQ] = next.dailyStartEquityUsd
            p[Keys.WEEKLY_START_EQ] = next.weeklyStartEquityUsd
            p[Keys.MONTHLY_START_EQ] = next.monthlyStartEquityUsd
            p[Keys.DAILY_REALIZED] = next.dailyRealizedPnlUsd
            p[Keys.WEEKLY_REALIZED] = next.weeklyRealizedPnlUsd
            p[Keys.MONTHLY_REALIZED] = next.monthlyRealizedPnlUsd
            p[Keys.FLOATING_PNL] = next.currentFloatingPnlUsd
            p[Keys.COOLDOWN_UNTIL] = next.cooldownUntilMs
            p[Keys.CONSEC_LOSSES] = next.consecutiveLosses
            p[Keys.BROKER_SPREAD_OFFSET] = next.brokerSpreadOffsetUsd.coerceIn(0.0, 2.0)
            p[Keys.MIN_CONFLUENCE_ALERTS] = next.minConfluenceAlerts.coerceIn(2, 5)
            p[Keys.QUIET_HOURS_ENABLED] = next.quietHoursEnabled
            p[Keys.QUIET_START_WIB] = next.quietStartHourWib.coerceIn(0, 23)
            p[Keys.QUIET_END_WIB] = next.quietEndHourWib.coerceIn(0, 23)
        }
    }

    suspend fun checkAndRollDailyKey(newDayKey: String) {
        context.dataStore.edit { p ->
            val eq = p[Keys.EQUITY] ?: 1000.0
            if (p[Keys.LAST_DAY_KEY] != newDayKey) {
                p[Keys.LAST_DAY_KEY] = newDayKey
                p[Keys.DAILY_START_EQ] = eq
                p[Keys.DAILY_REALIZED] = 0.0
            }

            val monthKey = newDayKey.take(7)
            if (monthKey.length == 7 && p[Keys.LAST_MONTH_KEY] != monthKey) {
                p[Keys.LAST_MONTH_KEY] = monthKey
                p[Keys.MONTHLY_START_EQ] = eq
                p[Keys.MONTHLY_REALIZED] = 0.0
            }

            val weekKey = computeWeekKey(newDayKey)
            if (weekKey != null && p[Keys.LAST_WEEK_KEY] != weekKey) {
                p[Keys.LAST_WEEK_KEY] = weekKey
                p[Keys.WEEKLY_START_EQ] = eq
                p[Keys.WEEKLY_REALIZED] = 0.0
            }
        }
    }

    private fun computeWeekKey(dayKey: String): String? {
        return runCatching {
            val tz = TimeZone.getTimeZone("America/New_York")
            val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = tz }
            val date = fmt.parse(dayKey) ?: return@runCatching null
            val cal = Calendar.getInstance(tz).apply {
                firstDayOfWeek = Calendar.MONDAY
                minimalDaysInFirstWeek = 4
                time = date
            }
            "${cal.get(Calendar.YEAR)}-W${cal.get(Calendar.WEEK_OF_YEAR)}"
        }.getOrNull()
    }

    suspend fun loadShadowStats(): Triple<Int, Int, Double> {
        val p = context.dataStore.data.first()
        return Triple(
            p[Keys.SHADOW_WINS] ?: 0,
            p[Keys.SHADOW_LOSSES] ?: 0,
            p[Keys.SHADOW_NET_R] ?: 0.0
        )
    }

    suspend fun saveShadowStats(wins: Int, losses: Int, netR: Double) {
        context.dataStore.edit { p ->
            p[Keys.SHADOW_WINS] = wins.coerceAtLeast(0)
            p[Keys.SHADOW_LOSSES] = losses.coerceAtLeast(0)
            p[Keys.SHADOW_NET_R] = if (netR.isFinite()) netR else 0.0
        }
    }

    suspend fun loadAdaptiveWeightsJson(): String? {
        return context.dataStore.data.first()[Keys.ADAPTIVE_WEIGHTS_JSON]
    }

    suspend fun saveAdaptiveWeightsJson(json: String) {
        context.dataStore.edit { p ->
            p[Keys.ADAPTIVE_WEIGHTS_JSON] = json
        }
    }

    suspend fun loadBeProtectedKeys(): Set<String> {
        val raw = context.dataStore.data.first()[Keys.BE_PROTECTED_KEYS].orEmpty()
        if (raw.isBlank()) return emptySet()
        return raw.split('|').filter { it.isNotBlank() }.toSet()
    }

    suspend fun saveBeProtectedKeys(keys: Set<String>) {
        context.dataStore.edit { p ->
            p[Keys.BE_PROTECTED_KEYS] = keys.toList().takeLast(50).joinToString("|")
        }
    }
}