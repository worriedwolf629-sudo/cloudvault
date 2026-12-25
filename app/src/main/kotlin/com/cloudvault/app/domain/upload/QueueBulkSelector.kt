package com.cloudvault.app.domain.upload

import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.domain.model.FileStatus
import com.cloudvault.app.domain.model.MediaCategory
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

enum class BulkSection(val label: String) {
    PHOTOS("Photos"),
    VIDEOS("Videos"),
    MUSIC("Music"),
    PDF("PDF"),
    PPT("PPT"),
    DOCS_OTHER("Docs & Other"),
}

enum class DateRangeFilter(val label: String) {
    ALL_TIME("All Time"),
    TODAY("Today"),
    LAST_7_DAYS("7 Days"),
    LAST_30_DAYS("30 Days"),
    LAST_90_DAYS("90 Days"),
    OLDER_THAN_90_DAYS("Older 90d+"),
}

data class SectionBreakdown(
    val section: BulkSection,
    val totalCount: Int,
    val totalBytes: Long,
    val localOnlyCount: Int,
    val queuedCount: Int,
    val uploadedCount: Int,
)

data class MonthOption(
    val key: String, // "2026-12"
    val label: String, // "Dec 2026"
    val count: Int,
    val totalBytes: Long,
)

data class FolderOption(
    val name: String,
    val count: Int,
    val totalBytes: Long,
)

/**
 * Pure JVM-testable helper for categorizing phone files by section (Photos/Videos/Music/PDF/PPT/Docs),
 * date range / month, and folder so users can bulk-select what to queue to Telegram or Google Drive.
 */
object QueueBulkSelector {

    private val PPT_EXTS = setOf("ppt", "pptx", "odp")
    private val MONTH_FORMAT = DateTimeFormatter.ofPattern("MMM yyyy")

    fun sectionOf(record: FileRecordEntity): BulkSection = when (record.category) {
        MediaCategory.IMAGE -> BulkSection.PHOTOS
        MediaCategory.VIDEO -> BulkSection.VIDEOS
        MediaCategory.AUDIO -> BulkSection.MUSIC
        MediaCategory.DOCUMENT -> {
            val ext = record.fileName.substringAfterLast('.', "").lowercase()
            when {
                ext == "pdf" -> BulkSection.PDF
                ext in PPT_EXTS -> BulkSection.PPT
                else -> BulkSection.DOCS_OTHER
            }
        }
    }

    fun effectiveTimestampMs(record: FileRecordEntity): Long {
        return record.exifTakenAt?.takeIf { it > 0L }
            ?: (record.dateAddedSeconds.takeIf { it > 0L }?.times(1000L) ?: record.createdAtMillis)
    }

    fun folderLabelOf(record: FileRecordEntity): String {
        val raw = record.bucketName?.trim()?.takeIf { it.isNotEmpty() }
            ?: record.relativePath?.trim()?.trim('/')?.substringAfterLast('/')?.takeIf { it.isNotEmpty() }
        return raw ?: "Device"
    }

    fun computeSectionStats(records: List<FileRecordEntity>): List<SectionBreakdown> {
        val grouped = records.groupBy(::sectionOf)
        return BulkSection.entries.map { section ->
            val items = grouped[section].orEmpty()
            SectionBreakdown(
                section = section,
                totalCount = items.size,
                totalBytes = items.sumOf { it.sizeBytes },
                localOnlyCount = items.count { it.status == FileStatus.LOCAL_ONLY },
                queuedCount = items.count { it.status == FileStatus.PENDING || it.status == FileStatus.UPLOADING || it.status == FileStatus.FAILED },
                uploadedCount = items.count { it.status == FileStatus.UPLOADED },
            )
        }
    }

    fun availableMonths(
        records: List<FileRecordEntity>,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<MonthOption> {
        return records
            .groupBy { YearMonth.from(Instant.ofEpochMilli(effectiveTimestampMs(it)).atZone(zoneId)) }
            .entries
            .sortedByDescending { it.key }
            .map { (ym, list) ->
                MonthOption(
                    key = ym.toString(),
                    label = ym.format(MONTH_FORMAT),
                    count = list.size,
                    totalBytes = list.sumOf { it.sizeBytes },
                )
            }
    }

    fun topFolders(
        records: List<FileRecordEntity>,
        limit: Int = 8,
    ): List<FolderOption> {
        return records
            .groupBy(::folderLabelOf)
            .entries
            .map { (name, list) ->
                FolderOption(
                    name = name,
                    count = list.size,
                    totalBytes = list.sumOf { it.sizeBytes },
                )
            }
            .sortedByDescending { it.totalBytes }
            .take(limit)
    }

    fun filterRecords(
        records: List<FileRecordEntity>,
        selectedSections: Set<BulkSection>,
        dateFilter: DateRangeFilter,
        selectedMonthKey: String? = null,
        selectedFolder: String? = null,
        excludeUploaded: Boolean = true,
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<FileRecordEntity> {
        if (selectedSections.isEmpty()) return emptyList()
        val nowZoned = Instant.ofEpochMilli(nowMillis).atZone(zoneId)
        val startOfTodayMs = nowZoned.toLocalDate().atStartOfDay(zoneId).toInstant().toEpochMilli()
        val dayMs = 86_400_000L

        return records.filter { record ->
            if (excludeUploaded && record.status == FileStatus.UPLOADED) return@filter false
            if (sectionOf(record) !in selectedSections) return@filter false
            if (!selectedFolder.isNullOrBlank() && folderLabelOf(record) != selectedFolder) return@filter false

            val ts = effectiveTimestampMs(record)
            if (!selectedMonthKey.isNullOrBlank()) {
                val ym = YearMonth.from(Instant.ofEpochMilli(ts).atZone(zoneId)).toString()
                if (ym != selectedMonthKey) return@filter false
            } else {
                val matchesDate = when (dateFilter) {
                    DateRangeFilter.ALL_TIME -> true
                    DateRangeFilter.TODAY -> ts >= startOfTodayMs
                    DateRangeFilter.LAST_7_DAYS -> ts >= (nowMillis - 7L * dayMs)
                    DateRangeFilter.LAST_30_DAYS -> ts >= (nowMillis - 30L * dayMs)
                    DateRangeFilter.LAST_90_DAYS -> ts >= (nowMillis - 90L * dayMs)
                    DateRangeFilter.OLDER_THAN_90_DAYS -> ts < (nowMillis - 90L * dayMs)
                }
                if (!matchesDate) return@filter false
            }
            true
        }
    }
}
