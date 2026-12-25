package com.cloudvault.app.domain.cleanup

import com.cloudvault.app.data.local.dao.BackendAccountDao
import com.cloudvault.app.data.local.entity.BackendAccountEntity
import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.data.security.PayloadCryptoEngine
import com.cloudvault.app.domain.backend.BackendRegistry
import com.cloudvault.app.domain.backend.FakeStorageBackend
import com.cloudvault.app.domain.model.AccountStatus
import com.cloudvault.app.domain.model.BackendType
import com.cloudvault.app.domain.model.FileStatus
import com.cloudvault.app.domain.model.MediaCategory
import com.cloudvault.app.util.Sha256Hasher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File

class SafeDeleteVerifierTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val account = BackendAccountEntity(
        id = 1L,
        backendType = BackendType.FAKE,
        displayName = "Fake Store",
        accountIdentifier = "fake-1",
        isAuthenticated = true,
    )

    private fun makeRecord(
        id: Long,
        status: FileStatus = FileStatus.UPLOADED,
        remoteId: String? = "remote-$id",
        sizeBytes: Long = 16L,
        remoteSizeBytes: Long? = 16L,
        sha256: String = "abc",
        localDeleted: Boolean = false,
    ) = FileRecordEntity(
        id = id,
        contentUri = "content://media/$id",
        fileName = "file_$id.jpg",
        mimeType = "image/jpeg",
        category = MediaCategory.IMAGE,
        sizeBytes = sizeBytes,
        sha256 = sha256,
        dateAddedSeconds = 100L,
        dateModifiedSeconds = 100L,
        status = status,
        targetAccountId = 1L,
        remoteId = remoteId,
        remoteSizeBytes = remoteSizeBytes,
        localDeleted = localDeleted,
    )

    @Test
    fun rejectsPendingUploadingFailedAndMismatchedSizeRecords() = runTest {
        val backend = FakeStorageBackend()
        val verifier = SafeDeleteVerifier(
            backendAccountDao = SingleAccountDao(account),
            backendRegistry = BackendRegistry(mapOf(BackendType.FAKE to backend)),
        )

        val candidates = listOf(
            makeRecord(1L, status = FileStatus.PENDING),
            makeRecord(2L, status = FileStatus.UPLOADING),
            makeRecord(3L, status = FileStatus.FAILED),
            makeRecord(4L, status = FileStatus.UPLOADED, remoteId = null),
            makeRecord(5L, status = FileStatus.UPLOADED, sizeBytes = 100L, remoteSizeBytes = 99L),
            makeRecord(6L, status = FileStatus.UPLOADED, sizeBytes = 100L, remoteSizeBytes = null),
        )

        var handlerCalledWith: List<FileRecordEntity>? = null
        val (plan, deleted) = verifier.executeVerifiedDeletes(
            candidates = candidates,
            strictMode = false,
            tempDir = File(tempFolder.root, "verify"),
            deleteHandler = { list ->
                handlerCalledWith = list
                list.size
            },
        )

        assertTrue(plan.verified.isEmpty())
        assertEquals(6, plan.rejected.size)
        assertEquals(0, deleted)
        assertEquals(null, handlerCalledWith)
    }

    @Test
    fun strictMode_rejectsHashMismatchOrDownloadFailure_andAllowsExactMatchOnly() = runTest {
        val backend = FakeStorageBackend()
        val goodBytes = "exact-backup-bytes".toByteArray()
        val goodSha = Sha256Hasher.hash(ByteArrayInputStream(goodBytes))
        val badBytes = "corrupted-bytes!!".toByteArray()

        backend.putObject(1L, "remote-good", goodBytes, goodSha)
        backend.putObject(1L, "remote-corrupt", badBytes, "wrong")

        val verifier = SafeDeleteVerifier(
            backendAccountDao = SingleAccountDao(account),
            backendRegistry = BackendRegistry(mapOf(BackendType.FAKE to backend)),
        )

        val goodRecord = makeRecord(
            id = 10L,
            status = FileStatus.UPLOADED,
            remoteId = "remote-good",
            sizeBytes = goodBytes.size.toLong(),
            remoteSizeBytes = goodBytes.size.toLong(),
            sha256 = goodSha,
        )
        val corruptRecord = makeRecord(
            id = 11L,
            status = FileStatus.UPLOADED,
            remoteId = "remote-corrupt",
            sizeBytes = badBytes.size.toLong(),
            remoteSizeBytes = badBytes.size.toLong(),
            sha256 = goodSha,
        )
        val missingRemoteRecord = makeRecord(
            id = 12L,
            status = FileStatus.UPLOADED,
            remoteId = "remote-missing",
            sizeBytes = goodBytes.size.toLong(),
            remoteSizeBytes = goodBytes.size.toLong(),
            sha256 = goodSha,
        )

        val passedToDelete = mutableListOf<Long>()
        val (plan, deleted) = verifier.executeVerifiedDeletes(
            candidates = listOf(goodRecord, corruptRecord, missingRemoteRecord),
            strictMode = true,
            tempDir = File(tempFolder.root, "strict_verify"),
            deleteHandler = { verified ->
                passedToDelete += verified.map { it.id }
                verified.size
            },
        )

        assertEquals(listOf(10L), passedToDelete)
        assertEquals(1, deleted)
        assertEquals(2, plan.rejected.size)
        assertTrue(plan.rejected.any { it.record.id == 11L })
        assertTrue(plan.rejected.any { it.record.id == 12L })
    }

    @Test
    fun encryptedFileVerification_checksCipherSizeAndDecryptedSha256() = runTest {
        val backend = FakeStorageBackend()
        val key = ByteArray(32) { (it + 11).toByte() }
        val engine = PayloadCryptoEngine { key }

        val plainBytes = "encrypted-safe-delete-check-bytes".toByteArray()
        val plainSha = Sha256Hasher.hash(ByteArrayInputStream(plainBytes))
        val plainFile = tempFolder.newFile("plain.jpg").apply { writeBytes(plainBytes) }
        val encFile = tempFolder.newFile("plain.enc")
        val meta = engine.encryptFile(plainFile, encFile)
        val encMetaJson = engine.encodeMetadata(meta)
        val encBytes = encFile.readBytes()

        val tamperedEnc = encBytes.copyOf().also { it[it.lastIndex] = (it[it.lastIndex].toInt() xor 0xFF).toByte() }
        backend.putObject(1L, "enc-good", encBytes, "cipher-sha")
        backend.putObject(1L, "enc-tampered", tamperedEnc, "bad-sha")

        val verifier = SafeDeleteVerifier(
            backendAccountDao = SingleAccountDao(account),
            backendRegistry = BackendRegistry(mapOf(BackendType.FAKE to backend)),
            cryptoEngineProvider = { engine },
        )

        val validRecord = makeRecord(
            id = 20L,
            remoteId = "enc-good",
            sizeBytes = plainBytes.size.toLong(),
            remoteSizeBytes = meta.encryptedSizeBytes,
            sha256 = plainSha,
        ).copy(encryptionIv = meta.baseNonceB64, encryptionMetadata = encMetaJson)

        val wrongSizeRecord = validRecord.copy(id = 21L, remoteSizeBytes = meta.encryptedSizeBytes - 1L)
        val tamperedRecord = validRecord.copy(id = 22L, remoteId = "enc-tampered")

        val (plan, deleted) = verifier.executeVerifiedDeletes(
            candidates = listOf(validRecord, wrongSizeRecord, tamperedRecord),
            strictMode = true,
            tempDir = File(tempFolder.root, "enc_verify"),
            deleteHandler = { it.size },
        )

        assertEquals(1, deleted)
        assertEquals(listOf(20L), plan.verified.map { it.id })
        assertEquals(2, plan.rejected.size)
        assertTrue(plan.rejected.any { it.record.id == 21L })
        assertTrue(plan.rejected.any { it.record.id == 22L })
    }
}

private class SingleAccountDao(private val account: BackendAccountEntity) : BackendAccountDao {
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

