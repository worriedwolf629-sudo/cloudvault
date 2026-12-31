package com.cloudvault.app.ui.dashboard

import android.app.PendingIntent
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cloudvault.app.data.local.dao.AccountUploadedRow
import com.cloudvault.app.data.local.dao.BackendAccountDao
import com.cloudvault.app.data.local.dao.FileRecordDao
import com.cloudvault.app.data.local.dao.StatusAggregateRow
import com.cloudvault.app.data.local.dao.SyncQueueDao
import com.cloudvault.app.data.local.entity.BackendAccountEntity
import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.data.local.entity.SyncQueueEntity
import com.cloudvault.app.data.media.MediaStoreDeleteHelper
import com.cloudvault.app.data.media.MediaStoreDeleteOutcome
import com.cloudvault.app.data.media.RichPreviewCacheManager
import com.cloudvault.app.data.media.ThumbnailCacheManager
import com.cloudvault.app.data.preferences.AppPreferences
import com.cloudvault.app.domain.cleanup.SafeDeletePlan
import com.cloudvault.app.domain.cleanup.SafeDeleteVerifier
import com.cloudvault.app.domain.model.BackendType
import com.cloudvault.app.domain.model.FileStatus
import com.cloudvault.app.domain.model.MediaCategory
import com.cloudvault.app.domain.router.DrivePoolQuotaSummary
import com.cloudvault.app.domain.router.HybridStorageRouter
import com.cloudvault.app.domain.upload.UploadOrchestrator
import com.cloudvault.app.domain.upload.UploadScheduleMode
import com.cloudvault.app.worker.UploadScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

data class BackendUsageSummary(
    val backendType: BackendType,
    val accountCount: Int,
    val appUploadedBytes: Long,
    val realUsedBytes: Long,
    val fileCount: Int,
)

data class AccountBreakdownItem(
    val account: BackendAccountEntity,
    val appStoredBytes: Long,
    val shareFraction: Float,
)

data class DashboardUiState(
    val accounts: List<BackendAccountEntity> = emptyList(),
    val drivePoolSummary: DrivePoolQuotaSummary = DrivePoolQuotaSummary(0, 0L, 0L, 0L, 0L, 0.0),
    val accountBreakdowns: List<AccountBreakdownItem> = emptyList(),
    val backendSummaries: List<BackendUsageSummary> = emptyList(),
    val totalUploadedBytes: Long = 0L,
    val uploadedCount: Int = 0,
    val pendingCount: Int = 0,
    val pendingBytes: Long = 0L,
    val failedCount: Int = 0,
    val failedBytes: Long = 0L,
    val isPaused: Boolean = false,
    val wifiOnly: Boolean = true,
    val uploadScheduleMode: UploadScheduleMode = UploadScheduleMode.ALWAYS,
    val uploadWindowStartHour: Int = 23,
    val uploadWindowEndHour: Int = 6,
    val reclaimableBytes: Long = 0L,
    val reclaimableFiles: List<FileRecordEntity> = emptyList(),
)

sealed interface FreeUpSpaceState {
    data object Idle : FreeUpSpaceState
    data object Verifying : FreeUpSpaceState
    data class ConfirmPlan(val plan: SafeDeletePlan, val strictMode: Boolean) : FreeUpSpaceState
    data class ConsentNeeded(val pendingIntent: PendingIntent, val pendingRecords: List<FileRecordEntity>) : FreeUpSpaceState
    data class Finished(val deletedCount: Int, val rejectedCount: Int) : FreeUpSpaceState
}

@HiltViewModel
class DashboardViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val backendAccountDao: BackendAccountDao,
    private val fileRecordDao: FileRecordDao,
    private val syncQueueDao: SyncQueueDao,
    private val safeDeleteVerifier: SafeDeleteVerifier,
    private val mediaStoreDeleteHelper: MediaStoreDeleteHelper,
    private val thumbnailCacheManager: ThumbnailCacheManager,
    private val richPreviewCacheManager: RichPreviewCacheManager,
    private val appPreferences: AppPreferences,
    private val uploadOrchestrator: UploadOrchestrator,
    private val hybridStorageRouter: HybridStorageRouter,
    private val uploadScheduler: UploadScheduler,
) : ViewModel() {

    private val _freeUpState = MutableStateFlow<FreeUpSpaceState>(FreeUpSpaceState.Idle)
    val freeUpState: StateFlow<FreeUpSpaceState> = _freeUpState.asStateFlow()

    val largePendingFiles: StateFlow<List<FileRecordEntity>> =
        fileRecordDao.observeLargePendingApproval()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val uiState: StateFlow<DashboardUiState> = combine(
        backendAccountDao.observeAll(),
        fileRecordDao.observeStatusAggregates(),
        fileRecordDao.observeAccountUploadedAggregates(),
        fileRecordDao.observeReclaimableFiles(),
        appPreferences.settings,
    ) { accounts, statusRows, accountRows, reclaimableFiles, settings ->
        buildState(
            accounts = accounts,
            statusRows = statusRows,
            accountRows = accountRows,
            reclaimableFiles = reclaimableFiles,
            isPaused = settings.pauseAllUploads,
            wifiOnly = settings.wifiOnly,
            scheduleMode = settings.uploadScheduleMode,
            startHour = settings.uploadWindowStartHour,
            endHour = settings.uploadWindowEndHour,
        )
    }.flowOn(Dispatchers.Default).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DashboardUiState(),
    )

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
        }
    }

    fun togglePauseUploads() {
        viewModelScope.launch {
            val nextPaused = !uiState.value.isPaused
            appPreferences.setPauseAllUploads(nextPaused)
            if (nextPaused) {
                uploadScheduler.cancelScheduledUploads()
            } else {
                uploadScheduler.enqueueUploads(ignorePause = false)
            }
        }
    }

    fun refreshQuotas() {
        viewModelScope.launch {
            uploadOrchestrator.syncAccountQuotas(force = true)
        }
    }

    fun startFreeUpSpaceVerification() {
        val candidates = uiState.value.reclaimableFiles
        viewModelScope.launch {
            _freeUpState.value = FreeUpSpaceState.Verifying
            val strictMode = appPreferences.settings.first().strictDeleteVerification
            val plan = safeDeleteVerifier.buildSafeDeletePlan(
                candidates = candidates,
                strictMode = strictMode,
                tempDir = File(context.cacheDir, "safe_delete_verify"),
            )
            _freeUpState.value = FreeUpSpaceState.ConfirmPlan(plan = plan, strictMode = strictMode)
        }
    }

    fun queueApprovedLargeFiles(ids: Set<Long>, backendType: BackendType?) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            val accounts = backendAccountDao.getAll()
            val matched = backendType?.let { type ->
                accounts.firstOrNull { it.backendType == type && it.isEnabled && it.isAuthenticated }
            }
            val providerLabel = when (backendType) {
                BackendType.TELEGRAM -> "TELEGRAM"
                BackendType.GOOGLE_DRIVE -> "GDRIVE_POOL"
                BackendType.FAKE -> "FAKE"
                null -> "AUTO"
            }
            val idList = ids.toList()
            idList.chunked(500).forEach { chunk ->
                fileRecordDao.bulkEnqueueForUpload(
                    ids = chunk,
                    accountId = matched?.id,
                    primaryProvider = if (providerLabel == "AUTO") null else providerLabel,
                )
                syncQueueDao.upsertAll(
                    chunk.map { id ->
                        SyncQueueEntity(
                            assetId = id,
                            targetProvider = providerLabel,
                            retryCount = 0,
                            nextRetryAt = 0L,
                            priority = 0,
                        )
                    },
                )
            }
            uploadScheduler.enqueueUploads(ignorePause = false)
        }
    }

    fun confirmVerifiedDelete(plan: SafeDeletePlan) {
        viewModelScope.launch {
            plan.verified.forEach { rec ->
                when (rec.category) {
                    MediaCategory.IMAGE, MediaCategory.VIDEO -> thumbnailCacheManager.persistThumbnailForCloudOnly(rec)
                    MediaCategory.AUDIO, MediaCategory.DOCUMENT -> richPreviewCacheManager.persistPreviewForCloudOnly(rec)
                }
            }
            when (val outcome = mediaStoreDeleteHelper.requestDelete(plan.verified)) {
                is MediaStoreDeleteOutcome.NeedsUserConsent -> {
                    _freeUpState.value = FreeUpSpaceState.ConsentNeeded(
                        pendingIntent = outcome.pendingIntent,
                        pendingRecords = outcome.recordsPendingDeletion,
                    )
                }
                is MediaStoreDeleteOutcome.Completed -> {
                    _freeUpState.value = FreeUpSpaceState.Finished(
                        deletedCount = outcome.deletedCount,
                        rejectedCount = plan.rejected.size,
                    )
                }
            }
        }
    }

    fun onUserConsentResult(records: List<FileRecordEntity>, approved: Boolean) {
        viewModelScope.launch {
            val deleted = if (approved) {
                mediaStoreDeleteHelper.confirmUserConsentedDeletion(records)
            } else {
                0
            }
            _freeUpState.value = FreeUpSpaceState.Finished(deletedCount = deleted, rejectedCount = 0)
        }
    }

    fun dismissFreeUpSpace() {
        _freeUpState.value = FreeUpSpaceState.Idle
    }

    private fun buildState(
        accounts: List<BackendAccountEntity>,
        statusRows: List<StatusAggregateRow>,
        accountRows: List<AccountUploadedRow>,
        reclaimableFiles: List<FileRecordEntity>,
        isPaused: Boolean,
        wifiOnly: Boolean,
        scheduleMode: UploadScheduleMode,
        startHour: Int,
        endHour: Int,
    ): DashboardUiState {
        val byStatus = statusRows.associateBy { it.status }
        val uploadedRow = byStatus[FileStatus.UPLOADED]
        val pendingRow = byStatus[FileStatus.PENDING]
        val uploadingRow = byStatus[FileStatus.UPLOADING]
        val failedRow = byStatus[FileStatus.FAILED]

        val uploadedCount = uploadedRow?.fileCount ?: 0
        val uploadedBytesSum = uploadedRow?.totalBytes ?: 0L
        val pending = (pendingRow?.fileCount ?: 0) + (uploadingRow?.fileCount ?: 0)
        val pendingBytes = ((pendingRow?.totalBytes ?: 0L) - (pendingRow?.uploadedBytes ?: 0L)).coerceAtLeast(0L) +
            ((uploadingRow?.totalBytes ?: 0L) - (uploadingRow?.uploadedBytes ?: 0L)).coerceAtLeast(0L)
        val failed = failedRow?.fileCount ?: 0
        val failedBytes = failedRow?.totalBytes ?: 0L
        val reclaimable = reclaimableFiles.sumOf { it.sizeBytes }
        val accountsById = accounts.associateBy { it.id }
        val uploadedByAccountId = accountRows.mapNotNull { row ->
            row.accountId?.let { it to row }
        }.toMap()

        val perAccountAppBytes = accounts.associate { account ->
            val filesSum = uploadedByAccountId[account.id]?.totalBytes ?: 0L
            account.id to maxOf(account.appUsedBytes, filesSum)
        }
        val totalAppStored = maxOf(
            uploadedBytesSum,
            perAccountAppBytes.values.sum(),
        )

        val accountBreakdowns = accounts.map { account ->
            val appBytes = perAccountAppBytes[account.id] ?: 0L
            val fraction = if (totalAppStored > 0L) (appBytes.toFloat() / totalAppStored.toFloat()).coerceIn(0f, 1f) else 0f
            AccountBreakdownItem(
                account = account,
                appStoredBytes = appBytes,
                shareFraction = fraction,
            )
        }

        val backendSummaries = BackendType.entries
            .filter { it != BackendType.FAKE || accounts.any { acc -> acc.backendType == BackendType.FAKE } }
            .map { type ->
                val matchingAccounts = accounts.filter { it.backendType == type }
                val matchingRows = accountRows.filter { accountsById[it.accountId]?.backendType == type }
                val trackedBytes = maxOf(
                    matchingAccounts.sumOf { it.appUsedBytes },
                    matchingRows.sumOf { it.totalBytes },
                )
                BackendUsageSummary(
                    backendType = type,
                    accountCount = matchingAccounts.size,
                    appUploadedBytes = trackedBytes,
                    realUsedBytes = matchingAccounts.sumOf { it.usedBytes },
                    fileCount = matchingRows.sumOf { it.fileCount },
                )
            }

        return DashboardUiState(
            accounts = accounts,
            drivePoolSummary = hybridStorageRouter.computeDrivePoolSummary(accounts),
            accountBreakdowns = accountBreakdowns,
            backendSummaries = backendSummaries,
            totalUploadedBytes = totalAppStored,
            uploadedCount = uploadedCount,
            pendingCount = pending,
            pendingBytes = pendingBytes,
            failedCount = failed,
            failedBytes = failedBytes,
            isPaused = isPaused,
            wifiOnly = wifiOnly,
            uploadScheduleMode = scheduleMode,
            uploadWindowStartHour = startHour,
            uploadWindowEndHour = endHour,
            reclaimableBytes = reclaimable,
            reclaimableFiles = reclaimableFiles,
        )
    }
}
