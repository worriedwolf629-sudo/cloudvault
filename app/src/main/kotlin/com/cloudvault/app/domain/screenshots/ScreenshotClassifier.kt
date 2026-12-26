package com.cloudvault.app.domain.screenshots

enum class ScreenshotCategory(val id: String, val label: String) {
    OTHER("other", "Other"),
    SHOPPING("shopping", "Shopping"),
    FINANCE("finance", "Finance"),
    WORK("work", "Work"),
    SOCIAL_MEDIA("social_media", "Social Media"),
    MESSAGES("messages", "Messages"),
    DOCUMENTS("documents", "Documents"),
    TRAVEL("travel", "Travel"),
    FOOD("food", "Food");

    companion object {
        fun fromId(id: String?): ScreenshotCategory {
            return entries.firstOrNull { it.id.equals(id?.trim(), ignoreCase = true) } ?: OTHER
        }
    }
}

data class ScreenshotCategoryCount(
    val category: ScreenshotCategory,
    val count: Int,
)

object ScreenshotClassifier {
    private data class KeywordRule(
        val strong: List<String>,
        val normal: List<String>,
    )

    private val RULES: Map<ScreenshotCategory, KeywordRule> = mapOf(
        ScreenshotCategory.FINANCE to KeywordRule(
            strong = listOf("upi", "utr", "gpay", "phonepe", "paytm", "ifsc", "payment successful", "neft", "imps"),
            normal = listOf("₹", "rs.", "inr", "debited", "credited", "paid to", "bank", "transaction", "balance", "receipt", "emi"),
        ),
        ScreenshotCategory.SHOPPING to KeywordRule(
            strong = listOf("amazon", "flipkart", "myntra", "ajio", "meesho", "order confirmed", "out for delivery"),
            normal = listOf("add to cart", "buy now", "m.r.p", "coupon", "checkout", "wishlist", "discount", "subtotal"),
        ),
        ScreenshotCategory.WORK to KeywordRule(
            strong = listOf("github", "pull request", "stack trace", "leetcode", "jira", "slack", "localhost"),
            normal = listOf("commit", "zoom", "google meet", "notion", "error:", "exception", "import ", "function ", "class ", "terminal", "interview"),
        ),
        ScreenshotCategory.SOCIAL_MEDIA to KeywordRule(
            strong = listOf("instagram", "youtube", "reddit", "x.com", "linkedin"),
            normal = listOf("followers", "following", "subscribe", "repost", "likes", "views", "comments", "reels", "shorts", "share"),
        ),
        ScreenshotCategory.MESSAGES to KeywordRule(
            strong = listOf("whatsapp", "telegram", "unread messages", "verification code"),
            normal = listOf("typing...", "last seen", "forwarded", "delivered", "sms", "otp", "replied to"),
        ),
        ScreenshotCategory.DOCUMENTS to KeywordRule(
            strong = listOf("syllabus", "application form", "admit card", "timetable", "table of contents"),
            normal = listOf("pdf", "certificate", "roll no", "usn", "invoice", "agreement", "page 1", "marks", "semester"),
        ),
        ScreenshotCategory.TRAVEL to KeywordRule(
            strong = listOf("pnr", "irctc", "indigo", "air india", "boarding pass", "make my trip", "makemytrip"),
            normal = listOf("flight", "train", "uber", "ola", "rapido", "check-in", "terminal", "gate", "hotel", "booking id"),
        ),
        ScreenshotCategory.FOOD to KeywordRule(
            strong = listOf("zomato", "swiggy", "blinkit", "zepto", "instamart"),
            normal = listOf("menu", "restaurant", "order delivered", "kcal", "biryani", "burger", "pizza", "cafe", "dining", "delivery partner"),
        ),
    )

    private val SCREENSHOT_NAME_REGEX = Regex("^(screenshot|screen_shot|screen shot|scr_)", RegexOption.IGNORE_CASE)
    private val SCREENSHOT_PATH_REGEX = Regex("screenshots?", RegexOption.IGNORE_CASE)

    fun isScreenshot(
        fileName: String,
        mimeType: String,
        bucketName: String?,
        relativePath: String?,
        localPath: String?,
    ): Boolean {
        if (!mimeType.startsWith("image/", ignoreCase = true) && mimeType.isNotBlank()) return false
        return SCREENSHOT_PATH_REGEX.containsMatchIn(bucketName.orEmpty()) ||
            SCREENSHOT_PATH_REGEX.containsMatchIn(relativePath.orEmpty()) ||
            SCREENSHOT_PATH_REGEX.containsMatchIn(localPath.orEmpty()) ||
            SCREENSHOT_NAME_REGEX.containsMatchIn(fileName)
    }

    /**
     * Zero-LLM weighted keyword scoring (<1ms per image).
     * Threshold: >= 2 points (either 1 strong brand match or 2+ normal keywords).
     */
    fun classify(ocrText: String, fileName: String): ScreenshotCategory {
        val haystack = "$fileName\n$ocrText".lowercase()
        if (haystack.isBlank()) return ScreenshotCategory.OTHER

        var bestCategory = ScreenshotCategory.OTHER
        var bestScore = 0

        for ((category, rule) in RULES) {
            var score = 0
            for (kw in rule.strong) {
                if (haystack.contains(kw)) score += 2
            }
            for (kw in rule.normal) {
                if (haystack.contains(kw)) score += 1
            }
            if (score > bestScore) {
                bestScore = score
                bestCategory = category
            }
        }
        return if (bestScore >= 2) bestCategory else ScreenshotCategory.OTHER
    }

    fun buildSortedCounts(rawCounts: Map<String, Int>): List<ScreenshotCategoryCount> {
        return ScreenshotCategory.entries
            .map { cat -> ScreenshotCategoryCount(cat, rawCounts[cat.id] ?: 0) }
            .sortedWith(compareByDescending<ScreenshotCategoryCount> { it.count }.thenBy { it.category.label })
    }

    /**
     * Sanitizes user input into a safe FTS4 prefix MATCH expression (e.g., "upi pay" -> "upi* pay*").
     */
    fun buildFtsMatchQuery(rawQuery: String): String {
        return rawQuery.trim()
            .replace(Regex("[^\\p{L}\\p{N}\\s₹]"), " ")
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
            .joinToString(" ") { "$it*" }
    }
}
