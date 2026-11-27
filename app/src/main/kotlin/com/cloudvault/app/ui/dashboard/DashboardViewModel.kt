package com.cloudvault.app.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cloudvault.app.data.local.dao.BackendAccountDao
import com.cloudvault.app.data.local.dao.FileRecordDao
import com.cloudvault.app.data.local.entity.BackendAccountEntity
import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.domain.model.FileStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

data class DashboardUiState(
    val accounts: List<BackendAccountEntity> = emptyList(),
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
        return DashboardUiState(
            accounts = accounts,
            totalUploadedBytes = uploaded.sumOf { it.sizeBytes },
            uploadedCount = uploaded.size,
            pendingCount = pending,
            failedCount = failed,
            reclaimableBytes = reclaimable,
        )
    }
}

