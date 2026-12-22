package com.example.core

import org.json.JSONArray
import org.json.JSONObject

data class BackupPayload(
    val version: Int = 1,
    val exportedAtMs: Long = System.currentTimeMillis(),
    val signals: List<TradingSignal> = emptyList(),
    val adaptiveWeightsJson: String = "",
    val shadowWins: Int = 0,
    val shadowLosses: Int = 0,
    val shadowNetR: Double = 0.0,
    val equityUsd: Double = 1000.0,
    val baseRiskPct: Double = 1.0,
    val brokerSpreadOffsetUsd: Double = 0.0,
    val minConfluenceAlerts: Int = 3
)

/**
 * Zero-permission portable JSON backup serializer for signal vault, adaptive weights,
 * shadow stats, and core risk preferences.
 */
object BackupSerializer {

    fun encode(payload: BackupPayload): String {
        val root = JSONObject()
        root.put("app", "ZuhriXauV3")
        root.put("version", payload.version)
        root.put("exportedAtMs", payload.exportedAtMs)
        root.put("adaptiveWeightsJson", payload.adaptiveWeightsJson)
        root.put("shadowWins", payload.shadowWins.coerceAtLeast(0))
        root.put("shadowLosses", payload.shadowLosses.coerceAtLeast(0))
        root.put("shadowNetR", if (payload.shadowNetR.isFinite()) payload.shadowNetR else 0.0)
        root.put("equityUsd", payload.equityUsd.coerceAtLeast(10.0))
        root.put("baseRiskPct", payload.baseRiskPct.coerceIn(0.1, 5.0))
        root.put("brokerSpreadOffsetUsd", payload.brokerSpreadOffsetUsd.coerceIn(0.0, 2.0))
        root.put("minConfluenceAlerts", payload.minConfluenceAlerts.coerceIn(2, 5))

        val sigArr = JSONArray()
        payload.signals.forEach { s ->
            val obj = JSONObject()
            obj.put("key", s.idempotencyKey)
            obj.put("ts", s.timestampMs)
            obj.put("exp", s.expiresAtMs)
            obj.put("pb", s.playbook.code)
            obj.put("dir", s.direction.name)
            obj.put("entry", s.entryPrice)
            obj.put("sl", s.stopLoss)
            obj.put("tp1", s.tp1Price)
            obj.put("tp2", s.tp2Price)
            obj.put("netRr", s.netRr)
            obj.put("grossRr", s.grossRr)
            obj.put("lots", s.suggestedLots)
            obj.put("riskPct", s.riskPctUsed)
            obj.put("atr", s.atrM15)
            obj.put("spread", s.spreadAtSignal)
            obj.put("sRaw", s.sRawAtSignal)
            obj.put("sNorm", s.sNormAtSignal)
            obj.put("regime", s.regime.name)
            obj.put("session", s.session.name)
            obj.put("htf", s.htfBias)
            obj.put("smt", s.smtState.name)
            obj.put("status", s.status.name)
            obj.put("rationale", s.rationale)
            if (s.realizedR != null && s.realizedR.isFinite()) {
                obj.put("realizedR", s.realizedR)
            }
            sigArr.put(obj)
        }
        root.put("signals", sigArr)
        return root.toString(2)
    }

    fun decode(rawJson: String): BackupPayload? {
        if (rawJson.isBlank()) return null
        return runCatching {
            val root = JSONObject(rawJson)
            if (root.optString("app") != "ZuhriXauV3") return@runCatching null
            val sigArr = root.optJSONArray("signals") ?: JSONArray()
            val signals = ArrayList<TradingSignal>(sigArr.length())
            for (i in 0 until sigArr.length()) {
                val o = sigArr.optJSONObject(i) ?: continue
                val key = o.optString("key")
                if (key.isBlank()) continue
                val realizedR = if (o.has("realizedR") && !o.isNull("realizedR")) {
                    o.optDouble("realizedR", Double.NaN).takeIf { it.isFinite() }
                } else null
                signals.add(
                    TradingSignal(
                        idempotencyKey = key,
                        timestampMs = o.optLong("ts", 0L),
                        expiresAtMs = o.optLong("exp", 0L),
                        playbook = PlaybookType.entries.firstOrNull { it.code == o.optString("pb") } ?: PlaybookType.A_TREND,
                        direction = if (o.optString("dir") == "SELL") SignalDirection.SELL else SignalDirection.BUY,
                        entryPrice = o.optDouble("entry", 0.0),
                        stopLoss = o.optDouble("sl", 0.0),
                        tp1Price = o.optDouble("tp1", 0.0),
                        tp2Price = o.optDouble("tp2", 0.0),
                        netRr = o.optDouble("netRr", 1.5),
                        grossRr = o.optDouble("grossRr", 1.6),
                        suggestedLots = o.optDouble("lots", 0.01),
                        riskPctUsed = o.optDouble("riskPct", 0.5),
                        atrM15 = o.optDouble("atr", 3.0),
                        spreadAtSignal = o.optDouble("spread", 0.25),
                        sRawAtSignal = o.optDouble("sRaw", 0.5),
                        sNormAtSignal = o.optDouble("sNorm", 0.3),
                        regime = MarketRegime.entries.firstOrNull { it.name == o.optString("regime") } ?: MarketRegime.TRANSITION,
                        session = MarketSession.entries.firstOrNull { it.name == o.optString("session") } ?: MarketSession.INTER_SESSION,
                        htfBias = o.optString("htf", "NETRAL"),
                        smtState = SmtDivergenceState.entries.firstOrNull { it.name == o.optString("smt") } ?: SmtDivergenceState.NONE,
                        status = SignalStatus.entries.firstOrNull { it.name == o.optString("status") } ?: SignalStatus.EXPIRED,
                        rationale = o.optString("rationale", ""),
                        realizedR = realizedR
                    )
                )
            }
            BackupPayload(
                version = root.optInt("version", 1),
                exportedAtMs = root.optLong("exportedAtMs", 0L),
                signals = signals,
                adaptiveWeightsJson = root.optString("adaptiveWeightsJson", ""),
                shadowWins = root.optInt("shadowWins", 0).coerceAtLeast(0),
                shadowLosses = root.optInt("shadowLosses", 0).coerceAtLeast(0),
                shadowNetR = root.optDouble("shadowNetR", 0.0).let { if (it.isFinite()) it else 0.0 },
                equityUsd = root.optDouble("equityUsd", 1000.0).coerceAtLeast(10.0),
                baseRiskPct = root.optDouble("baseRiskPct", 1.0).coerceIn(0.1, 5.0),
                brokerSpreadOffsetUsd = root.optDouble("brokerSpreadOffsetUsd", 0.0).coerceIn(0.0, 2.0),
                minConfluenceAlerts = root.optInt("minConfluenceAlerts", 3).coerceIn(2, 5)
            )
        }.getOrNull()
    }
}
