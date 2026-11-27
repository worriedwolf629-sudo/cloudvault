package com.cloudvault.app.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cloudvault.app.data.local.dao.BackendAccountDao
import com.cloudvault.app.data.local.dao.FileRecordDao
import com.cloudvault.app.data.local.entity.BackendAccountEntity
import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.domain.model.BackendType
import com.cloudvault.app.domain.model.FileStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

data class BackendUsageSummary(
    val backendType: BackendType,
    val accountCount: Int,
    val appUploadedBytes: Long,
    val fileCount: Int,
)

data class DashboardUiState(
    val accounts: List<BackendAccountEntity> = emptyList(),
    val backendSummaries: List<BackendUsageSummary> = emptyList(),
    val totalUploadedBytes: Long = 0L,
    val uploadedCount: Int = 0,
    val pendingCount: Int = 0,
    val failedCount: Int = 0,
    val reclaimableBytes: Long = 0L,
)

@HiltViewModel
class DashboardViewModel @Inject constructor(
    backendAccountDao: BackendAccountDao,
    fileRecordDao: FileRecordDao,
) : ViewModel() {

    val uiState: StateFlow<DashboardUiState> = combine(
        backendAccountDao.observeAll(),
        fileRecordDao.observeAll(),
    ) { accounts, files ->
        buildState(accounts, files)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DashboardUiState(),
    )

    private fun buildState(
        accounts: List<BackendAccountEntity>,
        files: List<FileRecordEntity>,
    ): DashboardUiState {
        val uploaded = files.filter { it.status == FileStatus.UPLOADED }
        val pending = files.count { it.status == FileStatus.PENDING || it.status == FileStatus.UPLOADING }
        val failed = files.count { it.status == FileStatus.FAILED }
        val reclaimable = uploaded.filter { !it.localDeleted }.sumOf { it.sizeBytes }
        val accountsById = accounts.associateBy { it.id }

        val backendSummaries = BackendType.entries
            .filter { it != BackendType.FAKE || accounts.any { acc -> acc.backendType == BackendType.FAKE } }
            .map { type ->
                val matchingAccounts = accounts.filter { it.backendType == type }
                val matchingFiles = uploaded.filter { accountsById[it.targetAccountId]?.backendType == type }
                val trackedBytes = maxOf(
                    matchingAccounts.sumOf { it.appUsedBytes },
                    matchingFiles.sumOf { it.sizeBytes },
                )
                BackendUsageSummary(
                    backendType = type,
                    accountCount = matchingAccounts.size,
                    appUploadedBytes = trackedBytes,
                    fileCount = matchingFiles.size,
                )
            }

        return DashboardUiState(
            accounts = accounts,
            backendSummaries = backendSummaries,
            totalUploadedBytes = uploaded.sumOf { it.sizeBytes },
            uploadedCount = uploaded.size,
            pendingCount = pending,
            failedCount = failed,
            reclaimableBytes = reclaimable,
        )
    }
}
