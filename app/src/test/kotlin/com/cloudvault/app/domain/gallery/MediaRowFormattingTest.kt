package com.cloudvault.app.domain.gallery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class MediaRowFormattingTest {

    @Test
    fun formatDateHeader_producesRelativeAndShortDates() {
        val zone = ZoneId.of("UTC")
        val today = LocalDate.of(2026, 12, 28)
        val nowMs = today.atTime(15, 0).atZone(zone).toInstant().toEpochMilli()

        assertEquals("Today", MediaRowFormatting.formatDateHeader(nowMs - 2 * 3_600_000L, nowMs, zone))
        assertEquals("Yesterday", MediaRowFormatting.formatDateHeader(today.minusDays(1).atTime(10, 0).atZone(zone).toInstant().toEpochMilli(), nowMs, zone))
        assertEquals("Thu, Dec 24", MediaRowFormatting.formatDateHeader(LocalDate.of(2026, 12, 24).atTime(12, 0).atZone(zone).toInstant().toEpochMilli(), nowMs, zone))
        assertEquals("Sun, Dec 21, 2025", MediaRowFormatting.formatDateHeader(LocalDate.of(2025, 12, 21).atTime(12, 0).atZone(zone).toInstant().toEpochMilli(), nowMs, zone))
    }

    @Test
    fun formatSmartTimestamp_andDuration_andCleanTitle() {
        val zone = ZoneId.of("UTC")
        val nowMs = LocalDate.of(2026, 12, 28).atTime(15, 0).atZone(zone).toInstant().toEpochMilli()

        assertEquals("Just now", MediaRowFormatting.formatSmartTimestamp(nowMs - 30_000L, nowMs, zone))
        assertEquals("3 hours ago", MediaRowFormatting.formatSmartTimestamp(nowMs - 3 * 3_600_000L, nowMs, zone))
        assertEquals("4 days ago", MediaRowFormatting.formatSmartTimestamp(nowMs - 4 * 86_400_000L, nowMs, zone))
        assertEquals("Dec 10", MediaRowFormatting.formatSmartTimestamp(LocalDate.of(2026, 12, 10).atTime(9, 0).atZone(zone).toInstant().toEpochMilli(), nowMs, zone))

        assertEquals("3:42", MediaRowFormatting.formatDurationMs(222_000L))
        assertEquals("1:04:12", MediaRowFormatting.formatDurationMs(3_852_000L))
        assertEquals("My Lecture Note", MediaRowFormatting.cleanTrackTitle("My_Lecture_Note.m4a"))
    }

    @Test
    fun pagedQuery_allDefaultsToDocumentsOnly() {
        val q = AlbumGrouping.buildPagedQuery(filter = FileCategoryFilter.ALL)
        assertTrue(q.sql.contains("category = 'DOCUMENT'"))
        assertTrue(MediaRowFormatting.isVoiceNotePath("WhatsApp Audio", null, "PTT-2026.opus"))
        assertFalse(MediaRowFormatting.isVoiceNotePath("Music", null, "song.mp3"))
    }
}
