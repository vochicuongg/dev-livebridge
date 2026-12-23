package com.kakao.taxi.liveupdate

import android.app.Notification
import android.content.Context
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.graphics.drawable.IconCompat
import java.util.Locale

internal class SamsungLiveUpdateReparser(private val context: Context) {
    fun applyNowBarBridge(
        builder: NotificationCompat.Builder,
        source: Notification,
        sourcePackageName: String,
        primaryText: String,
        secondaryText: String,
        nowBarPrimaryText: String,
        nowBarSecondaryText: String?,
        chipText: String?,
        chipIcon: IconCompat?,
        nowBarIcon: IconCompat?,
        rightIcon: IconCompat?,
        suppressChipExpandedText: Boolean = false,
        suppressSourceRemoteViews: Boolean = false,
        suppressSourceNowBarRemoteView: Boolean = false,
        hasProgress: Boolean,
        progressValue: Int,
        progressMax: Int,
        showSecondaryInNowBar: Boolean = true,
        preferCompactNowBarRemoteView: Boolean = false,
        disableNowBarRemoteView: Boolean = false,
        disableMiniRemoteView: Boolean = false,
        keepCollapsedRemoteView: Boolean = false,
        preferExpandedRemoteBody: Boolean = false,
        reuseNotificationRemoteViews: Boolean = true,
        showSmallIcon: Boolean = true,
        allowNowBarProgress: Boolean = true,
        lockscreenOnly: Boolean = false,
        fullCustomBody: Boolean = false
    ) {
        val normalizedPrimary = primaryText.trim()
        if (normalizedPrimary.isEmpty()) {
            return
        }
        val normalizedSecondary = secondaryText.trim()
        val normalizedNowBarPrimary = nowBarPrimaryText.trim().ifEmpty { normalizedPrimary }
        val normalizedNowBarSecondary = nowBarSecondaryText
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        val normalizedChipText = chipText?.trim()?.takeIf { it.isNotEmpty() } ?: normalizedPrimary

        // Round 439: standard head, proven body slot.
        // Round 438 device evidence: expandedRemoteView
        // alone gave Samsung's standard title/content
        // head but no tapped-open card body. The body
        // therefore rides chronometerRemoteView (the
        // slot Samsung inflates for the card) at the
        // source's position — Buds uses position 2,
        // below the standard secondary line. Round 440:
        // do not duplicate that same RemoteViews into
        // expanded/sub-screen slots; on device that left
        // the card stuck open over home/shade. The body
        // carries no duplicate head, so pill title/
        // content stay at Samsung's standard position,
        // exactly like media, maps and charging cards.
        val explicitChronometerView =
            source.extras.get(KEY_REMOTE_VIEW) as? RemoteViews
        val explicitExpandedView =
            source.extras.get(KEY_EXPANDED_REMOTE_VIEW) as? RemoteViews
        val fallbackRemoteView = resolveFallbackRemoteView(
            source, preferCompactNowBarRemoteView
        )
        val routing = SamsungNowBarRemoteViewRouting.decide(
            sdkInt = Build.VERSION.SDK_INT,
            hasExplicitChronometer = explicitChronometerView != null,
            hasExplicitExpanded = explicitExpandedView != null,
            hasFallback = fallbackRemoteView != null,
            suppressed = suppressSourceNowBarRemoteView ||
                disableMiniRemoteView || disableNowBarRemoteView,
            fullCustomBody = fullCustomBody
        )
        val chronometerRemoteView = when (routing.chronometer) {
            SamsungNowBarRemoteViewRouting.Source.EXPLICIT_CHRONOMETER ->
                explicitChronometerView
            SamsungNowBarRemoteViewRouting.Source.FALLBACK ->
                fallbackRemoteView
            // An explicit expanded body never occupies the
            // chronometer slot; routing never assigns it
            // there, and this branch keeps that invariant
            // explicit instead of hiding it behind else.
            SamsungNowBarRemoteViewRouting.Source.EXPLICIT_EXPANDED,
            SamsungNowBarRemoteViewRouting.Source.NONE -> null
        }
        val expandedRemoteView = when (routing.expanded) {
            SamsungNowBarRemoteViewRouting.Source.EXPLICIT_EXPANDED ->
                explicitExpandedView
            SamsungNowBarRemoteViewRouting.Source.FALLBACK ->
                fallbackRemoteView
            // An explicit chronometer view never occupies
            // the expanded slot; routing never assigns it
            // there, and this branch keeps that invariant
            // explicit instead of hiding it behind else.
            SamsungNowBarRemoteViewRouting.Source.EXPLICIT_CHRONOMETER,
            SamsungNowBarRemoteViewRouting.Source.NONE -> null
        }
        val hasChronometerRemoteView = chronometerRemoteView != null
        if (reuseNotificationRemoteViews && !suppressSourceRemoteViews) {
            applyRemoteViewsIfPresent(
                builder = builder,
                source = source,
                keepCollapsedRemoteView = keepCollapsedRemoteView,
                preferExpandedRemoteBody = preferExpandedRemoteBody
            )
        }

        // Round 469: dump-driven Muse-standard extras
        // for the Buds full custom body. The Muse Now
        // Bar carries primaryInfo, secondaryInfo,
        // description and EXTRA_TEXT as plain Strings,
        // chipExpandedText equal to its title, and no
        // chronometer. Buds differed on every text
        // extra: primary arrived as a Spannable (the
        // Round 467 baseline span, removed in 468 but
        // still written via putCharSequence), EXTRA_TEXT
        // was empty and description was suppressed.
        // Buds now mirrors the Muse text extras as real
        // Strings (EXTRA_TEXT is set by the caller),
        // while keeping the one slot Muse does not
        // need: chronometerRemoteView at position 2
        // with nowbarChronometerPosition -1, so the
        // tapped-open and standby cards keep the full
        // battery/slider body. Body geometry is
        // untouched (Round 468 profile), so this round
        // is a single-variable extras change: if the
        // description/text lines reappear as a foot
        // duplicate (the Round 444/408 failure at the
        // old position-2 pill), the device shot
        // attributes it to these extras alone and the
        // revert point is Round 468. Non-Buds capsules
        // keep their exact previous extras.
        val textExtras = resolveTextExtras(
            primary = normalizedPrimary,
            secondary = normalizedSecondary,
            nowBarPrimary = normalizedNowBarPrimary,
            nowBarSecondary = normalizedNowBarSecondary,
            chipText = normalizedChipText,
            suppressChipExpandedText = suppressChipExpandedText,
            showSecondaryInNowBar = showSecondaryInNowBar,
            hasChronometerRemoteView = hasChronometerRemoteView,
            fullCustomBody = fullCustomBody
        )
        val extras = Bundle().apply {
            putInt(KEY_STYLE, if (lockscreenOnly) STYLE_NOW_BAR_ONLY else STYLE_DEFAULT)
            // Round 465/469: plain primary/secondary
            // text, exactly like the Muse Now Bar.
            // Samsung applies its standard
            // Title/Subtitle font; no baseline or size
            // span is attached, and the Buds body
            // stores real Strings, not CharSequences,
            // so getString readers (REA
            // OngoingActivityData) see the same values
            // the dump showed for Muse. Round 445:
            // secondaryInfo is the collapsed / lock
            // pill's second line; at chronometer
            // position 2 REA createExpandView hides
            // the expand secondary container before
            // adding the body, so it cannot duplicate
            // inside the expanded Buds card.
            if (textExtras.plainStrings) {
                putString(KEY_PRIMARY_INFO, textExtras.primary)
                textExtras.secondary?.let {
                    putString(KEY_SECONDARY_INFO, it)
                }
                textExtras.chipExpandedText?.let {
                    putString(KEY_CHIP_EXPANDED_TEXT, it)
                }
            } else {
                putCharSequence(KEY_PRIMARY_INFO, textExtras.primary)
                textExtras.secondary?.let {
                    putCharSequence(KEY_SECONDARY_INFO, it)
                }
                textExtras.chipExpandedText?.let {
                    putCharSequence(KEY_CHIP_EXPANDED_TEXT, it)
                }
            }
            // Round 448: no chipExpandedView. Round 447
            // device evidence: its presence made the
            // standby pill icon-only (plugin prefers the
            // view over chipExpandedText, then draws
            // neither) and the lock pill stayed one line.
            // Round 449: chipExpandedText is the proven
            // one-line percent for standby; Round 469
            // pins it to the primary/title text for
            // Buds, exactly like Muse.
            // REA OngoingActivityData constructor reads
            // nowbarPrimaryInfo/nowbarSecondaryInfo with
            // Bundle.getString. Store real Strings for
            // both; a CharSequence extra reads back null
            // after parceling and the lock pill falls
            // back to one truncated battery line with no
            // device subtitle (Round 443 device shot).
            putString(KEY_NOWBAR_PRIMARY_INFO, textExtras.nowBarPrimary)
            textExtras.nowBarSecondary?.let {
                putString(KEY_NOWBAR_SECONDARY_INFO, it)
            }
            // Round 469: description mirrors Muse
            // (plain String, same line as secondary)
            // for the Buds body too; it was suppressed
            // since Round 444. See the single-variable
            // note above resolveTextExtras.
            textExtras.description?.let {
                putString(KEY_DESCRIPTION, it)
            }
            putInt(
                KEY_CHIP_BG_COLOR,
                SamsungLiveUpdateReparser.resolveChipBackgroundColor(source)
            )
            putBoolean(KEY_SHOW_SMALL_ICON, showSmallIcon)
        }

        val frameworkIcon = runCatching { chipIcon?.toIcon(context) }.getOrNull()
        frameworkIcon?.let { extras.putParcelable(KEY_CHIP_ICON, it) }
        val frameworkNowBarIcon = if (disableMiniRemoteView) {
            null
        } else {
            runCatching { nowBarIcon?.toIcon(context) }.getOrNull()
        }
        frameworkNowBarIcon?.let { icon ->
            extras.putParcelable(KEY_NOWBAR_ICON, icon)
        }
        val frameworkRightIcon = if (disableMiniRemoteView) {
            null
        } else {
            runCatching { rightIcon?.toIcon(context) }.getOrNull()
        }
        frameworkRightIcon?.let { icon ->
            extras.putParcelable(KEY_SECOND_ICON, icon)
        }

        if (source.actions?.isNotEmpty() == true) {
            extras.putInt(KEY_ACTION_TYPE, 1)
            extras.putInt(KEY_ACTION_PRIMARY_SET, 0)
        }

        // Do not expose progress style in collapsed Samsung chip/Now Bar.
        if (allowNowBarProgress && hasProgress && progressMax > 0 &&
            !hasChronometerRemoteView && !fullCustomBody
        ) {
            extras.putInt(KEY_PROGRESS, progressValue.coerceIn(0, progressMax))
            extras.putInt(KEY_PROGRESS_MAX, progressMax.coerceAtLeast(1))
        }

        expandedRemoteView?.let { view ->
            extras.putParcelable(KEY_EXPANDED_REMOTE_VIEW, view)
            if (fullCustomBody) {
                // Round 454: plugin expanded-card slot
                // (Android 16 SystemUI maps it to
                // NowBarItem.ongoingExpandView).
                extras.putParcelable(KEY_NOWBAR_EXPAND_REMOTE_VIEW, view)
                // Round 457: standby/cover card is a
                // separate plugin surface. REA Android
                // 16 convertOngoingActivityData maps
                // nowbarExpandRemoteViewOnSubScreen
                // (fallback subScreenExpandedRemoteView)
                // to ongoingExpandViewOnSubScreen; the
                // main-screen slots above never reach
                // it, so the standby card lost the
                // Round 447 interface while lock stayed
                // correct. Main/sub are alternative
                // displays, never drawn together, and
                // there is no chronometer body now —
                // Round 440's stuck card had expanded +
                // sub-screen + chronometer all live on
                // one surface.
                extras.putParcelable(
                    KEY_NOWBAR_EXPAND_REMOTE_VIEW_ON_SUB_SCREEN, view
                )
                extras.putParcelable(KEY_SUB_SCREEN_EXPANDED_REMOTE_VIEW, view)
            } else {
                // Cover/sub-screen expanded slot (One UI
                // 8+); ignored by older builds.
                extras.putParcelable(KEY_SUB_SCREEN_EXPANDED_REMOTE_VIEW, view)
            }
        }
        chronometerRemoteView?.let { view ->
            val sourceExtras = source.extras
            val remoteViewPosition = parseInt(sourceExtras.get(KEY_REMOTE_VIEW_POSITION)) ?: 1
            val nowBarChronometerPosition =
                parseInt(sourceExtras.get(KEY_NOWBAR_CHRONOMETER_POSITION)) ?: remoteViewPosition
            val remoteTag = sourceExtras.getString(KEY_REMOTE_VIEW_TAG)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: "livebridge_remote_${sourcePackageName.replace('.', '_')}"

            extras.putParcelable(KEY_REMOTE_VIEW, view)
            extras.putInt(KEY_REMOTE_VIEW_POSITION, remoteViewPosition)
            extras.putString(KEY_REMOTE_VIEW_TAG, remoteTag)
            extras.putInt(KEY_NOWBAR_CHRONOMETER_POSITION, nowBarChronometerPosition)
        }


        builder.addExtras(extras)
    }

    private fun applyRemoteViewsIfPresent(
        builder: NotificationCompat.Builder,
        source: Notification,
        keepCollapsedRemoteView: Boolean,
        preferExpandedRemoteBody: Boolean
    ) {
        val collapsed = if (keepCollapsedRemoteView) {
            source.contentView ?: source.bigContentView ?: source.headsUpContentView
        } else {
            null
        }
        val expanded = if (preferExpandedRemoteBody) {
            source.bigContentView ?: source.contentView ?: source.headsUpContentView
        } else {
            source.bigContentView ?: source.contentView ?: source.headsUpContentView
        }
        val headsUp = source.headsUpContentView

        if (collapsed != null) {
            builder.setCustomContentView(collapsed)
            builder.setStyle(NotificationCompat.DecoratedCustomViewStyle())
        }
        if (expanded != null) {
            builder.setCustomBigContentView(expanded)
            if (collapsed == null) {
                builder.setStyle(NotificationCompat.DecoratedCustomViewStyle())
            }
        }
        headsUp?.let(builder::setCustomHeadsUpContentView)
    }

    private fun resolveFallbackRemoteView(
        source: Notification,
        preferCompactNowBarRemoteView: Boolean
    ): RemoteViews? = if (preferCompactNowBarRemoteView) {
        source.contentView
            ?: source.bigContentView
            ?: source.headsUpContentView
    } else {
        source.bigContentView
            ?: source.contentView
            ?: source.headsUpContentView
    }

    private fun parseInt(value: Any?): Int? {
        return when (value) {
            is Int -> value
            is Long -> value.toInt()
            is Float -> value.toInt()
            is Double -> value.toInt()
            is String -> value.trim().toIntOrNull()
            is Number -> value.toInt()
            else -> null
        }
    }

    companion object {
        private const val ONGOING_PREFIX = "android.ongoingActivityNoti."
        private const val KEY_STYLE = "${ONGOING_PREFIX}style"
        private const val KEY_PRIMARY_INFO = "${ONGOING_PREFIX}primaryInfo"
        private const val KEY_SECONDARY_INFO = "${ONGOING_PREFIX}secondaryInfo"
        private const val KEY_CHIP_BG_COLOR = "${ONGOING_PREFIX}chipBgColor"
        private const val KEY_CHIP_ICON = "${ONGOING_PREFIX}chipIcon"
        private const val KEY_CHIP_EXPANDED_TEXT = "${ONGOING_PREFIX}chipExpandedText"
        private const val KEY_ACTION_TYPE = "${ONGOING_PREFIX}actionType"
        private const val KEY_ACTION_PRIMARY_SET = "${ONGOING_PREFIX}actionPrimarySet"
        private const val KEY_PROGRESS = "${ONGOING_PREFIX}progress"
        private const val KEY_PROGRESS_MAX = "${ONGOING_PREFIX}progressMax"
        private const val KEY_NOWBAR_PRIMARY_INFO = "${ONGOING_PREFIX}nowbarPrimaryInfo"
        private const val KEY_NOWBAR_SECONDARY_INFO = "${ONGOING_PREFIX}nowbarSecondaryInfo"
        private const val KEY_DESCRIPTION = "${ONGOING_PREFIX}description"
        private const val KEY_NOWBAR_ICON = "${ONGOING_PREFIX}nowbarIcon"
        private const val KEY_SECOND_ICON = "${ONGOING_PREFIX}secondIcon"
        private const val KEY_SHOW_SMALL_ICON = "android.showSmallIcon"
        private const val KEY_EXPANDED_REMOTE_VIEW =
            "${ONGOING_PREFIX}expandedRemoteView"
        private const val KEY_SUB_SCREEN_EXPANDED_REMOTE_VIEW =
            "${ONGOING_PREFIX}subScreenExpandedRemoteView"
        private const val KEY_NOWBAR_EXPAND_REMOTE_VIEW =
            "${ONGOING_PREFIX}nowbarExpandRemoteView"
        private const val KEY_NOWBAR_EXPAND_REMOTE_VIEW_ON_SUB_SCREEN =
            "${ONGOING_PREFIX}nowbarExpandRemoteViewOnSubScreen"
        private const val KEY_REMOTE_VIEW = "${ONGOING_PREFIX}chronometerRemoteView"
        private const val KEY_REMOTE_VIEW_POSITION = "${ONGOING_PREFIX}chronometerRemoteViewPosition"
        private const val KEY_REMOTE_VIEW_TAG = "${ONGOING_PREFIX}chronometerRemoteViewTag"
        private const val KEY_NOWBAR_CHRONOMETER_POSITION = "${ONGOING_PREFIX}nowbarChronometerPosition"

        private const val DEFAULT_CHIP_BG_COLOR = 0xFF0F766E.toInt()
        private const val STYLE_DEFAULT = 1
        private const val STYLE_NOW_BAR_ONLY = 2

        /**
         * Round 469: the Samsung text extras, resolved
         * as plain values so the Buds/Muse contract is
         * unit-testable without a Bundle. Inputs are
         * already trimmed by the caller.
         *
         * A full custom body (Buds) mirrors the Muse
         * dump: [plainStrings] stores primary,
         * secondary and chipExpandedText via
         * Bundle.putString, chipExpandedText is pinned
         * to the primary/title text, and description
         * carries the same line as nowbarSecondary.
         * Every other capsule resolves exactly as
         * before Round 469, including secondary
         * suppression beside a chronometer body.
         */
        internal data class TextExtras(
            val primary: String,
            val secondary: String?,
            val chipExpandedText: String?,
            val nowBarPrimary: String,
            val nowBarSecondary: String?,
            val description: String?,
            val plainStrings: Boolean
        )

        internal fun resolveTextExtras(
            primary: String,
            secondary: String,
            nowBarPrimary: String,
            nowBarSecondary: String?,
            chipText: String,
            suppressChipExpandedText: Boolean,
            showSecondaryInNowBar: Boolean,
            hasChronometerRemoteView: Boolean,
            fullCustomBody: Boolean
        ): TextExtras {
            val shownNowBarSecondary =
                if (showSecondaryInNowBar) nowBarSecondary else null
            return TextExtras(
                primary = primary,
                secondary = secondary.takeIf {
                    showSecondaryInNowBar && it.isNotEmpty() &&
                        (!hasChronometerRemoteView || fullCustomBody)
                },
                chipExpandedText = when {
                    suppressChipExpandedText -> null
                    fullCustomBody -> primary
                    else -> chipText
                },
                nowBarPrimary = nowBarPrimary,
                nowBarSecondary = shownNowBarSecondary,
                description = shownNowBarSecondary,
                plainStrings = fullCustomBody
            )
        }

        internal fun resolveChipBackgroundColor(source: Notification): Int {
            val sourceColor = source.color
            if (sourceColor != Color.TRANSPARENT) {
                return sourceColor
            }
            return DEFAULT_CHIP_BG_COLOR
        }

        fun isSamsungDevice(): Boolean {
            val manufacturer = (Build.MANUFACTURER ?: "").lowercase(Locale.ROOT)
            val brand = (Build.BRAND ?: "").lowercase(Locale.ROOT)
            return manufacturer.contains("samsung") || brand.contains("samsung")
        }
    }
}
