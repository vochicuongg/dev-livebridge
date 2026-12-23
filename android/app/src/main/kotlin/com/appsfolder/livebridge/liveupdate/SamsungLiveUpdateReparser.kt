package com.kakao.taxi.liveupdate

import android.app.Notification
import android.content.Context
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.text.style.SubscriptSpan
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
        fullCustomBody: Boolean = false,
        lowerPrimaryBaseline: Boolean = false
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

        val extras = Bundle().apply {
            putInt(KEY_STYLE, if (lockscreenOnly) STYLE_NOW_BAR_ONLY else STYLE_DEFAULT)
            // Round 463: lower only the Title baseline.
            // Round 462's LineHeightSpan.Standard only
            // grows the line descent; the baseline (and
            // Title) stayed put while the removed
            // subtitle margin raised the subtitle.
            // SubscriptSpan shifts the baseline down by
            // half the font ascent (~6dp at the 15sp
            // standard Title) and scales text to 0.66;
            // RelativeSizeSpan(1/0.66), applied after
            // it, restores the exact standard size and
            // width. Baseline shift does not change
            // line height, so the subtitle and card
            // body below keep Round 461 depth. Both
            // spans are ParcelableSpan, so they survive
            // the extras parcel to SystemUI; surfaces
            // reading primaryInfo as String simply draw
            // the plain Title as before.
            putCharSequence(
                KEY_PRIMARY_INFO,
                if (lowerPrimaryBaseline) {
                    SpannableString(normalizedPrimary).apply {
                        setSpan(
                            SubscriptSpan(),
                            0, length,
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                        )
                        setSpan(
                            RelativeSizeSpan(1f / 0.66f),
                            0, length,
                            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                        )
                    }
                } else {
                    normalizedPrimary
                }
            )
            // Round 445: secondaryInfo is the collapsed /
            // lock pill's second line. REA
            // createOngoingView binds it to
            // ongoing_activity_collapsed_secondary_text,
            // and convertOngoingActivityData copies it to
            // NowBarItem.secondaryInfo. Round 444
            // suppressed it with description and the lock
            // pill lost "Tên thiết bị · Tai nghe".
            // It cannot duplicate in the expanded Buds
            // card: REA createExpandView, chronometer
            // position 2, removes and hides
            // ongoing_activity_expand_secondary_text_container
            // before adding the body into the secondary
            // container. Description stays suppressed
            // below; that separate view is drawn under
            // the body and was the bottom duplicate.
            if (showSecondaryInNowBar &&
                normalizedSecondary.isNotEmpty() &&
                (!hasChronometerRemoteView || fullCustomBody)
            ) {
                putCharSequence(KEY_SECONDARY_INFO, normalizedSecondary)
            }
            if (!suppressChipExpandedText) {
                putCharSequence(KEY_CHIP_EXPANDED_TEXT, normalizedChipText)
            }
            // Round 448: no chipExpandedView. Round 447
            // device evidence: its presence made the
            // standby pill icon-only (plugin prefers the
            // view over chipExpandedText, then draws
            // neither) and the lock pill stayed one line.
            // Round 449: chipExpandedText returns to the
            // proven one-line percent for standby; the
            // lock pill's second line rides the separate
            // nowbarRemoteView below instead.
            // REA OngoingActivityData constructor reads
            // nowbarPrimaryInfo/nowbarSecondaryInfo with
            // Bundle.getString. Store real Strings for
            // both; a CharSequence extra reads back null
            // after parceling and the lock pill falls
            // back to one truncated battery line with no
            // device subtitle (Round 443 device shot).
            putString(KEY_NOWBAR_PRIMARY_INFO, normalizedNowBarPrimary)
            if (showSecondaryInNowBar) {
                normalizedNowBarSecondary?.let {
                    putString(KEY_NOWBAR_SECONDARY_INFO, it)
                    // Round 444: no description for a full
                    // custom body. REA createOngoingView
                    // binds description below the
                    // chronometer body and hides the
                    // secondary container for it — that was
                    // the duplicate subtitle at the card
                    // bottom. Pill secondary rides
                    // nowbarSecondaryInfo only.
                    if (!fullCustomBody) {
                        putString(KEY_DESCRIPTION, it)
                    }
                }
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
