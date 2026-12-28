package com.cloudvault.app.domain.gallery

import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery
import com.cloudvault.app.data.local.dao.AlbumBucketRow

enum class FileCategoryFilter(val label: String) {
    ALL("All"),
    PDF("PDF"),
    PPT("PPT"),
    DOCX("DOCX"),
    XLSX("XLSX"),
    ZIP("ZIP"),
    TXT("TXT"),
    OTHER("Other"),
}

enum class FileSortMode(val label: String, val sqlOrderBy: String) {
    DATE_DESC("Newest", "dateAddedSeconds DESC, id DESC"),
    DATE_ASC("Oldest", "dateAddedSeconds ASC, id ASC"),
    SIZE_DESC("Largest", "sizeBytes DESC, id DESC"),
    NAME_ASC("Name A–Z", "LOWER(fileName) ASC, id DESC"),
    SYNC_STATUS("Sync Status", "CASE status WHEN 'UPLOADED' THEN 0 WHEN 'UPLOADING' THEN 1 WHEN 'PENDING' THEN 2 WHEN 'FAILED' THEN 3 ELSE 4 END ASC, dateAddedSeconds DESC"),
}

enum class AlbumSortMode(val label: String) {
    MOST_ITEMS("Most items"),
    NEWEST("Newest"),
    NAME_ASC("Name A–Z"),
}

enum class ScreenshotSubFilter(val label: String) {
    ALL("All"),
    BY_MONTH("By Month"),
    LARGE("Large (>2 MB)"),
    OLD("Old (>30 days)"),
}

enum class IntelligentClassificationMode(val label: String, val description: String) {
    OFF("Off (Battery Saver)", "Never runs tagging on your phone — zero battery drain."),
    CHARGING_IDLE("Charging & Idle Only", "Processes cached small thumbnails only while plugged in and idle."),
    SERVER_OFFLOADED("Server-Offloaded", "Defers tagging to your laptop/server companion once synced."),
}

data class AlbumCardModel(
    val key: String,
    val title: String,
    val itemCount: Int,
    val totalBytes: Long,
    val latestAddedSeconds: Long,
    val coverIds: List<Long>,
    val isOtherCollage: Boolean = false,
    val isCloudOnly: Boolean = false,
    val isScreenshots: Boolean = false,
    val rawBucketNames: List<String> = emptyList(),
    val folderCount: Int = 1,
)

object AlbumGrouping {
    const val KEY_CLOUD_ONLY = "__CLOUD_ONLY__"
    const val KEY_OTHER = "__OTHER_ALBUMS__"
    const val KEY_SCREENSHOTS = "Screenshots"

    private val KEY_ALBUM_LABELS = listOf(
        "camera" to "Camera",
        "screenshots" to "Screenshots",
        "whatsapp images" to "WhatsApp Images",
        "whatsapp video" to "WhatsApp Video",
        "whatsapp" to "WhatsApp",
        "telegram" to "Telegram",
        "snapchat" to "Snapchat",
        "pictures" to "Pictures",
        "download" to "Downloads",
        "downloads" to "Downloads",
    )

    private fun canonicalPriority(bucketName: String): Pair<Int, String>? {
        val lower = bucketName.trim().lowercase()
        KEY_ALBUM_LABELS.forEachIndexed { idx, (needle, label) ->
            if (lower == needle || (needle == "whatsapp" && lower.contains("whatsapp") && !lower.contains("images"))) {
                return idx to label
            }
            if (needle == "telegram" && lower.contains("telegram")) return idx to label
            if (needle == "snapchat" && lower.contains("snapchat")) return idx to label
        }
        return null
    }

    /**
     * Zero-ML album grouping: surfaces key gallery folders cleanly, adds Restored / Cloud Only,
     * and collapses small misc folders into a single 2x2 "Other albums" collage card.
     */
    fun buildAlbumGrid(
        rows: List<AlbumBucketRow>,
        cloudOnlyCount: Int,
        cloudOnlyCoverId: Long?,
        sortMode: AlbumSortMode = AlbumSortMode.MOST_ITEMS,
        otherThresholdCount: Int = 8,
    ): Pair<List<AlbumCardModel>, List<AlbumBucketRow>> {
        val primary = mutableListOf<AlbumCardModel>()
        val miscBuckets = mutableListOf<AlbumBucketRow>()

        // Merge rows that share the same normalized label (e.g., "Download" and "Downloads")
        val mergedByKey = LinkedHashMap<String, MutableList<AlbumBucketRow>>()
        for (row in rows) {
            val matched = canonicalPriority(row.albumName)
            val key = matched?.second ?: row.albumName
            mergedByKey.getOrPut(key) { mutableListOf() }.add(row)
        }

        for ((label, group) in mergedByKey) {
            val totalCount = group.sumOf { it.itemCount }
            val totalBytes = group.sumOf { it.totalBytes }
            val latest = group.maxOfOrNull { it.latestAddedSeconds } ?: 0L
            val covers = group.mapNotNull { it.coverId.takeIf { id -> id > 0L } }.distinct().take(4)
            val rawNames = group.map { it.albumName }
            val isKey = KEY_ALBUM_LABELS.any { it.second == label }

            if (isKey || totalCount >= otherThresholdCount) {
                primary += AlbumCardModel(
                    key = label,
                    title = label,
                    itemCount = totalCount,
                    totalBytes = totalBytes,
                    latestAddedSeconds = latest,
                    coverIds = covers,
                    isScreenshots = label.equals(KEY_SCREENSHOTS, ignoreCase = true),
                    rawBucketNames = rawNames,
                )
            } else {
                miscBuckets += group
            }
        }

        val sortedPrimary = when (sortMode) {
            AlbumSortMode.MOST_ITEMS -> primary.sortedWith(
                compareByDescending<AlbumCardModel> { it.isScreenshots || it.title == "Camera" }
                    .thenByDescending { it.itemCount },
            )
            AlbumSortMode.NEWEST -> primary.sortedByDescending { it.latestAddedSeconds }
            AlbumSortMode.NAME_ASC -> primary.sortedBy { it.title.lowercase() }
        }.toMutableList()

        if (cloudOnlyCount > 0) {
            sortedPrimary += AlbumCardModel(
                key = KEY_CLOUD_ONLY,
                title = "Restored / Cloud Only",
                itemCount = cloudOnlyCount,
                totalBytes = 0L,
                latestAddedSeconds = Long.MAX_VALUE,
                coverIds = listOfNotNull(cloudOnlyCoverId),
                isCloudOnly = true,
            )
        }

        if (miscBuckets.isNotEmpty()) {
            val miscCount = miscBuckets.sumOf { it.itemCount }
            val miscBytes = miscBuckets.sumOf { it.totalBytes }
            val miscLatest = miscBuckets.maxOfOrNull { it.latestAddedSeconds } ?: 0L
            val miscCovers = miscBuckets.sortedByDescending { it.itemCount }
                .mapNotNull { it.coverId.takeIf { id -> id > 0L } }
                .distinct()
                .take(4)
            sortedPrimary += AlbumCardModel(
                key = KEY_OTHER,
                title = "Other albums",
                itemCount = miscCount,
                totalBytes = miscBytes,
                latestAddedSeconds = miscLatest,
                coverIds = miscCovers,
                isOtherCollage = true,
                rawBucketNames = miscBuckets.map { it.albumName },
                folderCount = miscBuckets.size,
            )
        }

        return sortedPrimary to miscBuckets
    }

    /**
     * Parameterized SQLite query builder for instant indexed pagination (LIMIT 50) + search + sorting.
     */
    fun buildPagedQuery(
        filter: FileCategoryFilter = FileCategoryFilter.ALL,
        sortMode: FileSortMode = FileSortMode.DATE_DESC,
        searchQuery: String = "",
        rawBucketNames: List<String>? = null,
        cloudOnlyOnly: Boolean = false,
        screenshotSubFilter: ScreenshotSubFilter = ScreenshotSubFilter.ALL,
        mediaOnly: Boolean = false,
        nowSeconds: Long = System.currentTimeMillis() / 1000L,
        limit: Int = 50,
        offset: Int = 0,
    ): SupportSQLiteQuery {
        val (whereClause, args) = buildWhereClause(
            filter = filter,
            searchQuery = searchQuery,
            rawBucketNames = rawBucketNames,
            cloudOnlyOnly = cloudOnlyOnly,
            screenshotSubFilter = screenshotSubFilter,
            mediaOnly = mediaOnly,
            nowSeconds = nowSeconds,
        )
        val sql = buildString {
            append("SELECT * FROM file_records")
            if (whereClause.isNotEmpty()) {
                append(" WHERE ")
                append(whereClause)
            }
            append(" ORDER BY ")
            append(sortMode.sqlOrderBy)
            append(" LIMIT ? OFFSET ?")
        }
        val finalArgs = ArrayList<Any>(args.size + 2).apply {
            addAll(args)
            add(limit.coerceIn(1, 200))
            add(offset.coerceAtLeast(0))
        }
        return SimpleSQLiteQuery(sql, finalArgs.toTypedArray())
    }

    fun buildCountQuery(
        filter: FileCategoryFilter = FileCategoryFilter.ALL,
        searchQuery: String = "",
        rawBucketNames: List<String>? = null,
        cloudOnlyOnly: Boolean = false,
        screenshotSubFilter: ScreenshotSubFilter = ScreenshotSubFilter.ALL,
        mediaOnly: Boolean = false,
        nowSeconds: Long = System.currentTimeMillis() / 1000L,
    ): SupportSQLiteQuery {
        val (whereClause, args) = buildWhereClause(
            filter = filter,
            searchQuery = searchQuery,
            rawBucketNames = rawBucketNames,
            cloudOnlyOnly = cloudOnlyOnly,
            screenshotSubFilter = screenshotSubFilter,
            mediaOnly = mediaOnly,
            nowSeconds = nowSeconds,
        )
        val sql = if (whereClause.isNotEmpty()) {
            "SELECT COUNT(*) FROM file_records WHERE $whereClause"
        } else {
            "SELECT COUNT(*) FROM file_records"
        }
        return SimpleSQLiteQuery(sql, args.toTypedArray())
    }

    internal fun buildWhereClause(
        filter: FileCategoryFilter,
        searchQuery: String,
        rawBucketNames: List<String>?,
        cloudOnlyOnly: Boolean,
        screenshotSubFilter: ScreenshotSubFilter,
        mediaOnly: Boolean,
        nowSeconds: Long,
    ): Pair<String, List<Any>> {
        val clauses = mutableListOf<String>()
        val args = mutableListOf<Any>()

        if (mediaOnly) {
            // Albums strictly contain photos and videos only (never documents, music, or other files).
            clauses += "category IN ('IMAGE', 'VIDEO')"
        } else {
            when (filter) {
                FileCategoryFilter.ALL -> {
                    // Default Files view strictly shows documents/archives (no stray gallery JPG/WEBP clutter)
                    clauses += "category = 'DOCUMENT'"
                }
                FileCategoryFilter.PDF -> clauses += "LOWER(fileName) LIKE '%.pdf'"
                FileCategoryFilter.PPT -> clauses += "(LOWER(fileName) LIKE '%.ppt' OR LOWER(fileName) LIKE '%.pptx' OR LOWER(fileName) LIKE '%.odp')"
                FileCategoryFilter.DOCX -> clauses += "(LOWER(fileName) LIKE '%.doc' OR LOWER(fileName) LIKE '%.docx' OR LOWER(fileName) LIKE '%.odt')"
                FileCategoryFilter.XLSX -> clauses += "(LOWER(fileName) LIKE '%.xls' OR LOWER(fileName) LIKE '%.xlsx' OR LOWER(fileName) LIKE '%.csv' OR LOWER(fileName) LIKE '%.ods')"
                FileCategoryFilter.ZIP -> clauses += "(LOWER(fileName) LIKE '%.zip' OR LOWER(fileName) LIKE '%.rar' OR LOWER(fileName) LIKE '%.7z' OR LOWER(fileName) LIKE '%.tar' OR LOWER(fileName) LIKE '%.gz')"
                FileCategoryFilter.TXT -> clauses += "(LOWER(fileName) LIKE '%.txt' OR LOWER(fileName) LIKE '%.md' OR LOWER(fileName) LIKE '%.json' OR LOWER(fileName) LIKE '%.xml')"
                FileCategoryFilter.OTHER -> clauses += """
                    category = 'DOCUMENT'
                    AND LOWER(fileName) NOT LIKE '%.pdf'
                    AND LOWER(fileName) NOT LIKE '%.ppt' AND LOWER(fileName) NOT LIKE '%.pptx' AND LOWER(fileName) NOT LIKE '%.odp'
                    AND LOWER(fileName) NOT LIKE '%.doc' AND LOWER(fileName) NOT LIKE '%.docx' AND LOWER(fileName) NOT LIKE '%.odt'
                    AND LOWER(fileName) NOT LIKE '%.xls' AND LOWER(fileName) NOT LIKE '%.xlsx' AND LOWER(fileName) NOT LIKE '%.csv' AND LOWER(fileName) NOT LIKE '%.ods'
                    AND LOWER(fileName) NOT LIKE '%.zip' AND LOWER(fileName) NOT LIKE '%.rar' AND LOWER(fileName) NOT LIKE '%.7z' AND LOWER(fileName) NOT LIKE '%.tar' AND LOWER(fileName) NOT LIKE '%.gz'
                    AND LOWER(fileName) NOT LIKE '%.txt' AND LOWER(fileName) NOT LIKE '%.md'
                """.trimIndent().replace('\n', ' ')
            }
        }

        if (cloudOnlyOnly) {
            clauses += "status = 'UPLOADED' AND localDeleted = 1"
        }

        if (!rawBucketNames.isNullOrEmpty()) {
            val placeholders = rawBucketNames.joinToString(",") { "?" }
            clauses += "COALESCE(NULLIF(TRIM(bucketName), ''), 'Other') IN ($placeholders)"
            args.addAll(rawBucketNames)
        }

        when (screenshotSubFilter) {
            ScreenshotSubFilter.ALL, ScreenshotSubFilter.BY_MONTH -> Unit
            ScreenshotSubFilter.LARGE -> {
                clauses += "sizeBytes > ?"
                args += 2L * 1024L * 1024L
            }
            ScreenshotSubFilter.OLD -> {
                clauses += "dateAddedSeconds > 0 AND dateAddedSeconds < ?"
                args += (nowSeconds - 30L * 24L * 60L * 60L).coerceAtLeast(0L)
            }
        }

        val cleanSearch = searchQuery.trim()
        if (cleanSearch.isNotEmpty()) {
            clauses += "(LOWER(fileName) LIKE ? OR LOWER(COALESCE(bucketName, '')) LIKE ?)"
            val pattern = "%${cleanSearch.lowercase()}%"
            args += pattern
            args += pattern
        }

        return clauses.joinToString(" AND ") to args
    }
}
