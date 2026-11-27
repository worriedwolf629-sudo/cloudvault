package com.cloudvault.app.ui.gallery

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cloudvault.app.data.local.dao.FileRecordDao
import com.cloudvault.app.data.local.entity.FileRecordEntity
import com.cloudvault.app.domain.model.MediaCategory
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

data class GalleryUiState(
    val mediaItems: List<FileRecordEntity> = emptyList(),
)

@HiltViewModel
class GalleryViewModel @Inject constructor(
    fileRecordDao: FileRecordDao,
) : ViewModel() {

    val uiState: StateFlow<GalleryUiState> = fileRecordDao
        .observeByCategories(listOf(MediaCategory.IMAGE, MediaCategory.VIDEO, MediaCategory.AUDIO))
        .map { GalleryUiState(mediaItems = it) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = GalleryUiState(),
        )
}

