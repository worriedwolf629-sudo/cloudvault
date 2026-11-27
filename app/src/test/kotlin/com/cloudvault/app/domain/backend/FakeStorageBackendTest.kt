package com.cloudvault.app.domain.backend

import com.cloudvault.app.data.local.entity.BackendAccountEntity
import com.cloudvault.app.domain.model.BackendType
import com.cloudvault.app.domain.model.UploadRequest
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class FakeStorageBackendTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun uploadDownloadDeleteAndQuota_roundTripCorrectly() = runTest {
        val backend = FakeStorageBackend()
        val account = BackendAccountEntity(
            id = 1L,
            backendType = BackendType.FAKE,
            displayName = "Fake Store",
            accountIdentifier = "fake-1",
            isAuthenticated = true,
            totalBytes = 10_000L,
        )

        val source = tempFolder.newFile("sample.bin")
        val content = "hello cloudvault".toByteArray()
        source.writeBytes(content)

        val progressEvents = mutableListOf<Long>()
        val uploadResult = backend.upload(
            account = account,
            request = UploadRequest(
                localFileId = 42L,
                contentUri = source.toURI().toString(),
                localPath = source.absolutePath,
                fileName = "sample.bin",
                mimeType = "application/octet-stream",
                sizeBytes = content.size.toLong(),
                sha256 = "abc123",
            ),
            onProgress = { progressEvents += it.bytesTransferred },
        ).getOrThrow()

        assertEquals(content.size.toLong(), uploadResult.uploadedBytes)
        assertTrue(progressEvents.contains(content.size.toLong()))

        val quotaAfterUpload = backend.getQuota(account).getOrThrow()
        assertEquals(content.size.toLong(), quotaAfterUpload.usedBytes)
        assertEquals(content.size.toLong(), quotaAfterUpload.appUsedBytes)

        val downloadedFile = File(tempFolder.root, "downloaded.bin")
        backend.download(
            account = account,
            remoteId = uploadResult.remoteId,
            remoteMetadata = uploadResult.remoteMetadata,
            destination = downloadedFile,
        ).getOrThrow()
        assertArrayEquals(content, downloadedFile.readBytes())

        backend.delete(account, uploadResult.remoteId, uploadResult.remoteMetadata).getOrThrow()
        assertNull(backend.getObject(uploadResult.remoteId))
        val quotaAfterDelete = backend.getQuota(account).getOrThrow()
        assertEquals(0L, quotaAfterDelete.usedBytes)
    }
}

