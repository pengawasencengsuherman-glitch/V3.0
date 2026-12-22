package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ZuhriApp
import com.example.core.AuditLogItem
import com.example.core.BacktestEngine
import com.example.core.BacktestReport
import com.example.core.BasisCalibrator
import com.example.core.ChartTimeframe
import com.example.core.EngineConfig
import com.example.core.EngineSnapshot
import com.example.core.LotCalculationResult
import com.example.core.MonteCarloResult
import com.example.core.ResonanceMismatchResult
import com.example.core.SignalDirection
import com.example.core.SignalRecapSummary
import com.example.core.SignalStatus
import com.example.core.TradingSignal
import com.example.core.ZfCoreEngine
import com.example.data.ai.AiCompanionRepository
import com.example.data.ai.AiInsightResult
import com.example.data.ai.PlaceholderAiCompanionRepository
import com.example.service.ZuhriSignalService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class NavTab(val label: String) {
    LIVE("Live"),
    SIGNALS("Sinyal"),
    ENGINE("Engine"),
    CALC("Kalkulator"),
    CONTROL("Kontrol")
}

class ZuhriViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as ZuhriApp
    private val repo = app.repository
    private val aiRepository: AiCompanionRepository = PlaceholderAiCompanionRepository()

    val snapshot: StateFlow<EngineSnapshot> = repo.snapshot
    val config: StateFlow<EngineConfig> = repo.configFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = EngineConfig()
    )
    val signals: StateFlow<List<TradingSignal>> = repo.signalsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )
    val auditLogs: StateFlow<List<AuditLogItem>> = repo.auditLogsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    private val _selectedTab = MutableStateFlow(NavTab.LIVE)
    val selectedTab: StateFlow<NavTab> = _selectedTab.asStateFlow()

    private val _selectedTimeframe = MutableStateFlow(ChartTimeframe.M15)
    val selectedTimeframe: StateFlow<ChartTimeframe> = _selectedTimeframe.asStateFlow()

    private val _showBlueprintSheet = MutableStateFlow(false)
    val showBlueprintSheet: StateFlow<Boolean> = _showBlueprintSheet.asStateFlow()

    private val _nowTickMs = MutableStateFlow(System.currentTimeMillis())
    val nowTickMs: StateFlow<Long> = _nowTickMs.asStateFlow()

    private val _monteCarloResult = MutableStateFlow<MonteCarloResult?>(null)
    val monteCarloResult: StateFlow<MonteCarloResult?> = _monteCarloResult.asStateFlow()

    private val _isRunningMc = MutableStateFlow(false)
    val isRunningMc: StateFlow<Boolean> = _isRunningMc.asStateFlow()

    private val _backtestReport = MutableStateFlow<BacktestReport?>(null)
    val backtestReport: StateFlow<BacktestReport?> = _backtestReport.asStateFlow()

    private val _isRunningBacktest = MutableStateFlow(false)
    val isRunningBacktest: StateFlow<Boolean> = _isRunningBacktest.asStateFlow()

    private val _aiInsight = MutableStateFlow<AiInsightResult?>(null)
    val aiInsight: StateFlow<AiInsightResult?> = _aiInsight.asStateFlow()

    val resonanceMismatch: StateFlow<ResonanceMismatchResult> = combine(signals, config) { sigs, cfg ->
        val closed = sigs.filter {
            it.status == SignalStatus.WIN || it.status == SignalStatus.LOSS ||
                it.status == SignalStatus.BREAKEVEN || it.status == SignalStatus.TIME_STOP
        }
        val wins = closed.count { it.status == SignalStatus.WIN }
        val liveWr = if (closed.isNotEmpty()) (wins.toDouble() / closed.size) * 100.0 else cfg.oosBenchmarkWrPct
        ZfCoreEngine.computeResonanceMismatch(cfg.oosBenchmarkWrPct, liveWr, closed.size)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = ZfCoreEngine.computeResonanceMismatch(52.0, 52.0, 0)
    )

    init {
        repo.startEngineLoop()
        // Lightweight 1-second UI clock tick for DST clocks & TTL/cooldown countdowns
        viewModelScope.launch {
            while (true) {
                _nowTickMs.value = System.currentTimeMillis()
                delay(1000L)
            }
        }
        runMonteCarlo(winRatePct = 52.0, avgRewardR = 1.65, riskPct = 1.0, costDragR = 0.08, iterations = 1000)
    }

    fun selectTab(tab: NavTab) {
        _selectedTab.value = tab
    }

    fun selectTimeframe(tf: ChartTimeframe) {
        _selectedTimeframe.value = tf
    }

    fun setBlueprintSheetVisible(visible: Boolean) {
        _showBlueprintSheet.value = visible
    }

    fun refreshNow() {
        viewModelScope.launch {
            repo.refreshAllNow()
        }
    }

    fun setServiceEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repo.saveConfig { it.copy(serviceEnabled = enabled) }
            if (enabled) {
                ZuhriSignalService.start(app)
            } else {
                ZuhriSignalService.stop(app)
                repo.startEngineLoop() // keep foreground UI live even when background service is off
            }
        }
    }

    fun startServiceIfConfigured() {
        if (config.value.serviceEnabled) {
            try {
                ZuhriSignalService.start(app)
            } catch (_: Exception) {
                // Gracefully keep in-process engine running if OS restricts background start
                repo.startEngineLoop()
            }
        }
    }

    fun triggerManualCooldown(minutes: Int) {
        viewModelScope.launch {
            repo.triggerCooldown(minutes, "Mode Dingin diaktifkan manual oleh operator.")
        }
    }

    fun unlockCooldown() {
        viewModelScope.launch {
            repo.unlockCooldownIfAllowed()
        }
    }

    fun resetDrawdown(period: String) {
        viewModelScope.launch {
            repo.resetDrawdownPeriod(period)
        }
    }

    fun updateSignalOutcome(signal: TradingSignal, status: SignalStatus, realizedR: Double?) {
        viewModelScope.launch {
            repo.updateSignalOutcome(signal, status, realizedR)
        }
    }

    fun updateConfig(transform: (EngineConfig) -> EngineConfig) {
        viewModelScope.launch {
            repo.saveConfig(transform)
        }
    }

    fun testVoiceAlert(direction: SignalDirection) {
        repo.testVoiceAlert(direction)
    }

    fun resetAdaptiveAndShadow() {
        viewModelScope.launch {
            repo.resetAdaptiveAndShadow()
        }
    }

    fun exportBackupJson(onReady: (String) -> Unit) {
        viewModelScope.launch {
            val json = withContext(Dispatchers.IO) {
                repo.exportBackupJson()
            }
            onReady(json)
        }
    }

    fun importBackupJson(rawJson: String, onDone: (Result<Int>) -> Unit) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                repo.importBackupJson(rawJson)
            }
            onDone(result)
        }
    }

    fun requestAiJournalReview(recap: SignalRecapSummary) {
        viewModelScope.launch {
            _aiInsight.value = aiRepository.reviewPerformance(recap)
        }
    }

    fun requestAiMacroSummary() {
        viewModelScope.launch {
            _aiInsight.value = aiRepository.summarizeMacroRisk(snapshot.value)
        }
    }

    fun dismissAiInsight() {
        _aiInsight.value = null
    }

    fun computeLotPreview(
        equityUsd: Double,
        riskPct: Double,
        entry: Double,
        stopLoss: Double,
        slippageUsd: Double,
        contractSize: Double,
        commissionRt: Double,
        lotStep: Double,
        minLot: Double,
        openCorrRiskPct: Double
    ): LotCalculationResult {
        return ZfCoreEngine.calculateSafeLotSize(
            equityUsd = equityUsd,
            riskPct = riskPct,
            entry = entry,
            stopLoss = stopLoss,
            slippageBufferUsd = slippageUsd,
            contractSizeOz = contractSize,
            commissionRtPerLot = commissionRt,
            lotStep = lotStep,
            minLot = minLot,
            openCorrelatedRiskPct = openCorrRiskPct
        )
    }

    fun runMonteCarlo(
        winRatePct: Double,
        avgRewardR: Double,
        riskPct: Double,
        costDragR: Double,
        iterations: Int = 1000
    ) {
        if (_isRunningMc.value) return
        _isRunningMc.value = true
        viewModelScope.launch {
            val result = withContext(Dispatchers.Default) {
                ZfCoreEngine.runMonteCarloSimulation(
                    winRatePct = winRatePct,
                    avgRewardR = avgRewardR,
                    riskPerTradePct = riskPct,
                    costDragR = costDragR,
                    iterations = iterations
                )
            }
            _monteCarloResult.value = result
            _isRunningMc.value = false
        }
    }

    fun runHistoricalBacktest() {
        if (_isRunningBacktest.value) return
        _isRunningBacktest.value = true
        viewModelScope.launch {
            val snap = snapshot.value
            val cfg = config.value
            val report = withContext(Dispatchers.Default) {
                val sourceM15 = if (app.repository.warmupM15Cache.size > snap.candlesM15.size) {
                    app.repository.warmupM15Cache
                } else snap.candlesM15
                val calM15 = BasisCalibrator.alignToSpot(sourceM15, snap.quote).candles
                val calH1 = BasisCalibrator.alignToSpot(snap.candlesH1, snap.quote).candles
                val effectiveSpread = (snap.quote?.spreadPrice ?: 0.25) + cfg.brokerSpreadOffsetUsd.coerceAtLeast(0.0)
                BacktestEngine.run(
                    candlesM15 = calM15,
                    candlesH1 = calH1,
                    spreadUsd = effectiveSpread,
                    slippageUsd = cfg.slippageBufferUsd,
                    commissionPerOzUsd = cfg.commissionRtPerLot / cfg.contractSizeOz.coerceAtLeast(1.0)
                )
            }
            _backtestReport.value = report
            _isRunningBacktest.value = false
        }
    }
}
