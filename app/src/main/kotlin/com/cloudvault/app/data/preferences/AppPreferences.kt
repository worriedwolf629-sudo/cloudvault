package com.cloudvault.app.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.cloudvault.app.domain.model.RoutingStrategy
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

data class UserSettings(
    val onboardingCompleted: Boolean = false,
    val routingStrategy: RoutingStrategy = RoutingStrategy.PRIORITY,
    val wifiOnly: Boolean = true,
    val chargingOnly: Boolean = false,
    val pauseAllUploads: Boolean = false,
    val strictDeleteVerification: Boolean = false,
    val encryptionPlaceholderEnabled: Boolean = false,
    val phoneStorageTier: String = "128 GB",
    val preferredSources: Set<String> = setOf("Camera", "WhatsApp"),
    val preferredBackendChoice: String = BackendPreferenceChoice.BOTH.name,
    val customGoogleClientId: String = "",
)

@Singleton
class AppPreferences @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {
    private object Keys {
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val ROUTING_STRATEGY = stringPreferencesKey("routing_strategy")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only")
        val CHARGING_ONLY = booleanPreferencesKey("charging_only")
        val PAUSE_ALL_UPLOADS = booleanPreferencesKey("pause_all_uploads")
        val STRICT_DELETE_VERIFICATION = booleanPreferencesKey("strict_delete_verification")
        val ENCRYPTION_PLACEHOLDER = booleanPreferencesKey("encryption_placeholder_enabled")
        val PHONE_STORAGE_TIER = stringPreferencesKey("phone_storage_tier")
        val PREFERRED_SOURCES = stringPreferencesKey("preferred_sources")
        val PREFERRED_BACKEND_CHOICE = stringPreferencesKey("preferred_backend_choice")
        val CUSTOM_GOOGLE_CLIENT_ID = stringPreferencesKey("custom_google_client_id")
    }

    val settings: Flow<UserSettings> = dataStore.data.map { prefs ->
        val strategyName = prefs[Keys.ROUTING_STRATEGY] ?: RoutingStrategy.PRIORITY.name
        val strategy = runCatching { RoutingStrategy.valueOf(strategyName) }
            .getOrDefault(RoutingStrategy.PRIORITY)
        val sourcesRaw = prefs[Keys.PREFERRED_SOURCES] ?: "Camera,WhatsApp"
        val sources = sourcesRaw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()

        UserSettings(
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
            routingStrategy = strategy,
            wifiOnly = prefs[Keys.WIFI_ONLY] ?: true,
            chargingOnly = prefs[Keys.CHARGING_ONLY] ?: false,
            pauseAllUploads = prefs[Keys.PAUSE_ALL_UPLOADS] ?: false,
            strictDeleteVerification = prefs[Keys.STRICT_DELETE_VERIFICATION] ?: false,
            encryptionPlaceholderEnabled = prefs[Keys.ENCRYPTION_PLACEHOLDER] ?: false,
            phoneStorageTier = prefs[Keys.PHONE_STORAGE_TIER] ?: "128 GB",
            preferredSources = sources,
            preferredBackendChoice = prefs[Keys.PREFERRED_BACKEND_CHOICE]
                ?: BackendPreferenceChoice.BOTH.name,
            customGoogleClientId = prefs[Keys.CUSTOM_GOOGLE_CLIENT_ID] ?: "",
        )
    }

    suspend fun setRoutingStrategy(strategy: RoutingStrategy) {
        dataStore.edit { it[Keys.ROUTING_STRATEGY] = strategy.name }
    }

    suspend fun setWifiOnly(enabled: Boolean) {
        dataStore.edit { it[Keys.WIFI_ONLY] = enabled }
    }

    suspend fun setChargingOnly(enabled: Boolean) {
        dataStore.edit { it[Keys.CHARGING_ONLY] = enabled }
    }

    suspend fun setPauseAllUploads(paused: Boolean) {
        dataStore.edit { it[Keys.PAUSE_ALL_UPLOADS] = paused }
    }

    suspend fun setStrictDeleteVerification(enabled: Boolean) {
        dataStore.edit { it[Keys.STRICT_DELETE_VERIFICATION] = enabled }
    }

    suspend fun setEncryptionPlaceholderEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.ENCRYPTION_PLACEHOLDER] = enabled }
    }

    suspend fun setCustomGoogleClientId(clientId: String) {
        dataStore.edit { it[Keys.CUSTOM_GOOGLE_CLIENT_ID] = clientId.trim() }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        dataStore.edit { it[Keys.ONBOARDING_COMPLETED] = completed }
    }

    suspend fun applyOnboardingAnswers(answers: OnboardingAnswers): UserSettings {
        val defaults = OnboardingDefaultsCalculator.calculateDefaults(answers)
        dataStore.edit { prefs ->
            prefs[Keys.PHONE_STORAGE_TIER] = defaults.phoneStorageTier
            prefs[Keys.PREFERRED_SOURCES] = defaults.preferredSources.joinToString(",")
            prefs[Keys.PREFERRED_BACKEND_CHOICE] = defaults.preferredBackendChoice
            prefs[Keys.WIFI_ONLY] = defaults.wifiOnly
            prefs[Keys.CHARGING_ONLY] = defaults.chargingOnly
            prefs[Keys.STRICT_DELETE_VERIFICATION] = defaults.strictDeleteVerification
            prefs[Keys.ENCRYPTION_PLACEHOLDER] = defaults.encryptionPlaceholderEnabled
            prefs[Keys.CUSTOM_GOOGLE_CLIENT_ID] = defaults.customGoogleClientId
            prefs[Keys.ROUTING_STRATEGY] = defaults.routingStrategy.name
            prefs[Keys.ONBOARDING_COMPLETED] = true
        }
        return defaults
    }

    suspend fun skipOnboarding() {
        applyOnboardingAnswers(OnboardingAnswers())
    }
}
