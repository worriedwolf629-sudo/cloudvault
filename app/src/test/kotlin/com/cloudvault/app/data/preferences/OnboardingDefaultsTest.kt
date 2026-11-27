package com.cloudvault.app.data.preferences

import com.cloudvault.app.domain.model.RoutingStrategy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingDefaultsTest {

    @Test
    fun bothBackends_setsMostFreeSpaceRouting() {
        val defaults = OnboardingDefaultsCalculator.calculateDefaults(
            OnboardingAnswers(
                phoneStorageTier = "256 GB",
                preferredSources = setOf("Camera", "WhatsApp"),
                backendChoice = BackendPreferenceChoice.BOTH,
                wifiOnly = false,
                chargingOnly = true,
                encryptionPlaceholderEnabled = true,
                customGoogleClientId = "  client-123.apps.googleusercontent.com  ",
            ),
        )

        assertTrue(defaults.onboardingCompleted)
        assertEquals(RoutingStrategy.MOST_FREE_SPACE, defaults.routingStrategy)
        assertFalse(defaults.wifiOnly)
        assertTrue(defaults.chargingOnly)
        assertTrue(defaults.encryptionPlaceholderEnabled)
        assertFalse(defaults.strictDeleteVerification)
        assertEquals("client-123.apps.googleusercontent.com", defaults.customGoogleClientId)
    }

    @Test
    fun singleBackendAndSmallPhone_setsPriorityRoutingAndStrictVerification() {
        val defaults = OnboardingDefaultsCalculator.calculateDefaults(
            OnboardingAnswers(
                phoneStorageTier = "64 GB",
                preferredSources = setOf("WhatsApp"),
                backendChoice = BackendPreferenceChoice.TELEGRAM,
                wifiOnly = true,
                chargingOnly = false,
            ),
        )

        assertEquals(RoutingStrategy.PRIORITY, defaults.routingStrategy)
        assertTrue(defaults.strictDeleteVerification)
        assertEquals(setOf("WhatsApp"), defaults.preferredSources)
    }
}

