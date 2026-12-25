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

    @Test
    fun onlyUploadedFilesIncludedOnNewPhone_andAccountIdsRemapped() {
        val oldDrive = BackendAccountEntity(
            id = 10L,
            backendType = BackendType.GOOGLE_DRIVE,
            displayName = "Old Drive",
            accountIdentifier = "me@example.com",
            priority = 0,
        )
        val newDrive = BackendAccountEntity(
            id = 99L,
            backendType = BackendType.GOOGLE_DRIVE,
            displayName = "New Drive",
            accountIdentifier = "me@example.com",
            priority = 0,
            isAuthenticated = true,
        )
        val uploaded = FileRecordEntity(
            id = 1L,
            contentUri = "content://media/1",
            fileName = "backed_up.jpg",
            mimeType = "image/jpeg",
            category = MediaCategory.IMAGE,
            sizeBytes = 100L,
            sha256 = "sha-up",
            dateAddedSeconds = 10L,
            dateModifiedSeconds = 10L,
            status = FileStatus.UPLOADED,
            targetAccountId = 10L,
            remoteId = "remote-1",
        )
        val localOnly = uploaded.copy(id = 2L, fileName = "local_only.jpg", sha256 = "sha-loc", status = FileStatus.LOCAL_ONLY, remoteId = null)
        val pending = uploaded.copy(id = 3L, fileName = "pending.jpg", sha256 = "sha-pend", status = FileStatus.PENDING, remoteId = null)

        val snapshot = SnapshotCodec.toSnapshot(
            accounts = listOf(oldDrive),
            files = listOf(uploaded, localOnly, pending),
            routes = emptyList(),
            onlyUploaded = true,
        )
        assertEquals(1, snapshot.files.size)
        assertEquals("backed_up.jpg", snapshot.files[0].fileName)

        // Filtering also guards older snapshots that included un-backed-up items
        val mixed = SnapshotCodec.toSnapshot(listOf(oldDrive), listOf(uploaded, localOnly, pending), emptyList(), onlyUploaded = false)
        assertEquals(3, mixed.files.size)
        val filtered = SnapshotCodec.filterBackedUpEntries(mixed.files)
        assertEquals(1, filtered.size)
        assertEquals("backed_up.jpg", filtered[0].fileName)

        val mappedId = SnapshotCodec.resolveLocalAccountId(
            oldAccountId = 10L,
            snapshotAccounts = snapshot.accounts,
            localAccounts = listOf(newDrive),
        )
        assertEquals(99L, mappedId)
    }

    @Test
    fun passphraseSaltedSnapshot_roundTripsWithPasswordAndRejectsWrongPassword() {
        val salt = java.util.Base64.getEncoder().encodeToString(ByteArray(16) { (it + 7).toByte() })
        val derivedKey = com.cloudvault.app.data.security.PayloadKeyStore.deriveKeyBytes("my-vault-pass-99", salt)
        val engine = PayloadCryptoEngine { derivedKey }
        val file = FileRecordEntity(
            id = 5L,
            contentUri = "content://media/5",
            fileName = "trip.mp4",
            mimeType = "video/mp4",
            category = MediaCategory.VIDEO,
            sizeBytes = 5000L,
            sha256 = "sha-trip",
            dateAddedSeconds = 50L,
            dateModifiedSeconds = 50L,
            status = FileStatus.UPLOADED,
            remoteId = "tg-5",
        )
        val snapshot = SnapshotCodec.toSnapshot(emptyList(), listOf(file), emptyList(), onlyUploaded = true)
        val encoded = SnapshotCodec.encodeAndEncrypt(snapshot, engine, kdfSaltBase64 = salt)

        assertEquals(salt, SnapshotCodec.peekKdfSalt(encoded))

        val (decoded, reDerivedKey) = SnapshotCodec.decryptWithPassphrase(encoded, "my-vault-pass-99")
        assertEquals(1, decoded.files.size)
        assertEquals("trip.mp4", decoded.files[0].fileName)
        assertEquals(derivedKey.toList(), reDerivedKey.toList())

        val failedWrongPw = runCatching { SnapshotCodec.decryptWithPassphrase(encoded, "wrong-password") }
        assertEquals(true, failedWrongPw.isFailure)
    }
}
