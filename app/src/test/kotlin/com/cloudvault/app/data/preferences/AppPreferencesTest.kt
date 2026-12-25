package com.cloudvault.app.data.preferences

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.cloudvault.app.domain.model.RoutingStrategy
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class AppPreferencesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun createPrefs(scope: TestScope): AppPreferences {
        val file = tempFolder.newFile("test_prefs.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { file },
        )
        return AppPreferences(dataStore)
    }

    @Test
    fun firstLaunch_onboardingCompletedIsFalseUntilAppliedOrSkipped() = runTest {
        val dsScope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val prefs = createPrefs(dsScope)

        val initial = prefs.settings.first()
        assertFalse(initial.onboardingCompleted)

        val applied = prefs.applyOnboardingAnswers(
            OnboardingAnswers(
                phoneStorageTier = "64 GB",
                preferredSources = setOf("Camera", "Documents"),
                backendChoice = BackendPreferenceChoice.BOTH,
                wifiOnly = false,
                chargingOnly = true,
                encryptionPlaceholderEnabled = true,
                customGoogleClientId = "custom-key",
            ),
        )

        assertTrue(applied.onboardingCompleted)
        val persisted = prefs.settings.first()
        assertTrue(persisted.onboardingCompleted)
        assertEquals(RoutingStrategy.MOST_FREE_SPACE, persisted.routingStrategy)
        assertFalse(persisted.wifiOnly)
        assertTrue(persisted.chargingOnly)
        assertTrue(persisted.strictDeleteVerification)
        assertTrue(persisted.encryptionPlaceholderEnabled)
        assertEquals("custom-key", persisted.customGoogleClientId)
        assertEquals(setOf("Camera", "Documents"), persisted.preferredSources)
    }

    @Test
    fun skipOnboarding_marksOnboardingCompleted() = runTest {
        val dsScope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val prefs = createPrefs(dsScope)

        assertFalse(prefs.settings.first().onboardingCompleted)
        prefs.skipOnboarding()
        assertTrue(prefs.settings.first().onboardingCompleted)
    }

    @Test
    fun encryption_isAlwaysOnEvenIfFalseIsRequested() = runTest {
        val dsScope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val prefs = createPrefs(dsScope)

        assertTrue(prefs.settings.first().encryptionPlaceholderEnabled)
        prefs.setEncryptionPlaceholderEnabled(false)
        assertTrue(prefs.settings.first().encryptionPlaceholderEnabled)
    }
}

