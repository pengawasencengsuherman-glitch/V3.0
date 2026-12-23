package com.example.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.AuditLogItem
import com.example.core.EngineConfig
import com.example.core.EngineSnapshot
import com.example.core.MarketSessionClock
import com.example.core.SignalDirection
import com.example.core.TradingSignal
import com.example.core.ZfCoreEngine
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.TerminalCard
import com.example.ui.theme.AmberDim
import com.example.ui.theme.AmberGate
import com.example.ui.theme.BullionGold
import com.example.ui.theme.CrimsonDim
import com.example.ui.theme.CrimsonSell
import com.example.ui.theme.CyanDim
import com.example.ui.theme.ElevatedGraphite
import com.example.ui.theme.EmeraldBuy
import com.example.ui.theme.EmeraldDim
import com.example.ui.theme.GoldContainer
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.IceCyan
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.InkTertiary
import com.example.ui.theme.MonoFont
import com.example.ui.theme.VoidObsidian
import java.util.Locale
import kotlin.math.abs

@Composable
fun ControlScreen(
    snapshot: EngineSnapshot,
    config: EngineConfig,
    signals: List<TradingSignal>,
    auditLogs: List<AuditLogItem>,
    nowTickMs: Long,
    onToggleService: (Boolean) -> Unit,
    onUpdateConfig: ((EngineConfig) -> EngineConfig) -> Unit,
    onTriggerCooldown: (Int) -> Unit,
    onUnlockCooldown: () -> Unit,
    onResetDrawdown: (String) -> Unit,
    onTestVoiceAlert: (SignalDirection) -> Unit,
    onResetAdaptiveAndShadow: () -> Unit,
    onExportBackupJson: ((String) -> Unit) -> Unit,
    onImportBackupJson: (String, (Result<Int>) -> Unit) -> Unit,
    onOpenBlueprint: () -> Unit
) {
    val exportContext = LocalContext.current
    var backupFeedback by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var confirmResetAdaptive by remember { mutableStateOf(false) }
    var pendingExportJson by remember { mutableStateOf<String?>(null) }

    val saveBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val json = pendingExportJson
        pendingExportJson = null
        if (uri == null || json.isNullOrBlank()) return@rememberLauncherForActivityResult
        val ok = runCatching {
            exportContext.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(json) }
        }.isSuccess
        backupFeedback = if (ok) {
            "File backup .json berhasil disimpan ke perangkat." to true
        } else {
            "Gagal menulis file backup .json." to false
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val raw = runCatching {
            exportContext.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        }.getOrNull()
        if (raw.isNullOrBlank()) {
            backupFeedback = "File backup tidak dapat dibaca atau kosong." to false
            return@rememberLauncherForActivityResult
        }
        onImportBackupJson(raw) { result ->
            result.onSuccess { count ->
                backupFeedback = "Berhasil memulihkan backup ($count sinyal diproses)." to true
            }.onFailure { err ->
                backupFeedback = "Gagal impor: ${err.message ?: "format JSON tidak valid"}" to false
            }
        }
    }

    val inCooldown = config.cooldownUntilMs > nowTickMs
    val cooldownRemainMs = (config.cooldownUntilMs - nowTickMs).coerceAtLeast(0L)

    val dailyDdPct = if (config.dailyStartEquityUsd > 0) {
        ((config.dailyRealizedPnlUsd + config.currentFloatingPnlUsd) / config.dailyStartEquityUsd) * 100.0
    } else 0.0
    val weeklyDdPct = if (config.weeklyStartEquityUsd > 0) {
        ((config.weeklyRealizedPnlUsd + config.currentFloatingPnlUsd) / config.weeklyStartEquityUsd) * 100.0
    } else 0.0
    val monthlyDdPct = if (config.monthlyStartEquityUsd > 0) {
        ((config.monthlyRealizedPnlUsd + config.currentFloatingPnlUsd) / config.monthlyStartEquityUsd) * 100.0
    } else 0.0

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("control_screen_list"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. 24/5 Always-On Engine Preferences
        item {
            TerminalCard {
                SectionHeader(
                    title = "Operasi 24/5 & Notifikasi",
                    badge = if (config.serviceEnabled) "ON 24/5" else "UI ONLY",
                    badgeColor = if (config.serviceEnabled) EmeraldBuy else AmberGate
                )
                Spacer(modifier = Modifier.height(8.dp))

                SettingToggleRow(
                    title = "Monitor Latar Belakang 24/5",
                    subtitle = "Foreground Service (dataSync) hemat baterai; tidur otomatis saat tutup akhir pekan.",
                    checked = config.serviceEnabled,
                    testTag = "service_toggle_switch",
                    onCheckedChange = onToggleService
                )
                Spacer(modifier = Modifier.height(6.dp))
                SettingToggleRow(
                    title = "Notifikasi Sinyal Prioritas Tinggi",
                    subtitle = "Getar & bunyi saat Playbook A–D terverifikasi atau Mode Dingin aktif.",
                    checked = config.notifyOnSignal,
                    testTag = "notif_toggle_switch",
                    onCheckedChange = { enabled -> onUpdateConfig { it.copy(notifyOnSignal = enabled) } }
                )
                Spacer(modifier = Modifier.height(6.dp))
                SettingToggleRow(
                    title = "Notifikasi Khusus Konfluensi ${config.minConfluenceAlerts}/5 – 5/5",
                    subtitle = "Pola getar khusus saat minimal ${config.minConfluenceAlerts} dari 5 mesin (ZF-Core, APEX-Q, STRAT-X, PULSE-V, MACRO-X) searah.",
                    checked = config.notifyOnConfluence,
                    testTag = "confluence_notif_toggle_switch",
                    onCheckedChange = { enabled -> onUpdateConfig { it.copy(notifyOnConfluence = enabled) } }
                )
                Spacer(modifier = Modifier.height(6.dp))
                SettingToggleRow(
                    title = "Suara Sinyal Searah (BUY / SELL)",
                    subtitle = "Pengumuman suara otomatis saat ${config.minConfluenceAlerts}/5 s/d 5/5 mesin valid searah (offline, tanpa API key).",
                    checked = config.voiceAlertOnConfluence,
                    testTag = "voice_alert_toggle_switch",
                    onCheckedChange = { enabled -> onUpdateConfig { it.copy(voiceAlertOnConfluence = enabled) } }
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Minimal Mesin Searah untuk Alert (aktif: ${config.minConfluenceAlerts}/5)",
                    style = MaterialTheme.typography.labelSmall,
                    color = InkTertiary
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(2, 3, 4, 5).forEach { minReq ->
                        val selected = config.minConfluenceAlerts.coerceIn(2, 5) == minReq
                        BrokerChip(
                            label = if (minReq == 3) "$minReq/5 ★" else "$minReq/5",
                            selected = selected,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("min_confluence_chip_$minReq")
                        ) {
                            onUpdateConfig { it.copy(minConfluenceAlerts = minReq) }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { onTestVoiceAlert(SignalDirection.BUY) },
                        border = BorderStroke(1.dp, EmeraldBuy.copy(alpha = 0.65f)),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("test_voice_buy_button")
                    ) {
                        Icon(Icons.Rounded.VolumeUp, contentDescription = null, tint = EmeraldBuy, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Tes Suara BUY", color = EmeraldBuy, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { onTestVoiceAlert(SignalDirection.SELL) },
                        border = BorderStroke(1.dp, CrimsonSell.copy(alpha = 0.65f)),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("test_voice_sell_button")
                    ) {
                        Icon(Icons.Rounded.VolumeUp, contentDescription = null, tint = CrimsonSell, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Tes Suara SELL", color = CrimsonSell, maxLines = 1)
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                SettingToggleRow(
                    title = "Jam Hening Otomatis Suara Alert",
                    subtitle = String.format(
                        Locale.US,
                        "Matikan suara otomatis pukul %02d:00–%02d:00 WIB (notifikasi senyap tetap masuk).",
                        config.quietStartHourWib, config.quietEndHourWib
                    ),
                    checked = config.quietHoursEnabled,
                    testTag = "quiet_hours_toggle_switch",
                    onCheckedChange = { enabled -> onUpdateConfig { it.copy(quietHoursEnabled = enabled) } }
                )
                if (config.quietHoursEnabled) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf(
                            Triple(23, 7, "23–07 ★"),
                            Triple(22, 6, "22–06"),
                            Triple(0, 6, "00–06")
                        ).forEach { (startH, endH, label) ->
                            val selected = config.quietStartHourWib == startH && config.quietEndHourWib == endH
                            BrokerChip(
                                label = label,
                                selected = selected,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("quiet_preset_${startH}_$endH")
                            ) {
                                onUpdateConfig { it.copy(quietStartHourWib = startH, quietEndHourWib = endH) }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text("Interval Polling Quote (Detik)", style = MaterialTheme.typography.labelSmall, color = InkTertiary)
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(2 to "2 dtk (Cepat)", 3 to "3 dtk (Standar)", 5 to "5 dtk (Hemat)").forEach { (sec, label) ->
                        val selected = config.pollingIntervalSec == sec
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clickable { onUpdateConfig { it.copy(pollingIntervalSec = sec) } },
                            contentAlignment = Alignment.Center
                        ) {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(8.dp),
                                color = if (selected) GoldContainer else ElevatedGraphite,
                                border = BorderStroke(1.dp, if (selected) BullionGold else HairlineBorder)
                            ) {
                                Box(modifier = Modifier.padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                                    Text(label, style = MaterialTheme.typography.labelSmall, color = if (selected) BullionGold else InkSecondary, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text("Preset Biaya Broker", style = MaterialTheme.typography.labelSmall, color = InkTertiary)
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    BrokerChip("ECN RAW ($7)", config.brokerPreset == "ECN_RAW", Modifier.weight(1f)) {
                        onUpdateConfig { it.copy(brokerPreset = "ECN_RAW", commissionRtPerLot = 7.0, slippageBufferUsd = 0.20) }
                    }
                    BrokerChip("STANDARD ($0)", config.brokerPreset == "STANDARD", Modifier.weight(1f)) {
                        onUpdateConfig { it.copy(brokerPreset = "STANDARD", commissionRtPerLot = 0.0, slippageBufferUsd = 0.35) }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = String.format(Locale.US, "Koreksi Spread Ekstra Broker (aktif: +$%.2f)", config.brokerSpreadOffsetUsd),
                    style = MaterialTheme.typography.labelSmall,
                    color = InkTertiary
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    listOf(0.0 to "+$0.00", 0.20 to "+$0.20", 0.40 to "+$0.40", 0.60 to "+$0.60").forEach { (offset, label) ->
                        val selected = abs(config.brokerSpreadOffsetUsd - offset) < 0.01
                        BrokerChip(label, selected, Modifier.weight(1f)) {
                            onUpdateConfig { it.copy(brokerSpreadOffsetUsd = offset) }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                BatteryOptimizationRow()
            }
        }

        // 2. Mode Dingin (Hard Cooldown Bab 7.2)
        item {
            TerminalCard(borderColor = if (inCooldown) CrimsonSell else HairlineBorder) {
                SectionHeader(
                    title = "Mode Dingin (Bab 7.2)",
                    badge = if (inCooldown) MarketSessionClock.formatCountdown(cooldownRemainMs) else "SIAP",
                    badgeColor = if (inCooldown) CrimsonSell else EmeraldBuy
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = if (inCooldown) {
                        "Entry baru terkunci. Syarat buka: timer selesai & 3 bar M15 stabil (${snapshot.stableBarsSinceCooldown}/3)."
                    } else {
                        "Aktif otomatis saat S_raw ≥ P95 atau 3 kekalahan beruntun (Saat ini: ${config.consecutiveLosses}/3)."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    if (inCooldown) {
                        Button(
                            onClick = onUnlockCooldown,
                            colors = ButtonDefaults.buttonColors(containerColor = AmberGate, contentColor = VoidObsidian),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("unlock_cooldown_button")
                        ) {
                            Text("Buka Kunci Manual (Override)", fontWeight = FontWeight.Bold)
                        }
                    } else {
                        OutlinedButton(
                            onClick = { onTriggerCooldown(30) },
                            border = BorderStroke(1.dp, IceCyan.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("cooldown_30_button")
                        ) {
                            Icon(Icons.Rounded.AcUnit, contentDescription = null, tint = IceCyan, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Bekukan 30 mnt", color = IceCyan)
                        }
                        OutlinedButton(
                            onClick = { onTriggerCooldown(60) },
                            border = BorderStroke(1.dp, CrimsonSell.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("cooldown_60_button")
                        ) {
                            Text("Bekukan 60 mnt", color = CrimsonSell)
                        }
                    }
                }
            }
        }

        // 3. Drawdown Locks (Daily -2%, Weekly -5%, Monthly -10%)
        item {
            TerminalCard {
                SectionHeader(title = "Kunci Drawdown Berlapis (Bab 7.1)")
                Spacer(modifier = Modifier.height(10.dp))
                DrawdownRow("Harian", dailyDdPct, ZfCoreEngine.DAILY_DD_LOCK_PCT) { onResetDrawdown("DAILY") }
                Spacer(modifier = Modifier.height(8.dp))
                DrawdownRow("Mingguan", weeklyDdPct, ZfCoreEngine.WEEKLY_DD_LOCK_PCT) { onResetDrawdown("WEEKLY") }
                Spacer(modifier = Modifier.height(8.dp))
                DrawdownRow("Bulanan", monthlyDdPct, ZfCoreEngine.MONTHLY_DD_LOCK_PCT) { onResetDrawdown("MONTHLY") }
            }
        }

        // 4. Weekly USD Economic Calendar
        item {
            TerminalCard {
                SectionHeader(
                    title = "Kalender Berita USD (Pekan Ini)",
                    badge = "${snapshot.economicEvents.size} EVENT",
                    badgeColor = BullionGold
                )
                Spacer(modifier = Modifier.height(8.dp))
                if (snapshot.economicEvents.isEmpty()) {
                    Text(
                        text = "Belum ada data kalender dari FairEconomy. Akan diperbarui otomatis setiap 15 menit.",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        snapshot.economicEvents.take(8).forEach { ev ->
                            val isHigh = ev.isHighImpactUsd
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (isHigh) CrimsonDim.copy(alpha = 0.45f) else ElevatedGraphite)
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Event,
                                    contentDescription = null,
                                    tint = if (isHigh) CrimsonSell else IceCyan,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(ev.title, style = MaterialTheme.typography.bodySmall, color = InkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        text = "${MarketSessionClock.formatWibShortDateTime(ev.timestampMs)} · Est ${ev.forecast} · Prev ${ev.previous}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont),
                                        color = InkTertiary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                StatusPill(
                                    text = ev.impact.uppercase(),
                                    color = if (isHigh) CrimsonSell else AmberGate,
                                    bgColor = if (isHigh) CrimsonDim else AmberDim
                                )
                            }
                        }
                    }
                }
            }
        }

        // 5. Blueprint Reference Launcher
        item {
            TerminalCard(
                modifier = Modifier
                    .clickable { onOpenBlueprint() }
                    .testTag("open_blueprint_card"),
                borderColor = BullionGold.copy(alpha = 0.4f)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.MenuBook, contentDescription = null, tint = BullionGold, modifier = Modifier.size(22.dp))
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text("Ringkasan Blueprint ZF-Core V3.0", style = MaterialTheme.typography.titleSmall, color = BullionGold, fontWeight = FontWeight.Bold)
                            Text("10 Bab kanonis & daftar aturan V16.x yang dipensiunkan", style = MaterialTheme.typography.labelSmall, color = InkSecondary)
                        }
                    }
                    StatusPill("BUKA", BullionGold, GoldContainer)
                }
            }
        }

        // 6. Backup / Restore JSON, Reset Adaptive & Shadow, and Export CSV
        item {
            TerminalCard(borderColor = IceCyan.copy(alpha = 0.3f)) {
                SectionHeader(
                    title = "Backup, Pulihkan & Reset Mesin",
                    badge = "AMAN",
                    badgeColor = IceCyan
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Backup JSON menyimpan riwayat sinyal, bobot adaptif, statistik shadow live, dan pengaturan risiko tanpa izin penyimpanan.",
                    style = MaterialTheme.typography.labelSmall,
                    color = InkSecondary
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = {
                            onExportBackupJson { json ->
                                pendingExportJson = json
                                val launched = runCatching {
                                    saveBackupLauncher.launch("zuhri-xau-v41-backup.json")
                                }.isSuccess
                                if (!launched) {
                                    pendingExportJson = null
                                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "application/json"
                                        putExtra(Intent.EXTRA_SUBJECT, "Zuhri XAU V4.1 - Backup JSON")
                                        putExtra(Intent.EXTRA_TEXT, json)
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    runCatching {
                                        exportContext.startActivity(Intent.createChooser(sendIntent, "Simpan / Bagikan Backup JSON"))
                                        backupFeedback = "Backup JSON siap dibagikan." to true
                                    }.onFailure {
                                        backupFeedback = "Gagal membuka menu simpan backup." to false
                                    }
                                }
                            }
                        },
                        border = BorderStroke(1.dp, BullionGold.copy(alpha = 0.65f)),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("export_backup_json_button")
                    ) {
                        Icon(Icons.Rounded.Backup, contentDescription = null, tint = BullionGold, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Backup JSON", color = BullionGold, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                            }.onFailure {
                                backupFeedback = "Tidak ada pemilih file di perangkat ini." to false
                            }
                        },
                        border = BorderStroke(1.dp, EmeraldBuy.copy(alpha = 0.65f)),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("import_backup_json_button")
                    ) {
                        Icon(Icons.Rounded.Restore, contentDescription = null, tint = EmeraldBuy, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Impor JSON", color = EmeraldBuy, maxLines = 1)
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        val csv = buildCsvExport(signals, auditLogs)
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/csv"
                            putExtra(Intent.EXTRA_SUBJECT, "Zuhri XAU V4.1 - Export Sinyal & Audit Log")
                            putExtra(Intent.EXTRA_TEXT, csv)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        runCatching {
                            exportContext.startActivity(Intent.createChooser(sendIntent, "Ekspor CSV Zuhri XAU V4.1"))
                        }
                    },
                    border = BorderStroke(1.dp, IceCyan.copy(alpha = 0.65f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("export_csv_button")
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, tint = IceCyan, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("1-Tap Ekspor CSV (Sinyal & Audit Log)", color = IceCyan, fontWeight = FontWeight.SemiBold)
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        if (!confirmResetAdaptive) {
                            confirmResetAdaptive = true
                        } else {
                            confirmResetAdaptive = false
                            onResetAdaptiveAndShadow()
                            backupFeedback = "Bobot adaptif 5 mesin & statistik Shadow Live direset." to true
                        }
                    },
                    border = BorderStroke(1.dp, if (confirmResetAdaptive) CrimsonSell else AmberGate.copy(alpha = 0.65f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("reset_adaptive_shadow_button")
                ) {
                    Icon(
                        Icons.Rounded.RestartAlt,
                        contentDescription = null,
                        tint = if (confirmResetAdaptive) CrimsonSell else AmberGate,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (confirmResetAdaptive) "Ketuk Sekali Lagi untuk Konfirmasi Reset" else "Reset Bobot Adaptif & Shadow Live",
                        color = if (confirmResetAdaptive) CrimsonSell else AmberGate,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (confirmResetAdaptive) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Riwayat sinyal di Room Vault tetap aman dan tidak dihapus.",
                        style = MaterialTheme.typography.labelSmall,
                        color = InkTertiary
                    )
                }
                backupFeedback?.let { (msg, isOk) ->
                    Spacer(modifier = Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isOk) EmeraldDim.copy(alpha = 0.45f) else CrimsonDim.copy(alpha = 0.45f))
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isOk) EmeraldBuy else CrimsonSell
                        )
                    }
                }
            }
        }
        item {
            SectionHeader(title = "Audit Log Sistem (Room Vault)", badge = "${auditLogs.size}")
        }
        items(auditLogs.take(20), key = { it.id }) { log ->
            val col = when (log.level) {
                "CONFLUENCE" -> BullionGold
                "SIGNAL" -> EmeraldBuy
                "COOLDOWN", "ERROR" -> CrimsonSell
                "GATE" -> AmberGate
                else -> IceCyan
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(ElevatedGraphite)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Top
            ) {
                StatusPill(log.level, col, col.copy(alpha = 0.14f))
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(log.title, style = MaterialTheme.typography.bodySmall, color = InkPrimary, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(MarketSessionClock.formatWibTime(log.timestampMs), style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont), color = InkTertiary)
                    }
                    Text(log.detail, style = MaterialTheme.typography.labelSmall, color = InkSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (log.checksum.isNotBlank()) {
                        Text("hash:${log.checksum}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont), color = InkTertiary)
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(8.dp)) }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(ElevatedGraphite)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = InkPrimary, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = InkTertiary)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
            colors = SwitchDefaults.colors(
                checkedThumbColor = VoidObsidian,
                checkedTrackColor = BullionGold,
                uncheckedThumbColor = InkSecondary,
                uncheckedTrackColor = HairlineBorder
            )
        )
    }
}

@Composable
private fun BrokerChip(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(8.dp),
            color = if (selected) GoldContainer else ElevatedGraphite,
            border = BorderStroke(1.dp, if (selected) BullionGold else HairlineBorder)
        ) {
            Box(modifier = Modifier.padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                Text(label, style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFont), color = if (selected) BullionGold else InkSecondary, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun DrawdownRow(
    label: String,
    currentPct: Double,
    limitPct: Double,
    onReset: () -> Unit
) {
    val usedRatio = if (currentPct < 0) (abs(currentPct) / abs(limitPct)).toFloat().coerceIn(0f, 1f) else 0f
    val barColor = when {
        usedRatio >= 0.9f -> CrimsonSell
        usedRatio >= 0.5f -> AmberGate
        else -> EmeraldBuy
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(ElevatedGraphite)
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("$label (Batas ${String.format(Locale.US, "%.1f%%", limitPct)})", style = MaterialTheme.typography.bodySmall, color = InkPrimary, fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = String.format(Locale.US, "%+.2f%%", currentPct),
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFont),
                    color = barColor,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clickable { onReset() }
                        .padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Reset $label", tint = IceCyan, modifier = Modifier.size(18.dp))
                }
            }
        }
        LinearProgressIndicator(
            progress = { usedRatio },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(4.dp)),
            color = barColor,
            trackColor = CyanDim
        )
    }
}

@Composable
private fun BatteryOptimizationRow() {
    val context = LocalContext.current
    val isIgnoring = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        pm?.isIgnoringBatteryOptimizations(context.packageName) == true
    } else true

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("battery_opt_row"),
        shape = RoundedCornerShape(10.dp),
        color = if (isIgnoring) EmeraldDim.copy(alpha = 0.45f) else AmberDim.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, if (isIgnoring) EmeraldBuy.copy(alpha = 0.55f) else AmberGate.copy(alpha = 0.7f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    // Open directly to this app's Info/Battery screen so user finds "Tidak Dibatasi" in 1 tap
                    val appDetails = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.fromParts("package", context.packageName, null)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    val openedDetails = runCatching { context.startActivity(appDetails) }.isSuccess
                    if (!openedDetails) {
                        val battList = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        if (runCatching { context.startActivity(battList) }.isFailure) {
                            val fallback = Intent(Settings.ACTION_SETTINGS).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            runCatching { context.startActivity(fallback) }
                        }
                    }
                }
                .heightIn(min = 48.dp)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(
                    imageVector = Icons.Rounded.BatteryChargingFull,
                    contentDescription = null,
                    tint = if (isIgnoring) EmeraldBuy else AmberGate,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text(
                        text = if (isIgnoring) "Tetap ON Saat Layar Mati: AKTIF" else "Optimasi Baterai Masih Membatasi",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isIgnoring) EmeraldBuy else AmberGate,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (isIgnoring) {
                            "WakeLock + Auto-Restart aktif 24/5 walau layar dikunci atau aplikasi digeser."
                        } else {
                            "Ketuk untuk buka Pengaturan Baterai aplikasi ini lalu pilih 'Tidak Dibatasi'."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = InkSecondary
                    )
                }
            }
            Spacer(modifier = Modifier.width(6.dp))
            StatusPill(
                text = if (isIgnoring) "AMAN" else "ATUR",
                color = if (isIgnoring) EmeraldBuy else AmberGate,
                bgColor = if (isIgnoring) EmeraldDim else AmberDim
            )
        }
    }
}

private fun csvEscape(raw: String): String {
    val clean = raw.replace("\r", " ").replace("\n", " ")
    return if (clean.contains(',') || clean.contains('"')) {
        "\"${clean.replace("\"", "\"\"")}\""
    } else clean
}

private fun buildCsvExport(signals: List<TradingSignal>, auditLogs: List<AuditLogItem>): String {
    val sb = StringBuilder()
    sb.appendLine("SECTION,TIMESTAMP_WIB,KEY_OR_LEVEL,PLAYBOOK_OR_TITLE,DIRECTION,ENTRY,SL,TP1,TP2,NET_RR,STATUS,REALIZED_R_OR_DETAIL")
    signals.forEach { s ->
        sb.appendLine(
            listOf(
                "SIGNAL",
                csvEscape(MarketSessionClock.formatWibShortDateTime(s.timestampMs)),
                csvEscape(s.idempotencyKey),
                csvEscape(s.playbook.code),
                s.direction.label,
                String.format(Locale.US, "%.2f", s.entryPrice),
                String.format(Locale.US, "%.2f", s.stopLoss),
                String.format(Locale.US, "%.2f", s.tp1Price),
                String.format(Locale.US, "%.2f", s.tp2Price),
                String.format(Locale.US, "%.2f", s.netRr),
                s.status.name,
                s.realizedR?.let { String.format(Locale.US, "%.2f", it) } ?: ""
            ).joinToString(",")
        )
    }
    auditLogs.take(120).forEach { log ->
        sb.appendLine(
            listOf(
                "AUDIT",
                csvEscape(MarketSessionClock.formatWibShortDateTime(log.timestampMs)),
                csvEscape(log.level),
                csvEscape(log.title),
                "", "", "", "", "", "", "",
                csvEscape(log.detail)
            ).joinToString(",")
        )
    }
    return sb.toString()
}