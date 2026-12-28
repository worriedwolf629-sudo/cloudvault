package com.cloudvault.app.domain.gallery

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class AudioFilterPill(val label: String) {
    ALL("All"),
    MP3("MP3"),
    M4A("M4A"),
    VOICE_NOTES("Voice Notes"),
    SYNCED("Synced"),
}

enum class AudioSortMode(val label: String) {
    DATE_DESC("Newest"),
    DATE_ASC("Oldest"),
    NAME_ASC("Name A–Z"),
    SIZE_DESC("Size"),
    DURATION_DESC("Duration"),
}

object MediaRowFormatting {
    private val SHORT_DATE = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.ENGLISH)
    private val SHORT_DATE_YEAR = DateTimeFormatter.ofPattern("EEE, MMM d, yyyy", Locale.ENGLISH)
    private val MONTH_DAY = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH)
    private val MONTH_DAY_YEAR = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH)

    val DOCUMENT_EXTENSIONS: Set<String> = setOf(
        "pdf", "doc", "docx", "ppt", "pptx", "xls", "xlsx",
        "txt", "csv", "zip", "rar", "7z", "apk", "epub", "odt", "odp", "ods",
    )

    fun isDocumentExtension(fileName: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext in DOCUMENT_EXTENSIONS
    }

    /**
     * Clean relative date headers: "Today", "Yesterday", "Thu, Dec 24", or "Mon, Dec 21, 2025".
     */
    fun formatDateHeader(
        timestampMillis: Long,
        nowMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        if (timestampMillis <= 0L) return "Unknown date"
        val date = Instant.ofEpochMilli(timestampMillis).atZone(zone).toLocalDate()
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        return when (date) {
            today -> "Today"
            today.minusDays(1) -> "Yesterday"
            else -> if (date.year == today.year) date.format(SHORT_DATE) else date.format(SHORT_DATE_YEAR)
        }
    }

    /**
     * Clean subtitle timestamp: "3 hours ago", "4 days ago", "Dec 21", or "Dec 21, 2025".
     */
    fun formatSmartTimestamp(
        timestampMillis: Long,
        nowMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        if (timestampMillis <= 0L) return ""
        val diffMs = (nowMillis - timestampMillis).coerceAtLeast(0L)
        val minutes = diffMs / 60_000L
        val hours = diffMs / 3_600_000L
        val days = diffMs / 86_400_000L
        return when {
            minutes < 2L -> "Just now"
            minutes < 60L -> "$minutes min ago"
            hours < 24L -> if (hours == 1L) "1 hour ago" else "$hours hours ago"
            days == 1L -> "Yesterday"
            days < 7L -> "$days days ago"
            else -> {
                val date = Instant.ofEpochMilli(timestampMillis).atZone(zone).toLocalDate()
                val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
                if (date.year == today.year) date.format(MONTH_DAY) else date.format(MONTH_DAY_YEAR)
            }
        }
    }

    fun formatDurationMs(durationMs: Long?): String {
        val ms = (durationMs ?: 0L).coerceAtLeast(0L)
        val totalSec = ms / 1000L
        val hrs = totalSec / 3600L
        val mins = (totalSec % 3600L) / 60L
        val secs = totalSec % 60L
        return if (hrs > 0L) {
            "%d:%02d:%02d".format(hrs, mins, secs)
        } else {
            "%d:%02d".format(mins, secs)
        }
    }

    fun cleanTrackTitle(fileName: String): String {
        val stripped = fileName.substringBeforeLast('.')
        return stripped.ifBlank { fileName }.replace('_', ' ').trim()
    }

    fun epochMillisFor(dateAddedSeconds: Long, dateModifiedSeconds: Long, createdAtMillis: Long): Long {
        return when {
            dateModifiedSeconds > 0L -> dateModifiedSeconds * 1000L
            dateAddedSeconds > 0L -> dateAddedSeconds * 1000L
            else -> createdAtMillis
        }
    }

    fun isVoiceNotePath(bucketName: String?, relativePath: String?, fileName: String): Boolean {
        val hay = "${bucketName.orEmpty()} ${relativePath.orEmpty()} $fileName".lowercase(Locale.ROOT)
        return hay.contains("voice") || hay.contains("recording") || hay.contains("ptt-") ||
            hay.contains("call_") || hay.contains("whatsapp audio") || fileName.endsWith(".opus", true)
    }

    fun groupKeyForDate(
        timestampMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): LocalDate {
        return if (timestampMillis <= 0L) LocalDate.of(1970, 1, 1)
        else Instant.ofEpochMilli(timestampMillis).atZone(zone).toLocalDate()
    }
}
