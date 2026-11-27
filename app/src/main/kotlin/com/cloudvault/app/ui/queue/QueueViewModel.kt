package com.cloudvault.app.ui.queue

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cloudvault.app.data.local.dao.BackendAccountDao
import com.cloudvault.app.data.local.dao.FileRecordDao
import com.cloudvault.app.data.local.entity.BackendAccountEntity
import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.data.media.MediaStoreObserverManager
import com.cloudvault.app.domain.model.FileStatus
import com.cloudvault.app.worker.UploadScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class QueueUiState(
    val records: List<FileRecordEntity> = emptyList(),
    val accountsById: Map<Long, BackendAccountEntity> = emptyMap(),
) {
    val pendingCount: Int get() = records.count { it.status == FileStatus.PENDING }
    val uploadingCount: Int get() = records.count { it.status == FileStatus.UPLOADING }
    val failedCount: Int get() = records.count { it.status == FileStatus.FAILED }
    val uploadedCount: Int get() = records.count { it.status == FileStatus.UPLOADED }
}

@HiltViewModel
class QueueViewModel @Inject constructor(
    private val fileRecordDao: FileRecordDao,
    backendAccountDao: BackendAccountDao,
    private val mediaStoreObserverManager: MediaStoreObserverManager,
    private val uploadScheduler: UploadScheduler,
) : ViewModel() {

    val uiState: StateFlow<QueueUiState> = combine(
        fileRecordDao.observeAll(),
        backendAccountDao.observeAll(),
    ) { records, accounts ->
        QueueUiState(
            records = records,
            accountsById = accounts.associateBy { it.id },
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = QueueUiState(),
    )

    fun retryRecord(id: Long) {
        viewModelScope.launch {
            fileRecordDao.resetToPending(id)
            uploadScheduler.enqueueUploads()
        }
    }

    fun retryAllFailed() {
        viewModelScope.launch {
            uiState.value.records
                .filter { it.status == FileStatus.FAILED }
                .forEach { fileRecordDao.resetToPending(it.id) }
            uploadScheduler.enqueueUploads()
        }
    }

    fun uploadNow() {
        viewModelScope.launch {
            uploadScheduler.enqueueUploads(ignorePause = true)
        }
    }

    fun scanNow() {
        mediaStoreObserverManager.triggerImmediateScan()
    }
}
