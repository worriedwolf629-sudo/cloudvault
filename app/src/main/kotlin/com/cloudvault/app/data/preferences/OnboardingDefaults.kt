package com.cloudvault.app.data.preferences

import com.cloudvault.app.domain.model.RoutingStrategy

enum class BackendPreferenceChoice(val label: String) {
    TELEGRAM("Telegram Private Channel"),
    GOOGLE_DRIVE("Google Drive Accounts"),
    BOTH("Both (Telegram + Google Drive)"),
}

data class OnboardingAnswers(
    val phoneStorageTier: String = "128 GB",
    val preferredSources: Set<String> = setOf("Camera", "WhatsApp"),
    val backendChoice: BackendPreferenceChoice = BackendPreferenceChoice.BOTH,
    val wifiOnly: Boolean = true,
    val chargingOnly: Boolean = false,
    val encryptionPlaceholderEnabled: Boolean = false,
    val customGoogleClientId: String = "",
)

/**
 * Pure mapping from walkthrough answers to initial application defaults.
 */
object OnboardingDefaultsCalculator {

    fun calculateDefaults(answers: OnboardingAnswers): UserSettings {
        val routingStrategy = when (answers.backendChoice) {
            BackendPreferenceChoice.BOTH -> RoutingStrategy.MOST_FREE_SPACE
            BackendPreferenceChoice.TELEGRAM,
            BackendPreferenceChoice.GOOGLE_DRIVE -> RoutingStrategy.PRIORITY
        }

        // Smaller phones benefit from verifying uploads strictly if user wants aggressive space freeing.
        val recommendStrictVerify = answers.phoneStorageTier == "64 GB"

        return UserSettings(
            onboardingCompleted = true,
            routingStrategy = routingStrategy,
            wifiOnly = answers.wifiOnly,
            chargingOnly = answers.chargingOnly,
            pauseAllUploads = false,
            strictDeleteVerification = recommendStrictVerify,
            encryptionPlaceholderEnabled = answers.encryptionPlaceholderEnabled,
            phoneStorageTier = answers.phoneStorageTier,
            preferredSources = answers.preferredSources.ifEmpty { setOf("Camera") },
            preferredBackendChoice = answers.backendChoice.name,
            customGoogleClientId = answers.customGoogleClientId.trim(),
        )
    }
}

