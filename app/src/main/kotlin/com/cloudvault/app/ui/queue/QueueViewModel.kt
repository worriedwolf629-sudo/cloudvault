package com.cloudvault.app.ui.queue

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cloudvault.app.data.local.dao.FileRecordDao
import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.data.media.MediaStoreObserverManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class QueueUiState(
    val records: List<FileRecordEntity> = emptyList(),
)

@HiltViewModel
class QueueViewModel @Inject constructor(
    private val fileRecordDao: FileRecordDao,
    private val mediaStoreObserverManager: MediaStoreObserverManager,
) : ViewModel() {

    val uiState: StateFlow<QueueUiState> = fileRecordDao.observeAll()
        .map { QueueUiState(records = it) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = QueueUiState(),
        )

    fun retryRecord(id: Long) {
        viewModelScope.launch {
            fileRecordDao.resetToPending(id)
        }
    }

    fun scanNow() {
        mediaStoreObserverManager.triggerImmediateScan()
    }
}
