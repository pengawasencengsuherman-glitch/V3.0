package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.core.AuditLogItem
import com.example.core.MarketRegime
import com.example.core.MarketSession
import com.example.core.PlaybookType
import com.example.core.SignalDirection
import com.example.core.SignalStatus
import com.example.core.SmtDivergenceState
import com.example.core.TradingSignal

@Entity(tableName = "signal_history")
data class SignalEntity(
    @PrimaryKey val idempotencyKey: String,
    val timestampMs: Long,
    val expiresAtMs: Long,
    val playbookCode: String,
    val direction: String,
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
    val regime: String,
    val session: String,
    val htfBias: String,
    val smtState: String,
    val status: String,
    val rationale: String,
    val realizedR: Double?
) {
    fun toDomain(): TradingSignal = TradingSignal(
        idempotencyKey = idempotencyKey,
        timestampMs = timestampMs,
        expiresAtMs = expiresAtMs,
        playbook = PlaybookType.entries.firstOrNull { it.code == playbookCode } ?: PlaybookType.A_TREND,
        direction = if (direction == "SELL") SignalDirection.SELL else SignalDirection.BUY,
        entryPrice = entryPrice,
        stopLoss = stopLoss,
        tp1Price = tp1Price,
        tp2Price = tp2Price,
        netRr = netRr,
        grossRr = grossRr,
        suggestedLots = suggestedLots,
        riskPctUsed = riskPctUsed,
        atrM15 = atrM15,
        spreadAtSignal = spreadAtSignal,
        sRawAtSignal = sRawAtSignal,
        sNormAtSignal = sNormAtSignal,
        regime = MarketRegime.entries.firstOrNull { it.name == regime } ?: MarketRegime.TRANSITION,
        session = MarketSession.entries.firstOrNull { it.name == session } ?: MarketSession.INTER_SESSION,
        htfBias = htfBias,
        smtState = SmtDivergenceState.entries.firstOrNull { it.name == smtState } ?: SmtDivergenceState.NONE,
        status = SignalStatus.entries.firstOrNull { it.name == status } ?: SignalStatus.ACTIVE,
        rationale = rationale,
        realizedR = realizedR
    )

    companion object {
        fun fromDomain(s: TradingSignal): SignalEntity = SignalEntity(
            idempotencyKey = s.idempotencyKey,
            timestampMs = s.timestampMs,
            expiresAtMs = s.expiresAtMs,
            playbookCode = s.playbook.code,
            direction = s.direction.name,
            entryPrice = s.entryPrice,
            stopLoss = s.stopLoss,
            tp1Price = s.tp1Price,
            tp2Price = s.tp2Price,
            netRr = s.netRr,
            grossRr = s.grossRr,
            suggestedLots = s.suggestedLots,
            riskPctUsed = s.riskPctUsed,
            atrM15 = s.atrM15,
            spreadAtSignal = s.spreadAtSignal,
            sRawAtSignal = s.sRawAtSignal,
            sNormAtSignal = s.sNormAtSignal,
            regime = s.regime.name,
            session = s.session.name,
            htfBias = s.htfBias,
            smtState = s.smtState.name,
            status = s.status.name,
            rationale = s.rationale,
            realizedR = s.realizedR
        )
    }
}

/** Active Memory Archival Vault snapshot (>= 120 sessions retention per ZF-AUD-09). */
@Entity(tableName = "session_snapshots")
data class SessionSnapshotEntity(
    @PrimaryKey val barTimestampMs: Long,
    val closePrice: Double,
    val atrM15: Double,
    val sRaw: Double,
    val zDrift: Double,
    val vRatio: Double,
    val spreadEstimate: Double,
    val regime: String,
    val checksum: String
)

@Entity(tableName = "audit_logs")
data class AuditLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampMs: Long,
    val level: String,
    val title: String,
    val detail: String,
    val checksum: String
) {
    fun toDomain(): AuditLogItem = AuditLogItem(
        id = id,
        timestampMs = timestampMs,
        level = level,
        title = title,
        detail = detail,
        checksum = checksum
    )
}
