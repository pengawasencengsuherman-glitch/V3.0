package com.example.data

import com.example.core.AdaptiveWeightTracker
import com.example.core.ApexQuantEngine
import com.example.core.AuditLogItem
import com.example.core.BackupPayload
import com.example.core.BackupSerializer
import com.example.core.BasisCalibrator
import com.example.core.Candle
import com.example.core.ChartTimeframe
import com.example.core.DualEngineConfluence
import com.example.core.EconomicEvent
import com.example.core.EngineConfig
import com.example.core.EnginePerfStat
import com.example.core.EngineSnapshot
import com.example.core.FeedSource
import com.example.core.IndicatorSnapshot
import com.example.core.Indicators
import com.example.core.LiveQuote
import com.example.core.MacroSnapshot
import com.example.core.MacroIntermarketEngine
import com.example.core.MarketGuards
import com.example.core.MarketRegime
import com.example.core.MarketSession
import com.example.core.MarketSessionClock
import com.example.core.PulseVolEngine
import com.example.core.SignalAutoResolver
import com.example.core.SignalDirection
import com.example.core.SignalStatus
import com.example.core.StratStructEngine
import com.example.core.StressTier
import com.example.core.SystemState
import com.example.core.TradingSignal
import com.example.core.ZfCoreEngine
import com.example.data.local.AuditLogEntity
import com.example.data.local.SessionSnapshotEntity
import com.example.data.local.SettingsStore
import com.example.data.local.SignalEntity
import com.example.data.local.VaultDatabase
import com.example.service.SignalNotifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.max

/**
 * Single-source-of-truth 24/5 repository coordinating free live data feeds,
 * bad-tick filtering, ZF-Core V3.0 math evaluation, Room Archival Vault, and alerts.
 */
class ZuhriRepository(
    private val marketClient: FreeMarketClient,
    private val database: VaultDatabase,
    private val settingsStore: SettingsStore,
    private val notifier: SignalNotifier
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var engineJob: Job? = null
    private var slowSyncJob: Job? = null
    private val recomputeMutex = Mutex()
    private val isBootstrapping = AtomicBoolean(false)

    private val _snapshot = MutableStateFlow(EngineSnapshot())
    val snapshot: StateFlow<EngineSnapshot> = _snapshot.asStateFlow()

    val configFlow: Flow<EngineConfig> = settingsStore.configFlow

    val signalsFlow: Flow<List<TradingSignal>> =
        database.signalDao().observeSignals().map { list -> list.map { it.toDomain() } }

    val auditLogsFlow: Flow<List<AuditLogItem>> =
        database.auditLogDao().observeLogs().map { list -> list.map { it.toDomain() } }

    private var sRawHistory: MutableList<Double> = mutableListOf()
    private var lastConfirmedQuote: LiveQuote? = null
    private var lastEvaluatedM15BarTs: Long = 0L
    private var pendingRegime: MarketRegime? = null
    private var pendingRegimeStreak: Int = 0
    private var activeRegime: MarketRegime = MarketRegime.TRANSITION
    private var stableBarsAfterCooldown: Int = 0
    private var lastNotifiedConfluenceKey: String? = null
    private var lastConfluenceAlertAtMs: Long = 0L
    private var lastConfluenceAlertDir: SignalDirection? = null
    private var lastAutoCooldownTriggerMs: Long = 0L
    private var lastMilestoneTp1Key: String? = null
    private var lastMilestoneSlKey: String? = null
    private var lastMilestoneBeKey: String? = null
    private var lastStatusNotifMs: Long = 0L
    private var lastStatusStateKey: String = ""
    private val rollingSpreadSamples = ArrayDeque<Double>()
    private val rangingZDriftSamples = ArrayDeque<Double>()
    private var currentConfig: EngineConfig = EngineConfig()

    // Cached 60-day M15 GC=F history for deep walk-forward backtests (zero extra network calls)
    @Volatile
    var warmupM15Cache: List<Candle> = emptyList()
        private set

    // Lightweight live Bid/Ask shadow paper-tracker + online adaptive engine weights (persisted in DataStore)
    private data class ShadowPosition(
        val key: String,
        val dir: SignalDirection,
        val entry: Double,
        val sl: Double,
        val tp1: Double,
        val engines: Set<String> = emptySet(),
        val movedToBe: Boolean = false
    )
    private var activeShadow: ShadowPosition? = null
    private var shadowWins = 0
    private var shadowLosses = 0
    private var shadowNetR = 0.0
    private var adaptiveStats: Map<String, EnginePerfStat> = AdaptiveWeightTracker.emptyMap()
    private val beProtectedKeys = mutableSetOf<String>()
    private var lastAutoResolveCheckMs = 0L

    private var lastOhlcvSyncMs = 0L
    private var lastMacroSyncMs = 0L
    private var lastCalendarSyncMs = 0L

    init {
        scope.launch {
            settingsStore.configFlow.collect { cfg ->
                currentConfig = cfg
            }
        }
        scope.launch {
            loadVaultHistory()
            val (w, l, r) = runCatching { settingsStore.loadShadowStats() }.getOrDefault(Triple(0, 0, 0.0))
            shadowWins = w
            shadowLosses = l
            shadowNetR = r
            val weightsJson = runCatching { settingsStore.loadAdaptiveWeightsJson() }.getOrNull()
            val loadedWeights = AdaptiveWeightTracker.deserialize(weightsJson)
            if (loadedWeights.isNotEmpty()) {
                adaptiveStats = loadedWeights
            }
            val loadedBe = runCatching { settingsStore.loadBeProtectedKeys() }.getOrDefault(emptySet())
            beProtectedKeys.addAll(loadedBe)
        }
    }

    fun startEngineLoop() {
        if (engineJob?.isActive == true && slowSyncJob?.isActive == true) return
        stopEngineLoop()

        // Fast decoupled live quote loop (never blocked by slow Yahoo/Calendar timeouts!)
        engineJob = scope.launch {
            logAudit("INFO", "Engine 24/5 Aktif", "Loop harga live terpisah dari sync OHLCV/Makro (anti-lag).")
            refreshAllNow()

            while (isActive) {
                val now = System.currentTimeMillis()
                val session = MarketSessionClock.currentSession(now)
                val pollMs = if (session == MarketSession.WEEKEND_STANDBY) {
                    30_000L
                } else {
                    (currentConfig.pollingIntervalSec.coerceIn(2, 30)) * 1000L
                }

                try {
                    settingsStore.checkAndRollDailyKey(MarketSessionClock.nyDayKey(now))
                    tickQuote()
                    recomputeEngineState(System.currentTimeMillis())
                } catch (e: Exception) {
                    _snapshot.update { it.copy(lastError = e.message ?: "Gangguan feed harga") }
                }

                delay(pollMs)
            }
        }

        // Independent background slow-sync loop for parallel OHLCV, Macro, and Calendar
        slowSyncJob = scope.launch {
            delay(4_000L) // give initial refreshAllNow() time to finish first
            while (isActive) {
                val now = System.currentTimeMillis()
                val session = MarketSessionClock.currentSession(now)
                try {
                    val ohlcvInterval = if (session == MarketSession.WEEKEND_STANDBY) 300_000L else 60_000L
                    if (now - lastOhlcvSyncMs >= ohlcvInterval) {
                        refreshOhlcv()
                    }
                    if (now - lastMacroSyncMs >= 120_000L) {
                        refreshMacro()
                    }
                    if (now - lastCalendarSyncMs >= 15 * 60_000L) {
                        refreshCalendar()
                    }
                    if (sRawHistory.size < ZfCoreEngine.MIN_WARMUP_SESSIONS) {
                        bootstrapWarmupVault()
                    }
                } catch (e: Exception) {
                    _snapshot.update { it.copy(lastError = e.message ?: "Gangguan sinkronisasi candle") }
                }
                delay(15_000L)
            }
        }
    }

    fun stopEngineLoop() {
        engineJob?.cancel()
        engineJob = null
        slowSyncJob?.cancel()
        slowSyncJob = null
    }

    fun onNetworkReconnected() {
        marketClient.resetBackoff()
        scope.launch {
            refreshAllNow()
        }
    }

    suspend fun refreshAllNow() {
        _snapshot.update { it.copy(isSyncing = true, lastError = null) }
        try {
            loadVaultHistory()
            coroutineScope {
                val qDef = async { tickQuote() }
                val cDef = async { refreshOhlcv() }
                val mDef = async { refreshMacro() }
                val calDef = async { refreshCalendar() }
                qDef.await()
                cDef.await()
                mDef.await()
                calDef.await()
            }
            if (sRawHistory.size < ZfCoreEngine.MIN_WARMUP_SESSIONS) {
                bootstrapWarmupVault()
            }
            recomputeEngineState(System.currentTimeMillis())
        } catch (e: Exception) {
            _snapshot.update { it.copy(lastError = e.message ?: "Gagal menyegarkan data live") }
        } finally {
            _snapshot.update { it.copy(isSyncing = false) }
        }
    }

    private suspend fun loadVaultHistory() = withContext(Dispatchers.IO) {
        val rows = database.sessionSnapshotDao().getAllAscending()
        if (rows.isNotEmpty()) {
            sRawHistory = rows.map { it.sRaw }.toMutableList()
            val lastChecksum = rows.last().checksum
            _snapshot.update {
                it.copy(
                    vaultSessionsCount = rows.size,
                    vaultChecksum = lastChecksum
                )
            }
        }
    }

    /** Bootstraps >= 60-120 sessions of REAL COMEX GC=F M15 history into Room Archival Vault. */
    private suspend fun bootstrapWarmupVault() {
        if (!isBootstrapping.compareAndSet(false, true)) return
        try {
            val history = marketClient.fetchWarmupHistory()
            if (history.size < 40) return
            if (history.size >= 100) {
                warmupM15Cache = history
            }

            val vwapSeries = Indicators.sessionVwapSeries(history)
            val entities = ArrayList<SessionSnapshotEntity>(history.size)
            val computedSRaws = ArrayList<Double>(history.size)

            val startIdx = max(20, history.size - 400)
            for (i in startIdx until history.size) {
                val c = history[i]
                val window = history.subList(max(0, i - 25), i + 1)
                val atr = max(Indicators.wilderAtr(window, 14), 0.5)
                val vwap = vwapSeries[i]
                val zDrift = (c.close - vwap) / atr
                val medVol = Indicators.medianVolumeSameHour(window, c.timestampMs, 20)
                // Prevent zero-volume proxy candles from artificially crushing sRaw to 0.25*|zDrift|
                val safeVol = if (c.volume > 0.0) c.volume else max(medVol, 1.0)
                val vRatio = safeVol / max(medVol, 1.0)
                val sRaw = ZfCoreEngine.computeSRawValue(zDrift, vRatio)
                val adx = Indicators.wilderAdx(window, 14)
                val er = Indicators.kaufmanEr(window.map { it.close }, 14)
                val regime = ZfCoreEngine.classifyRegime2x2(adx, er)
                val payload = "${c.timestampMs}|${"%.2f".format(c.close)}|${"%.4f".format(sRaw)}"
                val checksum = Indicators.sha256Short(payload)

                computedSRaws.add(sRaw)
                entities.add(
                    SessionSnapshotEntity(
                        barTimestampMs = c.timestampMs,
                        closePrice = c.close,
                        atrM15 = atr,
                        sRaw = sRaw,
                        zDrift = zDrift,
                        vRatio = vRatio,
                        spreadEstimate = 0.25,
                        regime = regime.name,
                        checksum = checksum
                    )
                )
            }

            withContext(Dispatchers.IO) {
                database.sessionSnapshotDao().upsertAll(entities)
                database.sessionSnapshotDao().pruneOldest()
            }
            sRawHistory = computedSRaws
            _snapshot.update {
                it.copy(
                    vaultSessionsCount = entities.size,
                    vaultChecksum = entities.lastOrNull()?.checksum ?: "-"
                )
            }
            logAudit(
                "INFO",
                "Warmup Archival Vault Selesai",
                "Memuat ${entities.size} snapshot historis COMEX GC=F (checksum ${entities.lastOrNull()?.checksum ?: "-"})."
            )
        } finally {
            isBootstrapping.set(false)
        }
    }

    private suspend fun tickQuote() {
        val currentSpreadRef = _snapshot.value.indicators.medianSpreadSameHour.coerceIn(0.15, 1.0)
        val fetched = marketClient.fetchLiveQuote(currentSpreadRef) ?: return

        // Bad-tick spike filter (Bab 8.1): reject > 4 * ATR_M5 outlier on single jump
        val prev = lastConfirmedQuote
        val atrM5 = _snapshot.value.indicators.atrM5
        if (prev != null && atrM5 > 0.5) {
            val jump = abs(fetched.mid - prev.mid)
            if (jump > atrM5 * 4.5 && fetched.quoteTimestampMs <= prev.quoteTimestampMs + 2000L) {
                logAudit("GATE", "Bad-Tick Difilter", "Lompatan harga $${"%.2f".format(jump)} > 4.5×ATR_M5 diabaikan.")
                return
            }
        }

        if (!fetched.isEstimatedSpread && fetched.spreadPrice in 0.01..5.0) {
            rollingSpreadSamples.addLast(fetched.spreadPrice)
            while (rollingSpreadSamples.size > 120) rollingSpreadSamples.removeFirst()
        }

        lastConfirmedQuote = fetched
        _snapshot.update {
            it.copy(
                prevMidPrice = prev?.mid ?: fetched.mid,
                quote = fetched,
                ntpDriftMs = marketClient.lastClockDriftMs,
                lastError = null
            )
        }
    }

    private suspend fun refreshOhlcv() = coroutineScope {
        val m5Def = async { marketClient.fetchGoldCandles(ChartTimeframe.M5) }
        val m15Def = async { marketClient.fetchGoldCandles(ChartTimeframe.M15) }
        val h1Def = async { marketClient.fetchGoldCandles(ChartTimeframe.H1) }
        val m5Res = m5Def.await()
        val m15Res = m15Def.await()
        val h1Res = h1Def.await()
        lastOhlcvSyncMs = System.currentTimeMillis()

        _snapshot.update { curr ->
            curr.copy(
                candlesM5 = m5Res?.first ?: curr.candlesM5,
                candlesM15 = m15Res?.first ?: curr.candlesM15,
                candlesH1 = h1Res?.first ?: curr.candlesH1,
                ohlcvSource = m15Res?.second ?: curr.ohlcvSource
            )
        }
    }

    private suspend fun refreshMacro() = coroutineScope {
        val dxyDef = async { marketClient.fetchYahooSymbol("DX-Y.NYB", "15m", "2d") }
        val xagDef = async { marketClient.fetchYahooSymbol("SI=F", "15m", "1d") }
        val tnxDef = async { marketClient.fetchYahooSymbol("^TNX", "1d", "5d") }
        val dxy = dxyDef.await()
        val xag = xagDef.await()
        val tnx = tnxDef.await()
        lastMacroSyncMs = System.currentTimeMillis()

        _snapshot.update { curr ->
            val dxyCandles = dxy?.second?.second ?: curr.macro.dxyCandles
            val smt = ZfCoreEngine.computeSmtDivergence(curr.candlesM15, dxyCandles)
            curr.copy(
                macro = MacroSnapshot(
                    dxyPrice = dxy?.first ?: curr.macro.dxyPrice,
                    dxyChangePct = dxy?.second?.first ?: curr.macro.dxyChangePct,
                    dxyCandles = dxyCandles,
                    xagPrice = xag?.first ?: curr.macro.xagPrice,
                    xagChangePct = xag?.second?.first ?: curr.macro.xagChangePct,
                    us10yYield = tnx?.first ?: curr.macro.us10yYield,
                    us10yChangePct = tnx?.second?.first ?: curr.macro.us10yChangePct,
                    smtDivergence = smt,
                    updatedAtMs = lastMacroSyncMs
                )
            )
        }
    }

    private suspend fun refreshCalendar() {
        val events = marketClient.fetchEconomicCalendar()
        lastCalendarSyncMs = System.currentTimeMillis()
        if (events.isNotEmpty()) {
            _snapshot.update { it.copy(economicEvents = events) }
        }
    }

    private suspend fun recomputeEngineState(nowMs: Long) = recomputeMutex.withLock {
        val curr = _snapshot.value
        val quote = curr.quote
        val m5 = curr.candlesM5
        val m15 = curr.candlesM15
        val h1 = curr.candlesH1
        val config = currentConfig

        val session = MarketSessionClock.currentSession(nowMs)

        // AUDIT FIX #1: Calibrate futures/proxy candles (GC=F/PAXG) onto live Spot XAUUSD price scale!
        val calM5 = BasisCalibrator.alignToSpot(m5, quote)
        val calM15 = BasisCalibrator.alignToSpot(m15, quote)
        val calH1 = BasisCalibrator.alignToSpot(h1, quote)
        val alignedM5 = calM5.candles
        val alignedM15 = calM15.candles
        val alignedH1 = calH1.candles

        // AUDIT FIX #2 & #3: Evaluate structural triggers & volume ratio ONLY on closed M15 bars (zero repainting!)
        val closedM15 = BasisCalibrator.closedBarsOnly(alignedM15, 15 * 60_000L, nowMs)
        val evalM15 = if (closedM15.size >= 25) closedM15 else alignedM15

        val atrM5 = if (alignedM5.size >= 15) Indicators.wilderAtr(alignedM5, 14) else max(Indicators.wilderAtr(evalM15, 14) * 0.55, 1.5)
        val atrM15 = if (evalM15.size >= 15) Indicators.wilderAtr(evalM15, 14) else 3.0
        val adx14 = if (evalM15.size >= 30) Indicators.wilderAdx(evalM15, 14) else 20.0
        val closesM15 = evalM15.map { it.close }
        val er14 = Indicators.kaufmanEr(closesM15, 14)
        val rsi14 = Indicators.rsi14(closesM15, 14)
        val bb = Indicators.bollingerBands(closesM15, 20, 2.0)
        val vwapSeries = Indicators.sessionVwapSeries(evalM15)
        val vwap = vwapSeries.lastOrNull() ?: quote?.mid ?: closesM15.lastOrNull() ?: 0.0

        val closesH1 = alignedH1.map { it.close }
        val useFastHtf = closesH1.size < 180
        val ema50Htf = when {
            closesH1.size >= 20 && useFastHtf -> Indicators.emaLast(closesH1, 21)
            closesH1.size >= 20 -> Indicators.emaLast(closesH1, 50)
            else -> vwap
        }
        val ema200Htf = when {
            closesH1.size >= 55 && useFastHtf -> Indicators.emaLast(closesH1, 55)
            closesH1.size >= 60 -> Indicators.emaLast(closesH1, 200)
            else -> ema50Htf
        }
        val htfBias = when {
            ema50Htf > ema200Htf + atrM15 * 0.05 -> "BULLISH"
            ema50Htf < ema200Htf - atrM15 * 0.05 -> "BEARISH"
            else -> "NETRAL"
        }

        val (asianHigh, asianLow) = Indicators.asianSessionRange(evalM15)
        val medVol = if (evalM15.isNotEmpty()) {
            Indicators.medianVolumeSameHour(evalM15, evalM15.last().timestampMs, 20)
        } else 100.0
        // Closed bar volume avoids V_ratio collapsing to ~0.10 at minute 1 of a forming candle; fallback to medVol on 0-volume feeds
        val rawLastVol = evalM15.lastOrNull()?.volume ?: 0.0
        val currentVol = if (rawLastVol > 0.0) rawLastVol else medVol

        // Instant in-memory warmup seed using SINGLE-SOURCE-OF-TRUTH sRaw + rolling per-bar ATR(14)
        if (sRawHistory.size < ZfCoreEngine.MIN_WARMUP_SESSIONS && evalM15.size >= 60) {
            val seedSamples = ArrayList<Double>()
            val seedStart = max(20, evalM15.size - 160)
            for (idx in seedStart until evalM15.size) {
                val bar = evalM15[idx]
                val window = evalM15.subList(max(0, idx - 20), idx + 1)
                val localAtr = max(Indicators.wilderAtr(window, 14), 0.5)
                val vwapAtBar = vwapSeries.getOrNull(idx) ?: bar.close
                val z = (bar.close - vwapAtBar) / localAtr
                val vr = if (medVol > 1.0 && bar.volume > 0.0) bar.volume / medVol else 1.0
                val s = ZfCoreEngine.computeSRawValue(z, vr)
                if (s.isFinite()) seedSamples.add(s)
            }
            if (seedSamples.size >= ZfCoreEngine.MIN_WARMUP_SESSIONS) {
                sRawHistory.clear()
                sRawHistory.addAll(seedSamples)
            }
        }

        // AUDIT FIX #4: Use actual rolling live spread median when >= 20 real BBO samples collected
        val medSpread = if (rollingSpreadSamples.size >= 20) {
            Indicators.median(rollingSpreadSamples.toList()).coerceIn(0.08, 1.50)
        } else when (config.brokerPreset) {
            "ECN_RAW" -> 0.22
            "STANDARD" -> 0.35
            else -> 0.25
        }

        // AUDIT FIX #5: Dynamic adaptive P90(|z_drift|) for Playbook C in Ranging mode
        val dynamicRangingZ90 = if (rangingZDriftSamples.size >= 15) {
            max(1.8, Indicators.percentile(rangingZDriftSamples.toList(), 90.0))
        } else 1.9

        val indicators = IndicatorSnapshot(
            pAnchorVwap = vwap,
            atrM5 = atrM5,
            atrM15 = atrM15,
            adx14 = adx14,
            er14 = er14,
            rsi14 = rsi14,
            bbUpper = bb.upper,
            bbMid = bb.mid,
            bbLower = bb.lower,
            ema50Htf = ema50Htf,
            ema200Htf = ema200Htf,
            htfBias = htfBias,
            asianHigh = asianHigh,
            asianLow = asianLow,
            medianSpreadSameHour = medSpread,
            medianVolumeSameHour = medVol,
            currentVolumeM15 = currentVol,
            zDriftHistory90thRanging = dynamicRangingZ90
        )

        val pMarket = quote?.mid ?: closesM15.lastOrNull() ?: vwap
        val stress = ZfCoreEngine.computeStressMetrics(
            pMarket = pMarket,
            pAnchor = vwap,
            atrSetup = atrM15,
            vTick = currentVol,
            vMedianSameHour = medVol,
            sRawHistory = sRawHistory,
            recentSRawSeries = sRawHistory.takeLast(24)
        )

        val momentum = ZfCoreEngine.computeMomentumState(closesM15)

        // 2x2 Regime Switcher with 3-bar hysteresis on new CLOSED M15 bars (zero forming-bar noise!)
        val rawRegime = ZfCoreEngine.classifyRegime2x2(adx14, er14)
        val lastBarTs = evalM15.lastOrNull()?.timestampMs ?: 0L
        val isNewM15Bar = lastBarTs > 0L && lastBarTs != lastEvaluatedM15BarTs

        if (isNewM15Bar) {
            lastEvaluatedM15BarTs = lastBarTs
            if (activeRegime == MarketRegime.TRANSITION && pendingRegime == null) {
                activeRegime = rawRegime
                pendingRegimeStreak = ZfCoreEngine.HYSTERESIS_BARS_REQUIRED
            } else if (rawRegime == pendingRegime) {
                pendingRegimeStreak++
                if (pendingRegimeStreak >= ZfCoreEngine.HYSTERESIS_BARS_REQUIRED) {
                    activeRegime = rawRegime
                }
            } else {
                pendingRegime = rawRegime
                pendingRegimeStreak = 1
            }

            // Persist M15 snapshot to Room Active Memory vault
            if (stress.sRaw.isFinite()) {
                sRawHistory.add(stress.sRaw)
                val payload = "$lastBarTs|${"%.2f".format(pMarket)}|${"%.4f".format(stress.sRaw)}"
                val checksum = Indicators.sha256Short(payload)
                withContext(Dispatchers.IO) {
                    database.sessionSnapshotDao().upsertAll(
                        listOf(
                            SessionSnapshotEntity(
                                barTimestampMs = lastBarTs,
                                closePrice = pMarket,
                                atrM15 = atrM15,
                                sRaw = stress.sRaw,
                                zDrift = stress.zDrift,
                                vRatio = stress.vRatio,
                                spreadEstimate = quote?.spreadPrice ?: medSpread,
                                regime = activeRegime.name,
                                checksum = checksum
                            )
                        )
                    )
                    database.sessionSnapshotDao().pruneOldest()
                }
            }

            // Track dynamic ranging z_drift samples
            if (activeRegime == MarketRegime.RANGING && stress.zDrift.isFinite()) {
                rangingZDriftSamples.addLast(abs(stress.zDrift))
                while (rangingZDriftSamples.size > 120) rangingZDriftSamples.removeFirst()
            }

            // Track cooldown unlock 3 stable bars
            if (stress.sRaw < stress.p50 && (quote?.spreadPrice ?: 0.0) <= 0.18 * atrM5) {
                stableBarsAfterCooldown++
            } else {
                stableBarsAfterCooldown = 0
            }
        }

        // Next high-impact USD news lookup
        val upcomingHigh = curr.economicEvents
            .filter { it.isHighImpactUsd && it.timestampMs >= nowMs - 20 * 60_000L }
            .minByOrNull { it.timestampMs }
        val minsToNews = upcomingHigh?.let { (it.timestampMs - nowMs) / 60_000.0 }

        val staleSec = if (quote != null) {
            ((nowMs - quote.receivedAtMs).coerceAtLeast(0L)) / 1000.0
        } else 99.0

        val effectiveSpread = (quote?.spreadPrice ?: 0.0) + config.brokerSpreadOffsetUsd.coerceAtLeast(0.0)
        val effectiveQuote = quote?.let { q ->
            if (config.brokerSpreadOffsetUsd > 0.0) {
                q.copy(
                    bid = q.mid - effectiveSpread / 2.0,
                    ask = q.mid + effectiveSpread / 2.0,
                    spreadPrice = effectiveSpread
                )
            } else q
        }

        val isWarmup = sRawHistory.size < ZfCoreEngine.MIN_WARMUP_SESSIONS
        val gate = ZfCoreEngine.evaluateExecutionGate(
            spreadPrice = effectiveSpread,
            atrM5 = atrM5,
            medianSpreadSameHour = medSpread,
            session = session,
            minutesToHighImpactNews = minsToNews,
            staleTickSec = staleSec,
            ntpDriftMs = marketClient.lastClockDriftMs,
            stress = stress,
            isWarmup = isWarmup,
            pollingIntervalSec = config.pollingIntervalSec
        )

        // State machine transition (Bab 8.2)
        val ddLockReason = ZfCoreEngine.checkDrawdownLock(config)
        val inCooldown = config.cooldownUntilMs > nowMs
        val systemState = when {
            ddLockReason != null -> SystemState.HALTED_LOCK
            inCooldown -> SystemState.COOLDOWN
            session == MarketSession.WEEKEND_STANDBY -> SystemState.WEEKEND_STANDBY
            stress.tier == StressTier.FRACTURE && !isWarmup -> {
                if (nowMs - lastAutoCooldownTriggerMs >= 60_000L) {
                    lastAutoCooldownTriggerMs = nowMs
                    triggerCooldown(30, "Fracture S_raw ≥ P95 terdeteksi otomatis")
                }
                SystemState.COOLDOWN
            }
            isWarmup -> SystemState.WARMUP
            !gate.passed -> SystemState.PAUSED_GATE
            else -> SystemState.ACTIVE
        }

        // Evaluate deterministic Playbook A–D signals if ACTIVE (with transparent diagnostic note)
        var activeSig = curr.activeSignal?.takeIf { it.expiresAtMs > nowMs && it.status == SignalStatus.ACTIVE }
        var zfDiagnosticNote = if (activeSig != null) {
            "ZF-Core aktif: ${activeSig.direction.label} Playbook ${activeSig.playbook.code}."
        } else if (!gate.passed) {
            gate.blockingReasons.firstOrNull() ?: "Filter proteksi menahan entry baru."
        } else {
            "Memindai setup candle M15…"
        }
        // Recompute SMT divergence on CLOSED M15 gold bars so it stays fresh & repaint-free
        val freshSmt = if (curr.macro.dxyCandles.size >= 24 && evalM15.size >= 24) {
            ZfCoreEngine.computeSmtDivergence(evalM15, curr.macro.dxyCandles)
        } else curr.macro.smtDivergence
        val freshMacro = curr.macro.copy(smtDivergence = freshSmt)

        if (systemState == SystemState.ACTIVE && effectiveQuote != null && activeSig == null) {
            val zfEval = ZfCoreEngine.evaluatePlaybooksWithReason(
                nowMs = nowMs,
                quote = effectiveQuote,
                candlesM15 = evalM15,
                indicators = indicators,
                stress = stress,
                momentum = momentum,
                regime = activeRegime,
                session = session,
                smt = freshSmt,
                gate = gate,
                config = config
            )
            zfDiagnosticNote = zfEval.diagnosticNote
            val candidate = zfEval.signal
            if (candidate != null) {
                val insertedId = withContext(Dispatchers.IO) {
                    database.signalDao().insertIfAbsent(SignalEntity.fromDomain(candidate))
                }
                if (insertedId != -1L) {
                    activeSig = candidate
                    logAudit(
                        "SIGNAL",
                        "Sinyal ${candidate.direction.label} · Playbook ${candidate.playbook.code}",
                        "Entry ${"%.2f".format(candidate.entryPrice)} | SL ${"%.2f".format(candidate.stopLoss)} | TP1 ${"%.2f".format(candidate.tp1Price)} | Net RR ${"%.2f".format(candidate.netRr)}R"
                    )
                    if (config.notifyOnSignal) {
                        notifier.notifyNewSignal(candidate)
                    }
                }
            }
        }

        // Independent Companion Engine 1 (APEX-Q V1) — Adaptive Trend, LinReg, Donchian & CLV
        val apexSignal = ApexQuantEngine.evaluate(
            nowMs = nowMs,
            quote = quote,
            candlesM15 = evalM15,
            candlesH1 = alignedH1
        )

        // Independent Companion Engine 2 (STRAT-X V1) — Fractal BOS, Ichimoku, MACD & Stochastic
        val stratSignal = StratStructEngine.evaluate(
            nowMs = nowMs,
            quote = quote,
            candlesM15 = evalM15,
            candlesH1 = alignedH1
        )

        // Independent Companion Engine 3 (PULSE-V V1) — TTM Squeeze, Fair Value Gap, ROC & Body Impulse
        val pulseSignal = PulseVolEngine.evaluate(
            nowMs = nowMs,
            quote = quote,
            candlesM15 = evalM15,
            candlesH1 = alignedH1
        )

        // Independent Intermarket Engine 4 (MACRO-X V1) — ZERO gold candles! Reads DXY, US10Y, Silver & SMT
        val macroSignal = MacroIntermarketEngine.evaluate(
            nowMs = nowMs,
            macro = freshMacro,
            quote = quote,
            atrM5 = atrM5,
            session = session
        )

        // Hard Global Safety Gate applied to ALL confluence push/voice alerts (blocks news/rollover/fracture traps)
        val globalSafety = MarketGuards.evaluateGlobalAlertSafety(
            session = session,
            minutesToHighImpactNews = minsToNews,
            spreadPrice = effectiveSpread,
            atrM5 = atrM5,
            systemState = systemState,
            stressTier = stress.tier
        )

        // Compare all 5 orthogonal engines with Regime-Weighted + Online Adaptive Mixture-of-Experts scoring
        val adaptiveMultipliers = AdaptiveWeightTracker.multipliers(adaptiveStats)
        val confluence = DualEngineConfluence.compare(
            mainSignal = activeSig,
            mainHtfBias = indicators.htfBias,
            companion = apexSignal,
            thirdEngine = stratSignal,
            fourthEngine = pulseSignal,
            fifthEngine = macroSignal,
            regime = activeRegime,
            adaptiveMultipliers = adaptiveMultipliers
        )

        // Compute 2-stage institutional pullback zone whenever an actionable setup exists
        val refDir = confluence.direction ?: activeSig?.direction
        val refEntry = activeSig?.entryPrice
            ?: apexSignal?.takeIf { it.isActionable }?.entryPrice
            ?: stratSignal?.takeIf { it.isActionable }?.entryPrice
            ?: pulseSignal?.takeIf { it.isActionable }?.entryPrice
        val refSl = activeSig?.stopLoss
            ?: apexSignal?.takeIf { it.isActionable }?.stopLoss
            ?: stratSignal?.takeIf { it.isActionable }?.stopLoss
            ?: pulseSignal?.takeIf { it.isActionable }?.stopLoss
        val refTp1 = activeSig?.tp1Price
            ?: apexSignal?.takeIf { it.isActionable }?.tp1Price
            ?: stratSignal?.takeIf { it.isActionable }?.tp1Price
            ?: pulseSignal?.takeIf { it.isActionable }?.tp1Price

        val pullbackZone = if (refDir != null && refEntry != null && refSl != null) {
            MarketGuards.buildPullbackZone(refDir, refEntry, refSl, atrM15)
        } else null

        val pairKey = confluence.pairIdempotencyKey
        val minReq = config.minConfluenceAlerts.coerceIn(2, 5)
        val dirCooldownPassed = confluence.direction != lastConfluenceAlertDir ||
            (nowMs - lastConfluenceAlertAtMs) >= 10L * 60_000L
        if (confluence.isStrongConfluence &&
            confluence.agreementCount >= minReq &&
            globalSafety.isSafeForConfluenceAlert &&
            pairKey != null &&
            pairKey != lastNotifiedConfluenceKey &&
            dirCooldownPassed
        ) {
            lastNotifiedConfluenceKey = pairKey
            lastConfluenceAlertAtMs = nowMs
            lastConfluenceAlertDir = confluence.direction
            logAudit(
                "CONFLUENCE",
                when {
                    confluence.isPentaConfluence -> "MUTLAK 5/5 · ${confluence.direction?.label}"
                    confluence.isQuadConfluence -> "SEMPURNA 4/${confluence.totalEngines} · ${confluence.direction?.label}"
                    confluence.isTripleConfluence -> "SUPER KUAT 3/${confluence.totalEngines} · ${confluence.direction?.label}"
                    else -> "SEARAH ${confluence.agreementCount}/${confluence.totalEngines} · ${confluence.direction?.label}"
                },
                confluence.summary
            )
            if (config.notifyOnConfluence) {
                notifier.notifyDualConfluence(activeSig, apexSignal, stratSignal, pulseSignal, macroSignal, confluence)
            }
            val isQuietNow = config.quietHoursEnabled && MarketSessionClock.isWithinQuietHoursWib(
                epochMs = nowMs,
                startHourWib = config.quietStartHourWib,
                endHourWib = config.quietEndHourWib
            )
            if (config.voiceAlertOnConfluence && !isQuietNow) {
                notifier.speakConfluence(activeSig, confluence)
            }
            // Open real Bid/Ask shadow tracking position when none is open
            if (activeShadow == null && effectiveQuote != null && refDir != null && refSl != null && refTp1 != null) {
                val realisticEntry = if (refDir == SignalDirection.BUY) effectiveQuote.ask else effectiveQuote.bid
                val participants = buildSet {
                    if (activeSig != null && activeSig.direction == refDir) add("ZF")
                    if (apexSignal?.isActionable == true && apexSignal.direction.name == refDir.name) add("APEX")
                    if (stratSignal?.isActionable == true && stratSignal.direction.name == refDir.name) add("STRAT")
                    if (pulseSignal?.isActionable == true && pulseSignal.direction.name == refDir.name) add("PULSE")
                    if (macroSignal?.isActionable == true && macroSignal.direction.name == refDir.name) add("MACRO")
                }
                activeShadow = ShadowPosition(pairKey, refDir, realisticEntry, refSl, refTp1, engines = participants)
            }
        }

        // Evaluate open Bid/Ask shadow paper trade against real live quote (with dynamic +1.0R -> BE trailing)
        val openShadow = activeShadow
        if (openShadow != null && effectiveQuote != null) {
            val slDist = abs(openShadow.entry - openShadow.sl).coerceAtLeast(0.5)
            val tpDist = abs(openShadow.tp1 - openShadow.entry).coerceAtLeast(0.5)
            val exitPrice = if (openShadow.dir == SignalDirection.BUY) effectiveQuote.bid else effectiveQuote.ask
            val currentSl = if (openShadow.movedToBe) openShadow.entry else openShadow.sl
            val hitSl = if (openShadow.dir == SignalDirection.BUY) exitPrice <= currentSl else exitPrice >= currentSl
            val hitTp = if (openShadow.dir == SignalDirection.BUY) exitPrice >= openShadow.tp1 else exitPrice <= openShadow.tp1
            if (hitSl) {
                val realizedR = if (openShadow.movedToBe) 0.0 else -1.0
                if (!openShadow.movedToBe) {
                    shadowLosses++
                    shadowNetR -= 1.0
                }
                adaptiveStats = AdaptiveWeightTracker.recordOutcome(adaptiveStats, openShadow.engines, realizedR)
                activeShadow = null
                runCatching {
                    settingsStore.saveShadowStats(shadowWins, shadowLosses, shadowNetR)
                    settingsStore.saveAdaptiveWeightsJson(AdaptiveWeightTracker.serialize(adaptiveStats))
                }
                val label = if (openShadow.movedToBe) "Shadow BE (0.00R)" else "Shadow SL (-1.00R)"
                logAudit("INFO", label, "Total: ${shadowWins}W/${shadowLosses}L (${String.format(java.util.Locale.US, "%+.2f", shadowNetR)}R)")
            } else if (hitTp) {
                val r = tpDist / slDist
                shadowWins++
                shadowNetR += r
                adaptiveStats = AdaptiveWeightTracker.recordOutcome(adaptiveStats, openShadow.engines, r)
                activeShadow = null
                runCatching {
                    settingsStore.saveShadowStats(shadowWins, shadowLosses, shadowNetR)
                    settingsStore.saveAdaptiveWeightsJson(AdaptiveWeightTracker.serialize(adaptiveStats))
                }
                logAudit("SIGNAL", "Shadow TP1 (+${String.format(java.util.Locale.US, "%.2f", r)}R)", "Total: ${shadowWins}W/${shadowLosses}L (${String.format(java.util.Locale.US, "%+.2f", shadowNetR)}R)")
            } else if (!openShadow.movedToBe) {
                val oneRPrice = if (openShadow.dir == SignalDirection.BUY) openShadow.entry + slDist else openShadow.entry - slDist
                val hitOneR = if (openShadow.dir == SignalDirection.BUY) exitPrice >= oneRPrice else exitPrice <= oneRPrice
                if (hitOneR) {
                    activeShadow = openShadow.copy(sl = openShadow.entry, movedToBe = true)
                    logAudit("INFO", "Shadow +1.0R -> Geser SL ke BE", String.format(java.util.Locale.US, "%s @ %.2f diamankan di titik modal.", openShadow.dir.label, openShadow.entry))
                }
            }
        }

        val shadowTotal = shadowWins + shadowLosses
        val shadowSummary = when {
            shadowTotal == 0 && activeShadow != null -> {
                val beTag = if (activeShadow!!.movedToBe) " [BE]" else ""
                "Aktif: ${activeShadow!!.dir.label}$beTag @ ${String.format(java.util.Locale.US, "%.2f", activeShadow!!.entry)}"
            }
            shadowTotal == 0 -> "Belum ada hasil shadow live (menunggu sinyal searah aman)."
            else -> {
                val wr = (shadowWins.toDouble() / shadowTotal) * 100.0
                val activeTag = if (activeShadow?.movedToBe == true) " · Aktif [BE]" else ""
                String.format(java.util.Locale.US, "%dW/%dL (%.0f%% · %+.2fR)%s", shadowWins, shadowLosses, wr, shadowNetR, activeTag)
            }
        }
        val adaptiveWeightsSummary = AdaptiveWeightTracker.formatSummary(adaptiveStats)

        val updatedPre = curr.copy(
            macro = freshMacro,
            indicators = indicators,
            stress = stress,
            momentum = momentum,
            rawRegime = rawRegime,
            regime = activeRegime,
            regimeStreak = pendingRegimeStreak.coerceAtMost(ZfCoreEngine.HYSTERESIS_BARS_REQUIRED),
            systemState = systemState,
            session = session,
            gate = gate,
            activeSignal = activeSig,
            apexSignal = apexSignal,
            stratSignal = stratSignal,
            pulseSignal = pulseSignal,
            macroSignal = macroSignal,
            globalSafety = globalSafety,
            pullbackZone = pullbackZone,
            keyLevels = Indicators.computeKeyPriceLevels(calM15.candles),
            shadowSummary = shadowSummary,
            adaptiveWeightsSummary = adaptiveWeightsSummary,
            confluence = confluence,
            basisOffsetUsd = calM15.offsetUsd,
            zfDiagnosticNote = zfDiagnosticNote,
            nextHighImpactNews = upcomingHigh,
            minutesToNextNews = minsToNews,
            feedHealthList = marketClient.getHealthSnapshot(),
            ntpDriftMs = marketClient.lastClockDriftMs,
            staleTickSec = staleSec,
            vaultSessionsCount = sRawHistory.size,
            stableBarsSinceCooldown = stableBarsAfterCooldown,
            lastUpdatedMs = nowMs
        )
        val updated = updatedPre.copy(simpleVerdict = BasisCalibrator.buildSimpleVerdict(updatedPre))
        _snapshot.value = updated

        // Real-time +1.0R BE / TP1 / SL Hit alert using realistic Bid for BUY and Ask for SELL (zero false mid-price alerts!)
        if (activeSig != null && effectiveQuote != null) {
            val isBuy = activeSig.direction == com.example.core.SignalDirection.BUY
            val exitPrice = if (isBuy) effectiveQuote.bid else effectiveQuote.ask
            val slDist = abs(activeSig.entryPrice - activeSig.stopLoss)
            val oneRPrice = if (isBuy) activeSig.entryPrice + slDist else activeSig.entryPrice - slDist
            val hitOneR = slDist >= 0.5 && if (isBuy) exitPrice >= oneRPrice else exitPrice <= oneRPrice
            val hitTp1 = if (isBuy) exitPrice >= activeSig.tp1Price else exitPrice <= activeSig.tp1Price
            val hitSl = if (isBuy) exitPrice <= activeSig.stopLoss else exitPrice >= activeSig.stopLoss
            if (hitTp1 && activeSig.idempotencyKey != lastMilestoneTp1Key) {
                lastMilestoneTp1Key = activeSig.idempotencyKey
                val msg = String.format(java.util.Locale.US, "TP1 %.2f tersentuh (exit %.2f)! Ambil 50%% profit & geser SL ke BE.", activeSig.tp1Price, exitPrice)
                logAudit("SIGNAL", "TP1 TERCAPAI · ${activeSig.direction.label}", msg)
                if (config.notifyOnSignal) notifier.notifyTradeMilestone("TP1 Tercapai · Geser SL ke BE", msg)
                if (config.voiceAlertOnConfluence) {
                    notifier.speakTradeMilestone(
                        "Target TP1 tercapai. Ambil sebagian profit dan geser stop loss ke titik modal.",
                        "Take profit one reached. Move stop loss to breakeven."
                    )
                }
            } else if (hitSl && activeSig.idempotencyKey != lastMilestoneSlKey) {
                lastMilestoneSlKey = activeSig.idempotencyKey
                val msg = String.format(java.util.Locale.US, "Harga exit %.2f menyentuh area SL %.2f.", exitPrice, activeSig.stopLoss)
                logAudit("GATE", "Area SL Tersentuh · ${activeSig.direction.label}", msg)
                if (config.notifyOnSignal) notifier.notifyTradeMilestone("Area Stop Loss Tersentuh", msg)
                if (config.voiceAlertOnConfluence) {
                    notifier.speakTradeMilestone(
                        "Peringatan. Harga menyentuh area stop loss.",
                        "Warning. Price touched stop loss zone."
                    )
                }
            } else if (hitOneR && activeSig.idempotencyKey != lastMilestoneBeKey && activeSig.idempotencyKey != lastMilestoneTp1Key) {
                lastMilestoneBeKey = activeSig.idempotencyKey
                val msg = String.format(java.util.Locale.US, "Profit +1.0R tercapai (exit %.2f). Disarankan geser SL ke BE %.2f.", exitPrice, activeSig.entryPrice)
                logAudit("SIGNAL", "+1.0R · Geser SL ke BE · ${activeSig.direction.label}", msg)
                if (config.notifyOnSignal) notifier.notifyTradeMilestone("+1.0R Tercapai · Geser SL ke BE", msg)
                if (config.voiceAlertOnConfluence) {
                    notifier.speakTradeMilestone(
                        "Profit satu R tercapai. Segera geser stop loss ke titik modal.",
                        "One R profit reached. Move stop loss to breakeven."
                    )
                }
            }
        }

        // Automatic live/catch-up outcome resolver for ALL open archived signals (throttled every 5s or on new M15 bar)
        if (isNewM15Bar || nowMs - lastAutoResolveCheckMs >= 5_000L) {
            lastAutoResolveCheckMs = nowMs
            val openEntities = withContext(Dispatchers.IO) {
                database.signalDao().getOpenSignals()
            }
            var beChanged = false
            for (entity in openEntities) {
                val sig = entity.toDomain()
                val alreadyBe = sig.idempotencyKey in beProtectedKeys
                val res = SignalAutoResolver.evaluateSignal(
                    signal = sig,
                    quote = effectiveQuote,
                    candlesM15AfterSignal = evalM15,
                    nowMs = nowMs,
                    alreadyMovedToBe = alreadyBe
                ) ?: continue
                if (res.reason == "BE_ARMED") {
                    if (beProtectedKeys.add(sig.idempotencyKey)) {
                        beChanged = true
                        logAudit("INFO", "Otomatis +1.0R -> BE Siap", "Sinyal ${sig.playbook.code} ${sig.direction.label} dilindungi di titik modal.")
                    }
                } else {
                    if (beProtectedKeys.remove(sig.idempotencyKey)) beChanged = true
                    updateSignalOutcome(sig, res.newStatus, res.realizedR)
                    logAudit("SIGNAL", "Evaluasi Otomatis · ${res.newStatus.label}", res.reason)
                }
            }
            if (beChanged) {
                runCatching { settingsStore.saveBeProtectedKeys(beProtectedKeys.toSet()) }
            }
        }

        // Throttle status bar notification (every 10s or immediately on state/signal/confluence change)
        val statusStateKey = "${updated.systemState}|${updated.activeSignal?.idempotencyKey}|${updated.confluence.status}|${updated.confluence.agreementCount}"
        if (config.serviceEnabled && (nowMs - lastStatusNotifMs >= 10_000L || statusStateKey != lastStatusStateKey)) {
            lastStatusNotifMs = nowMs
            lastStatusStateKey = statusStateKey
            notifier.updateStatus(updated)
        }
    }

    suspend fun triggerCooldown(minutes: Int, reason: String) {
        val until = System.currentTimeMillis() + minutes * 60_000L
        stableBarsAfterCooldown = 0
        settingsStore.updateConfig { it.copy(cooldownUntilMs = until) }
        logAudit("COOLDOWN", "Mode Dingin Diaktifkan ($minutes mnt)", reason)
        notifier.notifyCircuitBreaker("Mode Dingin Aktif ($minutes mnt)", reason)
    }

    suspend fun unlockCooldownIfAllowed() {
        settingsStore.updateConfig { it.copy(cooldownUntilMs = 0L) }
        logAudit("INFO", "Mode Dingin Dibuka", "Operator membuka ulang status setelah verifikasi disiplin.")
    }

    suspend fun updateSignalOutcome(signal: TradingSignal, status: SignalStatus, realizedR: Double?) {
        withContext(Dispatchers.IO) {
            database.signalDao().updateOutcome(signal.idempotencyKey, status.name, realizedR)
        }
        if (realizedR != null) {
            settingsStore.updateConfig { cfg ->
                val pnlUsd = cfg.equityUsd * (signal.riskPctUsed / 100.0) * realizedR
                val nextConsec = if (status == SignalStatus.LOSS) cfg.consecutiveLosses + 1 else 0
                cfg.copy(
                    equityUsd = (cfg.equityUsd + pnlUsd).coerceAtLeast(10.0),
                    dailyRealizedPnlUsd = cfg.dailyRealizedPnlUsd + pnlUsd,
                    weeklyRealizedPnlUsd = cfg.weeklyRealizedPnlUsd + pnlUsd,
                    monthlyRealizedPnlUsd = cfg.monthlyRealizedPnlUsd + pnlUsd,
                    consecutiveLosses = nextConsec
                )
            }
            val latestCfg = settingsStore.configFlow.first()
            if (latestCfg.consecutiveLosses >= 3) {
                triggerCooldown(45, "3 kekalahan beruntun dalam satu sesi (Bab 7.2).")
            }
        }
        logAudit(
            "INFO",
            "Outcome Sinyal ${signal.playbook.code}: ${status.label}",
            "Key ${signal.idempotencyKey} · Realized ${realizedR?.let { "${"%.2f".format(it)}R" } ?: "-"}"
        )
        if (_snapshot.value.activeSignal?.idempotencyKey == signal.idempotencyKey && status != SignalStatus.ACTIVE) {
            _snapshot.update { it.copy(activeSignal = null) }
        }
    }

    suspend fun resetDrawdownPeriod(period: String) {
        settingsStore.updateConfig { cfg ->
            when (period) {
                "DAILY" -> cfg.copy(dailyStartEquityUsd = cfg.equityUsd, dailyRealizedPnlUsd = 0.0)
                "WEEKLY" -> cfg.copy(weeklyStartEquityUsd = cfg.equityUsd, weeklyRealizedPnlUsd = 0.0)
                else -> cfg.copy(monthlyStartEquityUsd = cfg.equityUsd, monthlyRealizedPnlUsd = 0.0)
            }
        }
        logAudit("INFO", "Reset Drawdown $period", "Patokan ekuitas diperbarui ke $${"%.2f".format(currentConfig.equityUsd)}.")
    }

    suspend fun saveConfig(transform: (EngineConfig) -> EngineConfig) {
        settingsStore.updateConfig(transform)
    }

    suspend fun resetAdaptiveAndShadow() {
        shadowWins = 0
        shadowLosses = 0
        shadowNetR = 0.0
        activeShadow = null
        adaptiveStats = AdaptiveWeightTracker.emptyMap()
        beProtectedKeys.clear()
        runCatching {
            settingsStore.saveShadowStats(0, 0, 0.0)
            settingsStore.saveAdaptiveWeightsJson(AdaptiveWeightTracker.serialize(adaptiveStats))
            settingsStore.saveBeProtectedKeys(emptySet())
        }
        _snapshot.update {
            it.copy(
                shadowSummary = "Belum ada hasil shadow live (baru direset).",
                adaptiveWeightsSummary = AdaptiveWeightTracker.formatSummary(adaptiveStats)
            )
        }
        logAudit("INFO", "Reset Bobot Adaptif & Shadow", "Statistik Shadow Live dan bobot 5 mesin dikembalikan ke 1.00× netral.")
    }

    suspend fun exportBackupJson(): String {
        val allSignals = withContext(Dispatchers.IO) {
            database.signalDao().getAllSignalsOnce().map { it.toDomain() }
        }
        val cfg = settingsStore.configFlow.first()
        return BackupSerializer.encode(
            BackupPayload(
                version = 1,
                exportedAtMs = System.currentTimeMillis(),
                signals = allSignals,
                adaptiveWeightsJson = AdaptiveWeightTracker.serialize(adaptiveStats),
                shadowWins = shadowWins,
                shadowLosses = shadowLosses,
                shadowNetR = shadowNetR,
                equityUsd = cfg.equityUsd,
                baseRiskPct = cfg.baseRiskPct,
                brokerSpreadOffsetUsd = cfg.brokerSpreadOffsetUsd,
                minConfluenceAlerts = cfg.minConfluenceAlerts
            )
        )
    }

    suspend fun importBackupJson(rawJson: String): Result<Int> {
        val payload = BackupSerializer.decode(rawJson)
            ?: return Result.failure(IllegalArgumentException("Format file backup JSON tidak valid."))
        withContext(Dispatchers.IO) {
            database.signalDao().insertAllIfAbsent(payload.signals.map { SignalEntity.fromDomain(it) })
        }
        shadowWins = payload.shadowWins
        shadowLosses = payload.shadowLosses
        shadowNetR = payload.shadowNetR
        val restoredWeights = AdaptiveWeightTracker.deserialize(payload.adaptiveWeightsJson)
        if (restoredWeights.isNotEmpty()) {
            adaptiveStats = restoredWeights
        }
        runCatching {
            settingsStore.saveShadowStats(shadowWins, shadowLosses, shadowNetR)
            settingsStore.saveAdaptiveWeightsJson(AdaptiveWeightTracker.serialize(adaptiveStats))
        }
        settingsStore.updateConfig { cfg ->
            cfg.copy(
                equityUsd = payload.equityUsd,
                baseRiskPct = payload.baseRiskPct,
                brokerSpreadOffsetUsd = payload.brokerSpreadOffsetUsd,
                minConfluenceAlerts = payload.minConfluenceAlerts
            )
        }
        logAudit("INFO", "Restore Backup Berhasil", "Memulihkan ${payload.signals.size} sinyal, bobot adaptif, dan pengaturan risiko.")
        return Result.success(payload.signals.size)
    }

    fun testVoiceAlert(direction: com.example.core.SignalDirection) {
        notifier.testVoiceAlert(direction)
    }

    suspend fun logAudit(level: String, title: String, detail: String) {
        val now = System.currentTimeMillis()
        val checksum = Indicators.sha256Short("$now|$level|$title|$detail")
        withContext(Dispatchers.IO) {
            database.auditLogDao().insert(
                AuditLogEntity(
                    timestampMs = now,
                    level = level,
                    title = title,
                    detail = detail,
                    checksum = checksum
                )
            )
            database.auditLogDao().pruneOldest()
        }
    }
}
