package com.cloudvault.app.data.media

import com.cloudvault.app.data.local.dao.BackendAccountDao
import com.cloudvault.app.data.local.dao.FileRecordDao
import com.cloudvault.app.data.local.dao.FolderRouteDao
import com.cloudvault.app.data.local.dao.SyncQueueDao
import com.cloudvault.app.data.local.entity.BackendAccountEntity
import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.data.local.entity.FolderRouteEntity
import com.cloudvault.app.data.local.entity.SyncQueueEntity
import com.cloudvault.app.domain.model.AccountStatus
import com.cloudvault.app.domain.model.BackendType
import com.cloudvault.app.domain.model.FileStatus
import com.cloudvault.app.domain.model.MediaCategory
import com.cloudvault.app.domain.router.FolderRouteResolver
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicLong

class MediaIndexerTest {

    @Test
    fun newFileIsInsertedOnce_andExactDuplicateIsSkipped() = runTest {
        val fileDao = InMemoryFileRecordDao()
        val routeDao = InMemoryFolderRouteDao()
        val accountDao = InMemoryBackendAccountDao(
            listOf(
                BackendAccountEntity(
                    id = 7L,
                    backendType = BackendType.TELEGRAM,
                    displayName = "Telegram",
                    accountIdentifier = "tg-1",
                    isEnabled = true,
                    isAuthenticated = true,
                ),
            ),
        )
        val indexer = MediaIndexer(fileDao, routeDao, accountDao, FolderRouteResolver())

        val payloadA = "same-photo-bytes".toByteArray()
        val payloadB = "different-doc-bytes".toByteArray()

        val firstItem = DiscoveredMediaItem(
            contentUri = "content://media/external/images/media/1",
            fileName = "IMG_WA_001.jpg",
            mimeType = "image/jpeg",
            category = MediaCategory.IMAGE,
            bucketName = "WhatsApp Images",
            relativePath = "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/",
            sizeBytes = payloadA.size.toLong(),
            dateAddedSeconds = 1000L,
            dateModifiedSeconds = 1000L,
        )
        val duplicateSameContent = DiscoveredMediaItem(
            contentUri = "content://media/external/images/media/2",
            fileName = "IMG_WA_001_copy.jpg",
            mimeType = "image/jpeg",
            category = MediaCategory.IMAGE,
            bucketName = "Downloads",
            relativePath = "Download/",
            sizeBytes = payloadA.size.toLong(),
            dateAddedSeconds = 1001L,
            dateModifiedSeconds = 1001L,
        )
        val uniqueDoc = DiscoveredMediaItem(
            contentUri = "content://media/external/file/3",
            fileName = "statement.pdf",
            mimeType = "application/pdf",
            category = MediaCategory.DOCUMENT,
            bucketName = "Documents",
            relativePath = "Documents/",
            sizeBytes = payloadB.size.toLong(),
            dateAddedSeconds = 1002L,
            dateModifiedSeconds = 1002L,
        )

        val streams = mapOf(
            firstItem.contentUri to payloadA,
            duplicateSameContent.contentUri to payloadA,
            uniqueDoc.contentUri to payloadB,
        )

        val summary1 = indexer.indexDiscoveredItems(
            items = listOf(firstItem, duplicateSameContent, uniqueDoc),
            openStream = { item -> streams[item.contentUri]?.let { ByteArrayInputStream(it) } },
            autoQueueNewFiles = false,
        )

        assertEquals(3, summary1.scannedCount)
        assertEquals(2, summary1.insertedCount)
        assertEquals(1, summary1.duplicateSkippedCount)

        val stored = fileDao.snapshot()
        assertEquals(2, stored.size)
        assertEquals(FileStatus.PENDING, stored[0].status)
        assertEquals(FileStatus.PENDING, stored[1].status)
        assertEquals(7L, stored[0].targetAccountId) // WhatsApp routed to Telegram account 7

        // Re-scanning the exact same items inserts 0 new records
        val summary2 = indexer.indexDiscoveredItems(
            items = listOf(firstItem, duplicateSameContent, uniqueDoc),
            openStream = { item -> streams[item.contentUri]?.let { ByteArrayInputStream(it) } },
        )
        assertEquals(0, summary2.insertedCount)
        assertEquals(3, summary2.duplicateSkippedCount)
        assertEquals(2, fileDao.snapshot().size)
    }

    @Test
    fun autoQueueEnabled_insertsAsPending() = runTest {
        val fileDao = InMemoryFileRecordDao()
        val routeDao = InMemoryFolderRouteDao()
        val accountDao = InMemoryBackendAccountDao(emptyList())
        val indexer = MediaIndexer(fileDao, routeDao, accountDao, FolderRouteResolver())
        val payload = "auto-queued-bytes".toByteArray()
        val item = DiscoveredMediaItem(
            contentUri = "content://media/external/video/media/9",
            fileName = "clip.mp4",
            mimeType = "video/mp4",
            category = MediaCategory.VIDEO,
            bucketName = "Camera",
            relativePath = "DCIM/Camera/",
            sizeBytes = payload.size.toLong(),
            dateAddedSeconds = 2000L,
            dateModifiedSeconds = 2000L,
        )
        indexer.indexDiscoveredItems(
            items = listOf(item),
            openStream = { ByteArrayInputStream(payload) },
            autoQueueNewFiles = true,
        )
        assertEquals(FileStatus.PENDING, fileDao.snapshot().single().status)
    }

    @Test
    fun defaultAutoQueue_queuesNewPhotoVideoAndUnlistedDownload_skipsDisabledFolder() = runTest {
        val fileDao = InMemoryFileRecordDao()
        val routeDao = InMemoryFolderRouteDao()
        val queueDao = InMemorySyncQueueDao()
        val accountDao = InMemoryBackendAccountDao(emptyList())
        val indexer = MediaIndexer(fileDao, routeDao, accountDao, FolderRouteResolver())

        routeDao.upsert(
            FolderRouteEntity(
                folderKey = "secretfolder",
                displayName = "Secret",
                preferredBackendType = null,
                isEnabled = false,
            ),
        )

        val photoBytes = "camera-photo-bytes".toByteArray()
        val videoBytes = "downloaded-video-bytes".toByteArray()
        val pdfBytes = "downloaded-pdf-bytes".toByteArray()
        val disabledBytes = "blocked-bytes".toByteArray()

        val cameraPhoto = DiscoveredMediaItem(
            contentUri = "content://media/external/images/media/101",
            fileName = "IMG_NEW.jpg",
            mimeType = "image/jpeg",
            category = MediaCategory.IMAGE,
            bucketName = "Camera",
            relativePath = "DCIM/Camera/",
            sizeBytes = photoBytes.size.toLong(),
            dateAddedSeconds = 3000L,
            dateModifiedSeconds = 3000L,
        )
        val moviesVideo = DiscoveredMediaItem(
            contentUri = "content://media/external/video/media/102",
            fileName = "reel_saved.mp4",
            mimeType = "video/mp4",
            category = MediaCategory.VIDEO,
            bucketName = "Movies",
            relativePath = "Movies/",
            sizeBytes = videoBytes.size.toLong(),
            dateAddedSeconds = 3001L,
            dateModifiedSeconds = 3001L,
        )
        val unlistedPdf = DiscoveredMediaItem(
            contentUri = "content://media/external/file/103",
            fileName = "notes.pdf",
            mimeType = "application/pdf",
            category = MediaCategory.DOCUMENT,
            bucketName = "iLovePDF",
            relativePath = "iLovePDF/",
            sizeBytes = pdfBytes.size.toLong(),
            dateAddedSeconds = 3002L,
            dateModifiedSeconds = 3002L,
        )
        val disabledItem = DiscoveredMediaItem(
            contentUri = "content://media/external/images/media/104",
            fileName = "private.jpg",
            mimeType = "image/jpeg",
            category = MediaCategory.IMAGE,
            bucketName = "SecretFolder",
            relativePath = "Pictures/SecretFolder/",
            sizeBytes = disabledBytes.size.toLong(),
            dateAddedSeconds = 3003L,
            dateModifiedSeconds = 3003L,
        )

        val streams = mapOf(
            cameraPhoto.contentUri to photoBytes,
            moviesVideo.contentUri to videoBytes,
            unlistedPdf.contentUri to pdfBytes,
            disabledItem.contentUri to disabledBytes,
        )

        val summary = indexer.indexDiscoveredItems(
            items = listOf(cameraPhoto, moviesVideo, unlistedPdf, disabledItem),
            openStream = { item -> streams[item.contentUri]?.let { ByteArrayInputStream(it) } },
            syncQueueDao = queueDao,
        )

        assertEquals(3, summary.insertedCount)
        assertEquals(0, summary.largeApprovalCount)
        assertEquals(1, summary.disabledFolderSkippedCount)
        val stored = fileDao.snapshot()
        assertEquals(3, stored.size)
        assertEquals(listOf(FileStatus.PENDING, FileStatus.PENDING, FileStatus.PENDING), stored.map { it.status })
        assertEquals(3, queueDao.snapshot().size)
    }

    @Test
    fun filesOverOneGb_areNotAutoQueued_andWaitForApproval() = runTest {
        val fileDao = InMemoryFileRecordDao()
        val routeDao = InMemoryFolderRouteDao()
        val queueDao = InMemorySyncQueueDao()
        val accountDao = InMemoryBackendAccountDao(emptyList())
        val indexer = MediaIndexer(fileDao, routeDao, accountDao, FolderRouteResolver())

        val payload = "tiny-standin-stream".toByteArray()
        val exactOneGb = DiscoveredMediaItem(
            contentUri = "content://media/external/video/media/201",
            fileName = "exact_1gb.mp4",
            mimeType = "video/mp4",
            category = MediaCategory.VIDEO,
            bucketName = "Camera",
            relativePath = "DCIM/Camera/",
            sizeBytes = MediaIndexer.LARGE_FILE_THRESHOLD_BYTES,
            dateAddedSeconds = 4000L,
            dateModifiedSeconds = 4000L,
        )
        val overOneGb = DiscoveredMediaItem(
            contentUri = "content://media/external/video/media/202",
            fileName = "movie_1_5gb.mp4",
            mimeType = "video/mp4",
            category = MediaCategory.VIDEO,
            bucketName = "Downloads",
            relativePath = "Download/",
            sizeBytes = MediaIndexer.LARGE_FILE_THRESHOLD_BYTES + 1L,
            dateAddedSeconds = 4001L,
            dateModifiedSeconds = 4001L,
        )

        val summary = indexer.indexDiscoveredItems(
            items = listOf(exactOneGb, overOneGb),
            openStream = { ByteArrayInputStream(payload + it.fileName.toByteArray()) },
            syncQueueDao = queueDao,
        )

        assertEquals(2, summary.insertedCount)
        assertEquals(1, summary.largeApprovalCount)
        val byName = fileDao.snapshot().associateBy { it.fileName }
        assertEquals(FileStatus.PENDING, byName["exact_1gb.mp4"]?.status)
        assertEquals(FileStatus.LOCAL_ONLY, byName["movie_1_5gb.mp4"]?.status)
        assertEquals(1, queueDao.snapshot().size)
        // Promotion helper must skip > 1 GB files!
        assertEquals(0, fileDao.getAllLocalOnlyIds().size)
        assertEquals(0, fileDao.promoteAllLocalOnlyToPending())
    }
}

private class InMemorySyncQueueDao : SyncQueueDao {
    private val seq = AtomicLong(1L)
    private val rows = MutableStateFlow<List<SyncQueueEntity>>(emptyList())

    fun snapshot(): List<SyncQueueEntity> = rows.value

    override fun observeAll(): Flow<List<SyncQueueEntity>> = rows
    override suspend fun getAll(): List<SyncQueueEntity> = rows.value
    override suspend fun getDueItems(nowMillis: Long): List<SyncQueueEntity> = rows.value.filter { it.nextRetryAt <= nowMillis }
    override suspend fun getByAssetId(assetId: Long): SyncQueueEntity? = rows.value.firstOrNull { it.assetId == assetId }
    override suspend fun upsert(entry: SyncQueueEntity): Long {
        val existing = rows.value.firstOrNull { it.assetId == entry.assetId }
        val saved = if (existing != null) entry.copy(id = existing.id) else entry.copy(id = seq.getAndIncrement())
        rows.value = rows.value.filterNot { it.assetId == entry.assetId } + saved
        return saved.id
    }
    override suspend fun upsertAll(entries: List<SyncQueueEntity>) {
        entries.forEach { upsert(it) }
    }
    override suspend fun insertIgnore(entry: SyncQueueEntity): Long {
        if (rows.value.any { it.assetId == entry.assetId }) return -1L
        val id = seq.getAndIncrement()
        rows.value = rows.value + entry.copy(id = id)
        return id
    }
    override suspend fun scheduleRetry(
        assetId: Long,
        retryCount: Int,
        nextRetryAt: Long,
        lastError: String?,
        targetProvider: String,
    ) {}
    override suspend fun resetRetryNow(assetId: Long) {}
    override suspend fun deleteByAssetId(assetId: Long) {
        rows.value = rows.value.filterNot { it.assetId == assetId }
    }
    override suspend fun deleteByAssetIds(assetIds: List<Long>) {
        rows.value = rows.value.filterNot { it.assetId in assetIds }
    }
    override suspend fun clearAll() {
        rows.value = emptyList()
    }
}

private class InMemoryFileRecordDao : FileRecordDao {
    private val seq = AtomicLong(1L)
    private val rows = MutableStateFlow<List<FileRecordEntity>>(emptyList())

    fun snapshot(): List<FileRecordEntity> = rows.value

    override fun observeAll(): Flow<List<FileRecordEntity>> = rows
    override suspend fun getAll(): List<FileRecordEntity> = rows.value
    override fun observeStatusAggregates() = rows.map { emptyList<com.cloudvault.app.data.local.dao.StatusAggregateRow>() }
    override fun observeAccountUploadedAggregates() = rows.map { emptyList<com.cloudvault.app.data.local.dao.AccountUploadedRow>() }
    override fun observeReclaimableFiles() = rows.map { emptyList<FileRecordEntity>() }
    override suspend fun getReclaimableFilesNow(): List<FileRecordEntity> = emptyList()
    override fun observeByStatuses(statuses: List<FileStatus>) = rows.map { it.filter { r -> r.status in statuses } }
    override suspend fun getPendingOrFailed() = rows.value.filter { it.status == FileStatus.PENDING || it.status == FileStatus.FAILED }
    override fun observeByCategories(categories: List<MediaCategory>) = rows.map { it.filter { r -> r.category in categories } }
    override suspend fun getById(id: Long) = rows.value.firstOrNull { it.id == id }
    override suspend fun findBySha256(sha256: String) = rows.value.firstOrNull { it.sha256 == sha256 }
    override suspend fun findByContentUri(contentUri: String) = rows.value.firstOrNull { it.contentUri == contentUri }
    override suspend fun insertIgnore(record: FileRecordEntity): Long {
        if (rows.value.any { it.contentUri == record.contentUri }) return -1L
        val id = seq.getAndIncrement()
        rows.value = rows.value + record.copy(id = id)
        return id
    }
    override suspend fun update(record: FileRecordEntity) {
        rows.value = rows.value.map { if (it.id == record.id) record else it }
    }
    override suspend fun updateProgress(id: Long, status: FileStatus, bytesUploaded: Long, updatedAt: Long) {}
    override suspend fun updateResumeState(id: Long, resumeStateJson: String?, updatedAt: Long) {}
    override suspend fun markUploaded(id: Long, accountId: Long, remoteId: String, remoteMetadata: String?, remoteSizeBytes: Long?, updatedAt: Long) {}
    override suspend fun markUploadedWithMeta(
        id: Long,
        accountId: Long,
        primaryProvider: String?,
        remoteId: String,
        remoteMetadata: String?,
        remoteSizeBytes: Long?,
        encryptionIv: String?,
        encryptionMetadata: String?,
        updatedAt: Long,
    ) {}
    override suspend fun updateThumbnailRemote(id: Long, remoteRef: String, accountId: Long, updatedAt: Long) {}
    override suspend fun markFailed(id: Long, error: String?, updatedAt: Long) {}
    override suspend fun resetToPending(id: Long, updatedAt: Long) {}
    override suspend fun enqueueForUpload(id: Long, accountId: Long?, primaryProvider: String?, updatedAt: Long) {}
    override suspend fun bulkEnqueueForUpload(ids: List<Long>, accountId: Long?, primaryProvider: String?, updatedAt: Long) {}
    override suspend fun bulkRemoveFromQueue(ids: List<Long>, updatedAt: Long) {}
    override suspend fun removeFromQueue(id: Long, updatedAt: Long) {}
    override suspend fun getAllLocalOnlyIds(maxAutoQueueBytes: Long): List<Long> =
        rows.value.filter { it.status == FileStatus.LOCAL_ONLY && !it.localDeleted && it.sizeBytes <= maxAutoQueueBytes }.map { it.id }

    override suspend fun promoteAllLocalOnlyToPending(maxAutoQueueBytes: Long, updatedAt: Long): Int {
        val count = rows.value.count { it.status == FileStatus.LOCAL_ONLY && !it.localDeleted && it.sizeBytes <= maxAutoQueueBytes }
        rows.value = rows.value.map {
            if (it.status == FileStatus.LOCAL_ONLY && !it.localDeleted && it.sizeBytes <= maxAutoQueueBytes) {
                it.copy(status = FileStatus.PENDING, lastError = null, updatedAtMillis = updatedAt)
            } else it
        }
        return count
    }

    override fun observeLargePendingApproval(thresholdBytes: Long): Flow<List<FileRecordEntity>> =
        rows.map { list -> list.filter { it.status == FileStatus.LOCAL_ONLY && !it.localDeleted && it.sizeBytes > thresholdBytes } }

    override suspend fun getPendingOrFailedLargeIds(thresholdBytes: Long): List<Long> =
        rows.value.filter { it.status in setOf(FileStatus.PENDING, FileStatus.FAILED) && it.bytesUploaded == 0L && !it.localDeleted && it.sizeBytes > thresholdBytes }.map { it.id }

    override suspend fun demotePendingOrFailedLargeToLocalOnly(thresholdBytes: Long, updatedAt: Long): Int {
        val count = rows.value.count { it.status in setOf(FileStatus.PENDING, FileStatus.FAILED) && it.bytesUploaded == 0L && !it.localDeleted && it.sizeBytes > thresholdBytes }
        rows.value = rows.value.map {
            if (it.status in setOf(FileStatus.PENDING, FileStatus.FAILED) && it.bytesUploaded == 0L && !it.localDeleted && it.sizeBytes > thresholdBytes) {
                it.copy(status = FileStatus.LOCAL_ONLY, lastError = null, updatedAtMillis = updatedAt)
            } else it
        }
        return count
    }

    override suspend fun updateThumbnailPath(id: Long, thumbnailPath: String, updatedAt: Long) {
        rows.value = rows.value.map { if (it.id == id) it.copy(thumbnailPath = thumbnailPath, updatedAtMillis = updatedAt) else it }
    }

    override suspend fun clearAllQueuedToLocalOnly(updatedAt: Long) {}
    override suspend fun markLocalDeleted(id: Long, updatedAt: Long) {}
    override suspend fun deleteById(id: Long) {}
    override fun observeTotalUploadedBytes() = rows.map { list -> list.filter { it.status == FileStatus.UPLOADED }.sumOf { it.sizeBytes } }
    override suspend fun getUploadedBytesForAccount(accountId: Long) = rows.value.filter { it.status == FileStatus.UPLOADED && it.targetAccountId == accountId }.sumOf { it.sizeBytes }
    override suspend fun getAllContentUris(): List<String> = rows.value.map { it.contentUri }
    override fun observeTotalCount() = rows.map { it.size }
    override fun observeCountByCategory(category: MediaCategory) = rows.map { list -> list.count { it.category == category } }
    override suspend fun getByIds(ids: List<Long>) = rows.value.filter { it.id in ids }
    override suspend fun getAllImages(): List<FileRecordEntity> = rows.value.filter { it.category == MediaCategory.IMAGE }
    override suspend fun renameFile(id: Long, newFileName: String, updatedAt: Long) {}
    override fun observeDocumentFolders() = rows.map { emptyList<com.cloudvault.app.data.local.dao.FolderCountRow>() }
    override fun observeAudioFolders() = rows.map { emptyList<com.cloudvault.app.data.local.dao.FolderCountRow>() }
    override fun observeAlbumBuckets() = rows.map { emptyList<com.cloudvault.app.data.local.dao.AlbumBucketRow>() }
    override fun observeCloudOnlyCount() = rows.map { 0 }
    override suspend fun getLatestCloudOnlyCoverId(): Long? = null
    override suspend fun queryRaw(query: androidx.sqlite.db.SupportSQLiteQuery): List<FileRecordEntity> = emptyList()
    override suspend fun countRaw(query: androidx.sqlite.db.SupportSQLiteQuery): Int = 0
}

private class InMemoryFolderRouteDao : FolderRouteDao {
    private val rows = MutableStateFlow<List<FolderRouteEntity>>(emptyList())
    override fun observeAll(): Flow<List<FolderRouteEntity>> = rows
    override suspend fun getAll(): List<FolderRouteEntity> = rows.value
    override suspend fun upsert(route: FolderRouteEntity) {
        rows.value = rows.value.filterNot { it.folderKey == route.folderKey } + route
    }
    override suspend fun insertAllIgnore(routes: List<FolderRouteEntity>) {
        val existingKeys = rows.value.map { it.folderKey }.toSet()
        rows.value = rows.value + routes.filter { it.folderKey !in existingKeys }
    }
    override suspend fun deleteByKey(folderKey: String) {
        rows.value = rows.value.filterNot { it.folderKey == folderKey }
    }
}

private class InMemoryBackendAccountDao(initial: List<BackendAccountEntity>) : BackendAccountDao {
    private val rows = MutableStateFlow(initial)
    override fun observeAll(): Flow<List<BackendAccountEntity>> = rows
    override suspend fun getAll(): List<BackendAccountEntity> = rows.value
    override suspend fun getById(id: Long) = rows.value.firstOrNull { it.id == id }
    override suspend fun getByType(type: BackendType) = rows.value.filter { it.backendType == type }
    override suspend fun upsert(account: BackendAccountEntity): Long = account.id
    override suspend fun update(account: BackendAccountEntity) {}
    override suspend fun updateAll(accounts: List<BackendAccountEntity>) {}
    override suspend fun deleteById(id: Long) {}
    override suspend fun updateQuota(id: Long, usedBytes: Long, totalBytes: Long, appUsedBytes: Long, syncedAt: Long) {}
    override suspend fun incrementUsage(id: Long, deltaBytes: Long) {}
    override suspend fun updateStatus(id: Long, status: AccountStatus, rateLimitedUntilMillis: Long?) {}
}

