package com.cloudvault.app.data.backup

import com.cloudvault.app.data.local.entity.BackendAccountEntity
import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.data.local.entity.FolderRouteEntity
import com.cloudvault.app.data.security.PayloadCryptoEngine
import com.cloudvault.app.domain.model.BackendType
import com.cloudvault.app.domain.model.FileStatus
import com.cloudvault.app.domain.model.MediaCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import javax.crypto.AEADBadTagException

class SnapshotCodecTest {

    @Test
    fun encryptedSnapshotRoundTrip_preservesMetadataAndExcludesCredentials() {
        val key = ByteArray(32) { (it + 2).toByte() }
        val engine = PayloadCryptoEngine { key }

        val accounts = listOf(
            BackendAccountEntity(
                id = 1L,
                backendType = BackendType.GOOGLE_DRIVE,
                displayName = "Personal Drive",
                accountIdentifier = "user@gmail.com",
                encryptedCredentials = "SUPER_SECRET_REFRESH_TOKEN",
                priority = 0,
                capBytes = 14L * 1024L * 1024L * 1024L,
            ),
        )
        val files = listOf(
            FileRecordEntity(
                id = 42L,
                contentUri = "content://media/42",
                fileName = "sunset.jpg",
                mimeType = "image/jpeg",
                category = MediaCategory.IMAGE,
                bucketName = "Camera",
                sizeBytes = 2048L,
                sha256 = "abc123",
                dateAddedSeconds = 1000L,
                dateModifiedSeconds = 1000L,
                status = FileStatus.UPLOADED,
                targetAccountId = 1L,
                primaryProvider = "GDRIVE_POOL",
                remoteId = "drive-file-42",
                remoteSizeBytes = 2096L,
                width = 4000,
                height = 3000,
                exifTakenAt = 999_000L,
                exifLatitude = 28.6139,
                exifLongitude = 77.2090,
                thumbnailRemoteRef = "thumb-42",
                thumbnailAccountId = 1L,
                encryptionIv = "nonce-b64",
                encryptionMetadata = """{"version":1}""",
            ),
        )
        val routes = listOf(
            FolderRouteEntity(
                folderKey = "whatsapp",
                displayName = "WhatsApp",
                preferredBackendType = BackendType.TELEGRAM,
                isEnabled = true,
            ),
        )

        val snapshot = SnapshotCodec.toSnapshot(accounts, files, routes, exportedAtMillis = 123456L)
        val encryptedEnvelope = SnapshotCodec.encodeAndEncrypt(snapshot, engine)

        assertFalse(encryptedEnvelope.contains("SUPER_SECRET_REFRESH_TOKEN"))
        assertFalse(encryptedEnvelope.contains("sunset.jpg"))

        val decoded = SnapshotCodec.decryptAndDecode(encryptedEnvelope, engine)
        assertEquals(123456L, decoded.exportedAtMillis)
        assertEquals(1, decoded.accounts.size)
        assertEquals(1, decoded.files.size)
        assertEquals("drive-file-42", decoded.files[0].remoteId)
        assertEquals(4000, decoded.files[0].width)
        assertEquals(3000, decoded.files[0].height)
        assertEquals(999_000L, decoded.files[0].exifTakenAt)
        assertEquals("thumb-42", decoded.files[0].thumbnailRemoteRef)
        assertEquals("nonce-b64", decoded.files[0].encryptionIv)
        assertEquals(BackendType.TELEGRAM, decoded.folderRoutes[0].preferredBackendType)
    }

    @Test(expected = AEADBadTagException::class)
    fun decryptWithWrongKey_fails() {
        val engineA = PayloadCryptoEngine { ByteArray(32) { 1 } }
        val engineB = PayloadCryptoEngine { ByteArray(32) { 2 } }
        val snapshot = CloudVaultSnapshot(
            exportedAtMillis = 10L,
            accounts = emptyList(),
            files = emptyList(),
            folderRoutes = emptyList(),
        )
        val encoded = SnapshotCodec.encodeAndEncrypt(snapshot, engineA)
        SnapshotCodec.decryptAndDecode(encoded, engineB)
    }
}
