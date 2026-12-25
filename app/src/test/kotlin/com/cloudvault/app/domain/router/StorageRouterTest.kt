package com.cloudvault.app.domain.router

import com.cloudvault.app.data.local.entity.BackendAccountEntity
import com.cloudvault.app.domain.model.BackendType
import com.cloudvault.app.domain.model.RoutingStrategy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StorageRouterTest {

    private val router = StorageRouter()

    private fun account(
        id: Long,
        type: BackendType = BackendType.GOOGLE_DRIVE,
        priority: Int = 0,
        enabled: Boolean = true,
        authenticated: Boolean = true,
        capBytes: Long? = 14L * 1024 * 1024 * 1024,
        usedBytes: Long = 0L,
        totalBytes: Long = 15L * 1024 * 1024 * 1024,
        appUsedBytes: Long = 0L,
    ) = BackendAccountEntity(
        id = id,
        backendType = type,
        displayName = "Account $id",
        accountIdentifier = "acc-$id",
        priority = priority,
        isEnabled = enabled,
        isAuthenticated = authenticated,
        capBytes = capBytes,
        usedBytes = usedBytes,
        totalBytes = totalBytes,
        appUsedBytes = appUsedBytes,
    )

    @Test
    fun priorityRouting_selectsLowestPriorityNumberEligibleAccount() {
        val accounts = listOf(
            account(id = 1, priority = 2, usedBytes = 0L),
            account(id = 2, priority = 0, usedBytes = 1_000L),
            account(id = 3, priority = 1, usedBytes = 0L),
        )

        val selected = router.selectDestination(
            accounts = accounts,
            fileSizeBytes = 500L,
            strategy = RoutingStrategy.PRIORITY,
        )

        assertEquals(2L, selected?.id)
    }

    @Test
    fun priorityRouting_skipsAccountThatWouldExceedCap() {
        val gb = 1024L * 1024 * 1024
        val accounts = listOf(
            account(id = 1, priority = 0, capBytes = 14L * gb, usedBytes = 13L * gb + 900L * 1024 * 1024, totalBytes = 15L * gb),
            account(id = 2, priority = 1, capBytes = 14L * gb, usedBytes = 2L * gb, totalBytes = 15L * gb),
        )

        val selected = router.selectDestination(
            accounts = accounts,
            fileSizeBytes = 200L * 1024 * 1024,
            strategy = RoutingStrategy.PRIORITY,
        )

        assertEquals(2L, selected?.id)
    }

    @Test
    fun mostFreeSpaceRouting_picksAccountWithMostRemainingEffectiveSpace() {
        val gb = 1024L * 1024 * 1024
        val accounts = listOf(
            account(id = 1, priority = 0, capBytes = 14L * gb, usedBytes = 10L * gb, totalBytes = 15L * gb),
            account(id = 2, priority = 1, capBytes = 14L * gb, usedBytes = 3L * gb, totalBytes = 15L * gb),
            account(id = 3, type = BackendType.TELEGRAM, priority = 2, capBytes = null, usedBytes = 50L * gb, totalBytes = Long.MAX_VALUE),
        )

        val selected = router.selectDestination(
            accounts = accounts,
            fileSizeBytes = 100L * 1024 * 1024,
            strategy = RoutingStrategy.MOST_FREE_SPACE,
        )

        assertEquals(3L, selected?.id)
    }

    @Test
    fun mostFreeSpaceRouting_amongCappedAccountsPicksLargestRemainingCap() {
        val gb = 1024L * 1024 * 1024
        val accounts = listOf(
            account(id = 1, priority = 0, capBytes = 10L * gb, usedBytes = 1L * gb, totalBytes = 15L * gb),
            account(id = 2, priority = 1, capBytes = 14L * gb, usedBytes = 2L * gb, totalBytes = 15L * gb),
        )

        val selected = router.selectDestination(
            accounts = accounts,
            fileSizeBytes = 512L * 1024 * 1024,
            strategy = RoutingStrategy.MOST_FREE_SPACE,
        )

        assertEquals(2L, selected?.id)
    }

    @Test
    fun routing_skipsDisabledAndUnauthenticatedAndReturnsNullWhenAllFull() {
        val accounts = listOf(
            account(id = 1, priority = 0, enabled = false, usedBytes = 0L),
            account(id = 2, priority = 1, authenticated = false, usedBytes = 0L),
            account(id = 3, priority = 2, capBytes = 1_000L, usedBytes = 950L, totalBytes = 10_000L),
        )

        val selected = router.selectDestination(
            accounts = accounts,
            fileSizeBytes = 100L,
            strategy = RoutingStrategy.PRIORITY,
        )

        assertNull(selected)
    }

    @Test
    fun routing_respectsAppUsedBytesEvenIfRealUsedBytesLagBehind() {
        val accounts = listOf(
            account(id = 1, priority = 0, capBytes = 1_000L, usedBytes = 200L, appUsedBytes = 950L, totalBytes = 5_000L),
            account(id = 2, priority = 1, capBytes = 1_000L, usedBytes = 200L, appUsedBytes = 200L, totalBytes = 5_000L),
        )

        val selected = router.selectDestination(
            accounts = accounts,
            fileSizeBytes = 100L,
            strategy = RoutingStrategy.PRIORITY,
        )

        assertEquals(2L, selected?.id)
    }

    @Test
    fun tenAccountsAt13GbCap_picksLeastUsedAndRollsOverAt13Gb() {
        val gb = 1024L * 1024 * 1024
        val cap13Gb = 13L * gb
        val accounts = (1L..10L).map { idx ->
            val used = when (idx) {
                1L -> 12L * gb + 950L * 1024 * 1024 // almost full at 13 GB cap
                2L -> 13L * gb                      // full at 13 GB cap
                7L -> 1L * gb                       // least used (12 GB remaining)
                else -> 6L * gb                     // 7 GB remaining
            }
            account(
                id = idx,
                priority = (idx - 1).toInt(),
                capBytes = cap13Gb,
                usedBytes = used,
                totalBytes = 15L * gb,
            )
        }

        // Combined pool cap = 10 * 13 GB = 130 GB
        assertEquals(130L * gb, accounts.sumOf { it.capBytes ?: 0L })

        // Most free space chooses least-used account #7
        val best = router.selectDestination(
            accounts = accounts,
            fileSizeBytes = 100L * 1024 * 1024,
            strategy = RoutingStrategy.MOST_FREE_SPACE,
        )
        assertEquals(7L, best?.id)

        // Priority routing skips #1 (would exceed 13 GB) and #2 (at 13 GB cap) -> picks #3
        val rollover = router.selectDestination(
            accounts = accounts,
            fileSizeBytes = 100L * 1024 * 1024,
            strategy = RoutingStrategy.PRIORITY,
        )
        assertEquals(3L, rollover?.id)
    }
}

