package com.cloudvault.app.domain.upload

import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

enum class UploadScheduleMode(val label: String) {
    ALWAYS("Always Auto"),
    NIGHT_ONLY("Scheduled / Night"),
    MANUAL_ONLY("Manual Only"),
}

/**
 * Pure JVM-testable helper determining whether automatic background uploads may run right now
 * and computing the exact delay until the next allowed upload window.
 */
object UploadSchedulePolicy {

    fun isWithinWindow(currentHour: Int, startHour: Int, endHour: Int): Boolean {
        val h = ((currentHour % 24) + 24) % 24
        val start = ((startHour % 24) + 24) % 24
        val end = ((endHour % 24) + 24) % 24
        if (start == end) return true
        return if (start < end) {
            h in start until end
        } else {
            // Overnight window, e.g. 23 -> 6
            h >= start || h < end
        }
    }

    fun isAutoUploadAllowedNow(
        mode: UploadScheduleMode,
        startHour: Int,
        endHour: Int,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Boolean = when (mode) {
        UploadScheduleMode.ALWAYS -> true
        UploadScheduleMode.MANUAL_ONLY -> false
        UploadScheduleMode.NIGHT_ONLY -> {
            val hour = Instant.ofEpochMilli(nowMillis).atZone(zoneId).hour
            isWithinWindow(hour, startHour, endHour)
        }
    }

    /**
     * Returns 0 if [nowMillis] is already inside the window; otherwise returns milliseconds
     * until the next occurrence of [startHour]:00 in [zoneId].
     */
    fun delayUntilNextWindowMs(
        nowMillis: Long,
        startHour: Int,
        endHour: Int,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Long {
        val now: ZonedDateTime = Instant.ofEpochMilli(nowMillis).atZone(zoneId)
        val start = ((startHour % 24) + 24) % 24
        val end = ((endHour % 24) + 24) % 24
        if (isWithinWindow(now.hour, start, end)) return 0L

        var nextStart = now.toLocalDate().atTime(start, 0).atZone(zoneId)
        if (!nextStart.isAfter(now)) {
            nextStart = nextStart.plusDays(1)
        }
        return (nextStart.toInstant().toEpochMilli() - nowMillis).coerceAtLeast(1_000L)
    }

    fun formatHour(hour: Int): String {
        val h = ((hour % 24) + 24) % 24
        return when {
            h == 0 -> "12:00 AM"
            h < 12 -> "$h:00 AM"
            h == 12 -> "12:00 PM"
            else -> "${h - 12}:00 PM"
        }
    }

    fun formatWindow(startHour: Int, endHour: Int): String {
        val start = ((startHour % 24) + 24) % 24
        val end = ((endHour % 24) + 24) % 24
        if (start == end) return "All day"
        return "${formatHour(start)} – ${formatHour(end)}"
    }
}
