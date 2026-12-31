package com.cloudvault.app.domain.upload

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.cloudvault.app.data.local.dao.BackendAccountDao
import com.cloudvault.app.data.local.dao.FileRecordDao
import com.cloudvault.app.data.local.dao.FolderRouteDao
import com.cloudvault.app.data.local.dao.SyncQueueDao
import com.cloudvault.app.data.local.entity.BackendAccountEntity
import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.data.local.entity.FolderRouteEntity
import com.cloudvault.app.data.local.entity.SyncQueueEntity
import com.cloudvault.app.data.preferences.AppPreferences
import com.cloudvault.app.data.security.PayloadCryptoEngine
import com.cloudvault.app.domain.backend.BackendRegistry
import com.cloudvault.app.domain.backend.FakeStorageBackend
import com.cloudvault.app.domain.model.AccountStatus
import com.cloudvault.app.domain.model.BackendType
import com.cloudvault.app.domain.model.FileStatus
import com.cloudvault.app.domain.model.MediaCategory
import com.cloudvault.app.domain.router.FolderRouteResolver
import com.cloudvault.app.domain.router.StorageRouter
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.atomic.AtomicLong

@OptIn(ExperimentalCoroutinesApi::class)
class UploadOrchestratorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun uploadSucceedsWithFakeBackend_andFailureCanBeRetried() = runTest {
        val dsScope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val prefs = AppPreferences(
            PreferenceDataStoreFactory.create(
                scope = dsScope,
                produceFile = { tempFolder.newFile("orchestrator_prefs.preferences_pb") },
            ),
        )
        val fakeBackend = FakeStorageBackend()
        val registry = BackendRegistry(mapOf(BackendType.FAKE to fakeBackend))

        val accountDao = TestBackendAccountDao(
            listOf(
                BackendAccountEntity(
                    id = 1L,
                    backendType = BackendType.FAKE,
                    displayName = "Fake Store",
                    accountIdentifier = "fake-1",
                    priority = 0,
                    isEnabled = true,
                    isAuthenticated = true,
                    totalBytes = 100_000L,
                ),
            ),
        )
        val file = tempFolder.newFile("photo.jpg").apply { writeBytes(ByteArray(256) { 7 }) }
        val fileDao = TestFileRecordDao(
            listOf(
                FileRecordEntity(
                    id = 10L,
                    contentUri = file.toURI().toString(),
                    localPath = file.absolutePath,
                    fileName = "photo.jpg",
                    mimeType = "image/jpeg",
                    category = MediaCategory.IMAGE,
                    sizeBytes = 256L,
                    sha256 = "sha-photo",
                    dateAddedSeconds = 100L,
                    dateModifiedSeconds = 100L,
                    status = FileStatus.PENDING,
                ),
            ),
        )
        val routeDao = TestFolderRouteDao()
        val cryptoEngine = PayloadCryptoEngine { ByteArray(32) { (it + 1).toByte() } }
        val orchestrator = UploadOrchestrator(
            fileRecordDao = fileDao,
            backendAccountDao = accountDao,
            folderRouteDao = routeDao,
            backendRegistry = registry,
            storageRouter = StorageRouter(),
            folderRouteResolver = FolderRouteResolver(),
            appPreferences = prefs,
            cryptoEngineOverride = cryptoEngine,
            tempDirOverride = tempFolder.newFolder("enc_tmp_retry"),
        )

        // First attempt fails
        fakeBackend.failNextUpload = IllegalStateException("Network glitch")
        val failSummary = orchestrator.processPendingUploads()
        assertEquals(1, failSummary.attempted)
        assertEquals(0, failSummary.succeeded)
        assertEquals(1, failSummary.failed)
        assertEquals(FileStatus.FAILED, fileDao.getById(10L)?.status)
        assertEquals(1, fileDao.getById(10L)?.retryCount)

        // Second attempt retries FAILED record and succeeds (encrypted)
        val okSummary = orchestrator.processPendingUploads()
        assertEquals(1, okSummary.attempted)
        assertEquals(1, okSummary.succeeded)
        assertEquals(0, okSummary.failed)

        val uploadedRecord = fileDao.getById(10L)!!
        assertEquals(FileStatus.UPLOADED, uploadedRecord.status)
        assertNotNull(uploadedRecord.remoteId)
        assertNotNull(uploadedRecord.encryptionMetadata)
        assertTrue(uploadedRecord.remoteSizeBytes!! > 256L)
        assertEquals(uploadedRecord.remoteSizeBytes, accountDao.getById(1L)?.appUsedBytes)
    }

    @Test
    fun missingEncryptionEngine_blocksPlaintextUpload() = runTest {
        val dsScope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val prefs = AppPreferences(
            PreferenceDataStoreFactory.create(
                scope = dsScope,
                produceFile = { tempFolder.newFile("no_engine_prefs.preferences_pb") },
            ),
        )
        // Even if caller attempts to disable encryption, uploads stay fail-closed
        prefs.setEncryptionPlaceholderEnabled(false)
        val fakeBackend = FakeStorageBackend()
        val file = tempFolder.newFile("private_passport.jpg").apply { writeBytes("top-secret".toByteArray()) }
        val fileDao = TestFileRecordDao(
            listOf(
                FileRecordEntity(
                    id = 30L,
                    contentUri = file.toURI().toString(),
                    localPath = file.absolutePath,
                    fileName = "private_passport.jpg",
                    mimeType = "image/jpeg",
                    category = MediaCategory.IMAGE,
                    sizeBytes = file.length(),
                    sha256 = "sha-passport-1234",
                    dateAddedSeconds = 300L,
                    dateModifiedSeconds = 300L,
                    status = FileStatus.PENDING,
                ),
            ),
        )
        val accountDao = TestBackendAccountDao(
            listOf(
                BackendAccountEntity(
                    id = 1L,
                    backendType = BackendType.FAKE,
                    displayName = "Fake Store",
                    accountIdentifier = "fake-1",
                    priority = 0,
                    isEnabled = true,
                    isAuthenticated = true,
                    totalBytes = 100_000L,
                ),
            ),
        )
        val orchestrator = UploadOrchestrator(
            fileRecordDao = fileDao,
            backendAccountDao = accountDao,
            folderRouteDao = TestFolderRouteDao(),
            backendRegistry = BackendRegistry(mapOf(BackendType.FAKE to fakeBackend)),
            storageRouter = StorageRouter(),
            folderRouteResolver = FolderRouteResolver(),
            appPreferences = prefs,
        )

        val summary = orchestrator.processPendingUploads()
        assertEquals(1, summary.failed)
        assertEquals(0, summary.succeeded)
        assertEquals(FileStatus.FAILED, fileDao.getById(30L)?.status)
        assertEquals(0L, accountDao.getById(1L)?.appUsedBytes)
    }

    @Test
    fun pausedUploads_skipsProcessing() = runTest {
        val dsScope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val prefs = AppPreferences(
            PreferenceDataStoreFactory.create(
                scope = dsScope,
                produceFile = { tempFolder.newFile("paused_prefs.preferences_pb") },
            ),
        )
        prefs.setPauseAllUploads(true)

        val orchestrator = UploadOrchestrator(
            fileRecordDao = TestFileRecordDao(emptyList()),
            backendAccountDao = TestBackendAccountDao(emptyList()),
            folderRouteDao = TestFolderRouteDao(),
            backendRegistry = BackendRegistry(emptyMap()),
            storageRouter = StorageRouter(),
            folderRouteResolver = FolderRouteResolver(),
            appPreferences = prefs,
        )

        val summary = orchestrator.processPendingUploads()
        assertTrue(summary.skippedPaused)
        assertEquals(0, summary.attempted)
    }

    @Test
    fun syncQueueBackoffAndEncryptionRoundTrip_workEndToEnd() = runTest {
        val dsScope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val prefs = AppPreferences(
            PreferenceDataStoreFactory.create(
                scope = dsScope,
                produceFile = { tempFolder.newFile("enc_queue_prefs.preferences_pb") },
            ),
        )
        prefs.setEncryptionPlaceholderEnabled(true)

        val key = ByteArray(32) { (it + 3).toByte() }
        val cryptoEngine = PayloadCryptoEngine { key }
        val fakeBackend = FakeStorageBackend()
        val syncQueueDao = TestSyncQueueDao()
        val accountDao = TestBackendAccountDao(
            listOf(
                BackendAccountEntity(
                    id = 1L,
                    backendType = BackendType.FAKE,
                    displayName = "Fake Store",
                    accountIdentifier = "fake-1",
                    priority = 0,
                    isEnabled = true,
                    isAuthenticated = true,
                    totalBytes = 100_000L,
                ),
            ),
        )
        val plainBytes = "secret-cloud-photo-payload".toByteArray()
        val srcFile = tempFolder.newFile("secret.jpg").apply { writeBytes(plainBytes) }
        val fileDao = TestFileRecordDao(
            listOf(
                FileRecordEntity(
                    id = 20L,
                    contentUri = srcFile.toURI().toString(),
                    localPath = srcFile.absolutePath,
                    fileName = "secret.jpg",
                    mimeType = "image/jpeg",
                    category = MediaCategory.IMAGE,
                    sizeBytes = plainBytes.size.toLong(),
                    sha256 = "sha-secret",
                    dateAddedSeconds = 200L,
                    dateModifiedSeconds = 200L,
                    status = FileStatus.PENDING,
                ),
            ),
        )
        val orchestrator = UploadOrchestrator(
            fileRecordDao = fileDao,
            backendAccountDao = accountDao,
            folderRouteDao = TestFolderRouteDao(),
            backendRegistry = BackendRegistry(mapOf(BackendType.FAKE to fakeBackend)),
            storageRouter = StorageRouter(),
            folderRouteResolver = FolderRouteResolver(),
            appPreferences = prefs,
            syncQueueDao = syncQueueDao,
            cryptoEngineOverride = cryptoEngine,
            tempDirOverride = tempFolder.newFolder("enc_tmp"),
        )

        // Failure schedules a future backoff entry in sync_queue
        fakeBackend.failNextUpload = IllegalStateException("Transient error")
        val failed = orchestrator.processPendingUploads()
        assertEquals(1, failed.failed)
        val queued = syncQueueDao.getByAssetId(20L)
        assertNotNull(queued)
        assertEquals(1, queued!!.retryCount)
        assertTrue(queued.nextRetryAt > System.currentTimeMillis())

        // Without ignoreBackoffSchedule, retry waits for nextRetryAt
        val skipped = orchestrator.processPendingUploads(ignoreBackoffSchedule = false)
        assertEquals(0, skipped.attempted)
        assertEquals(1, skipped.skippedWaitingBackoff)

        // Forced retry uploads encrypted payload and removes sync_queue entry
        val retried = orchestrator.processPendingUploads(ignoreBackoffSchedule = true)
        assertEquals(1, retried.succeeded)
        assertEquals(null, syncQueueDao.getByAssetId(20L))

        val uploaded = fileDao.getById(20L)!!
        assertEquals(FileStatus.UPLOADED, uploaded.status)
        assertNotNull(uploaded.encryptionMetadata)
        assertNotNull(uploaded.encryptionIv)
        assertTrue(uploaded.remoteSizeBytes!! > plainBytes.size.toLong())

        // Downloaded ciphertext is opaque & decrypts cleanly back to original bytes
        val downloadedEnc = tempFolder.newFile("dl.enc")
        val decrypted = tempFolder.newFile("dl.jpg")
        fakeBackend.download(accountDao.getById(1L)!!, uploaded.remoteId!!, uploaded.remoteMetadata, downloadedEnc).getOrThrow()
        assertTrue(!String(downloadedEnc.readBytes()).contains("secret-cloud-photo-payload"))
        assertTrue(uploaded.remoteId.contains("cv_sha-secret.cvenc") || !(uploaded.remoteMetadata ?: "").contains("secret.jpg"))
        cryptoEngine.decryptFile(downloadedEnc, decrypted, uploaded.encryptionMetadata!!)
        assertEquals(String(plainBytes), String(decrypted.readBytes()))
    }
}

private class TestFileRecordDao(initial: List<FileRecordEntity>) : FileRecordDao {
    private val seq = AtomicLong(100L)
    private val rows = MutableStateFlow(initial)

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
        val id = seq.getAndIncrement()
        rows.value = rows.value + record.copy(id = id)
        return id
    }
    override suspend fun update(record: FileRecordEntity) {
        rows.value = rows.value.map { if (it.id == record.id) record else it }
    }
    override suspend fun updateProgress(id: Long, status: FileStatus, bytesUploaded: Long, updatedAt: Long) {
        rows.value = rows.value.map { if (it.id == id) it.copy(status = status, bytesUploaded = bytesUploaded) else it }
    }
    override suspend fun updateResumeState(id: Long, resumeStateJson: String?, updatedAt: Long) {
        rows.value = rows.value.map { if (it.id == id) it.copy(resumeStateJson = resumeStateJson) else it }
    }
    override suspend fun markUploaded(id: Long, accountId: Long, remoteId: String, remoteMetadata: String?, remoteSizeBytes: Long?, updatedAt: Long) {
        rows.value = rows.value.map {
            if (it.id == id) {
                it.copy(
                    status = FileStatus.UPLOADED,
                    targetAccountId = accountId,
                    remoteId = remoteId,
                    remoteMetadata = remoteMetadata,
                    remoteSizeBytes = remoteSizeBytes,
                    bytesUploaded = it.sizeBytes,
                    lastError = null,
                )
            } else it
        }
    }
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
    ) {
        rows.value = rows.value.map {
            if (it.id == id) {
                it.copy(
                    status = FileStatus.UPLOADED,
                    targetAccountId = accountId,
                    primaryProvider = primaryProvider,
                    remoteId = remoteId,
                    remoteMetadata = remoteMetadata,
                    remoteSizeBytes = remoteSizeBytes,
                    encryptionIv = encryptionIv,
                    encryptionMetadata = encryptionMetadata,
                    bytesUploaded = it.sizeBytes,
                    lastError = null,
                )
            } else it
        }
    }
    override suspend fun updateThumbnailRemote(id: Long, remoteRef: String, accountId: Long, updatedAt: Long) {}
    override suspend fun markFailed(id: Long, error: String?, updatedAt: Long) {
        rows.value = rows.value.map {
            if (it.id == id) it.copy(status = FileStatus.FAILED, retryCount = it.retryCount + 1, lastError = error) else it
        }
    }
    override suspend fun resetToPending(id: Long, updatedAt: Long) {
        rows.value = rows.value.map { if (it.id == id) it.copy(status = FileStatus.PENDING, lastError = null) else it }
    }
    override suspend fun enqueueForUpload(id: Long, accountId: Long?, primaryProvider: String?, updatedAt: Long) {}
    override suspend fun bulkEnqueueForUpload(ids: List<Long>, accountId: Long?, primaryProvider: String?, updatedAt: Long) {}
    override suspend fun bulkRemoveFromQueue(ids: List<Long>, updatedAt: Long) {}
    override suspend fun removeFromQueue(id: Long, updatedAt: Long) {}
    override suspend fun getAllLocalOnlyIds(maxAutoQueueBytes: Long): List<Long> = emptyList()
    override suspend fun promoteAllLocalOnlyToPending(maxAutoQueueBytes: Long, updatedAt: Long): Int = 0
    override fun observeLargePendingApproval(thresholdBytes: Long): Flow<List<FileRecordEntity>> = rows.map { emptyList() }
    override suspend fun getPendingOrFailedLargeIds(thresholdBytes: Long): List<Long> = emptyList()
    override suspend fun demotePendingOrFailedLargeToLocalOnly(thresholdBytes: Long, updatedAt: Long): Int = 0
    override suspend fun updateThumbnailPath(id: Long, thumbnailPath: String, updatedAt: Long) {}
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

private class TestFolderRouteDao : FolderRouteDao {
    private val rows = MutableStateFlow<List<FolderRouteEntity>>(emptyList())
    override fun observeAll(): Flow<List<FolderRouteEntity>> = rows
    override suspend fun getAll(): List<FolderRouteEntity> = rows.value
    override suspend fun upsert(route: FolderRouteEntity) {}
    override suspend fun insertAllIgnore(routes: List<FolderRouteEntity>) {}
    override suspend fun deleteByKey(folderKey: String) {}
}

private class TestBackendAccountDao(initial: List<BackendAccountEntity>) : BackendAccountDao {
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
    override suspend fun incrementUsage(id: Long, deltaBytes: Long) {
        rows.value = rows.value.map {
            if (it.id == id) it.copy(appUsedBytes = it.appUsedBytes + deltaBytes, usedBytes = it.usedBytes + deltaBytes) else it
        }
    }
    override suspend fun updateStatus(id: Long, status: AccountStatus, rateLimitedUntilMillis: Long?) {
        rows.value = rows.value.map {
            if (it.id == id) it.copy(status = status, rateLimitedUntilMillis = rateLimitedUntilMillis) else it
        }
    }
}

private class TestSyncQueueDao : SyncQueueDao {
    private val seq = AtomicLong(1L)
    private val rows = MutableStateFlow<List<SyncQueueEntity>>(emptyList())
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
    override suspend fun deleteByAssetIds(assetIds: List<Long>) {
        val idSet = assetIds.toSet()
        rows.value = rows.value.filterNot { it.assetId in idSet }
    }
    override suspend fun insertIgnore(entry: SyncQueueEntity): Long {
        if (rows.value.any { it.assetId == entry.assetId }) return -1L
        val saved = entry.copy(id = seq.getAndIncrement())
        rows.value = rows.value + saved
        return saved.id
    }
    override suspend fun scheduleRetry(assetId: Long, retryCount: Int, nextRetryAt: Long, lastError: String?, targetProvider: String) {
        rows.value = rows.value.map {
            if (it.assetId == assetId) it.copy(retryCount = retryCount, nextRetryAt = nextRetryAt, lastError = lastError, targetProvider = targetProvider) else it
        }
    }
    override suspend fun deleteByAssetId(assetId: Long) {
        rows.value = rows.value.filterNot { it.assetId == assetId }
    }
    override suspend fun resetRetryNow(assetId: Long) {
        rows.value = rows.value.map { if (it.assetId == assetId) it.copy(nextRetryAt = 0L, lastError = null) else it }
    }
    override suspend fun clearAll() {
        rows.value = emptyList()
    }
}

