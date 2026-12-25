package com.cloudvault.app.domain.upload

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class UploadSchedulePolicyTest {

    private val utc = ZoneId.of("UTC")

    @Test
    fun overnightWindow_allowsLateNightAndEarlyMorning_blocksDaytime() {
        assertTrue(UploadSchedulePolicy.isWithinWindow(23, 23, 6))
        assertTrue(UploadSchedulePolicy.isWithinWindow(0, 23, 6))
        assertTrue(UploadSchedulePolicy.isWithinWindow(5, 23, 6))
        assertFalse(UploadSchedulePolicy.isWithinWindow(6, 23, 6))
        assertFalse(UploadSchedulePolicy.isWithinWindow(14, 23, 6))
        assertFalse(UploadSchedulePolicy.isWithinWindow(22, 23, 6))
    }

    @Test
    fun daytimeWindow_andSameHourAllDay() {
        assertTrue(UploadSchedulePolicy.isWithinWindow(9, 9, 17))
        assertTrue(UploadSchedulePolicy.isWithinWindow(16, 9, 17))
        assertFalse(UploadSchedulePolicy.isWithinWindow(17, 9, 17))
        assertFalse(UploadSchedulePolicy.isWithinWindow(8, 9, 17))
        assertTrue(UploadSchedulePolicy.isWithinWindow(12, 5, 5))
    }

    @Test
    fun delayUntilNextWindowMs_computesExactDelayOutsideWindow() {
        // 20:00 UTC with window 23:00 -> 06:00 => exactly 3 hours
        val at20 = ZonedDateTime.of(2026, 12, 26, 20, 0, 0, 0, utc).toInstant().toEpochMilli()
        assertEquals(3L * 3600L * 1000L, UploadSchedulePolicy.delayUntilNextWindowMs(at20, 23, 6, utc))

        // 02:00 UTC is inside 23:00 -> 06:00 => 0 ms
        val at02 = ZonedDateTime.of(2026, 12, 26, 2, 0, 0, 0, utc).toInstant().toEpochMilli()
        assertEquals(0L, UploadSchedulePolicy.delayUntilNextWindowMs(at02, 23, 6, utc))

        // 18:00 UTC with daytime window 09:00 -> 17:00 => 15 hours until next day 09:00
        val at18 = ZonedDateTime.of(2026, 12, 26, 18, 0, 0, 0, utc).toInstant().toEpochMilli()
        assertEquals(15L * 3600L * 1000L, UploadSchedulePolicy.delayUntilNextWindowMs(at18, 9, 17, utc))
    }

    @Test
    fun manualOnly_neverAutoAllows_andFormatWindowIsReadable() {
        val now = ZonedDateTime.of(2026, 12, 26, 23, 30, 0, 0, utc).toInstant().toEpochMilli()
        assertFalse(UploadSchedulePolicy.isAutoUploadAllowedNow(UploadScheduleMode.MANUAL_ONLY, 23, 6, now, utc))
        assertTrue(UploadSchedulePolicy.isAutoUploadAllowedNow(UploadScheduleMode.ALWAYS, 23, 6, now, utc))
        assertTrue(UploadSchedulePolicy.isAutoUploadAllowedNow(UploadScheduleMode.NIGHT_ONLY, 23, 6, now, utc))
        assertEquals("11:00 PM – 6:00 AM", UploadSchedulePolicy.formatWindow(23, 6))
        assertEquals("12:00 AM", UploadSchedulePolicy.formatHour(0))
        assertEquals("12:00 PM", UploadSchedulePolicy.formatHour(12))
    }
}
