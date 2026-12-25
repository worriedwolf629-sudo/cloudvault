package com.cloudvault.app.data.media

import com.cloudvault.app.data.local.dao.BackendAccountDao
import com.cloudvault.app.data.local.entity.BackendAccountEntity
import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.domain.backend.BackendRegistry
import com.cloudvault.app.domain.backend.FakeStorageBackend
import com.cloudvault.app.domain.model.AccountStatus
import com.cloudvault.app.domain.model.BackendType
import com.cloudvault.app.domain.model.FileStatus
import com.cloudvault.app.domain.model.MediaCategory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MediaPlaybackResolverTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun resolveFile_prefersLocalCopyWhenNotDeleted() = runTest {
        val fakeBackend = FakeStorageBackend()
        val fetcher = MediaFileFetcher(
            cacheRoot = File(tempFolder.root, "cache"),
            backendAccountDao = StubAccountDao(testAccount()),
            backendRegistry = BackendRegistry(mapOf(BackendType.FAKE to fakeBackend)),
        )

        val localFile = tempFolder.newFile("local.jpg").apply { writeBytes("local".toByteArray()) }
        val record = FileRecordEntity(
            id = 1L,
            contentUri = "content://media/1",
            localPath = localFile.absolutePath,
            fileName = "local.jpg",
            mimeType = "image/jpeg",
            category = MediaCategory.IMAGE,
            sizeBytes = 5L,
            sha256 = "sha_local_12345678",
            dateAddedSeconds = 100L,
            dateModifiedSeconds = 100L,
            status = FileStatus.UPLOADED,
            localDeleted = false,
        )

        val resolved = fetcher.resolveFile(record) as ResolvedFileResult.Ready
        assertFalse(resolved.isFromCloudCache)
        assertEquals(localFile.absolutePath, resolved.file?.absolutePath)
    }

    @Test
    fun resolveFile_downloadsFromRemoteWhenLocalDeleted() = runTest {
        val fakeBackend = FakeStorageBackend()
        val payload = "remote-video-bytes".toByteArray()
        fakeBackend.putObject(
            accountId = 1L,
            remoteId = "remote-vid-1",
            bytes = payload,
            sha256 = "sha1234567890abcdef",
        )

        val fetcher = MediaFileFetcher(
            cacheRoot = File(tempFolder.root, "cache"),
            backendAccountDao = StubAccountDao(testAccount()),
            backendRegistry = BackendRegistry(mapOf(BackendType.FAKE to fakeBackend)),
        )

        val deletedLocalRecord = FileRecordEntity(
            id = 2L,
            contentUri = "content://media/2",
            localPath = "/nonexistent/deleted.mp4",
            fileName = "deleted.mp4",
            mimeType = "video/mp4",
            category = MediaCategory.VIDEO,
            sizeBytes = payload.size.toLong(),
            sha256 = "sha1234567890abcdef",
            dateAddedSeconds = 100L,
            dateModifiedSeconds = 100L,
            status = FileStatus.UPLOADED,
            targetAccountId = 1L,
            remoteId = "remote-vid-1",
            localDeleted = true,
        )

        val resolved = fetcher.resolveFile(deletedLocalRecord) as ResolvedFileResult.Ready
        assertTrue(resolved.isFromCloudCache)
        assertArrayEquals(payload, resolved.file!!.readBytes())
    }

    private fun testAccount() = BackendAccountEntity(
        id = 1L,
        backendType = BackendType.FAKE,
        displayName = "Fake",
        accountIdentifier = "fake",
        isAuthenticated = true,
    )
}

private class StubAccountDao(private val account: BackendAccountEntity) : BackendAccountDao {
    override fun observeAll(): Flow<List<BackendAccountEntity>> = MutableStateFlow(listOf(account))
    override suspend fun getAll(): List<BackendAccountEntity> = listOf(account)
    override suspend fun getById(id: Long): BackendAccountEntity? = if (id == account.id) account else null
    override suspend fun getByType(type: BackendType): List<BackendAccountEntity> = listOf(account)
    override suspend fun upsert(account: BackendAccountEntity): Long = account.id
    override suspend fun update(account: BackendAccountEntity) {}
    override suspend fun updateAll(accounts: List<BackendAccountEntity>) {}
    override suspend fun deleteById(id: Long) {}
    override suspend fun updateQuota(id: Long, usedBytes: Long, totalBytes: Long, appUsedBytes: Long, syncedAt: Long) {}
    override suspend fun incrementUsage(id: Long, deltaBytes: Long) {}
    override suspend fun updateStatus(id: Long, status: AccountStatus, rateLimitedUntilMillis: Long?) {}
}
