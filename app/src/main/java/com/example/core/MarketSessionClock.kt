package com.example.core

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * DST-aware canonical clock anchored to IANA America/New_York (API 24+ safe via java.util.TimeZone).
 * Replaces static WIB rollover windows that broke across EDT/EST transitions (ZF-AUD-07).
 */
object MarketSessionClock {
    private val NY_TZ: TimeZone = TimeZone.getTimeZone("America/New_York")
    private val WIB_TZ: TimeZone = TimeZone.getTimeZone("Asia/Jakarta")
    private val UTC_TZ: TimeZone = TimeZone.getTimeZone("UTC")

    fun currentSession(epochMs: Long): MarketSession {
        val cal = Calendar.getInstance(NY_TZ).apply { timeInMillis = epochMs }
        val dayOfWeek = cal.get(Calendar.DAY_OF_WEEK)
        val minutes = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)

        // XAUUSD 24/5 market closure: Friday 17:00 ET -> Sunday 18:00 ET
        val isWeekendClosed = when (dayOfWeek) {
            Calendar.SATURDAY -> true
            Calendar.FRIDAY -> minutes >= 17 * 60
            Calendar.SUNDAY -> minutes < 18 * 60
            else -> false
        }
        if (isWeekendClosed) return MarketSession.WEEKEND_STANDBY

        // Rollover Blackout: 16:50 – 18:15 America/New_York (auto EDT/EST)
        if (minutes in (16 * 60 + 50)..(18 * 60 + 15)) {
            return MarketSession.ROLLOVER_BLACKOUT
        }

        // Asia Range / Accumulation: 19:00 – 02:00 ET
        if (minutes >= 19 * 60 || minutes < 2 * 60) {
            return MarketSession.ASIA_ACCUMULATION
        }

        // London Killzone: 02:00 – 05:00 ET
        if (minutes in (2 * 60) until (5 * 60)) {
            return MarketSession.LONDON_KILLZONE
        }

        // LDN–NY Overlap (Primary): 08:00 – 11:30 ET
        if (minutes in (8 * 60) until (11 * 60 + 30)) {
            return MarketSession.LDN_NY_OVERLAP
        }

        // NY Late / Drain: 13:00 – 16:50 ET
        if (minutes in (13 * 60) until (16 * 60 + 50)) {
            return MarketSession.NY_LATE_DRAIN
        }

        return MarketSession.INTER_SESSION
    }

    fun isNyRolloverBlackout(epochMs: Long): Boolean =
        currentSession(epochMs) == MarketSession.ROLLOVER_BLACKOUT

    fun isWeekendClosed(epochMs: Long): Boolean =
        currentSession(epochMs) == MarketSession.WEEKEND_STANDBY

    fun isInAsianSession(epochMs: Long): Boolean {
        val cal = Calendar.getInstance(NY_TZ).apply { timeInMillis = epochMs }
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        return hour >= 19 || hour < 2
    }

    fun nyHourOfDay(epochMs: Long): Int {
        val cal = Calendar.getInstance(NY_TZ).apply { timeInMillis = epochMs }
        return cal.get(Calendar.HOUR_OF_DAY)
    }

    fun isWednesdayTripleSwap(epochMs: Long): Boolean {
        val cal = Calendar.getInstance(NY_TZ).apply { timeInMillis = epochMs }
        return cal.get(Calendar.DAY_OF_WEEK) == Calendar.WEDNESDAY
    }

    fun nyOffsetLabel(epochMs: Long): String {
        val inDst = NY_TZ.inDaylightTime(Date(epochMs))
        return if (inDst) "EDT (UTC-4)" else "EST (UTC-5)"
    }

    fun formatNyTime(epochMs: Long): String {
        val fmt = SimpleDateFormat("HH:mm:ss", Locale.US).apply { timeZone = NY_TZ }
        return fmt.format(Date(epochMs))
    }

    fun formatWibTime(epochMs: Long): String {
        val fmt = SimpleDateFormat("HH:mm:ss", Locale.US).apply { timeZone = WIB_TZ }
        return fmt.format(Date(epochMs))
    }

    fun formatWibShortDateTime(epochMs: Long): String {
        val fmt = SimpleDateFormat("dd MMM HH:mm", Locale.US).apply { timeZone = WIB_TZ }
        return "${fmt.format(Date(epochMs))} WIB"
    }

    fun formatUtcIsoShort(epochMs: Long): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm'Z'", Locale.US).apply { timeZone = UTC_TZ }
        return fmt.format(Date(epochMs))
    }

    fun formatCountdown(diffMs: Long): String {
        if (diffMs <= 0) return "00:00"
        val totalSec = diffMs / 1000L
        val days = totalSec / 86400L
        val hours = (totalSec % 86400L) / 3600L
        val mins = (totalSec % 3600L) / 60L
        val secs = totalSec % 60L
        return when {
            days > 0 -> "${days}h ${hours}j ${mins}m"
            hours > 0 -> String.format(Locale.US, "%dj %02dm", hours, mins)
            else -> String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }

    fun nyDayKey(epochMs: Long): String {
        // Trading day rolls at 17:00 ET
        val shifted = epochMs + 7 * 60 * 60 * 1000L
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = NY_TZ }
        return fmt.format(Date(shifted))
    }

    fun isWithinQuietHoursWib(epochMs: Long, startHourWib: Int, endHourWib: Int): Boolean {
        val start = startHourWib.coerceIn(0, 23)
        val end = endHourWib.coerceIn(0, 23)
        if (start == end) return false
        val cal = Calendar.getInstance(WIB_TZ).apply { timeInMillis = epochMs }
        val hour = cal.get(Calendar.HOUR_OF_DAY)
        return if (start < end) {
            hour in start until end
        } else {
            hour >= start || hour < end
        }
    }
}
