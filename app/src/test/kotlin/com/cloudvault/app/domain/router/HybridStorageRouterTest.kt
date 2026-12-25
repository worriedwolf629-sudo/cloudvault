package com.cloudvault.app.domain.router

import com.cloudvault.app.data.local.entity.BackendAccountEntity
import com.cloudvault.app.domain.model.AccountStatus
import com.cloudvault.app.domain.model.BackendType
import com.cloudvault.app.domain.model.RoutingStrategy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class HybridStorageRouterTest {

    private val router = HybridStorageRouter(StorageRouter())
    private val gb = 1024L * 1024L * 1024L
    private val mb = 1024L * 1024L

    private fun drive(
        id: Long,
        usedGb: Double,
        capGb: Long = 14L,
        priority: Int = 0,
        status: AccountStatus = AccountStatus.ACTIVE,
        rateLimitedUntilMillis: Long? = null,
    ) = BackendAccountEntity(
        id = id,
        backendType = BackendType.GOOGLE_DRIVE,
        displayName = "Drive $id",
        accountIdentifier = "d$id@gmail.com",
        priority = priority,
        isEnabled = true,
        isAuthenticated = true,
        usedBytes = (usedGb * gb).toLong(),
        totalBytes = 15L * gb,
        capBytes = capGb * gb,
        status = status,
        rateLimitedUntilMillis = rateLimitedUntilMillis,
    )

    private fun telegram(
        id: Long = 10L,
        status: AccountStatus = AccountStatus.ACTIVE,
        rateLimitedUntilMillis: Long? = null,
    ) = BackendAccountEntity(
        id = id,
        backendType = BackendType.TELEGRAM,
        displayName = "Telegram Vault",
        accountIdentifier = "tg-main",
        priority = 2,
        isEnabled = true,
        isAuthenticated = true,
        totalBytes = Long.MAX_VALUE,
        status = status,
        rateLimitedUntilMillis = rateLimitedUntilMillis,
    )

    @Test
    fun thumbnailsAndMetadata_routeToMostFreeDriveAccount() {
        val accounts = listOf(drive(1, usedGb = 10.0), drive(2, usedGb = 2.0), telegram())

        val thumbDecision = router.selectDestination(
            accounts = accounts,
            request = RoutingRequest("t.webp", "image/webp", 40_000L, isThumbnail = true),
        )
        val metaDecision = router.selectDestination(
            accounts = accounts,
            request = RoutingRequest("snap.enc.json", "application/json", 120_000L, isMetadataBackup = true),
        )

        assertEquals(2L, thumbDecision?.account?.id)
        assertEquals("GDRIVE_POOL", thumbDecision?.primaryProviderLabel)
        assertEquals(2L, metaDecision?.account?.id)
    }

    @Test
    fun standardMediaUnderThreshold_routesToMostFreeDrive() {
        val accounts = listOf(drive(1, usedGb = 6.0), drive(2, usedGb = 1.0), telegram())
        val decision = router.selectDestination(
            accounts = accounts,
            request = RoutingRequest("photo.jpg", "image/jpeg", 12L * mb),
            policy = RoutingPolicyConfig(strategy = RoutingStrategy.SMART_TIERED, tieredThresholdBytes = 50L * mb),
        )
        assertEquals(2L, decision?.account?.id)
        assertEquals("GDRIVE_POOL", decision?.primaryProviderLabel)
    }

    @Test
    fun largeVideoAndRawMedia_routeToTelegram() {
        val accounts = listOf(drive(1, usedGb = 1.0), telegram(10L))

        val bigVideo = router.selectDestination(
            accounts = accounts,
            request = RoutingRequest("holiday_4k.mp4", "video/mp4", 80L * mb),
        )
        val rawDng = router.selectDestination(
            accounts = accounts,
            request = RoutingRequest("IMG_001.DNG", "image/x-adobe-dng", 25L * mb),
        )
        val rawCr2 = router.selectDestination(
            accounts = accounts,
            request = RoutingRequest("shot.cr2", "application/octet-stream", 15L * mb),
        )

        assertEquals(10L, bigVideo?.account?.id)
        assertEquals("TELEGRAM", bigVideo?.primaryProviderLabel)
        assertEquals(10L, rawDng?.account?.id)
        assertEquals(10L, rawCr2?.account?.id)
    }

    @Test
    fun drivePoolAtOrAboveOverflowThreshold_overflowsToTelegram() {
        val accounts = listOf(drive(1, usedGb = 13.0, capGb = 14L), drive(2, usedGb = 12.8, capGb = 14L), telegram(10L))
        val pool = router.computeDrivePoolSummary(accounts)
        assertEquals(2, pool.accountCount)
        assertEquals(true, pool.utilizationRatio >= 0.90)

        val decision = router.selectDestination(
            accounts = accounts,
            request = RoutingRequest("small.jpg", "image/jpeg", 2L * mb),
            policy = RoutingPolicyConfig(strategy = RoutingStrategy.SMART_TIERED, driveOverflowRatio = 0.90),
        )
        assertEquals(10L, decision?.account?.id)
        assertEquals("TELEGRAM", decision?.primaryProviderLabel)
    }

    @Test
    fun skipsAuthExpiredAndActiveRateLimited_andReenablesExpiredRateLimit() {
        val now = 1_000_000L
        val accounts = listOf(
            drive(1, usedGb = 0.0, status = AccountStatus.AUTH_EXPIRED),
            drive(2, usedGb = 0.5, status = AccountStatus.RATE_LIMITED, rateLimitedUntilMillis = now + 60_000L),
            drive(3, usedGb = 2.0, status = AccountStatus.RATE_LIMITED, rateLimitedUntilMillis = now - 1_000L),
        )

        val decision = router.selectDestination(
            accounts = accounts,
            request = RoutingRequest("ok.jpg", "image/jpeg", 5L * mb),
            policy = RoutingPolicyConfig(nowMillis = now),
        )
        assertEquals(3L, decision?.account?.id)

        val noneLeft = router.selectDestination(
            accounts = accounts.take(2),
            request = RoutingRequest("ok.jpg", "image/jpeg", 5L * mb),
            policy = RoutingPolicyConfig(nowMillis = now),
        )
        assertNull(noneLeft)
    }

    @Test
    fun fallsBackToDriveWhenTelegramUnavailable_andHonorsFolderOverride() {
        val accounts = listOf(drive(1, usedGb = 1.0))
        val fallback = router.selectDestination(
            accounts = accounts,
            request = RoutingRequest("large.mp4", "video/mp4", 200L * mb),
        )
        assertNotNull(fallback)
        assertEquals(1L, fallback?.account?.id)

        val withTelegram = listOf(drive(1, usedGb = 1.0), telegram(10L))
        val overridden = router.selectDestination(
            accounts = withTelegram,
            request = RoutingRequest(
                fileName = "wa_photo.jpg",
                mimeType = "image/jpeg",
                fileSizeBytes = 1L * mb,
                preferredBackendType = BackendType.TELEGRAM,
            ),
        )
        assertEquals(10L, overridden?.account?.id)
    }
}
