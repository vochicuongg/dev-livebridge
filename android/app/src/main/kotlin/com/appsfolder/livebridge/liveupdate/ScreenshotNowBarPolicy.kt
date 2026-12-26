package com.kakao.taxi.liveupdate

import java.util.Locale

/**
 * Round 593: screenshot notifications are opt-in for Now Bar.
 *
 * Users complained that every screenshot immediately produced an
 * annoying Now Bar capsule/mirror. The dedicated setting therefore
 * defaults OFF for both fresh installs and upgrades (a missing pref
 * is OFF); turning it on is an explicit choice that then persists.
 *
 * Identification is deliberately narrow so neighbouring features keep
 * working while screenshot Now Bar is off:
 * - Samsung Capture (`com.samsung.android.app.smartcapture`) also owns
 *   screen recording, so ongoing/recording notifications are never
 *   classified as screenshots.
 * - SystemUI is only matched on its dedicated screenshot channels
 *   (`SCN` / `SCN_HEADSUP`), never as a whole package, so flashlight,
 *   charging and other SystemUI Now Bars are untouched.
 */
internal object ScreenshotNowBarPolicy {
    /** Missing pref = OFF on fresh install and on upgrade alike. */
    const val DEFAULT_ENABLED = false

    private const val SAMSUNG_CAPTURE_PACKAGE =
        "com.samsung.android.app.smartcapture"
    private const val SYSTEM_UI_PACKAGE = "com.android.systemui"
    private const val SAMSUNG_CAPTURE_CHANNEL = "samsung_capture"
    private const val SAMSUNG_CAPTURE_GROUP = "samsung_capture_group_key"

    private val systemUiScreenshotChannels = setOf("scn", "scn_headsup")

    private val screenshotTerms = listOf(
        "screenshot",
        "screen shot",
        "ảnh chụp màn hình",
        "chụp màn hình",
        "скриншот",
        "снимок экрана",
        "ekran görüntüsü",
        "captura de pantalla",
        "captura de tela",
        "스크린샷",
        "화면 캡처",
        "截图",
        "截圖",
        "螢幕截圖",
        "屏幕截图"
    )

    private val screenRecordingTerms = listOf(
        "screen recording",
        "screen recorder",
        "recording screen",
        "quay màn hình",
        "ghi màn hình",
        "запись экрана",
        "экранная запись",
        "ekran kaydı",
        "grabación de pantalla",
        "gravação de tela",
        "화면 녹화",
        "录屏",
        "錄影",
        "螢幕錄影",
        "屏幕录制"
    )

    fun isScreenshotNotification(
        packageName: String,
        channelId: String?,
        groupKey: String?,
        tag: String?,
        isOngoing: Boolean,
        text: String,
        template: String?
    ): Boolean {
        val pkg = packageName.trim().lowercase(Locale.ROOT)
        val channel = channelId?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val group = groupKey?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val normalizedTag = tag?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val normalizedText = text.lowercase(Locale.ROOT)
        val normalizedTemplate = template?.lowercase(Locale.ROOT).orEmpty()

        if (pkg == SYSTEM_UI_PACKAGE) {
            return channel in systemUiScreenshotChannels
        }
        if (pkg != SAMSUNG_CAPTURE_PACKAGE) {
            return false
        }

        // Screen recording lives in the same package. An ongoing
        // capture notification is the recorder, and explicit
        // recording wording wins over every other signal so the
        // recording Now Bar keeps working while screenshots are off.
        if (isOngoing || screenRecordingTerms.any(normalizedText::contains)) {
            return false
        }
        if (screenshotTerms.any(normalizedText::contains)) {
            return true
        }

        // Locale-proof fallback for the saved-screenshot post:
        // Samsung Capture channel/group plus a BigPicture thumbnail
        // (device payload: channel `samsung_capture`, group
        // `samsung_capture_group_key`, BigPictureStyle, not ongoing).
        val isSamsungCaptureChannel =
            channel == SAMSUNG_CAPTURE_CHANNEL ||
                group == SAMSUNG_CAPTURE_GROUP ||
                normalizedTag == SAMSUNG_CAPTURE_CHANNEL
        return isSamsungCaptureChannel &&
            normalizedTemplate.contains("bigpicturestyle")
    }
}
