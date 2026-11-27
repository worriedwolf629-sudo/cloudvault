package com.cloudvault.app.domain.upload

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.cloudvault.app.data.local.dao.BackendAccountDao
import com.cloudvault.app.data.local.dao.FileRecordDao
import com.cloudvault.app.data.local.dao.FolderRouteDao
import com.cloudvault.app.data.local.entity.BackendAccountEntity
import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.data.local.entity.FolderRouteEntity
import com.cloudvault.app.data.preferences.AppPreferences
import com.cloudvault.app.domain.backend.BackendRegistry
import com.cloudvault.app.domain.backend.FakeStorageBackend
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
        val orchestrator = UploadOrchestrator(
            fileRecordDao = fileDao,
            backendAccountDao = accountDao,
            folderRouteDao = routeDao,
            backendRegistry = registry,
            storageRouter = StorageRouter(),
            folderRouteResolver = FolderRouteResolver(),
            appPreferences = prefs,
        )

        // First attempt fails
        fakeBackend.failNextUpload = IllegalStateException("Network glitch")
        val failSummary = orchestrator.processPendingUploads()
        assertEquals(1, failSummary.attempted)
        assertEquals(0, failSummary.succeeded)
        assertEquals(1, failSummary.failed)
        assertEquals(FileStatus.FAILED, fileDao.getById(10L)?.status)
        assertEquals(1, fileDao.getById(10L)?.retryCount)

        // Second attempt retries FAILED record and succeeds
        val okSummary = orchestrator.processPendingUploads()
        assertEquals(1, okSummary.attempted)
        assertEquals(1, okSummary.succeeded)
        assertEquals(0, okSummary.failed)

        val uploadedRecord = fileDao.getById(10L)!!
        assertEquals(FileStatus.UPLOADED, uploadedRecord.status)
        assertNotNull(uploadedRecord.remoteId)
        assertEquals(256L, uploadedRecord.remoteSizeBytes)
        assertEquals(256L, accountDao.getById(1L)?.appUsedBytes)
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
}

private class TestFileRecordDao(initial: List<FileRecordEntity>) : FileRecordDao {
    private val seq = AtomicLong(100L)
    private val rows = MutableStateFlow(initial)

    override fun observeAll(): Flow<List<FileRecordEntity>> = rows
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
    override suspend fun markFailed(id: Long, error: String?, updatedAt: Long) {
        rows.value = rows.value.map {
            if (it.id == id) it.copy(status = FileStatus.FAILED, retryCount = it.retryCount + 1, lastError = error) else it
        }
    }
    override suspend fun resetToPending(id: Long, updatedAt: Long) {
        rows.value = rows.value.map { if (it.id == id) it.copy(status = FileStatus.PENDING, lastError = null) else it }
    }
    override suspend fun markLocalDeleted(id: Long, updatedAt: Long) {}
    override fun observeTotalUploadedBytes() = rows.map { list -> list.filter { it.status == FileStatus.UPLOADED }.sumOf { it.sizeBytes } }
    override suspend fun getUploadedBytesForAccount(accountId: Long) = rows.value.filter { it.status == FileStatus.UPLOADED && it.targetAccountId == accountId }.sumOf { it.sizeBytes }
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
}

