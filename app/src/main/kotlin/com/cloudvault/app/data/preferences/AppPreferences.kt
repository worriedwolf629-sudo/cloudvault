package com.cloudvault.app.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.cloudvault.app.domain.model.RoutingStrategy
import com.cloudvault.app.domain.upload.UploadScheduleMode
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
    val encryptionPlaceholderEnabled: Boolean = true,
    val phoneStorageTier: String = "128 GB",
    val preferredSources: Set<String> = setOf("Camera", "WhatsApp"),
    val preferredBackendChoice: String = BackendPreferenceChoice.BOTH.name,
    val customGoogleClientId: String = "",
    val customGoogleClientSecretEncrypted: String = "",
    val customTelegramApiId: Int = 0,
    val customTelegramApiHashEncrypted: String = "",
    val tieredThresholdMb: Int = 50,
    val driveOverflowPercent: Int = 90,
    val maxConcurrentUploads: Int = 2,
    val uploadThumbnailsToCloud: Boolean = true,
    val autoSnapshotEnabled: Boolean = true,
    val lastSnapshotAtMillis: Long = 0L,
    val lastSnapshotRemoteRef: String = "",
    val timelineGrouping: String = "DAY",
    val uploadScheduleMode: UploadScheduleMode = UploadScheduleMode.ALWAYS,
    val uploadWindowStartHour: Int = 23,
    val uploadWindowEndHour: Int = 6,
    val autoQueueNewFiles: Boolean = true,
    val vaultKdfSaltB64: String = "",
    val lastMediaScanSeconds: Long = 0L,
    val audioCacheMaxMb: Int = 200,
    val intelligentClassificationMode: String = "OFF",
    val autoSyncFoldersOnly: Boolean = false,
    val customGeminiApiKeyEncrypted: String = "",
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
        val CUSTOM_GOOGLE_CLIENT_SECRET_ENC = stringPreferencesKey("custom_google_client_secret_enc")
        val CUSTOM_TELEGRAM_API_ID = intPreferencesKey("custom_telegram_api_id")
        val CUSTOM_TELEGRAM_API_HASH_ENC = stringPreferencesKey("custom_telegram_api_hash_enc")
        val TIERED_THRESHOLD_MB = intPreferencesKey("tiered_threshold_mb")
        val DRIVE_OVERFLOW_PERCENT = intPreferencesKey("drive_overflow_percent")
        val MAX_CONCURRENT_UPLOADS = intPreferencesKey("max_concurrent_uploads")
        val UPLOAD_THUMBNAILS_TO_CLOUD = booleanPreferencesKey("upload_thumbnails_to_cloud")
        val AUTO_SNAPSHOT_ENABLED = booleanPreferencesKey("auto_snapshot_enabled")
        val LAST_SNAPSHOT_AT = longPreferencesKey("last_snapshot_at_millis")
        val LAST_SNAPSHOT_REMOTE_REF = stringPreferencesKey("last_snapshot_remote_ref")
        val TIMELINE_GROUPING = stringPreferencesKey("timeline_grouping")
        val UPLOAD_SCHEDULE_MODE = stringPreferencesKey("upload_schedule_mode")
        val UPLOAD_WINDOW_START_HOUR = intPreferencesKey("upload_window_start_hour")
        val UPLOAD_WINDOW_END_HOUR = intPreferencesKey("upload_window_end_hour")
        val AUTO_QUEUE_NEW_FILES = booleanPreferencesKey("auto_queue_new_files")
        val AUTO_QUEUE_MIGRATED_V2 = booleanPreferencesKey("auto_queue_migrated_v2")
        val LARGE_FILES_APPROVAL_MIGRATED_V1 = booleanPreferencesKey("large_files_approval_migrated_v1")
        val VAULT_KDF_SALT_B64 = stringPreferencesKey("vault_kdf_salt_b64")
        val LAST_MEDIA_SCAN_SECONDS = longPreferencesKey("last_media_scan_seconds")
        val AUDIO_CACHE_MAX_MB = intPreferencesKey("audio_cache_max_mb")
        val INTELLIGENT_CLASSIFICATION_MODE = stringPreferencesKey("intelligent_classification_mode")
        val AUTO_SYNC_FOLDERS_ONLY = booleanPreferencesKey("auto_sync_folders_only")
        val CUSTOM_GEMINI_API_KEY_ENC = stringPreferencesKey("custom_gemini_api_key_enc")
    }

    val settings: Flow<UserSettings> = dataStore.data.map { prefs ->
        val strategyName = prefs[Keys.ROUTING_STRATEGY] ?: RoutingStrategy.PRIORITY.name
        val strategy = runCatching { RoutingStrategy.valueOf(strategyName) }
            .getOrDefault(RoutingStrategy.PRIORITY)
        val sourcesRaw = prefs[Keys.PREFERRED_SOURCES] ?: "Camera,WhatsApp"
        val sources = sourcesRaw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val scheduleRaw = prefs[Keys.UPLOAD_SCHEDULE_MODE] ?: UploadScheduleMode.ALWAYS.name
        val scheduleMode = runCatching { UploadScheduleMode.valueOf(scheduleRaw) }
            .getOrDefault(UploadScheduleMode.ALWAYS)

        UserSettings(
            onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: false,
            routingStrategy = strategy,
            wifiOnly = prefs[Keys.WIFI_ONLY] ?: true,
            chargingOnly = prefs[Keys.CHARGING_ONLY] ?: false,
            pauseAllUploads = prefs[Keys.PAUSE_ALL_UPLOADS] ?: false,
            strictDeleteVerification = prefs[Keys.STRICT_DELETE_VERIFICATION] ?: false,
            encryptionPlaceholderEnabled = true,
            phoneStorageTier = prefs[Keys.PHONE_STORAGE_TIER] ?: "128 GB",
            preferredSources = sources,
            preferredBackendChoice = prefs[Keys.PREFERRED_BACKEND_CHOICE]
                ?: BackendPreferenceChoice.BOTH.name,
            customGoogleClientId = prefs[Keys.CUSTOM_GOOGLE_CLIENT_ID] ?: "",
            customGoogleClientSecretEncrypted = prefs[Keys.CUSTOM_GOOGLE_CLIENT_SECRET_ENC] ?: "",
            customTelegramApiId = prefs[Keys.CUSTOM_TELEGRAM_API_ID] ?: 0,
            customTelegramApiHashEncrypted = prefs[Keys.CUSTOM_TELEGRAM_API_HASH_ENC] ?: "",
            tieredThresholdMb = (prefs[Keys.TIERED_THRESHOLD_MB] ?: 50).coerceIn(1, 2000),
            driveOverflowPercent = (prefs[Keys.DRIVE_OVERFLOW_PERCENT] ?: 90).coerceIn(50, 99),
            maxConcurrentUploads = (prefs[Keys.MAX_CONCURRENT_UPLOADS] ?: 2).coerceIn(1, 2),
            uploadThumbnailsToCloud = prefs[Keys.UPLOAD_THUMBNAILS_TO_CLOUD] ?: true,
            autoSnapshotEnabled = prefs[Keys.AUTO_SNAPSHOT_ENABLED] ?: true,
            lastSnapshotAtMillis = prefs[Keys.LAST_SNAPSHOT_AT] ?: 0L,
            lastSnapshotRemoteRef = prefs[Keys.LAST_SNAPSHOT_REMOTE_REF] ?: "",
            timelineGrouping = prefs[Keys.TIMELINE_GROUPING] ?: "DAY",
            uploadScheduleMode = scheduleMode,
            uploadWindowStartHour = (prefs[Keys.UPLOAD_WINDOW_START_HOUR] ?: 23).coerceIn(0, 23),
            uploadWindowEndHour = (prefs[Keys.UPLOAD_WINDOW_END_HOUR] ?: 6).coerceIn(0, 23),
            autoQueueNewFiles = true,
            vaultKdfSaltB64 = prefs[Keys.VAULT_KDF_SALT_B64] ?: "",
            lastMediaScanSeconds = prefs[Keys.LAST_MEDIA_SCAN_SECONDS] ?: 0L,
            audioCacheMaxMb = (prefs[Keys.AUDIO_CACHE_MAX_MB] ?: 200).coerceIn(50, 1000),
            intelligentClassificationMode = prefs[Keys.INTELLIGENT_CLASSIFICATION_MODE] ?: "OFF",
            autoSyncFoldersOnly = false,
            customGeminiApiKeyEncrypted = prefs[Keys.CUSTOM_GEMINI_API_KEY_ENC] ?: "",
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
        dataStore.edit { it[Keys.ENCRYPTION_PLACEHOLDER] = true }
    }

    suspend fun setCustomGoogleClientId(clientId: String) {
        dataStore.edit { it[Keys.CUSTOM_GOOGLE_CLIENT_ID] = clientId.trim() }
    }

    suspend fun setCustomGoogleClientSecretEncrypted(encryptedSecret: String) {
        dataStore.edit { it[Keys.CUSTOM_GOOGLE_CLIENT_SECRET_ENC] = encryptedSecret }
    }

    suspend fun setCustomTelegramCredentials(apiId: Int, encryptedApiHash: String) {
        dataStore.edit {
            it[Keys.CUSTOM_TELEGRAM_API_ID] = apiId
            it[Keys.CUSTOM_TELEGRAM_API_HASH_ENC] = encryptedApiHash
        }
    }

    suspend fun setTieredThresholdMb(mb: Int) {
        dataStore.edit { it[Keys.TIERED_THRESHOLD_MB] = mb.coerceIn(1, 2000) }
    }

    suspend fun setDriveOverflowPercent(percent: Int) {
        dataStore.edit { it[Keys.DRIVE_OVERFLOW_PERCENT] = percent.coerceIn(50, 99) }
    }

    suspend fun setMaxConcurrentUploads(count: Int) {
        dataStore.edit { it[Keys.MAX_CONCURRENT_UPLOADS] = count.coerceIn(1, 2) }
    }

    suspend fun setUploadThumbnailsToCloud(enabled: Boolean) {
        dataStore.edit { it[Keys.UPLOAD_THUMBNAILS_TO_CLOUD] = enabled }
    }

    suspend fun setAutoSnapshotEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.AUTO_SNAPSHOT_ENABLED] = enabled }
    }

    suspend fun recordSnapshot(timestampMillis: Long, remoteRef: String) {
        dataStore.edit {
            it[Keys.LAST_SNAPSHOT_AT] = timestampMillis
            it[Keys.LAST_SNAPSHOT_REMOTE_REF] = remoteRef
        }
    }

    suspend fun setTimelineGrouping(grouping: String) {
        dataStore.edit { it[Keys.TIMELINE_GROUPING] = if (grouping == "MONTH") "MONTH" else "DAY" }
    }

    suspend fun setUploadScheduleMode(mode: UploadScheduleMode) {
        dataStore.edit { it[Keys.UPLOAD_SCHEDULE_MODE] = mode.name }
    }

    suspend fun setUploadWindow(startHour: Int, endHour: Int) {
        dataStore.edit {
            it[Keys.UPLOAD_WINDOW_START_HOUR] = ((startHour % 24) + 24) % 24
            it[Keys.UPLOAD_WINDOW_END_HOUR] = ((endHour % 24) + 24) % 24
        }
    }

    suspend fun setAutoQueueNewFiles(enabled: Boolean) {
        dataStore.edit {
            it[Keys.AUTO_QUEUE_NEW_FILES] = true
            it[Keys.AUTO_QUEUE_MIGRATED_V2] = true
        }
    }

    /**
     * One-time upgrade migration so installs created when auto-queue defaulted to OFF
     * automatically start queueing new photos, videos, audio, and downloads without
     * overriding any manual choice the user makes afterwards.
     */
    suspend fun ensureAutoQueueDefaultEnabledOnce() {
        dataStore.edit { prefs ->
            if (prefs[Keys.AUTO_QUEUE_MIGRATED_V2] != true) {
                prefs[Keys.AUTO_QUEUE_NEW_FILES] = true
                prefs[Keys.AUTO_SYNC_FOLDERS_ONLY] = false
                prefs[Keys.AUTO_QUEUE_MIGRATED_V2] = true
            }
        }
    }

    /**
     * Returns true exactly once per install so already-queued >1 GB files from older builds
     * are pulled out into the approval prompt without interfering with future manual approvals.
     */
    suspend fun consumeLargeFilesApprovalMigrationOnce(): Boolean {
        var shouldRun = false
        dataStore.edit { prefs ->
            if (prefs[Keys.LARGE_FILES_APPROVAL_MIGRATED_V1] != true) {
                prefs[Keys.LARGE_FILES_APPROVAL_MIGRATED_V1] = true
                shouldRun = true
            }
        }
        return shouldRun
    }

    suspend fun setVaultKdfSaltB64(saltB64: String) {
        dataStore.edit { it[Keys.VAULT_KDF_SALT_B64] = saltB64.trim() }
    }

    suspend fun setLastMediaScanSeconds(seconds: Long) {
        dataStore.edit { it[Keys.LAST_MEDIA_SCAN_SECONDS] = seconds.coerceAtLeast(0L) }
    }

    suspend fun setAudioCacheMaxMb(mb: Int) {
        dataStore.edit { it[Keys.AUDIO_CACHE_MAX_MB] = mb.coerceIn(50, 1000) }
    }

    suspend fun setIntelligentClassificationMode(mode: String) {
        dataStore.edit { it[Keys.INTELLIGENT_CLASSIFICATION_MODE] = mode }
    }

    suspend fun setAutoSyncFoldersOnly(enabled: Boolean) {
        dataStore.edit {
            it[Keys.AUTO_SYNC_FOLDERS_ONLY] = false
            it[Keys.AUTO_QUEUE_MIGRATED_V2] = true
        }
    }

    suspend fun setCustomGeminiApiKeyEncrypted(encryptedKey: String) {
        dataStore.edit { it[Keys.CUSTOM_GEMINI_API_KEY_ENC] = encryptedKey }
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
            prefs[Keys.ENCRYPTION_PLACEHOLDER] = true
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
