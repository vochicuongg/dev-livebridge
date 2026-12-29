package com.kakao.taxi.liveupdate

import android.content.pm.ApplicationInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class NowBriefMusicDiscoveryPolicyTest {
    private fun candidate(
        packageName: String,
        label: String,
        tier: Int,
        category: Int = ApplicationInfo.CATEGORY_UNDEFINED,
        known: Boolean = false,
        launchable: Boolean = true,
        enabled: Boolean = true
    ) = NowBriefMusicDiscoveryPolicy.Candidate(
        packageName, label, tier, launchable, enabled,
        category, known
    )

    @Test
    fun `dedupes by package and ranks default then confidence`() {
        val ranked = NowBriefMusicDiscoveryPolicy.rank(
            listOf(
                candidate("third.party.player", "Player", 3),
                candidate("third.party.player", "Player", 1,
                    ApplicationInfo.CATEGORY_AUDIO),
                candidate("com.spotify.music", "Spotify", 1,
                    known = true),
                candidate("samsung.music", "Samsung Music", 0)
            ),
            ownPackage = "livebridge",
            defaultPackage = "samsung.music"
        )
        assertEquals(
            listOf(
                "samsung.music",
                "third.party.player",
                "com.spotify.music"
            ),
            ranked.map { it.packageName }
        )
    }

    @Test
    fun `weak audio handlers exclude generic and non-audio apps`() {
        val ranked = NowBriefMusicDiscoveryPolicy.rank(
            listOf(
                candidate("com.sec.android.app.myfiles", "My Files", 3),
                candidate("video.app", "Video", 3,
                    ApplicationInfo.CATEGORY_VIDEO),
                candidate("podcast.app", "Podcast", 3,
                    ApplicationInfo.CATEGORY_AUDIO),
                candidate("unknown.player", "Unknown Player", 3),
                candidate("com.zhiliaoapp.musically", "TikTok", 3,
                    ApplicationInfo.CATEGORY_SOCIAL),
                candidate("mystery.app", "Mystery", 3),
                candidate("browser.service.app", "Mystery", 1)
            ),
            ownPackage = "livebridge",
            defaultPackage = null
        )
        assertEquals(
            listOf(
                "browser.service.app",
                "podcast.app",
                "unknown.player"
            ),
            ranked.map { it.packageName }
        )
    }

    @Test
    fun `own disabled and unlaunchable apps are excluded`() {
        val ranked = NowBriefMusicDiscoveryPolicy.rank(
            listOf(
                candidate("livebridge", "LiveBridge", 0),
                candidate("disabled.music", "Disabled", 0,
                    enabled = false),
                candidate("hidden.music", "Hidden", 0,
                    launchable = false)
            ),
            ownPackage = "livebridge",
            defaultPackage = null
        )
        assertEquals(emptyList<String>(), ranked.map { it.packageName })
    }
}
