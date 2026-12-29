package com.kakao.taxi.liveupdate

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NowBriefNewsLanguageTest {

    @Test
    fun vietnameseItemPasses() {
        assertTrue(
            NowBriefNews.itemAllowed(
                "vi", "VnExpress",
                "https://vnexpress.net/bai-1.html",
                "Thị trường chứng khoán tăng điểm", ""
            )
        )
    }

    @Test
    fun cnbcNeverPassesAsVietnamese() {
        assertFalse(
            NowBriefNews.itemAllowed(
                "vi", "CNBC Tech",
                "https://www.cnbc.com/story.html",
                "Stocks rise as investors await the data", ""
            )
        )
    }

    @Test
    fun englishSyndicatedInVietnameseFeedDrops() {
        assertFalse(
            NowBriefNews.itemAllowed(
                "vi", "Thanh Niên",
                "https://thanhnien.vn/story-1.html",
                "The market rallied after the report",
                "Shares rose for the third day"
            )
        )
    }

    @Test
    fun vietnameseHeadlineWithProductNamesPasses() {
        assertFalse(
            NowBriefNews.looksEnglish(
                "iPhone 17 Pro Max ra mắt tại Việt Nam"
            )
        )
    }

    @Test
    fun wrongHostDrops() {
        assertFalse(
            NowBriefNews.itemAllowed(
                "vi", "VnExpress",
                "https://www.cnbc.com/story.html",
                "Tin tức trong ngày", ""
            )
        )
    }

    @Test
    fun classifyAiSecurityFromTechFeed() {
        val topics = NowBriefNews.classify(
            "technology", emptyList(),
            "OpenAI vá lỗ hổng bảo mật trong ChatGPT",
            "An ninh mạng và trí tuệ nhân tạo"
        )
        assertTrue("technology" in topics)
        assertTrue("ai" in topics)
        assertTrue("security" in topics)
    }

    @Test
    fun selectedTopicOutranksNewerGeneric() {
        val now = 1_700_000_000_000L
        val generic = NowBriefNews.scoreOf(
            now, listOf("world"), listOf("ai"), emptyMap()
        )
        val chosen = NowBriefNews.scoreOf(
            now - 6L * 60 * 60 * 1000,
            listOf("ai"), listOf("ai"), emptyMap()
        )
        assertTrue(chosen > generic)
    }

    @Test
    fun dismissedWeightLowersScore() {
        val now = 1_700_000_000_000L
        val plain = NowBriefNews.scoreOf(
            now, listOf("sports"), emptyList(), emptyMap()
        )
        val learned = NowBriefNews.scoreOf(
            now, listOf("sports"), emptyList(),
            mapOf("sports" to -2.0)
        )
        assertTrue(learned < plain)
    }
}
