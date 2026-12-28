package com.kakao.taxi.liveupdate

/**
 * Round 651: Galaxy Buds device-name subtitle colour.
 * The owner asked for the same restrained grey hierarchy
 * as the other Now Bars in both themes. Round 648 had
 * brightened the dark-card subtitle almost to title white
 * to survive a pale translucent card; that made it read
 * as a second title. It now returns to a clear secondary
 * grey on dark/lock cards, while Light standby/shade use
 * a neutral mid-grey below the near-black title. The
 * existing thin dark shadow in values-night remains the
 * safeguard when a bright wallpaper lightens the card.
 */
internal object GalaxyBudsNowBarTextColors {
    const val DARK_SUBTITLE = 0xFFB9C0C8.toInt()
    const val LIGHT_SUBTITLE = 0xFF646B75.toInt()

    fun subtitleColor(cardNight: Boolean): Int =
        if (cardNight) DARK_SUBTITLE else LIGHT_SUBTITLE
}
