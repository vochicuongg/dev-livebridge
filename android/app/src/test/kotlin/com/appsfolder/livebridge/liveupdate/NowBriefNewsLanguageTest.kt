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
}
