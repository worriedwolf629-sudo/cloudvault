package com.cloudvault.app.domain.router

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.cloudvault.app.data.local.dao.BackendAccountDao
import com.cloudvault.app.data.local.dao.FileRecordDao
import com.cloudvault.app.data.local.dao.FolderRouteDao
import com.cloudvault.app.data.local.entity.BackendAccountEntity
import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.data.local.entity.FolderRouteEntity
import com.cloudvault.app.data.preferences.AppPreferences
import com.cloudvault.app.data.security.PayloadCryptoEngine
import com.cloudvault.app.domain.backend.BackendRegistry
import com.cloudvault.app.domain.backend.FakeStorageBackend
import com.cloudvault.app.domain.model.AccountStatus
import com.cloudvault.app.domain.model.BackendType
import com.cloudvault.app.domain.model.FileStatus
import com.cloudvault.app.domain.model.MediaCategory
import com.cloudvault.app.domain.model.RoutingStrategy
import com.cloudvault.app.domain.model.StorageQuota
import com.cloudvault.app.domain.upload.UploadOrchestrator
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class DriveQuotaRoutingTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun syncsRealApiUsage_andSkipsAccountAt14GbCapToUsePriority2() = runTest {
        val dsScope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val prefs = AppPreferences(
            PreferenceDataStoreFactory.create(
                scope = dsScope,
                produceFile = { tempFolder.newFile("drive_cap_prefs.preferences_pb") },
            ),
        )
        prefs.setRoutingStrategy(RoutingStrategy.PRIORITY)

        val gb = 1024L * 1024L * 1024L
        val fakeBackend = FakeStorageBackend()

        // Priority 0 account initially looks empty locally, but API reports 12.95 GB used (near 13 GB cap)!
        fakeBackend.setQuota(
            1L,
            StorageQuota(
                usedBytes = 13L * gb - 50L * 1024 * 1024,
                totalBytes = 15L * gb,
                appUsedBytes = 0L,
            ),
        )
        // Priority 1 account has plenty of room under its 13 GB cap.
        fakeBackend.setQuota(
            2L,
            StorageQuota(
                usedBytes = 1L * gb,
                totalBytes = 15L * gb,
                appUsedBytes = 0L,
            ),
        )

        val accountDao = CapTestAccountDao(
            listOf(
                BackendAccountEntity(
                    id = 1L,
                    backendType = BackendType.FAKE,
                    displayName = "Drive A",
                    accountIdentifier = "a@gmail.com",
                    priority = 0,
                    isEnabled = true,
                    isAuthenticated = true,
                    capBytes = BackendAccountEntity.DEFAULT_DRIVE_CAP_BYTES,
                    usedBytes = 0L,
                    totalBytes = 15L * gb,
                ),
                BackendAccountEntity(
                    id = 2L,
                    backendType = BackendType.FAKE,
                    displayName = "Drive B",
                    accountIdentifier = "b@gmail.com",
                    priority = 1,
                    isEnabled = true,
                    isAuthenticated = true,
                    capBytes = BackendAccountEntity.DEFAULT_DRIVE_CAP_BYTES,
                    usedBytes = 1L * gb,
                    totalBytes = 15L * gb,
                ),
            ),
        )

        val bigFile = tempFolder.newFile("big.mp4").apply { writeBytes(ByteArray(128)) }
        // Size 100 MB exceeds remaining 50 MB on Drive A after real quota sync!
        val fileDao = CapTestFileDao(
            listOf(
                FileRecordEntity(
                    id = 55L,
                    contentUri = bigFile.toURI().toString(),
                    localPath = bigFile.absolutePath,
                    fileName = "big.mp4",
                    mimeType = "video/mp4",
                    category = MediaCategory.VIDEO,
                    sizeBytes = 100L * 1024 * 1024,
                    sha256 = "sha55",
                    dateAddedSeconds = 100L,
                    dateModifiedSeconds = 100L,
                    status = FileStatus.PENDING,
                ),
            ),
        )

        val orchestrator = UploadOrchestrator(
            fileRecordDao = fileDao,
            backendAccountDao = accountDao,
            folderRouteDao = CapTestRouteDao(),
            backendRegistry = BackendRegistry(mapOf(BackendType.FAKE to fakeBackend)),
            storageRouter = StorageRouter(),
            folderRouteResolver = FolderRouteResolver(),
            appPreferences = prefs,
            cryptoEngineOverride = PayloadCryptoEngine { ByteArray(32) { (it + 5).toByte() } },
            tempDirOverride = tempFolder.newFolder("cap_enc_tmp"),
        )

        val summary = orchestrator.processPendingUploads()
        assertEquals(1, summary.succeeded)
        val uploaded = fileDao.getById(55L)!!
        assertEquals(FileStatus.UPLOADED, uploaded.status)
        assertEquals(2L, uploaded.targetAccountId)
    }
}

private class CapTestAccountDao(initial: List<BackendAccountEntity>) : BackendAccountDao {
    private val rows = MutableStateFlow(initial)
    override fun observeAll(): Flow<List<BackendAccountEntity>> = rows
    override suspend fun getAll(): List<BackendAccountEntity> = rows.value
    override suspend fun getById(id: Long) = rows.value.firstOrNull { it.id == id }
    override suspend fun getByType(type: BackendType) = rows.value.filter { it.backendType == type }
    override suspend fun upsert(account: BackendAccountEntity): Long = account.id
    override suspend fun update(account: BackendAccountEntity) {}
    override suspend fun updateAll(accounts: List<BackendAccountEntity>) {}
    override suspend fun deleteById(id: Long) {}
    override suspend fun updateQuota(id: Long, usedBytes: Long, totalBytes: Long, appUsedBytes: Long, syncedAt: Long) {
        rows.value = rows.value.map {
            if (it.id == id) it.copy(usedBytes = usedBytes, totalBytes = totalBytes, appUsedBytes = appUsedBytes, lastQuotaSyncAt = syncedAt) else it
        }
    }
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

private class CapTestFileDao(initial: List<FileRecordEntity>) : FileRecordDao {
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
    override suspend fun insertIgnore(record: FileRecordEntity): Long = record.id
    override suspend fun update(record: FileRecordEntity) {}
    override suspend fun updateProgress(id: Long, status: FileStatus, bytesUploaded: Long, updatedAt: Long) {}
    override suspend fun updateResumeState(id: Long, resumeStateJson: String?, updatedAt: Long) {}
    override suspend fun markUploaded(id: Long, accountId: Long, remoteId: String, remoteMetadata: String?, remoteSizeBytes: Long?, updatedAt: Long) {
        rows.value = rows.value.map {
            if (it.id == id) it.copy(status = FileStatus.UPLOADED, targetAccountId = accountId, remoteId = remoteId, remoteSizeBytes = remoteSizeBytes) else it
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
                )
            } else it
        }
    }
    override suspend fun updateThumbnailRemote(id: Long, remoteRef: String, accountId: Long, updatedAt: Long) {}
    override suspend fun markFailed(id: Long, error: String?, updatedAt: Long) {}
    override suspend fun resetToPending(id: Long, updatedAt: Long) {}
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
    override fun observeTotalUploadedBytes() = rows.map { 0L }
    override suspend fun getUploadedBytesForAccount(accountId: Long) = 0L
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

private class CapTestRouteDao : FolderRouteDao {
    private val rows = MutableStateFlow<List<FolderRouteEntity>>(emptyList())
    override fun observeAll(): Flow<List<FolderRouteEntity>> = rows
    override suspend fun getAll(): List<FolderRouteEntity> = rows.value
    override suspend fun upsert(route: FolderRouteEntity) {}
    override suspend fun insertAllIgnore(routes: List<FolderRouteEntity>) {}
    override suspend fun deleteByKey(folderKey: String) {}
}

