package com.cloudvault.app.domain.gallery

import com.cloudvault.app.data.local.dao.AlbumBucketRow
import com.cloudvault.app.data.media.MediaFileFetcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PerformanceAndAlbumsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun buildAlbumGrid_handles16kItems_collapsesSmallFoldersAndAddsCloudOnly() {
        val rows = listOf(
            AlbumBucketRow("Camera", itemCount = 7_500, totalBytes = 9_000_000_000L, latestAddedSeconds = 2_000L, cloudOnlyCount = 0, coverId = 101L),
            AlbumBucketRow("Screenshots", itemCount = 1_800, totalBytes = 600_000_000L, latestAddedSeconds = 2_500L, cloudOnlyCount = 0, coverId = 202L),
            AlbumBucketRow("WhatsApp Images", itemCount = 4_200, totalBytes = 2_100_000_000L, latestAddedSeconds = 1_900L, cloudOnlyCount = 0, coverId = 303L),
            AlbumBucketRow("Telegram", itemCount = 1_100, totalBytes = 1_400_000_000L, latestAddedSeconds = 1_700L, cloudOnlyCount = 0, coverId = 404L),
            AlbumBucketRow("Snapchat", itemCount = 650, totalBytes = 400_000_000L, latestAddedSeconds = 1_600L, cloudOnlyCount = 0, coverId = 505L),
            AlbumBucketRow("Download", itemCount = 500, totalBytes = 1_200_000_000L, latestAddedSeconds = 1_800L, cloudOnlyCount = 0, coverId = 606L),
            AlbumBucketRow("Downloads", itemCount = 240, totalBytes = 800_000_000L, latestAddedSeconds = 1_850L, cloudOnlyCount = 0, coverId = 607L),
            AlbumBucketRow("RandomAppA", itemCount = 3, totalBytes = 1_000L, latestAddedSeconds = 1_000L, cloudOnlyCount = 0, coverId = 701L),
            AlbumBucketRow("RandomAppB", itemCount = 4, totalBytes = 2_000L, latestAddedSeconds = 1_100L, cloudOnlyCount = 0, coverId = 702L),
            AlbumBucketRow("RandomAppC", itemCount = 3, totalBytes = 3_000L, latestAddedSeconds = 1_200L, cloudOnlyCount = 0, coverId = 703L),
        )
        assertEquals(16_000, rows.sumOf { it.itemCount })

        val startNs = System.nanoTime()
        val (albums, misc) = AlbumGrouping.buildAlbumGrid(
            rows = rows,
            cloudOnlyCount = 12,
            cloudOnlyCoverId = 999L,
            sortMode = AlbumSortMode.MOST_ITEMS,
        )
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L

        assertTrue("Expected instant grouping, took ${elapsedMs}ms", elapsedMs < 200L)
        assertEquals(3, misc.size)
        // Download + Downloads merged cleanly
        val downloads = albums.firstOrNull { it.title == "Downloads" }
        assertNotNull(downloads)
        assertEquals(740, downloads!!.itemCount)
        // Key folders surfaced at top
        assertTrue(albums.first().title == "Camera" || albums.first().title == "Screenshots")
        // Cloud Only & Other albums present
        val cloudOnly = albums.firstOrNull { it.isCloudOnly }
        assertNotNull(cloudOnly)
        assertEquals(12, cloudOnly!!.itemCount)
        val other = albums.firstOrNull { it.isOtherCollage }
        assertNotNull(other)
        assertEquals(10, other!!.itemCount)
        assertEquals(3, other.folderCount)
        assertEquals(3, other.coverIds.size)
    }

    @Test
    fun buildPagedQuery_generatesIndexedLimitOffsetAndScreenshotFilters() {
        val nowSec = 10_000_000L
        val qPdf = AlbumGrouping.buildPagedQuery(
            filter = FileCategoryFilter.PDF,
            sortMode = FileSortMode.SIZE_DESC,
            searchQuery = "notes",
            limit = 50,
            offset = 100,
        )
        assertTrue(qPdf.sql.contains("LOWER(fileName) LIKE '%.pdf'"))
        assertTrue(qPdf.sql.contains("ORDER BY sizeBytes DESC, id DESC"))
        assertTrue(qPdf.sql.endsWith("LIMIT ? OFFSET ?"))

        val qOld = AlbumGrouping.buildPagedQuery(
            rawBucketNames = listOf("Screenshots"),
            screenshotSubFilter = ScreenshotSubFilter.OLD,
            nowSeconds = nowSec,
            limit = 50,
            offset = 0,
        )
        assertTrue(qOld.sql.contains("COALESCE(NULLIF(TRIM(bucketName), ''), 'Other') IN (?)"))
        assertTrue(qOld.sql.contains("dateAddedSeconds < ?"))

        val qLarge = AlbumGrouping.buildPagedQuery(
            rawBucketNames = listOf("Screenshots"),
            screenshotSubFilter = ScreenshotSubFilter.LARGE,
            mediaOnly = true,
        )
        assertTrue(qLarge.sql.contains("sizeBytes > ?"))
        assertTrue(qLarge.sql.contains("category IN ('IMAGE', 'VIDEO')"))
        assertTrue(!qLarge.sql.contains("category = 'DOCUMENT'"))

        val qAlbumCount = AlbumGrouping.buildCountQuery(
            rawBucketNames = listOf("Camera"),
            mediaOnly = true,
        )
        assertTrue(qAlbumCount.sql.contains("category IN ('IMAGE', 'VIDEO')"))
        assertTrue(!qAlbumCount.sql.contains("category = 'DOCUMENT'"))
    }

    @Test
    fun enforceCacheLruLimit_evictsOldestAndKeepsActiveFile() {
        val cacheDir = tempFolder.newFolder("lru_test")
        val f1 = File(cacheDir, "oldest.mp3").apply { writeBytes(ByteArray(400)); setLastModified(1_000L) }
        val f2 = File(cacheDir, "middle.mp3").apply { writeBytes(ByteArray(400)); setLastModified(2_000L) }
        val f3 = File(cacheDir, "newest.mp3").apply { writeBytes(ByteArray(400)); setLastModified(3_000L) }

        MediaFileFetcher.enforceCacheLruLimit(cacheDir, maxBytes = 850L, keepFile = f3)

        assertTrue("Oldest file should be evicted", !f1.exists())
        assertTrue("Middle file should stay", f2.exists())
        assertTrue("Newest active file should stay", f3.exists())
    }
}
