package com.cloudvault.app.domain.screenshots

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenshotClassifierTest {

    @Test
    fun classify_coversAllNineExactCategories() {
        assertEquals(9, ScreenshotCategory.entries.size)
        assertEquals(ScreenshotCategory.FINANCE, ScreenshotClassifier.classify("UPI payment successful ₹450 UTR 12345 PhonePe", "shot1.png"))
        assertEquals(ScreenshotCategory.SHOPPING, ScreenshotClassifier.classify("Flipkart order confirmed M.R.P Rs 999 Add to cart", "shot2.png"))
        assertEquals(ScreenshotCategory.WORK, ScreenshotClassifier.classify("GitHub Pull Request commit stack trace error: NullPointer", "shot3.png"))
        assertEquals(ScreenshotCategory.SOCIAL_MEDIA, ScreenshotClassifier.classify("Instagram followers 1.2K likes views comments reels", "shot4.png"))
        assertEquals(ScreenshotCategory.MESSAGES, ScreenshotClassifier.classify("WhatsApp typing... last seen today unread messages", "shot5.png"))
        assertEquals(ScreenshotCategory.DOCUMENTS, ScreenshotClassifier.classify("Semester Syllabus PDF Roll No 123 Admit Card", "shot6.png"))
        assertEquals(ScreenshotCategory.TRAVEL, ScreenshotClassifier.classify("IRCTC PNR 4521896320 boarding pass Indigo gate 4", "shot7.png"))
        assertEquals(ScreenshotCategory.FOOD, ScreenshotClassifier.classify("Zomato Biryani order delivered Swiggy menu", "shot8.png"))
        assertEquals(ScreenshotCategory.OTHER, ScreenshotClassifier.classify("plain blue sky sunset wallpaper", "Screenshot_2026.png"))
    }

    @Test
    fun isScreenshot_detectsFolderAndFilenameAndRejectsNonImages() {
        assertTrue(ScreenshotClassifier.isScreenshot("Screenshot_20261227.png", "image/png", "Camera", null, null))
        assertTrue(ScreenshotClassifier.isScreenshot("screen_shot_1.jpg", "image/jpeg", "Misc", null, null))
        assertTrue(ScreenshotClassifier.isScreenshot("IMG_1234.jpg", "image/jpeg", "Screenshots", null, null))
        assertTrue(ScreenshotClassifier.isScreenshot("IMG_9.png", "image/png", null, "Pictures/Screenshots/", null))
        assertFalse(ScreenshotClassifier.isScreenshot("IMG_1234.jpg", "image/jpeg", "Camera", "DCIM/Camera/", null))
        assertFalse(ScreenshotClassifier.isScreenshot("Screenshot_doc.pdf", "application/pdf", "Screenshots", null, null))
    }

    @Test
    fun buildFtsMatchQuery_sanitizesAndAddsPrefixWildcards() {
        assertEquals("upi* pay*", ScreenshotClassifier.buildFtsMatchQuery("upi: \"pay\""))
        assertEquals("₹450* receipt*", ScreenshotClassifier.buildFtsMatchQuery("₹450, receipt!"))
        assertEquals("", ScreenshotClassifier.buildFtsMatchQuery("   "))
    }

    @Test
    fun buildSortedCounts_sortsDescendingWithAllNinePresent() {
        val sorted = ScreenshotClassifier.buildSortedCounts(mapOf("finance" to 12, "food" to 25))
        assertEquals(9, sorted.size)
        assertEquals(ScreenshotCategory.FOOD, sorted[0].category)
        assertEquals(25, sorted[0].count)
        assertEquals(ScreenshotCategory.FINANCE, sorted[1].category)
        assertEquals(12, sorted[1].count)
    }
}
