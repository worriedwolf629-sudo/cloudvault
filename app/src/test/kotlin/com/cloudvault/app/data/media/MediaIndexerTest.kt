package com.cloudvault.app.data.media

import com.cloudvault.app.data.local.dao.BackendAccountDao
import com.cloudvault.app.data.local.dao.FileRecordDao
import com.cloudvault.app.data.local.dao.FolderRouteDao
import com.cloudvault.app.data.local.entity.BackendAccountEntity
import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.data.local.entity.FolderRouteEntity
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
        assertEquals(FileStatus.LOCAL_ONLY, stored[0].status)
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
}

private class InMemoryFileRecordDao : FileRecordDao {
    private val seq = AtomicLong(1L)
    private val rows = MutableStateFlow<List<FileRecordEntity>>(emptyList())

    fun snapshot(): List<FileRecordEntity> = rows.value

    override fun observeAll(): Flow<List<FileRecordEntity>> = rows
    override suspend fun getAll(): List<FileRecordEntity> = rows.value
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

