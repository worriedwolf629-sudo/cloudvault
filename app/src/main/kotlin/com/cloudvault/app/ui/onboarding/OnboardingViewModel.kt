package com.cloudvault.app.ui.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cloudvault.app.data.preferences.AppPreferences
import com.cloudvault.app.data.preferences.BackendPreferenceChoice
import com.cloudvault.app.data.preferences.OnboardingAnswers
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val appPreferences: AppPreferences,
) : ViewModel() {

    private val _answers = MutableStateFlow(OnboardingAnswers())
    val answers: StateFlow<OnboardingAnswers> = _answers.asStateFlow()

    fun selectStorageTier(tier: String) {
        _answers.update { it.copy(phoneStorageTier = tier) }
    }

    fun toggleSource(source: String) {
        _answers.update { current ->
            val updated = current.preferredSources.toMutableSet()
            if (!updated.add(source) && updated.size > 1) {
                updated.remove(source)
            }
            current.copy(preferredSources = updated)
        }
    }

    fun selectBackendChoice(choice: BackendPreferenceChoice) {
        _answers.update { it.copy(backendChoice = choice) }
    }

    fun setWifiOnly(enabled: Boolean) {
        _answers.update { it.copy(wifiOnly = enabled) }
    }

    fun setChargingOnly(enabled: Boolean) {
        _answers.update { it.copy(chargingOnly = enabled) }
    }

    fun setEncryptionPlaceholder(enabled: Boolean) {
        _answers.update { it.copy(encryptionPlaceholderEnabled = enabled) }
    }

    fun setCustomGoogleClientId(clientId: String) {
        _answers.update { it.copy(customGoogleClientId = clientId) }
    }

    fun finishOnboarding() {
        viewModelScope.launch {
            appPreferences.applyOnboardingAnswers(_answers.value)
        }
    }

    fun skipOnboarding() {
        viewModelScope.launch {
            appPreferences.skipOnboarding()
        }
    }
}

