package com.cloudvault.app.ui.queue

import android.os.Environment
import android.os.StatFs
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cloudvault.app.data.backup.MetadataSnapshotManager
import com.cloudvault.app.data.local.dao.BackendAccountDao
import com.cloudvault.app.data.local.dao.FileRecordDao
import com.cloudvault.app.data.local.dao.SyncQueueDao
import com.cloudvault.app.data.local.entity.BackendAccountEntity
import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.data.local.entity.SyncQueueEntity
import com.cloudvault.app.data.media.MediaStoreObserverManager
import com.cloudvault.app.data.preferences.AppPreferences
import com.cloudvault.app.domain.model.BackendType
import com.cloudvault.app.domain.model.FileStatus
import com.cloudvault.app.domain.upload.FolderOption
import com.cloudvault.app.domain.upload.MonthOption
import com.cloudvault.app.domain.upload.QueueBulkSelector
import com.cloudvault.app.domain.upload.SectionBreakdown
import com.cloudvault.app.worker.UploadScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class QueueUiState(
    val records: List<FileRecordEntity> = emptyList(),
    val allLibraryRecords: List<FileRecordEntity> = emptyList(),
    val sectionStats: List<SectionBreakdown> = emptyList(),
    val availableMonths: List<MonthOption> = emptyList(),
    val topFolders: List<FolderOption> = emptyList(),
    val accountsById: Map<Long, BackendAccountEntity> = emptyMap(),
    val queueEntriesByAssetId: Map<Long, SyncQueueEntity> = emptyMap(),
    val isPaused: Boolean = false,
    val maxConcurrentUploads: Int = 2,
    val lastSnapshotAtMillis: Long = 0L,
    val phoneStorageTier: String = "128 GB",
    val deviceTotalBytes: Long = 0L,
    val deviceUsedBytes: Long = 0L,
    val deviceFreeBytes: Long = 0L,
    val statusMessage: String? = null,
) {
    val pendingCount: Int get() = records.count { it.status == FileStatus.PENDING }
    val uploadingCount: Int get() = records.count { it.status == FileStatus.UPLOADING }
    val failedCount: Int get() = records.count { it.status == FileStatus.FAILED }
    val uploadedCount: Int get() = records.count { it.status == FileStatus.UPLOADED }
    val totalIndexedBytes: Long get() = allLibraryRecords.sumOf { it.sizeBytes }
}

@HiltViewModel
class QueueViewModel @Inject constructor(
    private val fileRecordDao: FileRecordDao,
    private val backendAccountDao: BackendAccountDao,
    private val syncQueueDao: SyncQueueDao,
    private val appPreferences: AppPreferences,
    private val mediaStoreObserverManager: MediaStoreObserverManager,
    private val uploadScheduler: UploadScheduler,
    private val metadataSnapshotManager: MetadataSnapshotManager,
) : ViewModel() {

    private val statusMsg = MutableStateFlow<String?>(null)

    val largePendingFiles: StateFlow<List<FileRecordEntity>> =
        fileRecordDao.observeLargePendingApproval()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun queueApprovedLargeFiles(ids: Set<Long>, backendType: BackendType?) {
        if (ids.isEmpty()) return
        val selected = largePendingFiles.value.filter { it.id in ids }
        queueSelectedBulk(selected, backendType)
    }

    val uiState: StateFlow<QueueUiState> = combine(
        fileRecordDao.observeAll(),
        backendAccountDao.observeAll(),
        syncQueueDao.observeAll(),
        appPreferences.settings,
        statusMsg,
    ) { allRecords, accounts, queueEntries, settings, msg ->
        val (totalBytes, freeBytes) = readDeviceStorageStats()
        val usedBytes = (totalBytes - freeBytes).coerceAtLeast(0L)
        QueueUiState(
            records = allRecords.filter { it.status != FileStatus.LOCAL_ONLY },
            allLibraryRecords = allRecords,
            sectionStats = QueueBulkSelector.computeSectionStats(allRecords),
            availableMonths = QueueBulkSelector.availableMonths(allRecords),
            topFolders = QueueBulkSelector.topFolders(allRecords),
            accountsById = accounts.associateBy { it.id },
            queueEntriesByAssetId = queueEntries.associateBy { it.assetId },
            isPaused = settings.pauseAllUploads,
            maxConcurrentUploads = settings.maxConcurrentUploads,
            lastSnapshotAtMillis = settings.lastSnapshotAtMillis,
            phoneStorageTier = settings.phoneStorageTier,
            deviceTotalBytes = totalBytes,
            deviceUsedBytes = usedBytes,
            deviceFreeBytes = freeBytes,
            statusMessage = msg,
        )
    }.flowOn(Dispatchers.Default).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = QueueUiState(),
    )

    fun queueSelectedBulk(selectedRecords: List<FileRecordEntity>, backendType: BackendType?) {
        val eligible = selectedRecords.filter { it.status != FileStatus.UPLOADED }
        if (eligible.isEmpty()) {
            statusMsg.value = "No un-uploaded files match your current selection."
            return
        }
        viewModelScope.launch {
            statusMsg.value = "Queueing ${eligible.size} file(s)..."
            val accounts = backendAccountDao.getAll()
            val matchedAccount = backendType?.let { type ->
                accounts.firstOrNull { it.backendType == type && it.isEnabled && it.isAuthenticated }
            }
            val providerLabel = when (backendType) {
                BackendType.TELEGRAM -> "TELEGRAM"
                BackendType.GOOGLE_DRIVE -> "GDRIVE_POOL"
                BackendType.FAKE -> "FAKE"
                null -> "AUTO"
            }
            val primaryProviderDb = if (providerLabel == "AUTO") null else providerLabel
            val ids = eligible.map { it.id }
            ids.chunked(500).forEach { chunk ->
                fileRecordDao.bulkEnqueueForUpload(
                    ids = chunk,
                    accountId = matchedAccount?.id,
                    primaryProvider = primaryProviderDb,
                )
            }
            val queueEntries = eligible.map { rec ->
                SyncQueueEntity(
                    assetId = rec.id,
                    targetProvider = providerLabel,
                    retryCount = 0,
                    nextRetryAt = 0L,
                    priority = 0,
                )
            }
            queueEntries.chunked(500).forEach { chunk ->
                syncQueueDao.upsertAll(chunk)
            }
            uploadScheduler.enqueueUploads(ignorePause = false)
            val destLabel = when (backendType) {
                BackendType.TELEGRAM -> "Telegram"
                BackendType.GOOGLE_DRIVE -> "Google Drive"
                else -> "Auto Router"
            }
            statusMsg.value = if (backendType != null && matchedAccount == null) {
                "Queued ${eligible.size} file(s) for $destLabel. Connect $destLabel in Dashboard -> Accounts to start."
            } else {
                "Queued ${eligible.size} file(s) for $destLabel!"
            }
        }
    }

    fun removeSelectedFromQueue(selectedRecords: List<FileRecordEntity>) {
        val removable = selectedRecords.filter { it.status == FileStatus.PENDING || it.status == FileStatus.FAILED }
        if (removable.isEmpty()) return
        viewModelScope.launch {
            statusMsg.value = "Removing ${removable.size} file(s) from queue..."
            removable.map { it.id }.chunked(500).forEach { chunk ->
                fileRecordDao.bulkRemoveFromQueue(chunk)
                syncQueueDao.deleteByAssetIds(chunk)
            }
            statusMsg.value = "Removed ${removable.size} file(s) from queue (kept safely on phone)."
        }
    }

    fun retryRecord(id: Long) {
        viewModelScope.launch {
            fileRecordDao.resetToPending(id)
            syncQueueDao.resetRetryNow(id)
            uploadScheduler.enqueueUploads()
        }
    }

    fun retryAllFailed() {
        viewModelScope.launch {
            uiState.value.records
                .filter { it.status == FileStatus.FAILED }
                .forEach {
                    fileRecordDao.resetToPending(it.id)
                    syncQueueDao.resetRetryNow(it.id)
                }
            uploadScheduler.enqueueUploads()
        }
    }

    fun togglePauseAll() {
        viewModelScope.launch {
            val nextPaused = !uiState.value.isPaused
            appPreferences.setPauseAllUploads(nextPaused)
            if (nextPaused) {
                uploadScheduler.cancelScheduledUploads()
                statusMsg.value = "Sync paused"
            } else {
                uploadScheduler.enqueueUploads()
                statusMsg.value = "Sync resumed"
            }
        }
    }

    fun backupSnapshotNow() {
        viewModelScope.launch {
            statusMsg.value = "Encrypting and uploading metadata snapshot..."
            val res = metadataSnapshotManager.uploadEncryptedSnapshotToCloud()
            statusMsg.value = res.fold(
                onSuccess = { ref -> "Encrypted DB snapshot backed up ($ref)" },
                onFailure = { err -> "Snapshot backup failed: ${err.message}" },
            )
        }
    }

    fun uploadNow() {
        viewModelScope.launch {
            uploadScheduler.enqueueUploads(ignorePause = true)
        }
    }

    fun clearQueueToLocalOnly() {
        viewModelScope.launch {
            fileRecordDao.clearAllQueuedToLocalOnly()
            syncQueueDao.clearAll()
            uploadScheduler.cancelScheduledUploads()
            statusMsg.value = "Queue cleared (all files remain safely in Gallery)."
        }
    }

    fun scanNow() {
        mediaStoreObserverManager.triggerImmediateScan()
    }

    private fun readDeviceStorageStats(): Pair<Long, Long> {
        return runCatching {
            val stat = StatFs(Environment.getExternalStorageDirectory().path)
            stat.totalBytes to stat.availableBytes
        }.getOrDefault(0L to 0L)
    }
}
