package com.cloudvault.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cloudvault.app.data.preferences.AppPreferences
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

sealed interface LaunchDestination {
    data object Loading : LaunchDestination
    data object Onboarding : LaunchDestination
    data object MainApp : LaunchDestination
}

@HiltViewModel
class MainViewModel @Inject constructor(
    appPreferences: AppPreferences,
) : ViewModel() {

    val launchDestination: StateFlow<LaunchDestination> = appPreferences.settings
        .map { settings ->
            if (settings.onboardingCompleted) LaunchDestination.MainApp
            else LaunchDestination.Onboarding
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = LaunchDestination.Loading,
        )
}

