package com.cloudvault.app.data.backup

import android.content.Context
import com.cloudvault.app.data.local.dao.BackendAccountDao
import com.cloudvault.app.data.local.dao.FileRecordDao
import com.cloudvault.app.data.local.dao.FolderRouteDao
import com.cloudvault.app.data.local.entity.BackendAccountEntity
import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.data.local.entity.FolderRouteEntity
import com.cloudvault.app.data.preferences.AppPreferences
import com.cloudvault.app.data.security.FileEncryptionMetadata
import com.cloudvault.app.data.security.PayloadCryptoEngine
import com.cloudvault.app.data.security.PayloadKeyStore
import com.cloudvault.app.domain.backend.BackendRegistry
import com.cloudvault.app.domain.model.BackendType
import com.cloudvault.app.domain.model.FileStatus
import com.cloudvault.app.domain.model.MediaCategory
import com.cloudvault.app.domain.model.UploadRequest
import com.cloudvault.app.domain.router.HybridStorageRouter
import com.cloudvault.app.domain.router.RoutingPolicyConfig
import com.cloudvault.app.domain.router.RoutingRequest
import com.cloudvault.app.util.Sha256Hasher
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
data class SnapshotAccountEntry(
    val id: Long,
    val backendType: BackendType,
    val displayName: String,
    val accountIdentifier: String,
    val priority: Int,
    val capBytes: Long? = null,
    val channelId: Long? = null,
)

@Serializable
data class SnapshotFileEntry(
    val contentUri: String,
    val fileName: String,
    val mimeType: String,
    val category: MediaCategory,
    val bucketName: String? = null,
    val relativePath: String? = null,
    val sizeBytes: Long,
    val sha256: String,
    val dateAddedSeconds: Long,
    val dateModifiedSeconds: Long,
    val status: FileStatus,
    val targetAccountId: Long? = null,
    val primaryProvider: String? = null,
    val remoteId: String? = null,
    val remoteMetadata: String? = null,
    val remoteSizeBytes: Long? = null,
    val width: Int? = null,
    val height: Int? = null,
    val durationMs: Long? = null,
    val exifTakenAt: Long? = null,
    val exifLatitude: Double? = null,
    val exifLongitude: Double? = null,
    val thumbnailRemoteRef: String? = null,
    val thumbnailAccountId: Long? = null,
    val encryptionIv: String? = null,
    val encryptionMetadata: String? = null,
)

@Serializable
data class SnapshotFolderRouteEntry(
    val folderKey: String,
    val displayName: String,
    val preferredBackendType: BackendType? = null,
    val isEnabled: Boolean = true,
)

@Serializable
data class CloudVaultSnapshot(
    val schemaVersion: Int = 3,
    val exportedAtMillis: Long,
    val accounts: List<SnapshotAccountEntry>,
    val files: List<SnapshotFileEntry>,
    val folderRoutes: List<SnapshotFolderRouteEntry>,
)

@Serializable
data class EncryptedSnapshotEnvelope(
    val encryptionMeta: FileEncryptionMetadata,
    val payloadBase64: String,
    val kdfSaltBase64: String? = null,
)

data class RestoreSummary(
    val restoredCount: Int,
    val skippedUnbackedCount: Int,
    val skippedDuplicateCount: Int,
)

/**
 * Pure JVM-testable codec for encrypting and decrypting [CloudVaultSnapshot] backups.
 * Deliberately excludes OAuth tokens and TDLib sessions from exported snapshots.
 */
object SnapshotCodec {
    private val json = Json { ignoreUnknownKeys = true }

    /** Returns only files that have actually completed backup and have a valid remote reference. */
    fun filterBackedUpEntries(files: List<SnapshotFileEntry>): List<SnapshotFileEntry> =
        files.filter { it.status == FileStatus.UPLOADED && !it.remoteId.isNullOrBlank() }

    /** Maps an old device's account ID to the matching account ID on the current device by (backendType, accountIdentifier). */
    fun resolveLocalAccountId(
        oldAccountId: Long?,
        snapshotAccounts: List<SnapshotAccountEntry>,
        localAccounts: List<BackendAccountEntity>,
    ): Long? {
        if (oldAccountId == null) return null
        val oldAcc = snapshotAccounts.firstOrNull { it.id == oldAccountId } ?: return null
        return localAccounts.firstOrNull {
            it.backendType == oldAcc.backendType &&
                it.accountIdentifier.equals(oldAcc.accountIdentifier, ignoreCase = true)
        }?.id ?: localAccounts.firstOrNull {
            it.backendType == oldAcc.backendType && it.isAuthenticated && it.isEnabled
        }?.id
    }

    fun encodeAndEncrypt(
        snapshot: CloudVaultSnapshot,
        cryptoEngine: PayloadCryptoEngine,
        kdfSaltBase64: String? = null,
    ): String {
        val rawBytes = json.encodeToString(snapshot).toByteArray(Charsets.UTF_8)
        val out = ByteArrayOutputStream()
        val meta = cryptoEngine.encryptStream(
            input = ByteArrayInputStream(rawBytes),
            output = out,
            originalSizeBytes = rawBytes.size.toLong(),
        )
        val envelope = EncryptedSnapshotEnvelope(
            encryptionMeta = meta,
            payloadBase64 = java.util.Base64.getEncoder().encodeToString(out.toByteArray()),
            kdfSaltBase64 = kdfSaltBase64,
        )
        return json.encodeToString(envelope)
    }

    fun peekKdfSalt(envelopeJson: String): String? =
        runCatching { json.decodeFromString<EncryptedSnapshotEnvelope>(envelopeJson).kdfSaltBase64 }.getOrNull()

    fun decryptWithPassphrase(
        envelopeJson: String,
        passphrase: String,
    ): Pair<CloudVaultSnapshot, ByteArray> {
        val envelope = json.decodeFromString<EncryptedSnapshotEnvelope>(envelopeJson)
        val salt = envelope.kdfSaltBase64?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("This backup uses a Recovery Key instead of a Vault Password.")
        val derivedKey = PayloadKeyStore.deriveKeyBytes(passphrase, salt)
        val tempEngine = PayloadCryptoEngine { derivedKey }
        val snapshot = decryptAndDecode(envelopeJson, tempEngine)
        return snapshot to derivedKey
    }

    fun decryptAndDecode(envelopeJson: String, cryptoEngine: PayloadCryptoEngine): CloudVaultSnapshot {
        val envelope = json.decodeFromString<EncryptedSnapshotEnvelope>(envelopeJson)
        val cipherBytes = java.util.Base64.getDecoder().decode(envelope.payloadBase64)
        val plainOut = ByteArrayOutputStream()
        cryptoEngine.decryptStream(
            input = ByteArrayInputStream(cipherBytes),
            output = plainOut,
            metadata = envelope.encryptionMeta,
        )
        return json.decodeFromString(String(plainOut.toByteArray(), Charsets.UTF_8))
    }

    fun toSnapshot(
        accounts: List<BackendAccountEntity>,
        files: List<FileRecordEntity>,
        routes: List<FolderRouteEntity>,
        exportedAtMillis: Long = System.currentTimeMillis(),
        onlyUploaded: Boolean = false,
    ): CloudVaultSnapshot {
        val selectedFiles = if (onlyUploaded) {
            files.filter { it.status == FileStatus.UPLOADED && !it.remoteId.isNullOrBlank() }
        } else {
            files
        }
        return CloudVaultSnapshot(
            exportedAtMillis = exportedAtMillis,
            accounts = accounts.map {
                SnapshotAccountEntry(
                    id = it.id,
                    backendType = it.backendType,
                    displayName = it.displayName,
                    accountIdentifier = it.accountIdentifier,
                    priority = it.priority,
                    capBytes = it.capBytes,
                    channelId = it.channelId,
                )
            },
            files = selectedFiles.map {
            SnapshotFileEntry(
                contentUri = it.contentUri,
                fileName = it.fileName,
                mimeType = it.mimeType,
                category = it.category,
                bucketName = it.bucketName,
                relativePath = it.relativePath,
                sizeBytes = it.sizeBytes,
                sha256 = it.sha256,
                dateAddedSeconds = it.dateAddedSeconds,
                dateModifiedSeconds = it.dateModifiedSeconds,
                status = it.status,
                targetAccountId = it.targetAccountId,
                primaryProvider = it.primaryProvider,
                remoteId = it.remoteId,
                remoteMetadata = it.remoteMetadata,
                remoteSizeBytes = it.remoteSizeBytes,
                width = it.width,
                height = it.height,
                durationMs = it.durationMs,
                exifTakenAt = it.exifTakenAt,
                exifLatitude = it.exifLatitude,
                exifLongitude = it.exifLongitude,
                thumbnailRemoteRef = it.thumbnailRemoteRef,
                thumbnailAccountId = it.thumbnailAccountId,
                encryptionIv = it.encryptionIv,
                encryptionMetadata = it.encryptionMetadata,
            )
        },
        folderRoutes = routes.map {
            SnapshotFolderRouteEntry(
                folderKey = it.folderKey,
                displayName = it.displayName,
                preferredBackendType = it.preferredBackendType,
                isEnabled = it.isEnabled,
            )
        },
    )
    }
}

@Singleton
class MetadataSnapshotManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val backendAccountDao: BackendAccountDao,
    private val fileRecordDao: FileRecordDao,
    private val folderRouteDao: FolderRouteDao,
    private val backendRegistry: BackendRegistry,
    private val hybridStorageRouter: HybridStorageRouter,
    private val payloadKeyStore: PayloadKeyStore,
    private val appPreferences: AppPreferences,
) {
    suspend fun exportEncryptedSnapshotFile(destination: File? = null): Result<File> = runCatching {
        val accounts = backendAccountDao.getAll()
        val files = fileRecordDao.observeAll().first()
        val routes = folderRouteDao.getAll()
        // Only index backed-up (UPLOADED) files so un-uploaded local files never appear on a new phone
        val snapshot = SnapshotCodec.toSnapshot(accounts, files, routes, onlyUploaded = true)
        val saltB64 = appPreferences.settings.first().vaultKdfSaltB64.ifBlank { null }
        val envelopeJson = SnapshotCodec.encodeAndEncrypt(snapshot, payloadKeyStore.engine, kdfSaltBase64 = saltB64)

        val outFile = destination ?: File(context.filesDir, "snapshots/cloudvault_snapshot.enc.json")
        outFile.parentFile?.mkdirs()
        outFile.writeText(envelopeJson)
        outFile
    }

    suspend fun uploadEncryptedSnapshotToCloud(): Result<String> = runCatching {
        val file = exportEncryptedSnapshotFile().getOrThrow()
        val accounts = backendAccountDao.getAll()
        val decision = hybridStorageRouter.selectDestination(
            accounts = accounts,
            request = RoutingRequest(
                fileName = file.name,
                mimeType = "application/json",
                fileSizeBytes = file.length(),
                isMetadataBackup = true,
            ),
            policy = RoutingPolicyConfig(),
        ) ?: throw IllegalStateException("No healthy storage account available for metadata snapshot backup")

        val backend = backendRegistry.get(decision.account.backendType)
        val uploaded = backend.upload(
            account = decision.account,
            request = UploadRequest(
                localFileId = -1L,
                contentUri = file.toURI().toString(),
                localPath = file.absolutePath,
                fileName = "cloudvault_snapshot_${System.currentTimeMillis()}.enc.json",
                mimeType = "application/json",
                sizeBytes = file.length(),
                sha256 = Sha256Hasher.hash(file),
                isMetadataBackup = true,
            ),
        ).getOrThrow()

        val compositeRef = "${decision.account.id}:${uploaded.remoteId}"
        appPreferences.recordSnapshot(System.currentTimeMillis(), compositeRef)
        compositeRef
    }

    suspend fun restoreFromEncryptedFile(
        sourceFile: File,
        onlyUploaded: Boolean = true,
    ): Result<RestoreSummary> = runCatching {
        val snapshot = SnapshotCodec.decryptAndDecode(sourceFile.readText(), payloadKeyStore.engine)
        applySnapshotRestore(snapshot, onlyUploaded)
    }

    suspend fun restoreFromEncryptedFileWithPassword(
        sourceFile: File,
        password: String,
        onlyUploaded: Boolean = true,
    ): Result<RestoreSummary> = runCatching {
        val rawJson = sourceFile.readText()
        val salt = SnapshotCodec.peekKdfSalt(rawJson)
        val (snapshot, derivedKey) = SnapshotCodec.decryptWithPassphrase(rawJson, password)
        // Only persist derived key after decryption succeeds (wrong password never overwrites existing key)
        payloadKeyStore.setDekBytes(derivedKey)
        if (!salt.isNullOrBlank()) {
            appPreferences.setVaultKdfSaltB64(salt)
        }
        applySnapshotRestore(snapshot, onlyUploaded)
    }

    private suspend fun applySnapshotRestore(
        snapshot: CloudVaultSnapshot,
        onlyUploaded: Boolean,
    ): RestoreSummary {
        val localAccounts = backendAccountDao.getAll()
        val candidates = if (onlyUploaded) SnapshotCodec.filterBackedUpEntries(snapshot.files) else snapshot.files
        val skippedUnbacked = snapshot.files.size - candidates.size
        var restoredFiles = 0
        var skippedDuplicates = 0

        for (entry in candidates) {
            if (fileRecordDao.findBySha256(entry.sha256) != null) {
                skippedDuplicates++
                continue
            }
            val mappedAccountId = SnapshotCodec.resolveLocalAccountId(
                oldAccountId = entry.targetAccountId,
                snapshotAccounts = snapshot.accounts,
                localAccounts = localAccounts,
            )
            val mappedThumbAccountId = SnapshotCodec.resolveLocalAccountId(
                oldAccountId = entry.thumbnailAccountId,
                snapshotAccounts = snapshot.accounts,
                localAccounts = localAccounts,
            )
            val rowId = fileRecordDao.insertIgnore(
                FileRecordEntity(
                    contentUri = entry.contentUri,
                    fileName = entry.fileName,
                    mimeType = entry.mimeType,
                    category = entry.category,
                    bucketName = entry.bucketName,
                    relativePath = entry.relativePath,
                    sizeBytes = entry.sizeBytes,
                    sha256 = entry.sha256,
                    dateAddedSeconds = entry.dateAddedSeconds,
                    dateModifiedSeconds = entry.dateModifiedSeconds,
                    status = entry.status,
                    targetAccountId = mappedAccountId,
                    primaryProvider = entry.primaryProvider,
                    remoteId = entry.remoteId,
                    remoteMetadata = entry.remoteMetadata,
                    remoteSizeBytes = entry.remoteSizeBytes,
                    localDeleted = true,
                    width = entry.width,
                    height = entry.height,
                    durationMs = entry.durationMs,
                    exifTakenAt = entry.exifTakenAt,
                    exifLatitude = entry.exifLatitude,
                    exifLongitude = entry.exifLongitude,
                    thumbnailRemoteRef = entry.thumbnailRemoteRef,
                    thumbnailAccountId = mappedThumbAccountId,
                    encryptionIv = entry.encryptionIv,
                    encryptionMetadata = entry.encryptionMetadata,
                ),
            )
            if (rowId > 0L) restoredFiles++ else skippedDuplicates++
        }
        snapshot.folderRoutes.forEach { route ->
            folderRouteDao.upsert(
                FolderRouteEntity(
                    folderKey = route.folderKey,
                    displayName = route.displayName,
                    preferredBackendType = route.preferredBackendType,
                    isEnabled = route.isEnabled,
                ),
            )
        }
        return RestoreSummary(
            restoredCount = restoredFiles,
            skippedUnbackedCount = skippedUnbacked,
            skippedDuplicateCount = skippedDuplicates,
        )
    }
}
