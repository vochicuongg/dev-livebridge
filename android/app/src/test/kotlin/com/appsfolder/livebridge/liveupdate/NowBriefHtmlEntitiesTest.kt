package com.kakao.taxi.liveupdate

import org.junit.Assert.assertEquals
import org.junit.Test

class NowBriefHtmlEntitiesTest {

    @Test
    fun namedVietnameseEntitiesDecode() {
        assertEquals(
            "mức độ nghiêm trọng đến đâu?",
            NowBriefHtmlEntities.decode(
                "mức độ nghi&ecirc;m trọng đến đ&acirc;u?"
            )
        )
        assertEquals(
            "À á ô ù ý đ",
            NowBriefHtmlEntities.decode(
                "&Agrave; &aacute; &ocirc; &ugrave; " +
                    "&yacute; &dstrok;"
            )
        )
    }

    @Test
    fun numericDecimalAndHexReferencesDecode() {
        assertEquals(
            "nghiêm đâu 😀",
            NowBriefHtmlEntities.decode(
                "nghi&#234;m &#x111;&#xE2;u &#128512;"
            )
        )
    }

    @Test
    fun doubleAndTripleEncodingUnwrap() {
        assertEquals(
            "nghiêm",
            NowBriefHtmlEntities.decode("nghi&amp;ecirc;m")
        )
        assertEquals(
            "đâu",
            NowBriefHtmlEntities.decode("đ&amp;amp;acirc;u")
        )
    }

    @Test
    fun commonPunctuationAndLegacyReferencesDecode() {
        assertEquals(
            "A & B \"C\" 'D' … — ’ © 2026",
            NowBriefHtmlEntities.decode(
                "A &amp; B &quot;C&quot; &apos;D&apos; " +
                    "&hellip; &mdash; &rsquo; &copy 2026"
            )
        )
    }

    @Test
    fun unknownAndMalformedReferencesStayLiteral() {
        assertEquals(
            "AT&T &notanentity; &#xZZ; &#; &ecircx;",
            NowBriefHtmlEntities.decode(
                "AT&T &notanentity; &#xZZ; &#; &ecircx;"
            )
        )
        assertEquals("�", NowBriefHtmlEntities.decode("&#0;"))
        assertEquals(
            "�",
            NowBriefHtmlEntities.decode("&#xD800;")
        )
    }
}
