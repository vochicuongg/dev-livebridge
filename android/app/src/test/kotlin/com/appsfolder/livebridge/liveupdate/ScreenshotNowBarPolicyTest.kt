package com.kakao.taxi.liveupdate

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenshotNowBarPolicyTest {

    @Test fun screenshotNowBarDefaultsOff() {
        // Fresh install and upgrade both read a missing pref as OFF;
        // only an explicit user opt-in turns screenshot Now Bar on.
        assertFalse(ScreenshotNowBarPolicy.DEFAULT_ENABLED)
    }

    @Test fun samsungCaptureScreenshotSavedIsScreenshot() {
        assertTrue(
            ScreenshotNowBarPolicy.isScreenshotNotification(
                packageName = "com.samsung.android.app.smartcapture",
                channelId = "samsung_capture",
                groupKey = "samsung_capture_group_key",
                tag = null,
                isOngoing = false,
                text = "Screenshot saved\nTap here to see your screenshot.",
                template = "android.app.Notification\$BigPictureStyle"
            )
        )
    }

    @Test fun samsungCaptureVietnameseScreenshotIsScreenshot() {
        assertTrue(
            ScreenshotNowBarPolicy.isScreenshotNotification(
                packageName = "com.samsung.android.app.smartcapture",
                channelId = "samsung_capture",
                groupKey = null,
                tag = null,
                isOngoing = false,
                text = "Đã lưu ảnh chụp màn hình",
                template = null
            )
        )
    }

    @Test fun samsungCaptureBigPictureFallbackIsLocaleProof() {
        assertTrue(
            ScreenshotNowBarPolicy.isScreenshotNotification(
                packageName = "com.samsung.android.app.smartcapture",
                channelId = "samsung_capture",
                groupKey = "samsung_capture_group_key",
                tag = null,
                isOngoing = false,
                text = "Gespeichert",
                template = "android.app.Notification\$BigPictureStyle"
            )
        )
    }

    @Test fun samsungScreenRecordingKeepsWorking() {
        // Ongoing recorder notification in the same package.
        assertFalse(
            ScreenshotNowBarPolicy.isScreenshotNotification(
                packageName = "com.samsung.android.app.smartcapture",
                channelId = "samsung_capture",
                groupKey = null,
                tag = null,
                isOngoing = true,
                text = "Screen recording",
                template = null
            )
        )
        // Saved-recording notification after recording stops.
        assertFalse(
            ScreenshotNowBarPolicy.isScreenshotNotification(
                packageName = "com.samsung.android.app.smartcapture",
                channelId = "samsung_capture",
                groupKey = "samsung_capture_group_key",
                tag = null,
                isOngoing = false,
                text = "Screen recording saved",
                template = "android.app.Notification\$BigPictureStyle"
            )
        )
        assertFalse(
            ScreenshotNowBarPolicy.isScreenshotNotification(
                packageName = "com.samsung.android.app.smartcapture",
                channelId = "samsung_capture",
                groupKey = null,
                tag = null,
                isOngoing = false,
                text = "Đã lưu bản ghi màn hình",
                template = null
            )
        )
    }

    @Test fun systemUiOnlyScreenshotChannelsMatch() {
        assertTrue(
            ScreenshotNowBarPolicy.isScreenshotNotification(
                packageName = "com.android.systemui",
                channelId = "SCN_HEADSUP",
                groupKey = null,
                tag = null,
                isOngoing = false,
                text = "Screenshot saved",
                template = null
            )
        )
        // Flashlight/charging and other SystemUI posts stay untouched.
        assertFalse(
            ScreenshotNowBarPolicy.isScreenshotNotification(
                packageName = "com.android.systemui",
                channelId = "BAT",
                groupKey = null,
                tag = null,
                isOngoing = true,
                text = "Charging",
                template = null
            )
        )
    }

    @Test fun otherAppsMentioningScreenshotDoNotMatch() {
        assertFalse(
            ScreenshotNowBarPolicy.isScreenshotNotification(
                packageName = "com.example.chat",
                channelId = "messages",
                groupKey = null,
                tag = null,
                isOngoing = false,
                text = "I sent you a screenshot",
                template = "android.app.Notification\$BigPictureStyle"
            )
        )
    }
}
