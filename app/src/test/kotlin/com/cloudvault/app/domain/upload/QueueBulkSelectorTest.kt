package com.cloudvault.app.domain.upload

import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.domain.model.FileStatus
import com.cloudvault.app.domain.model.MediaCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class QueueBulkSelectorTest {

    private val zone = ZoneId.of("UTC")
    private val now = ZonedDateTime.of(2026, 12, 26, 12, 0, 0, 0, zone).toInstant().toEpochMilli()

    private fun rec(
        id: Long,
        name: String,
        category: MediaCategory,
        size: Long,
        daysAgo: Long,
        folder: String = "Camera",
        status: FileStatus = FileStatus.LOCAL_ONLY,
    ): FileRecordEntity {
        val tsSec = (now - daysAgo * 86_400_000L) / 1000L
        return FileRecordEntity(
            id = id,
            contentUri = "content://media/$id",
            fileName = name,
            mimeType = "application/octet-stream",
            category = category,
            bucketName = folder,
            relativePath = "$folder/",
            sizeBytes = size,
            sha256 = "sha-$id",
            dateAddedSeconds = tsSec,
            dateModifiedSeconds = tsSec,
            status = status,
        )
    }

    @Test
    fun sectionClassificationAndBreakdown_countsEverySectionAccurately() {
        val items = listOf(
            rec(1, "a.jpg", MediaCategory.IMAGE, 100, 1, status = FileStatus.LOCAL_ONLY),
            rec(2, "b.mp4", MediaCategory.VIDEO, 500, 2, status = FileStatus.PENDING),
            rec(3, "c.mp3", MediaCategory.AUDIO, 200, 3, status = FileStatus.UPLOADED),
            rec(4, "d.pdf", MediaCategory.DOCUMENT, 300, 4, folder = "Download"),
            rec(5, "e.pptx", MediaCategory.DOCUMENT, 400, 5, folder = "Documents"),
            rec(6, "f.zip", MediaCategory.DOCUMENT, 600, 6, folder = "Download"),
        )
        val stats = QueueBulkSelector.computeSectionStats(items).associateBy { it.section }
        assertEquals(100L, stats[BulkSection.PHOTOS]?.totalBytes)
        assertEquals(1, stats[BulkSection.PHOTOS]?.localOnlyCount)
        assertEquals(500L, stats[BulkSection.VIDEOS]?.totalBytes)
        assertEquals(1, stats[BulkSection.VIDEOS]?.queuedCount)
        assertEquals(200L, stats[BulkSection.MUSIC]?.totalBytes)
        assertEquals(1, stats[BulkSection.MUSIC]?.uploadedCount)
        assertEquals(300L, stats[BulkSection.PDF]?.totalBytes)
        assertEquals(400L, stats[BulkSection.PPT]?.totalBytes)
        assertEquals(600L, stats[BulkSection.DOCS_OTHER]?.totalBytes)
    }

    @Test
    fun filterRecords_filtersBySectionDateFolderAndExcludesUploaded() {
        val items = listOf(
            rec(1, "recent.jpg", MediaCategory.IMAGE, 100, 2, folder = "Camera"),
            rec(2, "old.jpg", MediaCategory.IMAGE, 100, 120, folder = "Camera"),
            rec(3, "uploaded.jpg", MediaCategory.IMAGE, 100, 2, folder = "Camera", status = FileStatus.UPLOADED),
            rec(4, "wa.mp4", MediaCategory.VIDEO, 500, 3, folder = "WhatsApp"),
        )

        val last7Photos = QueueBulkSelector.filterRecords(
            records = items,
            selectedSections = setOf(BulkSection.PHOTOS),
            dateFilter = DateRangeFilter.LAST_7_DAYS,
            excludeUploaded = true,
            nowMillis = now,
            zoneId = zone,
        )
        assertEquals(listOf(1L), last7Photos.map { it.id })

        val older = QueueBulkSelector.filterRecords(
            records = items,
            selectedSections = BulkSection.entries.toSet(),
            dateFilter = DateRangeFilter.OLDER_THAN_90_DAYS,
            excludeUploaded = true,
            nowMillis = now,
            zoneId = zone,
        )
        assertEquals(listOf(2L), older.map { it.id })

        val waVideos = QueueBulkSelector.filterRecords(
            records = items,
            selectedSections = setOf(BulkSection.VIDEOS),
            dateFilter = DateRangeFilter.ALL_TIME,
            selectedFolder = "WhatsApp",
            nowMillis = now,
            zoneId = zone,
        )
        assertEquals(listOf(4L), waVideos.map { it.id })
    }

    @Test
    fun filterRecords_monthFilterAndEmptySectionSelection() {
        val items = listOf(
            rec(1, "dec.pdf", MediaCategory.DOCUMENT, 300, 5, folder = "Download"),
            rec(2, "oct.pdf", MediaCategory.DOCUMENT, 300, 70, folder = "Download"),
        )
        val months = QueueBulkSelector.availableMonths(items, zone)
        assertEquals(2, months.size)
        assertEquals("2026-12", months[0].key)

        val onlyDec = QueueBulkSelector.filterRecords(
            records = items,
            selectedSections = setOf(BulkSection.PDF),
            dateFilter = DateRangeFilter.ALL_TIME,
            selectedMonthKey = "2026-12",
            nowMillis = now,
            zoneId = zone,
        )
        assertEquals(listOf(1L), onlyDec.map { it.id })

        val empty = QueueBulkSelector.filterRecords(
            records = items,
            selectedSections = emptySet(),
            dateFilter = DateRangeFilter.ALL_TIME,
            nowMillis = now,
            zoneId = zone,
        )
        assertTrue(empty.isEmpty())
    }
}
