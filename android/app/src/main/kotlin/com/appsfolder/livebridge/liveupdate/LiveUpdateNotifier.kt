package com.kakao.taxi.liveupdate

import android.app.Notification
import android.app.NotificationChannel
import android.app.KeyguardManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.provider.Settings
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Point
import android.graphics.drawable.Icon
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.hardware.display.DisplayManager
import android.icu.text.BreakIterator
import android.media.RingtoneManager
import android.media.MediaMetadata
import android.media.AudioAttributes
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.net.TrafficStats
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import android.util.Base64
import android.util.Log
import android.util.TypedValue
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput as RemoteInputCompat
import androidx.core.graphics.drawable.IconCompat
import com.kakao.taxi.MainActivity
import com.kakao.taxi.R
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

object LiveUpdateNotifier {
    const val CHANNEL_ID = "livebridge_promoted_updates_v2"
    private const val TWO_GIS_PACKAGE = "ru.dublgis.dgismobile"
    private const val YANDEX_MAPS_PACKAGE = "ru.yandex.yandexmaps"
    private const val YANGO_MAPS_PACKAGE = "com.yango.maps.android"
    private const val SAMSUNG_TRAY_ICON_SIZE = 48

    private const val CHANNEL_NAME = "LiveBridge Updates"
    private const val TAG = "LiveUpdateNotifier"
    // Round 637: Cường supplied the exact PNG used as the
    // one shared Tai nghe khác icon. It ships base64-encoded
    // (push-files transport cannot carry binary PNG) and is
    // decoded once; the vector remains only a decode fallback.
    private var otherHeadphonesIconBitmap: Bitmap? = null
    private const val MEDIA_ONGOING_ACTIVITY_MARKER = "mediaongoingactivity"
    private const val MAX_MIRRORED_ACTIONS = 3
    private const val OTP_REPEAT_SUPPRESS_MS = 60_000L
    private const val OTP_AUTOCOPY_COPIED_SHOW_DELAY_MS = 1_000L
    private const val OTP_AUTOCOPY_COPIED_SHOW_DURATION_MS = 1_500L
    private const val AOSP_ISLAND_TEXT_LIMIT = 7
    private const val CALL_DURATION_REFRESH_MS = 1_000L
    private const val NOTIFICATION_CAPSULE_ID = 41242
    private const val CHARGING_INFO_ID = 41243
    private const val DEVICES_CAPSULE_ID = 41244
    // Round 635: Galaxy Fit gets its own capsule in the
    // same tier as Watch, above phone charging.
    private const val FIT_CAPSULE_ID = 41239
    // Round 636: each non-Galaxy headphone/earbud pair gets
    // its own display-only capsule. The id range sits above
    // the Buds range (41245..42268) so the two never collide.
    private const val HEADPHONES_CAPSULE_ID_BASE = 42300
    private const val HEADPHONES_CAPSULE_ID_COUNT = 256
    // Round 153: each Galaxy Buds pair gets its own Now Bar
    // capsule, separate from the connected-devices capsule, so
    // the L/R/case battery + noise-mode detail stays visible
    // while a watch (or anything else) is also connected. The
    // per-pair id is this base plus a hash of the Bluetooth
    // address, so two pairs never share a notification.
    private const val BUDS_CAPSULE_ID_BASE = 41245
    // Round 370: bump when the Buds capsule's bridge/style
    // shape changes. A surviving notification from an older
    // shape is cancelled and reposted once so Samsung
    // rebuilds the standby pill instead of keeping a card
    // whose pill it stopped drawing.
    // Round 377: standby pill gains a custom nowbarRemoteView
    // while a part charges (exact Samsung bolt inline), so the
    // surviving capsule is reposted once in the new shape.
    // Round 379: fallback chip/primary text returns to the
    // Samsung-font-safe ⚡︎ glyph; U+1F5F2 rendered as tofu on
    // the owner's Flip5 status-bar chip, which does not use
    // the custom nowbarRemoteView.
    // Round 383: edge-to-edge host train geometry; repost
    // once so Samsung rebuilds the card in the new shape.
    // Round 391: liquid button levels under the Now Bar
    // slider bitmap; repost once for the new layout.
    // Round 388: remove the custom nowbarRemoteView. On
    // the lock screen after tap/dismiss, Samsung drew it
    // together with the default nowbar text, doubling the
    // pill. The owner accepted the fallback bolt glyph,
    // so Samsung's default pill is the only standby layer;
    // repost once to clear the surviving custom view.
    // Round 395: ranking keys place Buds first and phone
    // charging immediately after it; repost once so the
    // surviving capsule carries the new sort key/priority.
    // Round 419: Buds4/4 Pro mirrored pair icon keeps the
    // SystemUI glyph's aspect instead of being squeezed
    // into each half of the square canvas; repost once so
    // the surviving capsule picks up the corrected icon.
    // Round 420: Buds4/4 Pro case icon is solid; repost
    // once so the surviving capsule picks it up.
    // Round 421: Buds capsule moves to its own
    // IMPORTANCE_MAX channel (below), so it ranks first
    // in the shade, ahead of charging; repost once.
    // Round 423: Buds Live pill/L/R/Hộp icons keep
    // Samsung's detail grooves in the solid body;
    // repost once so the surviving capsule picks them up.
    // Round 424: Buds Live pill/L/R gain the speaker
    // grille + two holes from the owner's photo; repost
    // once so the surviving capsule picks them up.
    // Round 428: larger L/R part icons and single-clock
    // keyframe liquid/train AVDs; repost once so the
    // surviving capsule picks them up.
    // Round 429: slider circles are vector clip-edge only
    // (settled layer at rest, AVD while sliding; bitmap
    // draws none); repost once for the new layer.
    // Round 430: flat train ends tucked into each
    // station, Buds Live L/R un-swapped and nub
    // removed; repost once for the new icons/bar.
    // Round 606: restored Round 432/481 segment
    // geometry; repost once on overlay install so
    // the surviving capsule drops the clipped form.
    // Round 610: one unshifted Samsung noise glyph on
    // standby capsule, lock capsule and open shade
    // card alike (Rounds 607-609 alpha-centring moved
    // Tắt right and ANC left on the shade card while
    // the capsule form was already centred); repost
    // once so a surviving shade card drops that form.
    // Round 612: pixel-measured on the open shade card
    // (1079px wide): host circle centres x=338/530/719/
    // 907 vs glyph centres 347/532/716/901. The shade
    // caps the segment height, so fitCenter letterboxed
    // the 330x84 bitmap and compressed its centre span
    // ~2.6% while the vector circle layer stretched to
    // the full segment bounds: Tắt/ANC off by ~7-10px,
    // Xuyên âm/Thích ứng by ~2-3px. The capsule card
    // (uncapped height) measured centred. fitXY makes
    // the bitmap share the vector layer's exact bounds
    // on standby, lock and shade alike, so glyph and
    // circle centres coincide for 2/3/4 buttons; at
    // uncapped height adjustViewBounds keeps the aspect
    // and nothing stretches. Repost once for the form.
    // Round 632: Round 631's 330dp portrait cap changed
    // the main-screen lock / standby / shade buttons and
    // its cover-first surface choice could shrink the
    // main screen, while the folded cover lock pill
    // (panel DOZE, not ON) kept the portrait form and
    // cropped its label. Portrait main is restored to
    // match_parent x wrap_content exactly; only the
    // owner-confirmed landscape 240dp and cover 272dp
    // forms scale, chosen by BudsNowBarSegmentScalePolicy
    // from every display state. The listener clean-
    // reposts on rotation/fold/lock transitions so the
    // host re-inflates at the new size.
    // Round 633: shade card buttons were still wide
    // ovals in portrait and landscape (the shade height
    // cap compressed the 84dp design segment), and the
    // cover lock pill still cropped the ANC label at
    // 272dp. The design canvas trimmed to 330x79dp and
    // the cover form to 260dp.
    // Round 634: outside landscape the circles were
    // still slightly oval (portrait shade measured
    // 107x104px): the ~263dp-wide portrait segment was
    // ~63dp tall and the host caps it near 61dp. The
    // canvas trims to 330x76dp (same width, 48dp
    // circles and horizontal centres; centre/labels up
    // 3dp), so portrait is ~60.6dp tall and cover
    // ~59.9dp, inside the cap uncompressed. Landscape
    // width/diameter unchanged. Repost once.
    // Round 628: Round 627's layout-land cap never took
    // effect on device — the Samsung Now Bar host inflates
    // the portrait RemoteViews and does not re-inflate on
    // rotation, so the match_parent segment stretched to
    // the landscape card width (huge heads-up buttons,
    // oval shade buttons, 2/3/4 alike). The cap therefore
    // lives in the base layouts: segment fixed at the
    // 330dp design width, centred. Portrait cards are
    // already ~330dp inside, so portrait is unchanged;
    // landscape keeps portrait button size/shape. Narrower
    // cards overflow symmetrically into the 14dp circle
    // edge inset before any circle is clipped.
    // Round 639: custom colour for Galaxy Buds only.
    // Round 648: Light Mode Buds card (dark battery fill,
    // pale inactive noise buttons/track, dark labels and
    // icons) and portrait segment capped at the round
    // shade width so wide phones cannot squash buttons
    // into ovals. Repost once on overlay install.
    // Round 651: darker grey Light battery track on
    // standby/shade and secondary-grey Buds subtitle in
    // both themes. Repost once on overlay install.
    private const val BUDS_CAPSULE_STYLE_VERSION = 651
    // Round 395 (owner request): shade order for LiveBridge's
    // own Now Bar capsules. Android documents sortKey as
    // ordering notifications from the same package; it does
    // not let one app outrank another app. Buds therefore
    // also carries PRIORITY_MAX while charging stays HIGH,
    // and charging's ranking time is anchored 1ms below the
    // latest Buds post (see chargingInfoRankingWhenMs), so
    // a later charging tick cannot jump above Buds and an
    // intervening post is not left between the pair after
    // the next charging refresh. Samsung/Android still own
    // the final cross-app rank: a call, system alert, or a
    // higher-ranked ongoing activity can sit above both.
    // Round 533 (owner request): Buds first, Watch
    // immediately after, and no other LiveBridge Now Bar
    // between them. Buds keeps its IMPORTANCE_MAX channel;
    // Watch is the first DEFAULT-importance capsule, ahead
    // of charging and every other LiveBridge card.
    // Round 555: distinct numeric ranks. Buds and Watch
    // previously shared the 000 prefix, and the Watch ETA
    // tick reposts about once a minute while a settled
    // Buds capsule is deduped, so in the notification
    // shade the fresher Watch post climbed above Buds
    // (owner screenshot 25/12: Google, Watch, Buds).
    // Distinct sortKeys plus the Watch ranking-time
    // anchor below Buds (watchCapsuleRankingWhenMs)
    // keep Buds -> Watch -> Charging in the shade.
    // Round 646 correction (owner request): that order
    // is for the notification shade only. The same
    // notification also feeds the lock-screen pill, so
    // the tiered sortKeys/anchors were accidentally
    // forcing the lock pill order too. While locked,
    // every tier therefore posts with one neutral
    // sortKey and keeps the when of its first post
    // (no anchor, never refreshed to now): the lock
    // pill stays at Samsung's default placement and
    // only moves when the user manipulates it.
    // Unlocking reposts with the tiered shade
    // keys/anchors below.
    // Round 635 correction (owner request): the order is
    // Buds -> Watch/Fit -> Charging, with Watch and Fit
    // in the same tier rather than Watch forced above
    // Fit. They therefore intentionally share the exact
    // sortKey (keeping Watch's historic value so a
    // surviving Watch capsule needs no migration), the
    // same silent IMPORTANCE_MAX tier and the same
    // ranking-time anchor below Buds.
    internal const val NOWBAR_SORT_KEY_BUDS = "000_livebridge_buds"
    internal const val NOWBAR_SORT_KEY_WATCH = "001_livebridge_watch"
    internal const val NOWBAR_SORT_KEY_FIT = "001_livebridge_watch"
    // Round 636 correction (owner request): other
    // headphones share Buds' top tier, above Watch/Fit
    // and phone charging:
    // Buds/Headphones -> Watch/Fit -> Charging. They
    // therefore intentionally share Buds' exact sortKey,
    // just as Watch and Fit share theirs; capsule ids
    // still distinguish the two kinds internally.
    internal const val NOWBAR_SORT_KEY_HEADPHONES =
        "000_livebridge_buds"
    internal const val NOWBAR_SORT_KEY_CHARGING = "003_livebridge_charging"
    internal const val NOWBAR_SORT_KEY_DEVICES = "004_livebridge_devices"
    internal const val NOWBAR_SORT_KEY_NOTIFICATION =
        "005_livebridge_notification"
    internal const val NOWBAR_SORT_KEY_MIRROR =
        "006_livebridge_mirror"
    // Round 646: one shared key for Buds/Headphones,
    // Watch/Fit and Charging while locked, so no tier
    // outranks another on the lock-screen pill.
    internal const val NOWBAR_SORT_KEY_LOCK_NEUTRAL =
        "000_livebridge_nowbar"

    internal fun nowBarSortKey(
        shadeSortKey: String,
        locked: Boolean
    ): String = if (locked) {
        NOWBAR_SORT_KEY_LOCK_NEUTRAL
    } else {
        shadeSortKey
    }

    // Round 646 correction (owner clarification): the
    // lock pill sits at Samsung's default placement;
    // LiveBridge must not re-rank it by itself. While
    // locked an update therefore keeps the when the
    // capsule first posted with (existingWhenMs), so
    // a battery tick or the lock-transition repost
    // cannot push it ahead of the other pills. Only
    // a capsule first appearing while locked starts
    // at now, like any new notification.
    internal fun nowBarRankingWhenMs(
        locked: Boolean,
        nowMs: Long,
        shadeRankingWhenMs: Long,
        existingWhenMs: Long = 0L
    ): Long = if (locked) {
        if (existingWhenMs > 0L) existingWhenMs else nowMs
    } else {
        shadeRankingWhenMs
    }

    // Round 647: Samsung's shade host can keep an
    // existing promoted card at its old row when only
    // sortKey/when change on an in-place update, so
    // the lock -> shade flip clean-reposts each tier
    // once (cancel + notify) to force the shade to
    // resort Buds/Headphones -> Watch/Fit -> Charging.
    // The shade -> lock flip deliberately stays an
    // in-place update: cancelling there would rebuild
    // the lock pill as a new notification and move it
    // from Samsung's default / user-chosen placement.
    internal fun nowBarRankingTransitionCleanRepost(
        locked: Boolean,
        previousSignature: String?,
        activeSortKey: String?
    ): Boolean = !locked && (
        previousSignature?.startsWith("ranking=lock|") ==
            true ||
            activeSortKey == NOWBAR_SORT_KEY_LOCK_NEUTRAL
        )

    // Round 398 (owner request): Alerts must not pop up / auto-open
    // the Now Bar. IMPORTANCE_HIGH is what makes Samsung show the
    // heads-up pop-up; IMPORTANCE_DEFAULT still sounds, vibrates,
    // and lands in the shade / Now Bar without peeking. Android
    // will not let an app lower an existing channel's importance,
    // so the channel id moves v3 -> v4 and every v1-v3 variant is
    // deleted on ensure, which makes an over-the-top install pick
    // up the no-pop-up default too. A user who later turns pop-up
    // back on for v4 in system settings keeps that choice: an
    // existing v4 channel's importance is never rewritten.
    internal const val ALERTS_CHANNEL_ID = "livebridge_alerts_v4"
    internal val LEGACY_ALERTS_CHANNEL_IDS = listOf(
        "livebridge_alerts_v1",
        "livebridge_alerts_v1_sound",
        "livebridge_alerts_v1_vibration",
        "livebridge_alerts_v1_sound_vibration",
        "livebridge_alerts_v2",
        "livebridge_alerts_v2_sound",
        "livebridge_alerts_v2_vibration",
        "livebridge_alerts_v2_sound_vibration",
        "livebridge_alerts_v3",
        "livebridge_alerts_v3_sound",
        "livebridge_alerts_v3_vibration",
        "livebridge_alerts_v3_sound_vibration"
    )
    internal fun alertsChannelImportance(): Int =
        NotificationManager.IMPORTANCE_DEFAULT

    // Round 432 (user feedback): Round 398 only moved Alerts
    // to IMPORTANCE_DEFAULT. Every other converted-app route
    // (progress, media, calls, smart, OTP, bypass, misc and
    // the notification capsule) still used an IMPORTANCE_HIGH
    // channel, so whether the Now Bar auto-opened depended on
    // which app/route produced the mirror. DEFAULT does not
    // peek, while promoted-ongoing eligibility only excludes
    // IMPORTANCE_MIN. Existing HIGH channels cannot be lowered
    // by the app, so every affected id moves to a fresh DEFAULT
    // id and the legacy HIGH ids are deleted on ensure. The
    // silent Buds capsule is deliberately untouched: its MAX
    // channel is the Round 421 ranking mechanism and the
    // Tắt/ANC golden path must not change.
    // Round 575: charging joins Buds/Watch on a silent
    // IMPORTANCE_MAX channel (fresh id: an existing
    // channel's importance cannot be changed by the app).
    internal const val CHARGING_INFO_CHANNEL_ID =
        "livebridge_charging_info_v5"
    internal const val WATCH_CAPSULE_CHANNEL_ID =
        "livebridge_watch_nowbar_v1"
    internal const val FIT_CAPSULE_CHANNEL_ID =
        "livebridge_fit_nowbar_v1"
    internal const val HEADPHONES_CAPSULE_CHANNEL_ID =
        "livebridge_headphones_nowbar_v1"
    internal const val CONNECTED_DEVICES_CHANNEL_ID =
        "livebridge_connected_devices_v4"
    internal val LEGACY_HIGH_IMPORTANCE_CHANNEL_IDS = listOf(
        "livebridge_promoted_updates",
        "livebridge_progress_notifications",
        "livebridge_otp_codes",
        "livebridge_smart_conversions",
        "livebridge_media_playback",
        "livebridge_calls",
        "livebridge_network_connections",
        "livebridge_miscellaneous_conversions",
        "livebridge_notification_capsule",
        "livebridge_charging_info",
        "livebridge_charging_info_v2",
        "livebridge_charging_info_v3",
        "livebridge_charging_info_v4",
        "livebridge_connected_devices",
        "livebridge_connected_devices_v2",
        "livebridge_connected_devices_v3",
        "livebridge_bypass_applications"
    )
    // Round 421 (owner request): Buds first in the shade,
    // before charging. Priority/sortKey alone cannot do
    // that on Android O+: ranking uses channel importance.
    // The Buds capsule therefore keeps its own silent
    // IMPORTANCE_MAX channel. Round 432 moves charging and
    // every other mirror/capsule channel to DEFAULT so a
    // first post cannot peek/auto-open the Now Bar; sortKey
    // still orders LiveBridge's own capsules below Buds.
    internal const val BUDS_CAPSULE_CHANNEL_ID =
        "livebridge_buds_nowbar_v1"
    internal fun capsuleChannelImportance(): Int =
        NotificationManager.IMPORTANCE_DEFAULT
    internal fun budsCapsuleChannelImportance(): Int =
        NotificationManager.IMPORTANCE_MAX
    // Round 575 (owner request): no other Now Bar may sit
    // between Buds -> Watch -> Charging. The trio therefore
    // shares the top silent importance tier; sortKeys and
    // ranking-time anchors order them inside the tier, and
    // ordinary DEFAULT/HIGH capsules from other apps rank
    // below all three instead of interleaving. Android/
    // Samsung still own final cross-app rank: another
    // IMPORTANCE_MAX, call, or system alert can interleave
    // or sit above - no app API can forbid that.
    // Round 635/636: Fit joins Watch in the middle tier
    // and other headphones join Buds in the top tier, so
    // Buds/Headphones -> Watch/Fit -> Charging all share
    // this silent importance tier.
    internal fun trioCapsuleChannelImportance(): Int =
        NotificationManager.IMPORTANCE_MAX

    // Round 405: pill missing while shade card present is a
    // Samsung eligibility decision; log every input to it at
    // post time so one device log settles channel importance,
    // semFlags, ongoing flag, bridge extras and permissions.
    private fun logCapsuleEligibility(
        context: Context,
        label: String,
        id: Int,
        notification: Notification
    ) {
        val manager = context.getSystemService(
            Context.NOTIFICATION_SERVICE
        ) as? NotificationManager
        val channel = manager?.getNotificationChannel(
            notification.channelId
        )
        val semFlags = runCatching {
            val f = Notification::class.java
                .getDeclaredField("semFlags")
            f.isAccessible = true
            f.getInt(notification)
        }.getOrNull()
        fun perm(name: String): Boolean =
            context.checkSelfPermission(name) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
        // Round 407: AOD only draws promoted/media ongoing
        // activities; log the exact promotable inputs.
        val promotable = runCatching {
            Notification::class.java
                .getMethod("hasPromotableCharacteristics")
                .invoke(notification) as? Boolean
        }.getOrNull()
        val canPostPromoted = runCatching {
            manager?.javaClass
                ?.getMethod("canPostPromotedNotifications")
                ?.invoke(manager) as? Boolean
        }.getOrNull()
        Log.i(
            TAG,
            "Capsule eligibility $label id=$id " +
                "channel=${notification.channelId} " +
                "importance=${channel?.importance} " +
                "semFlags=$semFlags " +
                "ongoing=${notification.flags and Notification.FLAG_ONGOING_EVENT != 0} " +
                "chip=${notification.extras.containsKey("android.ongoingActivityNoti.chipIcon")} " +
                "primary=${notification.extras.containsKey("android.ongoingActivityNoti.nowbarPrimaryInfo")} " +
                "btScan=${perm("android.permission.BLUETOOTH_SCAN")} " +
                "btConnect=${perm("android.permission.BLUETOOTH_CONNECT")} " +
                "postNotif=${perm("android.permission.POST_NOTIFICATIONS")} " +
                "category=${notification.category} " +
                "template=${notification.extras.getString("android.template")} " +
                "customView=${notification.contentView != null || notification.bigContentView != null} " +
                "promotable=$promotable canPostPromoted=$canPostPromoted"
        )
    }

    @Volatile
    private var lastBudsCapsuleRankingWhenMs: Long = 0L

    // Round 549: same anchor for the Watch capsule, so the
    // owner's order Buds -> Watch -> Charging (and Watch ->
    // Charging without Buds) holds even though charging
    // reposts on a 30s tick while the Watch capsule only
    // reposts on change. Before this, charging anchored
    // below Buds only: with no Buds its when=now tick was
    // newer than the Watch capsule's, and with Buds it sat
    // at budsWhen-1, which can still be newer than the
    // Watch post - either way a when-based rank could lift
    // charging above Watch despite the sort keys.
    @Volatile
    private var lastWatchCapsuleRankingWhenMs: Long = 0L

    @Volatile
    private var lastFitCapsuleRankingWhenMs: Long = 0L

    @Volatile
    private var lastHeadphonesCapsuleRankingWhenMs: Long = 0L

    internal fun chargingInfoRankingWhenMs(
        nowMs: Long,
        budsRankingWhenMs: Long,
        budsCapsuleActive: Boolean,
        watchRankingWhenMs: Long = 0L,
        watchCapsuleActive: Boolean = false,
        fitRankingWhenMs: Long = 0L,
        fitCapsuleActive: Boolean = false,
        headphonesRankingWhenMs: Long = 0L,
        headphonesCapsuleActive: Boolean = false
    ): Long {
        val anchors = listOfNotNull(
            budsRankingWhenMs.takeIf {
                budsCapsuleActive && it > 1L
            },
            watchRankingWhenMs.takeIf {
                watchCapsuleActive && it > 1L
            },
            fitRankingWhenMs.takeIf {
                fitCapsuleActive && it > 1L
            },
            headphonesRankingWhenMs.takeIf {
                headphonesCapsuleActive && it > 1L
            }
        )
        val anchor = anchors.minOrNull() ?: return nowMs
        return minOf(nowMs, anchor - 1L)
    }

    // Round 555: Watch ranking time anchors 1ms below an
    // active Buds capsule, so the once-a-minute Watch ETA
    // repost cannot climb above Buds in the shade.
    // Round 636 correction: display-only headphones share
    // Buds' top tier, so Watch anchors below the older of
    // the active Buds/headphones capsules. With neither
    // active it ranks at now, and charging anchors below
    // it as before.
    internal fun watchCapsuleRankingWhenMs(
        nowMs: Long,
        budsRankingWhenMs: Long,
        budsCapsuleActive: Boolean,
        headphonesRankingWhenMs: Long = 0L,
        headphonesCapsuleActive: Boolean = false
    ): Long {
        val anchors = listOfNotNull(
            budsRankingWhenMs.takeIf {
                budsCapsuleActive && it > 1L
            },
            headphonesRankingWhenMs.takeIf {
                headphonesCapsuleActive && it > 1L
            }
        )
        val anchor = anchors.minOrNull() ?: return nowMs
        return minOf(nowMs, anchor - 1L)
    }

    // Round 635/636: Buds/Headphones -> Watch/Fit ->
    // Charging. Fit uses exactly Watch's ranking-time
    // anchor below the Buds/headphones tier; it is not
    // anchored below Watch. Charging then anchors below
    // the older of the Watch/Fit tier in turn.
    internal fun fitCapsuleRankingWhenMs(
        nowMs: Long,
        budsRankingWhenMs: Long,
        budsCapsuleActive: Boolean,
        headphonesRankingWhenMs: Long = 0L,
        headphonesCapsuleActive: Boolean = false
    ): Long = watchCapsuleRankingWhenMs(
        nowMs = nowMs,
        budsRankingWhenMs = budsRankingWhenMs,
        budsCapsuleActive = budsCapsuleActive,
        headphonesRankingWhenMs = headphonesRankingWhenMs,
        headphonesCapsuleActive = headphonesCapsuleActive
    )

    // Round 636 correction: display-only headphones rank
    // at now, exactly like Buds in the shared top tier;
    // Watch/Fit anchor below them and charging anchors
    // below every active device tier in turn.
    internal fun headphonesCapsuleRankingWhenMs(
        nowMs: Long
    ): Long = nowMs
    private const val DEVICES_CAPSULE_COLOR = 0xFF2E7CF6.toInt()

    // Shade-side color for the devices capsule (round 79): One UI
    // frames the expanded card's large icon in a badge filled with
    // the notification color, and the capsule blue read as a loud
    // app badge behind Samsung's glyph. A dark slate keeps the
    // badge in Samsung's own card family; the Now Bar promotion
    // extras keep DEVICES_CAPSULE_COLOR, so the standby pill —
    // which the owner approved — does not change.
    private const val DEVICES_SHADE_BADGE_COLOR = 0xFF26282D.toInt()
    private const val NOTIFICATION_CAPSULE_KEY_PREFIX = "notification_capsule:"
    private const val NOTIFICATION_CAPSULE_CHIP_COLOR = 0xFF5E5867.toInt()
    private const val CHARGING_INFO_FAST_COLOR = 0xFF65DE6B.toInt()
    private const val CHARGING_INFO_SUPER_FAST_COLOR = 0xFF24D9C7.toInt()
    private const val CHARGING_INFO_SUPER_FAST_2_COLOR = 0xFF35BDF7.toInt()
    private const val CHARGING_INFO_LOW_BATTERY_COLOR = 0xFFE53935.toInt()
    private const val BATTERY_EXTRA_MAX_CHARGING_CURRENT = "max_charging_current"
    private const val BATTERY_EXTRA_MAX_CHARGING_VOLTAGE = "max_charging_voltage"
    private const val CHARGING_INFO_APPEAR_DELAY_MS = 3_000L
    private const val CHARGING_INFO_TICK_MS = 30_000L
    private const val CHARGING_RATE_SAMPLE_WINDOW_MS = 300_000L
    private const val CHARGING_RATE_MIN_SPAN_MS = 20_000L
    private const val PERCENT_SAMPLE_WINDOW_MS = 600_000L
    private const val PERCENT_RATE_MIN_SPAN_MS = 45_000L
    private const val CHARGING_RATE_MEMORY_MS = 1_800_000L
    // Round 98 (low-battery capsule rewrite): discharge-rate
    // learning mirrors the charging percent-rate estimator, but
    // discharge is slower (~1% per several minutes), so the window
    // is longer (60 min) and the minimum span is 5 min before a
    // learned rate is trusted.
    private const val DISCHARGE_SAMPLE_WINDOW_MS = 3_600_000L
    private const val DISCHARGE_RATE_MIN_SPAN_MS = 300_000L
    private const val DISCHARGE_RATE_MEMORY_MS = 1_800_000L
    private const val LOW_BATTERY_THRESHOLD_PERCENT = 15
    private const val SYSTEMUI_PACKAGE = "com.android.systemui"
    private const val GALAXY_WEARABLE_PACKAGE = "com.samsung.android.app.watchmanager"
    private const val LOW_BATTERY_TAG = "low_battery"
    private const val CHARGING_STATE_TAG = "charging_state"
    private const val SAMSUNG_DEVICE_CARE_PACKAGE = "com.samsung.android.lool"
    private const val SAMSUNG_BATTERY_SETTINGS_ACTIVITY =
        "com.samsung.android.sm.battery.ui.BatteryActivity"
    private const val LOW_BATTERY_CHANNEL_ID = "LOWBAT"
    private const val NOTIFICATION_CAPSULE_MAX_APP_NAMES = 25
    private const val NOTIFICATION_CAPSULE_MAX_MESSAGE_LINES = 2
    private const val NOTIFICATION_CAPSULE_SINGLE_LINE_GRAPHEME_LIMIT = 40
    private const val NOTIFICATION_CAPSULE_IMAGE_MAX_EDGE = 768
    private const val NOTIFICATION_EXTRA_PICTURE_ICON = "android.pictureIcon"
    private const val LOCAL_USER_PERSON_KEY = "livebridge_self_user_key"
    private const val DEFAULT_LOCAL_USER_NAME = "Tôi"
    private val KNOWN_NAVIGATION_PACKAGES = setOf(
        YANDEX_MAPS_PACKAGE,
        YANGO_MAPS_PACKAGE,
        "com.google.android.apps.maps",
        "com.waze"
    )
    private val NATIVE_IN_CALL_PACKAGES = setOf(
        "com.samsung.android.incallui",
        "com.samsung.android.dialer",
        "com.samsung.android.app.telephonyui",
        "com.android.incallui",
        "com.android.dialer",
        "com.google.android.dialer",
        "com.google.android.apps.dialer"
    )
    private val DISCORD_PACKAGES = setOf(
        "com.discord",
        "com.discord.alpha",
        "com.discord.beta",
        "com.discord.canary",
        "com.hammerandchisel.discord"
    )
    private val CHAT_APP_PACKAGES = setOf(
        "com.facebook.orca",
        "com.whatsapp",
        "com.whatsapp.w4b",
        "org.telegram.messenger",
        "com.zing.zalo",
        "com.facebook.mlite",
        "com.viber.voip",
        "com.kakao.talk",
        "jp.naver.line.android",
        "com.snapchat.android",
        "com.discord",
        "com.skype.raider"
    )
    /**
     * Patterns matching Zalo's generic sent-confirmation echo strings.
     * Messages matching any of these are filtered out in [mergeAndGetCachedMessages]
     * so they never appear as chat bubbles on Wear OS.
     */
    private val SENT_CONFIRMATION_PATTERNS = listOf(
        Regex("""^Đã\s+gửi$""", RegexOption.IGNORE_CASE),
        Regex("""^Tin\s+nhắn\s+đã\s+gửi$""", RegexOption.IGNORE_CASE),
        Regex("""^Message\s+sent\.?$""", RegexOption.IGNORE_CASE),
        Regex("""^Sent\.?$""", RegexOption.IGNORE_CASE),
        Regex("""^Bạn:\s*$"""),
        Regex("""^You:\s*$""", RegexOption.IGNORE_CASE)
    )

    /**
     * Names that messaging apps use to label the local user's own messages.
     * When a Person's name matches any of these (case-insensitive), the
     * message is treated as "sent by me" and rendered with null Person
     * so Wear OS shows a right-aligned blue bubble.
     */
    private val SELF_SENDER_NAMES = setOf(
        "you", "me", "bạn", "tôi", "я", "나", "私", "我",
        "du", "ich", "tú", "yo", "vous", "moi"
    )

    private val CALL_MIRROR_EXCLUDED_PACKAGES = setOf(
        "com.whatsapp",
        "com.whatsapp.w4b"
    )
    private val NOTIFICATION_CAPSULE_EXCLUDED_PACKAGES = setOf(
        "android",
        "com.android.systemui",
        "com.samsung.android.app.aodservice",
        "com.samsung.android.providers.context"
    )
    private val NAVIGATION_DISTANCE_PATTERN = Regex(
        "(?<!\\d)\\d{1,4}(?:[\\s.,]\\d{1,2})?\\s*(?:км|km|м|m|mi|ft|миль|фут)\\b",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val DELIVERY_ETA_INLINE_PATTERN = Regex(
        "(?<!\\d)(\\d{1,3})\\s*(мин(?:\\.|ут[\\p{L}]*)?|mins?|minutes?|ч(?:\\.|ас(?:а|ов)?)?|hrs?|hours?|h)(?=$|\\s|[,.;:!?)\\]])",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val DELIVERY_ETA_NUMBER_PATTERN = Regex("^\\d{1,3}$")
    private val DELIVERY_ETA_UNIT_PATTERN = Regex(
        "^(?:мин(?:\\.|ут[\\p{L}]*)?|mins?|minutes?|ч(?:\\.|ас(?:а|ов)?)?|hrs?|hours?|h)$",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val TEXT_PROGRESS_PERCENT_PATTERN = Regex("(?<!\\d)(\\d{1,3})\\s*%")
    private val TEXT_PROGRESS_DISCOUNT_CONTEXT_PATTERN = Regex(
        "(скид|акци|промокод|промо|купон|распрод|кэшб[еэ]к|кешб[еэ]к|discount|promo|coupon|sale|cashback|off\\b|выгод|bonus|бонус|save|deal|special\\s+offer|limited\\s+time|дарим|подар)",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val TEXT_PROGRESS_OFFER_CONTEXT_PATTERN = Regex(
        "(при\\s+заказ|при\\s+покуп|minimum\\s+order|order\\s+from|в\\s+приложени\\S*\\s+акци)",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val TEXT_PROGRESS_MONEY_CONTEXT_PATTERN = Regex(
        "(\\d{2,7}\\s*(?:₽|руб\\.?|рубл(?:ей|я|ь)?|rur|usd|eur|\\$|€|kzt|тенге))",
        setOf(RegexOption.IGNORE_CASE)
    )
    private const val SMART_ISLAND_ANIMATION_MIN_DELAY_MS = 2_000L
    private const val SMART_ISLAND_ANIMATION_MAX_DELAY_MS = 3_000L
    private const val PROGRAMMATIC_MIRROR_CANCEL_GRACE_MS = 2_000L
    private const val FOOD_DELIVERY_AGGREGATE_ENTITY = "delivery"
    private const val LOCKSCREEN_CONTENT_HIDDEN_TEXT = "Content hidden"

    private val OTP_CODE_LENGTH = 4..8
    private val weatherHighLowPattern = Regex(
        """\bhighs?\s+([+\-−]?\d{1,3})\s*(?:°\s*(?:c|f|с|ф)?|℃|℉)?(?:\s*(?:to|-|–|—)\s*[+\-−]?\d{1,3}\s*(?:°\s*(?:c|f|с|ф)?|℃|℉)?)?[^\n]{0,40}?\blows?\s+([+\-−]?\d{1,3})\s*(?:°\s*(?:c|f|с|ф)?|℃|℉)?""",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val FALLBACK_PRIVACY_REDACTION_PLACEHOLDERS = setOf(
        "sensitive content hidden",
        "content hidden",
        "unlock to view"
    )
    private val externalDeviceDebuggingPattern = Regex(
        """(\badb\b|android\s+debug\s+bridge|usb\s+debug(?:ging)?|wireless\s+debug(?:ging)?|\bdebug(?:ging|ger)?\b|developer\s+options?|usb[-\s]?отладк\p{L}*|беспровод\p{L}*\s+отладк\p{L}*|отладк\p{L}*|параметр\p{L}*\s+разработчик\p{L}*)""",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val mediaProgressOnlyPattern = Regex("""^\d{1,3}\s*%$""")
    private val callDurationPattern = Regex("""(?<![\d:+-])(?:\d{1,2}:)?\d{1,2}:\d{2}(?!\d)""")
    private val callIncomingTextPattern = Regex(
        """(^|\s)(incoming|ringing|входящ\p{L}*|звонит|来电|來電)(\s|$)""",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val callDialingTextPattern = Regex(
        """^\s*(calling|dialing|набор|вызываю|соединение)\b.*""",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val callAnswerActionPattern = Regex(
        """(answer|accept|decline|reject|принять|ответить|отклонить|接听|拒绝|接聽|拒絕)""",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val callEndActionPattern = Regex(
        """(^|\s)(end|end\s*call|hang\s*up|hangup|disconnect|leave|заверш\p{L}*|отбой|сбросить|отключ\p{L}*|покинуть|挂断|掛斷|结束|結束|encerrar|terminar)(\s|$)""",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val callActiveTextPattern = Regex(
        """((?:ongoing|active).{0,40}\bcall\b|call\s+in\s+progress|on\s+call|in\s+call|(?:voice|голосов\p{L}*(?:\s+связ\p{L}*)?).{0,60}(?:connected|подключ\p{L}*)|разговор|ид[её]т\s+звонок|текущий\s+звонок|通话中|通話中)""",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val callEndedTextPattern = Regex(
        """(call\s+(?:ended|finished|disconnected)|(?:missed|declined|rejected|completed)\s+(?:voice\s+|video\s+)?call|звонок\s+(?:завершен|окончен|пропущен|отклонен)|пропущенный\s+(?:аудио|\u0432идео)?\s*звонок|通话结束|通話結束|未接来电|未接來電)""",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val callContextTextPattern = Regex(
        """(\bcall\b|\bvoice\s+(?:chat|channel|connection|connected)\b|голосов\p{L}*(?:\s+связ\p{L}*)?|звонок|вызов|разговор|通话|通話)""",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val discordVoiceConnectedPattern = Regex(
        """(\bvoice\s+(?:connected|connection|channel)\b|голосов\p{L}*(?:\s+связ\p{L}*)?\s+подключ\p{L}*)""",
        setOf(RegexOption.IGNORE_CASE)
    )
    private val weatherCelsiusPattern =
        Regex("""(?:°\s*[cс](?!\p{L})|℃)""", setOf(RegexOption.IGNORE_CASE))
    private val weatherFahrenheitPattern =
        Regex("""(?:°\s*[fф](?!\p{L})|℉)""", setOf(RegexOption.IGNORE_CASE))
    private val explicitOrderEntityPrefixPattern = Regex(
        """(?:#|№|\border\b|\btrip\b|\bride\b|заказ|поездк|订单|訂單|行程)""",
        setOf(RegexOption.IGNORE_CASE)
    )
    private const val MEDIA_SYMBOL_PLAY = "\u25B6\uFE0E"
    private const val MEDIA_SYMBOL_PAUSE = "\u2016\uFE0E"
    private const val MEDIA_SYMBOL_PREVIOUS = "\u23EE\uFE0E"
    private const val MEDIA_SYMBOL_NEXT = "\u23ED\uFE0E"
    private val transparentActionIcon by lazy {
        IconCompat.createWithBitmap(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888))
    }
    private val progressColor = Color.valueOf(15f / 255f, 118f / 255f, 110f / 255f, 1f).toArgb()
    private const val SAMSUNG_EXTRA_CHIP_BG_COLOR = "android.ongoingActivityNoti.chipBgColor"
    private const val SAMSUNG_EXTRA_ACTION_BG_COLOR = "android.ongoingActivityNoti.actionBgColor"
    private const val SAMSUNG_EXTRA_ACTION_TYPE = "android.ongoingActivityNoti.actionType"
    private const val SAMSUNG_EXTRA_ACTION_PRIMARY_SET = "android.ongoingActivityNoti.actionPrimarySet"
    private const val NOWBAR_EXTRA_ACTION_ID = "com.nowbar.action.ID"
    private const val NOWBAR_EXTRA_ACTION_SEMANTIC = "com.nowbar.action.SEMANTIC"
    private const val NOWBAR_EXTRA_DELETE_INTENT = "com.nowbar.ongoing.DELETE_INTENT"
    private const val NOWBAR_EXTRA_DISMISSIBLE = "com.nowbar.ongoing.DISMISSIBLE"
    private const val NOWBAR_ACTION_SEMANTIC_DELETE = "DELETE"
    private const val NOTIFICATION_CAPSULE_CLEAR_ACTION_ID = "notification_capsule_clear"
    private const val CHARGING_INFO_POWER_SAVE_ACTION_ID = "charging_info_power_save"
    private val mainHandler = Handler(Looper.getMainLooper())
    private val appIconCacheLock = Any()
    private val appIconCache = mutableMapOf<String, AppIconAssets>()
    private val missingAppIconPackages = mutableSetOf<String>()
    private val animationHandler = NotificationProcessing.handler
    private var channelSignature: String? = null
    private var channelsCheckedAt = 0L

    private val stateLock = Any()
    private val sbnToAggregateKey = mutableMapOf<String, String>()

    /**
     * Sticky smart classification for the VPN and external-device rules,
     * keyed by source notification key. Both rules re-run text detection
     * on every source update and are brittle to transient wording: a VPN
     * status notification that momentarily drops its speed figures fails
     * the speed-pattern gate (and then hits the no-traffic suppression,
     * which cancels the mirror outright), and a device notification whose
     * text momentarily loses the device name fails its gate and the
     * mirror downgrades to the plain form — the capsule flapped in and
     * out of the Now Bar on ordinary status updates. Once a notification
     * has been published under one of these rules, its last match is
     * latched here and reused for later updates of the SAME notification
     * while the rule stays enabled, so the FORM persists and only the
     * content degrades (the smart branch already falls back to the
     * default status text when the current text carries no fresh data).
     * The latch is dropped with the rest of the per-key smart state in
     * clearSmartTrackingForSbnKeyLocked (source removal, kind change).
     */
    private val latchedSmartMatchesBySbnKey = mutableMapOf<String, SmartStageMatch>()

    // Live-traffic support for the VPN capsule (round 35): tracks the
    // source notification behind the currently published VPN mirror so
    // the network foreground service's 1.5s tick can re-drive the
    // mirror with fresh self-measured rates (VPN apps like WARP print
    // no speeds in their own notification). The SBN itself is kept:
    // NotificationManager.activeNotifications only returns this app's
    // OWN notifications, so the source can never be looked up by key
    // (round-38 fix — the first refresh attempt silently self-disabled
    // on exactly that).
    @Volatile
    private var activeVpnMirrorSourceSbn: StatusBarNotification? = null

    private val vpnSelfTrafficLock = Any()
    private var vpnSelfTrafficLastRxBytes = -1L
    private var vpnSelfTrafficLastTxBytes = -1L
    private var vpnSelfTrafficLastSampleMs = 0L

    @Volatile
    private var lastVpnMirrorRateRefreshMs = 0L
    private val aggregateStates = mutableMapOf<String, AggregateState>()
    private val sbnToOtpAggregateKey = mutableMapOf<String, String>()
    private val sbnToOtpSourceKey = mutableMapOf<String, String>()
    private val otpSourceStates = mutableMapOf<String, OtpSourceState>()
    private val otpAggregateStates = mutableMapOf<String, OtpAggregateState>()
    private val otpAnimationGenerations = mutableMapOf<String, Long>()
    private val smartAnimationGenerations = mutableMapOf<String, Long>()
    private val smartAnimationStates = mutableMapOf<String, SmartAnimationState>()
    private val callMirrorStates = mutableMapOf<String, CallMirrorState>()
    private val mirrorKeysByNotificationId = mutableMapOf<Int, String>()
    private val mirrorNotificationIdsByKey = mutableMapOf<String, MutableSet<Int>>()
    private val sourceSnapshotsByMirrorKey = mutableMapOf<String, StatusBarNotification>()
    private val threadKeysByMirrorKey = mutableMapOf<String, String>()
    private val userDismissedMirrorKeys = mutableSetOf<String>()
    private val sourceContentRevisions = NotificationRevisionPolicy()
    private val programmaticMirrorCancelDeadlines = mutableMapOf<Int, Long>()
    private val bypassContentHashes = java.util.concurrent.ConcurrentHashMap<String, Int>()

    /**
     * Singleton Person object representing the local user ("Me").
     * CRITICAL: This must be a single instance reused across all operations.
     * Android's MessagingStyle aligns messages based on Person object IDENTITY
     * (reference equality), not value. Using the same instance ensures "Me"
     * messages always render on the RIGHT side of chat bubbles on Wear OS.
     */
    val LOCAL_USER_ME: Person = Person.Builder()
        .setName(DEFAULT_LOCAL_USER_NAME)
        .setKey(LOCAL_USER_PERSON_KEY)
        .build()
    
    private val notificationCapsuleIds = mutableSetOf<Int>()
    // Round 153: notification ids of the per-Buds-pair capsules
    // currently posted, so a pair that disconnects (or the whole
    // feature being switched off) cancels exactly its own pill.
    private val postedBudsCapsuleIds = mutableSetOf<Int>()
    private val postedHeadphonesCapsuleIds = mutableSetOf<Int>()
    private val postedCapsuleSignatures = mutableMapOf<Int, String>()
    // Round 646: real first-appearance time per tiered
    // capsule id (guarded by stateLock). The shade
    // ranking anchors distort Notification.when, so the
    // lock pill cannot recover Samsung's default
    // placement from the active notification alone;
    // this map remembers when the pill first appeared.
    private val capsuleFirstPostedWhenMs =
        mutableMapOf<Int, Long>()
    private var chargingFirstPostedWhenMs: Long = 0L
    // Round 370: guarded by capsulePostLock. One clean
    // cancel+repost per Buds pair per service/process start;
    // requestBudsCapsuleCleanRepost() re-arms it on service
    // start, and a style-version change re-arms it through
    // lastPostedBudsCapsuleStyleVersions.
    private val cleanRepostedBudsCapsuleIds = mutableSetOf<Int>()
    private val lastPostedBudsCapsuleStyleVersions =
        mutableMapOf<Int, Int>()
    // Round 319: capsule refreshes arrive on several threads
    // (SPP fast path, 60-120Hz animation driver, confirmation
    // finish, listener sync). Signature check, bitmap build
    // and notify were not atomic, so an animation frame built
    // before confirmation could notify after the final frame
    // and leave the slider stuck mid-effect (ANC->Tắt) with
    // nothing left to repaint it. Serializing the whole
    // refresh makes every post re-read the live pending /
    // confirmed mode inside the lock, so a late frame either
    // renders the final state or dedupes against it.
    private val capsulePostLock = Any()
    // Round 322: notification enqueue rate-limit guard. All
    // fields below are guarded by capsulePostLock. A deferred
    // refresh is coalesced into one trailing refresh that
    // re-reads the latest devices/pending/confirmed mode, so
    // the final ANC/Tắt state can never be the frame Android
    // silently dropped. Noise transitions also schedule one
    // forced verification repost after the safe window.
    private var lastCapsuleNotifyAtElapsedMs: Long? = null
    @Volatile
    private var capsuleTrailingScheduled = false
    @Volatile
    private var capsuleTrailingForceBudsRepost = false
    @Volatile
    private var capsuleTrailingGeneration = 0L
    // Round 384: keep the actual runnables so a new switch
    // can remove deferred work from the main queue instead
    // of leaving generation-stale callbacks to wake later.
    @Volatile
    private var capsuleTrailingRunnable: Runnable? = null
    @Volatile
    private var capsuleVerificationRunnable: Runnable? = null
    // Round 381: settled verification has its own slot. It
    // must not be coalesced into an already-scheduled
    // deferred animation refresh, which could fire before
    // the rate-limit window and leave no later final post.
    @Volatile
    private var capsuleVerificationGeneration = 0L
    private val lastPostedBudsNoiseMode =
        mutableMapOf<Int, GalaxyBudsNoiseMode?>()
    private val lastPostedBudsPendingMode =
        mutableMapOf<Int, GalaxyBudsNoiseMode?>()
    // Round 382: host-animated train phase last posted per
    // capsule: null = settled, false = travel, true = arrival.
    // Intermediate pending refreshes are suppressed so the
    // AnimatedVectorDrawable in SystemUI is never restarted
    // and notify() stays far below Android's ~5/sec update
    // rate limit that dropped frames and stuck Round 380/381.
    private val lastPostedBudsTrainArriving =
        mutableMapOf<Int, Boolean?>()
    // Round 386: when the travel drawable was actually
    // notified, per capsule. The host bar runs from that
    // moment, not from the tap, so arrival timing and
    // variant choice anchor here; anchoring at the tap
    // swapped to arrival while the real bar was still
    // mid-tube whenever the travel post itself was late.
    private val lastPostedBudsTrainTravelAtElapsedMs =
        mutableMapOf<Int, Long>()

    /** Latest travel-post time, for arrival scheduling. */
    internal fun budsTrainTravelPostedAtElapsedMs(): Long? =
        synchronized(capsulePostLock) {
            lastPostedBudsTrainTravelAtElapsedMs.values
                .maxOrNull()
        }
    // Round 385 diagnostic: capsule notify timestamps in
    // the last ten seconds, guarded by capsulePostLock.
    // Logged only on noise travel/arrival/settled posts so
    // a later-switch delay can be distinguished from rate
    // budget exhaustion without per-refresh log I/O.
    private val capsuleNotifyTimesMs =
        java.util.ArrayDeque<Long>()
    // Round 385: the host-train slider bitmap has only a
    // handful of visual states. Rebuilding its 330x76dp
    // bitmap on every travel/arrival/settled post caused
    // repeated allocation/GC beside the notify parcel.
    private val budsNoiseSliderBitmapCache =
        mutableMapOf<String, Bitmap>()
    private var lastBudsPair: ConnectedDeviceInfo? = null
    private var chargingInfoDelayScheduled = false
    private var chargingInfoDelayGeneration = 0L
    private var chargingInfoTickScheduled = false
    private var chargingInfoTickGeneration = 0L
    private var chargingInfoVisible = false
    private var chargingInfoCleanReposted = false
    // Round 98: the low-battery capsule no longer mirrors the
    // system notification's text (that text only moved when the
    // system re-posted, so the capsule looked frozen between
    // percents). What survives from the system record is only its
    // power-saving action and its remaining-time estimate, both
    // captured before the record is snoozed away.
    private var retainedLowBatteryPowerSavingAction: LowBatteryPowerSavingAction? = null
    private var lastSystemLowBatteryRemainingMinutes: Int? = null
    private var lastSystemLowBatteryPercent: Int = -1
    private var lastLowBatteryRemainingMinutes: Int? = null
    private val dischargePercentSamples = java.util.ArrayDeque<Pair<Long, Int>>()
    private var lastDischargeRatePercentPerMinute: Double? = null
    private var lastDischargeRateAtMs: Long = 0L
    private val chargingRateSamples = java.util.ArrayDeque<Pair<Long, Int>>()
    private val chargingPercentSamples = java.util.ArrayDeque<Pair<Long, Int>>()
    private var lastChargingRatePercentPerMinute: Double? = null
    private var lastChargingRateAtMs: Long = 0L
    private var callMirrorGenerationCounter = 0L
    private var animationGenerationCounter = 0L

    private data class AppIconAssets(
        val smallIcon: IconCompat?,
        val largeIconBitmap: Bitmap?
    )

    private data class NotificationCapsuleExpandedContent(
        val title: String,
        val body: String?,
        val image: Bitmap?
    )

    private data class NotificationCapsuleMessageLine(
        val conversationKey: String?,
        val text: String,
        val timestampMs: Long,
        val sourcePostTimeMs: Long,
        val sourceKey: String,
        val messageIndex: Int
    )

    private data class ChargingInfoSnapshot(
        val percent: Int,
        val title: String,
        val collapsedText: String,
        val expandedText: String,
        val iconRes: Int,
        val color: Int,
        val lowBattery: Boolean,
        val lowBatteryPowerSavingAction: LowBatteryPowerSavingAction? = null,
        // Raw estimate for the compact standby chip; null when there
        // is no estimate or the battery is already full (round 47).
        val remainingMinutes: Int? = null
    )

    private data class LowBatteryPowerSavingAction(
        val title: String,
        val pendingIntent: PendingIntent
    )

    private enum class ChargingInfoSpeed(
        val iconRes: Int,
        val color: Int
    ) {
        CHARGING(
            iconRes = R.drawable.ic_charging_bolt,
            color = CHARGING_INFO_FAST_COLOR
        ),
        FAST(
            iconRes = R.drawable.ic_charging_bolt,
            color = CHARGING_INFO_FAST_COLOR
        ),
        SUPER_FAST(
            iconRes = R.drawable.ic_charging_double_bolt,
            color = CHARGING_INFO_SUPER_FAST_COLOR
        ),
        SUPER_FAST_2(
            iconRes = R.drawable.ic_charging_double_bolt,
            color = CHARGING_INFO_SUPER_FAST_2_COLOR
        )
    }

    /**
     * Maximum number of messages to keep in chat history cache
     */
    private const val MAX_CHAT_HISTORY_MESSAGES = 7
    private const val LOCAL_ECHO_DUPLICATE_WINDOW_MS = 15_000L

    private fun buildThreadKey(sourcePackageName: String, conversationTitle: CharSequence?): String {
        return "${sourcePackageName}_${conversationTitle?.toString().orEmpty()}"
    }

    fun threadKeyForNotification(sbn: StatusBarNotification): String {
        // Use the same robust title resolution as the mirror-build paths so
        // cached ChatHistoryStore threads keep matching. No app label is
        // available here (no Context), so pass null — behavior stays identical
        // for well-formed notifications.
        val conversationTitle = resolveRobustConversationTitle(
            source = sbn.notification,
            appName = null
        )
            ?: sbn.notification.extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)
            ?: sbn.notification.extras.getCharSequence(Notification.EXTRA_TITLE)
        return buildThreadKey(sbn.packageName, conversationTitle)
    }

    /**
     * Robust Title Extraction — fixes the regression where the app label
     * ("Messenger", "Zalo") leaked into the conversation title, corrupting
     * both the Wear OS chat header and the [buildThreadKey] cache key
     * (e.g. "com.facebook.orca_Messenger" collided across ALL conversations).
     *
     * Priority order:
     * 1. [Notification.EXTRA_CONVERSATION_TITLE] (group chats)
     * 2. [Notification.EXTRA_TITLE] (1:1 chats)
     * 3. If both are blank or equal to the app label, infer the sender name
     *    from the Person objects inside [Notification.EXTRA_MESSAGES].
     *
     * Fully null-safe: returns null when no trustworthy title can be resolved
     * so callers decide their own fallback (never silently the app label).
     */

    private fun resolveRobustConversationTitle(source: Notification, appName: String?): CharSequence? {
        val extras = source.extras

        // Priority 1: EXTRA_CONVERSATION_TITLE (group chats)
        extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.let { 
            val sanitized = it.toString().trim()
            if (sanitized.isNotEmpty() && !sanitized.equals(appName, ignoreCase = true)) {
                return sanitized
            }
        }

        // Priority 2: EXTRA_TITLE (1:1 chats)
        extras.getCharSequence(Notification.EXTRA_TITLE)?.let { 
            val sanitized = it.toString().trim()
            if (sanitized.isNotEmpty() && !sanitized.equals(appName, ignoreCase = true)) {
                return sanitized
            }
        }

        // Priority 3: infer from the Person list inside EXTRA_MESSAGES —
        // most recent non-self sender name wins. Null-safe at every step.
        val selfDisplayName = runCatching { selfDisplayNameFromNotification(source) }.getOrNull()
        return runCatching {
            rawNotificationMessages(source)
                .asReversed()
                .firstNotNullOfOrNull { message ->
                    frameworkMessageSenderName(message)
                        ?.trim()
                        ?.takeIf { name ->
                            name.isNotEmpty() &&
                                !isSelfSender(name, selfDisplayName) &&
                                !name.equals(appName, ignoreCase = true)
                        }
                }
        }.getOrNull()
    }

    /**
     * Strips "$appName: " or "[AppName] " prefix from notification titles.
     * Example: "Messenger: little mom" → "little mom"
     */
    private fun stripAppNamePrefix(title: String, appName: String?): String {
        if (appName.isNullOrBlank()) return title
        
        val cleanedTitle = title
            .replace(Regex("^\\[?\\s*${Regex.escape(appName)}\\s*]?\\s*[:\\-–—]?\\s*", RegexOption.IGNORE_CASE), "")
            .trim()
        
        return if (cleanedTitle.isNotEmpty()) cleanedTitle else title
    }

    private fun deterministicSenderKey(threadKey: String, senderName: String): String {
        val normalized = senderName.trim().lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9_\\-.]+"), "_")
            .ifBlank { "unknown" }
        return "livebridge_sender_${threadKey.hashCode()}_$normalized"
    }

    private fun rawNotificationMessages(notification: Notification): List<Notification.MessagingStyle.Message> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            return emptyList()
        }
        @Suppress("DEPRECATION")
        return notification.extras
            .getParcelableArray(Notification.EXTRA_MESSAGES)
            ?.let(Notification.MessagingStyle.Message::getMessagesFromBundleArray)
            ?.filter { message -> !message.text.isNullOrBlank() }
            .orEmpty()
    }

    private fun frameworkMessageSenderName(message: Notification.MessagingStyle.Message): String? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            NotificationTextNormalizer.normalize(message.senderPerson?.name)
        } else {
            @Suppress("DEPRECATION")
            NotificationTextNormalizer.normalize(message.sender)
        }
    }

    private fun frameworkMessageSenderKey(
        threadKey: String,
        message: Notification.MessagingStyle.Message,
        senderName: String
    ): String {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            message.senderPerson?.key?.trim()?.takeIf { it.isNotEmpty() }
        } else {
            null
        } ?: deterministicSenderKey(threadKey, senderName)
    }

    private fun selfDisplayNameFromNotification(source: Notification, fallback: String = DEFAULT_LOCAL_USER_NAME): String {
        val extras = source.extras
        return NotificationTextNormalizer.normalize(
            extras.getCharSequence(Notification.EXTRA_SELF_DISPLAY_NAME)
        ) ?: runCatching {
            @Suppress("DEPRECATION")
            extras.getParcelable<android.app.Person>(Notification.EXTRA_MESSAGING_PERSON)
                ?.name
                ?.let(NotificationTextNormalizer::normalize)
        }.getOrNull() ?: fallback
    }

    private fun isSelfSender(senderName: String?, selfDisplayName: String?): Boolean {
        val normalizedSender = senderName?.trim()?.takeIf { it.isNotEmpty() } ?: return true
        val normalizedSelf = selfDisplayName?.trim()?.takeIf { it.isNotEmpty() }
        return (normalizedSelf != null && normalizedSender.equals(normalizedSelf, ignoreCase = true)) ||
            SELF_SENDER_NAMES.contains(normalizedSender.lowercase(Locale.ROOT))
    }

    private fun isSentConfirmationText(text: String?): Boolean {
        val trimmed = text?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        return SENT_CONFIRMATION_PATTERNS.any { it.matches(trimmed) }
    }

    private fun cacheRawNotificationMessages(
        threadKey: String,
        source: Notification,
        selfDisplayName: String
    ): List<ChatHistoryStore.ChatMessageSnapshot> {
        val messages = rawNotificationMessages(source).map { message ->
            val senderName = frameworkMessageSenderName(message)
            val isMe = isSelfSender(senderName, selfDisplayName)
            ChatHistoryStore.ChatMessageSnapshot(
                text = message.text ?: "",
                timestampMs = message.timestamp.takeIf { it > 0L } ?: System.currentTimeMillis(),
                senderName = senderName,
                senderKey = if (isMe || senderName.isNullOrBlank()) {
                    null
                } else {
                    frameworkMessageSenderKey(threadKey, message, senderName)
                },
                isMe = isMe
            )
        }
        ChatHistoryStore.upsertSourceMessages(threadKey, messages)
        return ChatHistoryStore.getMessages(threadKey)
    }

    private fun buildDeterministicMessagingStyle(
        threadKey: String,
        conversationTitle: CharSequence?,
        selfDisplayName: String,
        messages: List<ChatHistoryStore.ChatMessageSnapshot>,
        fallbackText: CharSequence
    ): NotificationCompat.MessagingStyle {
        val me = Person.Builder()
            .setName(selfDisplayName.ifBlank { DEFAULT_LOCAL_USER_NAME })
            .setKey(LOCAL_USER_PERSON_KEY)
            .build()
        val style = NotificationCompat.MessagingStyle(me)
        // For 1-1 chats, do NOT set conversationTitle.
        // Some OS variants (One UI Watch) fall back to the app label when
        // conversationTitle is set on a non-group chat. Instead, rely on the
        // Person.name of each remote sender message to display the header.
        // conversationTitle is intentionally omitted here for 1-1 chats.

        val renderMessages = messages.ifEmpty {
            listOf(
                ChatHistoryStore.ChatMessageSnapshot(
                    text = fallbackText,
                    timestampMs = System.currentTimeMillis(),
                    senderName = "Unknown",
                    senderKey = null,
                    isMe = false
                )
            )
        }

        renderMessages.takeLast(MAX_CHAT_HISTORY_MESSAGES).forEach { message ->
            val text = message.text
            if (message.isMe) {
                style.addMessage(text, message.timestampMs, null as Person?)
            } else {
                val senderName = message.senderName?.trim()?.takeIf { it.isNotEmpty() } ?: "Unknown"
                val senderPerson = Person.Builder()
                    .setName(senderName)
                    .setKey(message.senderKey ?: deterministicSenderKey(threadKey, senderName))
                    .build()
                style.addMessage(text, message.timestampMs, senderPerson)
            }
        }

        return style
    }

    private enum class MergedMessagingOrigin {
        SOURCE,
        HISTORY,
        PENDING
    }

    private data class MergedMessagingCandidate(
        val message: NotificationCompat.MessagingStyle.Message,
        val isLocalEcho: Boolean,
        val origin: MergedMessagingOrigin
    )

    private fun isExtractedLocalMessage(
        message: NotificationCompat.MessagingStyle.Message,
        styleUser: Person?,
        selfDisplayName: String
    ): Boolean {
        val senderPerson = message.person ?: return true
        val senderKey = senderPerson.key?.trim()?.takeIf { it.isNotEmpty() }
        val styleUserKey = styleUser?.key?.trim()?.takeIf { it.isNotEmpty() }
        if (senderKey != null && (senderKey == LOCAL_USER_PERSON_KEY || senderKey == styleUserKey)) {
            return true
        }

        val senderName = NotificationTextNormalizer.normalize(senderPerson.name) ?: return false
        return isSelfSender(senderName, selfDisplayName)
    }

    private fun historySnapshotToMessagingCandidate(
        threadKey: String,
        snapshot: ChatHistoryStore.ChatMessageSnapshot
    ): MergedMessagingCandidate {
        if (snapshot.isMe) {
            return MergedMessagingCandidate(
                NotificationCompat.MessagingStyle.Message(
                    snapshot.text,
                    snapshot.timestampMs,
                    null as Person?
                ),
                isLocalEcho = true,
                origin = MergedMessagingOrigin.HISTORY
            )
        }

        val senderName = snapshot.senderName
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: "Unknown"
        val senderPerson = Person.Builder()
            .setName(senderName)
            .setKey(snapshot.senderKey ?: deterministicSenderKey(threadKey, senderName))
            .build()
        return MergedMessagingCandidate(
            NotificationCompat.MessagingStyle.Message(
                snapshot.text,
                snapshot.timestampMs,
                senderPerson
            ),
            isLocalEcho = false,
            origin = MergedMessagingOrigin.HISTORY
        )
    }

    private fun buildMergedWearMessagingStyle(
        threadKey: String,
        extractedStyle: NotificationCompat.MessagingStyle?,
        conversationTitle: CharSequence?,
        selfDisplayName: String,
        fallbackMessages: List<ChatHistoryStore.ChatMessageSnapshot>,
        fallbackText: CharSequence,
        appName: String?
    ): NotificationCompat.MessagingStyle {
        val style = NotificationCompat.MessagingStyle(
            extractedStyle?.user ?: Person.Builder()
                .setName(selfDisplayName.ifBlank { DEFAULT_LOCAL_USER_NAME })
                .setKey(LOCAL_USER_PERSON_KEY)
                .build()
        )

        val isGroupConversation = extractedStyle?.isGroupConversation ?: false
        if (isGroupConversation) {
            // Only set conversationTitle for group chats.
            // For 1-1 chats, omitting conversationTitle forces the OS to use
            // Person.name as the header, avoiding One UI Watch showing the app label.
            val resolvedConversationTitle = extractedStyle?.conversationTitle ?: conversationTitle
            resolvedConversationTitle
                ?.toString()
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let { title ->
                    style.conversationTitle = title
                    style.isGroupConversation = true
                }
        }

        val sourceStyleCandidates = extractedStyle
            ?.messages
            .orEmpty()
            .filter { message -> !message.text.isNullOrBlank() }
            .map { message ->
                val isLocal = extractedStyle?.let { style ->
                    isExtractedLocalMessage(message, style.user, selfDisplayName)
                } ?: false
                val renderedMessage = if (isLocal) {
                    NotificationCompat.MessagingStyle.Message(
                        message.text,
                        message.timestamp,
                        null as Person?
                    )
                } else {
                    // ── FIX: Clean Person name from app prefix pollution ──
                    // Some apps (Messenger, Telegram, etc.) store Person names with
                    // app prefixes like "Messenger: Anh iu". One UI reads Person.name
                    // directly for popup headers, bypassing our EXTRA_TITLE overrides.
                    // We must create a new Person with the cleaned name to fix this.
                    val originalPerson = message.person
                    val cleanedPerson = if (originalPerson != null) {
                        val originalName = NotificationTextNormalizer.normalize(originalPerson.name)
                        val cleanedName = if (originalName != null) {
                            // Strip app name prefix from Person name (e.g. "Messenger: Name" → "Name")
                            stripAppNamePrefix(originalName, appName)
                        } else {
                            originalName
                        }
                        // Create a new Person with cleaned name, preserving key and other properties
                        Person.Builder()
                            .setName(cleanedName)
                            .setKey(originalPerson.key)
                            .setUri(originalPerson.uri)
                            .setBot(originalPerson.isBot)
                            .setImportant(originalPerson.isImportant)
                            .apply {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                                    originalPerson.icon?.let { setIcon(it) }
                                }
                            }
                            .build()
                    } else {
                        null
                    }
                    // Create a new Message with the cleaned Person, preserving text and timestamp
                    NotificationCompat.MessagingStyle.Message(
                        message.text,
                        message.timestamp,
                        cleanedPerson
                    )
                }
                MergedMessagingCandidate(
                    renderedMessage,
                    isLocalEcho = isLocal,
                    origin = MergedMessagingOrigin.SOURCE
                )
            }

        val storedHistoryCandidates = ChatHistoryStore.getMessages(threadKey)
            .ifEmpty { fallbackMessages }
            .asSequence()
            .filter { snapshot -> snapshot.text.toString().trim().isNotEmpty() }
            .map { snapshot -> historySnapshotToMessagingCandidate(threadKey, snapshot) }
            .toList()

        val pendingReplyCandidate = ChatHistoryStore.getPendingReplyText(threadKey)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { pendingText ->
                if (storedHistoryCandidates.any { candidate ->
                        candidate.isLocalEcho &&
                        candidate.message.text?.toString()?.trim() == pendingText
                    }
                ) {
                    null
                } else {
                    MergedMessagingCandidate(
                        NotificationCompat.MessagingStyle.Message(
                            pendingText,
                            System.currentTimeMillis(),
                            null as Person?
                        ),
                        isLocalEcho = true,
                        origin = MergedMessagingOrigin.PENDING
                    )
                }
            }

        val mergedCandidates = mergeMessagingCandidates(
            sourceStyleCandidates + storedHistoryCandidates + listOfNotNull(pendingReplyCandidate)
        )

        if (mergedCandidates.isEmpty()) {
            buildDeterministicMessagingStyle(
                threadKey = threadKey,
                conversationTitle = conversationTitle,
                selfDisplayName = selfDisplayName,
                messages = fallbackMessages,
                fallbackText = fallbackText
            ).messages.forEach(style::addMessage)
            return style
        }

        mergedCandidates
            .takeLast(MAX_CHAT_HISTORY_MESSAGES)
            .forEach { candidate -> style.addMessage(candidate.message) }
        return style
    }

    private fun mergeMessagingCandidates(
        candidates: List<MergedMessagingCandidate>
    ): List<MergedMessagingCandidate> {
        val merged = mutableListOf<MergedMessagingCandidate>()
        candidates
            .filter { candidate -> !candidate.message.text.isNullOrBlank() }
            .sortedWith(
                compareBy<MergedMessagingCandidate> { candidate ->
                    candidate.message.timestamp.takeIf { it > 0L } ?: Long.MAX_VALUE
                }.thenBy { candidate ->
                    candidate.message.text?.toString()?.trim().orEmpty()
                }
            )
            .forEach { candidate ->
                val normalizedText = normalizeMergeText(candidate.message.text)
                val timestamp = candidate.message.timestamp.takeIf { it > 0L } ?: 0L
                val duplicateIndex = merged.indexOfFirst { existing ->
                    val existingTimestamp = existing.message.timestamp.takeIf { it > 0L } ?: 0L
                    val exactTimestampDuplicate = existingTimestamp > 0L &&
                        timestamp > 0L &&
                        existingTimestamp == timestamp
                    val localEchoDuplicate = existing.isLocalEcho &&
                        candidate.isLocalEcho &&
                        existing.origin != candidate.origin &&
                        kotlin.math.abs(existingTimestamp - timestamp) <= LOCAL_ECHO_DUPLICATE_WINDOW_MS
                    normalizeMergeText(existing.message.text) == normalizedText &&
                        (exactTimestampDuplicate || localEchoDuplicate)
                }

                if (duplicateIndex < 0) {
                    merged += candidate
                } else if (candidate.isLocalEcho && !merged[duplicateIndex].isLocalEcho) {
                    merged[duplicateIndex] = candidate
                }
            }
        return merged.sortedBy { candidate ->
            candidate.message.timestamp.takeIf { it > 0L } ?: Long.MAX_VALUE
        }
    }

    private fun normalizeMergeText(value: CharSequence?): String {
        return value
            ?.toString()
            ?.trim()
            ?.replace(Regex("\\s+"), " ")
            .orEmpty()
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return
        }

        val prefs = ConverterPrefs(context)
        val soundEnabled = prefs.getConvertedNotificationSoundEnabled()
        val vibrationEnabled = prefs.getConvertedNotificationVibrationEnabled()
        val signature = "${NativeAppStrings.language(context)}|${prefs.getHideLockscreenContentEnabled()}|$soundEnabled|$vibrationEnabled"
        val now = SystemClock.elapsedRealtime()
        if (signature == channelSignature && now - channelsCheckedAt < 60_000L) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        MirrorNotificationChannel.entries.forEach { channel ->
            ensureMirrorChannel(manager, context, channel, audible = false, vibrating = false)
            if (soundEnabled || vibrationEnabled) {
                ensureMirrorChannel(manager, context, channel, soundEnabled, vibrationEnabled)
            }
        }
        channelSignature = signature
        channelsCheckedAt = now
    }

    private fun ensureMirrorChannel(
        manager: NotificationManager,
        context: Context,
        channel: MirrorNotificationChannel,
        audible: Boolean,
        vibrating: Boolean
    ) {
        // Delete legacy/poisoned channel IDs that the OS may have cached
        // with incorrect (silent) settings. This forces Android to use the
        // newly-created channel with correct sound/vibration config.
        if (channel == MirrorNotificationChannel.ALERTS) {
            // v1/v2 may have been created silent by early merged
            // builds, and v3 was IMPORTANCE_HIGH, which pops up /
            // auto-opens the Now Bar. The app cannot lower an
            // existing channel's importance, so drop every legacy
            // variant and let v4 be created IMPORTANCE_DEFAULT.
            LEGACY_ALERTS_CHANNEL_IDS.forEach { legacyId ->
                runCatching { manager.deleteNotificationChannel(legacyId) }
            }
        }
        // Round 432: drop this route's legacy HIGH-importance
        // channel (and its sound/vibration variants). Android
        // will not lower an existing channel, so deleting the
        // old id is what makes an over-the-top install pick up
        // the no-peek DEFAULT channel below.
        channel.legacyId?.let { legacyId ->
            listOf("", "_sound", "_vibration", "_sound_vibration")
                .forEach { suffix ->
                    runCatching {
                        manager.deleteNotificationChannel(legacyId + suffix)
                    }
                }
        }
        if (channel == MirrorNotificationChannel.CONNECTED_DEVICES ||
            channel == MirrorNotificationChannel.CHARGING_INFO
        ) {
            listOf(
                "livebridge_connected_devices",
                "livebridge_connected_devices_v2",
                "livebridge_charging_info",
                "livebridge_charging_info_v2"
            ).forEach { legacyId ->
                runCatching { manager.deleteNotificationChannel(legacyId) }
            }
        }
        val lockscreenVisibility = mirrorChannelLockscreenVisibility(context)
        val channelId = channel.id(audible, vibrating)
        val current = manager.getNotificationChannel(channelId)
        if (current == null) {
            manager.createNotificationChannel(createChannel(context, channel, audible, vibrating))
            return
        }

        val channelText = mirrorChannelText(context, channel, audible, vibrating)
        val shouldUpdate =
            current.name?.toString() != channelText.name ||
                    current.description != channelText.description ||
                    current.lockscreenVisibility != lockscreenVisibility
        if (!shouldUpdate) {
            return
        }

        current.name = channelText.name
        current.description = channelText.description
        current.lockscreenVisibility = lockscreenVisibility
        manager.createNotificationChannel(current)
    }

    private fun createChannel(
        context: Context,
        channel: MirrorNotificationChannel,
        audible: Boolean,
        vibrating: Boolean
    ): NotificationChannel {
        // The ALERTS channel exists to make chat notifications ring and
        // vibrate (the fork's original design); it must never be created
        // silent, even for the base (non-variant) id that publish paths use.
        // Round 398: but it must not pop up. IMPORTANCE_DEFAULT keeps
        // sound/vibration and shade/Now Bar presence without the
        // heads-up pop-up IMPORTANCE_HIGH triggers on Samsung.
        // Round 575: trio channels stay silent even when the
        // converted-notification sound/vibration prefs are on,
        // so IMPORTANCE_MAX ranks without peeking/auto-open.
        val trioChannel = channel == MirrorNotificationChannel.BUDS_CAPSULE ||
            channel == MirrorNotificationChannel.WATCH_CAPSULE ||
            channel == MirrorNotificationChannel.FIT_CAPSULE ||
            channel == MirrorNotificationChannel.HEADPHONES_CAPSULE ||
            channel == MirrorNotificationChannel.CHARGING_INFO
        val effectiveAudible = !trioChannel &&
            (audible || channel == MirrorNotificationChannel.ALERTS)
        val effectiveVibrating = !trioChannel &&
            (vibrating || channel == MirrorNotificationChannel.ALERTS)
        val channelText = mirrorChannelText(context, channel, audible, vibrating)
        return NotificationChannel(
            channel.id(audible, vibrating),
            channelText.name,
            if (channel == MirrorNotificationChannel.BUDS_CAPSULE ||
                channel == MirrorNotificationChannel.WATCH_CAPSULE ||
                channel == MirrorNotificationChannel.FIT_CAPSULE ||
                channel == MirrorNotificationChannel.HEADPHONES_CAPSULE ||
                channel == MirrorNotificationChannel.CHARGING_INFO
            ) {
                trioCapsuleChannelImportance()
            } else {
                // Alerts and every other converted/capsule route:
                // DEFAULT, never HIGH, so no app route can peek.
                capsuleChannelImportance()
            }
        ).apply {
            description = channelText.description
            enableVibration(effectiveVibrating)
            if (effectiveVibrating && channel == MirrorNotificationChannel.ALERTS) {
                vibrationPattern = longArrayOf(0, 200, 100, 200)
            }
            if (effectiveAudible) {
                setSound(
                    RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
            } else {
                setSound(null, null)
            }
            lockscreenVisibility = mirrorChannelLockscreenVisibility(context)
        }
    }

    private fun mirrorChannelLockscreenVisibility(context: Context): Int {
        return if (ConverterPrefs(context).getHideLockscreenContentEnabled()) {
            Notification.VISIBILITY_SECRET
        } else {
            Notification.VISIBILITY_PUBLIC
        }
    }

    fun clearRuntimeState() {
        LiveUpdateNotificationListenerService.invalidateSnapshotCache()
        synchronized(stateLock) {
            sbnToAggregateKey.clear()
            aggregateStates.clear()
            sbnToOtpAggregateKey.clear()
            sbnToOtpSourceKey.clear()
            otpSourceStates.clear()
            otpAggregateStates.clear()
            otpAnimationGenerations.clear()
            smartAnimationGenerations.clear()
            smartAnimationStates.clear()
            callMirrorStates.clear()
            mirrorKeysByNotificationId.clear()
            mirrorNotificationIdsByKey.clear()
            sourceSnapshotsByMirrorKey.clear()
            threadKeysByMirrorKey.clear()
            userDismissedMirrorKeys.clear()
            sourceContentRevisions.clear()
            programmaticMirrorCancelDeadlines.clear()
            bypassContentHashes.clear()
            notificationCapsuleIds.clear()
            chargingInfoDelayScheduled = false
            chargingInfoDelayGeneration += 1
            chargingInfoVisible = false
            chargingFirstPostedWhenMs = 0L
            retainedLowBatteryPowerSavingAction = null
            lastSystemLowBatteryRemainingMinutes = null
            lastSystemLowBatteryPercent = -1
            lastLowBatteryRemainingMinutes = null
            dischargePercentSamples.clear()
            chargingPercentSamples.clear()
            chargingRateSamples.clear()
        }
        synchronized(appIconCacheLock) {
            appIconCache.clear()
            missingAppIconPackages.clear()
        }
        ChatHistoryStore.clear()
    }

    fun cancelAllMirrored(context: Context) {
        clearRuntimeState()
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val manager = NotificationManagerCompat.from(context)
        notificationManager.activeNotifications
            .filter { isMirrorNotificationChannel(it.notification.channelId) }
            .forEach { statusBarNotification ->
                manager.cancel(statusBarNotification.id)
            }
    }

    fun refreshWeatherMirrors(context: Context, prefs: ConverterPrefs): Int {
        val candidates = synchronized(stateLock) {
            val weatherSources = aggregateStates
                .filterKeys { smartRuleIdFromAggregateKey(it) == "weather" }
                .values
                .flatMap { state -> state.sourcesBySbnKey.values.map { it.sbn } }
            (weatherSources + sourceSnapshotsByMirrorKey.values)
                .distinctBy { it.key }
        }
        var refreshed = 0
        candidates.forEach { sbn ->
            if (maybeMirror(context, prefs, sbn).mirrored) {
                refreshed += 1
            }
        }
        return refreshed
    }

    fun cancelWeatherMirrors(context: Context): Int {
        val manager = NotificationManagerCompat.from(context)
        val aggregateKeys = synchronized(stateLock) {
            aggregateStates.keys
                .filter { smartRuleIdFromAggregateKey(it) == "weather" }
                .toList()
        }
        if (aggregateKeys.isEmpty()) {
            return 0
        }

        val notificationIds = synchronized(stateLock) {
            aggregateKeys.map { aggregateKey ->
                val state = aggregateStates.remove(aggregateKey)
                state?.activeSbnKeys?.forEach { sbnKey ->
                    if (sbnToAggregateKey[sbnKey] == aggregateKey) {
                        sbnToAggregateKey.remove(sbnKey)
                    }
                }
                smartAnimationGenerations.remove(aggregateKey)
                smartAnimationStates.remove(aggregateKey)
                sourceSnapshotsByMirrorKey.remove(aggregateKey)
                threadKeysByMirrorKey.remove(aggregateKey)
                mirrorIdForKey(aggregateKey)
            }
        }
        notificationIds.forEach { cancelMirroredNotification(manager, it) }
        return notificationIds.size
    }

    fun cancelCallMirrors(context: Context): Int {
        val manager = NotificationManagerCompat.from(context)
        val stateNotificationIds = synchronized(stateLock) {
            val keys = callMirrorStates.keys.toList()
            callMirrorStates.clear()
            keys.map(::mirrorIdForKey)
        }
        val activeNotificationIds = runCatching {
            val notificationManager =
                context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    ?: return@runCatching emptyList()
            notificationManager.activeNotifications
                .filter {
                    MirrorNotificationChannel.CALLS.matches(it.notification.channelId)
                }
                .map { it.id }
        }.getOrDefault(emptyList())
        val notificationIds = (stateNotificationIds + activeNotificationIds).distinct()
        notificationIds.forEach { notificationId ->
            cancelMirroredNotification(manager, notificationId)
        }
        return notificationIds.size
    }

    fun refreshNotificationCapsule(
        context: Context,
        prefs: ConverterPrefs,
        snapshots: Collection<StatusBarNotification>
    ): Int {
        if (
            !prefs.getSmartNotificationCapsuleEnabled() ||
            !prefs.getConverterEnabled() ||
            DeviceBlocker.isBlockedDevice()
        ) {
            cancelNotificationCapsule(context)
            return 0
        }

        val childGroupKeys = snapshots
            .asSequence()
            .filterNot { sbn -> sbn.packageName == context.packageName }
            .filterNot { sbn -> sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0 }
            .map { sbn -> sbn.groupKey }
            .filter { groupKey -> groupKey.isNotBlank() }
            .toSet()
        val candidates = snapshots
            .asSequence()
            .filter { sbn -> isNotificationCapsuleCandidate(context, prefs, sbn) }
            .distinctBy { sbn -> sbn.key }
            .toList()
        val sources = candidates
            .filter { sbn ->
                sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0 ||
                    sbn.groupKey !in childGroupKeys
            }
            .sortedByDescending { sbn -> notificationCapsuleRecencyTime(sbn) }
        if (sources.isEmpty()) {
            cancelNotificationCapsule(context)
            return 0
        }

        val visibleSources = sources
            .filterNot { sbn -> prefs.isNotificationCapsulePackageExcluded(sbn.packageName) }
        if (visibleSources.isEmpty()) {
            cancelNotificationCapsule(context)
            return 0
        }

        val totalCount = visibleSources.sumOf { sbn ->
            notificationCapsuleItemCount(sbn.notification)
        }
        ensureChannel(context)
        val manager = NotificationManagerCompat.from(context)
        val desiredIds = mutableSetOf<Int>()
        val appGroups = visibleSources
            .groupBy { sbn -> sbn.packageName.lowercase(Locale.ROOT) }
            .values
            .sortedByDescending { group ->
                group.maxOfOrNull { sbn -> notificationCapsuleRecencyTime(sbn) } ?: 0L
            }

        fun postGeneralCapsule(generalSources: List<StatusBarNotification>) {
            if (generalSources.isEmpty()) {
                return
            }
            desiredIds.add(NOTIFICATION_CAPSULE_ID)
            val count = generalSources.sumOf { sbn ->
                notificationCapsuleItemCount(sbn.notification)
            }
            val title = notificationCapsuleTitle(context, count)
            val appNames = generalSources
                .map { sbn -> notificationCapsuleAppLabel(context, sbn.packageName) }
                .distinct()
                .take(NOTIFICATION_CAPSULE_MAX_APP_NAMES)
                .joinToString(", ")
            val notification = buildNotificationCapsuleNotification(
                context = context,
                title = title,
                description = appNames,
                postTime = generalSources.maxOfOrNull { sbn ->
                    notificationCapsuleRecencyTime(sbn)
                }
                    ?: System.currentTimeMillis(),
                notificationId = NOTIFICATION_CAPSULE_ID,
                smallIcon = IconCompat.createWithResource(
                    context,
                    R.drawable.ic_notification_capsule
                ),
                largeIcon = null,
                clearSourceKeys = generalSources.map { sbn -> sbn.key },
                showClearAction = prefs.getNotificationCapsuleClearActionEnabled()
            )
            notifyNotificationCapsule(manager, NOTIFICATION_CAPSULE_ID, notification)
        }

        fun postAppCapsule(groupSources: List<StatusBarNotification>) {
            if (groupSources.isEmpty()) {
                return
            }
            val packageName = groupSources.first().packageName
            val notificationId = notificationCapsuleIdForPackage(packageName)
            desiredIds.add(notificationId)
            val count = groupSources.sumOf { sbn ->
                notificationCapsuleItemCount(sbn.notification)
            }
            val appName = notificationCapsuleAppLabel(context, packageName)
            val countText = notificationCapsuleTitle(context, count)
            val expandedContent = notificationCapsuleExpandedContent(
                context = context,
                sources = groupSources,
                fallbackTitle = appName
            )
            val appIconAssets = resolveAppIconAssets(context, packageName)
            val notification = buildNotificationCapsuleNotification(
                context = context,
                title = appName,
                description = countText,
                expandedTitle = expandedContent.title,
                expandedDescription = expandedContent.body ?: countText,
                expandedImage = expandedContent.image,
                postTime = groupSources.maxOfOrNull { sbn ->
                    notificationCapsuleRecencyTime(sbn)
                }
                    ?: System.currentTimeMillis(),
                notificationId = notificationId,
                smallIcon = appIconAssets?.smallIcon ?: IconCompat.createWithResource(
                    context,
                    R.drawable.ic_notification_capsule
                ),
                largeIcon = appIconAssets?.largeIconBitmap,
                contentIntent = notificationCapsuleSourceContentIntent(groupSources),
                clearSourceKeys = groupSources.map { sbn -> sbn.key },
                showClearAction = prefs.getNotificationCapsuleClearActionEnabled()
            )
            notifyNotificationCapsule(manager, notificationId, notification)
        }

        if (
            prefs.getNotificationCapsuleSmartEnabled() &&
            appGroups.size == 1
        ) {
            postAppCapsule(appGroups.first())
        } else if (
            !prefs.getNotificationCapsuleSmartEnabled() &&
            prefs.getNotificationCapsuleMode() == "per_app"
        ) {
            appGroups.forEach(::postAppCapsule)
        } else {
            postGeneralCapsule(visibleSources)
        }

        cancelStaleNotificationCapsules(context, desiredIds)
        return totalCount
    }

    fun cancelNotificationCapsule(context: Context) {
        val ids = mutableSetOf(NOTIFICATION_CAPSULE_ID)
        synchronized(stateLock) {
            ids.addAll(notificationCapsuleIds)
            notificationCapsuleIds.clear()
        }
        ids.addAll(activeNotificationCapsuleIds(context))
        val manager = NotificationManagerCompat.from(context)
        ids.forEach { notificationId ->
            runCatching {
                manager.cancel(notificationId)
            }.onFailure { error ->
                Log.e(TAG, "Failed to cancel notification capsule", error)
            }
        }
    }

    fun refreshChargingInfo(
        context: Context,
        prefs: ConverterPrefs,
        batteryIntent: Intent? = null,
        activeNotifications: Collection<StatusBarNotification> = emptyList(),
        delayAppearance: Boolean = true
    ): Boolean {
        // Round 100 probe: list SystemUI's battery drawables so
        // the capsule can use Samsung's own low/critical icons.
        SystemUiIconProbe.runOnce(context)
        if (
            !prefs.getSmartChargingInfoEnabled() ||
            !prefs.getConverterEnabled() ||
            DeviceBlocker.isBlockedDevice()
        ) {
            cancelChargingInfo(context)
            return false
        }

        val snapshot = resolveChargingInfoSnapshot(
            context = context,
            batteryIntent = batteryIntent ?: stickyBatteryIntent(context)
        )
        if (snapshot == null) {
            cancelChargingInfo(context)
            return false
        }

        if (delayAppearance && !snapshot.lowBattery && !isChargingInfoActive(context)) {
            scheduleChargingInfoAppearance(context)
            return false
        }

        ensureChannel(context)
        val notification = buildChargingInfoNotification(context, snapshot)
        // Round 647: lock -> shade flip clean-reposts
        // charging once, like the device tiers, so the
        // shade host resorts it below Watch/Fit instead
        // of keeping its neutral lock row. While locked
        // this is always false: the lock pill updates
        // in place and never moves by itself.
        val rankingCleanRepost =
            nowBarRankingTransitionCleanRepost(
                locked = isKeyguardShowing(context),
                previousSignature = null,
                activeSortKey = activeNotificationSortKey(
                    context, CHARGING_INFO_ID
                )
            )
        val posted = runCatching {
            // Round 403: first post per process cancels any
            // surviving charging notification and reposts, so
            // Samsung rebuilds a pill it stopped drawing.
            if (!chargingInfoCleanReposted ||
                rankingCleanRepost
            ) {
                NotificationManagerCompat.from(context)
                    .cancel(CHARGING_INFO_ID)
                chargingInfoCleanReposted = true
                Log.i(
                    TAG,
                    "Charging capsule clean repost " +
                        "ranking=$rankingCleanRepost"
                )
            }
            logCapsuleEligibility(
                context, "charging", CHARGING_INFO_ID, notification
            )
            NotificationManagerCompat.from(context).notify(CHARGING_INFO_ID, notification)
            synchronized(stateLock) {
                chargingInfoDelayScheduled = false
                chargingInfoDelayGeneration += 1
                chargingInfoVisible = true
            }
        }.onFailure { error ->
            Log.e(TAG, "Failed to post charging info capsule", error)
        }.isSuccess
        // Re-check every 30 seconds so the remaining-time estimate
        // tracks instead of only moving when a battery broadcast
        // lands (owner request, round 44). Round 98 extends the tick
        // to low battery too: the discharge estimate now comes from
        // LiveBridge's own rate, which refines as samples age, so a
        // periodic re-post keeps it fresh between percent changes.
        if (posted) {
            scheduleChargingInfoTick(context)
        } else {
            stopChargingInfoTicker()
        }
        return posted
    }

    fun cancelChargingInfo(context: Context) {
        synchronized(stateLock) {
            chargingInfoDelayScheduled = false
            chargingInfoDelayGeneration += 1
            chargingInfoTickScheduled = false
            chargingInfoTickGeneration += 1
            chargingInfoVisible = false
            chargingFirstPostedWhenMs = 0L
            retainedLowBatteryPowerSavingAction = null
            lastSystemLowBatteryRemainingMinutes = null
            lastSystemLowBatteryPercent = -1
            lastLowBatteryRemainingMinutes = null
            dischargePercentSamples.clear()
            chargingPercentSamples.clear()
            chargingRateSamples.clear()
        }
        runCatching {
            NotificationManagerCompat.from(context).cancel(CHARGING_INFO_ID)
        }.onFailure { error ->
            Log.e(TAG, "Failed to cancel charging info capsule", error)
        }
    }

    // Connected-devices capsule (tier 1, round 71): driven by the
    // Bluetooth stack via the listener's device monitoring, NOT by
    // notifications, so accessories that never post one (a Galaxy
    // Watch on One UI 9) still appear. Same self-operating shape
    // as the charging capsule: fixed id, own channel, Samsung
    // bridge with lockscreenOnly = false so it also lives on the
    // standby/AOD Now Bar.
    @Volatile
    private var lastConnectedDevices: List<ConnectedDeviceInfo> = emptyList()

    /**
     * Round 632: one display reading for the Buds segment
     * surface, shared by the card builder and the listener
     * repost trigger so they can never disagree. Every
     * display state is read: the folded cover lock pill
     * can be DOZE, and a secondary cover panel reporting
     * ON must not shrink the main screen (policy decides).
     */
    internal fun budsSegmentSurface(
        context: Context
    ): Pair<BudsNowBarSegmentScalePolicy.Surface, String> {
        val readings = mutableListOf<
            BudsNowBarSegmentScalePolicy.DisplayReading
        >()
        runCatching {
            context.getSystemService(DisplayManager::class.java)
                ?.displays
                ?.forEach { display ->
                    val size = Point()
                    display.getRealSize(size)
                    readings += BudsNowBarSegmentScalePolicy
                        .DisplayReading(
                            widthPx = size.x,
                            heightPx = size.y,
                            state = when (display.state) {
                                android.view.Display.STATE_ON,
                                android.view.Display.STATE_ON_SUSPEND ->
                                    BudsNowBarSegmentScalePolicy
                                        .DisplayState.ON
                                android.view.Display.STATE_DOZE,
                                android.view.Display.STATE_DOZE_SUSPEND ->
                                    BudsNowBarSegmentScalePolicy
                                        .DisplayState.DOZE
                                android.view.Display.STATE_OFF ->
                                    BudsNowBarSegmentScalePolicy
                                        .DisplayState.OFF
                                else -> BudsNowBarSegmentScalePolicy
                                    .DisplayState.OTHER
                            },
                            isDefault = display.displayId ==
                                android.view.Display.DEFAULT_DISPLAY
                        )
                }
        }
        val surface = BudsNowBarSegmentScalePolicy
            .surfaceForDisplays(readings)
        val detail = readings.joinToString(",") {
            "${it.widthPx}x${it.heightPx}:${it.state}" +
                if (it.isDefault) ":default" else ""
        }
        return surface to detail
    }

    /**
     * Round 312: animation-frame refresh reuses the last scan
     * result instead of rescanning Bluetooth at display rate;
     * only the pending thumb progress changes between frames.
     */
    internal fun refreshConnectedDevicesCapsuleCached(
        context: Context
    ): Boolean {
        val devices = lastConnectedDevices
        if (devices.isEmpty()) return false
        return refreshConnectedDevicesCapsule(
            context, ConverterPrefs(context), devices
        )
    }

    internal fun refreshConnectedDevicesCapsule(
        context: Context,
        prefs: ConverterPrefs,
        devices: List<ConnectedDeviceInfo>
    ): Boolean = synchronized(capsulePostLock) {
        refreshConnectedDevicesCapsuleLocked(context, prefs, devices)
    }

    /**
     * Round 370: called once from the listener service's
     * onCreate. The next Buds capsule post for each pair
     * cancels the surviving notification id and posts the
     * same data again so Samsung rebuilds the standby pill;
     * scans after that dedupe normally.
     */
    internal fun requestBudsCapsuleCleanRepost() {
        synchronized(capsulePostLock) {
            cleanRepostedBudsCapsuleIds.clear()
            lastPostedBudsCapsuleStyleVersions.clear()
        }
    }

    /**
     * Round 322: schedule one coalesced trailing capsule
     * refresh. Caller must hold [capsulePostLock]. The runnable
     * re-reads [lastConnectedDevices] plus live pending /
     * confirmed noise state at execution time, never a stale
     * captured frame. [forceBudsRepost] is the verification
     * pass for a noise transition: even if the signature is
     * unchanged, the final state is posted once more after
     * the rate-limit window, in case Android dropped the
     * first final frame.
     */
    private fun scheduleCapsuleTrailingRefreshLocked(
        context: Context,
        delayMs: Long,
        forceBudsRepost: Boolean
    ) {
        if (forceBudsRepost) {
            capsuleTrailingForceBudsRepost = true
        }
        if (capsuleTrailingScheduled) return
        capsuleTrailingScheduled = true
        val generation = ++capsuleTrailingGeneration
        val appContext = context.applicationContext
        val runnable = Runnable {
            synchronized(capsulePostLock) {
                if (generation != capsuleTrailingGeneration) {
                    return@synchronized
                }
                capsuleTrailingScheduled = false
                capsuleTrailingRunnable = null
                val force = capsuleTrailingForceBudsRepost
                capsuleTrailingForceBudsRepost = false
                Log.i(
                    TAG,
                    "Buds capsule trailing refresh force=$force"
                )
                refreshConnectedDevicesCapsuleLocked(
                    appContext,
                    ConverterPrefs(appContext),
                    lastConnectedDevices,
                    forceBudsRepost = force,
                    isTrailingVerification = force
                )
            }
        }
        capsuleTrailingRunnable = runnable
        mainHandler.postDelayed(
            runnable, delayMs.coerceAtLeast(1L)
        )
    }

    /** Caller must hold [capsulePostLock]. */
    private fun cancelCapsuleTrailingRefreshLocked() {
        capsuleTrailingGeneration += 1
        capsuleTrailingScheduled = false
        capsuleTrailingForceBudsRepost = false
        capsuleVerificationGeneration += 1
        capsuleTrailingRunnable?.let {
            mainHandler.removeCallbacks(it)
        }
        capsuleTrailingRunnable = null
        capsuleVerificationRunnable?.let {
            mainHandler.removeCallbacks(it)
        }
        capsuleVerificationRunnable = null
    }

    /**
     * Round 384: a new noise switch supersedes every
     * deferred capsule post from the previous switch.
     * Removing them from the main queue prevents a stale
     * trailing/verification refresh from landing beside
     * the new travel post, restarting the host AVD or
     * consuming notification update budget. The travel
     * post itself carries the latest battery/device state.
     */
    internal fun cancelBudsCapsuleDeferredPosts() {
        // Deliberately lock-free: a tap must not wait for
        // an in-progress capsule build just to cancel old
        // deferred work. Generation checks under the lock
        // make any schedule/cancel race harmless.
        capsuleTrailingGeneration += 1
        capsuleVerificationGeneration += 1
        capsuleTrailingRunnable?.let {
            mainHandler.removeCallbacks(it)
        }
        capsuleTrailingRunnable = null
        capsuleVerificationRunnable?.let {
            mainHandler.removeCallbacks(it)
        }
        capsuleVerificationRunnable = null
        capsuleTrailingScheduled = false
        capsuleTrailingForceBudsRepost = false
    }

    /**
     * Round 381: guaranteed settled-frame verification after
     * a noise switch. Separate from the deferred trailing
     * slot; a newer pending switch supersedes it and gets
     * its own verification when it settles.
     */
    internal fun scheduleBudsCapsuleSettledVerification(
        context: Context,
        modeCount: Int = 2
    ) {
        val appContext = context.applicationContext
        synchronized(capsulePostLock) {
            val generation = ++capsuleVerificationGeneration
            capsuleVerificationRunnable?.let {
                mainHandler.removeCallbacks(it)
            }
            val runnable = Runnable {
                synchronized(capsulePostLock) {
                    if (generation !=
                        capsuleVerificationGeneration
                    ) {
                        return@synchronized
                    }
                    capsuleVerificationRunnable = null
                    val devices = lastConnectedDevices
                    val stillPending = devices.any {
                        it.budsModel != null &&
                            GalaxyBudsSppClient.pendingMode(
                                it.address, it.budsModel
                            ) != null
                    }
                    if (devices.isEmpty() || stillPending) {
                        return@synchronized
                    }
                    Log.i(
                        TAG,
                        "Buds capsule settled verification"
                    )
                    refreshConnectedDevicesCapsuleLocked(
                        appContext,
                        ConverterPrefs(appContext),
                        devices,
                        forceBudsRepost = true,
                        isTrailingVerification = true
                    )
                }
            }
            capsuleVerificationRunnable = runnable
            mainHandler.postDelayed(
                runnable,
                GalaxyBudsCapsulePostPolicy
                    .settledVerificationDelayMs(modeCount)
            )
        }
    }

    private fun refreshConnectedDevicesCapsuleLocked(
        context: Context,
        prefs: ConverterPrefs,
        devices: List<ConnectedDeviceInfo>,
        forceBudsRepost: Boolean = false,
        isTrailingVerification: Boolean = false
    ): Boolean {
        lastConnectedDevices = devices
        if (
            !prefs.getSmartExternalDevicesEnabled() ||
            !prefs.getConverterEnabled() ||
            DeviceBlocker.isBlockedDevice()
        ) {
            cancelConnectedDevicesCapsule(context)
            return false
        }
        // Round 157: devices the owner switched off in the app
        // (Network & Connections) never reach the Now Bar.
        val visibleDevices = CurrentHeadphonesPolicy.filter(
            devices.filter {
                prefs.isDeviceCapsuleEnabled(it)
            }
        )
        if (visibleDevices.isEmpty()) {
            cancelConnectedDevicesCapsule(context)
            return false
        }
        ensureChannel(context)
        // Round 153: Galaxy Buds pairs leave the shared devices
        // capsule and each get their own pill, so their battery
        // detail and noise-mode segment survive a watch being
        // connected at the same time (the owner's Watch FE +
        // Buds3 case). Everything else keeps the shared capsule,
        // which now counts only the non-Buds devices.
        // Round 154: one physical pair can appear twice in the
        // scan (LE + classic Bluetooth entries with different
        // addresses, same name/model — the owner's Buds3 showed
        // as two identical cards). Group those duplicates into
        // one pill, preferring the entry that already carries
        // the SPP detail, then one with a battery value.
        // Round 296: a pair shows provisional (name + stack
        // battery, no invented L/R) on scan/ACL before SPP
        // detail, shows detail once live, and hides on
        // disconnect (sessionConnected=false + detailKnown, or
        // an explicit ACL/SPP disconnect) and when both
        // earbuds are in the closed case (Round 191).
        var budsPairs = budsPairRepresentatives(visibleDevices)
            .filter { budsPillVisible(it) }
            .map { buds ->
                // Round 639: custom colour rides into
                // signature/build so picking one reposts
                // the Buds pill exactly once.
                buds.capsuleKeyVariants
                    .firstNotNullOfOrNull { key ->
                        prefs.getBudsThemeColorArgb(key)
                    }?.let { chosen ->
                        buds.copy(budsThemeColorArgb = chosen)
                    } ?: buds
            }
        if (budsPairs.isNotEmpty()) {
            lastBudsPair = budsPairs.first()
        } else if (visibleDevices.any {
                it.budsModel != null &&
                    (it.budsDetailKnown || it.budsExplicitDisconnect)
            }) {
            // Round 288/296: SPP/ACL has spoken and the pair is
            // disconnected or in the closed case. Hide the pill
            // now; keeping the last pair here was the stale
            // Connected/charging state the owner reported.
            lastBudsPair = null
        } else if (visibleDevices.any { it.budsModel != null }) {
            // No event detail yet: keep the last pill only for
            // the brief gap before the first SPP status frame.
            lastBudsPair?.let { held ->
                budsPairs = listOf(
                    held.copy(
                        budsThemeColorArgb = held
                            .capsuleKeyVariants
                            .firstNotNullOfOrNull { key ->
                                prefs.getBudsThemeColorArgb(key)
                            }
                    )
                )
            }
        } else {
            lastBudsPair = null
        }
        // Round 385: no per-refresh pill-check log. This
        // refresh runs from BLE/SPP/sync triggers, and
        // building/logging the full state string every time
        // added log I/O under capsulePostLock. Noise-phase
        // posts carry the minimal timing diagnostic below.
        // Round 547: a user-chosen Watch theme colour
        // overrides the automatic one before signature/build,
        // so picking a colour reposts the pill exactly once.
        val otherDevices = visibleDevices
            .filter { it.budsModel == null }
            .map { device ->
                if (device.kind == ConnectedDeviceKind.WATCH ||
                    device.fitModel != null
                ) {
                    prefs.getWatchThemeColorArgb(device.capsuleKey)
                        ?.let { chosen ->
                            device.copy(watchThemeColorArgb = chosen)
                        } ?: device
                } else {
                    device
                }
            }
        val manager = NotificationManagerCompat.from(context)
        val rankingLocked = isKeyguardShowing(context)
        var posted = false
        // Rendered-content dedupe: Samsung re-animates the pill
        // on every notify, so identical content must not repost.
        // A swiped-away pill (id not active) still reposts.
        val activeNotifications = runCatching {
            (context.getSystemService(Context.NOTIFICATION_SERVICE)
                as? NotificationManager)?.activeNotifications
                ?.toList()
        }.getOrNull().orEmpty()
        val activeIds = activeNotifications
            .map { it.id }.toSet()
        // Round 647: surviving neutral lock ranking is
        // visible here even after a process restart
        // wiped the signature cache.
        val activeSortKeys = activeNotifications
            .associate { it.id to it.notification.sortKey }
        fun postIfChanged(
            id: Int,
            devices: List<ConnectedDeviceInfo>,
            budsCapsule: Boolean
        ): Boolean {
            val signature = capsuleSignature(
                devices,
                locked = rankingLocked,
                // Round 648: the Buds card palette is baked
                // into RemoteViews/bitmap, so a Light/Dark
                // flip must change the signature or dedupe
                // keeps the previous theme's white labels.
                nightMode = context.resources.configuration
                    .uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                    Configuration.UI_MODE_NIGHT_YES
            )
            val previousSignature = synchronized(stateLock) {
                postedCapsuleSignatures[id]
            }
            val signatureChanged =
                previousSignature != signature ||
                    id !in activeIds
            // Round 370: a surviving Buds notification whose
            // pill Samsung stopped drawing must be cancelled
            // and reposted once, even when the rendered
            // signature is unchanged. Deferred posts do not
            // consume the clean repost; the trailing refresh
            // retries it after the rate-limit window.
            val budsCleanRepost = budsCapsule &&
                GalaxyBudsCapsuleCleanRepostPolicy.needsCleanRepost(
                    notificationActive = id in activeIds,
                    alreadyCleanedThisStart =
                        id in cleanRepostedBudsCapsuleIds,
                    lastPostedStyleVersion =
                        lastPostedBudsCapsuleStyleVersions[id],
                    currentStyleVersion =
                        BUDS_CAPSULE_STYLE_VERSION
                )
            // Round 647: lock -> shade flip clean-reposts
            // every tier once so the shade host resorts
            // instead of keeping the neutral lock rows.
            // Generic devices carry no ranking prefix and
            // no neutral sortKey, so they never match.
            val rankingCleanRepost =
                nowBarRankingTransitionCleanRepost(
                    locked = rankingLocked,
                    previousSignature = previousSignature,
                    activeSortKey = activeSortKeys[id]
                )
            val cleanRepost =
                budsCleanRepost || rankingCleanRepost
            val force = rankingCleanRepost ||
                (budsCapsule &&
                    (forceBudsRepost || budsCleanRepost))
            val nowElapsedMs = SystemClock.elapsedRealtime()
            // Round 380: pending noise animation frames post
            // at 50ms so the blue bar is actually visible on
            // Now Bar; everything else keeps 250ms.
            val noisePending = budsCapsule && devices.any {
                GalaxyBudsSppClient.pendingMode(
                    it.address, it.budsModel
                ) != null
            }
            // Round 382: two-mode pending switches post only
            // twice (travel start, arrival start); SystemUI
            // animates the bar between those posts. Every
            // intermediate refresh is suppressed here, even
            // battery-driven ones, so the host animation is
            // never restarted and the notify rate stays at
            // ~3 posts per switch instead of 20/sec.
            val pendingDevice = devices.firstOrNull {
                GalaxyBudsSppClient.pendingMode(
                    it.address, it.budsModel
                ) != null
            }
            // Round 414: 3/4-mode sliders host-animate too.
            val hostTrain = pendingDevice != null &&
                budsSegmentModes(pendingDevice).size in 2..4
            // Round 430: the two-step early a75 swap is
            // an arriving phase for suppression purposes,
            // even though the home arrival edge has not
            // fired yet; otherwise the same-phase gate
            // below would swallow the early post.
            val trainArriving = pendingDevice?.let {
                GalaxyBudsSppClient.pendingArriving(
                    it.address, it.budsModel
                ) || GalaxyBudsSppClient
                    .pendingNowBarArriving(
                        it.address, it.budsModel
                    )
            } ?: false
            // Round 417: suppression also covers forced /
            // clean-repost refreshes landing mid-switch
            // (a deferred clean repost from before the tap
            // used to repost the same travel phase and
            // SystemUI restarted the AVD from zero). The
            // clean repost is not consumed here; settled
            // verification still forces the final frame.
            // Round 429: suppression holds even when the
            // pill is momentarily not in activeIds (swipe,
            // Samsung drop, stale IPC snapshot): reposting
            // the same phase restarts the host AVD from
            // zero. The arrival/settled post restores the
            // pill within the same switch.
            if (hostTrain &&
                lastPostedBudsPendingMode[id] ==
                    GalaxyBudsSppClient.pendingMode(
                        pendingDevice.address,
                        pendingDevice.budsModel
                    ) &&
                lastPostedBudsTrainArriving[id] == trainArriving
            ) {
                return true
            }
            // Settled frame right after a pending animation
            // posts immediately, so the destination button
            // turns blue exactly when the feature activates
            // instead of waiting out the throttle window.
            val noiseSettling = budsCapsule && !noisePending &&
                lastPostedBudsPendingMode[id] != null
            val segmentModeCount = devices.firstOrNull()?.let {
                budsSegmentModes(it).size
            } ?: 0
            // Round 385: arrival is already visually final
            // for two modes. Hold only the settled cleanup
            // post out of the rapid-switch burst; the delayed
            // verification below lands it if switching stops,
            // and cancelBudsCapsuleDeferredPosts removes it
            // when the next tap starts.
            if (noiseSettling &&
                GalaxyBudsCapsulePostPolicy
                    .shouldHoldHostTrainSettled(
                        segmentModeCount,
                        lastCapsuleNotifyAtElapsedMs,
                        nowElapsedMs,
                        force
                    )
            ) {
                scheduleBudsCapsuleSettledVerification(
                    context, segmentModeCount
                )
                return true
            }
            val postIntervalMs = when {
                noiseSettling -> 0L
                // Arrival start posts immediately: it swaps
                // the travel drawable for the arrival one at
                // the real confirmation moment.
                hostTrain -> 0L
                noisePending -> GalaxyBudsCapsulePostPolicy
                    .NOISE_ANIMATION_POST_INTERVAL_MS
                else -> GalaxyBudsCapsulePostPolicy
                    .MIN_POST_INTERVAL_MS
            }
            when (
                GalaxyBudsCapsulePostPolicy.decision(
                    lastCapsuleNotifyAtElapsedMs,
                    nowElapsedMs,
                    signatureChanged,
                    forceRepost = force,
                    minIntervalMs = postIntervalMs
                )
            ) {
                GalaxyBudsCapsulePostPolicy.Decision.DEDUPE -> {
                    // Round 381: signature cache may believe
                    // the settled frame posted while Android
                    // dropped it. If the last posted frame
                    // was still pending, verify settled once
                    // on the dedicated slot instead of
                    // returning silently.
                    if (noiseSettling) {
                        lastPostedBudsPendingMode[id] = null
                        if (GalaxyBudsCapsulePostPolicy
                                .needsSettledVerification(
                                    devices.firstOrNull()?.let {
                                        budsSegmentModes(it).size
                                    } ?: 0
                                )
                        ) {
                            scheduleBudsCapsuleSettledVerification(
                                context, segmentModeCount
                            )
                        }
                    }
                    return true
                }
                GalaxyBudsCapsulePostPolicy.Decision.DEFER -> {
                    // Round 322: do not store this signature.
                    // The frame has not posted; one trailing
                    // refresh will post the latest state after
                    // the enqueue window instead of Android
                    // silently dropping this update.
                    scheduleCapsuleTrailingRefreshLocked(
                        context,
                        GalaxyBudsCapsulePostPolicy
                            .delayRemainingMs(
                                lastCapsuleNotifyAtElapsedMs,
                                nowElapsedMs,
                                postIntervalMs
                            ),
                        forceBudsRepost = force
                    )
                    Log.i(
                        TAG,
                        "Buds capsule post deferred id=$id " +
                            "buds=$budsCapsule"
                    )
                    return true
                }
                GalaxyBudsCapsulePostPolicy.Decision.POST -> Unit
            }
            val buildStartedAtElapsedMs =
                SystemClock.elapsedRealtime()
            val ok = runCatching {
                // Build first so a build failure never leaves
                // the pair with no notification at all.
                val notification =
                    buildConnectedDevicesNotification(
                        context, devices, budsCapsule = budsCapsule,
                        capsuleId = id,
                        // Round 382: AOSP exempts completed
                        // progress notifications from the
                        // ~5/sec update rate limit, so the
                        // settled frame can never be dropped
                        // behind animation posts.
                        // Round 386: arrival gets the same
                        // exemption; a rate-limit drop here
                        // is exactly the parked-at-the-hold
                        // delay, and the arrival frame is
                        // already the final button colours.
                        completedProgress = budsCapsule &&
                            (noiseSettling || isTrailingVerification ||
                                (hostTrain && trainArriving))
                    )
                if (cleanRepost) {
                    Log.i(
                        TAG,
                        "Capsule clean repost id=$id " +
                            "buds=$budsCapsule " +
                            "ranking=$rankingCleanRepost " +
                            "style=$BUDS_CAPSULE_STYLE_VERSION"
                    )
                    manager.cancel(id)
                }
                // Round 429: eligibility logging (reflection
                // + channel IPC) stays off the travel/arrival
                // critical path; it runs on settled and
                // ordinary posts, where its latency is free.
                if (!hostTrain) {
                    logCapsuleEligibility(
                        context,
                        if (budsCapsule) "buds" else "devices",
                        id,
                        notification
                    )
                }
                manager.notify(id, notification)
                true
            }.onFailure { error ->
                Log.e(TAG, "Failed to post devices capsule", error)
            }.getOrDefault(false)
            if (ok) {
                val postedAtElapsedMs =
                    SystemClock.elapsedRealtime()
                lastCapsuleNotifyAtElapsedMs = postedAtElapsedMs
                capsuleNotifyTimesMs.addLast(postedAtElapsedMs)
                while (capsuleNotifyTimesMs.isNotEmpty() &&
                    postedAtElapsedMs -
                    capsuleNotifyTimesMs.first() > 10_000L
                ) {
                    capsuleNotifyTimesMs.removeFirst()
                }
                if (budsCapsule &&
                    (noisePending || noiseSettling ||
                        isTrailingVerification)
                ) {
                    val phase = when {
                        isTrailingVerification -> "settled-verify"
                        noiseSettling -> "settled"
                        trainArriving -> "arrival"
                        else -> "travel"
                    }
                    Log.i(
                        TAG,
                        "Buds noise post phase=$phase " +
                            "buildMs=${postedAtElapsedMs - buildStartedAtElapsedMs} " +
                            "capsulePosts10s=${capsuleNotifyTimesMs.size}"
                    )
                }
                if (budsCapsule) {
                    cleanRepostedBudsCapsuleIds.add(id)
                    lastPostedBudsCapsuleStyleVersions[id] =
                        BUDS_CAPSULE_STYLE_VERSION
                }
                synchronized(stateLock) {
                    postedCapsuleSignatures[id] = signature
                }
                // Round 322: a noise transition gets one
                // forced verification repost after the safe
                // window. If Android dropped this frame
                // because other package notifications filled
                // the enqueue budget, the verification frame
                // still lands the real ANC/Tắt state; the
                // verification itself does not chain another.
                if (budsCapsule) {
                    val device = devices.firstOrNull()
                    val confirmedMode = device?.let {
                        GalaxyBudsSppClient.confirmedNoiseMode(
                            it.address, it.budsModel
                        ) ?: it.budsNoiseMode
                    }
                    val pendingMode = device?.let {
                        GalaxyBudsSppClient.pendingMode(
                            it.address, it.budsModel
                        )
                    }
                    val previousMode = lastPostedBudsNoiseMode[id]
                    val previousPendingMode =
                        lastPostedBudsPendingMode[id]
                    val hadPreviousMode =
                        lastPostedBudsNoiseMode.containsKey(id)
                    lastPostedBudsNoiseMode[id] = confirmedMode
                    lastPostedBudsPendingMode[id] = pendingMode
                    lastPostedBudsTrainArriving[id] =
                        if (pendingMode == null) null
                        else trainArriving
                    if (hostTrain && !trainArriving) {
                        lastPostedBudsTrainTravelAtElapsedMs[id] =
                            postedAtElapsedMs
                    }
                    // Round 380: verify only the settled
                    // frame. Scheduling a forced repost on
                    // every pending animation frame filled
                    // the trailing slot mid-animation and
                    // starved the visible bar frames.
                    val noiseTransition = device != null &&
                        pendingMode == null &&
                        hadPreviousMode && (
                            previousMode != confirmedMode ||
                                previousPendingMode != pendingMode
                            )
                    if (!isTrailingVerification &&
                        noiseTransition &&
                        device != null &&
                        GalaxyBudsCapsulePostPolicy
                            .needsSettledVerification(
                                budsSegmentModes(device).size
                            )
                    ) {
                        scheduleBudsCapsuleSettledVerification(
                            context, budsSegmentModes(device).size
                        )
                    }
                }
            }
            return ok
        }
        // Round 635: Watch, Fit and generic devices each
        // own a capsule. Watch keeps the historic devices
        // id; Fit gets FIT_CAPSULE_ID; generic devices keep
        // DEVICES_CAPSULE_ID only when no Watch owns it.
        // Round 636: non-Galaxy headphones leave the generic
        // capsule too — each pair owns a display-only pill
        // (name + stack battery, no Galaxy Buds customise).
        val watchDevices = otherDevices.filter {
            it.kind == ConnectedDeviceKind.WATCH
        }
        val fitDevices = fitRepresentatives(otherDevices)
        val headphonesDevices =
            headphonesRepresentatives(otherDevices)
        val genericDevices = otherDevices.filter {
            it.kind != ConnectedDeviceKind.WATCH &&
                it.kind != ConnectedDeviceKind.HEADPHONES &&
                it.fitModel == null
        }
        fun postGroup(
            id: Int,
            group: List<ConnectedDeviceInfo>
        ) {
            if (group.isEmpty()) {
                runCatching { manager.cancel(id) }
                synchronized(stateLock) {
                    postedCapsuleSignatures.remove(id)
                    capsuleFirstPostedWhenMs.remove(id)
                }
            } else {
                posted = postIfChanged(
                    id, group, budsCapsule = false
                ) || posted
            }
        }
        postGroup(FIT_CAPSULE_ID, fitDevices)
        if (watchDevices.isNotEmpty()) {
            // Generic devices ride in Watch's historic
            // capsule; Fit is separate, in Watch's tier
            // above charging.
            postGroup(
                DEVICES_CAPSULE_ID,
                watchDevices + genericDevices
            )
        } else {
            postGroup(DEVICES_CAPSULE_ID, genericDevices)
        }
        val desiredHeadphonesIds = mutableSetOf<Int>()
        for (headphones in headphonesDevices) {
            val capsuleId = headphonesCapsuleId(headphones)
            desiredHeadphonesIds.add(capsuleId)
            posted = postIfChanged(
                capsuleId, listOf(headphones),
                budsCapsule = false
            ) || posted
        }
        synchronized(stateLock) {
            val staleHeadphonesIds =
                (postedHeadphonesCapsuleIds +
                    activeHeadphonesCapsuleIds(context)) -
                    desiredHeadphonesIds
            for (staleId in staleHeadphonesIds) {
                runCatching { manager.cancel(staleId) }
                postedCapsuleSignatures.remove(staleId)
                capsuleFirstPostedWhenMs.remove(staleId)
            }
            postedHeadphonesCapsuleIds.clear()
            postedHeadphonesCapsuleIds.addAll(
                desiredHeadphonesIds
            )
        }
        val desiredBudsIds = mutableSetOf<Int>()
        for (buds in budsPairs) {
            val capsuleId = budsCapsuleId(buds)
            desiredBudsIds.add(capsuleId)
            posted = postIfChanged(
                capsuleId, listOf(buds), budsCapsule = true
            ) || posted
        }
        // Cancel pills of pairs that are no longer connected.
        // Active notifications are included because the posted-id
        // set is empty after a process restart, while the pill
        // itself survives in the shade.
        synchronized(stateLock) {
            val staleIds =
                (postedBudsCapsuleIds + activeBudsCapsuleIds(context)) -
                    desiredBudsIds
            for (staleId in staleIds) {
                runCatching { manager.cancel(staleId) }
                postedCapsuleSignatures.remove(staleId)
                capsuleFirstPostedWhenMs.remove(staleId)
                lastPostedBudsNoiseMode.remove(staleId)
                lastPostedBudsPendingMode.remove(staleId)
                lastPostedBudsTrainArriving.remove(staleId)
            }
            postedBudsCapsuleIds.clear()
            postedBudsCapsuleIds.addAll(desiredBudsIds)
        }
        return posted
    }

    /**
     * Round 296: one representative per physical pair across
     * its duplicate LE/classic scan entries, preferring the
     * entry carrying live SPP detail, then known lifecycle
     * state (detail/disconnect), then a stack battery value.
     */
    private fun budsPairRepresentatives(
        devices: List<ConnectedDeviceInfo>
    ): List<ConnectedDeviceInfo> = devices
        .filter { it.budsModel != null }
        .groupBy { budsGroupKey(it) }
        .values
        .map { group ->
            GalaxyBudsCapsuleVisibilityPolicy.representative(group)
        }

    /**
     * Round 635: one representative per physical Fit across
     * LE/classic twins (same model + name), preferring the
     * entry carrying battery detail.
     */
    private fun fitRepresentatives(
        devices: List<ConnectedDeviceInfo>
    ): List<ConnectedDeviceInfo> = devices
        .filter { it.fitModel != null }
        .groupBy {
            it.fitModel!!.name + "|" +
                it.name.orEmpty().trim().lowercase(Locale.ROOT)
        }
        .values
        .map { group ->
            group.maxWithOrNull(
                compareBy<ConnectedDeviceInfo> {
                    it.batteryLevel != null
                }.thenBy { it.watchCharging }
            ) ?: group.first()
        }

    /**
     * Round 636: one representative per physical non-Galaxy
     * pair across LE/classic twins (same display name),
     * preferring the entry carrying a stack battery value.
     */
    private fun headphonesRepresentatives(
        devices: List<ConnectedDeviceInfo>
    ): List<ConnectedDeviceInfo> = devices
        .filter {
            it.kind == ConnectedDeviceKind.HEADPHONES &&
                it.budsModel == null
        }
        .groupBy {
            it.name.orEmpty().trim().lowercase(Locale.ROOT)
                .ifEmpty { it.address }
        }
        .values
        .map { group ->
            group.maxWithOrNull(
                compareBy<ConnectedDeviceInfo> {
                    it.batteryLevel != null
                }
            ) ?: group.first()
        }

    /**
     * Round 296 pill visibility: provisional before SPP detail,
     * detail while the session is live, hidden on disconnect
     * and when both earbuds report no level (closed case).
     */
    private fun budsPillVisible(device: ConnectedDeviceInfo): Boolean =
        GalaxyBudsCapsuleVisibilityPolicy.isVisible(device)

    // Identity of one physical Buds pair across its duplicate
    // LE/classic scan entries (round 154): same display name and
    // model means the same pair; unnamed pairs fall back to the
    // Bluetooth address.
    private fun budsGroupKey(device: ConnectedDeviceInfo): String {
        // Round 402: known model wins over name. The twins can
        // disagree on alias vs raw name as well as UNKNOWN vs
        // BUDS3, and a name key split one pair into two pill
        // ids competing with each other. UNKNOWN twins keep
        // the name key until the model resolves.
        val model = device.budsModel
        if (model != null && model != GalaxyBudsModel.UNKNOWN) {
            return "buds:model:${model.name}"
        }
        val name = device.name?.trim()?.lowercase(Locale.ROOT)
        return if (!name.isNullOrEmpty()) "buds:$name"
        else device.capsuleKey
    }

    private fun capsuleSignature(
        devices: List<ConnectedDeviceInfo>,
        locked: Boolean = false,
        nightMode: Boolean = false
    ): String = (
        // Round 646: lock/unlock flips the ranking mode
        // (neutral lock pill vs tiered shade order), so
        // the signature must change with it or dedupe
        // would keep the previous surface's ranking.
        if (devices.any {
                it.budsModel != null ||
                    it.kind == ConnectedDeviceKind.WATCH ||
                    it.kind == ConnectedDeviceKind.HEADPHONES ||
                    it.fitModel != null
            }
        ) {
            "ranking=${if (locked) "lock" else "shade"}|"
        } else {
            ""
        }
        ) + (
        if (devices.any { it.budsModel != null }) {
            "budsStyle=$BUDS_CAPSULE_STYLE_VERSION|" +
                // Round 650: lock card and standby card
                // are separate baked forms; the surface
                // must flip the signature or dedupe can
                // strand the lock palette on standby.
                "budsCard=${if (locked) "lock" else "standby"}|" +
                "budsTheme=${if (nightMode) "dark" else "light"}|"
        } else if (devices.any {
                it.kind == ConnectedDeviceKind.WATCH
            }
        ) {
            // Round 520: text bolt restored; style bump
            // forces one repost replacing Round 519 form.
            // Round 549: deviceCode colour source + Watch
            // ranking anchor; repost once on upgrade.
            // Round 554: FE 17201 pinned Black; repost once
            // so a held 17201 turns black on upgrade.
            // Round 555: distinct Watch sortKey + ranking
            // anchor below Buds; repost once on upgrade.
            // Round 556: renamed/twin Watch5 code matching;
            // repost once so a held code turns colour.
            // Round 558: Watch palette brighter and more
            // vivid, black icon on light discs; repost
            // once so the pill/card lift on upgrade.
            // Round 574: low-battery red / charging teal
            // status colour; repost once on upgrade.
            // Round 583: Watch 100% charging stays teal
            // with "Đã sạc đầy".
            // Round 584: full-on-dock detection when the
            // widget bolt vanishes at 100%; repost once.
            // Round 585: unplugging at 100% returns to
            // the device colour and drops the bolt,
            // keeping "100% · Đã sạc đầy"; repost once.
            // Round 586: rich full-dock entry signature
            // so removal is recognised; repost once.
            // Round 588: removal at 100% clears teal/bolt
            // (no recovery re-adoption, candidate confirm
            // is not starved by dedupe); repost once.
            "watchStyle=588|"
        } else if (devices.any { it.fitModel != null }) {
            // Round 635: separate Fit capsule/channel/
            // ranking/status colour; repost once.
            "fitStyle=635|"
        } else if (devices.any {
                it.kind == ConnectedDeviceKind.HEADPHONES
            }
        ) {
            // Round 636: separate display-only headphones
            // capsule/channel/ranking; the correction puts
            // them in Buds' top tier, so repost once more.
            // Round 637: every other headphone line, one
            // shared icon, and other brands no longer
            // misread as Galaxy Buds UNKNOWN; repost once
            // so a held setup pill is replaced. 637b swaps
            // in Cường's supplied PNG icon; repost once so
            // a held pill does not keep the old glyph.
            // Round 639: current audio headphones win
            // over previously paired Buds, and Tai nghe
            // khác returns to the default blue with no
            // custom colour; repost once on upgrade.
            // Round 641: factory product names from any
            // brand classify as Tai nghe khác, so a held
            // Galaxy Buds setup pill is replaced by
            // title "% pin" / subtitle "tên · Tai nghe".
            // Round 645: Tai nghe khác shows battery
            // percent only — no ETA, no "học N/7" — plus
            // the Buds Now Bar charging bolt on real
            // evidence and low-battery red at ≤20%; repost
            // once to replace a Round 643/644 pill.
            "headphonesStyle=645|"
        } else {
            ""
        }
        ) + devices.joinToString("|") { d ->
        listOf(
            d.name, d.kind, d.batteryLevel, d.watchEtaMinutes, d.watchCharging,
            d.headphonesCharging,
            d.watchThemeColorArgb, d.budsThemeColorArgb,
            d.fitModel, d.budsModel,
            d.budsBatteryLeft, d.budsBatteryRight, d.budsBatteryCase,
            d.budsNoiseMode,
            GalaxyBudsSppClient.confirmedNoiseMode(d.address, d.budsModel),
            d.budsChargingLeft, d.budsChargingRight,
            d.budsChargingCase,
            d.budsEtaLeftMinutes, d.budsEtaRightMinutes,
            d.budsEtaCaseMinutes,
            d.budsEtaLearningLeftDay, d.budsEtaLearningRightDay,
            d.budsEtaLearningCaseDay, d.budsConnectedLeft,
            d.budsConnectedRight, d.budsConnectedCase,
            d.budsWearingLeft, d.budsWearingRight,
            d.budsInCaseLeft, d.budsInCaseRight, d.budsLidClosed,
            GalaxyBudsSppClient.pendingMode(d.address, d.budsModel),
            GalaxyBudsSppClient.pendingFromMode(d.address, d.budsModel),
            kotlin.math.round(GalaxyBudsSppClient.pendingProgress(d.address, d.budsModel) * 192f).toInt()
        ).joinToString(",")
    }

    private fun budsCapsuleId(device: ConnectedDeviceInfo): Int {
        return BUDS_CAPSULE_ID_BASE +
            (budsGroupKey(device).hashCode() and 0x3FF)
    }

    private fun headphonesCapsuleId(
        device: ConnectedDeviceInfo
    ): Int {
        return HEADPHONES_CAPSULE_ID_BASE +
            (device.capsuleKey.hashCode() and
                (HEADPHONES_CAPSULE_ID_COUNT - 1))
    }

    private fun activeHeadphonesCapsuleIds(
        context: Context
    ): Set<Int> {
        val manager = context.getSystemService(
            Context.NOTIFICATION_SERVICE
        ) as? NotificationManager ?: return emptySet()
        return runCatching {
            manager.activeNotifications
                .filter {
                    it.id in HEADPHONES_CAPSULE_ID_BASE until
                        HEADPHONES_CAPSULE_ID_BASE +
                        HEADPHONES_CAPSULE_ID_COUNT &&
                        (it.notification.sortKey ==
                            NOWBAR_SORT_KEY_HEADPHONES ||
                            it.notification.sortKey ==
                            NOWBAR_SORT_KEY_LOCK_NEUTRAL)
                }
                .map { it.id }
                .toSet()
        }.getOrDefault(emptySet())
    }

    private fun activeHeadphonesCapsuleRankingWhenMs(
        context: Context
    ): Long {
        val manager = context.getSystemService(
            Context.NOTIFICATION_SERVICE
        ) as? NotificationManager ?: return 0L
        return runCatching {
            manager.activeNotifications
                .filter {
                    it.id in HEADPHONES_CAPSULE_ID_BASE until
                        HEADPHONES_CAPSULE_ID_BASE +
                        HEADPHONES_CAPSULE_ID_COUNT &&
                        (it.notification.sortKey ==
                            NOWBAR_SORT_KEY_HEADPHONES ||
                            it.notification.sortKey ==
                            NOWBAR_SORT_KEY_LOCK_NEUTRAL)
                }
                .maxOfOrNull { it.notification.`when` } ?: 0L
        }.getOrDefault(0L)
    }

    private fun activeBudsCapsuleRankingWhenMs(context: Context): Long {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE)
            as? NotificationManager ?: return 0L
        return runCatching {
            manager.activeNotifications
                .filter {
                    it.id in BUDS_CAPSULE_ID_BASE..BUDS_CAPSULE_ID_BASE + 0x3FF
                }
                .maxOfOrNull { it.notification.`when` } ?: 0L
        }.getOrDefault(0L)
    }

    // Round 549: surviving Watch capsule's ranking time
    // after a process restart (the in-memory anchor is
    // gone). The devices capsule only counts when its sort
    // key says it is the Watch capsule, not generic devices.
    private fun activeWatchCapsuleRankingWhenMs(
        context: Context
    ): Long {
        val manager = context.getSystemService(
            Context.NOTIFICATION_SERVICE
        ) as? NotificationManager ?: return 0L
        return runCatching {
            manager.activeNotifications
                .firstOrNull {
                    it.id == DEVICES_CAPSULE_ID &&
                        (it.notification.sortKey ==
                            NOWBAR_SORT_KEY_WATCH ||
                            // Round 646 locked neutral form.
                            it.notification.sortKey ==
                            NOWBAR_SORT_KEY_LOCK_NEUTRAL ||
                            // Pre-Round 555 surviving capsule.
                            it.notification.sortKey ==
                            "000_livebridge_watch")
                }
                ?.notification?.`when` ?: 0L
        }.getOrDefault(0L)
    }

    private fun activeFitCapsuleRankingWhenMs(
        context: Context
    ): Long {
        val manager = context.getSystemService(
            Context.NOTIFICATION_SERVICE
        ) as? NotificationManager ?: return 0L
        return runCatching {
            manager.activeNotifications
                .firstOrNull {
                    it.id == FIT_CAPSULE_ID &&
                        (it.notification.sortKey ==
                            NOWBAR_SORT_KEY_FIT ||
                            it.notification.sortKey ==
                            NOWBAR_SORT_KEY_LOCK_NEUTRAL)
                }
                ?.notification?.`when` ?: 0L
        }.getOrDefault(0L)
    }

    // Round 646: first-appearance time of a tiered
    // capsule, recorded on its first build in this
    // process. A capsule surviving a process restart
    // falls back to its active notification's when
    // (the best remaining evidence); a brand-new one
    // starts at now, Samsung's default for a new pill.
    private fun capsuleFirstPostedWhenMs(
        context: Context,
        id: Int,
        nowMs: Long
    ): Long {
        synchronized(stateLock) {
            capsuleFirstPostedWhenMs[id]?.let { return it }
        }
        val firstMs = activeNotificationWhenMs(context, id)
            .takeIf { it > 0L } ?: nowMs
        synchronized(stateLock) {
            return capsuleFirstPostedWhenMs
                .getOrPut(id) { firstMs }
        }
    }

    private fun activeNotificationWhenMs(
        context: Context,
        id: Int
    ): Long {
        val manager = context.getSystemService(
            Context.NOTIFICATION_SERVICE
        ) as? NotificationManager ?: return 0L
        return runCatching {
            manager.activeNotifications
                .firstOrNull { it.id == id }
                ?.notification?.`when` ?: 0L
        }.getOrDefault(0L)
    }

    private fun activeNotificationSortKey(
        context: Context,
        id: Int
    ): String? {
        val manager = context.getSystemService(
            Context.NOTIFICATION_SERVICE
        ) as? NotificationManager ?: return null
        return runCatching {
            manager.activeNotifications
                .firstOrNull { it.id == id }
                ?.notification?.sortKey
        }.getOrNull()
    }

    private fun activeBudsCapsuleIds(context: Context): Set<Int> {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE)
            as? NotificationManager ?: return emptySet()
        return runCatching {
            manager.activeNotifications
                .map { it.id }
                .filter { it in BUDS_CAPSULE_ID_BASE..BUDS_CAPSULE_ID_BASE + 0x3FF }
                .toSet()
        }.getOrDefault(emptySet())
    }

    fun cancelConnectedDevicesCapsule(context: Context) =
        synchronized(capsulePostLock) {
            cancelConnectedDevicesCapsuleLocked(context)
        }

    private fun cancelConnectedDevicesCapsuleLocked(context: Context) {
        cancelCapsuleTrailingRefreshLocked()
        lastPostedBudsNoiseMode.clear()
        lastPostedBudsPendingMode.clear()
        lastPostedBudsTrainArriving.clear()
        val manager = NotificationManagerCompat.from(context)
        runCatching {
            manager.cancel(DEVICES_CAPSULE_ID)
            manager.cancel(FIT_CAPSULE_ID)
        }.onFailure { error ->
            Log.e(TAG, "Failed to cancel connected devices capsule", error)
        }
        synchronized(stateLock) {
            val capsuleIds = postedBudsCapsuleIds +
                activeBudsCapsuleIds(context) +
                postedHeadphonesCapsuleIds +
                activeHeadphonesCapsuleIds(context)
            for (capsuleId in capsuleIds) {
                runCatching { manager.cancel(capsuleId) }
            }
            postedBudsCapsuleIds.clear()
            postedHeadphonesCapsuleIds.clear()
            postedCapsuleSignatures.clear()
            capsuleFirstPostedWhenMs.clear()
        }
    }

    /**
     * Round 157: true when a capsule that should be on the Now
     * Bar is not among the active notifications — the owner
     * swiped it away, or the process restarted. The listener's
     * periodic sync uses this to restore the pill; it only
     * disappears for good when the device disconnects or is
     * switched off in the app.
     */
    internal fun connectedDevicesCapsulesMissing(
        context: Context,
        prefs: ConverterPrefs,
        devices: List<ConnectedDeviceInfo>
    ): Boolean {
        if (
            !prefs.getSmartExternalDevicesEnabled() ||
            !prefs.getConverterEnabled() ||
            DeviceBlocker.isBlockedDevice()
        ) {
            return false
        }
        val visibleDevices = devices.filter {
            prefs.isDeviceCapsuleEnabled(it)
        }
        if (visibleDevices.isEmpty()) return false
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE)
            as? NotificationManager ?: return false
        val activeIds = runCatching {
            manager.activeNotifications.map { it.id }.toSet()
        }.getOrDefault(emptySet())
        val desiredIds = mutableSetOf<Int>()
        if (visibleDevices.any {
                it.budsModel == null && it.fitModel == null &&
                    it.kind != ConnectedDeviceKind.HEADPHONES
            }
        ) {
            desiredIds.add(DEVICES_CAPSULE_ID)
        }
        if (visibleDevices.any { it.fitModel != null }) {
            desiredIds.add(FIT_CAPSULE_ID)
        }
        headphonesRepresentatives(visibleDevices)
            .mapTo(desiredIds) { headphonesCapsuleId(it) }
        // Round 296: only pills that would actually show are
        // desired; a hidden (disconnected / closed-case) pair
        // must not read as "missing" and force a re-post loop.
        budsPairRepresentatives(visibleDevices)
            .filter { budsPillVisible(it) }
            .mapTo(desiredIds) { budsCapsuleId(it) }
        return !activeIds.containsAll(desiredIds)
    }

    private fun buildConnectedDevicesNotification(
        context: Context,
        devices: List<ConnectedDeviceInfo>,
        budsCapsule: Boolean = false,
        completedProgress: Boolean = false,
        capsuleId: Int = DEVICES_CAPSULE_ID
    ): Notification {
        val first = devices.first()
        val single = devices.size == 1
        // Round 547: single-Watch capsule theme colour. The
        // bridge colour becomes chipBgColor in the Samsung
        // reparser, so pill disc/accent follow the watch;
        // Buds and multi-device capsules are unchanged.
        // Round 574: charging teal / low-battery red
        // override the case/custom colour here, the one
        // value feeding pill disc, card badge, bridge
        // chipBgColor and icon tint, so every surface
        // switches together. In-app preview keeps the
        // real device colour.
        val watchThemeColor = if (
            single && !budsCapsule &&
            (first.kind == ConnectedDeviceKind.WATCH ||
                first.fitModel != null)
        ) {
            GalaxyWatchTheme.statusColorArgb(
                baseColorArgb = first.watchThemeColorArgb,
                batteryLevel = first.batteryLevel,
                charging = first.watchCharging
            )
        } else {
            null
        }
        // Round 154 (owner request): the Buds pill's title is the
        // battery split itself — "L 100% · R 100% · Hộp 64%" —
        // with the pair name and noise mode on the second line.
        // Without an SPP snapshot yet the name stays the title;
        // no battery number is ever invented.
        val budsBatteryTitle = if (budsCapsule) {
            budsBatteryTitleText(context, first)
        } else {
            null
        }
        // Round 510: Watch with a real percent (Samsung
        // Battery widget) titles itself "% ~ ETA" like Buds;
        // without one the Round 483 setup card is unchanged.
        val watchBatteryTitle = if (
            single && !budsCapsule &&
            (first.kind == ConnectedDeviceKind.WATCH ||
                first.fitModel != null) &&
            first.batteryLevel != null
        ) {
            watchBatteryTitleText(first)
        } else {
            null
        }
        // Round 636: other headphones display only. The
        // Bluetooth stack percent (when it reports one) is
        // the title/chip; no percent or ETA is invented
        // when the stack reports nothing. Round 645 adds
        // the Buds-style charging bolt before the percent,
        // only on real charging evidence (widget bolt
        // entry or a percent rise while connected).
        val isHeadphones = single && !budsCapsule &&
            first.kind == ConnectedDeviceKind.HEADPHONES &&
            first.budsModel == null
        val headphonesBatteryTitle = if (
            isHeadphones && first.batteryLevel != null
        ) {
            val bolt = if (first.headphonesCharging) {
                "⚡︎ "
            } else {
                ""
            }
            "$bolt${first.batteryLevel}%"
        } else {
            null
        }
        // Round 639: custom colour is Galaxy Buds only;
        // Tai nghe khác below always uses default blue
        // (low-battery red aside).
        val budsCustomColor = if (budsCapsule) {
            first.budsThemeColorArgb
        } else {
            null
        }
        val budsBlackIcon = budsCustomColor?.let {
            GalaxyBudsTheme.useBlackIcon(it)
        } == true
        // Round 645: ≤20% turns the pill red (owner);
        // charging keeps the default blue with the bolt,
        // the same precedence as Watch/Fit.
        val headphonesColor = if (isHeadphones) {
            if (OtherHeadphonesCharging.isLowBattery(
                    first.batteryLevel,
                    first.headphonesCharging
                )
            ) {
                CHARGING_INFO_LOW_BATTERY_COLOR
            } else {
                DEVICES_CAPSULE_COLOR
            }
        } else {
            null
        }
        val title = budsBatteryTitle ?: watchBatteryTitle ?:
            headphonesBatteryTitle ?: if (single) {
            first.name ?: connectedDevicesKindLabel(context, first.kind)
        } else {
            connectedDevicesCountText(context, devices.size)
        }
        // Round 151: a Galaxy Buds pair with an SPP snapshot shows
        // L/R/case battery and the noise mode right in the pill.
        val budsDetail = if (single) budsDetailText(context, first) else null
        val collapsedText = if (budsBatteryTitle != null) {
            val pairName = first.name
                ?: connectedDevicesKindLabel(context, first.kind)
            // Round 200: pill content is the device name only;
            // percent and mode live in the title.
            pairName + " · " +
                connectedDevicesKindLabel(context, first.kind)
        } else if (budsDetail != null) {
            budsDetail
        } else if (watchBatteryTitle != null ||
            isHeadphones
        ) {
            (first.name
                ?: connectedDevicesKindLabel(context, first.kind)) +
                " · " + connectedDevicesKindLabel(context, first.kind)
        } else if (single) {
            // Round 393/394 (owner request): the default device
            // subtitle is kind + Now Bar setup state only;
            // no battery percent until the detailed Buds card.
            "${connectedDevicesKindLabel(context, first.kind)} · " +
                connectedDevicesNowBarText(context)
        } else {
            devices.joinToString(", ") { device ->
                device.name ?: connectedDevicesKindLabel(context, device.kind)
            }
        }
        val expandedText = devices.joinToString("\n") { device ->
            val detail = budsDetailText(context, device)
            if (detail != null) {
                "${device.name ?: connectedDevicesKindLabel(context, device.kind)}\n" +
                    budsExpandedText(context, device)
            } else if (
                (device.kind == ConnectedDeviceKind.WATCH ||
                    device.fitModel != null) &&
                device.batteryLevel != null
            ) {
                watchBatteryTitleText(device) + "\n" +
                    (device.name
                        ?: connectedDevicesKindLabel(context, device.kind)) +
                    " · ${connectedDevicesKindLabel(context, device.kind)}"
            } else if (
                device.kind == ConnectedDeviceKind.HEADPHONES
            ) {
                val percent = device.batteryLevel
                    ?.let {
                        val bolt = if (
                            device.headphonesCharging
                        ) {
                            "⚡︎ "
                        } else {
                            ""
                        }
                        "$bolt$it%\n"
                    }.orEmpty()
                percent +
                    (device.name
                        ?: connectedDevicesKindLabel(
                            context, device.kind
                        )) +
                    " · ${connectedDevicesKindLabel(context, device.kind)}"
            } else {
                "${device.name ?: connectedDevicesKindLabel(context, device.kind)}" +
                    " · ${connectedDevicesKindLabel(context, device.kind)}" +
                    " · ${connectedDevicesNowBarText(context)}"
            }
        }
        // Round 379/388: chip/primary text carries the
        // Samsung-font-safe ⚡︎ immediately before each
        // charging part. chipIcon stays the untouched Buds
        // glyph. No custom nowbarRemoteView is supplied:
        // Samsung's lock-screen surface drew that view and
        // the default nowbar text together after tap/dismiss.
        val standbyTitle = if (budsCapsule && budsBatteryTitle != null) {
            budsStandbyChipPlainText(budsBatteryTitleSegments(context, first))
        } else {
            null
        }
        val chipText = if (budsBatteryTitle != null) {
            standbyTitle ?: budsBatteryTitle
        } else if (watchBatteryTitle != null) {
            watchBatteryTitle
        } else if (headphonesBatteryTitle != null) {
            headphonesBatteryTitle
        } else if (single) {
            first.name ?: connectedDevicesKindLabel(context, first.kind)
        } else {
            connectedDevicesShortCountText(context, devices.size)
        }
        // Per-kind icon (round 74): the first device in the sorted
        // list (watches sort first) lends the capsule its icon.
        // Round 77: Samsung's own glyph for the kind, loaded at
        // runtime from the Galaxy Wearable app, wins over the
        // built-in vector whenever it can be produced. Round 154:
        // the Buds pill is the exception — Samsung's Wearable
        // glyph read as a plain ring. Round 157: the Buds pill
        // probes SystemUI for One UI's own Galaxy Buds glyph,
        // falling back to the built-in two-earbud vector
        // (ic_device_buds) when no SystemUI glyph is found.
        // Round 558 (owner request): a light Watch theme
        // disc (silver, white, gold, pink gold, any light
        // user-picked colour) takes a black icon so the
        // white SystemUI glyph does not sink into it; a
        // dark disc keeps Samsung's white/gray glyph. The
        // one bitmap below feeds chip, Now Bar, card,
        // shade badge and large icon, so every surface
        // switches together. Text stays on the dark
        // capsule and is untouched.
        val watchBlackIcon = watchThemeColor?.let {
            GalaxyWatchTheme.useBlackIcon(it)
        } == true
        val iconRes = if (budsBlackIcon) {
            R.drawable.ic_device_buds_black
        } else if (watchBlackIcon &&
            first.fitModel != null
        ) {
            R.drawable.ic_device_band_black
        } else if (watchBlackIcon) {
            R.drawable.ic_device_watch_black
        } else {
            connectedDevicesIconRes(first.kind)
        }
        val deviceBitmap = if (budsCapsule) {
            SamsungDeviceIcons.budsIconBitmap(
                context, first.budsModel,
                tintColor = if (budsBlackIcon) {
                    0xFF000000.toInt()
                } else {
                    null
                }
            )
        } else if (isHeadphones) {
            otherHeadphonesIconBitmap(context)
        } else {
            SamsungDeviceIcons.iconBitmap(
                context, first.kind, first.name,
                tintColor = if (watchBlackIcon) {
                    0xFF000000.toInt()
                } else {
                    null
                }
            )
        }
        val icon = deviceBitmap?.let { bitmap -> IconCompat.createWithBitmap(bitmap) }
            ?: IconCompat.createWithResource(context, iconRes)
        // Round 430: only the small-size pill (standby
        // chip) gets the enlarged Buds Live pair; the
        // standard Now Bar pill icon above is unchanged.
        val smallPillBitmap = if (budsCapsule) {
            SamsungDeviceIcons.budsIconBitmap(
                context, first.budsModel, smallPill = true,
                tintColor = if (budsBlackIcon) {
                    0xFF000000.toInt()
                } else {
                    null
                }
            )
        } else {
            null
        }
        val chipIcon = smallPillBitmap?.let { bitmap ->
            IconCompat.createWithBitmap(bitmap)
        } ?: icon
        val nowMs = System.currentTimeMillis()
        // Round 646: tiered ranking is shade-only. While
        // locked the pill keeps Samsung's default
        // placement: neutral sortKey below and the
        // original post time, never refreshed to now.
        val rankingLocked = isKeyguardShowing(context)
        val shadeRankingWhenMs = if (budsCapsule) {
            lastBudsCapsuleRankingWhenMs = nowMs
            nowMs
        } else if (devices.any {
                it.kind == ConnectedDeviceKind.WATCH
            }
        ) {
            // Round 555/636: anchor below the active
            // Buds/headphones top tier so the Watch ETA
            // tick stays under it in the shade; charging
            // anchors below this in turn.
            watchCapsuleRankingWhenMs(
                nowMs = nowMs,
                budsRankingWhenMs = maxOf(
                    lastBudsCapsuleRankingWhenMs,
                    activeBudsCapsuleRankingWhenMs(context)
                ),
                budsCapsuleActive =
                    activeBudsCapsuleIds(context).isNotEmpty(),
                headphonesRankingWhenMs = maxOf(
                    lastHeadphonesCapsuleRankingWhenMs,
                    activeHeadphonesCapsuleRankingWhenMs(context)
                ),
                headphonesCapsuleActive =
                    activeHeadphonesCapsuleRankingWhenMs(
                        context
                    ) > 0L
            ).also { anchoredMs ->
                lastWatchCapsuleRankingWhenMs = anchoredMs
            }
        } else if (devices.any { it.fitModel != null }) {
            fitCapsuleRankingWhenMs(
                nowMs = nowMs,
                budsRankingWhenMs = maxOf(
                    lastBudsCapsuleRankingWhenMs,
                    activeBudsCapsuleRankingWhenMs(context)
                ),
                budsCapsuleActive =
                    activeBudsCapsuleIds(context).isNotEmpty(),
                headphonesRankingWhenMs = maxOf(
                    lastHeadphonesCapsuleRankingWhenMs,
                    activeHeadphonesCapsuleRankingWhenMs(context)
                ),
                headphonesCapsuleActive =
                    activeHeadphonesCapsuleRankingWhenMs(
                        context
                    ) > 0L
            ).also { anchoredMs ->
                lastFitCapsuleRankingWhenMs = anchoredMs
            }
        } else if (isHeadphones) {
            headphonesCapsuleRankingWhenMs(
                nowMs = nowMs
            ).also { anchoredMs ->
                lastHeadphonesCapsuleRankingWhenMs = anchoredMs
            }
        } else {
            nowMs
        }
        val tieredCapsule = budsCapsule || isHeadphones ||
            devices.any {
                it.kind == ConnectedDeviceKind.WATCH ||
                    it.fitModel != null
            }
        // Record first appearance even while unlocked, so
        // locking later can restore Samsung's default
        // placement instead of the shade anchor times.
        val firstPostedWhenMs = if (tieredCapsule) {
            capsuleFirstPostedWhenMs(
                context, capsuleId, nowMs
            )
        } else {
            0L
        }
        val rankingWhenMs = nowBarRankingWhenMs(
            locked = rankingLocked,
            nowMs = nowMs,
            shadeRankingWhenMs = shadeRankingWhenMs,
            existingWhenMs = firstPostedWhenMs
        )
        val shadeSortKey = when {
            budsCapsule -> NOWBAR_SORT_KEY_BUDS
            devices.any {
                it.kind == ConnectedDeviceKind.WATCH
            } -> NOWBAR_SORT_KEY_WATCH
            devices.any { it.fitModel != null } ->
                NOWBAR_SORT_KEY_FIT
            isHeadphones -> NOWBAR_SORT_KEY_HEADPHONES
            else -> NOWBAR_SORT_KEY_DEVICES
        }
        val builder = NotificationCompat.Builder(
            context,
            when {
                budsCapsule ->
                    MirrorNotificationChannel.BUDS_CAPSULE.id
                devices.any {
                    it.kind == ConnectedDeviceKind.WATCH
                } -> MirrorNotificationChannel.WATCH_CAPSULE.id
                devices.any { it.fitModel != null } ->
                    MirrorNotificationChannel.FIT_CAPSULE.id
                isHeadphones ->
                    MirrorNotificationChannel
                        .HEADPHONES_CAPSULE.id
                else ->
                    MirrorNotificationChannel.CONNECTED_DEVICES.id
            }
        )
            .setSmallIcon(iconRes)
            .setContentTitle(title)
            .setContentText(collapsedText)
            .setColor(
                watchThemeColor ?: headphonesColor
                    ?: budsCustomColor
                    ?: DEVICES_SHADE_BADGE_COLOR
            )
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setDefaults(0)
            .setWhen(rankingWhenMs)
            .setShowWhen(false)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            // Round 407: progress category + ProgressStyle below
            // make the capsule promotable for AOD; STATUS custom
            // view only reached the lockscreen card.
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setPriority(
                if (budsCapsule || isHeadphones ||
                    devices.any {
                        it.kind == ConnectedDeviceKind.WATCH ||
                            it.fitModel != null
                    }
                ) {
                    NotificationCompat.PRIORITY_MAX
                } else {
                    NotificationCompat.PRIORITY_DEFAULT
                }
            )
            .setSortKey(
                if (tieredCapsule) {
                    nowBarSortKey(shadeSortKey, rankingLocked)
                } else {
                    shadeSortKey
                }
            )
            .setRequestPromotedOngoing(true)
            .setShortCriticalText(chipText)

        val capsuleProgress = if (completedProgress) {
            100
        } else {
            listOfNotNull(
                first.budsBatteryLeft, first.budsBatteryRight
            ).minOrNull() ?: first.batteryLevel ?: 0
        }.coerceIn(0, 100)
        builder.setProgress(100, capsuleProgress, false)
        deviceBitmap?.let(builder::setLargeIcon)
        // Round 289: Buds tap opens LiveBridge Galaxy Buds;
        // Watch/other devices keep their existing destination.
        val contentIntent = if (budsCapsule) {
            budsSettingsContentIntent(context, first)
        } else if (isHeadphones) {
            // Display only: tap goes to system Bluetooth
            // settings, never Galaxy Buds customisation.
            headphonesContentIntent(context, first)
        } else {
            connectedDevicesContentIntent(context)
        }
        contentIntent?.let(builder::setContentIntent)
        var budsActionCount = 0
        var budsExpandedView: RemoteViews? = null

        // Round 151/152: single Galaxy Buds pair with an SPP
        // snapshot gets the expanded battery rows + noise-mode
        // segmented control (2-4 segments by model) as the custom
        // big content view, plus plain mode actions as a fallback
        // for surfaces that render actions instead of the custom
        // view. Android caps actions at three, so a four-mode
        // model drops the already-active mode from the fallback.
        // Everything else keeps the text expansion.
        if (single && first.hasBudsDetail) {
            // Round 157/161 (owner request): the pill title is
            // the battery split, but the tapped-open card titles
            // itself with the earphone name and puts L/R/case
            // battery in the body rows below. The Now Bar card
            // ignores the text title fields for this (round 158
            // swapped them and the card still titled itself with
            // the percent), so the expanded RemoteViews is also
            // handed to the bridge as the card body below.
            val expandedView = buildBudsExpandedRemoteViews(
                context,
                first,
                title,
                collapsedText,
                // Round 650: one locked reading for the
                // whole notification build. The lock card
                // alone takes the Round 649 palette/248dp
                // segment; standby/shade keep Round 648.
                locked = rankingLocked
            )
            budsExpandedView = expandedView
            // Round 174 (owner screenshot): the duplicate name
            // line under the card survived emptying the bridge
            // texts — it is the notification content text
            // Samsung draws under the RemoteViews. Clear it;
            // the pill title rides in primaryInfo/chip instead.
            // Round 407: no framework custom RemoteViews.
            // Android/Samsung AOD promotion rejects
            // DecoratedCustomViewStyle, so the Buds card only
            // reached lockscreen. The expanded slider view
            // still rides in the Samsung chronometerRemoteView
            // extra for the Now Bar card; the framework style
            // is promotable ProgressStyle.
            // Round 408: ProgressStyle renders the framework
            // content text under that card, duplicating the
            // device-name/kind subtitle already inside the
            // expanded RemoteViews. Clear only the framework
            // text; bridge primary/secondary extras keep the
            // capsule pill text unchanged.
            builder.setContentText("")
            builder.setStyle(
                NotificationCompat.ProgressStyle()
                    .setProgress(capsuleProgress)
            )
            // Round 225: dummy bridge actions drew blue dot
            // under pill; segment alone, no actions.
            budsActionCount = 0
        } else {
            builder.setStyle(
                NotificationCompat.ProgressStyle()
                    .setProgress(capsuleProgress)
            )
        }

        @Suppress("DEPRECATION")
        val bridgeSource = Notification().apply {
            color = watchThemeColor ?: headphonesColor
                ?: budsCustomColor
                ?: DEVICES_CAPSULE_COLOR
            extras = Bundle()
            // Round 158: the bridge only stamps the Now Bar
            // action extras when the source carries actions, and
            // this synthetic source never did — so the ANC/Tắt
            // actions existed on the notification but the Now
            // Bar card never rendered them. Mirror the count.
            // Round 161: the expanded Buds view becomes the Now
            // Bar card body (name title, battery rows, mode
            // segment) instead of the percent text title.
            budsExpandedView?.let { bigContentView = it }
            // Round 207: compact Now Bar view carries percent
            // title and device-name content; expanded card
            // keeps its own header in the shade.
            contentView = buildBudsCollapsedRemoteViews(
                context, first, title, collapsedText
            )
            if (budsActionCount > 0) {
                actions = Array(budsActionCount) {
                    Notification.Action.Builder(
                        Icon.createWithResource(context, iconRes),
                        "",
                        null
                    ).build()
                }
            }
        }
        // Round 158 (owner request): pill title stays the
        // battery split (primaryInfo/chip), but the tapped-open
        // Now Bar card titles itself with the earphone name and
        // puts the battery detail under it. The card renders
        // nowbarPrimaryInfo/nowbarSecondaryInfo, so those two
        // swap for the Buds pill; other capsules keep title +
        // collapsed line as before.
        // Round 201: unopened pill title is percent + mode,
        // content is device name. Expanded card title stays
        // device name inside its RemoteViews.
        val nowBarPrimary = standbyTitle ?: title
        // Round 171 (owner report): the duplicate name line
        // still rendered under the expanded card. Empty every
        // secondary text source when the RemoteViews card is
        // present so Samsung has nothing left to draw there.
        val nowBarSecondary = collapsedText
        SamsungLiveUpdateReparser(context).applyNowBarBridge(
            builder = builder,
            source = bridgeSource,
            sourcePackageName = context.packageName,
            primaryText = standbyTitle ?: title,
            secondaryText = collapsedText,
            nowBarPrimaryText = nowBarPrimary,
            nowBarSecondaryText = nowBarSecondary,
            chipText = chipText,
            chipIcon = chipIcon,
            nowBarIcon = icon,
            rightIcon = null,
            suppressSourceRemoteViews = true,
            suppressSourceNowBarRemoteView = budsExpandedView == null,
            // Round 172 (owner screenshot): the standby chip
            // arc showed 96 while the card showed L 97 / R 98.
            // Feed the arc the same snapshot: the lower earbud
            // level, so chip and card always agree.
            hasProgress = budsCapsule,
            progressValue = listOfNotNull(
                first.budsBatteryLeft, first.budsBatteryRight
            ).minOrNull() ?: first.batteryLevel ?: 0,
            progressMax = 100,
            // Round 168: no duplicate secondary line under the
            // expanded Buds card either.
            showSecondaryInNowBar = collapsedText.isNotBlank(),
            disableNowBarRemoteView = budsExpandedView == null,
            reuseNotificationRemoteViews = false,
            lockscreenOnly = false
        )
        val notification = SamsungOneUi7NowBarCompat.markEligible(builder.build())
        // Rounds 81–82: every One UI surface that draws this
        // capsule's card — the shade header badge, the Now Bar
        // expansion — renders the SMALL icon, never the large
        // one, and NotificationCompat only accepts a packaged
        // resource as the small icon. Swapping after the build
        // is the only route, and it has to go through the
        // platform's adopting builder: the field itself is
        // private on current Android (round 81's reflective
        // assignment failed with NoSuchFieldException, logged
        // on the owner's device), while the static
        // Notification.Builder.recoverBuilder(context,
        // notification) adopts the built notification — bridge
        // extras and all — and its setSmallIcon(Icon) is public
        // API. The resulting icon type is logged so the swap is
        // verifiable (1 = bitmap, 2 = resource).
        if (deviceBitmap != null) {
            val rebuilt = Notification.Builder.recoverBuilder(context, notification)
                .setSmallIcon(Icon.createWithBitmap(deviceBitmap))
                .build()
            Log.i(TAG, "Devices capsule: small icon type after swap: ${rebuilt.smallIcon?.type}")
            // Round 403: recoverBuilder does not carry Samsung's
            // semFlags, so eligibility must be re-marked on the
            // rebuilt notification or the pill is dropped while
            // the shade card remains.
            return SamsungOneUi7NowBarCompat.markEligible(rebuilt)
        }
        return notification
    }

    // Round 151/152: pill text for a Galaxy Buds pair with an SPP
    // snapshot, e.g. "L 82% · R 79% · Hộp 64% · Thích ứng".
    // Unknown values are omitted, never shown as a stale or
    // invented number. Null when the device has no Buds detail.
    // Round 510: "34% ~ 13h" once drain is learned, plain
    // "34%" before that; never an invented estimate.
    private fun watchBatteryTitleText(
        device: ConnectedDeviceInfo
    ): String {
        val level = device.batteryLevel ?: return ""
        val bolt = if (device.watchCharging) "⚡︎ " else ""
        // Round 585: at 100% the title always says fully
        // charged. On the dock it keeps the bolt + teal;
        // unplugged it returns to the device colour with
        // no bolt and no ETA.
        if (level >= 100) {
            return "$bolt$level% · Đã sạc đầy"
        }
        val eta = device.watchEtaMinutes ?: return "$bolt$level%"
        val hours = eta / 60
        val minutes = eta % 60
        val etaText = when {
            // Galaxy Fit lasts days, not hours.
            hours >= 48 -> "${hours / 24} ngày"
            hours <= 0 -> "${minutes}p"
            minutes == 0 -> "${hours}h"
            else -> "${hours}h ${minutes}p"
        }
        return "$bolt$level% ≈ $etaText"
    }

    private fun budsDetailText(context: Context, device: ConnectedDeviceInfo): String? {
        if (!device.hasBudsDetail) return null
        val parts = mutableListOf<String>()
        device.budsBatteryLeft?.let { parts.add("${if (device.budsChargingLeft) "⚡︎ " else ""}L $it%") }
        device.budsBatteryRight?.let { parts.add("${if (device.budsChargingRight) "⚡︎ " else ""}R $it%") }
        // Original Buds never reports case battery: never
        // render a case percent for it, even from stale data.
        if (device.budsModel?.reportsCaseBattery != false) {
            device.budsBatteryCase?.let { parts.add("${if (device.budsChargingCase) "⚡︎ " else ""}${budsCaseLabel(context)} $it%") }
        }
        device.budsNoiseMode?.let { parts.add(budsNoiseModePillLabel(context, device, it)) }
        return parts.joinToString(" · ").takeIf { it.isNotBlank() }
    }

    // Round 154: battery-only title for the Buds pill, e.g.
    // "L 100% · R 100% · Hộp 64%". Null until an SPP snapshot
    // has produced at least one level.
    // Round 358: one title segment per part, so a charging
    // part can carry the real Samsung bolt bitmap inline in
    // the RemoteViews title row instead of the slanted text
    // glyph. The plain joined form (text bolt) stays for
    // the bridge primary/chip strings, which are String
    // extras and cannot carry an icon, and as the fallback
    // when no Samsung drawable is found.
    internal data class BudsTitleSegment(
        val text: String,
        val charging: Boolean
    )

    internal fun budsBatteryTitleSegments(
        left: Int?,
        right: Int?,
        case: Int?,
        chargingLeft: Boolean,
        chargingRight: Boolean,
        chargingCase: Boolean,
        caseLabel: String
    ): List<BudsTitleSegment> {
        val segments = mutableListOf<BudsTitleSegment>()
        left?.let { segments.add(BudsTitleSegment("L $it%", chargingLeft)) }
        right?.let { segments.add(BudsTitleSegment("R $it%", chargingRight)) }
        case?.let {
            segments.add(BudsTitleSegment("$caseLabel $it%", chargingCase))
        }
        return segments
    }

    private fun budsBatteryTitleSegments(
        context: Context,
        device: ConnectedDeviceInfo
    ): List<BudsTitleSegment> = budsBatteryTitleSegments(
        device.budsBatteryLeft,
        device.budsBatteryRight,
        // No case segment for a model that never reports
        // case battery (original Buds), stale value or not.
        if (device.budsModel?.reportsCaseBattery != false) {
            device.budsBatteryCase
        } else {
            null
        },
        device.budsChargingLeft,
        device.budsChargingRight,
        device.budsChargingCase &&
            device.budsModel?.reportsCaseBattery != false,
        budsCaseLabel(context)
    )

    internal fun budsBatteryTitlePlainText(
        segments: List<BudsTitleSegment>
    ): String? = segments.joinToString(" · ") { segment ->
        "${if (segment.charging) "⚡︎ " else ""}${segment.text}"
    }.takeIf { it.isNotBlank() }

    // Round 379/388: standby text for Samsung's default
    // pill and status-bar chip. U+1F5F2 LIGHTNING MOOD
    // rendered as a tofu box there on the Flip5, so
    // return to ⚡︎ (U+26A1 U+FE0E),
    // which Samsung's font draws as a white bolt. Plain
    // String only: Round 368 spanned text made Samsung drop
    // the standby pill entirely. A thin space (U+2009)
    // keeps a small clear gap before L/R/Hộp, neither stuck
    // to the letter nor as wide as a regular space.
    internal fun budsStandbyChipPlainText(
        segments: List<BudsTitleSegment>
    ): String? = segments.joinToString(" · ") { segment ->
        "${if (segment.charging) "⚡︎\u2009" else ""}${segment.text}"
    }.takeIf { it.isNotBlank() }

    private fun budsBatteryTitleText(
        context: Context,
        device: ConnectedDeviceInfo
    ): String? {
        // Round 210: no mode suffix; it truncated the title.
        return budsBatteryTitlePlainText(
            budsBatteryTitleSegments(context, device)
        )
    }

    private data class BudsTitleViewIds(
        val plain: Int,
        val segmentsRow: Int,
        val boltIds: List<Int>,
        val textIds: List<Int>,
        val separatorIds: List<Int>
    )

    // Round 358: swap the plain title TextView for the
    // segment row only while a part charges and the real
    // Samsung bolt bitmap exists. Segment text keeps the
    // plain title's size/line height and the bolt slot is
    // digit-height (8x11dp), so head depth, the pill crop
    // and the row foot below it do not move. ImageSpan is
    // not used: it is not a ParcelableSpan, so the bitmap
    // would not survive the parcel to SystemUI.
    private fun RemoteViews.setBudsTitle(
        ids: BudsTitleViewIds,
        plainTitle: String,
        segments: List<BudsTitleSegment>,
        boltIcon: Bitmap?,
        textColor: Int
    ) {
        if (boltIcon == null ||
            segments.none { it.charging } ||
            budsBatteryTitlePlainText(segments) != plainTitle
        ) {
            setViewVisibility(ids.plain, View.VISIBLE)
            setViewVisibility(ids.segmentsRow, View.GONE)
            setTextViewText(ids.plain, plainTitle)
            setTextColor(ids.plain, textColor)
            return
        }
        setViewVisibility(ids.plain, View.GONE)
        setViewVisibility(ids.segmentsRow, View.VISIBLE)
        for (index in ids.textIds.indices) {
            val segment = segments.getOrNull(index)
            if (segment == null) {
                setViewVisibility(ids.boltIds[index], View.GONE)
                setViewVisibility(ids.textIds[index], View.GONE)
            } else {
                if (segment.charging) {
                    setImageViewBitmap(ids.boltIds[index], boltIcon)
                    setViewVisibility(ids.boltIds[index], View.VISIBLE)
                } else {
                    setViewVisibility(ids.boltIds[index], View.GONE)
                }
                setViewVisibility(ids.textIds[index], View.VISIBLE)
                setTextViewText(ids.textIds[index], segment.text)
                setTextColor(ids.textIds[index], textColor)
            }
            if (index < ids.separatorIds.size) {
                val separatorId = ids.separatorIds[index]
                if (index < segments.lastIndex) {
                    setViewVisibility(separatorId, View.VISIBLE)
                    setTextColor(separatorId, textColor)
                } else {
                    setViewVisibility(separatorId, View.GONE)
                }
            }
        }
    }

    private fun buildBudsCollapsedRemoteViews(
        context: Context,
        device: ConnectedDeviceInfo,
        title: String,
        subtitle: String
    ): RemoteViews {
        val segments = budsBatteryTitleSegments(context, device)
        val boltIcon = if (segments.any { it.charging }) {
            SamsungDeviceIcons.chargingBoltBitmap(
                context, 0xFFFFFFFF.toInt()
            )
        } else {
            null
        }
        return RemoteViews(
            context.packageName,
            R.layout.notification_buds_collapsed
        ).apply {
            setBudsTitle(
                BudsTitleViewIds(
                    R.id.buds_collapsed_title,
                    R.id.buds_collapsed_title_segments,
                    listOf(
                        R.id.buds_collapsed_title_bolt_1,
                        R.id.buds_collapsed_title_bolt_2,
                        R.id.buds_collapsed_title_bolt_3
                    ),
                    listOf(
                        R.id.buds_collapsed_title_text_1,
                        R.id.buds_collapsed_title_text_2,
                        R.id.buds_collapsed_title_text_3
                    ),
                    listOf(
                        R.id.buds_collapsed_title_sep_1,
                        R.id.buds_collapsed_title_sep_2
                    )
                ),
                title, segments, boltIcon, 0xFFFFFFFF.toInt()
            )
            setTextViewText(
                R.id.buds_collapsed_subtitle, subtitle
            )
        }
    }

    private fun budsExpandedText(context: Context, device: ConnectedDeviceInfo): String {
        val vi = appLocale(context) == AppLocale.VI
        fun status(connected: Boolean, wearing: Boolean, inCase: Boolean, charging: Boolean): String = when {
            charging -> if (vi) "Đang sạc" else "Charging"
            wearing -> if (vi) "Đã kết nối · Đang đeo" else "Connected · Wearing"
            inCase -> if (vi) "Trong hộp" else "In case"
            connected -> if (vi) "Đã kết nối" else "Connected"
            else -> if (vi) "Đã ngắt kết nối" else "Disconnected"
        }
        fun eta(
            etaMinutes: Int?,
            charging: Boolean,
            learningDay: Int?
        ): String = when {
            etaMinutes != null -> " · " +
                GalaxyBudsBatteryEta.formatCompact(
                    etaMinutes, charging, vi
                )
            learningDay != null -> " · " +
                GalaxyBudsBatteryEta.formatLearningCompact(
                    learningDay, vi
                )
            else -> ""
        }
        val lines = mutableListOf<String>()
        lines.add(
            "${budsLeftLabel(context)} " +
                (device.budsBatteryLeft?.let { "${if (device.budsChargingLeft) "⚡︎ " else ""}$it% · " } ?: "") +
                status(device.budsConnectedLeft, device.budsWearingLeft, device.budsInCaseLeft, device.budsChargingLeft) +
                eta(
                    device.budsEtaLeftMinutes, device.budsChargingLeft,
                    device.budsEtaLearningLeftDay
                )
        )
        lines.add(
            "${budsRightLabel(context)} " +
                (device.budsBatteryRight?.let { "${if (device.budsChargingRight) "⚡︎ " else ""}$it% · " } ?: "") +
                status(device.budsConnectedRight, device.budsWearingRight, device.budsInCaseRight, device.budsChargingRight) +
                eta(
                    device.budsEtaRightMinutes, device.budsChargingRight,
                    device.budsEtaLearningRightDay
                )
        )
        if (device.budsModel?.reportsCaseBattery != false) {
            lines.add(
                "${budsCaseLabel(context)} " +
                    (device.budsBatteryCase?.let { "${if (device.budsChargingCase) "⚡︎ " else ""}$it% · " } ?: "") +
                    status(device.budsConnectedCase, false, false, device.budsChargingCase) +
                    eta(
                        device.budsEtaCaseMinutes, device.budsChargingCase,
                        device.budsEtaLearningCaseDay
                    )
            )
        }
        device.budsNoiseMode?.let { lines.add(budsNoiseModePillLabel(context, device, it)) }
        return lines.joinToString("\n")
    }

    /**
     * Modes shown in the segment for this pair: the model's own
     * set, plus the currently reported mode if the firmware is in
     * a mode the model's settings page does not offer (never hide
     * the state the buds are actually in).
     */
    private fun budsSegmentModes(device: ConnectedDeviceInfo): List<GalaxyBudsNoiseMode> {
        val modes = (device.budsModel ?: GalaxyBudsModel.UNKNOWN).noiseModes
        val current = device.budsNoiseMode
        val all = if (current != null && current !in modes) {
            modes + current
        } else {
            modes
        }
        // One display order everywhere — 4:
        // Off/Ambient/Adaptive/ANC, 3: per-model
        // (model.noiseModes order), golden 2: Off
        // left, ANC right.
        return GalaxyBudsNoiseSliderGeometry.orderedModes(all)
    }

    private fun budsNoiseModePendingIntent(
        context: Context,
        device: ConnectedDeviceInfo,
        mode: GalaxyBudsNoiseMode
    ): PendingIntent {
        val intent = Intent(context, GalaxyBudsAncReceiver::class.java).apply {
            action = GalaxyBudsAncReceiver.ACTION_SET_ANC
            putExtra(GalaxyBudsAncReceiver.EXTRA_ADDRESS, device.address)
            putExtra(GalaxyBudsAncReceiver.EXTRA_NOISE_MODE, mode.code)
            putExtra(
                GalaxyBudsAncReceiver.EXTRA_MODEL,
                (device.budsModel ?: GalaxyBudsModel.UNKNOWN).name
            )
        }
        return PendingIntent.getBroadcast(
            context,
            // Per-pair request code (round 153): PendingIntent
            // identity ignores extras, so two Buds pairs sharing
            // a code would overwrite each other's address.
            budsCapsuleId(device) * 4 + mode.code,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildBudsExpandedRemoteViews(
        context: Context,
        device: ConnectedDeviceInfo,
        title: String,
        subtitle: String,
        locked: Boolean
    ): RemoteViews {
        val nightMode = context.resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK
        // Round 649: only the lock card is broken. The
        // unlocked Light shade is confirmed good and keeps
        // the Round 648 palette exactly; the translucent
        // Light lock card turned deep blue over a dark
        // wallpaper, sinking dark title/subtitle/icons and
        // battery tubes. Locked therefore uses the proven
        // dark-card foreground for head and rows, while
        // the slider keeps its pale inactive circles.
        val cardNight = nightMode ==
            Configuration.UI_MODE_NIGHT_YES || locked
        val primaryText = if (cardNight) {
            0xFFF5F7FA.toInt()
        } else {
            0xFF1A1C20.toInt()
        }
        val secondaryText = if (cardNight) {
            0xFFB8C0CC.toInt()
        } else {
            0xFF5A6472.toInt()
        }
        // Round 651: device-name subtitle returns to the
        // restrained secondary-grey hierarchy of the other
        // Now Bars in both themes. Dark/lock cards use a
        // light grey below the near-white title; unlocked
        // Light standby/shade use neutral mid-grey below
        // the near-black title. ETA suffixes keep their
        // established secondaryText, and the values-night
        // shadow remains for pale translucent cards.
        val subtitleText =
            GalaxyBudsNowBarTextColors.subtitleColor(cardNight)
        return RemoteViews(context.packageName, R.layout.notification_buds_expanded).apply {
            val titleSegments =
                budsBatteryTitleSegments(context, device)
            val titleBoltIcon =
                if (titleSegments.any { it.charging }) {
                    SamsungDeviceIcons.chargingBoltBitmap(
                        context, primaryText
                    )
                } else {
                    null
                }
            setBudsTitle(
                BudsTitleViewIds(
                    R.id.buds_title,
                    R.id.buds_title_segments,
                    listOf(
                        R.id.buds_title_bolt_1,
                        R.id.buds_title_bolt_2,
                        R.id.buds_title_bolt_3
                    ),
                    listOf(
                        R.id.buds_title_text_1,
                        R.id.buds_title_text_2,
                        R.id.buds_title_text_3
                    ),
                    listOf(
                        R.id.buds_title_sep_1,
                        R.id.buds_title_sep_2
                    )
                ),
                title, titleSegments, titleBoltIcon, primaryText
            )
            setTextViewText(R.id.buds_subtitle, subtitle)
            setTextColor(R.id.buds_subtitle, subtitleText)

            fun row(
                rowId: Int,
                iconId: Int,
                part: SamsungDeviceIcons.BudsPart,
                iconRes: Int,
                labelId: Int,
                barId: Int,
                boltId: Int,
                valueId: Int,
                label: String,
                level: Int?,
                charging: Boolean = false,
                etaMinutes: Int? = null,
                etaLearningDay: Int? = null
            ) {
                if (level == null) {
                    setViewVisibility(rowId, View.GONE)
                    return
                }
                setViewVisibility(rowId, View.VISIBLE)
                // Round 335: exact Samsung left/right/case
                // battery icon loaded at runtime from SystemUI
                // or the Samsung Buds manager package, tinted
                // to the card text colour; the built-in vector
                // (same Samsung path data for the earbuds) is
                // only the fallback when no Samsung package
                // answers.
                val partIcon = SamsungDeviceIcons.budsPartIconBitmap(
                    context, part, device.budsModel, primaryText
                )
                if (partIcon != null) {
                    setImageViewBitmap(iconId, partIcon)
                } else {
                    setImageViewResource(iconId, iconRes)
                }
                // Round 344 (owner request): ETA moves out
                // of the Trái/Phải/Hộp label to after the
                // percent. The label column shrinks to the
                // label alone and the value column starts
                // 6dp after the bar, so the white bolt and
                // percent sit close to the bar with the ETA
                // behind them ("⚡︎ 92% ≈ 35p"). Row height,
                // card geometry, slider and the pill
                // title/content are unchanged; only the bar
                // gives up the width the ETA text needs.
                setTextViewText(labelId, label)
                setTextColor(labelId, primaryText)
                setProgressBar(barId, 100, level, false)
                // Round 351 (owner request): each part's bar
                // follows its own real charging state — blue
                // while charging. Round 648: not charging is
                // white only on the dark card; on the pale
                // Light Mode card it is primary dark over a
                // pale track, because the white fill vanished
                // there. Geometry, learning label, bolt,
                // slider and pill are unchanged.
                setColorStateList(
                    barId, "setProgressTintList",
                    ColorStateList.valueOf(
                        GalaxyBudsBatteryBarColors.fillColor(
                            charging, level,
                            cardNight
                        )
                    )
                )
                setColorStateList(
                    barId, "setProgressBackgroundTintList",
                    ColorStateList.valueOf(
                        GalaxyBudsBatteryBarColors.trackColor(
                            cardNight
                        )
                    )
                )
                // Round 357: real Samsung charging bolt
                // (SystemUI / jellymgr / budsunitemgr runtime
                // drawable) in the digit-height 7x10dp
                // slot before the
                // percent, tinted to the card text colour —
                // white on the dark card. No Samsung drawable
                // found: slot stays gone and the current
                // text bolt remains. Nothing is redrawn.
                val boltIcon = if (charging) {
                    SamsungDeviceIcons.chargingBoltBitmap(
                        context, primaryText
                    )
                } else {
                    null
                }
                if (boltIcon != null) {
                    setImageViewBitmap(boltId, boltIcon)
                    setViewVisibility(boltId, View.VISIBLE)
                } else {
                    setViewVisibility(boltId, View.GONE)
                }
                val valueText =
                    "${if (charging && boltIcon == null) "⚡︎ " else ""}$level%"
                // Round 350: while the 7-day learning window
                // runs, the ETA slot after the percent reads
                // "học N/7" instead of a number. The label is
                // no longer than "≈ 5h 55p" at the same 0.68
                // relative size, so the value column, battery
                // bar, slider and pill geometry are unchanged.
                val etaSuffix = when {
                    etaMinutes != null ->
                        GalaxyBudsBatteryEta.formatCompact(
                            etaMinutes, charging,
                            appLocale(context) == AppLocale.VI
                        )
                    etaLearningDay != null ->
                        GalaxyBudsBatteryEta.formatLearningCompact(
                            etaLearningDay,
                            appLocale(context) == AppLocale.VI
                        )
                    else -> null
                }
                if (etaSuffix != null) {
                    val etaText = " " + etaSuffix
                    val spanned = SpannableString(valueText + etaText)
                    spanned.setSpan(
                        RelativeSizeSpan(0.68f), valueText.length,
                        spanned.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                    spanned.setSpan(
                        ForegroundColorSpan(secondaryText), valueText.length,
                        spanned.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                    )
                    setTextViewText(valueId, spanned)
                } else {
                    setTextViewText(valueId, valueText)
                }
                setTextColor(valueId, primaryText)
            }
            setViewVisibility(
                R.id.buds_row_spacer,
                if (device.budsBatteryLeft == null) View.VISIBLE else View.GONE
            )
            row(
                R.id.buds_row_left, R.id.buds_icon_left,
                SamsungDeviceIcons.BudsPart.LEFT,
                if (cardNight) R.drawable.ic_buds_left
                else R.drawable.ic_buds_left_dark,
                R.id.buds_label_left,
                R.id.buds_bar_left, R.id.buds_bolt_left,
                R.id.buds_value_left,
                budsLeftLabel(context), device.budsBatteryLeft, device.budsChargingLeft,
                device.budsEtaLeftMinutes, device.budsEtaLearningLeftDay
            )
            row(
                R.id.buds_row_right, R.id.buds_icon_right,
                SamsungDeviceIcons.BudsPart.RIGHT,
                if (cardNight) R.drawable.ic_buds_right
                else R.drawable.ic_buds_right_dark,
                R.id.buds_label_right,
                R.id.buds_bar_right, R.id.buds_bolt_right,
                R.id.buds_value_right,
                budsRightLabel(context), device.budsBatteryRight, device.budsChargingRight,
                device.budsEtaRightMinutes, device.budsEtaLearningRightDay
            )
            row(
                R.id.buds_row_case, R.id.buds_icon_case,
                SamsungDeviceIcons.BudsPart.CASE,
                if (cardNight) R.drawable.ic_buds_case
                else R.drawable.ic_buds_case_dark,
                R.id.buds_label_case,
                R.id.buds_bar_case, R.id.buds_bolt_case,
                R.id.buds_value_case,
                budsCaseLabel(context),
                // Row hides on null level: original Buds has
                // no case battery to show, ever.
                if (device.budsModel?.reportsCaseBattery != false) {
                    device.budsBatteryCase
                } else {
                    null
                },
                device.budsChargingCase &&
                    device.budsModel?.reportsCaseBattery != false,
                device.budsEtaCaseMinutes, device.budsEtaLearningCaseDay
            )

            // Round 317: render the shared confirmed mode, not
            // a possibly stale scan-entry copy, so Now Bar and
            // Galaxy Buds home can never disagree.
            val currentMode = GalaxyBudsSppClient.confirmedNoiseMode(
                device.address, device.budsModel
            ) ?: device.budsNoiseMode
            if (currentMode == null ||
                budsSegmentModes(device).size < 2
            ) {
                // UNKNOWN / unidentified pair: no guessed slider.
                setViewVisibility(R.id.buds_mode_segment, View.GONE)
            } else {
                setViewVisibility(R.id.buds_mode_segment, View.VISIBLE)
                // Round 632: landscape (240dp) and cover
                // (260dp) pin a fixed aspect size. Round 648:
                // portrait also pins its aspect size, capped
                // at the owner-confirmed ~264dp shade width.
                // A wider phone's match_parent segment was
                // stretched into the host height cap and the
                // buttons squashed into wide ovals; the cap
                // keeps every surface at or below the round
                // shade height, centred, with all layers in
                // the same bounds. Round 649: locked portrait
                // alone caps at 248dp because the narrower
                // lock body clipped both outer circles at
                // 264dp; unlocked shade stays 264dp.
                val (segmentSurface, segmentDisplays) =
                    budsSegmentSurface(context)
                val segmentScreenWidthDp = context.resources
                    .configuration.screenWidthDp
                val segmentWidthDp = BudsNowBarSegmentScalePolicy
                    .widthDp(
                        segmentSurface, segmentScreenWidthDp, locked
                    )
                val segmentHeightDp = BudsNowBarSegmentScalePolicy
                    .heightDp(
                        segmentSurface, segmentScreenWidthDp, locked
                    )
                setViewLayoutWidth(
                    R.id.buds_mode_segment,
                    segmentWidthDp,
                    TypedValue.COMPLEX_UNIT_DIP
                )
                setViewLayoutHeight(
                    R.id.buds_mode_segment,
                    segmentHeightDp,
                    TypedValue.COMPLEX_UNIT_DIP
                )
                Log.i(
                    TAG,
                    "Buds segment surface=$segmentSurface " +
                        "displays=[$segmentDisplays] " +
                        "widthDp=$segmentWidthDp locked=$locked"
                )
                val segmentIds = listOf(
                    R.id.buds_mode_1,
                    R.id.buds_mode_2,
                    R.id.buds_mode_3,
                    R.id.buds_mode_4
                )
                val modes = budsSegmentModes(device)
                // Round 316: same design/effect as the restored
                // Galaxy Buds home slider — endpoint circles
                // joined by a fixed grey track, person icons,
                // labels below, and endpoint/label colours
                // cross-fading between dark and blue. No sliding
                // thumb; Round 376 runs one continuous
                // blue bar into the destination stop
                // while pending.
                // The whole slider is one bitmap per frame,
                // so a stuck effect is
                // impossible in either direction. Timing is
                // unchanged: travel eases to 87% at the display
                // refresh rate (60-120Hz), holds there, and
                // completes only on real Buds confirmation; the
                // 1s cooldown is unchanged.
                val pendingTarget = GalaxyBudsSppClient.pendingMode(
                    device.address, device.budsModel
                )
                val pendingFrom = GalaxyBudsSppClient.pendingFromMode(
                    device.address, device.budsModel
                ) ?: currentMode
                val travel = GalaxyBudsSppClient.pendingProgress(
                    device.address, device.budsModel
                ).coerceIn(0f, 1f)
                val targetIndex = modes.indexOf(pendingTarget)
                val fromIndex = modes.indexOf(pendingFrom)
                val selectedIndex = modes.indexOf(currentMode)
                    .coerceAtLeast(0)
                val sliding = pendingTarget != null &&
                    pendingTarget != pendingFrom &&
                    targetIndex >= 0 && fromIndex >= 0
                val thumbPosition = if (sliding) {
                    fromIndex + (targetIndex - fromIndex) * travel
                } else {
                    selectedIndex.toFloat()
                }
                // Round 382: two-mode sliders animate the blue
                // bar in the host process. A ProgressBar whose
                // indeterminate drawable is an
                // AnimatedVectorDrawable is started by SystemUI
                // itself and interpolates at display vsync; no
                // notify() frame stream exists to be rate
                // limited (AOSP caps notification updates at
                // ~5/sec and drops the excess, which is why
                // the 50ms bitmap flipbook stuck). The bitmap
                // carries only icons/labels (plus the golden
                // two-mode track); circles are vector-only
                // (Round 429 settled layer at rest).
                // Round 414: three/four-mode sliders run
                // per-pair host AVDs the same way; every
                // count host-animates while sliding.
                val hostTrain = sliding && modes.size in 2..4
                val arriving = hostTrain &&
                    GalaxyBudsSppClient.pendingArriving(
                        device.address, device.budsModel
                    )
                // Round 430: four-mode two-step Now Bar
                // early a75 swap (posted before the home
                // arrival edge); bitmap colours still key
                // on arriving, so the destination cannot
                // look blue before head contact.
                val nowBarArriving = hostTrain &&
                    GalaxyBudsSppClient.pendingNowBarArriving(
                        device.address, device.budsModel
                    )
                val nowBarArrivalVariant =
                    GalaxyBudsSppClient
                        .pendingNowBarArrivalVariant(
                            device.address, device.budsModel
                        )
                // Round 383: host-train bitmap colours are
                // binary, never progress-lerped. Source stays
                // blue and destination grey for the whole
                // travel leg; the arrival post (head 4dp from
                // the destination edge, touching ~8ms later
                // at linear arrival speed) flips both, so the
                // destination cannot look blue before contact
                // and does not wait for the tail/settled post.
                val hostThumbPosition = when {
                    !hostTrain -> thumbPosition
                    arriving -> targetIndex.toFloat()
                    else -> fromIndex.toFloat()
                }
                // Round 482: label blue fades with the
                // liquid like Galaxy Buds home (source
                // drains, destination fills from head
                // contact to its cap, then post-fills to
                // full at settle), stepped at the existing
                // travel/arrival/settled posts only. No
                // extra notify: a same-phase repost would
                // restart the host AVD train/liquid.
                // Timing/cooldown unchanged.
                val labelWeights = if (!hostTrain) {
                    null
                } else {
                    val cap = GalaxyBudsNoiseSliderGeometry
                        .liquidCapFraction(modes.size)
                        .coerceAtMost(0.5f)
                    List(modes.size) { index ->
                        when {
                            arriving && index == targetIndex -> cap
                            arriving && index == fromIndex -> 0.25f
                            !arriving && index == fromIndex -> 0.75f
                            else -> 0f
                        }
                    }
                }
                setImageViewBitmap(
                    R.id.buds_mode_slider_image,
                    budsNoiseSliderBitmap(
                        context,
                        modes,
                        hostThumbPosition,
                        nightMode == Configuration.UI_MODE_NIGHT_YES,
                        locked = locked,
                        trainFromIndex = if (sliding && !hostTrain) fromIndex else -1,
                        trainTargetIndex = if (sliding && !hostTrain) targetIndex else -1,
                        // Round 386: host-train bitmap carries
                        // no bar, so progress must not enter
                        // its cache key; it churned the cache
                        // clear threshold and forced an
                        // arrival bitmap rebuild at the hold.
                        trainProgress = if (sliding && !hostTrain) {
                            travel
                        } else {
                            0f
                        },
                        // Round 429: circles are transparent
                        // in the bitmap in every state, not
                        // only while sliding. The settled
                        // vector layer (below) draws them at
                        // rest and the host liquid AVDs while
                        // sliding, both grey-inside-clip, so
                        // press/settle never swaps a resampled
                        // bitmap circle for a vector one.
                        // Icons and labels stay stable above;
                        // thumbPosition still drives their
                        // selected colour/weight at rest.
                        hostLiquid = true,
                        // Round 414/429: the 3/4-mode vectors
                        // carry the grey track under the
                        // bitmap at rest (settled layer) as
                        // while sliding (AVD); two modes keep
                        // the bitmap track exactly as golden.
                        hostTrack = modes.size > 2,
                        labelWeights = labelWeights
                    )
                )
                // Round 391: each train overlay has a liquid
                // twin in the same travel/arrival post, so
                // button levels animate in the host with no
                // extra notify, replay or cumulative delay.
                val trainOverlays = listOf(
                    R.id.buds_train_travel_lr to
                        R.id.buds_liquid_travel_lr,
                    R.id.buds_train_travel_rl to
                        R.id.buds_liquid_travel_rl,
                    R.id.buds_train_arrival_lr_a0 to
                        R.id.buds_liquid_arrival_lr_a0,
                    R.id.buds_train_arrival_lr_a30 to
                        R.id.buds_liquid_arrival_lr_a30,
                    R.id.buds_train_arrival_lr_a55 to
                        R.id.buds_liquid_arrival_lr_a55,
                    R.id.buds_train_arrival_lr_a75 to
                        R.id.buds_liquid_arrival_lr_a75,
                    R.id.buds_train_arrival_lr_a87 to
                        R.id.buds_liquid_arrival_lr_a87,
                    R.id.buds_train_arrival_rl_a0 to
                        R.id.buds_liquid_arrival_rl_a0,
                    R.id.buds_train_arrival_rl_a30 to
                        R.id.buds_liquid_arrival_rl_a30,
                    R.id.buds_train_arrival_rl_a55 to
                        R.id.buds_liquid_arrival_rl_a55,
                    R.id.buds_train_arrival_rl_a75 to
                        R.id.buds_liquid_arrival_rl_a75,
                    R.id.buds_train_arrival_rl_a87 to
                        R.id.buds_liquid_arrival_rl_a87
                )
                // Round 414: golden overlays are two-mode
                // only; 3/4 modes use GalaxyBudsNoiseAvd.
                val activeTrainOverlay = if (!hostTrain ||
                    modes.size != 2
                ) {
                    null
                } else if (!arriving) {
                    if (targetIndex > fromIndex) {
                        R.id.buds_train_travel_lr
                    } else {
                        R.id.buds_train_travel_rl
                    }
                } else {
                    // Round 386: arrival variant nearest
                    // the host bar's predicted real head
                    // position when this post is applied
                    // (linear travel from the travel post
                    // plus the post lead), not the eased
                    // home progress, which disagreed with
                    // the linear host bar and jumped it.
                    val lr = targetIndex > fromIndex
                    val predicted = GalaxyBudsNoiseSliderGeometry
                        .predictedNowBarTranslateDp(
                            lastPostedBudsTrainTravelAtElapsedMs
                                .values.maxOrNull(),
                            SystemClock.elapsedRealtime()
                        )
                    when (
                        GalaxyBudsNoiseSliderGeometry
                            .arrivalVariantStartDp(predicted)
                    ) {
                        0f -> if (lr) {
                            R.id.buds_train_arrival_lr_a0
                        } else {
                            R.id.buds_train_arrival_rl_a0
                        }
                        73.76f -> if (lr) {
                            R.id.buds_train_arrival_lr_a30
                        } else {
                            R.id.buds_train_arrival_rl_a30
                        }
                        135.53f -> if (lr) {
                            R.id.buds_train_arrival_lr_a55
                        } else {
                            R.id.buds_train_arrival_rl_a55
                        }
                        177.48f -> if (lr) {
                            R.id.buds_train_arrival_lr_a75
                        } else {
                            R.id.buds_train_arrival_rl_a75
                        }
                        else -> if (lr) {
                            R.id.buds_train_arrival_lr_a87
                        } else {
                            R.id.buds_train_arrival_rl_a87
                        }
                    }
                }
                trainOverlays.forEach { (overlayId, liquidId) ->
                    val active = overlayId == activeTrainOverlay
                    setViewVisibility(
                        overlayId,
                        if (active) View.VISIBLE else View.GONE
                    )
                    setViewVisibility(
                        liquidId,
                        if (active) View.VISIBLE else View.GONE
                    )
                    if (active) {
                        setProgressBar(overlayId, 100, 0, true)
                        setProgressBar(liquidId, 100, 0, true)
                    }
                }
                // Round 414: 3/4-mode combined train+liquid
                // AVD slot for this ordered pair/phase. Only
                // this count's slots are toggled, so the
                // RemoteViews action list stays bounded.
                val activeAvdSlot = if (!hostTrain ||
                    modes.size == 2
                ) {
                    null
                } else {
                    GalaxyBudsNoiseAvd.slotId(
                        modes.size,
                        fromIndex,
                        targetIndex,
                        arriving || nowBarArriving,
                        // Round 430: sticky a75 variant
                        // wins; otherwise predict with the
                        // two-step lead/variant allowed.
                        nowBarArrivalVariant
                            ?: GalaxyBudsNoiseSliderGeometry
                                .arrivalVariantProgress(
                                    lastPostedBudsTrainTravelAtElapsedMs
                                        .values.maxOrNull(),
                                    SystemClock.elapsedRealtime(),
                                    // Round 417: predicted head
                                    // position uses this pair's
                                    // scaled travel duration.
                                    GalaxyBudsNoiseSliderGeometry
                                        .noiseTravelDurationMs(
                                            modes.size,
                                            kotlin.math.abs(
                                                targetIndex - fromIndex
                                            )
                                        ),
                                    // Prediction lead stays the
                                    // apply latency; the early
                                    // post time itself carries
                                    // the extra 50ms.
                                    allowA75 = modes.size == 4 &&
                                        kotlin.math.abs(
                                            targetIndex - fromIndex
                                        ) == 2
                                )
                    )
                }
                GalaxyBudsNoiseAvd.slotIds(modes.size)
                    .forEach { slotId ->
                        val active = slotId == activeAvdSlot
                        setViewVisibility(
                            slotId,
                            if (active) View.VISIBLE else View.GONE
                        )
                        if (active) {
                            setProgressBar(slotId, 100, 0, true)
                        }
                    }
                // Round 429: settled vector layer. At rest
                // exactly the selected stop's plain-vector
                // slot shows (grey-inside-clip circles,
                // selected full blue, 3/4 track); while
                // sliding none shows, because the liquid/
                // AVD overlay draws the same clip-edge
                // circles. Same ProgressBar slot form and
                // setProgressBar indeterminate call as the
                // sliding overlays: a plain VectorDrawable
                // is not Animatable, so SystemUI draws it
                // static at the slot bounds with no spin or
                // restart, at the same scale as the AVD.
                // Only this count's slots are toggled, like
                // the AVD slots above; every post inflates a
                // fresh RemoteViews with all slots gone.
                val activeSettledSlot = if (hostTrain) {
                    null
                } else {
                    GalaxyBudsNoiseAvd.settledSlotId(
                        modes.size, selectedIndex
                    )
                }
                GalaxyBudsNoiseAvd.settledSlotIds(modes.size)
                    .forEach { slotId ->
                        val active = slotId == activeSettledSlot
                        setViewVisibility(
                            slotId,
                            if (active) View.VISIBLE else View.GONE
                        )
                        if (active) {
                            setProgressBar(slotId, 100, 0, true)
                        }
                    }
                segmentIds.forEachIndexed { index, segmentId ->
                    val mode = modes.getOrNull(index)
                    if (mode == null) {
                        setViewVisibility(segmentId, View.GONE)
                    } else {
                        setViewVisibility(segmentId, View.VISIBLE)
                        // Round 583: a reported mode outside
                        // the model catalog is shown as the
                        // current state but is not tappable;
                        // the receiver would refuse it and
                        // the segment looked broken. Geometry
                        // and golden Tắt/ANC are untouched.
                        val catalogModes =
                            (device.budsModel
                                ?: GalaxyBudsModel.UNKNOWN)
                                .noiseModes
                        if (mode in catalogModes) {
                            setOnClickPendingIntent(
                                segmentId,
                                budsNoiseModePendingIntent(
                                    context, device, mode
                                )
                            )
                        }
                    }
                }
            }
        }
    }

    /**
     * Slider label lines: the two-mode Buds3 pair uses
     * Samsung's full wording from the owner's screenshot
     * ("Tắt" / "Loại bỏ tiếng ồn chủ động"), the long ANC
     * wording wrapped to two compact lines centred under
     * its circle (Round 327, same as Galaxy Buds home);
     * three- and four-mode models keep the short labels so
     * they cannot overlap.
     */
    private fun budsNoiseSliderLabelLines(
        context: Context,
        mode: GalaxyBudsNoiseMode,
        modeCount: Int
    ): List<String> = if (mode == GalaxyBudsNoiseMode.ANC && modeCount == 2) {
        // Round 414: full ANC wording in the app language.
        when (budsNoiseLanguage(context)) {
            "vi" -> listOf("Loại bỏ tiếng", "ồn chủ động")
            "en" -> listOf("Active noise", "cancelling")
            "es" -> listOf("Cancelación", "de ruido")
            "de" -> listOf("Aktive Geräusch-", "unterdrückung")
            else -> listOf("ANC")
        }
    } else {
        listOf(budsNoiseModeLabel(context, mode))
    }

    /**
     * Draws the restored Galaxy Buds home noise slider as one
     * bitmap: exact Samsung noise-mode icons (Round 336,
     * person fallback) and labels below, plus the golden
     * two-mode grey track. Circles are never drawn here
     * (Round 429: [hostLiquid] is always true from the sole
     * caller; the vector settled/AVD layer under the bitmap
     * owns them, and [hostTrack] likewise hands the 3/4-mode
     * track to that layer in every state). [thumbPosition]
     * is selection
     * progress in mode-index units; endpoint and label colours
     * cross-fade dark<->blue with it, exactly like home's
     * AnimatedContainer. No sliding thumb; one
     * continuous blue bar only while pending,
     * destination blue on arrival (Round 376),
     * so neither direction can look stuck.
     */
    private fun budsNoiseSliderBitmap(
        context: Context,
        modes: List<GalaxyBudsNoiseMode>,
        thumbPosition: Float,
        night: Boolean,
        locked: Boolean = false,
        trainFromIndex: Int = -1,
        trainTargetIndex: Int = -1,
        trainProgress: Float = 0f,
        hostLiquid: Boolean = false,
        hostTrack: Boolean = false,
        labelWeights: List<Float>? = null
    ): Bitmap {
        // Round 318/329/336: Galaxy Buds home slider with
        // 48dp circles, exact Samsung noise-mode icons, 6dp
        // track centred on the circles and 12sp labels.
        // Round 340 compacts only the Now Bar card: drawn
        // on a 330x76dp canvas (Rounds 633-634: trimmed
        // from 84dp so the shade height cap cannot
        // compress the circles into wide ovals; width,
        // circle size and horizontal centres unchanged),
        // the long ANC label still
        // wraps to two lines centred under its circle
        // (Round 327), and the layout wraps the bitmap
        // aspect ratio instead of forcing a taller frame,
        // so fitCenter cannot letterbox spare space under
        // the labels on narrower cards.
        // Round 385: render at display density capped at
        // 3x instead of fixed 4x. The old 1320x336 bitmap
        // was ~1.8MB to parcel on every travel/arrival/
        // settled post; 3x still covers the Flip5 card
        // pixel-for-pixel and cuts parcel/GC work by 44%.
        val scale = context.resources.displayMetrics.density
            .coerceIn(2f, 3f)
        val cacheKey = listOf(
            modes.joinToString("-") { it.name },
            (thumbPosition * 1000f).toInt(),
            night,
            locked,
            trainFromIndex,
            trainTargetIndex,
            (trainProgress * 1000f).toInt(),
            hostLiquid,
            hostTrack,
            labelWeights?.joinToString("-") {
                (it * 1000f).toInt().toString()
            },
            scale,
            // Round 414: labels follow the app language
            // (incl. es/de), so the cache key must too.
            budsNoiseLanguage(context)
        ).joinToString("|")
        budsNoiseSliderBitmapCache[cacheKey]?.let { return it }
        val width = (330 * scale).toInt()
        val height = (76 * scale).toInt()
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val centerY = 24f * scale
        val radius = 24f * scale
        // Round 329: Round 327 fixed span restored for every
        // mode count (no per-count auto spacing), same
        // geometry as Galaxy Buds home; edge inset 38dp
        // instead of 34dp makes the span just 8dp shorter.
        // Labels stay centred under their circles
        // (Round 327).
        val centers = GalaxyBudsNoiseSliderGeometry
            .centersDp(330f, modes.size)
            .map { centerDp -> centerDp * scale }
        // Round 648: Dark Mode keeps the home colours
        // exactly (selected #387AFF, unselected
        // circle/track #3E3E3E, label #FAFAFF, white icon).
        // Light Mode uses a pale inactive circle/track
        // with dark labels/icons; white labels on the pale
        // card were unreadable. The vector layer reads the
        // same inactive colour from @color/buds_noise_inactive.
        val blue = GalaxyBudsNoiseSliderColors.SELECTED
        val trackColor = GalaxyBudsNoiseSliderColors.inactive(night)
        val circleColor = GalaxyBudsNoiseSliderColors.inactive(night)
        val labelColor = GalaxyBudsNoiseSliderColors
            .label(night, locked)
        val selectedLabelColor = GalaxyBudsNoiseSliderColors
            .selectedLabel(night, locked)

        // Material Icons.person at 28dp, same proportions as
        // home: head circle r=4/24 of the icon box centred
        // at (12,8)/24, shoulders spanning x=4..20/24 with a
        // flat bottom at y=22/24.
        fun person(cx: Float, color: Int) {
            val unit = 28f * scale / 24f
            // Round 610: fallback glyph spans -8..+10
            // units around its origin, so shift up one
            // unit to centre its bounds in the circle
            // on every surface and mode count.
            val cy = centerY - unit
            paint.style = Paint.Style.FILL
            paint.color = color
            canvas.drawCircle(cx, cy - 4f * unit, 4f * unit, paint)
            val shoulders = Path().apply {
                moveTo(cx - 8f * unit, cy + 10f * unit)
                cubicTo(
                    cx - 8f * unit, cy + 4.7f * unit,
                    cx - 4.5f * unit, cy + 2f * unit,
                    cx, cy + 2f * unit
                )
                cubicTo(
                    cx + 4.5f * unit, cy + 2f * unit,
                    cx + 8f * unit, cy + 4.7f * unit,
                    cx + 8f * unit, cy + 10f * unit
                )
                close()
            }
            canvas.drawPath(shoulders, paint)
        }

        val clamped = thumbPosition.coerceIn(0f, (modes.size - 1).toFloat())
        val trainDirection = (trainTargetIndex - trainFromIndex)
            .coerceIn(-1, 1)
        // Round 378: destination blue is gated by the
        // bar head touching its circle, never by progress
        // alone; it completes only when the tail enters
        // the station at progress 1.
        fun selectionWeight(index: Int): Float {
            if (trainDirection == 0) {
                return (1f - kotlin.math.abs(clamped - index))
                    .coerceIn(0f, 1f)
            }
            // Round 412: bitmap-frame sliders use the
            // same liquid levels as Galaxy Buds home and
            // the golden two-mode Now Bar: source drains
            // top-down until head contact, destination
            // stays empty before contact, then fills
            // bottom-up while the tail enters.
            val fractions = GalaxyBudsNoiseSliderGeometry
                .liquidFractions(
                    trainProgress,
                    kotlin.math.abs(
                        centers[trainTargetIndex] -
                            centers[trainFromIndex]
                    ) / scale,
                    modes.size
                )
            return when (index) {
                trainTargetIndex -> fractions.second
                trainFromIndex -> fractions.first
                else -> 0f
            }
        }

        // Round 392: fixed 6dp grey track only between the
        // outer button edges, in every state. The old
        // round cap extended 3dp past each edge and left a
        // grey notch over the selected button after a
        // switch; a butt cap ends exactly at the edge.
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 6f * scale
        paint.strokeCap = Paint.Cap.BUTT
        paint.color = trackColor
        // Round 414/429: hostTrack means the vector layer
        // under the bitmap (settled at rest, AVD while
        // sliding) already draws the grey track; drawing
        // it here too would cover the host train bar.
        if (centers.size > 1 && !hostTrack) {
            val centersDp = centers.map { it / scale }
            val trackLeft = GalaxyBudsNoiseSliderGeometry
                .trackLeftDp(centersDp) * scale
            val trackRight = GalaxyBudsNoiseSliderGeometry
                .trackRightDp(centersDp) * scale
            canvas.drawLine(trackLeft, centerY, trackRight, centerY, paint)
        }
        paint.strokeCap = Paint.Cap.ROUND
        // Round 376: same continuous blue bar as Galaxy
        // Buds home, no separate cars or gaps. The head
        // front travels centre to centre, holding at 87%
        // until Buds confirm; the arrival leg overshoots
        // the destination centre by one full bar length
        // so the tail follows into the station and
        // disappears. At progress 1 and at rest there is
        // no blue on the grey track, only the selected
        // button.
        if (trainDirection != 0 && centers.size > 1 &&
            trainFromIndex in centers.indices &&
            trainTargetIndex in centers.indices
        ) {
            val headX = GalaxyBudsNoiseSliderGeometry.trainHeadDp(
                centers[trainFromIndex] / scale,
                centers[trainTargetIndex] / scale,
                trainProgress
            ) * scale
            // Round 412: scaled train, clipped to the
            // tube between source/destination edges so
            // it can never cross an unselected stop.
            val length = GalaxyBudsNoiseSliderGeometry
                .trainLengthDp(
                    (centers[trainTargetIndex] -
                        centers[trainFromIndex]) / scale
                ) * scale
            val rawLeft = if (trainDirection > 0) {
                headX - length
            } else {
                headX
            }
            val rawRight = rawLeft + length
            val clipLeft = GalaxyBudsNoiseSliderGeometry
                .segmentClipLeftDp(
                    centers[trainFromIndex] / scale,
                    centers[trainTargetIndex] / scale
                ) * scale
            val clipRight = GalaxyBudsNoiseSliderGeometry
                .segmentClipRightDp(
                    centers[trainFromIndex] / scale,
                    centers[trainTargetIndex] / scale
                ) * scale
            val left = rawLeft.coerceIn(clipLeft, clipRight)
            val right = rawRight.coerceIn(clipLeft, clipRight)
            if (right > left) {
                paint.color = blue
                canvas.drawLine(left, centerY, right, centerY, paint)
            }
        }
        // Endpoint icons over the vector circles (the
        // !hostLiquid circle fill below is unreachable
        // from the sole caller since Round 429 and stays
        // only as a defensive fallback), each carrying
        // the exact Samsung noise-mode icon
        // (Round 336: Off = person + 40% arc, ANC = person
        // + solid arc, Ambient/Adaptive siblings), drawn in
        // a 36dp box so the glyph inside Samsung's
        // 44-viewport vector lands near 28dp like home.
        // The Material person glyph remains the fallback,
        // keeping its old unselected-Off dimming.
        modes.forEachIndexed { index, mode ->
            val weight = selectionWeight(index)
            if (!hostLiquid) {
                paint.style = Paint.Style.FILL
                paint.color = circleColor
                canvas.drawCircle(
                    centers[index], centerY, radius, paint
                )
                if (weight > 0f) {
                    // Liquid level: blue rises from the
                    // bottom of the circle, clipped to it.
                    val save = canvas.save()
                    val clip = Path().apply {
                        addCircle(
                            centers[index], centerY, radius,
                            Path.Direction.CW
                        )
                    }
                    canvas.clipPath(clip)
                    paint.color = blue
                    canvas.drawRect(
                        centers[index] - radius,
                        centerY + radius - 2f * radius * weight,
                        centers[index] + radius,
                        centerY + radius,
                        paint
                    )
                    canvas.restoreToCount(save)
                }
            }
            val icon = SamsungDeviceIcons.budsNoiseIconBitmap(
                context, mode,
                GalaxyBudsNoiseSliderColors.icon(night, weight)
            )
            if (icon != null) {
                val half = 18f * scale
                paint.alpha = 255
                canvas.drawBitmap(
                    icon,
                    null,
                    RectF(
                        centers[index] - half, centerY - half,
                        centers[index] + half, centerY + half
                    ),
                    paint
                )
            } else {
                val iconAlpha = if (mode == GalaxyBudsNoiseMode.OFF) {
                    0.4f + 0.6f * weight
                } else {
                    1f
                }
                person(
                    centers[index],
                    (GalaxyBudsNoiseSliderColors.icon(night, weight) and
                        0x00FFFFFF) or
                        ((iconAlpha * 255f).toInt() shl 24)
                )
            }
        }

        // Labels below: compact gap under the circle, 12sp,
        // each line centred exactly under its circle (Tắt
        // under the left circle, the wrapped ANC lines
        // under the right one); colour cross-fades to blue
        // and weight turns semibold as selection arrives,
        // as home. Only a safety clamp keeps a line inside
        // the bitmap on narrow renderings.
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.LEFT
        modes.forEachIndexed { index, mode ->
            // Round 482: host label fade weights when
            // sliding; selection weight otherwise.
            val weight = labelWeights?.getOrNull(index)
                ?: selectionWeight(index)
            val lines = budsNoiseSliderLabelLines(context, mode, modes.size)
            // Home turns semibold only near full blue;
            // matching it keeps label width (and centre)
            // stable through the fade.
            paint.isFakeBoldText = weight > 0.9f
            paint.textSize = 12f * scale
            val spacing = if (centers.size > 1) {
                centers[1] - centers[0]
            } else {
                width.toFloat()
            }
            val available = spacing + 64f * scale
            val measured = lines.maxOf { paint.measureText(it) }
            if (measured > available) {
                paint.textSize = (12f * scale * available / measured)
                    .coerceAtLeast(7f * scale)
            }
            val fillColor = GalaxyBudsNoiseSliderColors
                .lerpColor(labelColor, selectedLabelColor, weight)
            val haloColor = GalaxyBudsNoiseSliderColors
                .labelHalo(night, weight, locked)
            lines.forEachIndexed { lineIndex, line ->
                val textWidth = paint.measureText(line)
                val x = (centers[index] - textWidth / 2f)
                    .coerceIn(2f, width - textWidth - 2f)
                // Circle bottom is 48dp; the 59dp first
                // baseline leaves the light gap under the
                // golden button, and the 73.4dp second
                // baseline keeps both "Loại bỏ tiếng" /
                // "ồn chủ động" lines inside the 76dp
                // bitmap on lock and shade alike
                // (Rounds 633-634 trim from 64/78.4dp).
                val baseline = (59f + lineIndex * 14.4f) * scale
                // Round 648/649: thin dark halo behind a
                // near-white label (Dark Mode, or locked
                // Light on the deep-blue lock card). Same
                // centre and baseline; unlocked Light
                // labels draw no halo, as Round 648.
                if (haloColor != 0) {
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 1.6f * scale
                    paint.strokeJoin = Paint.Join.ROUND
                    paint.color = haloColor
                    canvas.drawText(line, x, baseline, paint)
                    paint.style = Paint.Style.FILL
                }
                paint.color = fillColor
                canvas.drawText(line, x, baseline, paint)
            }
        }
        paint.isFakeBoldText = false
        if (budsNoiseSliderBitmapCache.size >= 24) {
            budsNoiseSliderBitmapCache.clear()
        }
        budsNoiseSliderBitmapCache[cacheKey] = bitmap
        return bitmap
    }

    private fun budsLeftLabel(context: Context): String = when (appLocale(context)) {
        AppLocale.VI -> "Trái"
        AppLocale.RU -> "Левый"
        AppLocale.TR -> "Sol"
        AppLocale.PT_BR -> "Esquerdo"
        AppLocale.ZH_HANS -> "左耳"
        AppLocale.ZH_HANT -> "左耳"
        AppLocale.KO -> "왼쪽"
        AppLocale.EN -> "Left"
    }

    private fun budsRightLabel(context: Context): String = when (appLocale(context)) {
        AppLocale.VI -> "Phải"
        AppLocale.RU -> "Правый"
        AppLocale.TR -> "Sağ"
        AppLocale.PT_BR -> "Direito"
        AppLocale.ZH_HANS -> "右耳"
        AppLocale.ZH_HANT -> "右耳"
        AppLocale.KO -> "오른쪽"
        AppLocale.EN -> "Right"
    }

    private fun budsCaseLabel(context: Context): String = when (appLocale(context)) {
        AppLocale.VI -> "Hộp"
        AppLocale.RU -> "Кейс"
        AppLocale.TR -> "Kutu"
        AppLocale.PT_BR -> "Estojo"
        AppLocale.ZH_HANS -> "充电盒"
        AppLocale.ZH_HANT -> "充電盒"
        AppLocale.KO -> "케이스"
        AppLocale.EN -> "Case"
    }

    /**
     * Round 414: noise-slider labels follow the app
     * language, including Spanish/German which the
     * capsule AppLocale enum does not carry (it falls
     * back to English there). Returns a short language
     * key: the stored app language tag when set, else
     * the system locale.
     */
    private fun budsNoiseLanguage(context: Context): String {
        val tag = ConverterPrefs(context).getAppLanguageTag()
            .trim().replace('_', '-').lowercase(Locale.ROOT)
        val raw = if (tag.isNotBlank() && tag != "system") {
            tag
        } else {
            currentLocale(context)?.toLanguageTag()
                ?.lowercase(Locale.ROOT).orEmpty()
        }
        return when {
            raw.startsWith("vi") -> "vi"
            raw.startsWith("es") -> "es"
            raw.startsWith("de") -> "de"
            raw.startsWith("ru") -> "ru"
            raw.startsWith("tr") -> "tr"
            raw.startsWith("pt") -> "pt"
            raw.startsWith("zh") &&
                (raw.contains("hant") || raw.contains("-tw") ||
                    raw.contains("-hk") || raw.contains("-mo")) ->
                "zh-hant"
            raw.startsWith("zh") -> "zh"
            raw.startsWith("ko") -> "ko"
            else -> "en"
        }
    }

    private fun budsAncOffText(context: Context): String =
        when (budsNoiseLanguage(context)) {
            "vi" -> "Tắt"
            "es" -> "Desactivado"
            "de" -> "Aus"
            "ru" -> "Выкл"
            "tr" -> "Kapalı"
            "pt" -> "Desligado"
            "zh" -> "关闭"
            "zh-hant" -> "關閉"
            "ko" -> "끄기"
            else -> "Off"
        }

    private fun budsNoiseModeLabel(
        context: Context,
        mode: GalaxyBudsNoiseMode
    ): String = when (mode) {
        GalaxyBudsNoiseMode.ANC -> "ANC"
        GalaxyBudsNoiseMode.OFF -> budsAncOffText(context)
        GalaxyBudsNoiseMode.AMBIENT ->
            when (budsNoiseLanguage(context)) {
                "vi" -> "Xuyên âm"
                "es" -> "Ambiente"
                "de" -> "Umgebung"
                "ru" -> "Прозрачн."
                "tr" -> "Ortam"
                "pt" -> "Ambiente"
                "zh" -> "环境音"
                "zh-hant" -> "環境音"
                "ko" -> "주변 소리"
                else -> "Ambient"
            }
        GalaxyBudsNoiseMode.ADAPTIVE ->
            when (budsNoiseLanguage(context)) {
                "vi" -> "Thích ứng"
                "es" -> "Adaptativo"
                "de" -> "Adaptiv"
                "ru" -> "Адаптив."
                "tr" -> "Uyarlanabilir"
                "pt" -> "Adaptativo"
                "zh" -> "自适应"
                "zh-hant" -> "自適應"
                "ko" -> "적응형"
                else -> "Adaptive"
            }
    }

    /**
     * Pill wording for the current mode. A two-mode pair keeps the
     * round-151 "ANC tắt" / "Xuyên âm tắt" form so the pill says
     * what is off; with three or four modes the plain mode name
     * (including "Tắt") is unambiguous on its own.
     */
    private fun budsNoiseModePillLabel(
        context: Context,
        device: ConnectedDeviceInfo,
        mode: GalaxyBudsNoiseMode
    ): String {
        if (mode != GalaxyBudsNoiseMode.OFF) {
            return budsNoiseModeLabel(context, mode)
        }
        val modes = budsSegmentModes(device)
        val active = modes.firstOrNull { it != GalaxyBudsNoiseMode.OFF }
        return if (modes.size == 2 && active != null) {
            "${budsNoiseModeLabel(context, active)} " +
                budsAncOffText(context).lowercase(Locale.ROOT)
        } else {
            budsAncOffText(context)
        }
    }

    // Tap opens Galaxy Wearable when it is installed (the Galaxy
    // accessories' home), else the system Bluetooth settings, so
    // the tap never dead-ends on non-Samsung setups.
    private fun connectedDevicesContentIntent(context: Context): PendingIntent? {
        val wearableIntent = context.packageManager
            .getLaunchIntentForPackage(GALAXY_WEARABLE_PACKAGE)
            ?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        val bluetoothIntent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val target = wearableIntent
            ?: bluetoothIntent.takeIf { it.resolveActivity(context.packageManager) != null }
            ?: return null
        return PendingIntent.getActivity(
            context,
            DEVICES_CAPSULE_ID,
            target,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /**
     * Round 289 (owner request): tapping the Buds pill/card
     * opens LiveBridge's own Galaxy Buds home directly. LiveBridge
     * now owns the SPP control channel, so Samsung Customize /
     * jellymgr is no longer the destination. The Watch FE and
     * other devices keep connectedDevicesContentIntent above,
     * and the ANC/Tắt segment actions are untouched.
     */
    private fun budsSettingsContentIntent(
        context: Context,
        device: ConnectedDeviceInfo
    ): PendingIntent {
        val target = Intent(context, MainActivity::class.java).apply {
            action = MainActivity.ACTION_OPEN_GALAXY_BUDS
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
            putExtra(MainActivity.EXTRA_DESTINATION, MainActivity.DESTINATION_GALAXY_BUDS)
            putExtra("device_address", device.address)
        }
        Log.i(TAG, "Buds pill tap target: LiveBridge Galaxy Buds")
        return PendingIntent.getActivity(
            context,
            budsCapsuleId(device),
            target,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun headphonesContentIntent(
        context: Context,
        device: ConnectedDeviceInfo
    ): PendingIntent? {
        val target = Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            .apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        if (target.resolveActivity(context.packageManager) == null) {
            return null
        }
        return PendingIntent.getActivity(
            context,
            headphonesCapsuleId(device),
            target,
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun otherHeadphonesIconBitmap(
        context: Context
    ): Bitmap? {
        otherHeadphonesIconBitmap?.let { return it }
        return runCatching {
            val encoded = context.assets
                .open("other_headphones_icon.png.b64")
                .bufferedReader()
                .use { it.readText() }
                .replace(Regex("\\s"), "")
            val bytes = Base64.decode(encoded, Base64.DEFAULT)
            val source = BitmapFactory.decodeByteArray(
                bytes, 0, bytes.size
            ) ?: return null
            // The supplied PNG fills its square canvas edge
            // to edge. Keep its exact shape/details and only
            // scale it into the same 192px icon canvas the
            // Samsung glyphs use, with a small safety margin
            // so the host disc never clips the earbuds.
            val canvasSize = 192
            val glyphSize = 168
            val offset = (canvasSize - glyphSize) / 2f
            val bitmap = Bitmap.createBitmap(
                canvasSize, canvasSize, Bitmap.Config.ARGB_8888
            )
            Canvas(bitmap).drawBitmap(
                source,
                null,
                RectF(
                    offset, offset,
                    offset + glyphSize, offset + glyphSize
                ),
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    isFilterBitmap = true
                }
            )
            source.recycle()
            bitmap.also { otherHeadphonesIconBitmap = it }
        }.onFailure { error ->
            Log.w(
                TAG,
                "Tai nghe khác PNG icon decode failed: " +
                    error.message
            )
        }.getOrNull()
    }

    private fun connectedDevicesIconRes(kind: ConnectedDeviceKind): Int {
        return when (kind) {
            ConnectedDeviceKind.WATCH -> R.drawable.ic_device_watch
            ConnectedDeviceKind.BUDS -> R.drawable.ic_device_buds
            ConnectedDeviceKind.BAND -> R.drawable.ic_device_band
            ConnectedDeviceKind.RING -> R.drawable.ic_device_ring
            ConnectedDeviceKind.GLASSES -> R.drawable.ic_device_glasses
            ConnectedDeviceKind.HEADPHONES -> R.drawable.ic_device_headphones
            ConnectedDeviceKind.SPEAKER -> R.drawable.ic_device_speaker
            ConnectedDeviceKind.PHONE -> R.drawable.ic_device_phone
            ConnectedDeviceKind.GENERIC -> R.drawable.ic_device_generic
        }
    }

    private fun connectedDevicesChannelText(context: Context): MirrorChannelText {
        return when (appLocale(context)) {
            AppLocale.RU -> MirrorChannelText(
                name = "Подключённые устройства",
                description = "Подключённые по Bluetooth часы, наушники и другие аксессуары на панели Now Bar"
            )
            AppLocale.TR -> MirrorChannelText(
                name = "Bağlı cihazlar",
                description = "Now Bar'da bağlı Bluetooth saatler, kulaklıklar ve diğer aksesuarlar"
            )
            AppLocale.PT_BR -> MirrorChannelText(
                name = "Dispositivos conectados",
                description = "Relógios, fones e outros acessórios Bluetooth conectados na Now Bar"
            )
            AppLocale.ZH_HANS -> MirrorChannelText(
                name = "已连接设备",
                description = "Now Bar 上已连接的蓝牙手表、耳机和其他配件"
            )
            AppLocale.ZH_HANT -> MirrorChannelText(
                name = "已連接裝置",
                description = "Now Bar 上已連接的藍牙手錶、耳機和其他配件"
            )
            AppLocale.KO -> MirrorChannelText(
                name = "연결된 기기",
                description = "Now Bar에 표시되는 연결된 블루투스 워치, 버즈 및 기타 액세서리"
            )
            AppLocale.VI -> MirrorChannelText(
                name = "Thiết bị đã kết nối",
                description = "Đồng hồ, tai nghe và phụ kiện Bluetooth đang kết nối, hiển thị trên Now Bar"
            )
            AppLocale.EN -> MirrorChannelText(
                name = "Connected devices",
                description = "Connected Bluetooth watches, earbuds and other accessories on the Now Bar"
            )
        }
    }

    // Tier 2 (round 85): battery segment for devices whose level
    // the Bluetooth stack knows; devices without one (the Watch
    // FE) simply omit it.
    private fun connectedDevicesBatteryText(context: Context, level: Int): String {
        return when (appLocale(context)) {
            AppLocale.RU -> "Батарея $level%"
            AppLocale.TR -> "Pil %$level"
            AppLocale.PT_BR -> "Bateria $level%"
            AppLocale.ZH_HANS -> "电量 $level%"
            AppLocale.ZH_HANT -> "電量 $level%"
            AppLocale.KO -> "배터리 $level%"
            AppLocale.VI -> "Pin $level%"
            AppLocale.EN -> "Battery $level%"
        }
    }

    private fun connectedDevicesNowBarText(context: Context): String {
        return when (appLocale(context)) {
            AppLocale.RU -> "Настройка Now Bar..."
            AppLocale.TR -> "Now Bar ayarlanıyor..."
            AppLocale.PT_BR -> "Configurando a Now Bar..."
            AppLocale.ZH_HANS -> "正在设置 Now Bar..."
            AppLocale.ZH_HANT -> "正在設定 Now Bar..."
            AppLocale.KO -> "Now Bar 설정 중..."
            AppLocale.VI -> "Đang thiết lập Now Bar..."
            AppLocale.EN -> "Setting up Now Bar..."
        }
    }

    private fun connectedDevicesCountText(context: Context, count: Int): String {
        return when (appLocale(context)) {
            AppLocale.RU -> "Подключено устройств: $count"
            AppLocale.TR -> "$count cihaz bağlı"
            AppLocale.PT_BR -> if (count == 1) "1 dispositivo conectado" else "$count dispositivos conectados"
            AppLocale.ZH_HANS -> "$count 台设备已连接"
            AppLocale.ZH_HANT -> "$count 台裝置已連接"
            AppLocale.KO -> "기기 ${count}대 연결됨"
            AppLocale.VI -> "$count thiết bị đã kết nối"
            AppLocale.EN -> if (count == 1) "1 device connected" else "$count devices connected"
        }
    }

    private fun connectedDevicesShortCountText(context: Context, count: Int): String {
        return when (appLocale(context)) {
            AppLocale.RU -> "$count устр."
            AppLocale.TR -> "$count cihaz"
            AppLocale.PT_BR -> "$count dispositivos"
            AppLocale.ZH_HANS -> "$count 台设备"
            AppLocale.ZH_HANT -> "$count 台裝置"
            AppLocale.KO -> "${count}대"
            AppLocale.VI -> "$count thiết bị"
            AppLocale.EN -> "$count devices"
        }
    }

    private fun connectedDevicesKindLabel(
        context: Context,
        kind: ConnectedDeviceKind
    ): String {
        return when (kind) {
            ConnectedDeviceKind.WATCH -> when (appLocale(context)) {
                AppLocale.RU -> "Часы"
                AppLocale.TR -> "Saat"
                AppLocale.PT_BR -> "Relógio"
                AppLocale.ZH_HANS -> "手表"
                AppLocale.ZH_HANT -> "手錶"
                AppLocale.KO -> "워치"
                AppLocale.VI -> "Đồng hồ"
                AppLocale.EN -> "Watch"
            }
            ConnectedDeviceKind.BUDS -> when (appLocale(context)) {
                AppLocale.RU -> "Наушники"
                AppLocale.TR -> "Kulaklık"
                AppLocale.PT_BR -> "Fones"
                AppLocale.ZH_HANS -> "耳机"
                AppLocale.ZH_HANT -> "耳機"
                AppLocale.KO -> "버즈"
                AppLocale.VI -> "Tai nghe"
                AppLocale.EN -> "Earbuds"
            }
            ConnectedDeviceKind.BAND -> when (appLocale(context)) {
                AppLocale.RU -> "Браслет"
                AppLocale.TR -> "Bileklik"
                AppLocale.PT_BR -> "Pulseira"
                AppLocale.ZH_HANS -> "手环"
                AppLocale.ZH_HANT -> "手環"
                AppLocale.KO -> "밴드"
                AppLocale.VI -> "Vòng đeo tay"
                AppLocale.EN -> "Band"
            }
            ConnectedDeviceKind.RING -> when (appLocale(context)) {
                AppLocale.RU -> "Кольцо"
                AppLocale.TR -> "Yüzük"
                AppLocale.PT_BR -> "Anel"
                AppLocale.ZH_HANS -> "戒指"
                AppLocale.ZH_HANT -> "戒指"
                AppLocale.KO -> "링"
                AppLocale.VI -> "Nhẫn"
                AppLocale.EN -> "Ring"
            }
            ConnectedDeviceKind.GLASSES -> when (appLocale(context)) {
                AppLocale.RU -> "Очки"
                AppLocale.TR -> "Gözlük"
                AppLocale.PT_BR -> "Óculos"
                AppLocale.ZH_HANS -> "眼镜"
                AppLocale.ZH_HANT -> "眼鏡"
                AppLocale.KO -> "안경"
                AppLocale.VI -> "Kính"
                AppLocale.EN -> "Glasses"
            }
            ConnectedDeviceKind.HEADPHONES -> when (appLocale(context)) {
                AppLocale.RU -> "Наушники"
                AppLocale.TR -> "Kulaklık"
                AppLocale.PT_BR -> "Fones de ouvido"
                AppLocale.ZH_HANS -> "耳机"
                AppLocale.ZH_HANT -> "耳機"
                AppLocale.KO -> "헤드폰"
                AppLocale.VI -> "Tai nghe"
                AppLocale.EN -> "Headphones"
            }
            ConnectedDeviceKind.SPEAKER -> when (appLocale(context)) {
                AppLocale.RU -> "Колонка"
                AppLocale.TR -> "Hoparlör"
                AppLocale.PT_BR -> "Caixa de som"
                AppLocale.ZH_HANS -> "音箱"
                AppLocale.ZH_HANT -> "音箱"
                AppLocale.KO -> "스피커"
                AppLocale.VI -> "Loa"
                AppLocale.EN -> "Speaker"
            }
            ConnectedDeviceKind.PHONE -> when (appLocale(context)) {
                AppLocale.RU -> "Телефон"
                AppLocale.TR -> "Telefon"
                AppLocale.PT_BR -> "Telefone"
                AppLocale.ZH_HANS -> "手机"
                AppLocale.ZH_HANT -> "手機"
                AppLocale.KO -> "휴대전화"
                AppLocale.VI -> "Điện thoại"
                AppLocale.EN -> "Phone"
            }
            ConnectedDeviceKind.GENERIC -> when (appLocale(context)) {
                AppLocale.RU -> "Устройство"
                AppLocale.TR -> "Cihaz"
                AppLocale.PT_BR -> "Dispositivo"
                AppLocale.ZH_HANS -> "设备"
                AppLocale.ZH_HANT -> "設備"
                AppLocale.KO -> "기기"
                AppLocale.VI -> "Thiết bị"
                AppLocale.EN -> "Device"
            }
        }
    }

    private fun scheduleChargingInfoAppearance(context: Context) {
        val appContext = context.applicationContext
        val generation = synchronized(stateLock) {
            if (chargingInfoDelayScheduled) {
                return
            }
            chargingInfoDelayScheduled = true
            chargingInfoDelayGeneration += 1
            chargingInfoDelayGeneration
        }
        mainHandler.postDelayed(
            {
                val shouldRun = synchronized(stateLock) {
                    chargingInfoDelayScheduled && chargingInfoDelayGeneration == generation
                }
                if (!shouldRun) {
                    return@postDelayed
                }
                synchronized(stateLock) {
                    chargingInfoDelayScheduled = false
                }
                refreshChargingInfo(
                    context = appContext,
                    prefs = ConverterPrefs(appContext),
                    batteryIntent = null,
                    delayAppearance = false
                )
            },
            CHARGING_INFO_APPEAR_DELAY_MS
        )
    }

    private fun scheduleChargingInfoTick(context: Context) {
        val appContext = context.applicationContext
        val generation = synchronized(stateLock) {
            if (chargingInfoTickScheduled) {
                return
            }
            chargingInfoTickScheduled = true
            chargingInfoTickGeneration += 1
            chargingInfoTickGeneration
        }
        mainHandler.postDelayed(
            {
                val shouldRun = synchronized(stateLock) {
                    chargingInfoTickScheduled && chargingInfoTickGeneration == generation
                }
                if (!shouldRun) {
                    return@postDelayed
                }
                synchronized(stateLock) {
                    chargingInfoTickScheduled = false
                }
                refreshChargingInfo(
                    context = appContext,
                    prefs = ConverterPrefs(appContext),
                    batteryIntent = null,
                    delayAppearance = false
                )
            },
            CHARGING_INFO_TICK_MS
        )
    }

    private fun stopChargingInfoTicker() {
        synchronized(stateLock) {
            chargingInfoTickScheduled = false
            chargingInfoTickGeneration += 1
        }
    }

    private fun isChargingInfoActive(context: Context): Boolean {
        synchronized(stateLock) {
            if (chargingInfoVisible) {
                return true
            }
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            return false
        }
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return false
        return runCatching {
            notificationManager.activeNotifications.any { sbn ->
                sbn.packageName == context.packageName && sbn.id == CHARGING_INFO_ID
            }
        }.getOrDefault(false)
    }

    private fun buildChargingInfoNotification(
        context: Context,
        snapshot: ChargingInfoSnapshot
    ): Notification {
        val title = snapshot.title
        val collapsedText = snapshot.collapsedText
        val expandedText = snapshot.expandedText
        // Round 105: the low-battery capsule uses Samsung
        // SystemUI's own caution glyph (stat_notify_battery_caution,
        // loaded at runtime) for its chip/Now Bar icon whenever it
        // can be produced, falling back to the redrawn vector.
        // Mirrors the devices capsule's Samsung-bitmap pattern
        // (round 77).
        // Round 112 (owner decision, 31/10): the low-battery
        // icon is a vector resource (snapshot.iconRes), exactly
        // like the charging icon — NOT the runtime-loaded
        // SystemUI bitmap. A bitmap's baked white pixels cannot
        // be re-tinted per surface, so on devices whose expanded
        // view draws a light badge (J7 port ROM) the white glyph
        // vanishes; a resource icon is auto-tinted and
        // auto-scaled by each device UI, which is why the
        // charging icon never broke on J7.
        // Round 113 (owner file, 31/10): snapshot.iconRes is now
        // Samsung's own hearing-aid low-battery vector
        // (ic_accessibility_hearing_aid_low_battery), decoded
        // from the owner's binary XML and group-scaled 1.232x
        // about the viewport centre, replacing the redrawn
        // ic_battery_alert the owner found not beautiful.
        // The SystemUiBatteryIcons loader stays in the tree
        // unused for now, in case the authentic webp glyph is
        // wanted back for stock devices later.
        val icon = IconCompat.createWithResource(context, snapshot.iconRes)
        // Condensed surfaces (standby/AOD chip, status-bar chip) lead
        // with the time until full instead of the percentage — that is
        // the glanceable value there (user feedback, round 46) — in a
        // compact "≈ HH:mm" form, because the full sentence is too
        // long and gets cut off on the chip (round 47). The
        // lock-screen pill and the shade keep the percentage as the
        // title with the full time sentence underneath. Low battery
        // (round 98) uses its short collapsed text on the chip too:
        // the old expanded-text chip showed the system's long body
        // and got cut off mid-sentence on the Now Bar pill.
        val capsuleChipText = when {
            snapshot.lowBattery -> collapsedText.ifBlank { title }
            else -> snapshot.remainingMinutes?.let { minutes ->
                chargingInfoChipRemainingText(context, minutes)
            } ?: collapsedText.ifBlank { title }
        }
        // Round 549: only a Watch capsule that is actually
        // active anchors charging; a stale in-memory anchor
        // after disconnect must not pin charging to an old
        // ranking time when it stands alone.
        val activeWatchWhenMs =
            activeWatchCapsuleRankingWhenMs(context)
        val activeFitWhenMs =
            activeFitCapsuleRankingWhenMs(context)
        val activeHeadphonesWhenMs =
            activeHeadphonesCapsuleRankingWhenMs(context)
        // Round 646: charging joins the neutral lock-pill
        // placement while locked (original post time
        // kept, never refreshed to now); its tiered
        // shade anchor and sortKey return on unlock.
        val rankingLocked = isKeyguardShowing(context)
        val chargingNowMs = System.currentTimeMillis()
        val chargingExistingWhenMs = run {
            val recorded = synchronized(stateLock) {
                chargingFirstPostedWhenMs
            }
            if (recorded > 0L) {
                recorded
            } else {
                val firstMs = activeNotificationWhenMs(
                    context, CHARGING_INFO_ID
                ).takeIf { it > 0L } ?: chargingNowMs
                synchronized(stateLock) {
                    if (chargingFirstPostedWhenMs == 0L) {
                        chargingFirstPostedWhenMs = firstMs
                    }
                    chargingFirstPostedWhenMs
                }
            }
        }
        val builder = NotificationCompat.Builder(
            context,
            MirrorNotificationChannel.CHARGING_INFO.id
        )
            .setSmallIcon(snapshot.iconRes)
            .setContentTitle(title)
            .setContentText(collapsedText)
            .setStyle(
                NotificationCompat.ProgressStyle()
                    .setProgress(snapshot.percent.coerceIn(0, 100))
            )
            .setProgress(100, snapshot.percent.coerceIn(0, 100), false)
            .setColor(snapshot.color)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setDefaults(0)
            .setWhen(
                nowBarRankingWhenMs(
                    locked = rankingLocked,
                    nowMs = chargingNowMs,
                    existingWhenMs = chargingExistingWhenMs,
                    shadeRankingWhenMs =
                    chargingInfoRankingWhenMs(
                    nowMs = chargingNowMs,
                    budsRankingWhenMs = maxOf(
                        lastBudsCapsuleRankingWhenMs,
                        activeBudsCapsuleRankingWhenMs(context)
                    ),
                    budsCapsuleActive =
                        activeBudsCapsuleIds(context).isNotEmpty(),
                    // Round 549/636: Buds/Headphones ->
                    // Watch/Fit -> Charging; charging anchors
                    // below every active device tier.
                    watchRankingWhenMs = maxOf(
                        lastWatchCapsuleRankingWhenMs,
                        activeWatchWhenMs
                    ),
                    watchCapsuleActive = activeWatchWhenMs > 0L,
                    fitRankingWhenMs = maxOf(
                        lastFitCapsuleRankingWhenMs,
                        activeFitWhenMs
                    ),
                    fitCapsuleActive = activeFitWhenMs > 0L,
                    headphonesRankingWhenMs = maxOf(
                        lastHeadphonesCapsuleRankingWhenMs,
                        activeHeadphonesWhenMs
                    ),
                    headphonesCapsuleActive =
                        activeHeadphonesWhenMs > 0L
                    )
                )
            )
            .setShowWhen(false)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setSortKey(
                nowBarSortKey(
                    NOWBAR_SORT_KEY_CHARGING, rankingLocked
                )
            )
            .setRequestPromotedOngoing(true)
            .setShortCriticalText(capsuleChipText)

        if (snapshot.lowBattery && !isPowerSaveMode(context)) {
            snapshot.lowBatteryPowerSavingAction?.let { action ->
                builder.addAction(buildLowBatteryPowerSavingAction(context, action))
                builder.addExtras(buildChargingInfoActionExtras())
            }
        }

        chargingInfoContentIntent(context)?.let(builder::setContentIntent)

        @Suppress("DEPRECATION")
        val bridgeSource = Notification().apply {
            color = snapshot.color
            extras = Bundle()
        }
        SamsungLiveUpdateReparser(context).applyNowBarBridge(
            builder = builder,
            source = bridgeSource,
            sourcePackageName = context.packageName,
            primaryText = title,
            secondaryText = expandedText,
            nowBarPrimaryText = title,
            nowBarSecondaryText = collapsedText,
            chipText = capsuleChipText,
            chipIcon = icon,
            nowBarIcon = icon,
            rightIcon = null,
            suppressSourceRemoteViews = true,
            suppressSourceNowBarRemoteView = true,
            hasProgress = false,
            progressValue = 0,
            progressMax = 0,
            showSecondaryInNowBar = collapsedText.isNotBlank(),
            disableNowBarRemoteView = true,
            reuseNotificationRemoteViews = false,
            // Not lockscreen-only: with STYLE_NOW_BAR_ONLY the capsule
            // never appeared on the standby (AOD) Now Bar. The default
            // style lets it show there like the other capsules
            // (owner request, round 45).
            lockscreenOnly = false
        )
        // Round 112: no post-build small-icon swap — the small
        // icon stays the vector resource (snapshot.iconRes),
        // same as the charging capsule.
        return SamsungOneUi7NowBarCompat.markEligible(builder.build())
    }

    private fun buildLowBatteryPowerSavingAction(
        context: Context,
        action: LowBatteryPowerSavingAction
    ): NotificationCompat.Action {
        return NotificationCompat.Action.Builder(
            transparentActionIcon,
            action.title,
            action.pendingIntent
        ).addExtras(
            Bundle().apply {
                putString(NOWBAR_EXTRA_ACTION_ID, CHARGING_INFO_POWER_SAVE_ACTION_ID)
            }
        ).build()
    }

    private fun buildChargingInfoActionExtras(): Bundle {
        return Bundle().apply {
            putInt(SAMSUNG_EXTRA_ACTION_TYPE, 1)
            putInt(SAMSUNG_EXTRA_ACTION_PRIMARY_SET, 0)
        }
    }

    private fun isPowerSaveMode(context: Context): Boolean {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            ?: return false
        return powerManager.isPowerSaveMode
    }

    private fun chargingInfoExpandedText(
        speedLabel: String,
        remainingText: String
    ): String {
        return if (remainingText.isBlank()) {
            speedLabel
        } else {
            "$speedLabel\n$remainingText"
        }
    }

    private fun chargingInfoRemainingText(context: Context, remainingMinutes: Int?): String {
        return when {
            remainingMinutes == null -> chargingInfoChargingText(context)
            remainingMinutes <= 0 -> chargingInfoFullText(context)
            else -> chargingInfoUntilFullText(context, remainingMinutes)
        }
    }

    private fun chargingInfoSpeedLabel(context: Context, speed: ChargingInfoSpeed): String {
        return when (speed) {
            ChargingInfoSpeed.CHARGING -> chargingInfoChargingText(context)
            ChargingInfoSpeed.FAST -> when (appLocale(context)) {
                AppLocale.RU -> "Быстрая зарядка"
                AppLocale.TR -> "Hızlı şarj"
                AppLocale.PT_BR -> "Carregamento rápido"
                AppLocale.ZH_HANS -> "快速充电"
                AppLocale.ZH_HANT -> "快速充電"
                AppLocale.KO -> "고속 충전"
                AppLocale.VI -> "Sạc nhanh"
                AppLocale.EN -> "Fast charging"
            }
            ChargingInfoSpeed.SUPER_FAST -> when (appLocale(context)) {
                AppLocale.RU -> "Очень быстрая зарядка"
                AppLocale.TR -> "Süper hızlı şarj"
                AppLocale.PT_BR -> "Carregamento super-rápido"
                AppLocale.ZH_HANS -> "超快速充电"
                AppLocale.ZH_HANT -> "超快速充電"
                AppLocale.KO -> "초고속 충전"
                AppLocale.VI -> "Sạc siêu nhanh"
                AppLocale.EN -> "Super fast charging"
            }
            ChargingInfoSpeed.SUPER_FAST_2 -> when (appLocale(context)) {
                AppLocale.RU -> "Очень быстрая зарядка 2.0"
                AppLocale.TR -> "Süper hızlı şarj 2.0"
                AppLocale.PT_BR -> "Carregamento super-rápido 2.0"
                AppLocale.ZH_HANS -> "超快速充电 2.0"
                AppLocale.ZH_HANT -> "超快速充電 2.0"
                AppLocale.KO -> "초고속 충전 2.0"
                AppLocale.VI -> "Sạc siêu nhanh 2.0"
                AppLocale.EN -> "Super fast charging 2.0"
            }
        }
    }

    private fun chargingInfoChargingText(context: Context): String {
        return when (appLocale(context)) {
            AppLocale.RU -> "Зарядка"
            AppLocale.TR -> "Şarj oluyor"
            AppLocale.PT_BR -> "Carregando"
            AppLocale.ZH_HANS -> "正在充电"
            AppLocale.ZH_HANT -> "正在充電"
            AppLocale.KO -> "충전 중"
            AppLocale.VI -> "Đang sạc"
            AppLocale.EN -> "Charging"
        }
    }

    private fun chargingInfoFullText(context: Context): String {
        // Full-meaning "fully charged" in every locale (round 50):
        // the old table clipped several languages to a bare "full"
        // (EN "Full", TR "Dolu", PT_BR "Completo"); VI and ZH were
        // already complete and stay unchanged.
        return when (appLocale(context)) {
            AppLocale.RU -> "Полностью заряжено"
            AppLocale.TR -> "Tamamen şarj oldu"
            AppLocale.PT_BR -> "Totalmente carregado"
            AppLocale.ZH_HANS -> "已充满"
            AppLocale.ZH_HANT -> "已充滿"
            AppLocale.KO -> "완전히 충전됨"
            AppLocale.VI -> "Đã sạc đầy"
            AppLocale.EN -> "Fully charged"
        }
    }

    private fun chargingInfoUntilFullText(context: Context, remainingMinutes: Int): String {
        // Durations of an hour or more read as hours + minutes in every
        // locale (owner request, round 43: 70 minutes should display as
        // 1 hour 10 minutes); sub-hour values keep each locale's
        // original minutes-only phrasing verbatim.
        val hours = remainingMinutes / 60
        val minutes = remainingMinutes % 60
        return when (appLocale(context)) {
            AppLocale.RU -> when {
                hours > 0 && minutes > 0 -> "$hours ч $minutes мин до полного заряда"
                hours > 0 -> "$hours ч до полного заряда"
                else -> "$minutes мин до полного заряда"
            }
            AppLocale.TR -> when {
                hours > 0 && minutes > 0 -> "Dolmaya $hours sa $minutes dk"
                hours > 0 -> "Dolmaya $hours sa"
                else -> "Dolmaya $minutes dk"
            }
            AppLocale.PT_BR -> when {
                hours > 0 && minutes > 0 -> "$hours h $minutes min até completar"
                hours > 0 -> "$hours h até completar"
                else -> "$minutes min até completar"
            }
            AppLocale.ZH_HANS -> when {
                hours > 0 && minutes > 0 -> "距离充满还有 $hours 小时 $minutes 分钟"
                hours > 0 -> "距离充满还有 $hours 小时"
                else -> "距离充满还有 $minutes 分钟"
            }
            AppLocale.ZH_HANT -> when {
                hours > 0 && minutes > 0 -> "距離充滿還有 $hours 小時 $minutes 分鐘"
                hours > 0 -> "距離充滿還有 $hours 小時"
                else -> "距離充滿還有 $minutes 分鐘"
            }
            AppLocale.KO -> when {
                hours > 0 && minutes > 0 -> "완충까지 ${hours}시간 ${minutes}분"
                hours > 0 -> "완충까지 ${hours}시간"
                else -> "완충까지 ${minutes}분"
            }
            // Round 98: owner request — drop the leading "Còn"
            // from the Vietnamese until-full sentence (the other
            // locales never had a leading word here).
            AppLocale.VI -> when {
                hours > 0 && minutes > 0 -> "$hours tiếng $minutes phút nữa sẽ đầy"
                hours > 0 -> "$hours tiếng nữa sẽ đầy"
                else -> "$minutes phút nữa sẽ đầy"
            }
            AppLocale.EN -> when {
                hours > 0 && minutes > 0 -> "$hours h $minutes min until full"
                hours > 0 -> "$hours h until full"
                else -> "$minutes min until full"
            }
        }
    }

    // Compact chip form of the remaining time (rounds 47/51): the
    // full sentence is too long for the standby chip and gets cut
    // off. Round 47's "≈ HH:mm" was dropped because it is visually
    // identical to a clock time — sitting next to the standby clock,
    // "≈ 03:37" reads as "full at 3:37" instead of a 3h37 duration.
    // The chip now uses each locale's compact unit form ("≈ 3h 37p",
    // "≈ 45m"), which cannot be mistaken for a time of day. A zero
    // estimate reads as a status ("almost full", localized below).
    private fun chargingInfoChipRemainingText(
        context: Context,
        remainingMinutes: Int
    ): String {
        if (remainingMinutes <= 0) {
            return chargingInfoAlmostFullText(context)
        }
        val hours = remainingMinutes / 60
        val minutes = remainingMinutes % 60
        return when (appLocale(context)) {
            AppLocale.RU -> when {
                hours > 0 && minutes > 0 -> "≈ ${hours}ч ${minutes}мин"
                hours > 0 -> "≈ ${hours}ч"
                else -> "≈ ${minutes}мин"
            }
            AppLocale.TR -> when {
                hours > 0 && minutes > 0 -> "≈ $hours sa $minutes dk"
                hours > 0 -> "≈ $hours sa"
                else -> "≈ $minutes dk"
            }
            AppLocale.PT_BR -> when {
                hours > 0 && minutes > 0 -> "≈ ${hours}h ${minutes}min"
                hours > 0 -> "≈ ${hours}h"
                else -> "≈ ${minutes}min"
            }
            AppLocale.ZH_HANS -> when {
                hours > 0 && minutes > 0 -> "≈ $hours 小时 $minutes 分钟"
                hours > 0 -> "≈ $hours 小时"
                else -> "≈ $minutes 分钟"
            }
            AppLocale.ZH_HANT -> when {
                hours > 0 && minutes > 0 -> "≈ $hours 小時 $minutes 分鐘"
                hours > 0 -> "≈ $hours 小時"
                else -> "≈ $minutes 分鐘"
            }
            AppLocale.KO -> when {
                hours > 0 && minutes > 0 -> "≈ ${hours}시간 ${minutes}분"
                hours > 0 -> "≈ ${hours}시간"
                else -> "≈ ${minutes}분"
            }
            AppLocale.VI -> when {
                hours > 0 && minutes > 0 -> "≈ ${hours}h ${minutes}p"
                hours > 0 -> "≈ ${hours}h"
                else -> "≈ ${minutes}p"
            }
            AppLocale.EN -> when {
                hours > 0 && minutes > 0 -> "≈ ${hours}h ${minutes}m"
                hours > 0 -> "≈ ${hours}h"
                else -> "≈ ${minutes}m"
            }
        }
    }

    private fun chargingInfoAlmostFullText(context: Context): String {
        return when (appLocale(context)) {
            AppLocale.RU -> "Почти заряжено"
            AppLocale.TR -> "Dolmak üzere"
            AppLocale.PT_BR -> "Quase cheio"
            AppLocale.ZH_HANS -> "即将充满"
            AppLocale.ZH_HANT -> "即將充滿"
            AppLocale.KO -> "거의 완충"
            AppLocale.VI -> "Sắp đầy"
            AppLocale.EN -> "Almost full"
        }
    }

    private fun resolveChargingInfoSnapshot(
        context: Context,
        batteryIntent: Intent?
    ): ChargingInfoSnapshot? {
        batteryIntent ?: return null
        val level = batteryIntent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = batteryIntent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            .takeIf { it > 0 }
            ?: 100
        if (level < 0) {
            return null
        }
        val percent = ((level * 100f) / scale).roundToInt().coerceIn(0, 100)
        val status = batteryIntent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val plugged = batteryIntent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val isCharging =
            status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL ||
                plugged != 0
        if (isCharging) {
            clearLowBatteryRetainedState()
            synchronized(stateLock) {
                dischargePercentSamples.clear()
            }
            return chargingInfoSnapshot(
                context = context,
                batteryIntent = batteryIntent,
                percent = percent
            )
        }

        // Discharging: record the sample before the threshold
        // check, so by the time the battery falls to the threshold
        // there is already a drain history to estimate from. The
        // receiver fires on every battery broadcast, i.e. on every
        // percent change, so each refresh recomputes the remaining
        // time from the current percent (round 98).
        recordDischargePercentSample(percent)
        if (percent > LOW_BATTERY_THRESHOLD_PERCENT) {
            clearLowBatteryRetainedState()
            return null
        }
        return lowBatterySnapshot(context, percent)
    }

    private fun chargingInfoSnapshot(
        context: Context,
        batteryIntent: Intent,
        percent: Int
    ): ChargingInfoSnapshot {
        val remainingMinutes = remainingChargingMinutes(context, batteryIntent, percent)
        val remainingText = chargingInfoRemainingText(
            context = context,
            remainingMinutes = remainingMinutes
        )
        val speed = resolveChargingInfoSpeed(batteryIntent)
        val speedLabel = chargingInfoSpeedLabel(context, speed)
        return ChargingInfoSnapshot(
            percent = percent,
            title = "$percent%",
            collapsedText = remainingText,
            expandedText = chargingInfoExpandedText(speedLabel, remainingText),
            iconRes = speed.iconRes,
            color = speed.color,
            lowBattery = false,
            remainingMinutes = remainingMinutes?.takeIf { percent < 100 }
        )
    }

    // Round 98: the low-battery capsule is LiveBridge's own now.
    // Collapsed content is exactly the remaining time ("Còn x giờ
    // y phút") — never the system notification's long body — and
    // the estimate is recomputed from the current percent on every
    // refresh, so it moves on every percent drop instead of sitting
    // frozen on the system notification's last text.
    private fun lowBatterySnapshot(
        context: Context,
        percent: Int
    ): ChargingInfoSnapshot {
        val remainingMinutes = remainingDischargeMinutes(percent)
        val remainingText = remainingMinutes?.let { lowBatteryRemainingText(context, it) }
        return ChargingInfoSnapshot(
            percent = percent,
            title = lowBatteryFallbackTitle(context, percent),
            collapsedText = remainingText.orEmpty(),
            expandedText = remainingText.orEmpty(),
            // Round 99: its own low-battery icon instead of the
            // charging bolt, so the two capsules no longer share
            // an icon on the shade and the Now Bar pill.
            // Round 101: battery-with-exclamation glyph.
            iconRes = R.drawable.ic_accessibility_hearing_aid_low_battery,
            color = CHARGING_INFO_LOW_BATTERY_COLOR,
            lowBattery = true,
            lowBatteryPowerSavingAction = synchronized(stateLock) {
                retainedLowBatteryPowerSavingAction
            },
            remainingMinutes = remainingMinutes
        )
    }

    private fun clearLowBatteryRetainedState() {
        synchronized(stateLock) {
            retainedLowBatteryPowerSavingAction = null
            lastSystemLowBatteryRemainingMinutes = null
            lastSystemLowBatteryPercent = -1
            lastLowBatteryRemainingMinutes = null
        }
    }

    // Called by the listener BEFORE the system low-battery record
    // is snoozed away: harvest the two things worth keeping — its
    // power-saving action (the capsule's button) and its own
    // remaining-time estimate (the fallback until LiveBridge's
    // discharge rate is learned). After the snooze the record is
    // gone from the active list, so this is the only chance.
    fun rememberLowBatterySystemNotification(sbn: StatusBarNotification) {
        val notification = sbn.notification
        val action = lowBatteryPowerSavingAction(notification)
        val body = lowBatteryBodyText(notification)
        val systemMinutes = body?.let(::parseSystemRemainingMinutes)
        val systemPercent = notification.extras
            .getCharSequence(Notification.EXTRA_TITLE)
            ?.let { SYSTEM_TITLE_PERCENT_PATTERN.find(it)?.groupValues?.getOrNull(1)?.toIntOrNull() }
        synchronized(stateLock) {
            if (action != null) {
                retainedLowBatteryPowerSavingAction = action
            }
            if (systemMinutes != null) {
                lastSystemLowBatteryRemainingMinutes = systemMinutes
                if (systemPercent != null) {
                    lastSystemLowBatteryPercent = systemPercent
                }
            }
        }
    }

    private val SYSTEM_TITLE_PERCENT_PATTERN = Regex("(\\d{1,3})\\s*%")

    // Discharge remaining-time chain (round 98): LiveBridge's own
    // learned drain rate first (it moves on every percent), the
    // system estimate scaled to the current percent second, and
    // the last computed value as the final fallback so the capsule
    // never goes blank mid-session.
    private fun remainingDischargeMinutes(percent: Int): Int? {
        val estimate = dischargeRateEstimateMinutes(percent)
            ?: scaledSystemRemainingMinutes(percent)
            ?: synchronized(stateLock) { lastLowBatteryRemainingMinutes }
        if (estimate != null) {
            synchronized(stateLock) {
                lastLowBatteryRemainingMinutes = estimate
            }
        }
        return estimate
    }

    private fun scaledSystemRemainingMinutes(percent: Int): Int? {
        val systemMinutes: Int?
        val systemPercent: Int
        synchronized(stateLock) {
            systemMinutes = lastSystemLowBatteryRemainingMinutes
            systemPercent = lastSystemLowBatteryPercent
        }
        if (systemMinutes == null) {
            return null
        }
        if (systemPercent <= 0 || systemPercent == percent) {
            return systemMinutes
        }
        return ((systemMinutes * percent) / systemPercent).coerceAtLeast(0)
    }

    private fun recordDischargePercentSample(percent: Int) {
        val nowMs = SystemClock.elapsedRealtime()
        synchronized(stateLock) {
            if (
                dischargePercentSamples.isNotEmpty() &&
                percent > dischargePercentSamples.last().second
            ) {
                // Percent went up: plugged in or a new session.
                dischargePercentSamples.clear()
            }
            if (dischargePercentSamples.lastOrNull()?.second != percent) {
                dischargePercentSamples.addLast(nowMs to percent)
            }
            while (dischargePercentSamples.size > 40) {
                dischargePercentSamples.removeFirst()
            }
        }
    }

    private fun dischargeRateEstimateMinutes(percent: Int): Int? {
        if (percent < 1) {
            return null
        }
        val nowMs = SystemClock.elapsedRealtime()
        val ratePerMinute = synchronized(stateLock) {
            while (
                dischargePercentSamples.isNotEmpty() &&
                nowMs - dischargePercentSamples.first().first > DISCHARGE_SAMPLE_WINDOW_MS
            ) {
                dischargePercentSamples.removeFirst()
            }
            val first = dischargePercentSamples.firstOrNull()
            val last = dischargePercentSamples.lastOrNull()
            var rate: Double? = null
            if (first != null && last != null) {
                val droppedPercent = first.second - last.second
                val spanMs = last.first - first.first
                if (droppedPercent >= 1 && spanMs >= DISCHARGE_RATE_MIN_SPAN_MS) {
                    rate = droppedPercent.toDouble() * 60_000.0 / spanMs
                    lastDischargeRatePercentPerMinute = rate
                    lastDischargeRateAtMs = nowMs
                }
            }
            rate ?: lastDischargeRatePercentPerMinute?.takeIf {
                nowMs - lastDischargeRateAtMs <= DISCHARGE_RATE_MEMORY_MS
            }
        } ?: return null
        val minutes = (percent / ratePerMinute).roundToInt()
        return minutes.takeIf { it in 0..(24 * 60) }
    }

    private fun lowBatteryRemainingText(context: Context, minutes: Int): String {
        return when (appLocale(context)) {
            AppLocale.VI -> if (minutes >= 60) {
                "Còn ${minutes / 60} giờ ${minutes % 60} phút"
            } else {
                "Còn $minutes phút"
            }
            else -> if (minutes >= 60) {
                "${minutes / 60} hr ${minutes % 60} min left"
            } else {
                "$minutes min left"
            }
        }
    }

    // The system's own estimate lives in its body text ("Còn 1 giờ
    // 22 phút..." / "1 hr 22 min remaining..."). Only the FIRST
    // estimate is taken: the body also carries the larger
    // power-saving figure ("tăng thành 1 giờ 40 phút"), which must
    // not be mistaken for the current remaining time.
    private fun parseSystemRemainingMinutes(body: String): Int? {
        SYSTEM_REMAINING_HOURS_MINUTES_PATTERNS.firstNotNullOfOrNull { pattern ->
            pattern.find(body)?.let { match ->
                val hours = match.groupValues.getOrNull(1)?.toIntOrNull()
                val mins = match.groupValues.getOrNull(2)?.toIntOrNull()
                if (hours != null && mins != null) {
                    hours * 60 + mins
                } else {
                    null
                }
            }
        }?.let { return it }
        return SYSTEM_REMAINING_MINUTES_ONLY_PATTERNS.firstNotNullOfOrNull { pattern ->
            pattern.find(body)?.groupValues?.getOrNull(1)?.toIntOrNull()
        }
    }

    private val SYSTEM_REMAINING_HOURS_MINUTES_PATTERNS = listOf(
        Regex("""Còn\s+(\d+)\s*giờ\s+(\d+)\s*phút"""),
        Regex("""(\d+)\s*h(?:r|our)?s?\s+(\d+)\s*min""", RegexOption.IGNORE_CASE)
    )

    private val SYSTEM_REMAINING_MINUTES_ONLY_PATTERNS = listOf(
        Regex("""Còn\s+(\d+)\s*phút"""),
        Regex("""(\d+)\s*min\b""", RegexOption.IGNORE_CASE)
    )

    // Identity of the system's own charging notification (One UI:
    // SystemUI, tag "charging_state", channel CHR) — verified against
    // a device dumpsys capture, 2026-10-23. The tag is stable across
    // languages, unlike its localized title text.
    fun isSystemChargingNotification(sbn: StatusBarNotification): Boolean {
        return sbn.packageName == SYSTEMUI_PACKAGE && sbn.tag == CHARGING_STATE_TAG
    }

    // Identity of the system's own low-battery notification
    // (round 98): same tag/channel identification the capsule
    // previously used to find the record to mirror — now used to
    // find the record to snooze, so only the capsule remains. The
    // tag/channel match is what fires on the owner's Flip5; the
    // title fallback covers builds where they differ, including
    // the Vietnamese titles ("Nguồn pin", "Pin yếu").
    fun isSystemLowBatteryNotification(sbn: StatusBarNotification): Boolean {
        if (sbn.packageName != SYSTEMUI_PACKAGE) {
            return false
        }
        if (sbn.tag == LOW_BATTERY_TAG) {
            return true
        }
        if (sbn.notification.channelId?.equals(LOW_BATTERY_CHANNEL_ID, ignoreCase = true) == true) {
            return true
        }
        val title = NotificationTextNormalizer.normalize(
            sbn.notification.extras.getCharSequence(Notification.EXTRA_TITLE)
                ?: sbn.notification.extras.getCharSequence(Notification.EXTRA_TITLE_BIG)
        ) ?: return false
        return title.contains("battery power", ignoreCase = true) ||
            title.contains("low battery", ignoreCase = true) ||
            title.contains("nguồn pin", ignoreCase = true) ||
            title.contains("pin yếu", ignoreCase = true)
    }

    private fun lowBatteryPowerSavingAction(
        notification: Notification
    ): LowBatteryPowerSavingAction? {
        val actions = notification.actions?.filter { action ->
            action.actionIntent != null &&
                !NotificationTextNormalizer.normalize(action.title).isNullOrBlank()
        }.orEmpty()
        if (actions.isEmpty()) {
            return null
        }
        val action = actions.firstOrNull { action ->
            val title = NotificationTextNormalizer.normalize(action.title)
                ?.lowercase(Locale.ROOT)
                .orEmpty()
            title.contains("power") ||
                title.contains("saving") ||
                title.contains("энерг") ||
                title.contains("эконом") ||
                title.contains("省电") ||
                title.contains("省電") ||
                title.contains("절전")
        } ?: actions.first()
        val title = NotificationTextNormalizer.normalize(action.title) ?: return null
        val pendingIntent = action.actionIntent ?: return null
        return LowBatteryPowerSavingAction(
            title = title,
            pendingIntent = pendingIntent
        )
    }

    private fun lowBatteryBodyText(notification: Notification): String? {
        val extras = notification.extras
        val directText = listOf(
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT),
            extras.getCharSequence(Notification.EXTRA_TEXT),
            extras.getCharSequence(Notification.EXTRA_SUB_TEXT),
            extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)
        ).firstNotNullOfOrNull(NotificationTextNormalizer::normalize)
        if (directText != null) {
            return directText
        }
        return extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.mapNotNull(NotificationTextNormalizer::normalize)
            ?.joinToString(" ")
            ?.takeIf { it.isNotBlank() }
    }

    private fun lowBatteryFallbackTitle(context: Context, percent: Int): String {
        // Only Vietnamese is localized here for now (the fork's added
        // locale); every other locale keeps the previous text.
        return when (appLocale(context)) {
            AppLocale.VI -> "Pin yếu $percent%"
            else -> "Battery power $percent%"
        }
    }

    private fun stickyBatteryIntent(context: Context): Intent? {
        return runCatching {
            @Suppress("DEPRECATION")
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
    }

    private fun remainingChargingMinutes(
        context: Context,
        batteryIntent: Intent,
        percent: Int
    ): Int? {
        if (percent >= 100) {
            return 0
        }
        recordChargingPercentSample(percent)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val batteryManager = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            val millis = runCatching {
                batteryManager?.computeChargeTimeRemaining() ?: -1L
            }.getOrDefault(-1L)
            if (millis > 0L) {
                // Round to the nearest minute like the system does;
                // the old ceiling read +1 almost all the time (round 44).
                return ((millis + 30_000L) / 60_000L).toInt().coerceAtLeast(1)
            }
        }

        batteryLongExtra(batteryIntent, "remain")?.let { seconds ->
            if (seconds >= 0L) {
                return ((seconds + 30L) / 60L).toInt().coerceAtLeast(1)
            }
        }
        batteryLongExtra(batteryIntent, "remaining_charging_time")?.let { seconds ->
            if (seconds >= 0L) {
                return ((seconds + 30L) / 60L).toInt().coerceAtLeast(1)
            }
        }
        batteryLongExtra(batteryIntent, "charge_time_remaining")?.let { seconds ->
            if (seconds >= 0L) {
                return ((seconds + 30L) / 60L).toInt().coerceAtLeast(1)
            }
        }
        batteryLongExtra(batteryIntent, "charge_time_remaining_ms")?.let { millis ->
            if (millis >= 0L) {
                return ((millis + 30_000L) / 60_000L).toInt().coerceAtLeast(1)
            }
        }
        batteryPropertyEstimateMinutes(context, percent)?.let { estimate ->
            return estimate
        }
        percentRateEstimateMinutes(percent)?.let { estimate ->
            return estimate
        }
        return null
    }

    private fun recordChargingPercentSample(percent: Int) {
        val nowMs = SystemClock.elapsedRealtime()
        synchronized(stateLock) {
            if (chargingPercentSamples.lastOrNull()?.second != percent) {
                chargingPercentSamples.addLast(nowMs to percent)
            }
            while (chargingPercentSamples.size > 40) {
                chargingPercentSamples.removeFirst()
            }
        }
    }

    // Final fallback (round 60): devices whose battery stack
    // exposes no charge counter at all (the owner's J7 Prime has
    // no /sys/class/power_supply/battery/charge_counter, so the
    // round 59 property estimate can never fire there) still
    // always report their percentage. Estimate from the observed
    // percent-per-minute rate; the learned rate is remembered for
    // 30 minutes so a quick unplug/replug — the owner's exact
    // complaint — gets an instant estimate from the rate observed
    // before unplugging instead of waiting out the system's
    // calibration again.
    private fun percentRateEstimateMinutes(percent: Int): Int? {
        if (percent !in 1..99) {
            return null
        }
        val nowMs = SystemClock.elapsedRealtime()
        val ratePerMinute = synchronized(stateLock) {
            while (
                chargingPercentSamples.isNotEmpty() &&
                nowMs - chargingPercentSamples.first().first > PERCENT_SAMPLE_WINDOW_MS
            ) {
                chargingPercentSamples.removeFirst()
            }
            val first = chargingPercentSamples.firstOrNull()
            val last = chargingPercentSamples.lastOrNull()
            var rate: Double? = null
            if (first != null && last != null) {
                val gainedPercent = last.second - first.second
                val spanMs = last.first - first.first
                if (gainedPercent >= 1 && spanMs >= PERCENT_RATE_MIN_SPAN_MS) {
                    rate = gainedPercent.toDouble() * 60_000.0 / spanMs
                    lastChargingRatePercentPerMinute = rate
                    lastChargingRateAtMs = nowMs
                }
            }
            rate ?: lastChargingRatePercentPerMinute?.takeIf {
                nowMs - lastChargingRateAtMs <= CHARGING_RATE_MEMORY_MS
            }
        } ?: return null
        val minutes = ((100 - percent) / ratePerMinute).roundToInt()
        return minutes.takeIf { it in 1..(24 * 60) }
    }

    // Last-resort estimate (round 59): some devices — the owner's
    // J7 Prime port ROM among them — take minutes after a replug
    // before computeChargeTimeRemaining() and the Samsung extras
    // produce a value again, leaving the capsule on the bare
    // "charging" text. The battery's charge counter and current
    // flow are available immediately, so estimate from them while
    // the system has no number; the system's own estimate keeps
    // priority because it is tried first in the chain above. The
    // counter-delta rate (needs ~20s of samples) is preferred for
    // stability; the instantaneous current is the instant fallback.
    private fun batteryPropertyEstimateMinutes(
        context: Context,
        percent: Int
    ): Int? {
        if (percent !in 1..99) {
            return null
        }
        val batteryManager =
            context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
                ?: return null
        val chargeCounterMicroAh = runCatching {
            batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        }.getOrDefault(Int.MIN_VALUE)
        if (chargeCounterMicroAh <= 0) {
            return null
        }
        val nowMs = SystemClock.elapsedRealtime()
        val counterRatePerMinute = synchronized(stateLock) {
            while (
                chargingRateSamples.isNotEmpty() &&
                nowMs - chargingRateSamples.first().first > CHARGING_RATE_SAMPLE_WINDOW_MS
            ) {
                chargingRateSamples.removeFirst()
            }
            if (
                chargingRateSamples.isNotEmpty() &&
                chargeCounterMicroAh < chargingRateSamples.last().second
            ) {
                // Counter went backwards: unplugged or a new session.
                chargingRateSamples.clear()
            }
            if (chargingRateSamples.lastOrNull()?.second != chargeCounterMicroAh) {
                chargingRateSamples.addLast(nowMs to chargeCounterMicroAh)
            }
            val first = chargingRateSamples.firstOrNull()
            val last = chargingRateSamples.lastOrNull()
            if (first != null && last != null) {
                val spanMs = last.first - first.first
                val gainedMicroAh = last.second - first.second
                if (spanMs >= CHARGING_RATE_MIN_SPAN_MS && gainedMicroAh > 0) {
                    gainedMicroAh.toDouble() * 60_000.0 / spanMs
                } else {
                    null
                }
            } else {
                null
            }
        }
        val microAhPerMinute = counterRatePerMinute ?: run {
            val currentMicroAmps = runCatching {
                batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
            }.getOrDefault(0)
            val magnitude = kotlin.math.abs(currentMicroAmps)
            if (magnitude in 50_000..12_000_000) {
                magnitude.toDouble() / 60.0
            } else {
                return null
            }
        }
        val remainingMicroAh =
            chargeCounterMicroAh.toDouble() * (100 - percent) / percent
        val minutes = (remainingMicroAh / microAhPerMinute).roundToInt()
        return minutes.takeIf { it in 1..(24 * 60) }
    }

    private fun resolveChargingInfoSpeed(batteryIntent: Intent): ChargingInfoSpeed {
        chargingPowerWatts(batteryIntent)?.let { watts ->
            return when {
                watts <= 10f -> ChargingInfoSpeed.CHARGING
                watts >= 40f -> ChargingInfoSpeed.SUPER_FAST_2
                watts >= 22f -> ChargingInfoSpeed.SUPER_FAST
                else -> ChargingInfoSpeed.FAST
            }
        }

        val chargerType = batteryIntExtra(batteryIntent, "charger_type")
        if (chargerType != null && chargerType >= 4) {
            return ChargingInfoSpeed.SUPER_FAST_2
        }
        if (
            batteryBooleanExtra(batteryIntent, "hvc") == true ||
            (chargerType != null && chargerType >= 3)
        ) {
            return ChargingInfoSpeed.SUPER_FAST
        }
        return ChargingInfoSpeed.FAST
    }

    private fun chargingPowerWatts(batteryIntent: Intent): Float? {
        val currentUa = batteryIntent.getIntExtra(
            BATTERY_EXTRA_MAX_CHARGING_CURRENT,
            -1
        ).takeIf { it > 0 } ?: return null
        val maxVoltageUv = batteryIntent.getIntExtra(
            BATTERY_EXTRA_MAX_CHARGING_VOLTAGE,
            -1
        ).takeIf { it > 0 }
        val currentVoltageMv = batteryIntent.getIntExtra(
            BatteryManager.EXTRA_VOLTAGE,
            -1
        ).takeIf { it > 0 }
        val voltageUv = maxVoltageUv ?: currentVoltageMv?.let { it * 1000 }
        if (voltageUv == null || voltageUv <= 0) {
            return null
        }
        return (currentUa.toDouble() * voltageUv.toDouble() / 1_000_000_000_000.0)
            .toFloat()
            .takeIf { it > 0f }
    }

    private fun batteryIntExtra(intent: Intent, key: String): Int? {
        return when (val value = intent.extras?.get(key)) {
            is Int -> value
            is Long -> value.toInt()
            is Float -> value.toInt()
            is Double -> value.toInt()
            is Number -> value.toInt()
            is String -> value.trim().toIntOrNull()
            else -> null
        }
    }

    private fun batteryLongExtra(intent: Intent, key: String): Long? {
        return when (val value = intent.extras?.get(key)) {
            is Long -> value
            is Int -> value.toLong()
            is Float -> value.toLong()
            is Double -> value.toLong()
            is Number -> value.toLong()
            is String -> value.trim().toLongOrNull()
            else -> null
        }
    }

    private fun batteryBooleanExtra(intent: Intent, key: String): Boolean? {
        return when (val value = intent.extras?.get(key)) {
            is Boolean -> value
            is Number -> value.toInt() != 0
            is String -> when (value.trim().lowercase(Locale.ROOT)) {
                "true", "1", "yes", "on" -> true
                "false", "0", "no", "off" -> false
                else -> null
            }
            else -> null
        }
    }

    fun maybeMirror(context: Context, prefs: ConverterPrefs, sbn: StatusBarNotification): MirrorResult {
        ensureChannel(context)

        val manager = NotificationManagerCompat.from(context)
        if (!prefs.getConverterEnabled()) {
            val staleAggregateIds = synchronized(stateLock) {
                clearAggregateTrackingForSbnKeyLocked(sbn.key)
            }
            staleAggregateIds.forEach { cancelMirroredNotification(manager, it) }
            cancelMirroredNotification(manager, mirrorIdForKey(sbn.key))
            return notMirroredResult()
        }
        // Round 593: screenshot Now Bar defaults OFF (fresh and
        // upgrade). Gate before package bypass/smart detection so
        // the explicit opt-out wins, cancel any mirror posted
        // before the toggle/update, and leave the original
        // screenshot notification itself alone.
        if (!prefs.getScreenshotNowBarEnabled() &&
            isScreenshotNotification(sbn)
        ) {
            cancelMirrorsForIgnoredSource(manager, sbn)
            return notMirroredResult()
        }
        // An explicit channel exclusion takes precedence over package bypass and smart detection.
        if (!prefs.isSourceChannelAllowed(sbn.packageName, sbn.notification.channelId)) {
            cancelMirrorsForIgnoredSource(manager, sbn)
            return notMirroredResult()
        }
        val sourceText = sourceTextForFiltering(sbn.notification)
        if (!prefs.isNotificationTextAllowed(sbn.packageName, sourceText)) {
            cancelMirrorsForIgnoredSource(manager, sbn)
            return notMirroredResult()
        }
        synchronized(stateLock) {
            val revivedKeys = sourceContentRevisions.observe(sbn.key, sourceText)
            if (revivedKeys.isNotEmpty()) {
                userDismissedMirrorKeys.removeAll(revivedKeys)
                sbnToAggregateKey[sbn.key]?.let(userDismissedMirrorKeys::remove)
                sbnToOtpAggregateKey[sbn.key]?.let(userDismissedMirrorKeys::remove)
            }
        }
        if (prefs.getSyncDndEnabled() && isDoNotDisturbActive(context)) {
            val staleAggregateIds = synchronized(stateLock) {
                clearAggregateTrackingForSbnKeyLocked(sbn.key)
            }
            staleAggregateIds.forEach { cancelMirroredNotification(manager, it) }
            cancelMirroredNotification(manager, mirrorIdForKey(sbn.key))
            return notMirroredResult()
        }

        return try {
            // Zalo VIP Bypass: Allow Zalo notifications to bypass core filters entirely.
            // Zalo uses silent background syncs, low-priority channels, and rapid group
            // summary updates that would otherwise be filtered out before reaching mirror logic.
            val isZaloPackage = sbn.packageName.lowercase(Locale.ROOT).contains("zalo")
            val parserDictionary = LiveParserDictionaryLoader.get(context, prefs)
            // Fork exemption (2026-10-21): VPN and external-device STATUS
            // notifications are ongoing by nature, and the core filters
            // reject every ongoing notification — so those two smart
            // features could never convert anything at all (a connected
            // VPN or watch never produced a Now Bar capsule). A
            // notification that qualifies as a candidate for one of
            // these two enabled features may pass the two ongoing
            // checks; every other core check still applies, and the
            // ongoingExemption guard further below keeps such a
            // notification out of the generic mirror when detection
            // finds no smart match, so the exemption cannot leak.
            val ongoingSmartCandidate = !isZaloPackage &&
                isOngoingSmartStatusCandidate(prefs, sbn, parserDictionary)

            if (!isZaloPackage &&
                !passesCoreFilters(context.packageName, sbn, ongoingSmartCandidate)
            ) {
                val staleAggregateIds = synchronized(stateLock) {
                    clearAggregateTrackingForSbnKeyLocked(sbn.key)
                }
                staleAggregateIds.forEach { cancelMirroredNotification(manager, it) }
                cancelMirroredNotification(manager, mirrorIdForKey(sbn.key))
                return notMirroredResult()
            }
            if (isNativeInCallNotification(sbn)) {
                cancelMirrorsForIgnoredSource(manager, sbn)
                return notMirroredResult()
            }
            if (isPrivacyRedactedNotification(sbn.notification, parserDictionary)) {
                return notMirroredResult()
            }
            val appPresentationOverride = AppPresentationOverridesLoader
                .get(prefs)
                .resolve(sbn.packageName.lowercase(Locale.ROOT))
            val source = sbn.notification

            val sourceHasEffectiveProgress = hasEffectiveProgress(sbn.packageName, source)
            val samsungBridge = SamsungBridgePreprocessor.build(
                context = context,
                prefs = prefs,
                sbn = sbn,
                sourceHasNativeProgress = sourceHasEffectiveProgress
            )
            val mediaPlaybackSmartEnabled = prefs.getSmartMediaPlaybackEnabled()
            val bypassesRules = prefs.shouldBypassAllRulesForPackage(sbn.packageName)
            val callMirrorSnapshot = if (prefs.getSmartCallsEnabled()) {
                detectActiveCallMirrorSnapshot(
                    sbn = sbn,
                    samsungReparse = samsungBridge.reparsePayload
                )
            } else {
                null
            }
            if (callMirrorSnapshot != null) {
                val nativeInCallMirror = isNativeInCallNotification(sbn)
                val callSamsungBridge = if (nativeInCallMirror) {
                    SamsungBridgeContext(
                        enabled = samsungBridge.enabled,
                        reparsePayload = null,
                        hasNativeOrSamsungProgress = false,
                        hasCustomRemoteCard = false
                    )
                } else {
                    samsungBridge
                }
                // Zalo VIP Bypass: Skip base filters for Zalo to prevent early-return on
                // silent notifications or low-importance channels
                if (!bypassesRules &&
                    !isZaloPackage &&
                    !passesBaseFilters(prefs, sbn, parserDictionary, mediaPlaybackSmartEnabled)
                ) {
                    val staleAggregateIds = synchronized(stateLock) {
                        clearAggregateTrackingForSbnKeyLocked(sbn.key)
                    }
                    staleAggregateIds.forEach { cancelMirroredNotification(manager, it) }
                    cancelMirroredNotification(manager, mirrorIdForKey(sbn.key))
                    return notMirroredResult()
                }
                val staleAggregateIds = synchronized(stateLock) {
                    clearAggregateTrackingForSbnKeyLocked(sbn.key)
                }
                staleAggregateIds.forEach { cancelMirroredNotification(manager, it) }
                val callStartedAtWallClockMs = upsertCallMirrorState(
                    context = context,
                    sbn = sbn,
                    appPresentationOverride = appPresentationOverride,
                    samsungBridge = callSamsungBridge,
                    snapshot = callMirrorSnapshot
                )
                val notification = buildMirroredNotification(
                    context = context,
                    sbn = sbn,
                    appPresentationOverride = appPresentationOverride,
                    mirrorChannel = MirrorNotificationChannel.CALLS,
                    progressOverride = null,
                    otpOverride = null,
                    smartShortTextOverride = null,
                    requestPromoted = true,
                    samsungBridge = callSamsungBridge,
                    allowNavigationIconHeuristics = false,
                    callMirrorActive = true,
                    callChronometerStartWallClockMs = callStartedAtWallClockMs
                )
                notifyWithPromotionFallback(
                    context = context,
                    manager = manager,
                    notificationId = mirrorIdForKey(sbn.key),
                    mirrorKey = sbn.key,
                    promotedNotification = notification,
                    sbn = sbn,
                    appPresentationOverride = appPresentationOverride,
                    mirrorChannel = MirrorNotificationChannel.CALLS,
                    progressOverride = null,
                    otpOverride = null,
                    smartShortTextOverride = null,
                    samsungBridge = callSamsungBridge,
                    allowNavigationIconHeuristics = false,
                    callMirrorActive = true,
                    callChronometerStartWallClockMs = callStartedAtWallClockMs
                )
                return mirroredResult(
                    notificationId = mirrorIdForKey(sbn.key),
                    mirrorKey = sbn.key
                )
            } else if (source.category == Notification.CATEGORY_CALL) {
                val staleAggregateIds = synchronized(stateLock) {
                    clearAggregateTrackingForSbnKeyLocked(sbn.key)
                }
                staleAggregateIds.forEach { cancelMirroredNotification(manager, it) }
                cancelMirroredNotification(manager, mirrorIdForKey(sbn.key))
                return notMirroredResult()
            }
            if (prefs.shouldBypassAllRulesForPackage(sbn.packageName)) {
                // Compute content hash to detect duplicate background sync pings
                val contentText = buildString {
                    append(source.tickerText?.toString().orEmpty())
                    append(source.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty())
                    append(source.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty())
                }
                val contentHash = contentText.hashCode()
                
                // Check if this is a duplicate ghost ping
                val existingHash = bypassContentHashes[sbn.key]
                if (existingHash != null && existingHash == contentHash) {
                    // This is a background ghost ping with identical content - suppress it
                    return notMirroredResult()
                }
                
                // Update the content hash for this notification
                bypassContentHashes[sbn.key] = contentHash
                
                val staleAggregateIds = synchronized(stateLock) {
                    clearAggregateTrackingForSbnKeyLocked(sbn.key)
                }
                staleAggregateIds.forEach { cancelMirroredNotification(manager, it) }

                val notification = buildMirroredNotification(
                    context = context,
                    sbn = sbn,
                    appPresentationOverride = appPresentationOverride,
                    mirrorChannel = MirrorNotificationChannel.BYPASS,
                    progressOverride = null,
                    otpOverride = null,
                    smartShortTextOverride = null,
                    requestPromoted = true,
                    samsungBridge = samsungBridge,
                    allowNavigationIconHeuristics = false
                )
                notifyWithPromotionFallback(
                    context = context,
                    manager = manager,
                    notificationId = mirrorIdForKey(sbn.key),
                    mirrorKey = sbn.key,
                    promotedNotification = notification,
                    sbn = sbn,
                    appPresentationOverride = appPresentationOverride,
                    mirrorChannel = MirrorNotificationChannel.BYPASS,
                    progressOverride = null,
                    otpOverride = null,
                    smartShortTextOverride = null,
                    samsungBridge = samsungBridge,
                    allowNavigationIconHeuristics = false
                )
                return mirroredResult(
                    notificationId = mirrorIdForKey(sbn.key),
                    mirrorKey = sbn.key
                )
            }
            // Zalo VIP Bypass: Skip base filters for Zalo to prevent filtering on
            // silent/low-priority characteristics
            if (!isZaloPackage && !passesBaseFilters(
                    prefs,
                    sbn,
                    parserDictionary,
                    mediaPlaybackSmartEnabled,
                    skipPackageAllowlist = ongoingSmartCandidate
                )
            ) {
                val staleAggregateIds = synchronized(stateLock) {
                    clearAggregateTrackingForSbnKeyLocked(sbn.key)
                }
                staleAggregateIds.forEach { cancelMirroredNotification(manager, it) }
                cancelMirroredNotification(manager, mirrorIdForKey(sbn.key))
                return notMirroredResult()
            }
            val hasNativeProgress = samsungBridge.hasNativeOrSamsungProgress
            val animatedIslandEnabled = prefs.getAnimatedIslandEnabled()
            val isMediaPlaybackNotification = mediaPlaybackSmartEnabled &&
                    isLikelyMediaPlaybackNotification(source)
            val mediaPlaybackSnapshot = if (isMediaPlaybackNotification) {
                extractMediaPlaybackSnapshot(
                    context = context,
                    notification = source,
                    sourcePackageName = sbn.packageName
                )
            } else {
                null
            }

            val otpMatch = if (!isMediaPlaybackNotification &&
                !hasNativeProgress &&
                prefs.getOtpDetectionEnabled() &&
                prefs.isOtpPackageAllowed(sbn.packageName)
            ) {
                detectOtpCode(sbn.packageName, source, parserDictionary)
            } else {
                null
            }

            var smartMatch = if (!isMediaPlaybackNotification &&
                otpMatch == null &&
                prefs.getSmartStatusDetectionEnabled()
            ) {
                detectSmartStage(
                    packageName = sbn.packageName,
                    source = source,
                    parserDictionary = parserDictionary,
                    taxiEnabled = prefs.getSmartTaxiEnabled(),
                    deliveryEnabled = prefs.getSmartDeliveryEnabled(),
                    navigationEnabled = prefs.getSmartNavigationEnabled(),
                    weatherEnabled = prefs.getSmartWeatherEnabled(),
                    externalDevicesEnabled = prefs.getSmartExternalDevicesEnabled(),
                    externalDevicesIgnoreDebugging = prefs.getSmartExternalDevicesIgnoreDebugging(),
                    vpnEnabled = prefs.getSmartVpnEnabled(),
                    smartPackageAllowed = prefs.isSmartPackageAllowed(sbn.packageName),
                    hasNativeProgress = hasNativeProgress
                )
            } else {
                null
            }
            if (smartMatch == null && !isMediaPlaybackNotification && otpMatch == null) {
                // A latched VPN / external-device classification keeps the
                // capsule's form across updates whose text momentarily
                // fails detection; it also keeps smartMatch non-null, so
                // the no-traffic VPN suppression below cannot cancel a
                // capsule that has already proven it carries traffic.
                smartMatch = latchedSmartMatchFor(sbn, prefs)
            }

            val textProgressMatch = if (!isMediaPlaybackNotification &&
                !hasNativeProgress &&
                otpMatch == null &&
                prefs.getTextProgressEnabled()
            ) {
                detectTextProgress(
                    packageName = sbn.packageName,
                    source = source,
                    parserDictionary = parserDictionary
                )
            } else {
                null
            }

            val shouldSuppressNonTrafficVpn = !isMediaPlaybackNotification &&
                    otpMatch == null &&
                    smartMatch == null &&
                    textProgressMatch == null &&
                    prefs.getSmartVpnEnabled() &&
                    shouldSuppressVpnWithoutTraffic(
                        packageName = sbn.packageName,
                        source = source,
                        parserDictionary = parserDictionary
                    )
            if (shouldSuppressNonTrafficVpn) {
                val staleAggregateIds = synchronized(stateLock) {
                    clearAggregateTrackingForSbnKeyLocked(sbn.key)
                }
                staleAggregateIds.forEach { cancelMirroredNotification(manager, it) }
                cancelMirroredNotification(manager, mirrorIdForKey(sbn.key))
                return notMirroredResult()
            }

            if (ongoingSmartCandidate && smartMatch == null) {
                // Entered only through the ongoing exemption for the VPN /
                // external-device features; detection found no smart
                // match, so there is nothing to publish — do not fall
                // through to the generic mirror for an ongoing
                // notification the core filters would have rejected.
                val staleAggregateIds = synchronized(stateLock) {
                    clearAggregateTrackingForSbnKeyLocked(sbn.key)
                }
                staleAggregateIds.forEach { cancelMirroredNotification(manager, it) }
                cancelMirroredNotification(manager, mirrorIdForKey(sbn.key))
                return notMirroredResult()
            }

            when {
                isMediaPlaybackNotification -> {
                    val staleAggregateIds = synchronized(stateLock) {
                        clearAggregateTrackingForSbnKeyLocked(sbn.key)
                    }
                    staleAggregateIds.forEach { cancelMirroredNotification(manager, it) }

                    val mediaProgressOverride = mediaPlaybackSnapshot?.toProgressOverride()
                    val mediaShortText = mediaPlaybackSnapshot?.let(::buildMediaPlaybackShortText)
                    val mediaTitle = mediaPlaybackSnapshot?.title
                    val mediaText = mediaPlaybackSnapshot?.artist
                    val mediaLargeIcon = mediaPlaybackSnapshot?.albumArt
                    val notification = buildMirroredNotification(
                        context = context,
                        sbn = sbn,
                        appPresentationOverride = appPresentationOverride,
                        mirrorChannel = MirrorNotificationChannel.MEDIA_PLAYBACK,
                        progressOverride = mediaProgressOverride,
                        otpOverride = null,
                        smartShortTextOverride = mediaShortText,
                        requestPromoted = true,
                        allowNavigationIconHeuristics = false,
                        preferMediaControls = true,
                        mediaPlaybackIsPlaying = mediaPlaybackSnapshot?.isPlaying,
                        titleOverride = mediaTitle,
                        textOverride = mediaText,
                        largeIconOverride = mediaLargeIcon
                    )
                    notifyWithPromotionFallback(
                        context = context,
                        manager = manager,
                        notificationId = mirrorIdForKey(sbn.key),
                        mirrorKey = sbn.key,
                        promotedNotification = notification,
                        sbn = sbn,
                        appPresentationOverride = appPresentationOverride,
                        mirrorChannel = MirrorNotificationChannel.MEDIA_PLAYBACK,
                        progressOverride = mediaProgressOverride,
                        otpOverride = null,
                        smartShortTextOverride = mediaShortText,
                        allowNavigationIconHeuristics = false,
                        preferMediaControls = true,
                        mediaPlaybackIsPlaying = mediaPlaybackSnapshot?.isPlaying,
                        titleOverride = mediaTitle,
                        textOverride = mediaText,
                        largeIconOverride = mediaLargeIcon
                    )
                    mirroredResult(
                        notificationId = mirrorIdForKey(sbn.key),
                        mirrorKey = sbn.key
                    )
                }

                otpMatch != null -> {
                    val routeState = synchronized(stateLock) {
                        val staleAggregateIds = mutableListOf<Int>()
                        staleAggregateIds.addAll(clearSmartTrackingForSbnKeyLocked(sbn.key))

                        val sourceKey = otpSourceKeyForPackage(sbn.packageName)
                        val sourceState = otpSourceStates[sourceKey]
                        if (sourceState != null &&
                            sourceState.sbnKey != sbn.key &&
                            sbn.postTime < sourceState.postTimeMs
                        ) {
                            staleAggregateIds.addAll(clearOtpTrackingForSbnKeyLocked(sbn.key))
                            OtpRouteState(
                                staleAggregateIds = staleAggregateIds,
                                shouldPublish = false,
                                shouldAutoCopy = false,
                                otpCode = otpMatch.code
                            )
                        } else {
                            staleAggregateIds.addAll(clearOtpTrackingForSourceLocked(sourceKey, sbn.key))

                            val existingOtpAggregateKey = sbnToOtpAggregateKey[sbn.key]
                            if (existingOtpAggregateKey != null && existingOtpAggregateKey != otpMatch.aggregateKey) {
                                staleAggregateIds.addAll(clearOtpTrackingForSbnKeyLocked(sbn.key))
                            }

                            val state = otpAggregateStates.getOrPut(otpMatch.aggregateKey) { OtpAggregateState() }
                            state.activeSbnKeys.add(sbn.key)
                            sbnToOtpAggregateKey[sbn.key] = otpMatch.aggregateKey
                            sbnToOtpSourceKey[sbn.key] = sourceKey
                            otpSourceStates[sourceKey] = OtpSourceState(
                                sbnKey = sbn.key,
                                aggregateKey = otpMatch.aggregateKey,
                                postTimeMs = sbn.postTime
                            )

                            val now = System.currentTimeMillis()
                            val shouldPublish =
                                state.lastRenderedAtMs == 0L ||
                                        now - state.lastRenderedAtMs >= OTP_REPEAT_SUPPRESS_MS
                            if (shouldPublish) {
                                state.lastRenderedAtMs = now
                            }
                            val shouldAutoCopy =
                                prefs.getOtpAutoCopyEnabled() &&
                                        shouldAutoCopyOtpLocked(state, otpMatch.code)
                            OtpRouteState(
                                staleAggregateIds = staleAggregateIds,
                                shouldPublish = shouldPublish,
                                shouldAutoCopy = shouldAutoCopy,
                                otpCode = otpMatch.code
                            )
                        }
                    }
                    routeState.staleAggregateIds.forEach { cancelMirroredNotification(manager, it) }

                    if (routeState.shouldPublish) {
                        val notification = buildMirroredNotification(
                            context = context,
                            sbn = sbn,
                            appPresentationOverride = appPresentationOverride,
                            mirrorChannel = MirrorNotificationChannel.OTP_CODES,
                            progressOverride = null,
                            otpOverride = otpMatch,
                            smartShortTextOverride = null,
                            requestPromoted = true,
                            samsungBridge = samsungBridge
                        )
                        notifyWithPromotionFallback(
                            context = context,
                            manager = manager,
                            notificationId = mirrorIdForKey(otpMatch.aggregateKey),
                            mirrorKey = otpMatch.aggregateKey,
                            promotedNotification = notification,
                            sbn = sbn,
                            appPresentationOverride = appPresentationOverride,
                            mirrorChannel = MirrorNotificationChannel.OTP_CODES,
                            progressOverride = null,
                            otpOverride = otpMatch,
                            smartShortTextOverride = null,
                            samsungBridge = samsungBridge
                        )
                    }
                    if (routeState.shouldAutoCopy) {
                        copyOtpToClipboard(context, routeState.otpCode)
                        if (routeState.shouldPublish) {
                            startOtpAutoCopyAnimation(
                                context = context,
                                manager = manager,
                                sbn = sbn,
                                appPresentationOverride = appPresentationOverride,
                                otpMatch = otpMatch,
                                samsungBridge = samsungBridge
                            )
                        }
                    }
                    if (routeState.shouldPublish) {
                        mirroredResult(
                            notificationId = mirrorIdForKey(otpMatch.aggregateKey),
                            mirrorKey = otpMatch.aggregateKey,
                            dedupKind = MirrorDedupKind.OTP
                        )
                    } else {
                        notMirroredResult()
                    }
                }

                textProgressMatch != null -> {
                    val staleAggregateIds = synchronized(stateLock) {
                        clearAggregateTrackingForSbnKeyLocked(sbn.key)
                    }
                    staleAggregateIds.forEach { cancelMirroredNotification(manager, it) }

                    val notification = buildMirroredNotification(
                        context = context,
                        sbn = sbn,
                        appPresentationOverride = appPresentationOverride,
                        mirrorChannel = MirrorNotificationChannel.PROGRESS_NOTIFICATIONS,
                        progressOverride = ProgressOverride(
                            value = textProgressMatch.percent,
                            max = 100
                        ),
                        otpOverride = null,
                        smartShortTextOverride = textProgressMatch.shortText,
                        requestPromoted = true,
                        samsungBridge = samsungBridge
                    )
                    notifyWithPromotionFallback(
                        context = context,
                        manager = manager,
                        notificationId = mirrorIdForKey(sbn.key),
                        mirrorKey = sbn.key,
                        promotedNotification = notification,
                        sbn = sbn,
                        appPresentationOverride = appPresentationOverride,
                        mirrorChannel = MirrorNotificationChannel.PROGRESS_NOTIFICATIONS,
                        progressOverride = ProgressOverride(
                            value = textProgressMatch.percent,
                            max = 100
                        ),
                        otpOverride = null,
                        smartShortTextOverride = textProgressMatch.shortText,
                        samsungBridge = samsungBridge
                    )
                    mirroredResult(
                        notificationId = mirrorIdForKey(sbn.key),
                        mirrorKey = sbn.key
                    )
                }

                smartMatch != null -> {
                    val routeState = synchronized(stateLock) {
                        val staleAggregateIds = mutableListOf<Int>()
                        staleAggregateIds.addAll(clearOtpTrackingForSbnKeyLocked(sbn.key))

                        val existingSmartAggregateKey = sbnToAggregateKey[sbn.key]
                        if (existingSmartAggregateKey != null &&
                            existingSmartAggregateKey != smartMatch.aggregateKey
                        ) {
                            staleAggregateIds.addAll(clearSmartTrackingForSbnKeyLocked(sbn.key))
                        }

                        val state = aggregateStates.getOrPut(smartMatch.aggregateKey) {
                            AggregateState(smartMatch.stageValue, smartMatch.maxStage)
                        }
                        state.activeSbnKeys.add(sbn.key)
                        state.sourcesBySbnKey[sbn.key] = SmartSourceEntry(
                            stageValue = smartMatch.stageValue,
                            postTimeMs = sbn.postTime,
                            sbn = sbn,
                            compactOrderCode = smartMatch.compactOrderCode
                        )
                        state.maxStageSeen = if (smartMatch.keepHighestStage) {
                            maxOf(state.maxStageSeen, smartMatch.stageValue)
                        } else {
                            smartMatch.stageValue
                        }
                        sbnToAggregateKey[sbn.key] = smartMatch.aggregateKey
                        val publishedRuleId = smartRuleIdFromAggregateKey(smartMatch.aggregateKey)
                        if (publishedRuleId == "vpn" || publishedRuleId == "external_device") {
                            latchedSmartMatchesBySbnKey[sbn.key] = smartMatch
                        }
                        val sourceEntry = selectSmartSourceEntryLocked(
                            aggregateState = state,
                            keepHighestStage = smartMatch.keepHighestStage
                        )

                        SmartRouteState(
                            staleAggregateIds = staleAggregateIds,
                            stageValue = state.maxStageSeen,
                            stageMax = state.maxStage,
                            compactOrderCode = sourceEntry?.compactOrderCode ?: smartMatch.compactOrderCode,
                            sourceSbn = sourceEntry?.sbn ?: sbn
                        )
                    }
                    routeState.staleAggregateIds.forEach { cancelMirroredNotification(manager, it) }
                    val sourceSbn = routeState.sourceSbn
                    val sourceNotification = sourceSbn.notification
                    val smartRuleId = smartRuleIdFromAggregateKey(smartMatch.aggregateKey)
                    val mirrorChannel = mirrorChannelForSmartRule(smartRuleId)
                    val deliveryEta = if (smartRuleId == "food") {
                        extractDeliveryEta(
                            context = context,
                            notification = sourceNotification,
                            packageName = sourceSbn.packageName,
                            fallbackTitle = sourceSbn.packageName
                        )
                    } else {
                        null
                    }
                    // Delivery ETA can be driven by custom RemoteViews; keep that source active
                    // so periodic snapshot sync can read the current value instead of freezing it.
                    val dedupKind = if (
                        deliveryEta == null &&
                        isNotificationDedupEligibleSmartRule(smartRuleId)
                    ) {
                        MirrorDedupKind.STATUS
                    } else {
                        MirrorDedupKind.NONE
                    }
                    val defaultSmartStatus = smartShortStatusText(
                        context = context,
                        ruleId = smartRuleId,
                        stageValue = routeState.stageValue,
                        parserDictionary = parserDictionary
                    )
                    val vpnTraffic = if (smartRuleId == "vpn") {
                        extractVpnTrafficSpeeds(
                            notification = sourceNotification,
                            fallbackTitle = sourceSbn.packageName,
                            parserDictionary = parserDictionary
                        ) ?: sampleSelfVpnTrafficSpeeds()
                    } else {
                        null
                    }
                    if (smartRuleId == "vpn") {
                        activeVpnMirrorSourceSbn = sourceSbn
                    }
                    val smartStatusText = when (smartRuleId) {
                        "navigation" -> extractNavigationDistanceText(
                            notification = sourceNotification,
                            fallbackTitle = sourceSbn.packageName,
                            parserDictionary = parserDictionary
                        ) ?: defaultSmartStatus

                        "weather" -> extractWeatherTemperatureText(
                            notification = sourceNotification,
                            fallbackTitle = sourceSbn.packageName,
                            parserDictionary = parserDictionary
                        ) ?: defaultSmartStatus

                        "external_device" -> extractExternalDeviceStatusText(
                            context = context,
                            notification = sourceNotification,
                            fallbackTitle = sourceSbn.packageName,
                            stageValue = routeState.stageValue,
                            parserDictionary = parserDictionary
                        ) ?: defaultSmartStatus

                        "food" -> deliveryEta?.text ?: defaultSmartStatus

                        "vpn" -> formatDominantVpnTrafficText(vpnTraffic) ?: defaultSmartStatus

                        else -> defaultSmartStatus
                    } ?: routeState.compactOrderCode
                    val smartProgressOverride = if (
                        smartRuleId == "weather" ||
                        smartRuleId == "external_device" ||
                        smartRuleId == "vpn"
                    ) {
                        null
                    } else {
                        ProgressOverride(routeState.stageValue, routeState.stageMax)
                    }
                    val shouldAnimateSmartIsland = animatedIslandEnabled && deliveryEta == null

                    val notification = buildMirroredNotification(
                        context = context,
                        sbn = sourceSbn,
                        appPresentationOverride = appPresentationOverride,
                        mirrorChannel = mirrorChannel,
                        progressOverride = smartProgressOverride,
                        otpOverride = null,
                        smartShortTextOverride = smartStatusText,
                        compactCodeOverride = routeState.compactOrderCode,
                        smartRuleId = smartRuleId,
                        requestPromoted = true,
                        samsungBridge = samsungBridge,
                        preferSmartShortTextAsPrimary = shouldAnimateSmartIsland
                    )
                    notifyWithPromotionFallback(
                        context = context,
                        manager = manager,
                        notificationId = mirrorIdForKey(smartMatch.aggregateKey),
                        mirrorKey = smartMatch.aggregateKey,
                        promotedNotification = notification,
                        sbn = sourceSbn,
                        appPresentationOverride = appPresentationOverride,
                        mirrorChannel = mirrorChannel,
                        progressOverride = smartProgressOverride,
                        otpOverride = null,
                        smartShortTextOverride = smartStatusText,
                        compactCodeOverride = routeState.compactOrderCode,
                        smartRuleId = smartRuleId,
                        samsungBridge = samsungBridge,
                        preferSmartShortTextAsPrimary = shouldAnimateSmartIsland
                    )
                    if (shouldAnimateSmartIsland) {
                        val animatedTokens = buildSmartAnimatedIslandTokens(
                            ruleId = smartRuleId,
                            notification = sourceNotification,
                            fallbackTitle = sourceSbn.packageName,
                            primaryStatus = smartStatusText,
                            compactOrderCode = routeState.compactOrderCode,
                            parserDictionary = parserDictionary
                        )
                        startSmartIslandAnimation(
                            context = context,
                            manager = manager,
                            aggregateKey = smartMatch.aggregateKey,
                            sbn = sourceSbn,
                            appPresentationOverride = appPresentationOverride,
                            mirrorChannel = mirrorChannel,
                            progressOverride = smartProgressOverride,
                            smartRuleId = smartRuleId,
                            tokens = animatedTokens,
                            initialToken = smartStatusText,
                            compactCodeOverride = routeState.compactOrderCode,
                            samsungBridge = samsungBridge
                        )
                    }
                    mirroredResult(
                        dedupKind = dedupKind,
                        retainOriginal = smartRuleId == "external_device",
                        // The VPN capsule replaces its source outright
                        // (round 38): a converted WARP status left its
                        // plain notification sitting next to the capsule.
                        removeSource = smartRuleId == "vpn"
                    )
                }

                hasNativeProgress -> {
                    val staleAggregateIds = synchronized(stateLock) {
                        clearAggregateTrackingForSbnKeyLocked(sbn.key)
                    }
                    staleAggregateIds.forEach { cancelMirroredNotification(manager, it) }

                    val notification = buildMirroredNotification(
                        context = context,
                        sbn = sbn,
                        appPresentationOverride = appPresentationOverride,
                        mirrorChannel = MirrorNotificationChannel.PROGRESS_NOTIFICATIONS,
                        progressOverride = null,
                        otpOverride = null,
                        smartShortTextOverride = null,
                        requestPromoted = true,
                        samsungBridge = samsungBridge
                    )
                    notifyWithPromotionFallback(
                        context = context,
                        manager = manager,
                        notificationId = mirrorIdForKey(sbn.key),
                        mirrorKey = sbn.key,
                        promotedNotification = notification,
                        sbn = sbn,
                        appPresentationOverride = appPresentationOverride,
                        mirrorChannel = MirrorNotificationChannel.PROGRESS_NOTIFICATIONS,
                        progressOverride = null,
                        otpOverride = null,
                        smartShortTextOverride = null,
                        samsungBridge = samsungBridge
                    )
                    mirroredResult(
                        notificationId = mirrorIdForKey(sbn.key),
                        mirrorKey = sbn.key,
                        removeSource = true
                    )
                }

                else -> {
                    val staleAggregateIds = synchronized(stateLock) {
                        clearAggregateTrackingForSbnKeyLocked(sbn.key)
                    }
                    staleAggregateIds.forEach { cancelMirroredNotification(manager, it) }
                    cancelMirroredNotification(manager, mirrorIdForKey(sbn.key))
                    notMirroredResult()
                }
            }
        } catch (error: Throwable) {
            Log.e(TAG, "Failed to mirror notification: ${sbn.key}", error)
            notMirroredResult(retryNeeded = true)
        }
    }

    private fun sourceTextForFiltering(notification: Notification): String {
        val extras = notification.extras
        return buildList {
            for (key in listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TITLE_BIG, Notification.EXTRA_TEXT,
                Notification.EXTRA_BIG_TEXT, Notification.EXTRA_SUB_TEXT, Notification.EXTRA_SUMMARY_TEXT)) {
                extras.getCharSequence(key)?.toString()?.let(::add)
            }
            extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.forEach { add(it.toString()) }
            Notification.MessagingStyle.Message.getMessagesFromBundleArray(
                extras.getParcelableArray(Notification.EXTRA_MESSAGES)
            ).forEach { it.text?.toString()?.let(::add) }
        }.distinct().joinToString("\n")
    }

    private fun isDoNotDisturbActive(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            return false
        }
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return false
        return try {
            when (notificationManager.currentInterruptionFilter) {
                NotificationManager.INTERRUPTION_FILTER_NONE,
                NotificationManager.INTERRUPTION_FILTER_PRIORITY,
                NotificationManager.INTERRUPTION_FILTER_ALARMS -> true

                else -> false
            }
        } catch (_: Throwable) {
            false
        }
    }

    private fun detectActiveCallMirrorSnapshot(
        sbn: StatusBarNotification,
        samsungReparse: SamsungReparsePayload?
    ): CallMirrorSnapshot? {
        if (sbn.packageName.lowercase(Locale.ROOT) in CALL_MIRROR_EXCLUDED_PACKAGES) {
            return null
        }

        val source = sbn.notification
        val ongoing = sbn.isOngoing ||
                source.flags and Notification.FLAG_ONGOING_EVENT != 0 ||
                !sbn.isClearable
        if (!ongoing) {
            return null
        }

        val contentTexts = collectCallContentTexts(
            notification = source,
            fallbackTitle = sbn.packageName,
            samsungReparse = samsungReparse
        )
        val actionTexts = collectCallActionTexts(source)
        if (contentTexts.any(callEndedTextPattern::containsMatchIn)) {
            return null
        }
        if (hasIncomingOrDialingCallMarker(contentTexts, actionTexts)) {
            return null
        }

        val timeSeed = resolveCallTimeSeed(source, contentTexts)
        val isDiscordVoiceConnection = isDiscordVoiceConnectionNotification(
            sbn = sbn,
            contentTexts = contentTexts,
            actionTexts = actionTexts
        )
        val hasEndCallAction = actionTexts.any(callEndActionPattern::containsMatchIn)
        val hasActiveCallText = contentTexts.any(callActiveTextPattern::containsMatchIn)
        val hasCallContext =
            source.category == Notification.CATEGORY_CALL ||
                    contentTexts.any(callContextTextPattern::containsMatchIn) ||
                    isDiscordVoiceConnection
        if (!hasCallContext) {
            return null
        }
        if (source.category != Notification.CATEGORY_CALL &&
            !hasEndCallAction &&
            !isDiscordVoiceConnection
        ) {
            return null
        }
        if (!timeSeed.hasExplicitSource &&
            !hasEndCallAction &&
            !hasActiveCallText &&
            !isDiscordVoiceConnection
        ) {
            return null
        }

        return CallMirrorSnapshot(
            explicitStartWallClockMs = timeSeed.explicitStartWallClockMs,
            elapsedDurationMs = timeSeed.elapsedDurationMs
        )
    }

    private fun isNativeInCallNotification(sbn: StatusBarNotification): Boolean {
        val packageName = sbn.packageName.lowercase(Locale.ROOT)
        return packageName in NATIVE_IN_CALL_PACKAGES
    }

    private fun isDiscordVoiceConnectionNotification(
        sbn: StatusBarNotification,
        contentTexts: List<String>,
        actionTexts: List<String>
    ): Boolean {
        val packageName = sbn.packageName.lowercase(Locale.ROOT)
        if (packageName !in DISCORD_PACKAGES) {
            return false
        }
        val source = sbn.notification
        val channelId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            source.channelId?.trim().orEmpty()
        } else {
            ""
        }
        val hasVoiceChannel = channelId.equals("mediaConnections", ignoreCase = true)
        val hasVoiceText = contentTexts.any(discordVoiceConnectedPattern::containsMatchIn)
        val hasDisconnectAction = actionTexts.any(callEndActionPattern::containsMatchIn)
        return (hasVoiceChannel || hasVoiceText) && (hasVoiceText || hasDisconnectAction)
    }

    private fun upsertCallMirrorState(
        context: Context,
        sbn: StatusBarNotification,
        appPresentationOverride: AppPresentationOverride,
        samsungBridge: SamsungBridgeContext,
        snapshot: CallMirrorSnapshot
    ): Long {
        val now = System.currentTimeMillis()
        var scheduleGeneration: Long? = null
        val startedAtWallClockMs = synchronized(stateLock) {
            val existing = callMirrorStates[sbn.key]
            val resolvedStart = resolveCallStartedAtWallClockMs(
                sbn = sbn,
                snapshot = snapshot,
                existingStartedAtWallClockMs = existing?.startedAtWallClockMs,
                nowWallClockMs = now
            )
            if (existing == null) {
                callMirrorGenerationCounter += 1L
                val generation = callMirrorGenerationCounter
                callMirrorStates[sbn.key] = CallMirrorState(
                    sbn = sbn,
                    appPresentationOverride = appPresentationOverride,
                    samsungBridge = samsungBridge,
                    startedAtWallClockMs = resolvedStart,
                    generation = generation
                )
                scheduleGeneration = generation
            } else {
                existing.sbn = sbn
                existing.appPresentationOverride = appPresentationOverride
                existing.samsungBridge = samsungBridge
                existing.startedAtWallClockMs = resolvedStart
            }
            callMirrorStates[sbn.key]?.startedAtWallClockMs ?: resolvedStart
        }

        scheduleGeneration?.let { generation ->
            scheduleCallMirrorRefresh(
                context = context.applicationContext,
                mirrorKey = sbn.key,
                generation = generation
            )
        }
        return startedAtWallClockMs
    }

    private fun scheduleCallMirrorRefresh(
        context: Context,
        mirrorKey: String,
        generation: Long
    ) {
        animationHandler.postDelayed({
            if (LiveUpdateNotificationListenerService.isSourceNotificationActive(mirrorKey) == false) {
                synchronized(stateLock) {
                    val state = callMirrorStates[mirrorKey]
                    if (state?.generation == generation) {
                        callMirrorStates.remove(mirrorKey)
                    }
                }
                cancelMirroredNotification(
                    NotificationManagerCompat.from(context),
                    mirrorIdForKey(mirrorKey)
                )
                return@postDelayed
            }
            val frame = synchronized(stateLock) {
                val state = callMirrorStates[mirrorKey] ?: return@synchronized null
                if (state.generation != generation) {
                    if (state.generation == generation) {
                        callMirrorStates.remove(mirrorKey)
                    }
                    return@synchronized null
                }
                CallMirrorFrame(
                    sbn = state.sbn,
                    appPresentationOverride = state.appPresentationOverride,
                    samsungBridge = state.samsungBridge,
                    startedAtWallClockMs = state.startedAtWallClockMs
                )
            } ?: return@postDelayed

            val manager = NotificationManagerCompat.from(context)
            try {
                val notification = buildMirroredNotification(
                    context = context,
                    sbn = frame.sbn,
                    appPresentationOverride = frame.appPresentationOverride,
                    mirrorChannel = MirrorNotificationChannel.CALLS,
                    progressOverride = null,
                    otpOverride = null,
                    smartShortTextOverride = null,
                    requestPromoted = true,
                    samsungBridge = frame.samsungBridge,
                    allowNavigationIconHeuristics = false,
                    callMirrorActive = true,
                    callChronometerStartWallClockMs = frame.startedAtWallClockMs
                )
                notifyWithPromotionFallback(
                    context = context,
                    manager = manager,
                    notificationId = mirrorIdForKey(mirrorKey),
                    mirrorKey = mirrorKey,
                    promotedNotification = notification,
                    sbn = frame.sbn,
                    appPresentationOverride = frame.appPresentationOverride,
                    mirrorChannel = MirrorNotificationChannel.CALLS,
                    progressOverride = null,
                    otpOverride = null,
                    smartShortTextOverride = null,
                    samsungBridge = frame.samsungBridge,
                    allowNavigationIconHeuristics = false,
                    callMirrorActive = true,
                    callChronometerStartWallClockMs = frame.startedAtWallClockMs
                )
            } catch (error: Throwable) {
                Log.e(TAG, "Failed call duration mirror update: $mirrorKey", error)
            }

            if (isCallMirrorGenerationCurrent(mirrorKey, generation)) {
                scheduleCallMirrorRefresh(
                    context = context,
                    mirrorKey = mirrorKey,
                    generation = generation
                )
            }
        }, CALL_DURATION_REFRESH_MS)
    }

    private fun isCallMirrorGenerationCurrent(mirrorKey: String, generation: Long): Boolean {
        return synchronized(stateLock) {
            val state = callMirrorStates[mirrorKey] ?: return@synchronized false
            state.generation == generation
        }
    }

    private fun resolveCallStartedAtWallClockMs(
        sbn: StatusBarNotification,
        snapshot: CallMirrorSnapshot,
        existingStartedAtWallClockMs: Long?,
        nowWallClockMs: Long
    ): Long {
        val resolved = when {
            snapshot.explicitStartWallClockMs != null -> snapshot.explicitStartWallClockMs
            snapshot.elapsedDurationMs != null -> nowWallClockMs - snapshot.elapsedDurationMs
            existingStartedAtWallClockMs != null -> existingStartedAtWallClockMs
            sbn.postTime > 0L -> sbn.postTime
            else -> nowWallClockMs
        }
        return resolved.coerceIn(0L, nowWallClockMs)
    }

    private fun resolveCallTimeSeed(
        notification: Notification,
        contentTexts: List<String>
    ): CallTimeSeed {
        resolveCallChronometerStartWallClockMs(notification)?.let { startMs ->
            return CallTimeSeed(
                explicitStartWallClockMs = startMs,
                elapsedDurationMs = null
            )
        }

        val parsedDurationMs = contentTexts
            .asSequence()
            .flatMap { text -> callDurationPattern.findAll(text).map { it.value } }
            .mapNotNull(::parseClockDurationMs)
            .maxOrNull()

        return CallTimeSeed(
            explicitStartWallClockMs = null,
            elapsedDurationMs = parsedDurationMs
        )
    }

    private fun resolveCallChronometerStartWallClockMs(notification: Notification): Long? {
        val extras = notification.extras
        if (!extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false)) {
            return null
        }
        if (extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN, false)) {
            return null
        }
        return notification.`when`.takeIf { it > 0L }
    }

    private fun parseClockDurationMs(value: String): Long? {
        val parts = value.split(":")
        if (parts.size !in 2..3) {
            return null
        }
        val numbers = parts.map { it.toLongOrNull() ?: return null }
        val totalSeconds = if (numbers.size == 3) {
            val hours = numbers[0]
            val minutes = numbers[1]
            val seconds = numbers[2]
            if (minutes !in 0..59 || seconds !in 0..59) {
                return null
            }
            hours * 3_600L + minutes * 60L + seconds
        } else {
            val minutes = numbers[0]
            val seconds = numbers[1]
            if (seconds !in 0..59) {
                return null
            }
            minutes * 60L + seconds
        }
        return (totalSeconds * 1_000L).coerceAtLeast(0L)
    }

    private fun hasIncomingOrDialingCallMarker(
        contentTexts: List<String>,
        actionTexts: List<String>
    ): Boolean {
        if (actionTexts.any(callAnswerActionPattern::containsMatchIn)) {
            return true
        }
        return contentTexts.any { text ->
            callIncomingTextPattern.containsMatchIn(text) ||
                    callDialingTextPattern.containsMatchIn(text)
        }
    }

    private fun collectCallActionTexts(notification: Notification): List<String> {
        return notification.actions
            ?.mapNotNull { action -> NotificationTextNormalizer.normalize(action.title) }
            ?.distinct()
            .orEmpty()
    }

    private fun collectCallContentTexts(
        notification: Notification,
        fallbackTitle: String,
        samsungReparse: SamsungReparsePayload? = null
    ): List<String> {
        val extras = notification.extras
        val parts = mutableListOf<String>()

        fun add(value: CharSequence?) {
            NotificationTextNormalizer.normalize(value)?.let(parts::add)
        }

        fun addString(value: String?) {
            value?.let { add(it) }
        }

        add(extras.getCharSequence(Notification.EXTRA_TITLE))
        add(extras.getCharSequence(Notification.EXTRA_TITLE_BIG))
        add(extras.getCharSequence(Notification.EXTRA_TEXT))
        add(extras.getCharSequence(Notification.EXTRA_BIG_TEXT))
        add(extras.getCharSequence(Notification.EXTRA_SUB_TEXT))
        add(extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT))
        add(extras.getCharSequence(Notification.EXTRA_INFO_TEXT))
        add(notification.tickerText)
        extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.forEach(::add)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            @Suppress("DEPRECATION")
            extras.getParcelableArray(Notification.EXTRA_MESSAGES)
                ?.let(Notification.MessagingStyle.Message::getMessagesFromBundleArray)
                ?.forEach { message -> add(message.text) }
        }
        extractRemoteViewTexts(notification).forEach { add(it) }
        addString(samsungReparse?.title)
        addString(samsungReparse?.text)
        addString(samsungReparse?.chipText)

        if (parts.isEmpty()) {
            parts.add(fallbackTitle)
        }
        return parts.distinct()
    }

    fun cancelMirrored(context: Context, sbn: StatusBarNotification) {
        cancelMirroredForSourceRemoval(context, sbn)
    }

    private fun collectMirrorIdsAndForgetStateLocked(mirrorKey: String): Set<Int> {
        val ids = linkedSetOf(mirrorIdForKey(mirrorKey))
        mirrorNotificationIdsByKey.remove(mirrorKey)?.forEach { notificationId ->
            ids.add(notificationId)
        }
        ids.forEach { notificationId ->
            if (mirrorKeysByNotificationId[notificationId] == mirrorKey) {
                mirrorKeysByNotificationId.remove(notificationId)
            }
        }
        sourceSnapshotsByMirrorKey.remove(mirrorKey)
        threadKeysByMirrorKey.remove(mirrorKey)
        callMirrorStates.remove(mirrorKey)
        smartAnimationGenerations.remove(mirrorKey)
        smartAnimationStates.remove(mirrorKey)
        otpAnimationGenerations.remove(mirrorKey)
        bypassContentHashes.remove(mirrorKey)
        return ids
    }

    fun cancelMirroredForSourceRemoval(context: Context, sbn: StatusBarNotification) {
        try {
            val manager = NotificationManagerCompat.from(context)
            val idsToCancel = synchronized(stateLock) {
                val ids = linkedSetOf<Int>()
                bypassContentHashes.remove(sbn.key)
                val mirrorKeysForSource = sourceSnapshotsByMirrorKey
                    .filterValues { sourceSnapshot -> sourceSnapshot.key == sbn.key }
                    .keys
                    .toList()
                ids.addAll(collectMirrorIdsAndForgetStateLocked(sbn.key))
                mirrorKeysForSource.forEach { mirrorKey ->
                    ids.addAll(collectMirrorIdsAndForgetStateLocked(mirrorKey))
                }

                ids.addAll(clearAggregateTrackingForSbnKeyLocked(sbn.key))
                ids
            }
            idsToCancel.forEach { notificationId ->
                cancelMirroredNotification(manager, notificationId)
            }
        } catch (error: Throwable) {
            Log.e(TAG, "Failed to cancel mirrored notification: ${sbn.key}", error)
        }
    }

    internal fun trackedSourceKeys(): Set<String> = synchronized(stateLock) {
        val publishedKeys = mirrorKeysByNotificationId.values.toSet()
        buildSet {
            addAll(publishedKeys - aggregateStates.keys - otpAggregateStates.keys)
            sbnToAggregateKey.forEach { (sourceKey, aggregateKey) ->
                if (aggregateKey in publishedKeys) add(sourceKey)
            }
            sbnToOtpAggregateKey.forEach { (sourceKey, aggregateKey) ->
                if (aggregateKey in publishedKeys) add(sourceKey)
            }
        }
    }

    internal fun cancelMirroredSourceKey(context: Context, sourceKey: String) {
        try {
            val manager = NotificationManagerCompat.from(context)
            val staleAggregateIds = synchronized(stateLock) {
                val directMirrorId = mirrorIdForKey(sourceKey)
                userDismissedMirrorKeys.remove(sourceKey)
                userDismissedMirrorKeys.removeAll(sourceContentRevisions.remove(sourceKey))
                callMirrorStates.remove(sourceKey)
                mirrorKeysByNotificationId.remove(directMirrorId)
                clearAggregateTrackingForSbnKeyLocked(sourceKey)
            }
            staleAggregateIds.forEach { cancelMirroredNotification(manager, it) }
            cancelMirroredNotification(manager, mirrorIdForKey(sourceKey))
        } catch (error: Throwable) {
            Log.e(TAG, "Failed to cancel mirrored notification: ${sourceKey}", error)
        }
    }

    private fun cancelMirrorsForIgnoredSource(
        manager: NotificationManagerCompat,
        sbn: StatusBarNotification
    ) {
        val directMirrorId = mirrorIdForKey(sbn.key)
        val staleAggregateIds = synchronized(stateLock) {
            sourceSnapshotsByMirrorKey.remove(sbn.key)
            threadKeysByMirrorKey.remove(sbn.key)
            callMirrorStates.remove(sbn.key)
            forgetMirrorNotificationIdLocked(directMirrorId)
            clearAggregateTrackingForSbnKeyLocked(sbn.key)
        }
        staleAggregateIds.forEach { cancelMirroredNotification(manager, it) }
        cancelMirroredNotification(manager, directMirrorId)
    }

    fun handleMirroredRemoved(context: Context, sbn: StatusBarNotification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !isMirrorNotificationChannel(sbn.notification.channelId)
        ) {
            return
        }
        if (ConverterPrefs(context).getPreventMirrorDismissEnabled()) {
            return
        }

        synchronized(stateLock) {
            val now = SystemClock.elapsedRealtime()
            pruneProgrammaticMirrorCancelsLocked(now)
            if (consumeProgrammaticMirrorCancelLocked(sbn.id, now)) {
                return
            }

            val mirrorKey = forgetMirrorNotificationIdLocked(sbn.id) ?: return
            sourceSnapshotsByMirrorKey.remove(mirrorKey)
            threadKeysByMirrorKey.remove(mirrorKey)
            callMirrorStates.remove(mirrorKey)
            callMirrorStates.remove(mirrorKey)
            smartAnimationGenerations.remove(mirrorKey)
            smartAnimationStates.remove(mirrorKey)
            otpAnimationGenerations.remove(mirrorKey)
        }
    }
    private fun mirroredResult(
        notificationId: Int,
        mirrorKey: String,
        dedupKind: MirrorDedupKind = MirrorDedupKind.NONE,
        removeSource: Boolean = false
    ): MirrorResult {
        return MirrorResult(
            mirrored = true,
            dedupKind = dedupKind,
            notificationId = notificationId,
            mirrorKey = mirrorKey,
            removeSource = removeSource
        )
    }

    fun handleMirroredContentTap(context: Context, sourceKey: String) {
        val manager = NotificationManagerCompat.from(context)
        val notificationIds = synchronized(stateLock) {
            val aggregateKeys = listOfNotNull(
                sbnToAggregateKey[sourceKey],
                sbnToOtpAggregateKey[sourceKey]
            ).toSet()
            val ids = buildSet {
                add(mirrorIdForKey(sourceKey))
                aggregateKeys.forEach { add(mirrorIdForKey(it)) }
                addAll(clearAggregateTrackingForSbnKeyLocked(sourceKey))
            }
            userDismissedMirrorKeys.add(sourceKey)
            userDismissedMirrorKeys.addAll(aggregateKeys)
            sourceContentRevisions.dismissed(sourceKey, aggregateKeys + sourceKey)
            for (key in aggregateKeys + sourceKey) {
                smartAnimationGenerations.remove(key)
                smartAnimationStates.remove(key)
                otpAnimationGenerations.remove(key)
                callMirrorStates.remove(key)
            }
            ids
        }
        notificationIds.forEach { notificationId ->
            cancelMirroredNotification(manager, notificationId)
        }
    }

    // Progress-mirror action taps (round 66): the Play Store keeps
    // its snoozed record after a download is cancelled, so no
    // removal event ever retires the mirror. The mirror's actions
    // are therefore proxied (ProgressActionReceiver) and every tap
    // is time-stamped here; the listener retires the mirror when a
    // tap is not followed by any change to the source record.
    private val progressActionTaps =
        java.util.concurrent.ConcurrentHashMap<String, Long>()

    fun noteProgressActionTap(sourceKey: String) {
        progressActionTaps[sourceKey] = SystemClock.elapsedRealtime()
    }

    fun progressActionTapAt(sourceKey: String): Long? = progressActionTaps[sourceKey]

    fun clearProgressActionTap(sourceKey: String) {
        progressActionTaps.remove(sourceKey)
    }

    private fun notMirroredResult(retryNeeded: Boolean = false): MirrorResult {
        return MirrorResult(mirrored = false, retryNeeded = retryNeeded)
    }

    private fun mirroredResult(
        dedupKind: MirrorDedupKind = MirrorDedupKind.NONE,
        retainOriginal: Boolean = false,
        removeSource: Boolean = false
    ): MirrorResult {
        return MirrorResult(
            mirrored = true,
            dedupKind = dedupKind,
            retainOriginal = retainOriginal,
            removeSource = removeSource
        )
    }

    fun isMirrorNotificationChannel(channelId: String?): Boolean {
        val normalized = channelId?.trim().orEmpty()
        return normalized.isNotEmpty() &&
                MirrorNotificationChannel.entries.any { it.matches(normalized) }
    }

    private fun mirrorChannelForSmartRule(ruleId: String?): MirrorNotificationChannel {
        return when (ruleId) {
            "vpn", "external_device" -> MirrorNotificationChannel.NETWORK_CONNECTIONS
            "navigation", "weather" -> MirrorNotificationChannel.MISCELLANEOUS
            else -> MirrorNotificationChannel.SMART_CONVERSIONS
        }
    }

    private fun mirrorChannelText(
        context: Context,
        channel: MirrorNotificationChannel,
        audible: Boolean = false,
        vibrating: Boolean = false
    ): MirrorChannelText {
        val isRussian = isRussianLocale(context)
        val base = when (channel) {
            MirrorNotificationChannel.LEGACY -> {
                if (isRussian) {
                    MirrorChannelText(
                        name = "LiveBridge",
                        description = "Старый общий канал конвертированных уведомлений"
                    )
                } else {
                    MirrorChannelText(
                        name = CHANNEL_NAME,
                        description = "Legacy channel for converted notifications"
                    )
                }
            }

            MirrorNotificationChannel.PROGRESS_NOTIFICATIONS -> {
                if (isRussian) {
                    MirrorChannelText(
                        name = "Progress notifications",
                        description = "Конвертированные уведомления с прогрессом"
                    )
                } else {
                    MirrorChannelText(
                        name = "Progress notifications",
                        description = "Converted notifications with progress"
                    )
                }
            }

            MirrorNotificationChannel.OTP_CODES -> {
                if (isRussian) {
                    MirrorChannelText(
                        name = "OTP codes",
                        description = "Коды подтверждения и действия с ними"
                    )
                } else {
                    MirrorChannelText(
                        name = "OTP codes",
                        description = "Verification code conversions"
                    )
                }
            }

            MirrorNotificationChannel.SMART_CONVERSIONS -> {
                if (isRussian) {
                    MirrorChannelText(
                        name = "Smart conversions",
                        description = "Такси, доставки и похожие smart-конверсии"
                    )
                } else {
                    MirrorChannelText(
                        name = "Smart conversions",
                        description = "Taxi, deliveries and similar smart conversions"
                    )
                }
            }

            MirrorNotificationChannel.MEDIA_PLAYBACK -> {
                if (isRussian) {
                    MirrorChannelText(
                        name = "Media playback",
                        description = "Конвертированный медиаплеер"
                    )
                } else {
                    MirrorChannelText(
                        name = "Media playback",
                        description = "Converted media playback notifications"
                    )
                }
            }

            MirrorNotificationChannel.CALLS -> {
                if (isRussian) {
                    MirrorChannelText(
                        name = "Calls",
                        description = "Активные звонки с таймером разговора"
                    )
                } else {
                    MirrorChannelText(
                        name = "Calls",
                        description = "Active calls with elapsed call time"
                    )
                }
            }

            MirrorNotificationChannel.NETWORK_CONNECTIONS -> {
                if (isRussian) {
                    MirrorChannelText(
                        name = "Network & connections",
                        description = "VPN и внешние устройства"
                    )
                } else {
                    MirrorChannelText(
                        name = "Network & connections",
                        description = "VPN and external device conversions"
                    )
                }
            }

            MirrorNotificationChannel.MISCELLANEOUS -> {
                if (isRussian) {
                    MirrorChannelText(
                        name = "Miscellaneous conversions",
                        description = "Навигация, погода и прочие конверсии"
                    )
                } else {
                    MirrorChannelText(
                        name = "Miscellaneous conversions",
                        description = "Navigation, weather and other conversions"
                    )
                }
            }

            MirrorNotificationChannel.NOTIFICATION_CAPSULE ->
                notificationCapsuleChannelText(context)

            MirrorNotificationChannel.CHARGING_INFO ->
                chargingInfoChannelText(context)

            MirrorNotificationChannel.CONNECTED_DEVICES ->
                connectedDevicesChannelText(context)
            MirrorNotificationChannel.WATCH_CAPSULE ->
                MirrorChannelText(
                    name = "Galaxy Watch",
                    description = "Galaxy Watch battery on the Now Bar"
                )
            MirrorNotificationChannel.FIT_CAPSULE ->
                MirrorChannelText(
                    name = "Galaxy Fit",
                    description = "Galaxy Fit battery on the Now Bar"
                )
            MirrorNotificationChannel.HEADPHONES_CAPSULE ->
                MirrorChannelText(
                    name = "Headphones",
                    description = "Headphone battery on the Now Bar"
                )
            MirrorNotificationChannel.BUDS_CAPSULE ->
                MirrorChannelText(
                    name = "Galaxy Buds",
                    description = "Galaxy Buds battery and " +
                        "noise control on the Now Bar"
                )

            MirrorNotificationChannel.BYPASS -> {
                if (isRussian) {
                    MirrorChannelText(
                        name = "Always convert applications",
                        description = "Уведомления приложений из bypass-списка"
                    )
                } else {
                    MirrorChannelText(
                        name = "Always convert applications",
                        description = "Notifications from bypassed apps"
                    )
                }
            }

            MirrorNotificationChannel.ALERTS -> {
                if (isRussian) {
                    MirrorChannelText(
                        name = "Оповещения",
                        description = "Уведомления со звуком и вибрацией для часов и телефона"
                    )
                } else {
                    MirrorChannelText(
                        name = "Alerts",
                        description = "Notifications with sound and vibration for watch and phone"
                    )
                }
            }
        }
        val localizedBase = when (channel) {
            MirrorNotificationChannel.LEGACY -> MirrorChannelText(NativeAppStrings.text(context, base.name, base.name, "LiveBridge", "LiveBridge"), NativeAppStrings.text(context, base.description, base.description, "Canal antiguo para notificaciones convertidas", "Alter Kanal für umgewandelte Benachrichtigungen"))
            MirrorNotificationChannel.PROGRESS_NOTIFICATIONS -> MirrorChannelText(NativeAppStrings.text(context, base.name, base.name, "Notificaciones de progreso", "Fortschrittsbenachrichtigungen"), NativeAppStrings.text(context, base.description, base.description, "Notificaciones convertidas con progreso", "Umgewandelte Benachrichtigungen mit Fortschritt"))
            MirrorNotificationChannel.OTP_CODES -> MirrorChannelText(NativeAppStrings.text(context, base.name, base.name, "Códigos OTP", "OTP-Codes"), NativeAppStrings.text(context, base.description, base.description, "Conversión de códigos de verificación", "Umwandlung von Bestätigungscodes"))
            MirrorNotificationChannel.SMART_CONVERSIONS -> MirrorChannelText(NativeAppStrings.text(context, base.name, base.name, "Conversiones inteligentes", "Intelligente Umwandlungen"), NativeAppStrings.text(context, base.description, base.description, "Taxi, entregas y conversiones similares", "Taxi, Lieferungen und ähnliche Umwandlungen"))
            MirrorNotificationChannel.MEDIA_PLAYBACK -> MirrorChannelText(NativeAppStrings.text(context, base.name, base.name, "Reproducción multimedia", "Medienwiedergabe"), NativeAppStrings.text(context, base.description, base.description, "Notificaciones multimedia convertidas", "Umgewandelte Medienbenachrichtigungen"))
            MirrorNotificationChannel.CALLS -> MirrorChannelText(NativeAppStrings.text(context, base.name, base.name, "Llamadas", "Anrufe"), NativeAppStrings.text(context, base.description, base.description, "Llamadas activas con duración", "Aktive Anrufe mit Anrufdauer"))
            MirrorNotificationChannel.NETWORK_CONNECTIONS -> MirrorChannelText(NativeAppStrings.text(context, base.name, base.name, "Red y conexiones", "Netzwerk und Verbindungen"), NativeAppStrings.text(context, base.description, base.description, "VPN y dispositivos externos", "VPNs und externe Geräte"))
            MirrorNotificationChannel.MISCELLANEOUS -> MirrorChannelText(NativeAppStrings.text(context, base.name, base.name, "Otras conversiones", "Sonstige Umwandlungen"), NativeAppStrings.text(context, base.description, base.description, "Navegación, tiempo y otras conversiones", "Navigation, Wetter und andere Umwandlungen"))
            MirrorNotificationChannel.BYPASS -> MirrorChannelText(NativeAppStrings.text(context, base.name, base.name, "Aplicaciones que siempre se convierten", "Apps mit erzwungener Umwandlung"), NativeAppStrings.text(context, base.description, base.description, "Notificaciones de aplicaciones que omiten los filtros", "Benachrichtigungen von Apps ohne Regelfilter"))
            MirrorNotificationChannel.NOTIFICATION_CAPSULE -> notificationCapsuleChannelText(context)
            MirrorNotificationChannel.CHARGING_INFO -> chargingInfoChannelText(context)
            MirrorNotificationChannel.CONNECTED_DEVICES -> connectedDevicesChannelText(context)
            MirrorNotificationChannel.WATCH_CAPSULE -> base
            MirrorNotificationChannel.FIT_CAPSULE -> base
            MirrorNotificationChannel.HEADPHONES_CAPSULE -> base
            MirrorNotificationChannel.BUDS_CAPSULE -> base
            MirrorNotificationChannel.ALERTS -> MirrorChannelText(NativeAppStrings.text(context, base.name, base.name, "Alertas", "Warnungen"), NativeAppStrings.text(context, base.description, base.description, "Notificaciones de chat que siempre alertan", "Chat-Benachrichtigungen, die immer alarmieren"))
        }
        val effects = buildList {
            if (audible) add(NativeAppStrings.text(context, "sound", "звук", "sonido", "Ton"))
            if (vibrating) add(NativeAppStrings.text(context, "vibration", "вибрация", "vibración", "Vibration"))
        }
        return if (effects.isEmpty()) localizedBase else MirrorChannelText(
            name = "${localizedBase.name} (${effects.joinToString(", ")})",
            description = localizedBase.description
        )
    }

    private fun passesBaseFilters(
        prefs: ConverterPrefs,
        sbn: StatusBarNotification,
        parserDictionary: LiveParserDictionary,
        mediaPlaybackSmartEnabled: Boolean,
        skipPackageAllowlist: Boolean = false
    ): Boolean {
        val source = sbn.notification

        if (isLikelyMediaPlaybackNotification(source) && !mediaPlaybackSmartEnabled) {
            return false
        }

        val packageNameLower = sbn.packageName.lowercase(Locale.ROOT)
        val allowTwoGisOverride = packageNameLower == TWO_GIS_PACKAGE
        if (parserDictionary.blockedSourcePackages.contains(packageNameLower) &&
            !allowTwoGisOverride
        ) {
            return false
        }

        // Admitted VPN / external-device status candidates skip the
        // per-app allowlist (round 37): those features are global
        // toggles, and the owner's device proved the allowlist silently
        // vetoed them from an unrelated settings area (every WARP post
        // died here with package mode = selected apps). The media and
        // blocked-source checks above still apply, and the ongoing
        // guard below keeps candidates out of the generic mirror.
        return skipPackageAllowlist || prefs.isPackageAllowed(sbn.packageName)
    }

    /**
     * Whether an ongoing notification is a plausible status source for
     * the smart VPN or external-device features (whose toggles are on).
     * Only notifications that are ongoing at all can need the core-filter
     * exemption; package identity is the primary signal, with the VPN
     * context text check (same collection the suppression logic uses) as
     * the secondary one.
     */
    private fun isOngoingSmartStatusCandidate(
        prefs: ConverterPrefs,
        sbn: StatusBarNotification,
        parserDictionary: LiveParserDictionary
    ): Boolean {
        if (!sbn.isOngoing || !prefs.getSmartStatusDetectionEnabled()) {
            return false
        }
        val packageLower = sbn.packageName.lowercase(Locale.ROOT)
        if (prefs.getSmartVpnEnabled()) {
            if (isLikelyVpnPackage(packageLower, parserDictionary)) {
                return true
            }
            val detectionText = collectVpnDetectionText(
                notification = sbn.notification,
                fallbackTitle = sbn.packageName,
                includeRemoteViewTexts = true
            )
            if (detectionText.isNotBlank() &&
                parserDictionary.vpnContextPattern.containsMatchIn(detectionText)
            ) {
                return true
            }
        }
        if (prefs.getSmartExternalDevicesEnabled() &&
            isLikelySmartRulePackage(packageLower, "external_device", parserDictionary)
        ) {
            return true
        }
        return false
    }

    private fun isOngoingProgressCandidate(sbn: StatusBarNotification): Boolean {
        if (!sbn.isOngoing) {
            return false
        }
        if (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) {
            return false
        }
        return hasProgress(sbn.notification)
    }

    private fun passesCoreFilters(
        appPackageName: String,
        sbn: StatusBarNotification,
        allowOngoingSmartCandidate: Boolean = false
    ): Boolean {
        val packageNameLower = sbn.packageName.lowercase(Locale.ROOT)
        val allowTwoGisGroupSummary = packageNameLower == TWO_GIS_PACKAGE
        
        // Zalo VIP Bypass: Check if this is a Zalo notification
        val isZaloPackage = packageNameLower.contains("zalo")
        
        if (appPackageName.isNotEmpty() && sbn.packageName == appPackageName) {
            return false
        }
        val source = sbn.notification
        if (isPermanentlyBlockedSource(sbn, source)) {
            return false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            isMirrorNotificationChannel(source.channelId)
        ) {
            return false
        }
        if (Build.VERSION.SDK_INT >= 36 && source.flags and 0x40000 != 0) {
            return false
        }
        if (source.flags and Notification.FLAG_GROUP_SUMMARY != 0 &&
            !allowTwoGisGroupSummary
        ) {
            return false
        }
        
        // Zalo VIP Bypass: Bypass Local Only flag check
        // Chat bubbles append the local-only flag to prevent wearable bridging.
        // Allow Zalo notifications even if they are marked local-only.
        val isLocalOnly = source.extras?.getBoolean("android.support.localOnly", false) == true ||
                         source.extras?.getBoolean("android.localOnly", false) == true
        if (!isZaloPackage && isLocalOnly) {
            return false
        }
        
        // Download-style progress notifications (Play Store and
        // friends) are ongoing and non-clearable for their whole
        // lifetime, so the two checks below would reject every one
        // of them and the dedicated progress mirror branch could
        // never fire (round 62). A notification carrying real
        // progress extras earns the ongoing exemption too; it still
        // has to pass the package allowlist further down.
        val allowOngoingProgress = isOngoingProgressCandidate(sbn)

        // Zalo VIP Bypass: Bypass Ongoing Event flag check
        // Chat bubbles mark notifications as ongoing foreground services.
        // Allow Zalo notifications even if they have the ongoing event flag.
        val hasOngoingEventFlag = source.flags and Notification.FLAG_ONGOING_EVENT != 0
        if (!isZaloPackage && hasOngoingEventFlag && sbn.isOngoing &&
            !allowOngoingSmartCandidate && !allowOngoingProgress
        ) {
            return false
        }

        // Zalo VIP Bypass: Bypass Non-Clearable check
        // Chat bubbles prevent notifications from being swiped away.
        // Allow Zalo notifications even if they cannot be cleared by the user.
        if (!isZaloPackage && !sbn.isClearable && sbn.isOngoing &&
            !allowOngoingSmartCandidate && !allowOngoingProgress
        ) {
            return false
        }
        
        return true
    }

    private fun isPermanentlyBlockedSource(
        sbn: StatusBarNotification,
        source: Notification
    ): Boolean {
        val candidates = buildList {
            add(sbn.packageName)
            add(sbn.key)
            sbn.tag?.let(::add)
            source.extras.getString(Notification.EXTRA_TEMPLATE)?.let(::add)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                source.channelId?.let(::add)
            }
        }
        return candidates.any { value ->
            value.lowercase(Locale.ROOT).contains(MEDIA_ONGOING_ACTIVITY_MARKER)
        }
    }

    internal fun isScreenshotNotification(
        sbn: StatusBarNotification
    ): Boolean {
        val source = sbn.notification
        return ScreenshotNowBarPolicy.isScreenshotNotification(
            packageName = sbn.packageName,
            channelId = source.channelId,
            groupKey = sbn.groupKey,
            tag = sbn.tag,
            isOngoing = sbn.isOngoing ||
                source.flags and Notification.FLAG_ONGOING_EVENT != 0,
            text = sourceTextForFiltering(source),
            template = source.extras
                ?.getString(Notification.EXTRA_TEMPLATE)
        )
    }

    private fun isNotificationCapsuleCandidate(
        context: Context,
        prefs: ConverterPrefs,
        sbn: StatusBarNotification
    ): Boolean {
        val packageNameLower = sbn.packageName.lowercase(Locale.ROOT)
        if (sbn.packageName == context.packageName) {
            return false
        }
        // Round 593: screenshot notifications stay out of the
        // capsule unless the user explicitly opts in (default
        // OFF). Only the screenshot post is excluded; the
        // original notification and every other capsule source
        // are untouched.
        if (!prefs.getScreenshotNowBarEnabled() &&
            isScreenshotNotification(sbn)
        ) {
            return false
        }
        if (packageNameLower in NOTIFICATION_CAPSULE_EXCLUDED_PACKAGES) {
            return false
        }

        val source = sbn.notification
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            isMirrorNotificationChannel(source.channelId)
        ) {
            return false
        }
        if (isLikelyMediaPlaybackNotification(source)) {
            return false
        }
        if (isNotificationCapsuleMirroredSource(sbn)) {
            return false
        }

        return true
    }

    private fun isNotificationCapsuleMirroredSource(sbn: StatusBarNotification): Boolean {
        return synchronized(stateLock) {
            sourceSnapshotsByMirrorKey.containsKey(sbn.key) ||
                callMirrorStates.containsKey(sbn.key) ||
                sbnToAggregateKey.containsKey(sbn.key) ||
                sbnToOtpAggregateKey.containsKey(sbn.key)
        }
    }

    private fun notificationCapsuleItemCount(notification: Notification): Int {
        val extras = notification.extras ?: return 1
        val messageCount = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            @Suppress("DEPRECATION")
            extras.getParcelableArray(Notification.EXTRA_MESSAGES)
                ?.let(Notification.MessagingStyle.Message::getMessagesFromBundleArray)
                ?.count { message -> !message.text.isNullOrBlank() } ?: 0
        } else {
            0
        }
        val lineCount = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.count { line -> !line.isNullOrBlank() } ?: 0

        return maxOf(messageCount, lineCount, 1)
    }

    private fun notificationCapsuleRecencyTime(sbn: StatusBarNotification): Long {
        val source = sbn.notification
        return latestNotificationCapsuleMessage(source)?.timestamp?.takeIf { it > 0L }
            ?: source.`when`.takeIf { it > 0L }
            ?: sbn.postTime
    }

    private fun latestNotificationCapsuleMessage(
        notification: Notification
    ): Notification.MessagingStyle.Message? {
        val messages = notificationCapsuleMessages(notification)
        return messages
            .mapIndexed { index, message -> index to message }
            .maxWithOrNull(
                compareBy<Pair<Int, Notification.MessagingStyle.Message>>(
                    { it.second.timestamp },
                    { it.first }
                )
            )
            ?.second
    }

    private fun notificationCapsuleMessages(
        notification: Notification
    ): List<Notification.MessagingStyle.Message> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            return emptyList()
        }
        @Suppress("DEPRECATION")
        return notification.extras
            .getParcelableArray(Notification.EXTRA_MESSAGES)
            ?.let(Notification.MessagingStyle.Message::getMessagesFromBundleArray)
            ?.filter { message -> !message.text.isNullOrBlank() }
            .orEmpty()
    }

    private fun notificationCapsuleExpandedContent(
        context: Context,
        sources: List<StatusBarNotification>,
        fallbackTitle: String
    ): NotificationCapsuleExpandedContent {
        val latestSource = sources.maxByOrNull { sbn -> notificationCapsuleRecencyTime(sbn) }
        val extracted = latestSource?.let { sbn ->
            extractNotificationCapsuleExpandedContent(
                context = context,
                sbn = sbn,
                fallbackTitle = fallbackTitle
            )
        }
        val groupedMessageBody = if (latestSource != null && extracted != null) {
            notificationCapsuleGroupedMessageBody(
                sources = sources,
                latestSource = latestSource,
                latestTitle = extracted.title,
                fallbackTitle = fallbackTitle
            )
        } else {
            null
        }
        return extracted?.copy(body = groupedMessageBody ?: extracted.body)
            ?: NotificationCapsuleExpandedContent(
                title = fallbackTitle,
                body = null,
                image = null
            )
    }

    private fun extractNotificationCapsuleExpandedContent(
        context: Context,
        sbn: StatusBarNotification,
        fallbackTitle: String
    ): NotificationCapsuleExpandedContent? {
        val source = sbn.notification
        val extras = source.extras ?: return null
        val titleCandidates = linkedSetOf<String>()
        val bodyCandidates = linkedSetOf<String>()

        fun normalize(value: CharSequence?): String? {
            return NotificationTextNormalizer.normalize(value)
        }

        fun addTitle(value: CharSequence?) {
            normalize(value)?.let(titleCandidates::add)
        }

        fun addBody(value: CharSequence?) {
            normalize(value)?.let(bodyCandidates::add)
        }

        val latestMessage = latestNotificationCapsuleMessage(source)
        latestMessage?.let { message ->
            val sender = notificationCapsuleMessageSender(message)
            if (!sender.isNullOrBlank() &&
                !isEquivalentText(sender, fallbackTitle) &&
                titleCandidates.none { title -> isEquivalentText(sender, title) }
            ) {
                titleCandidates.add(sender)
            }
            addBody(message.text)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            addTitle(extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE))
        }
        addTitle(extras.getCharSequence(Notification.EXTRA_TITLE))
        addTitle(extras.getCharSequence(Notification.EXTRA_TITLE_BIG))

        extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.asList()
            ?.asReversed()
            ?.forEach(::addBody)
        addBody(extras.getCharSequence(Notification.EXTRA_BIG_TEXT))
        addBody(extras.getCharSequence(Notification.EXTRA_TEXT))
        addBody(extras.getCharSequence(Notification.EXTRA_SUB_TEXT))
        addBody(extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT))
        addBody(extras.getCharSequence(Notification.EXTRA_INFO_TEXT))
        extractRemoteViewTexts(source).forEach(::addBody)
        extractRenderedRemoteViewTexts(
            context = context,
            notification = source,
            packageName = sbn.packageName
        ).forEach(::addBody)

        val title = titleCandidates.firstOrNull()
            ?: fallbackTitle.takeIf { it.isNotBlank() }
            ?: return null
        val body = bodyCandidates.firstOrNull { candidate ->
            !isEquivalentText(candidate, title) &&
                !isEquivalentText(candidate, fallbackTitle)
        } ?: bodyCandidates.firstOrNull { candidate ->
            !isEquivalentText(candidate, title)
        }

        return NotificationCapsuleExpandedContent(
            title = title,
            body = body,
            image = resolveNotificationCapsuleImageBitmap(context, sbn)
        )
    }

    private fun notificationCapsuleGroupedMessageBody(
        sources: List<StatusBarNotification>,
        latestSource: StatusBarNotification,
        latestTitle: String,
        fallbackTitle: String
    ): String? {
        val latestConversationKey = notificationCapsuleConversationKey(latestSource.notification)
            ?: latestTitle.takeUnless { title -> isEquivalentText(title, fallbackTitle) }
            ?: return null
        val lines = sources
            .flatMap(::notificationCapsuleMessageLines)
            .filter { line ->
                line.conversationKey?.let { key -> isEquivalentText(key, latestConversationKey) } == true
            }
            .filter { line ->
                !isEquivalentText(line.text, latestConversationKey) &&
                    !isEquivalentText(line.text, fallbackTitle)
            }
            .sortedWith(
                compareBy<NotificationCapsuleMessageLine>(
                    { it.timestampMs },
                    { it.sourcePostTimeMs },
                    { it.sourceKey },
                    { it.messageIndex }
                )
            )
        val uniqueLines = mutableListOf<NotificationCapsuleMessageLine>()
        val seen = mutableSetOf<String>()
        lines.forEach { line ->
            val key = "${line.timestampMs}\u0000${line.text}"
            if (seen.add(key)) {
                uniqueLines.add(line)
            }
        }
        val selectedLines = uniqueLines.takeLast(NOTIFICATION_CAPSULE_MAX_MESSAGE_LINES)
        if (selectedLines.size < 2) {
            return null
        }
        val latestLine = selectedLines.last()
        if (selectedLines.any { line -> !notificationCapsuleFitsSingleLine(line.text) }) {
            return latestLine.text
        }
        return selectedLines.joinToString("\n") { line -> line.text }
    }

    private fun notificationCapsuleMessageLines(
        sbn: StatusBarNotification
    ): List<NotificationCapsuleMessageLine> {
        val source = sbn.notification
        val sourceConversationKey = notificationCapsuleConversationKey(source)
        val messages = notificationCapsuleMessages(source)
        if (messages.isNotEmpty()) {
            return messages.mapIndexedNotNull { index, message ->
                val text = NotificationTextNormalizer.normalize(message.text) ?: return@mapIndexedNotNull null
                NotificationCapsuleMessageLine(
                    conversationKey = notificationCapsuleMessageSender(message) ?: sourceConversationKey,
                    text = text,
                    timestampMs = message.timestamp.takeIf { it > 0L }
                        ?: source.`when`.takeIf { it > 0L }
                        ?: sbn.postTime,
                    sourcePostTimeMs = sbn.postTime,
                    sourceKey = sbn.key,
                    messageIndex = index
                )
            }
        }

        val text = notificationCapsuleSingleLineText(source) ?: return emptyList()
        val conversationKey = sourceConversationKey ?: return emptyList()
        return listOf(
            NotificationCapsuleMessageLine(
                conversationKey = conversationKey,
                text = text,
                timestampMs = source.`when`.takeIf { it > 0L } ?: sbn.postTime,
                sourcePostTimeMs = sbn.postTime,
                sourceKey = sbn.key,
                messageIndex = 0
            )
        )
    }

    private fun notificationCapsuleMessageSender(
        message: Notification.MessagingStyle.Message
    ): String? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            NotificationTextNormalizer.normalize(message.senderPerson?.name)
        } else {
            @Suppress("DEPRECATION")
            NotificationTextNormalizer.normalize(message.sender)
        }
    }

    private fun notificationCapsuleConversationKey(notification: Notification): String? {
        latestNotificationCapsuleMessage(notification)
            ?.let(::notificationCapsuleMessageSender)
            ?.let { sender -> return sender }
        val extras = notification.extras ?: return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            NotificationTextNormalizer.normalize(
                extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)
            )?.let { return it }
        }
        return sequenceOf(
            extras.getCharSequence(Notification.EXTRA_TITLE),
            extras.getCharSequence(Notification.EXTRA_TITLE_BIG)
        ).mapNotNull(NotificationTextNormalizer::normalize)
            .firstOrNull()
    }

    private fun notificationCapsuleSingleLineText(notification: Notification): String? {
        val extras = notification.extras ?: return null
        return sequenceOf(
            extras.getCharSequence(Notification.EXTRA_TEXT),
            extras.getCharSequence(Notification.EXTRA_BIG_TEXT),
            extras.getCharSequence(Notification.EXTRA_SUB_TEXT),
            extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT),
            extras.getCharSequence(Notification.EXTRA_INFO_TEXT)
        ).mapNotNull(NotificationTextNormalizer::normalize)
            .firstOrNull()
    }

    private fun notificationCapsuleFitsSingleLine(text: String): Boolean {
        return notificationCapsuleGraphemeCount(text) <= NOTIFICATION_CAPSULE_SINGLE_LINE_GRAPHEME_LIMIT
    }

    private fun notificationCapsuleGraphemeCount(text: String): Int {
        val iterator = BreakIterator.getCharacterInstance(Locale.getDefault())
        iterator.setText(text)
        var count = 0
        while (iterator.next() != BreakIterator.DONE) {
            count += 1
        }
        return count
    }

    private fun resolveNotificationCapsuleImageBitmap(
        context: Context,
        sbn: StatusBarNotification
    ): Bitmap? {
        val source = sbn.notification
        val extras = source.extras
        sequenceOf(
            extras.get(Notification.EXTRA_PICTURE),
            extras.get(NOTIFICATION_EXTRA_PICTURE_ICON)
        ).forEach { value ->
            resolveNotificationBitmapValue(context, value)
                ?.let(::normalizeNotificationCapsuleImageBitmap)
                ?.let { return it }
        }
        return resolveSourceLargeIconBitmap(context, source)
            ?.let(::normalizeNotificationCapsuleImageBitmap)
    }

    private fun resolveNotificationBitmapValue(context: Context, value: Any?): Bitmap? {
        return when (value) {
            is Bitmap -> value
            is android.graphics.drawable.Icon -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    iconToBitmap(context, value)
                } else {
                    null
                }
            }
            is IconCompat -> runCatching {
                value.toIcon(context)
            }.getOrNull()?.let { iconToBitmap(context, it) }
            else -> null
        }
    }

    private fun normalizeNotificationCapsuleImageBitmap(bitmap: Bitmap): Bitmap? {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) {
            return null
        }
        val maxEdge = maxOf(bitmap.width, bitmap.height)
        if (maxEdge <= NOTIFICATION_CAPSULE_IMAGE_MAX_EDGE) {
            return bitmap
        }
        val scale = NOTIFICATION_CAPSULE_IMAGE_MAX_EDGE.toFloat() / maxEdge.toFloat()
        val width = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
        val height = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
        return runCatching {
            Bitmap.createScaledBitmap(bitmap, width, height, true)
        }.getOrNull()
    }

    private fun notifyNotificationCapsule(
        manager: NotificationManagerCompat,
        notificationId: Int,
        notification: Notification
    ) {
        runCatching {
            manager.notify(notificationId, notification)
        }.onSuccess {
            synchronized(stateLock) {
                notificationCapsuleIds.add(notificationId)
            }
        }.onFailure { error ->
            Log.e(TAG, "Failed to post notification capsule", error)
        }
    }

    private fun cancelStaleNotificationCapsules(
        context: Context,
        desiredIds: Set<Int>
    ) {
        val staleIds = synchronized(stateLock) {
            notificationCapsuleIds.toMutableSet()
        }
        staleIds.addAll(activeNotificationCapsuleIds(context))
        staleIds.removeAll(desiredIds)

        val manager = NotificationManagerCompat.from(context)
        staleIds.forEach { notificationId ->
            runCatching {
                manager.cancel(notificationId)
            }.onFailure { error ->
                Log.e(TAG, "Failed to cancel stale notification capsule", error)
            }
        }

        synchronized(stateLock) {
            notificationCapsuleIds.clear()
            notificationCapsuleIds.addAll(desiredIds)
        }
    }

    private fun activeNotificationCapsuleIds(context: Context): Set<Int> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return emptySet()
        }
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        return runCatching {
            notificationManager.activeNotifications
                .asSequence()
                .filter { sbn -> sbn.packageName == context.packageName }
                .filter { sbn ->
                    sbn.notification.channelId == MirrorNotificationChannel.NOTIFICATION_CAPSULE.id
                }
                .map { sbn -> sbn.id }
                .toSet()
        }.getOrDefault(emptySet())
    }

    private fun notificationCapsuleIdForPackage(packageName: String): Int {
        val id = mirrorIdForKey(
            "$NOTIFICATION_CAPSULE_KEY_PREFIX${packageName.lowercase(Locale.ROOT)}"
        )
        return if (id == NOTIFICATION_CAPSULE_ID) {
            NOTIFICATION_CAPSULE_ID + 1
        } else {
            id
        }
    }

    private fun notificationCapsuleClearPendingIntent(
        context: Context,
        notificationId: Int,
        sourceKeys: List<String>
    ): PendingIntent {
        val normalizedSourceKeys = sourceKeys
            .map { key -> key.trim() }
            .filter { key -> key.isNotBlank() }
        val intent = Intent(context, NotificationCapsuleActionReceiver::class.java).apply {
            action = NotificationCapsuleActionReceiver.ACTION_CLEAR_NOTIFICATION_KEYS
            putStringArrayListExtra(
                NotificationCapsuleActionReceiver.EXTRA_NOTIFICATION_KEYS,
                ArrayList(normalizedSourceKeys)
            )
        }
        return PendingIntent.getBroadcast(
            context,
            mirrorIdForKey("$NOTIFICATION_CAPSULE_KEY_PREFIX$notificationId:clear"),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun notificationCapsuleSourceContentIntent(
        sources: List<StatusBarNotification>
    ): PendingIntent? {
        return sources
            .sortedByDescending { sbn -> notificationCapsuleRecencyTime(sbn) }
            .firstNotNullOfOrNull { sbn -> sbn.notification.contentIntent }
    }

    private fun buildNotificationCapsuleClearAction(
        context: Context,
        notificationId: Int,
        pendingIntent: PendingIntent
    ): NotificationCompat.Action {
        return NotificationCompat.Action.Builder(
            IconCompat.createWithResource(context, R.drawable.ic_clear_24),
            notificationCapsuleClearActionText(context),
            pendingIntent
        ).addExtras(
            Bundle().apply {
                putString(
                    NOWBAR_EXTRA_ACTION_ID,
                    "$NOTIFICATION_CAPSULE_CLEAR_ACTION_ID:$notificationId"
                )
                putString(NOWBAR_EXTRA_ACTION_SEMANTIC, NOWBAR_ACTION_SEMANTIC_DELETE)
            }
        ).build()
    }

    private fun buildNotificationCapsuleDeleteExtras(
        pendingIntent: PendingIntent
    ): Bundle {
        return Bundle().apply {
            putInt(SAMSUNG_EXTRA_ACTION_TYPE, 1)
            putInt(SAMSUNG_EXTRA_ACTION_PRIMARY_SET, 0)
            putParcelable(NOWBAR_EXTRA_DELETE_INTENT, pendingIntent)
            putBoolean(NOWBAR_EXTRA_DISMISSIBLE, true)
        }
    }

    private fun buildNotificationCapsuleNotification(
        context: Context,
        title: String,
        description: String,
        expandedTitle: String = title,
        expandedDescription: String = description,
        expandedImage: Bitmap? = null,
        postTime: Long,
        notificationId: Int,
        smallIcon: IconCompat,
        largeIcon: Bitmap?,
        contentIntent: PendingIntent? = null,
        clearSourceKeys: List<String>,
        showClearAction: Boolean
    ): Notification {
        val builder = NotificationCompat.Builder(
            context,
            MirrorNotificationChannel.NOTIFICATION_CAPSULE.id
        )
            .setContentTitle(title)
            .setContentText(description)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setDefaults(0)
            .setOngoing(true)
            .setAutoCancel(false)
            .setWhen(postTime)
            .setShowWhen(false)
            .setColor(NOTIFICATION_CAPSULE_CHIP_COLOR)
            .setCategory(Notification.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setSortKey(NOWBAR_SORT_KEY_NOTIFICATION)
            .setRequestPromotedOngoing(true)
            .setSmallIcon(smallIcon)

        largeIcon?.let(builder::setLargeIcon)
        (contentIntent ?: notificationCapsuleContentIntent(context, notificationId))
            ?.let(builder::setContentIntent)

        if (description.isNotBlank()) {
            builder.setStyle(NotificationCompat.BigTextStyle().bigText(description))
        }
        val expandedRightIcon = expandedImage?.let { image ->
            runCatching { IconCompat.createWithBitmap(image) }.getOrNull()
        }
        val clearPendingIntent = if (clearSourceKeys.isNotEmpty()) {
            notificationCapsuleClearPendingIntent(context, notificationId, clearSourceKeys)
        } else {
            null
        }
        if (showClearAction) {
            clearPendingIntent?.let { pendingIntent ->
                builder.addAction(
                    buildNotificationCapsuleClearAction(
                        context = context,
                        notificationId = notificationId,
                        pendingIntent = pendingIntent
                    )
                )
            }
        }

        @Suppress("DEPRECATION")
        val bridgeSource = Notification().apply {
            color = NOTIFICATION_CAPSULE_CHIP_COLOR
            extras = Bundle()
        }
        SamsungLiveUpdateReparser(context).applyNowBarBridge(
            builder = builder,
            source = bridgeSource,
            sourcePackageName = context.packageName,
            primaryText = expandedTitle,
            secondaryText = expandedDescription,
            nowBarPrimaryText = title,
            nowBarSecondaryText = description,
            chipText = title,
            chipIcon = smallIcon,
            nowBarIcon = smallIcon,
            rightIcon = expandedRightIcon,
            suppressSourceRemoteViews = true,
            suppressSourceNowBarRemoteView = true,
            hasProgress = false,
            progressValue = 0,
            progressMax = 0,
            showSecondaryInNowBar = description.isNotBlank(),
            disableNowBarRemoteView = true,
            reuseNotificationRemoteViews = false,
            lockscreenOnly = true
        )
        clearPendingIntent?.let { pendingIntent ->
            builder.setDeleteIntent(pendingIntent)
            builder.addExtras(buildNotificationCapsuleDeleteExtras(pendingIntent))
        }

        return SamsungOneUi7NowBarCompat.markEligible(builder.build())
    }

    // Tapping the charging capsule opens the system's main Battery
    // settings page (Settings > Battery), not the app (owner
    // requests, rounds 52-53). On One UI that page is Device Care's
    // BatteryActivity — identified from a device activity dump; it
    // is used only when it resolves AND is exported, since a
    // non-exported system page would silently refuse the tap.
    // Otherwise fall back to POWER_USAGE_SUMMARY (which lands on
    // the battery *activity* sub-page), then the battery-saver page,
    // then the app itself, so the tap never dead-ends.
    private fun chargingInfoContentIntent(context: Context): PendingIntent? {
        val samsungBatteryIntent = Intent().apply {
            component = ComponentName(
                SAMSUNG_DEVICE_CARE_PACKAGE,
                SAMSUNG_BATTERY_SETTINGS_ACTIVITY
            )
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val samsungBatteryUsable = runCatching {
            context.packageManager.resolveActivity(samsungBatteryIntent, 0)
                ?.activityInfo?.exported == true
        }.getOrDefault(false)
        val batteryPageIntent = Intent(Intent.ACTION_POWER_USAGE_SUMMARY).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val saverIntent = Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val targetIntent = when {
            samsungBatteryUsable -> samsungBatteryIntent
            batteryPageIntent.resolveActivity(context.packageManager) != null ->
                batteryPageIntent
            saverIntent.resolveActivity(context.packageManager) != null -> saverIntent
            else -> null
        } ?: return notificationCapsuleContentIntent(context, CHARGING_INFO_ID)
        return PendingIntent.getActivity(
            context,
            CHARGING_INFO_ID,
            targetIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun notificationCapsuleContentIntent(
        context: Context,
        notificationId: Int
    ): PendingIntent? {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: return null
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            context,
            notificationId,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun notificationCapsuleTitle(context: Context, count: Int): String {
        return when (appLocale(context)) {
            AppLocale.RU -> "$count ${russianNotificationWord(count)}"
            AppLocale.TR -> "$count bildirim"
            AppLocale.PT_BR -> if (count == 1) {
                "1 notificação"
            } else {
                "$count notificações"
            }
            AppLocale.ZH_HANS -> "$count 条通知"
            AppLocale.ZH_HANT -> "$count 則通知"
            AppLocale.KO -> "알림 ${count}개"
            AppLocale.VI -> "$count thông báo"
            AppLocale.EN -> if (count == 1) {
                "1 notification"
            } else {
                "$count notifications"
            }
        }
    }

    private fun notificationCapsuleAppLabel(context: Context, packageName: String): String {
        val normalizedPackageName = packageName.trim()
        val packageLabel = runCatching {
            val appInfo = context.packageManager.getApplicationInfo(normalizedPackageName, 0)
            context.packageManager.getApplicationLabel(appInfo)
                ?.toString()
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        }.getOrNull()
        if (!packageLabel.isNullOrBlank() &&
            !packageLabel.equals(normalizedPackageName, ignoreCase = true)
        ) {
            return packageLabel
        }
        return packageLabel ?: normalizedPackageName.ifBlank {
            notificationCapsuleSystemLabel(context)
        }
    }

    private fun isPrivacyRedactedNotification(
        source: Notification,
        parserDictionary: LiveParserDictionary
    ): Boolean {
        val contentTexts = collectNotificationContentTexts(source)
        if (contentTexts.isEmpty()) {
            return false
        }
        val placeholders = parserDictionary.privacyRedactionPlaceholders
            .ifEmpty { FALLBACK_PRIVACY_REDACTION_PLACEHOLDERS }

        return contentTexts.any { text ->
            isPrivacyRedactionPlaceholder(text, placeholders)
        }
    }

    private fun collectNotificationContentTexts(source: Notification): List<String> {
        val extras = source.extras
        val parts = mutableListOf<String>()

        fun add(value: CharSequence?) {
            val text = value?.toString()?.trim().orEmpty()
            if (text.isNotBlank()) {
                parts.add(text)
            }
        }

        add(extras.getCharSequence(Notification.EXTRA_TEXT))
        add(extras.getCharSequence(Notification.EXTRA_BIG_TEXT))
        add(extras.getCharSequence(Notification.EXTRA_SUB_TEXT))
        add(extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT))
        add(extras.getCharSequence(Notification.EXTRA_INFO_TEXT))
        extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.forEach(::add)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            @Suppress("DEPRECATION")
            extras.getParcelableArray(Notification.EXTRA_MESSAGES)
                ?.let(Notification.MessagingStyle.Message::getMessagesFromBundleArray)
                ?.mapNotNull { it.text }
                ?.forEach(::add)
        }

        return parts.distinct()
    }

    private fun isPrivacyRedactionPlaceholder(text: String, placeholders: Set<String>): Boolean {
        val normalized = text
            .trim()
            .lowercase(Locale.ROOT)
            .replace(Regex("\\s+"), " ")

        return placeholders.any { placeholder ->
            val normalizedPlaceholder = placeholder
                .trim()
                .lowercase(Locale.ROOT)
                .replace(Regex("\\s+"), " ")
            normalizedPlaceholder.isNotBlank() &&
                    (normalized == normalizedPlaceholder ||
                            normalized.contains(normalizedPlaceholder))
        }
    }

    private fun hiddenSamsungBridgeTexts(): SamsungBridgeTexts {
        return SamsungBridgeTexts(
            shouldClearContentText = false,
            secondaryText = "",
            chipText = LOCKSCREEN_CONTENT_HIDDEN_TEXT,
            nowBarPrimaryText = LOCKSCREEN_CONTENT_HIDDEN_TEXT,
            nowBarSecondaryText = null,
            showSecondaryInNowBar = false,
            preferCompactNowBarRemoteView = false,
            disableNowBarRemoteView = true,
            disableMiniRemoteView = false,
            showMiniIcon = true,
            showSmallIcon = true,
            allowNowBarProgress = false,
            keepCollapsedRemoteView = false,
            preferExpandedRemoteBody = false,
            reuseNotificationRemoteViews = false
        )
    }

    /**
     * Round 650: the lock pill/card surface exists only
     * while the keyguard is actually showing.
     * isDeviceLocked is credential state and can stay
     * true after the keyguard is dismissed (Smart Lock /
     * trusted state), which leaked the Round 649 lock
     * palette and neutral ranking onto the standby card
     * and shade. Privacy redaction below keeps the
     * stricter device-locked reading.
     */
    internal fun lockSurfaceShowing(
        isKeyguardLocked: Boolean,
        isDeviceLocked: Boolean
    ): Boolean = isKeyguardLocked

    internal fun isKeyguardShowing(context: Context): Boolean {
        val keyguardManager =
            context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
                ?: return false
        return lockSurfaceShowing(
            isKeyguardLocked = keyguardManager.isKeyguardLocked,
            isDeviceLocked = if (
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
            ) {
                keyguardManager.isDeviceLocked
            } else {
                false
            }
        )
    }

    private fun isDeviceShowingLockscreen(context: Context): Boolean {
        val keyguardManager =
            context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
                ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            keyguardManager.isDeviceLocked || keyguardManager.isKeyguardLocked
        } else {
            keyguardManager.isKeyguardLocked
        }
    }

    private fun buildMirroredNotification(
        context: Context,
        sbn: StatusBarNotification,
        appPresentationOverride: AppPresentationOverride,
        mirrorChannel: MirrorNotificationChannel,
        progressOverride: ProgressOverride?,
        otpOverride: OtpMatch?,
        smartShortTextOverride: String?,
        compactCodeOverride: String? = null,
        smartRuleId: String? = null,
        requestPromoted: Boolean,
        otpShortTextOverride: String? = null,
        samsungBridge: SamsungBridgeContext = SamsungBridgeContext.disabled(
            sourceHasNativeProgress = false
        ),
        allowNavigationIconHeuristics: Boolean = true,
        preferMediaControls: Boolean = false,
        mediaPlaybackIsPlaying: Boolean? = null,
        titleOverride: String? = null,
        textOverride: String? = null,
        largeIconOverride: Bitmap? = null,
        preferSmartShortTextAsPrimary: Boolean = false,
        callMirrorActive: Boolean = false,
        callChronometerStartWallClockMs: Long? = null
    ): Notification {
        val runtimePrefs = ConverterPrefs(context)
        val parserDictionary = LiveParserDictionaryLoader.get(context, runtimePrefs)
        val source = sbn.notification
        val samsungReparse = samsungBridge.reparsePayload
        val sourceSmallIcon = resolveSourceSmallIcon(context, sbn)
        val appIconAssets = resolveAppIconAssets(context, sbn.packageName)
        val appSmallIcon = appIconAssets?.smallIcon
        val samsungSmallIcon = samsungReparse?.icon
        val samsungLargeIcon = samsungReparse?.largeIconBitmap
        val remoteDrawableAssets = resolveRemoteDrawableAssets(context, sbn)
        val sourcePackageNameLower = sbn.packageName.lowercase(Locale.ROOT)
        val isTwoGisPackage = sourcePackageNameLower == TWO_GIS_PACKAGE
        val isYandexMapsPackage = sourcePackageNameLower == YANDEX_MAPS_PACKAGE
        val isYangoMapsPackage = sourcePackageNameLower == YANGO_MAPS_PACKAGE
        val isYandexMapsLikePackage = isYandexMapsPackage || isYangoMapsPackage
        val isSamsungTwoGis =
            samsungBridge.enabled &&
                    samsungBridge.hasCustomRemoteCard &&
                    isTwoGisPackage
        val effectiveIconSource =
            if (DeviceProps.isSamsungOneUi7Android15() && appPresentationOverride.isDefault()) {
                NotificationIconSource.NOTIFICATION
            } else {
                appPresentationOverride.iconSource
            }
        val shouldTryNavigationArrowIcon =
            (effectiveIconSource == NotificationIconSource.NOTIFICATION ||
                    isTwoGisPackage ||
                    isYandexMapsLikePackage) &&
                    (smartRuleId == "navigation" ||
                            isTwoGisPackage ||
                            isYandexMapsLikePackage ||
                            (allowNavigationIconHeuristics &&
                                    isLikelyNavigationPackage(sbn.packageName, parserDictionary)))
        val navigationDrawable =
            if (shouldTryNavigationArrowIcon) {
                remoteDrawableAssets
            } else {
                null
            }
        val sourceLargeIcon = resolveSourceLargeIconBitmap(context, source)
        val preferredLargeIcon = when {
            largeIconOverride != null -> largeIconOverride
            shouldTryNavigationArrowIcon && !isYandexMapsLikePackage ->
                navigationDrawable?.bitmap ?: samsungLargeIcon ?: sourceLargeIcon
                    ?: appIconAssets?.largeIconBitmap
            else ->
                samsungLargeIcon ?: sourceLargeIcon ?: appIconAssets?.largeIconBitmap
        }
        val preferredPrimaryIcon = when (effectiveIconSource) {
            NotificationIconSource.NOTIFICATION -> when {
                shouldTryNavigationArrowIcon ->
                    navigationDrawable?.icon ?: sourceSmallIcon ?: samsungSmallIcon ?: appSmallIcon
                samsungBridge.hasCustomRemoteCard ->
                    samsungSmallIcon ?: sourceSmallIcon ?: appSmallIcon
                else ->
                    sourceSmallIcon ?: samsungSmallIcon ?: appSmallIcon
            }
            NotificationIconSource.APP ->
                appSmallIcon ?: sourceSmallIcon ?: samsungSmallIcon
        }
        val preferredChipIcon = when {
            isYandexMapsLikePackage ->
                navigationDrawable?.icon ?: samsungSmallIcon ?: sourceSmallIcon ?: appSmallIcon
            shouldTryNavigationArrowIcon ->
                navigationDrawable?.icon ?: sourceSmallIcon ?: samsungSmallIcon ?: appSmallIcon
            samsungBridge.hasCustomRemoteCard ->
                samsungSmallIcon ?: sourceSmallIcon ?: appSmallIcon
            else ->
                sourceSmallIcon ?: samsungSmallIcon ?: appSmallIcon
        }
        val nowBarRightIcon = if (samsungBridge.hasCustomRemoteCard && !isSamsungTwoGis) {
            null
        } else {
            if (isSamsungTwoGis) {
                navigationDrawable?.icon
                    ?: samsungReparse?.rightIcon
                    ?: remoteDrawableAssets?.icon
                    ?: preferredLargeIcon?.let { bitmap ->
                        runCatching { IconCompat.createWithBitmap(bitmap) }.getOrNull()
                    }
            } else {
                samsungReparse?.rightIcon
                    ?: remoteDrawableAssets?.icon
                    ?: preferredLargeIcon?.let { bitmap ->
                        runCatching { IconCompat.createWithBitmap(bitmap) }.getOrNull()
                    }
            }
        }
        val appName = resolveAppName(context, sbn.packageName)
        val allowRemoteViewTextFallback = shouldTryNavigationArrowIcon
        val sourceNotificationTitle = extractTitle(source, appName, allowRemoteViewTextFallback)
        val baseTitle = titleOverride?.takeIf { it.isNotBlank() }
            ?: if (smartRuleId == "vpn") {
                sourceNotificationTitle.takeIf { it.isNotBlank() }
                    ?: samsungReparse?.title?.takeIf { it.isNotBlank() }
                    ?: appName
            } else {
                samsungReparse?.title?.takeIf { it.isNotBlank() }
                    ?: sourceNotificationTitle
            }
        val sourceNotificationText = extractText(source, allowRemoteViewTextFallback)
        val baseText = textOverride?.takeIf { it.isNotBlank() }
            ?: if (smartRuleId == "vpn") {
                sourceNotificationText
                    .takeIf { !isGeneratedCallBodyFallback(it) }
                    ?: samsungReparse?.text?.takeIf { it.isNotBlank() }
                    ?: sourceNotificationText
            } else {
                samsungReparse?.text?.takeIf { it.isNotBlank() }
                    ?: sourceNotificationText
            }
        val nonSamsungTwoGisTextPair = if (
            !samsungBridge.enabled &&
            isTwoGisPackage
        ) {
            resolveTwoGisRemoteViewMiniTextPair(
                notification = source,
                displayTitle = baseTitle,
                displayText = baseText,
                parserDictionary = parserDictionary
            )
        } else {
            null
        }
        val title = nonSamsungTwoGisTextPair?.primaryText
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: baseTitle
        val text = nonSamsungTwoGisTextPair?.secondaryText
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: baseText
        val configuredDisplayTitle = if (appPresentationOverride.usesExplicitSources()) {
            when (appPresentationOverride.resolvedTitleSource()) {
                NotificationTitleSource.NOTIFICATION_TITLE -> title.ifBlank { appName }
                NotificationTitleSource.APP_TITLE -> appName.ifBlank { title }
            }
        } else {
            when (appPresentationOverride.compactTextSource) {
                CompactTextSource.TEXT -> text.ifBlank { title }
                CompactTextSource.TITLE -> title
            }
        }
        val configuredDisplayText = if (appPresentationOverride.usesExplicitSources()) {
            when (appPresentationOverride.resolvedContentSource()) {
                NotificationContentSource.NOTIFICATION_TEXT -> text.ifBlank { title }
                NotificationContentSource.NOTIFICATION_TITLE -> title.ifBlank { text }
            }
        } else if (
            appPresentationOverride.compactTextSource == CompactTextSource.TEXT &&
            title.isNotBlank() &&
            title != configuredDisplayTitle
        ) {
            title
        } else {
            text
        }
        val customDisplayText = if (preferMediaControls || callMirrorActive || otpOverride != null) null else
            NotificationTextFilters.renderTemplate(NotificationTextFilters.template(runtimePrefs.getNotificationTextFiltersRaw(), sbn.packageName), title, text, appName)
        var displayTitle = if (customDisplayText != null) customDisplayText else if (preferMediaControls) {
            title.takeIfMeaningfulMediaPlaybackText()
                ?: configuredDisplayTitle.takeIfMeaningfulMediaPlaybackText()
                ?: appName
        } else {
            configuredDisplayTitle
        }
        // Strip "$appName: " prefix from displayTitle (e.g. "Messenger: little mom" → "little mom")
        // This ensures Now Bar and Wear OS show only the sender name, not the app prefix.
        displayTitle = stripAppNamePrefix(displayTitle, appName)
        // Strip WhatsApp brand prefix from notification titles to reduce clutter on wearables.
        // Matches patterns like "WhatsApp: Name", "[WhatsApp] Name", "WhatsApp Name", etc.
        if (sourcePackageNameLower.contains("whatsapp")) {
            displayTitle = displayTitle
                .replace(Regex("^\\[?\\s*whatsapp\\s*]?\\s*[:\\-–—]?\\s*", RegexOption.IGNORE_CASE), "")
                .trim()
                .ifEmpty { displayTitle }
        }
        val displayText = if (preferMediaControls) {
            text.takeIfMeaningfulMediaPlaybackText()
                ?: configuredDisplayText.takeIfMeaningfulMediaPlaybackText()
                ?: ""
        } else {
            configuredDisplayText
        }
        val nativeInCallMirror = callMirrorActive && isNativeInCallNotification(sbn)
        val callMirrorBodyText = if (callMirrorActive) {
            resolveCallMirrorBodyText(
                notification = source,
                displayTitle = displayTitle,
                displayText = displayText,
                includeRemoteViewTexts = !nativeInCallMirror
            )
        } else {
            null
        }
        val samsungPolicyDisplayText = if (callMirrorActive) {
            val bodyText = callMirrorBodyText?.trim().orEmpty()
            when {
                bodyText.isNotEmpty() && !isEquivalentText(bodyText, displayTitle) -> bodyText
                !isGeneratedCallBodyFallback(displayText) -> displayText
                else -> ""
            }
        } else {
            displayText
        }
        val otpPresentationText = otpShortTextOverride ?: otpOverride?.code
        val contentTitle = otpPresentationText ?: displayTitle
        val contentText = if (otpOverride != null) {
            appName
        } else if (callMirrorBodyText != null) {
            callMirrorBodyText
        } else {
            displayText
        }
        val hideLockscreenContent = runtimePrefs.getHideLockscreenContentEnabled()
        val redactSamsungNowBarContent =
            hideLockscreenContent && isDeviceShowingLockscreen(context)
        val convertedNotificationSound =
            runtimePrefs.getConvertedNotificationSoundEnabled()
        val convertedNotificationVibration = runtimePrefs.getConvertedNotificationVibrationEnabled()
        val visibility = when {
            preferMediaControls &&
                    !runtimePrefs.getSmartMediaPlaybackShowOnLockScreen() ->
                NotificationCompat.VISIBILITY_SECRET

            hideLockscreenContent -> NotificationCompat.VISIBILITY_SECRET
            else -> NotificationCompat.VISIBILITY_PUBLIC
        }
        val useMediaActionSymbols = preferMediaControls &&
                runtimePrefs.getSmartMediaPlaybackUseSymbolsInPlayer()
        val compactPrimaryText = sequenceOf(
            otpShortTextOverride?.trim(),
            otpOverride?.code?.trim(),
            compactCodeOverride?.trim(),
            displayTitle.trim()
        ).firstOrNull { !it.isNullOrEmpty() } ?: displayTitle
        val aospCuttingEnabled = runtimePrefs.getAospCuttingEnabled()
        val aospCuttingLength = runtimePrefs.getAospCuttingLength()
        val hyperBridgeEnabled = runtimePrefs.getHyperBridgeEnabled()
        val smartLockscreenOnly = when (smartRuleId) {
            "weather" -> runtimePrefs.getSmartWeatherLockscreenOnly()
            "vpn" -> runtimePrefs.getSmartVpnLockscreenOnly()
            else -> false
        }
        val callChronometerStart = callChronometerStartWallClockMs
            ?.takeIf { callMirrorActive && it > 0L }
            ?.coerceAtMost(System.currentTimeMillis())
        val suppressCallNowBarRemoteView = callChronometerStart != null

        val sourceHasProgress = hasEffectiveProgress(sbn.packageName, source)
        val samsungProgressMax = samsungReparse?.progressMax ?: 0
        val samsungProgressValue = samsungReparse?.progressValue ?: 0
        val progressMax = when {
            sourceHasProgress -> source.extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0)
            progressOverride != null -> progressOverride.max
            else -> samsungProgressMax
        }
        val progressValue = when {
            sourceHasProgress -> source.extras.getInt(Notification.EXTRA_PROGRESS, 0)
            progressOverride != null -> progressOverride.value
            else -> samsungProgressValue
        }
        val indeterminate = when {
            sourceHasProgress ->
                source.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false)
            progressOverride != null -> false
            else -> false
        }
        val hasProgress = sourceHasProgress || progressOverride != null || samsungProgressMax > 0
        val suppressFrameworkProgressBody = isTwoGisPackage
        var resolvedProgressChipText: String? = null
        val customNotificationColor = appPresentationOverride.effectiveNotificationColorArgb()
        val sourceChipAccentColor = if (samsungBridge.enabled) {
            SamsungLiveUpdateReparser.resolveChipBackgroundColor(source)
        } else {
            progressColor
        }
        val builderAccentColor = customNotificationColor ?: sourceChipAccentColor
        val determinateProgressPercent = if (hasProgress && !indeterminate && progressMax > 0) {
            val safeMax = progressMax.coerceAtLeast(1)
            val safeProgress = progressValue.coerceIn(0, safeMax)
            ((safeProgress.toFloat() / safeMax.toFloat()) * 100f)
                .roundToInt()
                .coerceIn(0, 100)
        } else {
            null
        }
        val samsungRemoteViewMiniTextPair = if (isTwoGisPackage) {
            resolveTwoGisRemoteViewMiniTextPair(
                notification = source,
                displayTitle = displayTitle,
                displayText = displayText,
                parserDictionary = parserDictionary,
                preferInstructionPrimary = true
            )
        } else {
            null
        }
        val samsungTwoGisEtaDistanceText = if (isTwoGisPackage) {
            extractTwoGisEtaDistanceText(
                notification = source,
                displayTitle = displayTitle,
                displayText = displayText,
                parserDictionary = parserDictionary
            )
        } else {
            null
        }
        val samsungTwoGisMainTitleText = if (isTwoGisPackage) {
            samsungRemoteViewMiniTextPair?.primaryText
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: compactPrimaryText.trim().takeIf { it.isNotEmpty() }
        } else {
            null
        }
        val samsungTwoGisTurnDistanceText = if (isTwoGisPackage) {
            extractNavigationDistanceText(
                notification = source,
                fallbackTitle = displayTitle,
                parserDictionary = parserDictionary
            )
                ?: samsungRemoteViewMiniTextPair?.secondaryText
                    ?.trim()
                    ?.takeIf { candidate ->
                        candidate.isNotEmpty() &&
                                isNavigationDistanceText(candidate, parserDictionary)
                    }
        } else {
            null
        }
        val samsungTwoGisPrimaryText = if (isTwoGisPackage) {
            sequenceOf(
                samsungTwoGisTurnDistanceText?.trim()?.takeIf { it.isNotEmpty() },
                samsungTwoGisMainTitleText?.trim()?.takeIf { it.isNotEmpty() }
            ).firstOrNull { !it.isNullOrEmpty() }
        } else {
            null
        }
        val samsungTwoGisSecondaryTitleText = if (isTwoGisPackage) {
            samsungTwoGisMainTitleText
                ?.trim()
                ?.takeIf { title ->
                    title.isNotEmpty() &&
                            !isEquivalentText(title, samsungTwoGisPrimaryText.orEmpty())
                }
        } else {
            null
        }
        val samsungTwoGisVisibleSecondaryText = if (isTwoGisPackage) {
            composeTwoGisVisibleSecondaryText(
                leadingText = samsungTwoGisSecondaryTitleText,
                etaDistanceText = samsungTwoGisEtaDistanceText,
                fallbackText = displayText
            )
        } else {
            null
        }

        // FIX: Ép buộc sound URI và vibration tường minh cho notification
        // Android chặn âm thanh khi coi đây là "notification update", nên cần force
        val notificationSoundUri = android.media.RingtoneManager.getDefaultUri(
            android.media.RingtoneManager.TYPE_NOTIFICATION
        )
        
        // FIX: Chỉ alert mỗi lần có tin nhắn mới từ các ứng dụng nhắn tin
        // Các app khác (download, progress) vẫn giữ onlyAlertOnce = true để tránh spam
        val isChatApp = CHAT_APP_PACKAGES.contains(sourcePackageNameLower)
        
        // FIX: Chat apps MUST use ALERTS channel to get sound/vibration
        val effectiveChannel = if (isChatApp) {
            MirrorNotificationChannel.ALERTS
        } else {
            mirrorChannel
        }
        
        val builder = NotificationCompat.Builder(context, effectiveChannel.id)
            .setContentTitle(contentTitle)
            .setContentText(contentText)
            .setSubText(appName)
            .setOnlyAlertOnce(!isChatApp)  // FIX: Chat apps luôn phát âm thanh, apps khác chỉ 1 lần
            .setSilent(false)  // FIX: Đổi thành false để cho phép âm thanh
            .setDefaults(0)
            .setSound(notificationSoundUri)  // FIX: Ép buộc sound URI tường minh
            .setVibrate(longArrayOf(0, 200, 100, 200))  // FIX: Ép buộc vibration pattern
            .setOngoing(true)
            .setAutoCancel(true)
            .setWhen(callChronometerStart ?: resolveStableWhen(source, sbn.postTime))
            .setShowWhen(callChronometerStart != null)
            .setColor(builderAccentColor)
            .setCategory(
                if (callMirrorActive) {
                    Notification.CATEGORY_CALL
                } else if (hasProgress && !suppressFrameworkProgressBody) {
                    Notification.CATEGORY_PROGRESS
                } else {
                    Notification.CATEGORY_STATUS
                }
            )
            .setVisibility(visibility)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setSortKey(NOWBAR_SORT_KEY_MIRROR)
        var deterministicMessagingThreadKey: String? = null

        // When the user turns BOTH sound and vibration off in the app,
        // every mirror stays silent — chat apps included (round 61:
        // the old ALERTS-channel exemption meant the in-app toggles
        // did nothing for chat mirrors, which kept ringing anyway).
        // While either preference is on, the ALERTS channel's own
        // system settings govern chat alerting as before.
        if (!convertedNotificationSound && !convertedNotificationVibration) {
            builder.setSilent(true).setDefaults(0)
        } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            builder.setDefaults(
                (if (convertedNotificationSound) Notification.DEFAULT_SOUND else 0) or
                    (if (convertedNotificationVibration) Notification.DEFAULT_VIBRATE else 0)
            )
        }

        if (callChronometerStart != null) {
            builder.setUsesChronometer(true)
            builder.setChronometerCountDown(false)
        }

        applySmallIcon(context, builder, preferredPrimaryIcon)
        preferredLargeIcon?.let(builder::setLargeIcon)

        if (hideLockscreenContent && visibility == NotificationCompat.VISIBILITY_PRIVATE) {
            val publicBuilder = NotificationCompat.Builder(context, mirrorChannel.id)
                .setContentTitle(LOCKSCREEN_CONTENT_HIDDEN_TEXT)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setDefaults(0)
                .setOngoing(true)
                .setAutoCancel(true)
                .setWhen(resolveStableWhen(source, sbn.postTime))
                .setShowWhen(false)
                .setColor(builderAccentColor)
                .setCategory(Notification.CATEGORY_STATUS)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            applySmallIcon(context, publicBuilder, preferredPrimaryIcon)
            if (samsungBridge.enabled) {
                val hiddenTexts = hiddenSamsungBridgeTexts()
                SamsungNowBarApplier.apply(
                    context = context,
                    builder = publicBuilder,
                    source = source,
                    sourcePackageName = sbn.packageName,
                    primaryText = LOCKSCREEN_CONTENT_HIDDEN_TEXT,
                    texts = hiddenTexts,
                    chipIcon = preferredChipIcon,
                    nowBarIcon = preferredPrimaryIcon,
                    rightIcon = null,
                    suppressChipExpandedText = false,
                    suppressSourceRemoteViews = true,
                    suppressSourceNowBarRemoteView = true,
                    lockscreenOnly = smartLockscreenOnly,
                    hasProgress = false,
                    progressValue = 0,
                    progressMax = 0
                )
            }
            builder.setPublicVersion(publicBuilder.build())
        }

        if (requestPromoted) {
            builder.setRequestPromotedOngoing(true)
        }

        if (otpOverride != null) {
            builder.addAction(buildCopyOtpAction(context, sbn, otpOverride.code))
        }

        source.contentIntent?.let { sourceContentIntent ->
            val proxyIntent = Intent(context, MirrorContentIntentReceiver::class.java)
                .putExtra(MirrorContentIntentReceiver.EXTRA_SOURCE_KEY, sbn.key)
                .putExtra(
                    MirrorContentIntentReceiver.EXTRA_SOURCE_CONTENT_INTENT,
                    sourceContentIntent
                )
            val proxyPendingIntent = PendingIntent.getBroadcast(
                context,
                mirrorIdForKey(sbn.key),
                proxyIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.setContentIntent(proxyPendingIntent)
        }
        copySourceActions(
            context = context,
            source = source,
            builder = builder,
            maxActions = if (otpOverride != null) {
                MAX_MIRRORED_ACTIONS - 1
            } else {
                MAX_MIRRORED_ACTIONS
            },
            preferMediaControls = preferMediaControls,
            mediaPlaybackIsPlaying = mediaPlaybackIsPlaying,
            useMediaActionSymbols = useMediaActionSymbols,
            progressSourceKey = if (hasProgress) sbn.key else null
        )

        if (hasProgress) {
            if (indeterminate || progressMax <= 0) {
                if (!suppressFrameworkProgressBody) {
                    builder.setProgress(0, 0, true)
                    builder.setStyle(
                        NotificationCompat.ProgressStyle()
                            .setProgressIndeterminate(true)
                            .setStyledByProgress(true)
                    )
                } else {
                    builder.setStyle(NotificationCompat.BigTextStyle().bigText(text))
                }
            } else {
                val safeMax = progressMax.coerceAtLeast(1)
                val safeProgress = progressValue.coerceIn(0, safeMax)
                val percent = determinateProgressPercent ?: 0

                if (!suppressFrameworkProgressBody) {
                    builder.setProgress(safeMax, safeProgress, false)
                    builder.setStyle(
                        NotificationCompat.ProgressStyle()
                            .setProgress(percent)
                            .setStyledByProgress(true)
                    )
                } else {
                    builder.setStyle(NotificationCompat.BigTextStyle().bigText(text))
                }
                resolvedProgressChipText = if (sourcePackageNameLower == TWO_GIS_PACKAGE) {
                    samsungTwoGisTurnDistanceText?.trim()?.takeIf { it.isNotEmpty() }
                        ?: smartShortTextOverride?.trim()?.takeIf { it.isNotEmpty() }
                        ?: samsungRemoteViewMiniTextPair?.secondaryText?.trim()
                            ?.takeIf { it.isNotEmpty() }
                        ?: samsungRemoteViewMiniTextPair?.primaryText?.trim()
                            ?.takeIf { it.isNotEmpty() }
                        ?: smartShortTextOverride
                        ?: "$percent%"
                } else {
                    smartShortTextOverride ?: "$percent%"
                }
                val progressShortText = if (preferMediaControls) {
                    smartShortTextOverride.takeIfMeaningfulMediaPlaybackText()
                        ?: displayTitle.takeIfMeaningfulMediaPlaybackText()
                        ?: displayText.takeIfMeaningfulMediaPlaybackText()
                        ?: appName
                } else {
                    resolvedProgressChipText ?: smartShortTextOverride ?: "$percent%"
                }
                builder.setShortCriticalText(
                    limitIslandText(
                        progressShortText,
                        aospCuttingEnabled,
                        aospCuttingLength
                    )
                )
            }
        } else if (otpOverride != null) {
            builder.setStyle(
                NotificationCompat.BigTextStyle()
                    .setBigContentTitle(contentTitle)
                    .bigText(text)
            )
            builder.setShortCriticalText(
                limitIslandText(
                    otpPresentationText ?: otpOverride.code,
                    aospCuttingEnabled,
                    aospCuttingLength
                )
            )
        } else {
            val sourceMessages = rawNotificationMessages(source)
            val isVerifiedMessagingNotification =
                source.category == Notification.CATEGORY_MESSAGE ||
                        source.actions?.any { action ->
                            action.actionIntent != null && !action.remoteInputs.isNullOrEmpty()
                        } == true

            if (sourceMessages.isNotEmpty() && isVerifiedMessagingNotification) {
                // ── PRIMARY PATH: Source notification has valid MessagingStyle messages ──
                // Works perfectly for WhatsApp and any app following Android MessagingStyle spec.
                // Robust Title Extraction: never let the app label become the
                // conversation title / threadKey (see resolveRobustConversationTitle).
                val conversationTitle = resolveRobustConversationTitle(source, appName)
                    ?: displayTitle.trim().takeIf {
                        it.isNotBlank() && !it.equals(appName, ignoreCase = true)
                    }
                val threadKey = buildThreadKey(sbn.packageName, conversationTitle)
                deterministicMessagingThreadKey = threadKey
                val selfDisplayName = selfDisplayNameFromNotification(source)
                val renderedMessages = cacheRawNotificationMessages(
                    threadKey = threadKey,
                    source = source,
                    selfDisplayName = selfDisplayName
                )
                val fallback: CharSequence = text.trim().takeIf { it.isNotBlank() }
                    ?: displayText.trim().takeIf { it.isNotBlank() }
                    ?: source.tickerText?.toString()?.trim()?.takeIf { it.isNotBlank() }
                    ?: "New message"
                val extractedStyle = NotificationCompat.MessagingStyle
                    .extractMessagingStyleFromNotification(source)
                builder.setStyle(
                    buildMergedWearMessagingStyle(
                        threadKey = threadKey,
                        extractedStyle = extractedStyle,
                        conversationTitle = conversationTitle,
                        selfDisplayName = selfDisplayName,
                        fallbackMessages = renderedMessages,
                        fallbackText = fallback,
                        appName = appName
                    )
                )
                builder.setGroup(threadKey)
                builder.setSortKey(threadKey)
                builder.setOnlyAlertOnce(true)

                synchronized(stateLock) {
                    sourceSnapshotsByMirrorKey[sbn.key] = sbn
                    threadKeysByMirrorKey[sbn.key] = threadKey
                }

                addReplyActionIfNotAlreadyCopied(
                    source = source,
                    builder = builder,
                    mirrorKey = sbn.key,
                    context = context
                )
                addPlainActionsIfNotAlreadyCopied(
                    source = source,
                    builder = builder,
                    mirrorKey = sbn.key,
                    context = context
                )
            } else {
                // ── FALLBACK PATH: Source has no raw MessagingStyle messages ──
                // This happens when Messenger/Zalo update their notification after
                // a reply using BigTextStyle or other non-MessagingStyle formats,
                // causing extractMessagingStyleFromNotification() to return null
                // and rawNotificationMessages() to return empty.
                //
                // RESCUE STRATEGY: Before falling back to plain BigTextStyle,
                // check if ChatHistoryStore has cached chat history for this thread.
                // If history exists, we CONSTRUCT a fresh MessagingStyle from the
                // cached messages + the current notification's text content,
                // preserving the chat bubble UI on Wear OS.

                // Robust Title Extraction (regression fix): the old chain fell
                // through to displayTitle, which for Messenger/Zalo fallback
                // updates resolved to the APP LABEL ("Messenger"), so every 1:1
                // chat collided into the same threadKey
                // (e.g. "com.facebook.orca_Messenger") and the Wear OS header
                // showed the app name instead of the sender.
                // Priority: EXTRA_CONVERSATION_TITLE → EXTRA_TITLE → Person
                // names in EXTRA_MESSAGES; the app label is rejected everywhere.
                val conversationTitle = resolveRobustConversationTitle(source, appName)
                    ?: displayTitle.trim().takeIf {
                        it.isNotBlank() && !it.equals(appName, ignoreCase = true)
                    }
                val threadKey = buildThreadKey(sbn.packageName, conversationTitle)
                val cachedHistory = ChatHistoryStore.getMessages(threadKey)
                val isChatApp = CHAT_APP_PACKAGES.contains(sbn.packageName)
                    || sbn.packageName in DISCORD_PACKAGES

                if (cachedHistory.isNotEmpty() && isChatApp) {
                    // ── RESCUE: Reconstruct MessagingStyle from cache ──
                    // Messenger/Zalo broke the MessagingStyle, but we have
                    // cached chat history from previous valid notifications.
                    // Build a synthetic MessagingStyle to keep chat bubbles alive.
                    deterministicMessagingThreadKey = threadKey

                    val selfDisplayName = selfDisplayNameFromNotification(source)

                    // Extract the latest text from the current notification's EXTRA_TEXT
                    // to create a new remote message representing the latest update.
                    val currentText = source.extras.getCharSequence(Notification.EXTRA_TEXT)
                        ?.toString()?.trim()
                        ?.takeIf { it.isNotBlank() }
                        ?: text.trim().takeIf { it.isNotBlank() }
                        ?: displayText.trim().takeIf { it.isNotBlank() }
                        ?: source.tickerText?.toString()?.trim()?.takeIf { it.isNotBlank() }

                    // Determine a sender name for the new remote-message Person.
                    // For 1:1 chats this MUST be the conversationTitle (the
                    // sender's display name) so the Wear OS bubble shows
                    // "little mom" / "Nguyễn Văn A" instead of "Messenger".
                    // NEVER fall back to the app label anymore — prefer the
                    // last known remote sender from cached history, then a
                    // neutral "Unknown".
                    val remoteSenderName = conversationTitle?.toString()?.trim()
                        ?.takeIf { it.isNotBlank() && !it.equals(appName, ignoreCase = true) }
                        ?: cachedHistory.lastOrNull { snapshot ->
                            !snapshot.isMe && !snapshot.senderName.isNullOrBlank()
                        }?.senderName?.trim()?.takeIf { it.isNotBlank() }
                        ?: "Unknown"

                    // If we have a new text that isn't a sent-confirmation echo and
                    // doesn't duplicate what's already in cache, add it as a new
                    // incoming message from the remote sender.
                    if (currentText != null &&
                        !isSentConfirmationText(currentText) &&
                        !isSelfSender(currentText, selfDisplayName)
                    ) {
                        val isDuplicate = cachedHistory.any { existing ->
                            existing.text.toString().trim() == currentText &&
                                kotlin.math.abs(existing.timestampMs - System.currentTimeMillis()) < LOCAL_ECHO_DUPLICATE_WINDOW_MS
                        }
                        if (!isDuplicate) {
                        ChatHistoryStore.upsertSourceMessages(
                            threadKey,
                            listOf(
                                ChatHistoryStore.ChatMessageSnapshot(
                                    text = currentText,
                                    timestampMs = System.currentTimeMillis(),
                                    senderName = remoteSenderName,
                                    senderKey = deterministicSenderKey(threadKey, remoteSenderName),
                                    isMe = false
                                )
                            )
                        )
                        }
                    }

                    val fallback: CharSequence = currentText
                        ?: text.trim().takeIf { it.isNotBlank() }
                        ?: "New message"

                    // Build a fresh MessagingStyle from cache (extractedStyle = null
                    // since the source notification no longer has a valid MessagingStyle).
                    builder.setStyle(
                        buildMergedWearMessagingStyle(
                            threadKey = threadKey,
                            extractedStyle = null,
                            conversationTitle = conversationTitle,
                            selfDisplayName = selfDisplayName,
                            fallbackMessages = ChatHistoryStore.getMessages(threadKey),
                            fallbackText = fallback,
                            appName = appName
                        )
                    )
                    builder.setGroup(threadKey)
                    builder.setSortKey(threadKey)
                    builder.setOnlyAlertOnce(true)

                    synchronized(stateLock) {
                        sourceSnapshotsByMirrorKey[sbn.key] = sbn
                        threadKeysByMirrorKey[sbn.key] = threadKey
                    }

                    addReplyActionIfNotAlreadyCopied(
                        source = source,
                        builder = builder,
                        mirrorKey = sbn.key,
                        context = context
                    )
                    addPlainActionsIfNotAlreadyCopied(
                        source = source,
                        builder = builder,
                        mirrorKey = sbn.key,
                        context = context
                    )
                } else {
                    // ── TRUE FALLBACK: No cache, no MessagingStyle ──
                    // No chat history exists → this is genuinely a non-chat notification
                    // or a first-time notification. Use BigTextStyle as before.
                    //
                    // IMPORTANT: Do NOT blindly copy all source extras with
                    // builder.addExtras(source.extras) — that copies EXTRA_TITLE,
                    // EXTRA_TEXT, EXTRA_BIG_TEXT etc. which then conflict with the
                    // values we explicitly set below, causing WearOS to display
                    // the title duplicated in the body.
                    // Instead, selectively copy non-content extras that may carry
                    // useful metadata (icons, people, etc.) without overriding
                    // the title/text fields we control.
                    val safeExtras = Bundle(source.extras)
                    safeExtras.remove(Notification.EXTRA_TITLE)
                    safeExtras.remove(Notification.EXTRA_TITLE_BIG)
                    safeExtras.remove(Notification.EXTRA_TEXT)
                    safeExtras.remove(Notification.EXTRA_BIG_TEXT)
                    safeExtras.remove(Notification.EXTRA_SUB_TEXT)
                    safeExtras.remove(Notification.EXTRA_SUMMARY_TEXT)
                    safeExtras.remove(Notification.EXTRA_INFO_TEXT)
                    safeExtras.remove(Notification.EXTRA_CONVERSATION_TITLE)
                    builder.addExtras(safeExtras)

                    // ── FIX: Extract the Text (body) from source.extras with correct
                    // priority so Wear OS never duplicates the Title as the body.
                    // Priority: EXTRA_BIG_TEXT → EXTRA_TEXT → EXTRA_SUB_TEXT → EXTRA_SUMMARY_TEXT
                    // Then fall back to ticker, hiddenMsgText, or collectNotificationText.
                    // CRITICAL: NEVER fall back to title/contentTitle to avoid duplication.
                    val extractedWearText: String? = run {
                        val extras = source.extras
                        // 1. EXTRA_BIG_TEXT (expanded body)
                        extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
                            ?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { return@run it }
                        // 2. EXTRA_TEXT (standard body)
                        extras.getCharSequence(Notification.EXTRA_TEXT)
                            ?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { return@run it }
                        // 3. EXTRA_SUB_TEXT
                        extras.getCharSequence(Notification.EXTRA_SUB_TEXT)
                            ?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { return@run it }
                        // 4. EXTRA_SUMMARY_TEXT
                        extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)
                            ?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { return@run it }
                        // 5. Hidden messaging-style text fragments
                        val hiddenMsgText = sourceMessages
                            .mapNotNull { message -> message.text?.toString()?.trim() }
                            .filter { it.isNotEmpty() }
                            .joinToString("\n")
                            .takeIf { it.isNotEmpty() }
                        if (hiddenMsgText != null) return@run hiddenMsgText
                        // 6. Ticker text
                        source.tickerText?.toString()?.trim()
                            ?.takeIf { it.length > 1 }?.let { return@run it }
                        // 7. collectNotificationText (remote view fallback)
                        collectNotificationText(
                            notification = source,
                            fallbackTitle = "",
                            includeRemoteViewTexts = true
                        ).trim().takeIf { it.length > 1 }
                    }

                    // Set contentTitle explicitly so WearOS header shows the
                    // correct title and BigTextStyle.setBigContentTitle matches.
                    builder.setContentTitle(contentTitle)
                    // Set contentText and BigTextStyle for Wear OS.
                    // If extractedWearText is null/empty, set contentText to null
                    // to avoid repeating the title. NEVER use title as fallback.
                    builder.setContentText(extractedWearText)
                    if (!extractedWearText.isNullOrEmpty()) {
                        builder.setStyle(
                            NotificationCompat.BigTextStyle()
                                .setBigContentTitle(contentTitle)
                                .bigText(extractedWearText)
                        )
                    }

                    // Add reply action even in true fallback path for inline reply support
                    addReplyActionIfNotAlreadyCopied(
                        source = source,
                        builder = builder,
                        mirrorKey = sbn.key,
                        context = context
                    )
                    addPlainActionsIfNotAlreadyCopied(
                        source = source,
                        builder = builder,
                        mirrorKey = sbn.key,
                        context = context
                    )
                }
            }
        }
        if (smartShortTextOverride != null && !hasProgress && smartRuleId != "vpn") {
            if (!preferSmartShortTextAsPrimary) {
                builder.setContentText(smartShortTextOverride)
            }
        }
        if (callChronometerStart != null && !hasProgress) {
            builder.setShortCriticalText(
                limitIslandText(
                    formatMillisecondsAsClock(System.currentTimeMillis() - callChronometerStart),
                    aospCuttingEnabled,
                    aospCuttingLength
                )
            )
        }
        if (smartShortTextOverride != null && !hasProgress) {
            builder.setShortCriticalText(
                limitIslandText(
                    smartShortTextOverride,
                    aospCuttingEnabled,
                    aospCuttingLength
                )
            )
        }

        if (isTwoGisPackage) {
            val bodyTitle = samsungTwoGisPrimaryText
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: compactPrimaryText.trim()
            val bodySubtitle = samsungTwoGisSecondaryTitleText
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
            val bodyBottomText = samsungTwoGisVisibleSecondaryText
                ?.trim()
                ?.takeIf { it.isNotEmpty() }

            builder.setContentTitle(bodyTitle)
            if (bodyBottomText != null) {
                builder.setContentText(bodyBottomText)
            }

            val bodyBigText = sequenceOf(
                bodySubtitle?.takeIf { subtitle ->
                    bodyBottomText == null || !bodyBottomText.startsWith(subtitle)
                },
                bodyBottomText
            ).filterNotNull()
                .distinct()
                .joinToString(separator = "\n")
                .trim()
                .ifBlank { null }

            if (bodyBigText != null) {
                builder.setStyle(NotificationCompat.BigTextStyle().bigText(bodyBigText))
            }
        }

        if (samsungBridge.enabled) {
            val samsungTexts = if (redactSamsungNowBarContent) {
                hiddenSamsungBridgeTexts()
            } else {
                SamsungBridgeContentPolicy.resolve(
                    sourcePackageName = sbn.packageName,
                    hasCustomRemoteCard = samsungBridge.hasCustomRemoteCard,
                    hasProgress = hasProgress,
                    smartRuleId = smartRuleId,
                    smartShortTextOverride = smartShortTextOverride,
                    displayText = samsungPolicyDisplayText,
                    compactPrimaryText = compactPrimaryText,
                    resolvedProgressChipText = resolvedProgressChipText,
                    otpShortTextOverride = otpShortTextOverride,
                    otpCode = otpOverride?.code,
                    compactCodeOverride = compactCodeOverride,
                    samsungReparseChipText = samsungReparse?.chipText,
                    remoteViewMiniTextPair = samsungRemoteViewMiniTextPair,
                    twoGisPrimaryText = samsungTwoGisPrimaryText,
                    twoGisEtaDistanceText = samsungTwoGisEtaDistanceText,
                    twoGisVisibleSecondaryText = samsungTwoGisVisibleSecondaryText,
                    preferSmartShortTextAsPrimary = preferSmartShortTextAsPrimary
                ).let { texts ->
                    if (callMirrorActive) {
                        texts.copy(shouldClearContentText = false)
                    } else {
                        texts
                    }
                }
            }
            val samsungNowBarHasProgress = hasProgress && !redactSamsungNowBarContent
            val samsungNowBarProgressValue = if (redactSamsungNowBarContent) {
                0
            } else {
                progressValue
            }
            val samsungNowBarProgressMax = if (redactSamsungNowBarContent) {
                0
            } else {
                progressMax
            }
            val samsungNowBarRightIcon = if (redactSamsungNowBarContent) {
                null
            } else {
                nowBarRightIcon
            }
            val suppressSamsungSourceRemoteViews = redactSamsungNowBarContent
            val suppressSamsungNowBarRemoteView = if (redactSamsungNowBarContent) {
                true
            } else {
                suppressCallNowBarRemoteView
            }
            val suppressSamsungChipExpandedText = if (redactSamsungNowBarContent) {
                false
            } else {
                callChronometerStart != null
            }
            SamsungNowBarApplier.apply(
                context = context,
                builder = builder,
                source = source,
                sourcePackageName = sbn.packageName,
                primaryText = samsungTexts.nowBarPrimaryText,
                texts = samsungTexts,
                chipIcon = preferredChipIcon,
                nowBarIcon = preferredPrimaryIcon,
                rightIcon = samsungNowBarRightIcon,
                suppressChipExpandedText = suppressSamsungChipExpandedText,
                suppressSourceRemoteViews = suppressSamsungSourceRemoteViews,
                suppressSourceNowBarRemoteView = suppressSamsungNowBarRemoteView,
                lockscreenOnly = smartLockscreenOnly,
                hasProgress = samsungNowBarHasProgress,
                progressValue = samsungNowBarProgressValue,
                progressMax = samsungNowBarProgressMax
            )
        }

        if (hyperBridgeEnabled) {
            val mediaTicker = if (preferMediaControls) {
                smartShortTextOverride.takeIfMeaningfulMediaPlaybackText()
                    ?: displayTitle.takeIfMeaningfulMediaPlaybackText()
                    ?: displayText.takeIfMeaningfulMediaPlaybackText()
                    ?: appName
            } else {
                null
            }
            val hyperTicker = when {
                otpOverride != null -> otpPresentationText ?: otpOverride.code
                callChronometerStart != null ->
                    formatMillisecondsAsClock(System.currentTimeMillis() - callChronometerStart)
                mediaTicker != null -> mediaTicker
                !smartShortTextOverride.isNullOrBlank() -> smartShortTextOverride
                determinateProgressPercent != null -> "$determinateProgressPercent%"
                else -> displayTitle
            }
            HyperBridgeAdapter.apply(
                context = context,
                builder = builder,
                sourcePackageName = sbn.packageName,
                appName = appName,
                title = contentTitle,
                content = contentText,
                ticker = hyperTicker,
                progressPercent = determinateProgressPercent,
                largeIcon = preferredLargeIcon,
                fallbackSmallIcon = preferredPrimaryIcon,
                sourceActions = source.actions
            )
        }

        customNotificationColor?.let { color ->
            builder.addExtras(buildCustomNotificationColorExtras(color))
        }

        // Wear OS bridging: when the original notification is being removed,
        // allow this mirrored notification to bridge to the watch and provide
        // the original notification content via WearableExtender so it displays
        // correctly on Wear OS (Galaxy Watch).  When the original notification
        // is kept, mark the mirror as local-only to avoid duplicate notifications
        // on the watch.
        val shouldRemoveOriginal = appPresentationOverride.removeOriginalMessage
        if (shouldRemoveOriginal) {
            // Split Wear OS bridging logic: Zalo vs Messenger/everything else
            if (sourcePackageNameLower.contains("zalo")) {
                // Zalo bridging path: protect our BigTextStyle by NOT overriding title/text
                builder.setChannelId(MirrorNotificationChannel.ALERTS.id)
                builder.setLocalOnly(false)
                builder.setOngoing(false)
                
                // Grouping Decoupling: completely remove group and sort keys to make
                // the mirrored notification a true standalone alert that survives
                // the original notification's deletion without being dropped by the OS.
                builder.setGroup(null)
                builder.setSortKey(NOWBAR_SORT_KEY_MIRROR)
                
                // Dynamic Alert Inheritance: extract the alert-once flag from
                // the source notification so LiveBridge only suppresses Heads-Up
                // popups when Zalo natively wants to suppress them (e.g. background
                // syncs), while allowing actual new messages to pop up.
                val sourceAlertOnce = source.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0
                builder.setOnlyAlertOnce(sourceAlertOnce)
                // The in-app sound/vibration preferences win over this
                // path's forced alerting (round 61): with both off, the
                // mirror stays silent like every other mirror.
                if (convertedNotificationSound || convertedNotificationVibration) {
                    builder.setSilent(false)
                    // Force explicit sound and vibration to override silent defaults
                    val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                    builder.setSound(soundUri)
                    builder.setVibrate(longArrayOf(0, 200, 100, 200))
                } else {
                    builder.setSilent(true)
                }
                builder.setCategory(NotificationCompat.CATEGORY_MESSAGE)
                builder.setPriority(NotificationCompat.PRIORITY_DEFAULT)
                
                // Timestamp Refresh: use current time so the OS does not
                // bury the notification at the bottom of the queue.
                builder.setWhen(System.currentTimeMillis())
                
                // Add actions to WearableExtender
                val wearableExtender = NotificationCompat.WearableExtender()
                source.actions?.forEach { action ->
                    val compatAction = toCompatAction(action, showsUserInterface = false, mirrorKey = sbn.key, context = context, useWearProxy = true)
                    if (compatAction != null) {
                        wearableExtender.addAction(compatAction)
                    }
                }
                builder.extend(wearableExtender)
            } else {
                // Messenger and everything else bridging path
                builder.setChannelId(MirrorNotificationChannel.ALERTS.id)
                builder.setLocalOnly(false)
                builder.setOngoing(false)
                
                // Extract and apply original title and text from source extras
                var originalTitle: CharSequence? = source.extras?.getCharSequence(Notification.EXTRA_TITLE)
                val originalText = source.extras?.getCharSequence(Notification.EXTRA_TEXT)
                // Strip WhatsApp brand prefix from the original title to avoid
                // redundant clutter on wearable displays (same regex as above).
                if (originalTitle != null && sourcePackageNameLower.contains("whatsapp")) {
                    val cleaned = originalTitle.toString()
                        .replace(Regex("^\\[?\\s*whatsapp\\s*]?\\s*[:\\-–—]?\\s*", RegexOption.IGNORE_CASE), "")
                        .trim()
                    if (cleaned.isNotEmpty()) {
                        originalTitle = cleaned
                    }
                }
                if (originalTitle != null) {
                    builder.setContentTitle(originalTitle)
                }
                if (originalText != null) {
                    builder.setContentText(originalText)
                }
                
                // Smart Alerting: classify the source notification to decide
                // whether each new update should vibrate the watch or stay silent.
                val isChatApp = source.category == Notification.CATEGORY_MESSAGE ||
                    sourcePackageNameLower in CHAT_APP_PACKAGES
                if (isChatApp) {
                    // Messaging apps: every new message should alert (vibrate)
                    builder.setOnlyAlertOnce(false)
                    // Same round 61 rule as the Zalo path above: the
                    // in-app preferences override the forced alerting.
                    if (convertedNotificationSound || convertedNotificationVibration) {
                        builder.setSilent(false)
                        // Force explicit sound and vibration to override silent defaults
                        val soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                        builder.setSound(soundUri)
                        builder.setVibrate(longArrayOf(0, 200, 100, 200))
                    } else {
                        builder.setSilent(true)
                    }
                    builder.setCategory(NotificationCompat.CATEGORY_MESSAGE)
                    builder.setPriority(NotificationCompat.PRIORITY_DEFAULT)
                } else {
                    // Tracking / ride-hailing apps: alert once on first appearance,
                    // then stay silent for subsequent updates
                    builder.setOnlyAlertOnce(true)
                }
                
                // Add actions to WearableExtender
                val wearableExtender = NotificationCompat.WearableExtender()
                source.actions?.forEach { action ->
                    val compatAction = toCompatAction(action, showsUserInterface = false, mirrorKey = sbn.key, context = context, useWearProxy = true)
                    if (compatAction != null) {
                        wearableExtender.addAction(compatAction)
                    }
                }
                builder.extend(wearableExtender)
            }
        } else {
            builder.setOngoing(true)
            builder.setLocalOnly(true)
        }

        deterministicMessagingThreadKey?.let { threadKey ->
            builder.setGroup(threadKey)
            builder.setSortKey(threadKey)
            // NOTE: Do NOT set setOnlyAlertOnce(true) here — it would override
            // the Smart Alerting logic above that sets setOnlyAlertOnce(false)
            // for chat apps (Messenger, Zalo, etc.), silencing their vibration.
        }

        source.contentIntent?.let(builder::setContentIntent)

        // ── FIX: Override extras so the Heads-Up Notification popup on the
        // phone (especially Samsung One UI) shows the clean title without the
        // app-name prefix (e.g. "Anh iu" instead of "Messenger: Anh...").
        // Android's notification system sometimes reads EXTRA_TITLE directly
        // from builder.extras (copied from the source notification) and
        // ignores setContentTitle(). Overwriting these extras ensures the
        // clean title propagates to every rendering surface.
        // This applies to BOTH the MessagingStyle branch AND the Fallback branch
        // since they all converge here before builder.build().
        val cleanedTitle: CharSequence = contentTitle
        builder.extras.putCharSequence(Notification.EXTRA_TITLE, cleanedTitle)
        // ── FIX: Only set EXTRA_CONVERSATION_TITLE for messaging-style
        // notifications. For non-messaging notifications (weather, downloads,
        // etc.), setting EXTRA_CONVERSATION_TITLE causes WearOS to misinterpret
        // the notification as a conversation, duplicating the title in the body.
        if (deterministicMessagingThreadKey != null) {
            builder.extras.putCharSequence(Notification.EXTRA_CONVERSATION_TITLE, cleanedTitle)
        }
        // ── CRITICAL: Clear EXTRA_SUB_TEXT and EXTRA_SUMMARY_TEXT to prevent
        // the app prefix from leaking through these secondary text fields.
        // One UI popup may fall back to these if MessagingStyle Person names
        // are null or if the system uses an alternate rendering path.
        builder.extras.putCharSequence(Notification.EXTRA_SUB_TEXT, null)
        builder.extras.putCharSequence(Notification.EXTRA_SUMMARY_TEXT, null)
        // ── FIX: Only set EXTRA_TEXT to cleanedTitle for messaging-style
        // notifications (where deterministicMessagingThreadKey is set).
        // For non-messaging notifications (weather, downloads, etc.),
        // preserve the original contentText so WearOS displays the actual
        // body text instead of duplicating the title.
        if (deterministicMessagingThreadKey != null) {
            builder.extras.putCharSequence(Notification.EXTRA_TEXT, cleanedTitle)
        } else {
            // For non-messaging notifications, use extractedWearText if available
            // (set earlier in the TRUE FALLBACK path), otherwise fall back to
            // contentText. This ensures the body text is never the title.
            val bodyText = contentText?.takeIf { body ->
                body.isNotBlank() && !body.equals(cleanedTitle.toString(), ignoreCase = true)
            }
            builder.extras.putCharSequence(Notification.EXTRA_TEXT, bodyText)
        }
        builder.setTicker(cleanedTitle)

        val notification = builder.build()
        return if (requestPromoted || samsungBridge.enabled) {
            SamsungOneUi7NowBarCompat.markEligible(notification)
        } else {
            notification
        }
    }

    private fun buildCustomNotificationColorExtras(color: Int): Bundle {
        return Bundle().apply {
            putInt(SAMSUNG_EXTRA_CHIP_BG_COLOR, color)
            putInt(SAMSUNG_EXTRA_ACTION_BG_COLOR, color)
        }
    }

    internal fun refreshWearOsBridging(context: Context) {
        NotificationProcessing.handler.post {
            val prefs = ConverterPrefs(context)
            if (!prefs.getConverterEnabled()) return@post
            val localOnly = WearOsLiveUpdatesPolicy.isLocalOnly(
                Build.VERSION.SDK_INT, prefs.getWearOsLiveUpdatesEnabled()
            )
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            // Update existing mirrors too, including those whose originals were removed.
            for (sbn in manager.activeNotifications) {
                if (!MirrorNotificationChannel.entries.any { it.matches(sbn.notification.channelId) }) continue
                val notification = sbn.notification
                if ((notification.flags and Notification.FLAG_LOCAL_ONLY != 0) == localOnly) continue
                applyWearOsBridging(notification, prefs)
                notification.flags = notification.flags or Notification.FLAG_ONLY_ALERT_ONCE
                manager.notify(sbn.tag, sbn.id, notification)
            }
        }
    }

    private fun applyWearOsBridging(notification: Notification, prefs: ConverterPrefs) {
        notification.flags = if (WearOsLiveUpdatesPolicy.isLocalOnly(
                Build.VERSION.SDK_INT, prefs.getWearOsLiveUpdatesEnabled()
            )) {
            notification.flags or Notification.FLAG_LOCAL_ONLY
        } else {
            notification.flags and Notification.FLAG_LOCAL_ONLY.inv()
        }
    }

    private fun notifyWithPromotionFallback(
        context: Context,
        manager: NotificationManagerCompat,
        notificationId: Int,
        mirrorKey: String,
        promotedNotification: Notification,
        sbn: StatusBarNotification,
        appPresentationOverride: AppPresentationOverride,
        mirrorChannel: MirrorNotificationChannel,
        progressOverride: ProgressOverride?,
        otpOverride: OtpMatch?,
        smartShortTextOverride: String?,
        compactCodeOverride: String? = null,
        smartRuleId: String? = null,
        otpShortTextOverride: String? = null,
        samsungBridge: SamsungBridgeContext = SamsungBridgeContext.disabled(
            sourceHasNativeProgress = false
        ),
        allowNavigationIconHeuristics: Boolean = true,
        preferMediaControls: Boolean = false,
        mediaPlaybackIsPlaying: Boolean? = null,
        titleOverride: String? = null,
        textOverride: String? = null,
        largeIconOverride: Bitmap? = null,
        preferSmartShortTextAsPrimary: Boolean = false,
        callMirrorActive: Boolean = false,
        callChronometerStartWallClockMs: Long? = null
    ) {
        // Also check at publication time: animations and queued work may predate a settings change.
        val publicationPrefs = ConverterPrefs(context)
        if (!publicationPrefs.isSourceChannelAllowed(sbn.packageName, sbn.notification.channelId) ||
            !publicationPrefs.isNotificationTextAllowed(sbn.packageName, sourceTextForFiltering(sbn.notification))) {
            cancelMirroredNotification(manager, notificationId)
            return
        }
        try {
            notifyMirroredNotification(
                context = context,
                manager = manager,
                notificationId = notificationId,
                notification = promotedNotification,
                mirrorKey = mirrorKey,
                sourceSbn = sbn
            )
        } catch (error: Throwable) {
            val fallback = buildMirroredNotification(
                context = context,
                sbn = sbn,
                appPresentationOverride = appPresentationOverride,
                mirrorChannel = mirrorChannel,
                progressOverride = progressOverride,
                otpOverride = otpOverride,
                smartShortTextOverride = smartShortTextOverride,
                compactCodeOverride = compactCodeOverride,
                smartRuleId = smartRuleId,
                requestPromoted = false,
                otpShortTextOverride = otpShortTextOverride,
                samsungBridge = samsungBridge,
                allowNavigationIconHeuristics = allowNavigationIconHeuristics,
                preferMediaControls = preferMediaControls,
                mediaPlaybackIsPlaying = mediaPlaybackIsPlaying,
                titleOverride = titleOverride,
                textOverride = textOverride,
                largeIconOverride = largeIconOverride,
                preferSmartShortTextAsPrimary = preferSmartShortTextAsPrimary,
                callMirrorActive = callMirrorActive,
                callChronometerStartWallClockMs = callChronometerStartWallClockMs
            )
            notifyMirroredNotification(
                context = context,
                manager = manager,
                notificationId = notificationId,
                notification = fallback,
                mirrorKey = mirrorKey,
                sourceSbn = sbn
            )
        }
    }

    /**
     * Returns the latched smart match for a source notification when its
     * rule is one of the sticky ones (vpn, external_device) and that rule
     * is still enabled. The package guard refuses to resurrect a match
     * for a different package that happens to reuse the same key.
     */
    private fun latchedSmartMatchFor(
        sbn: StatusBarNotification,
        prefs: ConverterPrefs
    ): SmartStageMatch? {
        if (!prefs.getSmartStatusDetectionEnabled()) {
            return null
        }
        val latched = synchronized(stateLock) {
            latchedSmartMatchesBySbnKey[sbn.key]
        } ?: return null
        val featureEnabled = when (smartRuleIdFromAggregateKey(latched.aggregateKey)) {
            "vpn" -> prefs.getSmartVpnEnabled()
            "external_device" -> prefs.getSmartExternalDevicesEnabled()
            else -> false
        }
        if (!featureEnabled) {
            return null
        }
        if (!latched.aggregateKey.startsWith(
                sbn.packageName.lowercase(Locale.ROOT) + ":"
            )
        ) {
            return null
        }
        return latched
    }

    private fun detectSmartStage(
        packageName: String,
        source: Notification,
        parserDictionary: LiveParserDictionary,
        taxiEnabled: Boolean,
        deliveryEnabled: Boolean,
        navigationEnabled: Boolean,
        weatherEnabled: Boolean,
        externalDevicesEnabled: Boolean,
        externalDevicesIgnoreDebugging: Boolean,
        vpnEnabled: Boolean,
        smartPackageAllowed: Boolean,
        hasNativeProgress: Boolean
    ): SmartStageMatch? {
        val isNavigationPackage = isLikelyNavigationPackage(packageName, parserDictionary)
        val packageLower = packageName.lowercase(Locale.ROOT)
        val isWeatherPackage = isLikelyWeatherPackage(packageLower, parserDictionary)
        val isExternalDevicePackage = isLikelySmartRulePackage(
            packageNameLower = packageLower,
            ruleId = "external_device",
            parserDictionary = parserDictionary
        )
        val isVpnPackage = isLikelyVpnPackage(
            packageNameLower = packageLower,
            parserDictionary = parserDictionary
        )
        val isFoodDeliveryPackage = isLikelySmartRulePackage(
            packageNameLower = packageLower,
            ruleId = "food",
            parserDictionary = parserDictionary
        )
        val combinedText = collectNotificationText(
            notification = source,
            fallbackTitle = packageName,
            includeRemoteViewTexts = isNavigationPackage ||
                    isFoodDeliveryPackage ||
                    isWeatherPackage ||
                    isExternalDevicePackage ||
                    isVpnPackage
        ).lowercase(Locale.ROOT)

        for (rule in parserDictionary.smartRules) {
            if (hasNativeProgress && rule.id != "weather") {
                continue
            }
            if (rule.id == "taxi" && (!taxiEnabled || !smartPackageAllowed)) {
                continue
            }
            if (rule.id == "food" && (!deliveryEnabled || !smartPackageAllowed)) {
                continue
            }
            if (rule.id == "navigation" && !navigationEnabled) {
                continue
            }
            if (rule.id == "weather" && !weatherEnabled) {
                continue
            }
            if (rule.id == "external_device" && !externalDevicesEnabled) {
                continue
            }
            if (rule.id == "external_device" &&
                externalDevicesIgnoreDebugging &&
                isExternalDeviceDebuggingNotification(combinedText)
            ) {
                continue
            }
            if (rule.id == "vpn" && !vpnEnabled) {
                continue
            }
            if (rule.id == "vpn" && !hasVpnSpeedPattern(combinedText, parserDictionary)) {
                continue
            }
            if (!rule.isRelevant(packageLower, combinedText)) {
                continue
            }
            if (rule.isExcluded(combinedText)) {
                continue
            }
            if (rule.id == "external_device" &&
                extractConnectedDeviceName(
                    text = combinedText,
                    parserDictionary = parserDictionary
                ).isNullOrBlank()
            ) {
                continue
            }

            val matchedSignal = rule.signals.firstOrNull { it.pattern.containsMatchIn(combinedText) } ?: continue
            val entityToken = when (rule.id) {
                "navigation" -> "route"
                "weather" -> "weather"
                "external_device" -> "device"
                "vpn" -> "vpn"
                else -> extractEntityToken(combinedText, parserDictionary)
            }
            val compactOrderCode = if (rule.id == "food") {
                extractCompactOrderCode(entityToken)
                    ?.takeIf { isExplicitOrderEntityToken(combinedText, entityToken) }
            } else {
                null
            }
            val aggregateEntityToken = when {
                rule.id == "food" && compactOrderCode == null -> FOOD_DELIVERY_AGGREGATE_ENTITY
                rule.id == "food" -> compactOrderCode
                else -> entityToken
            }

            return SmartStageMatch(
                aggregateKey = "$packageLower:${rule.id}:$aggregateEntityToken",
                stageValue = matchedSignal.stage,
                maxStage = rule.maxStage,
                compactOrderCode = compactOrderCode,
                keepHighestStage = rule.id != "navigation" &&
                        rule.id != "weather" &&
                        rule.id != "external_device" &&
                        rule.id != "vpn"
            )
        }

        if (weatherEnabled) {
            detectWeatherSmartStage(
                packageNameLower = packageLower,
                source = source,
                parserDictionary = parserDictionary
            )?.let { return it }
        }

        if (vpnEnabled) {
            detectVpnTrafficSmartStage(
                packageNameLower = packageLower,
                source = source,
                parserDictionary = parserDictionary
            )?.let { return it }
            detectVpnContextSmartStage(
                packageNameLower = packageLower,
                source = source,
                parserDictionary = parserDictionary
            )?.let { return it }
        }

        if (externalDevicesEnabled) {
            detectExternalDeviceContextSmartStage(
                packageNameLower = packageLower,
                source = source,
                parserDictionary = parserDictionary,
                ignoreDebugging = externalDevicesIgnoreDebugging
            )?.let { return it }
        }

        return null
    }

    private fun isNotificationDedupEligibleSmartRule(ruleId: String): Boolean {
        return ruleId != "navigation" &&
                ruleId != "weather" &&
                ruleId != "external_device" &&
                ruleId != "vpn"
    }

    private fun isExternalDeviceDebuggingNotification(text: String): Boolean {
        return externalDeviceDebuggingPattern.containsMatchIn(text)
    }

    private fun detectWeatherSmartStage(
        packageNameLower: String,
        source: Notification,
        parserDictionary: LiveParserDictionary
    ): SmartStageMatch? {
        val combinedText = collectNotificationText(
            notification = source,
            fallbackTitle = packageNameLower,
            includeRemoteViewTexts = true
        )
        if (combinedText.isBlank()) {
            return null
        }
        val likelyWeatherPackage = isLikelyWeatherPackage(packageNameLower, parserDictionary)
        val hasWeatherContext = parserDictionary.weatherContextPattern.containsMatchIn(combinedText)
        if (!likelyWeatherPackage && !hasWeatherContext) {
            return null
        }

        val temperature = extractWeatherTemperatureFromText(combinedText, parserDictionary) ?: return null
        if (temperature.isBlank()) {
            return null
        }

        return SmartStageMatch(
            aggregateKey = "$packageNameLower:weather:weather",
            stageValue = 1,
            maxStage = 1,
            compactOrderCode = null,
            keepHighestStage = false
        )
    }

    private fun detectVpnTrafficSmartStage(
        packageNameLower: String,
        source: Notification,
        parserDictionary: LiveParserDictionary
    ): SmartStageMatch? {
        val combinedText = collectNotificationText(
            notification = source,
            fallbackTitle = packageNameLower,
            includeRemoteViewTexts = true
        )
        if (combinedText.isBlank()) {
            return null
        }
        if (!hasVpnSpeedPattern(combinedText, parserDictionary)) {
            return null
        }

        val likelyVpnPackage = isLikelyVpnPackage(packageNameLower, parserDictionary)
        val hasVpnContext = parserDictionary.vpnContextPattern.containsMatchIn(combinedText)
        if (!likelyVpnPackage && !hasVpnContext) {
            return null
        }

        return SmartStageMatch(
            aggregateKey = "$packageNameLower:vpn:vpn",
            stageValue = 1,
            maxStage = 1,
            compactOrderCode = null,
            keepHighestStage = false
        )
    }

    /**
     * Context-only VPN fallback (fork rule, 2026-10-21 — same product
     * decision as the network-speed capsule: enabling the feature must
     * be sufficient). Until now a VPN status notification converted only
     * while its text carried speed figures; a plain "Connected" status
     * never converted at all and was actively suppressed by the
     * no-traffic rule. A notification from a known VPN package, or any
     * ongoing status notification carrying VPN context, now converts
     * immediately; the smart branch already falls back to the default
     * VPN status text when no speeds can be parsed, and shows the real
     * speeds as soon as the app reports them. The ongoing requirement
     * for unknown packages keeps promos/news mentioning "VPN" out.
     */
    private fun detectVpnContextSmartStage(
        packageNameLower: String,
        source: Notification,
        parserDictionary: LiveParserDictionary
    ): SmartStageMatch? {
        // A known VPN package is sufficient on identity alone — some VPN
        // apps post a nearly text-less foreground-service notification,
        // and requiring text made those unconvertible even with the
        // package curated (found on the owner's device, round 34).
        val likelyVpnPackage = isLikelyVpnPackage(packageNameLower, parserDictionary)
        if (likelyVpnPackage) {
            return SmartStageMatch(
                aggregateKey = "$packageNameLower:vpn:vpn",
                stageValue = 1,
                maxStage = 1,
                compactOrderCode = null,
                keepHighestStage = false
            )
        }
        val combinedText = collectNotificationText(
            notification = source,
            fallbackTitle = packageNameLower,
            includeRemoteViewTexts = true
        )
        if (combinedText.isBlank()) {
            return null
        }
        val hasVpnContext = parserDictionary.vpnContextPattern.containsMatchIn(combinedText)
        if (!hasVpnContext) {
            return null
        }
        if ((source.flags and Notification.FLAG_ONGOING_EVENT) == 0) {
            return null
        }
        return SmartStageMatch(
            aggregateKey = "$packageNameLower:vpn:vpn",
            stageValue = 1,
            maxStage = 1,
            compactOrderCode = null,
            keepHighestStage = false
        )
    }

    /**
     * Context-only external-device fallback (same fork rule): the
     * dictionary rule additionally required the device name to be
     * extractable from the current text, so status notifications from a
     * known device package whose wording hid the name never converted.
     * A notification from a curated external-device package now
     * converts on package identity alone; the status text extraction in
     * the smart branch degrades to the default status text when it
     * cannot parse anything better. The debugging-notification ignore
     * setting is still respected.
     */
    private fun detectExternalDeviceContextSmartStage(
        packageNameLower: String,
        source: Notification,
        parserDictionary: LiveParserDictionary,
        ignoreDebugging: Boolean
    ): SmartStageMatch? {
        val isExternalDevicePackage = isLikelySmartRulePackage(
            packageNameLower = packageNameLower,
            ruleId = "external_device",
            parserDictionary = parserDictionary
        )
        if (!isExternalDevicePackage) {
            return null
        }
        val combinedText = collectNotificationText(
            notification = source,
            fallbackTitle = packageNameLower,
            includeRemoteViewTexts = true
        ).lowercase(Locale.ROOT)
        // Package identity alone is the design for curated device
        // packages (see the function doc): a text-less status post must
        // still convert, so blank text only skips the debugging check,
        // it does not block the match.
        if (combinedText.isNotBlank() &&
            ignoreDebugging &&
            isExternalDeviceDebuggingNotification(combinedText)
        ) {
            return null
        }
        val rule = parserDictionary.smartRules.firstOrNull { it.id == "external_device" }
        return SmartStageMatch(
            aggregateKey = "$packageNameLower:external_device:device",
            stageValue = 1,
            maxStage = rule?.maxStage ?: 1,
            compactOrderCode = null,
            keepHighestStage = false
        )
    }

    private fun detectTextProgress(
        packageName: String,
        source: Notification,
        parserDictionary: LiveParserDictionary
    ): TextProgressMatch? {
        val combinedText = collectNotificationText(
            notification = source,
            fallbackTitle = packageName,
            includeRemoteViewTexts = true
        )
        if (combinedText.isBlank()) {
            return null
        }

        val percentPattern = parserDictionary.textProgressPercentPattern
        val combinedLower = combinedText.lowercase(Locale.ROOT)
        val matches = percentPattern.findAll(combinedText)
        for (match in matches) {
            val percentValue = match.groupValues.getOrNull(1)?.toIntOrNull() ?: continue
            if (percentValue !in 0..100) {
                continue
            }
            if (!hasTextProgressContextHint(
                    textLower = combinedLower,
                    start = match.range.first,
                    endExclusive = match.range.last + 1,
                    parserDictionary = parserDictionary
                )
            ) {
                continue
            }
            if (isExcludedTextProgressContext(
                    textLower = combinedLower,
                    start = match.range.first,
                    endExclusive = match.range.last + 1,
                    parserDictionary = parserDictionary
                )
            ) {
                continue
            }
            return TextProgressMatch(
                percent = percentValue,
                shortText = "$percentValue%"
            )
        }
        return null
    }

    private fun hasTextProgressContextHint(
        textLower: String,
        start: Int,
        endExclusive: Int,
        parserDictionary: LiveParserDictionary
    ): Boolean {
        val contextWindow = parserDictionary.textProgressContextWindow
        val windowStart = (start - contextWindow).coerceAtLeast(0)
        val windowEnd = (endExclusive + contextWindow).coerceAtMost(textLower.length)
        val context = textLower.substring(windowStart, windowEnd)
        return parserDictionary.textProgressIncludeContextPattern.containsMatchIn(context)
    }

    private fun isExcludedTextProgressContext(
        textLower: String,
        start: Int,
        endExclusive: Int,
        parserDictionary: LiveParserDictionary
    ): Boolean {
        val contextWindow = parserDictionary.textProgressContextWindow
        val windowStart = (start - contextWindow).coerceAtLeast(0)
        val windowEnd = (endExclusive + contextWindow).coerceAtMost(textLower.length)
        val context = textLower.substring(windowStart, windowEnd)
        return parserDictionary.textProgressExcludeContextPattern.containsMatchIn(context)
    }

    private fun detectOtpCode(
        packageName: String,
        source: Notification,
        parserDictionary: LiveParserDictionary
    ): OtpMatch? {
        val combinedText = collectNotificationText(
            notification = source,
            fallbackTitle = packageName,
            includeRemoteViewTexts = false
        )
        if (combinedText.isBlank()) {
            return null
        }

        val combinedLower = combinedText.lowercase(Locale.ROOT)
        val hasStrongTrigger = parserDictionary.otpStrongTriggers.any(combinedLower::contains)
        val hasLooseTrigger = parserDictionary.otpLooseTriggerPattern.containsMatchIn(combinedLower)
        if (!hasStrongTrigger && !hasLooseTrigger) {
            return null
        }
        if (!hasStrongTrigger && looksLikeOrderContext(combinedLower, parserDictionary)) {
            return null
        }

        val candidates = mutableMapOf<String, OtpCandidate>()
        val triggerRanges = collectOtpTriggerRanges(combinedLower, parserDictionary)

        for ((patternIndex, pattern) in parserDictionary.otpCodePatterns.withIndex()) {
            for (match in pattern.findAll(combinedText)) {
                val valueGroup = match.groups[1]
                val rawValue = valueGroup?.value?.ifBlank { match.value } ?: match.value
                val valueRange = valueGroup?.range ?: match.range
                val digits = rawValue.filter(Char::isDigit)
                if (digits.length !in OTP_CODE_LENGTH) {
                    continue
                }
                if (!hasOtpTokenBoundaries(combinedText, valueRange.first, valueRange.last + 1)) {
                    continue
                }
                if (isLikelyMoneyCandidate(
                        combinedLower,
                        valueRange.first,
                        valueRange.last + 1,
                        parserDictionary
                    )
                ) {
                    continue
                }
                if (looksLikeOrderContextAroundMatch(
                        combinedLower,
                        valueRange.first,
                        valueRange.last + 1,
                        parserDictionary
                    ) &&
                    !hasStrongTrigger
                ) {
                    continue
                }

                val candidate = OtpCandidate(
                    code = digits,
                    start = valueRange.first,
                    score = scoreOtpCandidate(
                        textLower = combinedLower,
                        rawValue = rawValue,
                        start = valueRange.first,
                        endExclusive = valueRange.last + 1,
                        patternIndex = patternIndex,
                        triggerRanges = triggerRanges
                    )
                )
                val previous = candidates[digits]
                if (previous == null || candidate.score > previous.score) {
                    candidates[digits] = candidate
                }
            }
        }

        val selected = candidates.values.maxWithOrNull(
            compareBy<OtpCandidate> { it.score }
                .thenBy { -it.start }
        ) ?: return null

        return OtpMatch(
            code = selected.code,
            aggregateKey = otpAggregateKeyForCode(packageName, selected.code)
        )
    }

    private fun collectOtpTriggerRanges(
        textLower: String,
        parserDictionary: LiveParserDictionary
    ): List<IntRange> {
        val ranges = mutableListOf<IntRange>()
        parserDictionary.otpStrongTriggers.forEach { trigger ->
            val normalized = trigger.lowercase(Locale.ROOT).trim()
            if (normalized.isEmpty()) {
                return@forEach
            }
            var start = textLower.indexOf(normalized)
            while (start >= 0) {
                ranges += start until (start + normalized.length)
                start = textLower.indexOf(normalized, start + normalized.length)
            }
        }
        parserDictionary.otpLooseTriggerPattern.findAll(textLower).forEach { match ->
            ranges += match.range
        }
        return ranges
    }

    private fun scoreOtpCandidate(
        textLower: String,
        rawValue: String,
        start: Int,
        endExclusive: Int,
        patternIndex: Int,
        triggerRanges: List<IntRange>
    ): Int {
        var score = if (patternIndex == 0) 400 else 0
        val nearestTrigger = triggerRanges.minOfOrNull { triggerRange ->
            when {
                endExclusive <= triggerRange.first -> triggerRange.first - endExclusive
                start > triggerRange.last -> start - triggerRange.last - 1
                else -> 0
            }
        }
        if (nearestTrigger != null) {
            score += (220 - nearestTrigger.coerceAtMost(220))
        }
        if (rawValue.any { it == '-' || it.isWhitespace() }) {
            score += 12
        }
        score += (8 - rawValue.count(Char::isDigit)) * 3
        if (isLikelyPhoneCandidate(textLower, start, endExclusive)) {
            score -= 500
        }
        return score
    }

    private fun isLikelyPhoneCandidate(
        textLower: String,
        start: Int,
        endExclusive: Int
    ): Boolean {
        val windowStart = (start - 28).coerceAtLeast(0)
        val windowEnd = (endExclusive + 28).coerceAtMost(textLower.length)
        val context = textLower.substring(windowStart, windowEnd)
        val hasPhoneMarker = Regex(
            "(?:phone|mobile|telephone|tel\\.?|call|whatsapp|телефон|мобильн|звон|номер\\s+телефона|telefon|nomor\\s+(?:telepon|hp))",
            RegexOption.IGNORE_CASE
        ).containsMatchIn(context)
        val hasInternationalPrefix = textLower
            .substring((start - 3).coerceAtLeast(0), start)
            .contains('+')
        return hasPhoneMarker || hasInternationalPrefix
    }

    private fun otpAggregateKeyForCode(packageName: String, code: String): String {
        return "otp:${packageName.lowercase(Locale.ROOT)}:$code"
    }

    private fun otpSourceKeyForPackage(packageName: String): String {
        return packageName.lowercase(Locale.ROOT)
    }

    private fun hasOtpTokenBoundaries(
        text: String,
        start: Int,
        endExclusive: Int
    ): Boolean {
        val left = if (start > 0) text[start - 1] else null
        val right = if (endExclusive < text.length) text[endExclusive] else null
        val leftOk = left == null || !left.isLetterOrDigit()
        val rightOk = right == null || !right.isLetterOrDigit()
        return leftOk && rightOk
    }

    private fun extractEntityToken(combinedText: String, parserDictionary: LiveParserDictionary): String {
        for (pattern in parserDictionary.entityTokenPatterns) {
            val match = pattern.find(combinedText) ?: continue
            val token = match.groupValues.getOrNull(1)?.trim().orEmpty()
            if (token.isNotEmpty()) {
                return token
            }
        }

        return "default"
    }

    private fun isExplicitOrderEntityToken(combinedText: String, token: String): Boolean {
        if (token == "default" || token.isBlank()) {
            return false
        }
        val tokenIndex = combinedText.indexOf(token.lowercase(Locale.ROOT))
        if (tokenIndex < 0) {
            return false
        }
        val prefixStart = (tokenIndex - 32).coerceAtLeast(0)
        val prefix = combinedText.substring(prefixStart, tokenIndex)
        return explicitOrderEntityPrefixPattern.containsMatchIn(prefix)
    }

    private fun extractCompactOrderCode(token: String): String? {
        if (token == "default" || token.isBlank()) {
            return null
        }
        if (!token.any(Char::isDigit)) {
            return null
        }

        val compact = token
            .filter { it.isLetterOrDigit() || it == '-' }
            .uppercase(Locale.ROOT)
            .take(12)

        return compact.ifBlank { null }
    }

    private fun smartRuleIdFromAggregateKey(aggregateKey: String): String {
        val firstSeparator = aggregateKey.indexOf(':')
        if (firstSeparator < 0) {
            return ""
        }
        val secondSeparator = aggregateKey.indexOf(':', firstSeparator + 1)
        if (secondSeparator < 0) {
            return ""
        }
        return aggregateKey.substring(firstSeparator + 1, secondSeparator)
    }

    private fun smartShortStatusText(
        context: Context,
        ruleId: String,
        stageValue: Int,
        parserDictionary: LiveParserDictionary
    ): String? {
        return parserDictionary.resolveStatusText(
            ruleId = ruleId,
            stageValue = stageValue,
            locale = currentLocale(context)
        )
    }

    private fun extractExternalDeviceStatusText(
        context: Context,
        notification: Notification,
        fallbackTitle: String,
        stageValue: Int,
        parserDictionary: LiveParserDictionary
    ): String? {
        val combinedText = collectNotificationText(
            notification = notification,
            fallbackTitle = fallbackTitle,
            includeRemoteViewTexts = true
        )
        val deviceName = extractConnectedDeviceName(
            text = combinedText,
            parserDictionary = parserDictionary
        )
        val statusText = parserDictionary.resolveStatusText(
            ruleId = "external_device",
            stageValue = stageValue,
            locale = currentLocale(context)
        )
        // Tier 3 (round 88): a battery level written in the
        // notification text itself ("Pin 80%", "배터리 80%")
        // rides along as a third segment.
        val batteryText = extractExternalDeviceBatteryLevel(
            text = combinedText,
            parserDictionary = parserDictionary
        )?.let { level -> connectedDevicesBatteryText(context, level) }

        val parts = listOfNotNull(
            deviceName?.takeIf { it.isNotBlank() },
            statusText?.takeIf { it.isNotBlank() },
            batteryText
        )
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    private fun extractExternalDeviceBatteryLevel(
        text: String,
        parserDictionary: LiveParserDictionary
    ): Int? {
        val match = parserDictionary.externalDeviceBatteryPattern.find(text)
            ?: return null
        val raw = match.groupValues.getOrNull(1)?.takeIf { it.isNotEmpty() }
            ?: match.groupValues.getOrNull(2)
        return raw?.toIntOrNull()?.takeIf { it in 0..100 }
    }

    private fun extractConnectedDeviceName(
        text: String,
        parserDictionary: LiveParserDictionary
    ): String? {
        for (pattern in parserDictionary.externalDeviceNamePatterns) {
            val match = pattern.find(text) ?: continue
            val candidate = normalizeExternalDeviceName(
                raw = match.groupValues.getOrNull(1),
                parserDictionary = parserDictionary
            )
            if (!candidate.isNullOrBlank()) {
                return candidate
            }
        }
        return null
    }

    private fun normalizeExternalDeviceName(
        raw: String?,
        parserDictionary: LiveParserDictionary
    ): String? {
        val normalized = raw.orEmpty()
            .replace(Regex("\\s+"), " ")
            .trim()
            .trim('"', '\'', '\u00AB', '\u00BB', '.', ',', ':', ';')
        if (normalized.length < 2) {
            return null
        }
        val lower = normalized.lowercase(Locale.ROOT)
        if (lower in parserDictionary.externalDeviceGenericNames) {
            return null
        }
        return normalized
    }

    /**
     * Self-measured traffic for the VPN capsule (round 35): while a
     * VPN is connected, the device totals ARE the VPN throughput, so
     * when the source notification prints no speeds (WARP), the
     * capsule falls back to rates sampled from TrafficStats deltas.
     * Returns null on the first sample (no delta yet) — the next
     * refresh tick fills the rates in.
     */
    private fun sampleSelfVpnTrafficSpeeds(): VpnTrafficSpeeds? {
        val rxBytes = TrafficStats.getTotalRxBytes()
        val txBytes = TrafficStats.getTotalTxBytes()
        if (rxBytes < 0L || txBytes < 0L) {
            return null
        }
        val nowMs = SystemClock.elapsedRealtime()
        synchronized(vpnSelfTrafficLock) {
            val prevRxBytes = vpnSelfTrafficLastRxBytes
            val prevTxBytes = vpnSelfTrafficLastTxBytes
            val prevMs = vpnSelfTrafficLastSampleMs
            vpnSelfTrafficLastRxBytes = rxBytes
            vpnSelfTrafficLastTxBytes = txBytes
            vpnSelfTrafficLastSampleMs = nowMs
            if (prevRxBytes < 0L || prevTxBytes < 0L || prevMs <= 0L) {
                return null
            }
            val elapsedMs = nowMs - prevMs
            if (elapsedMs < 200L) {
                return null
            }
            val downRate = (rxBytes - prevRxBytes).coerceAtLeast(0L) * 1000.0 / elapsedMs
            val upRate = (txBytes - prevTxBytes).coerceAtLeast(0L) * 1000.0 / elapsedMs
            return VpnTrafficSpeeds(
                outgoingSpeed = formatSelfMeasuredSpeed(upRate),
                incomingSpeed = formatSelfMeasuredSpeed(downRate)
            )
        }
    }

    private fun formatSelfMeasuredSpeed(bytesPerSecond: Double): String {
        val kib = 1024.0
        val mib = kib * 1024.0
        return when {
            bytesPerSecond >= mib ->
                String.format(Locale.US, "%.2fMB/s", bytesPerSecond / mib)
            bytesPerSecond >= kib ->
                String.format(Locale.US, "%.1fKB/s", bytesPerSecond / kib)
            else ->
                String.format(Locale.US, "%.0fB/s", bytesPerSecond)
        }
    }

    /**
     * Whether a notification qualifies as an ongoing smart-status
     * source (VPN / external device). The listener uses this to keep
     * SNOOZED sources of those features visible to its sync and
     * reconcile passes (round 41): the VPN source is snoozed on
     * purpose once its capsule replaces it, and a snoozed source is
     * absent from the active list — without this, the first sync
     * after the snooze (or after any reinstall) treated the source as
     * gone and cancelled the capsule while the original stayed hidden.
     */
    fun isSmartStatusSource(
        context: Context,
        prefs: ConverterPrefs,
        sbn: StatusBarNotification
    ): Boolean {
        val parserDictionary = LiveParserDictionaryLoader.get(context, prefs)
        return isOngoingSmartStatusCandidate(prefs, sbn, parserDictionary)
    }

    /**
     * Whether a (possibly snoozed) notification is a download-style
     * progress source whose mirror must keep tracking it — the
     * listener folds such records into its snapshot sync (round 63),
     * the same treatment smart status sources get.
     */
    fun isProgressSourceNotification(sbn: StatusBarNotification): Boolean {
        return isOngoingProgressCandidate(sbn)
    }

    /**
     * Re-drives the mirror for the active VPN source so its capsule
     * rates stay live; called by the network foreground service on its
     * 1.5s sampling tick while any Network & connections feature keeps
     * that service alive. No-op when no VPN mirror is published.
     */
    fun refreshActiveVpnMirror(context: Context, prefs: ConverterPrefs) {
        val sbn = activeVpnMirrorSourceSbn ?: return
        if (!prefs.getConverterEnabled() ||
            !prefs.getSmartStatusDetectionEnabled() ||
            !prefs.getSmartVpnEnabled()
        ) {
            return
        }
        val nowMs = SystemClock.elapsedRealtime()
        if (nowMs - lastVpnMirrorRateRefreshMs < 1200L) {
            return
        }
        lastVpnMirrorRateRefreshMs = nowMs
        runCatching { maybeMirror(context, prefs, sbn) }
    }

    private fun extractVpnTrafficSpeeds(
        notification: Notification,
        fallbackTitle: String,
        parserDictionary: LiveParserDictionary
    ): VpnTrafficSpeeds? {
        val combinedText = collectNotificationText(
            notification = notification,
            fallbackTitle = fallbackTitle,
            includeRemoteViewTexts = true
        )
        return extractVpnTrafficSpeedsFromText(combinedText, parserDictionary)
    }

    private fun extractVpnTrafficSpeedsFromText(
        combinedText: String,
        parserDictionary: LiveParserDictionary
    ): VpnTrafficSpeeds? {
        if (combinedText.isBlank()) {
            return null
        }

        val fallbackSpeeds = parserDictionary.vpnSpeedPattern.findAll(combinedText)
            .map { normalizeVpnSpeedToken(it.value) }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .take(2)
            .toList()

        var incoming = extractDirectionalVpnSpeed(
            text = combinedText,
            speedPattern = parserDictionary.vpnSpeedPattern,
            markers = parserDictionary.vpnDownloadMarkers
        )
        var outgoing = extractDirectionalVpnSpeed(
            text = combinedText,
            speedPattern = parserDictionary.vpnSpeedPattern,
            markers = parserDictionary.vpnUploadMarkers
        )
        if (!incoming.isNullOrBlank() || !outgoing.isNullOrBlank()) {
            if (outgoing.isNullOrBlank()) {
                outgoing = pickFallbackVpnSpeed(
                    candidates = fallbackSpeeds,
                    exclude = incoming
                )
            }
            if (incoming.isNullOrBlank()) {
                incoming = pickFallbackVpnSpeed(
                    candidates = fallbackSpeeds,
                    exclude = outgoing
                )
            }
            return VpnTrafficSpeeds(
                outgoingSpeed = outgoing,
                incomingSpeed = incoming
            )
        }

        if (fallbackSpeeds.isEmpty()) {
            return null
        }
        if (fallbackSpeeds.size == 1) {
            return VpnTrafficSpeeds(
                outgoingSpeed = fallbackSpeeds.first(),
                incomingSpeed = null
            )
        }
        return VpnTrafficSpeeds(
            outgoingSpeed = fallbackSpeeds[0],
            incomingSpeed = fallbackSpeeds[1]
        )
    }

    private fun pickFallbackVpnSpeed(
        candidates: List<String>,
        exclude: String?
    ): String? {
        if (candidates.isEmpty()) {
            return null
        }
        if (exclude.isNullOrBlank()) {
            return candidates.first()
        }
        val different = candidates.firstOrNull { !it.equals(exclude, ignoreCase = true) }
        return different ?: candidates.firstOrNull()
    }

    private fun formatDominantVpnTrafficText(vpnTraffic: VpnTrafficSpeeds?): String? {
        vpnTraffic ?: return null
        val outgoing = vpnTraffic.outgoingSpeed
        val incoming = vpnTraffic.incomingSpeed
        if (outgoing.isNullOrBlank() && incoming.isNullOrBlank()) {
            return null
        }
        if (outgoing.isNullOrBlank()) {
            return formatVpnIncomingToken(incoming)
        }
        if (incoming.isNullOrBlank()) {
            return formatVpnOutgoingToken(outgoing)
        }

        val outgoingMagnitude = parseVpnSpeedMagnitude(outgoing)
        val incomingMagnitude = parseVpnSpeedMagnitude(incoming)

        return when {
            outgoingMagnitude == null && incomingMagnitude == null ->
                formatVpnOutgoingToken(outgoing)

            outgoingMagnitude == null ->
                formatVpnIncomingToken(incoming)

            incomingMagnitude == null ->
                formatVpnOutgoingToken(outgoing)

            outgoingMagnitude > incomingMagnitude ->
                formatVpnOutgoingToken(outgoing)

            else ->
                formatVpnIncomingToken(incoming)
        }
    }

    private fun parseVpnSpeedMagnitude(speed: String?): Double? {
        val normalized = speed.orEmpty()
            .replace(" ", "")
            .replace(',', '.')
            .lowercase(Locale.ROOT)
        if (normalized.isBlank()) {
            return null
        }

        var numberEnd = 0
        while (numberEnd < normalized.length) {
            val ch = normalized[numberEnd]
            if (!ch.isDigit() && ch != '.') {
                break
            }
            numberEnd += 1
        }
        if (numberEnd == 0) {
            return null
        }

        val numericValue = normalized.substring(0, numberEnd).toDoubleOrNull() ?: return null
        val unitChar = normalized.drop(numberEnd).firstOrNull()
        val multiplier = when (unitChar) {
            'k', '\u043A' -> 1_000.0
            'm', '\u043C' -> 1_000_000.0
            'g', '\u0433' -> 1_000_000_000.0
            't', '\u0442' -> 1_000_000_000_000.0
            else -> 1.0
        }
        return numericValue * multiplier
    }

    private fun formatVpnOutgoingToken(speed: String?): String? {
        if (speed.isNullOrBlank()) {
            return null
        }
        return "\u2191$speed"
    }

    private fun formatVpnIncomingToken(speed: String?): String? {
        if (speed.isNullOrBlank()) {
            return null
        }
        return "\u2193$speed"
    }

    private fun extractDirectionalVpnSpeed(
        text: String,
        speedPattern: Regex,
        markers: Set<String>
    ): String? {
        var bestSpeed: String? = null
        var bestDistance: Int? = null
        for (match in speedPattern.findAll(text)) {
            val distance = nearestMarkerDistance(
                text = text,
                start = match.range.first,
                endExclusive = match.range.last + 1,
                markers = markers
            ) ?: continue
            val normalizedSpeed = normalizeVpnSpeedToken(match.value)
            if (normalizedSpeed.isBlank()) {
                continue
            }
            if (bestDistance == null || distance < bestDistance) {
                bestDistance = distance
                bestSpeed = normalizedSpeed
            }
        }
        return bestSpeed
    }

    private fun nearestMarkerDistance(
        text: String,
        start: Int,
        endExclusive: Int,
        markers: Set<String>
    ): Int? {
        if (markers.isEmpty() || text.isEmpty()) {
            return null
        }
        val windowStart = (start - 24).coerceAtLeast(0)
        val windowEnd = (endExclusive + 24).coerceAtMost(text.length)
        val context = text.substring(windowStart, windowEnd)

        var bestDistance: Int? = null
        for (marker in markers) {
            val ranges = markerRangesInContext(context, marker)
            for (range in ranges) {
                val markerStart = windowStart + range.first
                val markerEndExclusive = windowStart + range.last + 1
                val distance = when {
                    markerEndExclusive <= start -> start - markerEndExclusive
                    markerStart >= endExclusive -> markerStart - endExclusive
                    else -> 0
                }
                if (bestDistance == null || distance < bestDistance) {
                    bestDistance = distance
                }
            }
        }
        return bestDistance
    }

    private fun markerRangesInContext(context: String, marker: String): List<IntRange> {
        val normalized = marker.trim()
        if (normalized.isEmpty()) {
            return emptyList()
        }

        val hasWordChars = normalized.any { it.isLetterOrDigit() }
        if (hasWordChars) {
            return Regex("\\b${Regex.escape(normalized)}\\b", setOf(RegexOption.IGNORE_CASE))
                .findAll(context)
                .map { it.range }
                .toList()
        }

        val ranges = mutableListOf<IntRange>()
        var fromIndex = 0
        while (fromIndex < context.length) {
            val index = context.indexOf(normalized, fromIndex)
            if (index < 0) {
                break
            }
            ranges += index until (index + normalized.length)
            fromIndex = index + normalized.length
        }
        return ranges
    }

    private fun normalizeVpnSpeedToken(raw: String): String {
        return NotificationTextNormalizer.repair(raw)
            .replace(Regex("\\s+"), "")
            .replace("/с", "/s", ignoreCase = true)
            .replace("сек", "s", ignoreCase = true)
    }

    private fun extractNavigationDistanceText(
        notification: Notification,
        fallbackTitle: String,
        parserDictionary: LiveParserDictionary
    ): String? {
        val combinedText = collectNotificationText(
            notification = notification,
            fallbackTitle = fallbackTitle,
            includeRemoteViewTexts = true
        )
        val match = parserDictionary.navigationDistancePattern.find(combinedText) ?: return null
        return match.value
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifBlank { null }
    }

    private fun extractWeatherTemperatureText(
        notification: Notification,
        fallbackTitle: String,
        parserDictionary: LiveParserDictionary
    ): String? {
        val combinedText = collectNotificationText(
            notification = notification,
            fallbackTitle = fallbackTitle,
            includeRemoteViewTexts = true
        )
        return extractWeatherTemperatureFromText(combinedText, parserDictionary)
    }

    private fun extractWeatherTemperatureFromText(
        combinedText: String,
        parserDictionary: LiveParserDictionary
    ): String? {
        extractWeatherHighLowTemperatureSummary(combinedText, parserDictionary)?.let { return it }

        val match = parserDictionary.weatherTemperaturePattern.find(combinedText) ?: return null
        val rawNumber = normalizeWeatherTemperatureValue(match.groupValues.getOrNull(1))
        if (rawNumber.isBlank()) {
            return null
        }
        val baseTemperature = formatWeatherTemperature(
            value = rawNumber,
            unit = inferWeatherTemperatureUnit(combinedText)
        )
        val conditionEmoji = extractWeatherConditionEmoji(combinedText, parserDictionary)
        return if (conditionEmoji != null) {
            "$conditionEmoji $baseTemperature"
        } else {
            baseTemperature
        }
    }

    private fun extractWeatherHighLowTemperatureSummary(
        combinedText: String,
        parserDictionary: LiveParserDictionary
    ): String? {
        val match = weatherHighLowPattern.find(combinedText) ?: return null
        val high = normalizeWeatherTemperatureValue(match.groupValues.getOrNull(1))
        val low = normalizeWeatherTemperatureValue(match.groupValues.getOrNull(2))
        if (high.isBlank() || low.isBlank()) {
            return null
        }

        val unit = inferWeatherTemperatureUnit(match.value) ?: inferWeatherTemperatureUnit(combinedText)
        val summary = "${formatWeatherTemperature(high, unit)} / ${formatWeatherTemperature(low, unit)}"
        val conditionEmoji = extractWeatherConditionEmoji(combinedText, parserDictionary)
        return if (conditionEmoji != null) {
            "$conditionEmoji $summary"
        } else {
            summary
        }
    }

    private fun normalizeWeatherTemperatureValue(rawValue: String?): String {
        return rawValue.orEmpty()
            .replace('\u2212', '-')
            .trim()
    }

    private fun inferWeatherTemperatureUnit(text: String): String? {
        return when {
            weatherCelsiusPattern.containsMatchIn(text) -> "C"
            weatherFahrenheitPattern.containsMatchIn(text) -> "F"
            else -> null
        }
    }

    private fun formatWeatherTemperature(value: String, unit: String?): String {
        return if (unit != null) "${value}\u00B0$unit" else "${value}\u00B0"
    }

    private fun currentLocale(context: Context): Locale? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            context.resources.configuration.locales.get(0)
        } else {
            @Suppress("DEPRECATION")
            context.resources.configuration.locale
        }
    }

    private fun appLocale(context: Context): AppLocale {
        appLocaleFromLanguageTag(ConverterPrefs(context).getAppLanguageTag())?.let { locale ->
            return locale
        }
        val locale = currentLocale(context) ?: return AppLocale.EN
        return appLocaleFromLocale(locale)
    }

    private fun appLocaleFromLocale(locale: Locale): AppLocale {
        val language = locale.language.lowercase(Locale.ROOT)
        return when {
            language.startsWith("ru") -> AppLocale.RU
            language.startsWith("tr") -> AppLocale.TR
            language.startsWith("pt") -> AppLocale.PT_BR
            language.startsWith("zh") && isTraditionalChinese(locale) -> AppLocale.ZH_HANT
            language.startsWith("zh") -> AppLocale.ZH_HANS
            language.startsWith("ko") -> AppLocale.KO
            language.startsWith("vi") -> AppLocale.VI
            else -> AppLocale.EN
        }
    }

    private fun appLocaleFromLanguageTag(languageTag: String?): AppLocale? {
        val normalized = languageTag
            ?.trim()
            ?.replace('_', '-')
            ?.lowercase(Locale.ROOT)
            .orEmpty()
        return when {
            normalized.isBlank() || normalized == "system" -> null
            normalized.startsWith("ru") -> AppLocale.RU
            normalized.startsWith("tr") -> AppLocale.TR
            normalized.startsWith("pt") -> AppLocale.PT_BR
            isTraditionalChineseLanguageTag(normalized) -> AppLocale.ZH_HANT
            normalized.startsWith("zh") -> AppLocale.ZH_HANS
            normalized.startsWith("ko") -> AppLocale.KO
            normalized.startsWith("vi") -> AppLocale.VI
            else -> AppLocale.EN
        }
    }

    private fun isTraditionalChineseLanguageTag(languageTag: String): Boolean {
        return languageTag.startsWith("zh") &&
            (
                languageTag.contains("hant") ||
                    languageTag.contains("-tw") ||
                    languageTag.contains("-hk") ||
                    languageTag.contains("-mo")
                )
    }

    private fun isTraditionalChinese(locale: Locale): Boolean {
        val script = locale.script.lowercase(Locale.ROOT)
        val country = locale.country.uppercase(Locale.ROOT)
        return script == "hant" || country in setOf("TW", "HK", "MO")
    }

    private fun isRussianLocale(context: Context): Boolean {
        return appLocale(context) == AppLocale.RU
    }

    private fun notificationCapsuleChannelText(context: Context): MirrorChannelText {
        return when (appLocale(context)) {
            AppLocale.RU -> MirrorChannelText(
                name = "Капсула уведомлений",
                description = "Капсула со счётчиком уведомлений на экране блокировки"
            )
            AppLocale.TR -> MirrorChannelText(
                name = "Bildirim kapsülü",
                description = "Kilit ekranında bildirim sayacı kapsülü"
            )
            AppLocale.PT_BR -> MirrorChannelText(
                name = "Cápsula de notificações",
                description = "Cápsula com contador de notificações na tela de bloqueio"
            )
            AppLocale.ZH_HANS -> MirrorChannelText(
                name = "通知胶囊",
                description = "锁屏通知计数胶囊"
            )
            AppLocale.ZH_HANT -> MirrorChannelText(
                name = "通知膠囊",
                description = "鎖定畫面通知計數膠囊"
            )
            AppLocale.KO -> MirrorChannelText(
                name = "알림 캡슐",
                description = "잠금화면 알림 개수 캡슐"
            )
            AppLocale.VI -> MirrorChannelText(
                name = "Viên thông báo",
                description = "Viên đếm thông báo trên màn hình khóa"
            )
            AppLocale.EN -> MirrorChannelText(
                name = "Notification capsule",
                description = "Lock screen notification counter capsule"
            )
        }
    }

    private fun chargingInfoChannelText(context: Context): MirrorChannelText {
        return when (appLocale(context)) {
            AppLocale.RU -> MirrorChannelText(
                name = "Информация о зарядке",
                description = "Заряд батареи, время до полного заряда, скорость зарядки и предупреждения о разрядке"
            )
            AppLocale.TR -> MirrorChannelText(
                name = "Şarj bilgisi",
                description = "Kilit ekranında pil seviyesi, kalan süre, şarj hızı ve düşük pil uyarıları"
            )
            AppLocale.PT_BR -> MirrorChannelText(
                name = "Informações de carregamento",
                description = "Nível da bateria, tempo restante, velocidade de carregamento e alertas de bateria fraca"
            )
            AppLocale.ZH_HANS -> MirrorChannelText(
                name = "充电信息",
                description = "在锁屏显示电量、剩余时间、充电速度和低电量提醒"
            )
            AppLocale.ZH_HANT -> MirrorChannelText(
                name = "充電資訊",
                description = "在鎖定畫面顯示電量、剩餘時間、充電速度和低電量提醒"
            )
            AppLocale.KO -> MirrorChannelText(
                name = "충전 정보",
                description = "잠금 화면에 배터리 잔량, 남은 시간, 충전 속도와 배터리 부족 알림 표시"
            )
            AppLocale.VI -> MirrorChannelText(
                name = "Thông tin sạc",
                description = "Mức pin, tốc độ sạc và cảnh báo pin yếu trên màn hình khóa"
            )
            AppLocale.EN -> MirrorChannelText(
                name = "Charging information",
                description = "Battery charge, charging speed, and low-battery warnings on the lock screen"
            )
        }
    }

    private fun notificationCapsuleClearActionText(context: Context): String {
        return when (appLocale(context)) {
            AppLocale.TR -> "Temizle"
            AppLocale.PT_BR -> "Limpar"
            AppLocale.ZH_HANS -> "清除"
            AppLocale.ZH_HANT -> "清除"
            AppLocale.KO -> "지우기"
            AppLocale.VI -> "Xóa"
            AppLocale.RU,
            AppLocale.EN -> "Clear"
        }
    }

    private fun notificationCapsuleSystemLabel(context: Context): String {
        return when (appLocale(context)) {
            AppLocale.RU -> "Система"
            AppLocale.TR -> "Sistem"
            AppLocale.PT_BR -> "Sistema"
            AppLocale.ZH_HANS -> "系统"
            AppLocale.ZH_HANT -> "系統"
            AppLocale.KO -> "시스템"
            AppLocale.VI -> "Hệ thống"
            AppLocale.EN -> "System"
        }
    }

    private fun russianNotificationWord(count: Int): String {
        val mod100 = count % 100
        if (mod100 in 11..14) {
            return "уведомлений"
        }
        return when (count % 10) {
            1 -> "уведомление"
            in 2..4 -> "уведомления"
            else -> "уведомлений"
        }
    }

    private fun isLikelyMoneyCandidate(
        textLower: String,
        start: Int,
        endExclusive: Int,
        parserDictionary: LiveParserDictionary
    ): Boolean {
        val windowStart = (start - 18).coerceAtLeast(0)
        val windowEnd = (endExclusive + 18).coerceAtMost(textLower.length)
        val context = textLower.substring(windowStart, windowEnd)
        return parserDictionary.moneyContextPattern.containsMatchIn(context)
    }

    private fun looksLikeOrderContext(textLower: String, parserDictionary: LiveParserDictionary): Boolean {
        return parserDictionary.orderContextHints.any(textLower::contains)
    }

    private fun looksLikeOrderContextAroundMatch(
        textLower: String,
        start: Int,
        endExclusive: Int,
        parserDictionary: LiveParserDictionary
    ): Boolean {
        val windowStart = (start - 24).coerceAtLeast(0)
        val windowEnd = (endExclusive + 24).coerceAtMost(textLower.length)
        val context = textLower.substring(windowStart, windowEnd)
        return looksLikeOrderContext(context, parserDictionary)
    }

    private fun shouldAutoCopyOtpLocked(
        state: OtpAggregateState,
        code: String
    ): Boolean {
        if (state.lastAutoCopiedCode != code) {
            state.lastAutoCopiedCode = code
            return true
        }

        return false
    }

    private fun copyOtpToClipboard(context: Context, code: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText("OTP", code))
    }

    private fun startOtpAutoCopyAnimation(
        context: Context,
        manager: NotificationManagerCompat,
        sbn: StatusBarNotification,
        appPresentationOverride: AppPresentationOverride,
        otpMatch: OtpMatch,
        samsungBridge: SamsungBridgeContext
    ) {
        val generation = synchronized(stateLock) {
            val nextGeneration = ++animationGenerationCounter
            otpAnimationGenerations[otpMatch.aggregateKey] = nextGeneration
            nextGeneration
        }

        val copiedLabel = when {
            isRussianLocale(context) -> "Скопировано"
            NativeAppStrings.language(context) == "zh" -> "已复制"
            NativeAppStrings.language(context) == "es" -> "Copiado"
            NativeAppStrings.language(context) == "de" -> "Kopiert"
            else -> "Copied"
        }

        scheduleOtpAnimationStep(
            context = context,
            manager = manager,
            sbn = sbn,
            appPresentationOverride = appPresentationOverride,
            otpMatch = otpMatch,
            samsungBridge = samsungBridge,
            generation = generation,
            delayMs = OTP_AUTOCOPY_COPIED_SHOW_DELAY_MS,
            otpShortTextOverride = copiedLabel
        )

        scheduleOtpAnimationStep(
            context = context,
            manager = manager,
            sbn = sbn,
            appPresentationOverride = appPresentationOverride,
            otpMatch = otpMatch,
            samsungBridge = samsungBridge,
            generation = generation,
            delayMs = OTP_AUTOCOPY_COPIED_SHOW_DELAY_MS + OTP_AUTOCOPY_COPIED_SHOW_DURATION_MS,
            otpShortTextOverride = null
        )
    }

    private fun scheduleOtpAnimationStep(
        context: Context,
        manager: NotificationManagerCompat,
        sbn: StatusBarNotification,
        appPresentationOverride: AppPresentationOverride,
        otpMatch: OtpMatch,
        samsungBridge: SamsungBridgeContext,
        generation: Long,
        delayMs: Long,
        otpShortTextOverride: String?
    ) {
        animationHandler.postDelayed({
            if (!isOtpAnimationGenerationCurrent(otpMatch.aggregateKey, generation)) {
                return@postDelayed
            }
            try {
                val notification = buildMirroredNotification(
                    context = context,
                    sbn = sbn,
                    appPresentationOverride = appPresentationOverride,
                    mirrorChannel = MirrorNotificationChannel.OTP_CODES,
                    progressOverride = null,
                    otpOverride = otpMatch,
                    smartShortTextOverride = null,
                    requestPromoted = true,
                    otpShortTextOverride = otpShortTextOverride,
                    samsungBridge = samsungBridge
                )
                notifyWithPromotionFallback(
                    context = context,
                    manager = manager,
                    notificationId = mirrorIdForKey(otpMatch.aggregateKey),
                    mirrorKey = otpMatch.aggregateKey,
                    promotedNotification = notification,
                    sbn = sbn,
                    appPresentationOverride = appPresentationOverride,
                    mirrorChannel = MirrorNotificationChannel.OTP_CODES,
                    progressOverride = null,
                    otpOverride = otpMatch,
                    smartShortTextOverride = null,
                    otpShortTextOverride = otpShortTextOverride,
                    samsungBridge = samsungBridge
                )
            } catch (error: Throwable) {
                Log.e(TAG, "Failed OTP auto-copy animation update: ${otpMatch.aggregateKey}", error)
            }
        }, delayMs)
    }

    private fun isOtpAnimationGenerationCurrent(aggregateKey: String, generation: Long): Boolean {
        return synchronized(stateLock) {
            val state = otpAggregateStates[aggregateKey] ?: return@synchronized false
            if (state.activeSbnKeys.isEmpty()) {
                return@synchronized false
            }
            otpAnimationGenerations[aggregateKey] == generation
        }
    }

    private fun buildSmartAnimatedIslandTokens(
        ruleId: String,
        notification: Notification,
        fallbackTitle: String,
        primaryStatus: String?,
        compactOrderCode: String?,
        parserDictionary: LiveParserDictionary
    ): List<String?> {
        val combinedText = collectNotificationText(
            notification = notification,
            fallbackTitle = fallbackTitle,
            includeRemoteViewTexts = true
        )
        return when (ruleId) {
            "food" -> {
                listOf(
                    primaryStatus,
                    compactOrderCode ?: extractCompactOrderCode(combinedText)
                )
            }

            "navigation" -> {
                listOf(
                    primaryStatus,
                    extractNavigationInstructionToken(combinedText, parserDictionary)
                )
            }

            "weather" -> {
                listOf(
                    extractWeatherDayToken(combinedText, parserDictionary),
                    primaryStatus,
                    extractWeatherConditionToken(combinedText, parserDictionary)
                )
            }

            else -> listOf(primaryStatus)
        }
    }

    private fun startSmartIslandAnimation(
        context: Context,
        manager: NotificationManagerCompat,
        aggregateKey: String,
        sbn: StatusBarNotification,
        appPresentationOverride: AppPresentationOverride,
        mirrorChannel: MirrorNotificationChannel,
        progressOverride: ProgressOverride?,
        smartRuleId: String,
        tokens: List<String?>,
        initialToken: String?,
        compactCodeOverride: String?,
        samsungBridge: SamsungBridgeContext
    ) {
        if (tokens.isEmpty()) {
            return
        }
        val prefs = ConverterPrefs(context)
        val aospCuttingEnabled = prefs.getAospCuttingEnabled()
        val aospCuttingLength = prefs.getAospCuttingLength()
        val normalizedTokens = tokens.map {
            normalizeAnimatedToken(it, aospCuttingEnabled, aospCuttingLength)
        }
        val normalizedInitial = normalizeAnimatedToken(
            initialToken,
            aospCuttingEnabled,
            aospCuttingLength
        )
        val uniqueRenderableTokens = normalizedTokens
            .mapNotNull { it }
            .distinctBy { it.lowercase(Locale.ROOT) }
        val generationToStart = synchronized(stateLock) {
            if (uniqueRenderableTokens.size < 2) {
                smartAnimationGenerations.remove(aggregateKey)
                smartAnimationStates.remove(aggregateKey)
                return@synchronized null
            }

            val existingState = smartAnimationStates[aggregateKey]
            if (existingState != null && smartAnimationGenerations.containsKey(aggregateKey)) {
                existingState.sbn = sbn
                existingState.appPresentationOverride = appPresentationOverride
                existingState.mirrorChannel = mirrorChannel
                existingState.progressOverride = progressOverride
                existingState.smartRuleId = smartRuleId
                existingState.tokens = normalizedTokens
                existingState.compactCodeOverride = compactCodeOverride
                existingState.samsungBridge = samsungBridge
                if (!normalizedInitial.isNullOrBlank() &&
                    normalizedTokens.any { it.equals(normalizedInitial, ignoreCase = true) } &&
                    existingState.lastShownToken.isNullOrBlank()
                ) {
                    existingState.lastShownToken = normalizedInitial
                }
                return@synchronized null
            }

            val nextGeneration = ++animationGenerationCounter
            smartAnimationGenerations[aggregateKey] = nextGeneration
            smartAnimationStates[aggregateKey] = SmartAnimationState(
                sbn = sbn,
                appPresentationOverride = appPresentationOverride,
                mirrorChannel = mirrorChannel,
                progressOverride = progressOverride,
                smartRuleId = smartRuleId,
                tokens = normalizedTokens,
                nextIndex = 0,
                lastShownToken = normalizedInitial,
                compactCodeOverride = compactCodeOverride,
                samsungBridge = samsungBridge
            )
            nextGeneration
        } ?: return

        scheduleSmartAnimationStep(
            context = context,
            manager = manager,
            aggregateKey = aggregateKey,
            generation = generationToStart
        )
    }

    private fun scheduleSmartAnimationStep(
        context: Context,
        manager: NotificationManagerCompat,
        aggregateKey: String,
        generation: Long
    ) {
        animationHandler.postDelayed({
            val frame = synchronized(stateLock) {
                if (!isSmartAnimationGenerationCurrentLocked(aggregateKey, generation)) {
                    return@synchronized null
                }
                if (!ConverterPrefs(context).getAnimatedIslandEnabled()) {
                    if (smartAnimationGenerations[aggregateKey] == generation) {
                        smartAnimationGenerations.remove(aggregateKey)
                    }
                    smartAnimationStates.remove(aggregateKey)
                    return@synchronized null
                }
                val animationState = smartAnimationStates[aggregateKey] ?: return@synchronized null
                val nextToken = pickNextSmartAnimationToken(
                    tokens = animationState.tokens,
                    startIndex = animationState.nextIndex,
                    lastShownToken = animationState.lastShownToken
                ) ?: return@synchronized null

                animationState.nextIndex = nextToken.nextIndex
                animationState.lastShownToken = nextToken.token
                SmartAnimationFrame(
                    sbn = animationState.sbn,
                    appPresentationOverride = animationState.appPresentationOverride,
                    mirrorChannel = animationState.mirrorChannel,
                    progressOverride = animationState.progressOverride,
                    smartRuleId = animationState.smartRuleId,
                    token = nextToken.token,
                    compactCodeOverride = animationState.compactCodeOverride,
                    samsungBridge = animationState.samsungBridge
                )
            } ?: return@postDelayed

            try {
                val notification = buildMirroredNotification(
                    context = context,
                    sbn = frame.sbn,
                    appPresentationOverride = frame.appPresentationOverride,
                    mirrorChannel = frame.mirrorChannel,
                    progressOverride = frame.progressOverride,
                    otpOverride = null,
                    smartShortTextOverride = frame.token,
                    compactCodeOverride = frame.compactCodeOverride,
                    smartRuleId = frame.smartRuleId,
                    requestPromoted = true,
                    samsungBridge = frame.samsungBridge,
                    preferSmartShortTextAsPrimary = true
                )
                notifyWithPromotionFallback(
                    context = context,
                    manager = manager,
                    notificationId = mirrorIdForKey(aggregateKey),
                    mirrorKey = aggregateKey,
                    promotedNotification = notification,
                    sbn = frame.sbn,
                    appPresentationOverride = frame.appPresentationOverride,
                    mirrorChannel = frame.mirrorChannel,
                    progressOverride = frame.progressOverride,
                    otpOverride = null,
                    smartShortTextOverride = frame.token,
                    compactCodeOverride = frame.compactCodeOverride,
                    smartRuleId = frame.smartRuleId,
                    samsungBridge = frame.samsungBridge,
                    preferSmartShortTextAsPrimary = true
                )
            } catch (error: Throwable) {
                Log.e(TAG, "Failed smart island animation update: $aggregateKey", error)
            }
            if (!isSmartAnimationGenerationCurrent(aggregateKey, generation)) {
                return@postDelayed
            }
            scheduleSmartAnimationStep(
                context = context,
                manager = manager,
                aggregateKey = aggregateKey,
                generation = generation
            )
        }, nextSmartIslandDelayMs(context))
    }

    private fun isSmartAnimationGenerationCurrent(aggregateKey: String, generation: Long): Boolean {
        return synchronized(stateLock) {
            isSmartAnimationGenerationCurrentLocked(aggregateKey, generation)
        }
    }

    private fun isSmartAnimationGenerationCurrentLocked(aggregateKey: String, generation: Long): Boolean {
        if (isUserDismissedMirrorLocked(aggregateKey)) return false
        val state = aggregateStates[aggregateKey] ?: return false
        if (state.activeSbnKeys.isEmpty()) {
            return false
        }
        if (!smartAnimationStates.containsKey(aggregateKey)) {
            return false
        }
        return smartAnimationGenerations[aggregateKey] == generation
    }

    private fun pickNextSmartAnimationToken(
        tokens: List<String?>,
        startIndex: Int,
        lastShownToken: String?
    ): SmartAnimationToken? {
        if (tokens.isEmpty()) {
            return null
        }
        var index = ((startIndex % tokens.size) + tokens.size) % tokens.size
        var attemptsLeft = tokens.size
        while (attemptsLeft > 0) {
            val token = tokens[index]
            if (!token.isNullOrBlank() && !token.equals(lastShownToken, ignoreCase = true)) {
                return SmartAnimationToken(
                    token = token,
                    nextIndex = (index + 1) % tokens.size
                )
            }
            index = (index + 1) % tokens.size
            attemptsLeft -= 1
        }
        return null
    }

    private fun nextSmartIslandDelayMs(context: Context): Long {
        return ConverterPrefs(context).getAnimatedIslandUpdateFrequencyMs().toLong()
    }

    private fun normalizeAnimatedToken(
        raw: String?,
        aospCuttingEnabled: Boolean,
        aospCuttingLength: Int
    ): String? {
        val normalized = raw.orEmpty()
            .replace(Regex("\\s+"), " ")
            .trim()
        if (normalized.isBlank()) {
            return null
        }
        return limitIslandText(
            normalized,
            aospCuttingEnabled,
            aospCuttingLength
        )
            .trim()
            .ifBlank { null }
    }

    private fun extractNavigationInstructionToken(
        text: String,
        parserDictionary: LiveParserDictionary
    ): String? {
        val match = parserDictionary.navigationInstructionPattern.find(text) ?: return null
        return match.value
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifBlank { null }
    }

    private fun extractTwoGisEtaDistanceText(
        notification: Notification,
        displayTitle: String,
        displayText: String,
        parserDictionary: LiveParserDictionary
    ): String? {
        val candidateLines = linkedSetOf<String>()
        splitNotificationTextLines(displayTitle).forEach(candidateLines::add)
        splitNotificationTextLines(displayText).forEach(candidateLines::add)
        extractRemoteViewTexts(notification)
            .flatMap(::splitNotificationTextLines)
            .filterNot(::isTwoGisAuxiliaryLine)
            .forEach(candidateLines::add)

        val etaRegex = Regex(
            "\\b\\d+\\s*(?:мин|min|minutes?|hrs?|hours?|hr|ч|час(?:а|ов)?)\\b",
            setOf(RegexOption.IGNORE_CASE)
        )

        return candidateLines.firstNotNullOfOrNull { candidate ->
            val etaMatch = etaRegex.find(candidate) ?: return@firstNotNullOfOrNull null
            val distanceMatch =
                parserDictionary.navigationDistancePattern.find(candidate, etaMatch.range.last + 1)
                    ?: return@firstNotNullOfOrNull null
            candidate.substring(etaMatch.range.first, distanceMatch.range.last + 1)
                .replace(Regex("\\s+"), " ")
                .trim()
                .ifBlank { null }
        }
    }

    private fun extractDeliveryEta(
        context: Context,
        notification: Notification,
        packageName: String,
        fallbackTitle: String
    ): DeliveryEtaText? {
        val renderedLines = extractRenderedRemoteViewTexts(
            context = context,
            notification = notification,
            packageName = packageName
        ).flatMap(::splitNotificationTextLines)
        val remoteLines = extractRemoteViewTexts(notification)
            .flatMap(::splitNotificationTextLines)
        val candidateLines = linkedSetOf<String>()
        renderedLines.forEach(candidateLines::add)
        splitNotificationTextLines(
            collectNotificationText(
                notification = notification,
                fallbackTitle = fallbackTitle,
                includeRemoteViewTexts = true
            )
        ).forEach(candidateLines::add)
        remoteLines.forEach(candidateLines::add)

        val inlineCandidates = candidateLines.mapNotNull { candidate ->
            DELIVERY_ETA_INLINE_PATTERN.find(candidate)
                ?.value
                ?.let(::parseDeliveryEtaText)
        }
        val adjacentCandidates = listOfNotNull(
            extractAdjacentDeliveryEta(renderedLines),
            extractAdjacentDeliveryEta(remoteLines)
        )
        val candidates = inlineCandidates + adjacentCandidates
        if (candidates.isEmpty()) {
            return null
        }
        val minuteCandidates = candidates.filter { it.totalMinutes != null }
        return if (minuteCandidates.isNotEmpty()) {
            minuteCandidates.minByOrNull { it.totalMinutes ?: Int.MAX_VALUE }
        } else {
            candidates.firstOrNull()
        }
    }

    private fun extractAdjacentDeliveryEta(lines: List<String>): DeliveryEtaText? {
        for (index in 0 until lines.lastIndex) {
            val number = lines[index].trim()
            val unit = lines[index + 1].trim()
            if (DELIVERY_ETA_NUMBER_PATTERN.matches(number) &&
                DELIVERY_ETA_UNIT_PATTERN.matches(unit)
            ) {
                return parseDeliveryEtaText("$number $unit")
            }
        }
        return null
    }

    private fun parseDeliveryEtaText(value: String): DeliveryEtaText? {
        val normalized = value
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifBlank { null }
            ?: return null
        val match = DELIVERY_ETA_INLINE_PATTERN.find(normalized) ?: return DeliveryEtaText(
            text = normalized,
            totalMinutes = null
        )
        val amount = match.groupValues.getOrNull(1)?.toIntOrNull()
        val unitText = match.groupValues.getOrNull(2)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: "min"
        val normalizedUnit = unitText.lowercase(Locale.ROOT)
        val isMinuteUnit =
            normalizedUnit.startsWith("мин") ||
                    normalizedUnit.startsWith("min")
        return DeliveryEtaText(
            text = normalized,
            totalMinutes = amount?.takeIf { isMinuteUnit }
        )
    }

    private fun composeTwoGisVisibleSecondaryText(
        leadingText: String?,
        etaDistanceText: String?,
        fallbackText: String
    ): String? {
        val normalizedLeading = leadingText
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            .orEmpty()
        val normalizedEtaDistance = etaDistanceText
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            .orEmpty()
        val normalizedFallback = fallbackText
            .replace(Regex("\\s+"), " ")
            .trim()

        return when {
            normalizedLeading.isNotEmpty() && normalizedEtaDistance.isNotEmpty() ->
                "$normalizedLeading · $normalizedEtaDistance"
            normalizedEtaDistance.isNotEmpty() -> normalizedEtaDistance
            normalizedLeading.isNotEmpty() -> normalizedLeading
            normalizedFallback.isNotEmpty() -> normalizedFallback
            else -> null
        }
    }

    private fun resolveTwoGisRemoteViewMiniTextPair(
        notification: Notification,
        displayTitle: String,
        displayText: String,
        parserDictionary: LiveParserDictionary,
        preferInstructionPrimary: Boolean = false
    ): SamsungMiniTextPair? {
        val titleLines = splitNotificationTextLines(displayTitle)
        val displayLines = splitNotificationTextLines(displayText)
        val remoteLines = extractRemoteViewTexts(notification)
            .flatMap(::splitNotificationTextLines)
            .filterNot(::isTwoGisAuxiliaryLine)

        val candidateLines = linkedSetOf<String>()
        titleLines.forEach(candidateLines::add)
        displayLines.forEach(candidateLines::add)
        remoteLines.forEach(candidateLines::add)
        if (candidateLines.isEmpty()) {
            return null
        }

        if (!preferInstructionPrimary) {
            val primary = sequenceOf(
                candidateLines.firstOrNull { candidate ->
                    isNavigationDistanceText(candidate, parserDictionary)
                },
                pickFirstTwoGisNonAuxiliaryLine(displayLines),
                pickFirstTwoGisNonAuxiliaryLine(remoteLines),
                pickFirstTwoGisNonAuxiliaryLine(titleLines),
                candidateLines.firstOrNull { candidate ->
                    !isTwoGisAuxiliaryLine(candidate)
                },
                candidateLines.firstOrNull()
            ).firstOrNull { !it.isNullOrEmpty() } ?: return null

            val secondary = sequenceOf(
                displayLines.drop(1).firstOrNull { candidate ->
                    !isEquivalentText(candidate, primary) &&
                            !isTwoGisAuxiliaryLine(candidate)
                },
                pickFirstTwoGisDescriptiveLine(
                    lines = displayLines,
                    parserDictionary = parserDictionary,
                    excludedText = primary
                ),
                pickFirstTwoGisDescriptiveLine(
                    lines = remoteLines,
                    parserDictionary = parserDictionary,
                    excludedText = primary
                ),
                pickFirstTwoGisDescriptiveLine(
                    lines = titleLines,
                    parserDictionary = parserDictionary,
                    excludedText = primary
                ),
                candidateLines.firstOrNull { candidate ->
                    !isEquivalentText(candidate, primary) &&
                            !isNavigationDistanceText(candidate, parserDictionary) &&
                            !isTwoGisAuxiliaryLine(candidate)
                }
            ).firstOrNull { candidate ->
                !candidate.isNullOrEmpty() && !isEquivalentText(candidate, primary)
            } ?: return null

            return SamsungMiniTextPair(primaryText = primary, secondaryText = secondary)
        }

        val combinedText = buildString {
            if (displayTitle.isNotBlank()) {
                appendLine(displayTitle)
            }
            if (displayText.isNotBlank()) {
                appendLine(displayText)
            }
            remoteLines.forEach(::appendLine)
        }

        val primary = sequenceOf(
            extractNavigationInstructionToken(combinedText, parserDictionary),
            displayLines.firstNotNullOfOrNull { candidate ->
                extractTwoGisRouteTextCandidate(candidate, parserDictionary)
            },
            remoteLines.firstNotNullOfOrNull { candidate ->
                extractTwoGisRouteTextCandidate(candidate, parserDictionary)
            },
            titleLines.firstNotNullOfOrNull { candidate ->
                extractTwoGisRouteTextCandidate(candidate, parserDictionary)
            },
            pickFirstTwoGisDescriptiveLine(displayLines, parserDictionary),
            pickFirstTwoGisDescriptiveLine(remoteLines, parserDictionary),
            pickFirstTwoGisDescriptiveLine(titleLines, parserDictionary),
            pickFirstTwoGisNonAuxiliaryLine(displayLines),
            pickFirstTwoGisNonAuxiliaryLine(remoteLines),
            pickFirstTwoGisNonAuxiliaryLine(titleLines),
            candidateLines.firstOrNull { candidate ->
                !isTwoGisAuxiliaryLine(candidate)
            },
            candidateLines.firstOrNull()
        ).firstOrNull { !it.isNullOrEmpty() } ?: return null

        val secondary = sequenceOf(
            displayLines.firstOrNull { candidate ->
                !isEquivalentText(candidate, primary) &&
                        isNavigationDistanceText(candidate, parserDictionary)
            },
            remoteLines.firstOrNull { candidate ->
                !isEquivalentText(candidate, primary) &&
                        isNavigationDistanceText(candidate, parserDictionary)
            },
            titleLines.firstOrNull { candidate ->
                !isEquivalentText(candidate, primary) &&
                        isNavigationDistanceText(candidate, parserDictionary)
            },
            displayLines.firstNotNullOfOrNull { candidate ->
                extractTwoGisRouteTextCandidate(candidate, parserDictionary)
                    ?.takeIf { !isEquivalentText(it, primary) }
            },
            remoteLines.firstNotNullOfOrNull { candidate ->
                extractTwoGisRouteTextCandidate(candidate, parserDictionary)
                    ?.takeIf { !isEquivalentText(it, primary) }
            },
            titleLines.firstNotNullOfOrNull { candidate ->
                extractTwoGisRouteTextCandidate(candidate, parserDictionary)
                    ?.takeIf { !isEquivalentText(it, primary) }
            },
            pickFirstTwoGisDescriptiveLine(
                lines = displayLines,
                parserDictionary = parserDictionary,
                excludedText = primary
            ),
            pickFirstTwoGisDescriptiveLine(
                lines = remoteLines,
                parserDictionary = parserDictionary,
                excludedText = primary
            ),
            pickFirstTwoGisDescriptiveLine(
                lines = titleLines,
                parserDictionary = parserDictionary,
                excludedText = primary
            ),
            titleLines.drop(1).firstOrNull { candidate ->
                !isEquivalentText(candidate, primary) &&
                        !isTwoGisAuxiliaryLine(candidate)
            },
            displayLines.firstOrNull { candidate ->
                !isEquivalentText(candidate, primary) &&
                        !isTwoGisAuxiliaryLine(candidate)
            },
            remoteLines.firstOrNull { candidate ->
                !isEquivalentText(candidate, primary) &&
                        !isTwoGisAuxiliaryLine(candidate)
            },
            candidateLines.firstOrNull { candidate ->
                !isEquivalentText(candidate, primary) &&
                        !isTwoGisAuxiliaryLine(candidate)
            }
        ).firstOrNull { candidate ->
            !candidate.isNullOrEmpty() && !isEquivalentText(candidate, primary)
        } ?: return null

        return SamsungMiniTextPair(primaryText = primary, secondaryText = secondary)
    }

    private fun pickFirstTwoGisDescriptiveLine(
        lines: List<String>,
        parserDictionary: LiveParserDictionary,
        excludedText: String? = null
    ): String? {
        return lines.firstOrNull { candidate ->
            !isEquivalentText(candidate, excludedText.orEmpty()) &&
                    !isTwoGisAuxiliaryLine(candidate) &&
                    !isNavigationDistanceText(candidate, parserDictionary)
        }
    }

    private fun pickFirstTwoGisNonAuxiliaryLine(
        lines: List<String>,
        excludedText: String? = null
    ): String? {
        return lines.firstOrNull { candidate ->
            !isEquivalentText(candidate, excludedText.orEmpty()) &&
                    !isTwoGisAuxiliaryLine(candidate)
        }
    }

    private fun extractTwoGisRouteTextCandidate(
        value: String,
        parserDictionary: LiveParserDictionary
    ): String? {
        val normalized = value
            .replace(Regex("\\s+"), " ")
            .trim()
        if (normalized.isEmpty() || isTwoGisAuxiliaryLine(normalized)) {
            return null
        }

        val distanceMatch = parserDictionary.navigationDistancePattern.find(normalized)
            ?: return normalized.takeIf {
                !isNavigationDistanceText(it, parserDictionary) && !isTwoGisAuxiliaryLine(it)
            }
        if (distanceMatch.range.first != 0) {
            return null
        }

        val remainder = normalized
            .substring(distanceMatch.range.last + 1)
            .trimStart(' ', '-', '–', '—', '·', '•', ':')
            .trim()
        return remainder.takeIf { it.isNotEmpty() && !isTwoGisAuxiliaryLine(it) }
    }

    private fun splitNotificationTextLines(value: String): List<String> {
        return value
            .lineSequence()
            .map { line -> line.replace(Regex("\\s+"), " ").trim() }
            .filter { line -> line.isNotEmpty() }
            .toList()
    }

    private fun isTwoGisAuxiliaryLine(value: String): Boolean {
        val normalized = normalizeComparableText(value)
        return normalized == "2gis" ||
                isLikelyNotificationActionLabel(normalized) ||
                isRemoteViewMethodLabel(normalized)
    }

    private fun isLikelyNotificationActionLabel(normalizedValue: String): Boolean {
        return normalizedValue == "finish route" ||
                normalizedValue == "end route" ||
                normalizedValue == "stop navigation" ||
                normalizedValue.contains("route") ||
                normalizedValue.contains("navigation")
    }

    private fun isRemoteViewMethodLabel(normalizedValue: String): Boolean {
        return normalizedValue == "settext" ||
                normalizedValue == "setcharsequence" ||
                normalizedValue.startsWith("settext ") ||
                normalizedValue.startsWith("setcharsequence ")
    }

    private fun resolveRemoteViewMiniTextPair(
        notification: Notification,
        fallbackTitle: String,
        parserDictionary: LiveParserDictionary,
        smartRuleId: String?,
        compactPrimaryText: String,
        displayTitle: String,
        displayText: String,
        smartShortTextOverride: String?,
        hasProgress: Boolean
    ): SamsungMiniTextPair? {
        val remoteTexts = extractRemoteViewTexts(notification)
        if (remoteTexts.isEmpty()) {
            return null
        }

        if (smartRuleId == "navigation") {
            val combinedText = collectNotificationText(
                notification = notification,
                fallbackTitle = fallbackTitle,
                includeRemoteViewTexts = true
            )
            val primary = sequenceOf(
                smartShortTextOverride?.trim()?.takeIf {
                    isNavigationDistanceText(it, parserDictionary)
                },
                extractNavigationDistanceText(
                    notification = notification,
                    fallbackTitle = fallbackTitle,
                    parserDictionary = parserDictionary
                ),
                displayText.trim().takeIf { isNavigationDistanceText(it, parserDictionary) },
                compactPrimaryText.trim().takeIf { isNavigationDistanceText(it, parserDictionary) },
                remoteTexts.firstOrNull { candidate ->
                    isNavigationDistanceText(candidate, parserDictionary)
                }?.trim()
            ).firstOrNull { !it.isNullOrEmpty() }

            val secondary = sequenceOf(
                extractNavigationInstructionToken(combinedText, parserDictionary),
                displayTitle.trim(),
                displayText.trim(),
                compactPrimaryText.trim(),
                remoteTexts.firstOrNull { candidate ->
                    !isEquivalentText(candidate, primary) &&
                            !isNavigationDistanceText(candidate, parserDictionary)
                }?.trim()
            ).firstOrNull { candidate ->
                !candidate.isNullOrEmpty() &&
                        !isEquivalentText(candidate, primary) &&
                        !isNavigationDistanceText(candidate, parserDictionary)
            }

            return if (!primary.isNullOrBlank() && !secondary.isNullOrBlank()) {
                SamsungMiniTextPair(primaryText = primary, secondaryText = secondary)
            } else {
                null
            }
        }

        val primary = sequenceOf(
            compactPrimaryText.trim().takeIf { candidate ->
                candidate.isNotEmpty() && !isEquivalentText(candidate, fallbackTitle)
            },
            displayTitle.trim().takeIf { candidate ->
                candidate.isNotEmpty() && !isEquivalentText(candidate, fallbackTitle)
            },
            remoteTexts.firstOrNull()?.trim()
        ).firstOrNull { !it.isNullOrEmpty() } ?: return null

        val secondary = sequenceOf(
            smartShortTextOverride?.trim()?.takeIf { !hasProgress },
            remoteTexts.firstOrNull { candidate ->
                !isEquivalentText(candidate, primary)
            }?.trim(),
            displayText.trim().takeIf {
                it.isNotEmpty() && !isGenericLiveUpdatePlaceholder(it)
            }
        ).firstOrNull { candidate ->
            !candidate.isNullOrEmpty() && !isEquivalentText(candidate, primary)
        }

        return if (!secondary.isNullOrBlank()) {
            SamsungMiniTextPair(primaryText = primary, secondaryText = secondary)
        } else {
            null
        }
    }

    private fun isNavigationDistanceText(
        value: String?,
        parserDictionary: LiveParserDictionary
    ): Boolean {
        val normalized = value?.trim().orEmpty()
        if (normalized.isEmpty()) {
            return false
        }
        return parserDictionary.navigationDistancePattern.containsMatchIn(normalized) ||
                NAVIGATION_DISTANCE_PATTERN.containsMatchIn(normalized)
    }

    private fun isEquivalentText(left: String?, right: String?): Boolean {
        val normalizedLeft = normalizeComparableText(left)
        val normalizedRight = normalizeComparableText(right)
        return normalizedLeft.isNotEmpty() &&
                normalizedRight.isNotEmpty() &&
                normalizedLeft == normalizedRight
    }

    private fun normalizeComparableText(value: String?): String {
        return value.orEmpty()
            .replace(Regex("\\s+"), " ")
            .trim()
            .lowercase(Locale.ROOT)
    }

    private fun isGenericLiveUpdatePlaceholder(value: String?): Boolean {
        return isEquivalentText(value, "Live update in progress")
    }

    private fun extractWeatherDayToken(
        text: String,
        parserDictionary: LiveParserDictionary
    ): String? {
        val match = parserDictionary.weatherDayPattern.find(text) ?: return null
        return match.value.trim().ifBlank { null }
    }

    private fun extractWeatherConditionToken(
        text: String,
        parserDictionary: LiveParserDictionary
    ): String? {
        val match = parserDictionary.weatherConditionPattern.find(text) ?: return null
        return match.value.trim().ifBlank { null }
    }

    private fun extractWeatherConditionEmoji(
        text: String,
        parserDictionary: LiveParserDictionary
    ): String? {
        return when {
            parserDictionary.weatherConditionThunderPattern.containsMatchIn(text) -> "\u26c8\ufe0f"
            parserDictionary.weatherConditionRainPattern.containsMatchIn(text) -> "\ud83c\udf27\ufe0f"
            parserDictionary.weatherConditionSnowPattern.containsMatchIn(text) -> "\u2744\ufe0f"
            parserDictionary.weatherConditionFogPattern.containsMatchIn(text) -> "\ud83c\udf2b\ufe0f"
            parserDictionary.weatherConditionWindPattern.containsMatchIn(text) -> "\ud83c\udf2c\ufe0f"
            parserDictionary.weatherConditionSunPattern.containsMatchIn(text) -> "\u2600\ufe0f"
            parserDictionary.weatherConditionCloudPattern.containsMatchIn(text) -> "\u2601\ufe0f"
            else -> null
        }
    }

    private fun applySmallIcon(
        context: Context,
        builder: NotificationCompat.Builder,
        sourceIcon: IconCompat?
    ) {
        builder.setSmallIcon(
            sourceIcon ?: IconCompat.createWithResource(context, R.drawable.ic_stat_liveupdate)
        )
    }

    private fun resolveSourceSmallIcon(context: Context, sbn: StatusBarNotification): IconCompat? {
        val source = sbn.notification
        val packageContext = runCatching {
            context.createPackageContext(sbn.packageName, 0)
        }.getOrNull()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val frameworkSmallIcon = source.smallIcon
            if (frameworkSmallIcon != null) {
                iconToBitmap(packageContext ?: context, frameworkSmallIcon)?.let { bitmap ->
                    runCatching { IconCompat.createWithBitmap(bitmap) }.getOrNull()?.let { return it }
                }
                try {
                    return IconCompat.createFromIcon(context, frameworkSmallIcon)
                } catch (_: Exception) {
                }
            }
        }

        val legacyIconRes = source.icon
        if (legacyIconRes == 0) {
            return null
        }

        packageContext?.let { packageCtx ->
            runCatching {
                packageCtx.getDrawable(legacyIconRes)?.let(::drawableToBitmap)
            }.getOrNull()?.let { bitmap ->
                runCatching { IconCompat.createWithBitmap(bitmap) }.getOrNull()?.let { return it }
            }
        }

        return try {
            IconCompat.createWithResource(
                (packageContext ?: context).resources,
                sbn.packageName,
                legacyIconRes
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun resolveAppSmallIcon(context: Context, packageName: String): IconCompat? {
        return resolveAppIconAssets(context, packageName)?.smallIcon
    }

    private fun resolveAppLargeIconBitmap(context: Context, packageName: String): Bitmap? {
        return resolveAppIconAssets(context, packageName)?.largeIconBitmap
    }

    private fun resolveAppIconAssets(context: Context, packageName: String): AppIconAssets? {
        val normalizedPackage = packageName.trim()
        if (normalizedPackage.isEmpty()) {
            return null
        }

        synchronized(appIconCacheLock) {
            appIconCache[normalizedPackage]?.let { return it }
            if (missingAppIconPackages.contains(normalizedPackage)) {
                return null
            }
        }

        val resolved = try {
            val appInfo = context.packageManager.getApplicationInfo(normalizedPackage, 0)
            if (appInfo.icon == 0) {
                null
            } else {
                val packageContext = context.createPackageContext(normalizedPackage, 0)
                val samsungTrayBitmap = resolveSamsungTrayIconBitmap(
                    context = context,
                    packageName = normalizedPackage
                )
                val resourceIcon = runCatching {
                    IconCompat.createWithResource(
                        packageContext.resources,
                        normalizedPackage,
                        appInfo.icon
                    )
                }.getOrNull()
                val bitmap = runCatching {
                    packageContext.getDrawable(appInfo.icon)?.let { drawable ->
                        drawableToBitmap(drawable, clipAdaptiveIcon = true)
                    }
                }.getOrNull()
                val smallIcon = samsungTrayBitmap
                    ?.let { runCatching { IconCompat.createWithBitmap(it) }.getOrNull() }
                    ?: resourceIcon
                    ?: bitmap?.let { runCatching { IconCompat.createWithBitmap(it) }.getOrNull() }
                val largeIconBitmap = bitmap ?: samsungTrayBitmap

                if (smallIcon == null && largeIconBitmap == null) {
                    null
                } else {
                    AppIconAssets(
                        smallIcon = smallIcon,
                        largeIconBitmap = largeIconBitmap
                    )
                }
            }
        } catch (_: Exception) {
            null
        }

        synchronized(appIconCacheLock) {
            if (resolved != null) {
                appIconCache[normalizedPackage] = resolved
            } else {
                missingAppIconPackages.add(normalizedPackage)
            }
        }

        return resolved
    }

    // Follow nowbar-sdk on Samsung and prefer the icon-tray variant for small app icons.
    private fun resolveSamsungTrayIconBitmap(
        context: Context,
        packageName: String
    ): Bitmap? {
        return runCatching {
            val method = context.packageManager.javaClass.getMethod(
                "semGetApplicationIconForIconTray",
                String::class.java,
                Int::class.javaPrimitiveType
            )
            val drawable = method.invoke(
                context.packageManager,
                packageName,
                SAMSUNG_TRAY_ICON_SIZE
            ) as? Drawable
            drawable?.let(::drawableToBitmap)
        }.getOrNull()
    }

    private fun analyzeBitmapContrast(bitmap: Bitmap): BitmapContrastStats {
        if (bitmap.width <= 0 || bitmap.height <= 0) {
            return BitmapContrastStats(isNearlyWhite = false, visibleRatio = 0f)
        }

        val sampleColumns = minOf(bitmap.width, 24)
        val sampleRows = minOf(bitmap.height, 24)
        var visible = 0
        var light = 0
        val total = sampleColumns * sampleRows
        for (row in 0 until sampleRows) {
            val y = ((row + 0.5f) * bitmap.height / sampleRows)
                .toInt()
                .coerceIn(0, bitmap.height - 1)
            for (column in 0 until sampleColumns) {
                val x = ((column + 0.5f) * bitmap.width / sampleColumns)
                    .toInt()
                    .coerceIn(0, bitmap.width - 1)
                val color = bitmap.getPixel(x, y)
                if (Color.alpha(color) < 40) {
                    continue
                }
                visible += 1
                val luminance = (
                        Color.red(color) * 0.2126f +
                                Color.green(color) * 0.7152f +
                                Color.blue(color) * 0.0722f
                        ) / 255f
                if (luminance >= 0.9f) {
                    light += 1
                }
            }
        }
        val visibleRatio = if (total == 0) 0f else visible.toFloat() / total.toFloat()
        val lightRatio = if (visible == 0) 0f else light.toFloat() / visible.toFloat()
        return BitmapContrastStats(
            isNearlyWhite = visible > 0 && lightRatio >= 0.86f,
            visibleRatio = visibleRatio
        )
    }

    private fun placeLightGlyphOnContrastBackground(source: Bitmap): Bitmap {
        val result = Bitmap.createBitmap(
            source.width.coerceAtLeast(1),
            source.height.coerceAtLeast(1),
            Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(result)
        val size = minOf(result.width, result.height).toFloat()
        val left = (result.width - size) / 2f
        val top = (result.height - size) / 2f
        val bounds = RectF(left, top, left + size, top + size)
        canvas.drawOval(bounds, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(38, 48, 47)
        })
        val inset = size * 0.12f
        canvas.drawBitmap(
            source,
            null,
            RectF(
                bounds.left + inset,
                bounds.top + inset,
                bounds.right - inset,
                bounds.bottom - inset
            ),
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        )
        return result
    }

    private fun resolveSourceLargeIconBitmap(context: Context, notification: Notification): Bitmap? {
        val extras = notification.extras
        val fromExtras = extras.get(Notification.EXTRA_LARGE_ICON)
        when (fromExtras) {
            is Bitmap -> return fromExtras
            is android.graphics.drawable.Icon -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    iconToBitmap(context, fromExtras)?.let { return it }
                }
            }
        }

        val fromBigExtras = extras.get(Notification.EXTRA_LARGE_ICON_BIG)
        when (fromBigExtras) {
            is Bitmap -> return fromBigExtras
            is android.graphics.drawable.Icon -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    iconToBitmap(context, fromBigExtras)?.let { return it }
                }
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            notification.getLargeIcon()?.let { return iconToBitmap(context, it) }
        }

        @Suppress("DEPRECATION")
        return notification.largeIcon
    }

    private fun resolveRemoteDrawableAssets(
        context: Context,
        sbn: StatusBarNotification
    ): RemoteDrawableAssets? {
        val packageContext = try {
            context.createPackageContext(sbn.packageName, 0)
        } catch (_: Exception) {
            return null
        }

        val resources = packageContext.resources
        val source = sbn.notification
        val drawableResId =
            extractFirstRemoteDrawableResId(source.contentView, resources)
                ?: extractFirstRemoteDrawableResId(source.bigContentView, resources)
                ?: extractFirstRemoteDrawableResId(source.headsUpContentView, resources)
                ?: return null

        val rawBitmap = try {
            packageContext.getDrawable(drawableResId)?.let { drawable ->
                drawableToBitmap(drawable)
            }
        } catch (_: Exception) {
            null
        }
        val bitmap = rawBitmap?.let(::tintBitmapWhite)
        val icon = bitmap?.let {
            runCatching { IconCompat.createWithBitmap(it) }.getOrNull()
        } ?: runCatching {
            IconCompat.createWithResource(resources, sbn.packageName, drawableResId)
        }.getOrNull()

        if (icon == null && bitmap == null) {
            return null
        }
        return RemoteDrawableAssets(
            icon = icon,
            bitmap = bitmap
        )
    }

    private fun iconToBitmap(context: Context, icon: android.graphics.drawable.Icon): Bitmap? {
        return try {
            icon.loadDrawable(context)?.let(::drawableToBitmap)
        } catch (_: Exception) {
            null
        }
    }

    private fun drawableToBitmap(
        drawable: Drawable,
        clipAdaptiveIcon: Boolean = false
    ): Bitmap {
        if (drawable is android.graphics.drawable.BitmapDrawable && drawable.bitmap != null) {
            return drawable.bitmap
        }
        if (clipAdaptiveIcon &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            drawable is AdaptiveIconDrawable
        ) {
            return adaptiveIconToBitmap(drawable)
        }
        val width = drawable.intrinsicWidth.coerceAtLeast(1).coerceAtMost(512)
        val height = drawable.intrinsicHeight.coerceAtLeast(1).coerceAtMost(512)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bitmap
    }

    private fun adaptiveIconToBitmap(drawable: AdaptiveIconDrawable): Bitmap {
        val size = maxOf(
            drawable.intrinsicWidth.coerceAtLeast(1),
            drawable.intrinsicHeight.coerceAtLeast(1)
        ).coerceAtMost(512)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, size, size)

        val originalMask = Path(drawable.iconMask)
        val maskBounds = RectF()
        originalMask.computeBounds(maskBounds, true)
        if (maskBounds.width() <= 0f || maskBounds.height() <= 0f) {
            drawable.draw(canvas)
            return bitmap
        }

        val normalizedBounds = RectF(0f, 0f, maskBounds.width(), maskBounds.height())
        val scale = minOf(
            size / normalizedBounds.width(),
            size / normalizedBounds.height()
        )
        val dx = (size - normalizedBounds.width() * scale) / 2f
        val dy = (size - normalizedBounds.height() * scale) / 2f
        val maskMatrix = Matrix().apply {
            postTranslate(-maskBounds.left, -maskBounds.top)
            postScale(scale, scale)
            postTranslate(dx, dy)
        }
        val scaledMask = Path()
        originalMask.transform(maskMatrix, scaledMask)

        canvas.save()
        canvas.clipPath(scaledMask)
        drawable.draw(canvas)
        canvas.restore()
        return bitmap
    }

    private fun tintBitmapWhite(source: Bitmap): Bitmap {
        val mutableSource =
            if (source.config == Bitmap.Config.ARGB_8888 && source.isMutable) {
                source
            } else {
                source.copy(Bitmap.Config.ARGB_8888, true)
            } ?: source

        val result = Bitmap.createBitmap(
            mutableSource.width,
            mutableSource.height,
            Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(result)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
        }
        canvas.drawBitmap(mutableSource, 0f, 0f, paint)
        return result
    }

    private fun extractRenderedRemoteViewTexts(
        context: Context,
        notification: Notification,
        packageName: String
    ): List<String> {
        val remoteViews = listOfNotNull(
            notification.contentView,
            notification.bigContentView,
            notification.headsUpContentView
        )
        if (remoteViews.isEmpty()) {
            return emptyList()
        }

        val packageContext = runCatching {
            context.createPackageContext(packageName, Context.CONTEXT_RESTRICTED)
        }.getOrElse {
            context
        }
        val applyContexts = listOf(context, packageContext)
            .distinctBy { it.packageName }
        val values = linkedSetOf<String>()
        for (remoteView in remoteViews) {
            for (applyContext in applyContexts) {
                val root = runCatching {
                    val parent = FrameLayout(applyContext)
                    remoteView.apply(applyContext, parent)
                }.getOrNull() ?: continue
                collectRenderedTextViews(root, values)
            }
        }
        return values.toList()
    }

    private fun collectRenderedTextViews(view: View, values: MutableSet<String>) {
        if (view is TextView) {
            val normalized = NotificationTextNormalizer.normalize(view.text)
            if (!normalized.isNullOrEmpty()) {
                values.add(normalized)
            }
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                collectRenderedTextViews(view.getChildAt(index), values)
            }
        }
    }

    private fun extractRemoteViewTexts(notification: Notification): List<String> {
        val values = linkedSetOf<String>()
        val remoteViews = listOfNotNull(
            notification.contentView,
            notification.bigContentView,
            notification.headsUpContentView
        )

        for (rv in remoteViews) {
            val actions = getRemoteViewActions(rv)
            for (action in actions) {
                val fields = collectAllDeclaredFields(action.javaClass)
                val methodName = fields.firstNotNullOfOrNull { field ->
                    val normalized = field.name.removePrefix("m").lowercase(Locale.ROOT)
                    if (normalized != "methodname") {
                        null
                    } else {
                        runCatching {
                            field.isAccessible = true
                            field.get(action) as? String
                        }.getOrNull()
                    }
                }?.lowercase(Locale.ROOT).orEmpty()
                val likelyTextAction =
                    methodName.contains("settext") || methodName.contains("setcharsequence")

                for (field in fields) {
                    val fieldName = field.name.removePrefix("m").lowercase(Locale.ROOT)
                    val value = runCatching {
                        field.isAccessible = true
                        field.get(action)
                    }.getOrNull()
                    when (value) {
                        is CharSequence -> {
                            val normalized = NotificationTextNormalizer.normalize(value)
                            if (!normalized.isNullOrEmpty()) {
                                if (!shouldSkipRemoteViewText(fieldName, normalized, methodName) &&
                                    (likelyTextAction || field.name.contains("text", ignoreCase = true))
                                ) {
                                    values.add(normalized)
                                }
                            }
                        }

                        is Array<*> -> {
                            value.filterIsInstance<CharSequence>()
                                .mapNotNull { NotificationTextNormalizer.normalize(it) }
                                .forEach(values::add)
                        }
                    }
                }
            }
        }
        return values.toList()
    }

    private fun shouldSkipRemoteViewText(
        fieldName: String,
        text: String,
        methodName: String
    ): Boolean {
        val normalizedText = text.lowercase(Locale.ROOT)
        return fieldName == "methodname" ||
                normalizedText == methodName ||
                isRemoteViewMethodLabel(normalizedText)
    }

    private fun extractFirstRemoteDrawableResId(
        rv: android.widget.RemoteViews?,
        resources: android.content.res.Resources
    ): Int? {
        val actions = getRemoteViewActions(rv)
        if (actions.isEmpty()) {
            return null
        }

        for (action in actions) {
            val fields = collectAllDeclaredFields(action.javaClass)
            val actionClassName = action.javaClass.name.lowercase(Locale.ROOT)
            var methodName = ""
            val candidates = mutableListOf<Pair<String, Int>>()

            for (field in fields) {
                val value = runCatching {
                    field.isAccessible = true
                    field.get(action)
                }.getOrNull() ?: continue
                val normalizedName = field.name.removePrefix("m").lowercase(Locale.ROOT)
                if (normalizedName == "methodname" && value is String) {
                    methodName = value.lowercase(Locale.ROOT)
                }
                candidates.addAll(extractDrawableResIdCandidates(value, normalizedName))
            }

            val looksLikeImageAction =
                methodName.contains("icon") ||
                        methodName.contains("image") ||
                        methodName.contains("drawable") ||
                        actionClassName.contains("icon") ||
                        actionClassName.contains("image") ||
                        actionClassName.contains("drawable")
            if (!looksLikeImageAction) {
                continue
            }

            for ((fieldName, resId) in candidates) {
                val isResourceField =
                    fieldName.contains("res") ||
                            fieldName.contains("icon") ||
                            fieldName.contains("drawable") ||
                            fieldName.contains("value")
                if (!isResourceField) {
                    continue
                }
                if (isDrawableResource(resources, resId)) {
                    return resId
                }
            }
        }
        return null
    }

    private fun extractDrawableResIdCandidates(value: Any, fieldName: String): List<Pair<String, Int>> {
        val candidates = mutableListOf<Pair<String, Int>>()
        when (value) {
            is Int -> {
                if (value > 0) {
                    candidates += fieldName to value
                }
            }

            is IntArray -> {
                value.filter { it > 0 }.forEachIndexed { index, item ->
                    candidates += "$fieldName:$index" to item
                }
            }

            is Array<*> -> {
                value.forEachIndexed { index, item ->
                    if (item != null) {
                        candidates += extractDrawableResIdCandidates(item, "$fieldName:$index")
                    }
                }
            }

            is List<*> -> {
                value.forEachIndexed { index, item ->
                    if (item != null) {
                        candidates += extractDrawableResIdCandidates(item, "$fieldName:$index")
                    }
                }
            }

            else -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
                    value is android.graphics.drawable.Icon &&
                    value.type == android.graphics.drawable.Icon.TYPE_RESOURCE
                ) {
                    val resId = value.resId
                    if (resId > 0) {
                        candidates += "$fieldName:icon" to resId
                    }
                }
            }
        }
        return candidates
    }

    private fun getRemoteViewActions(rv: android.widget.RemoteViews?): List<Any> {
        rv ?: return emptyList()
        return try {
            val actionsField = rv.javaClass.getDeclaredField("mActions")
            actionsField.isAccessible = true
            (actionsField.get(rv) as? List<*>)?.filterNotNull() ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun collectAllDeclaredFields(clazz: Class<*>): List<java.lang.reflect.Field> {
        val fields = mutableListOf<java.lang.reflect.Field>()
        var current: Class<*>? = clazz
        while (current != null && current != Any::class.java) {
            fields.addAll(current.declaredFields)
            current = current.superclass
        }
        return fields
    }

    private fun isDrawableResource(resources: android.content.res.Resources, resId: Int): Boolean {
        return try {
            val typeName = resources.getResourceTypeName(resId)
            typeName == "drawable" || typeName == "mipmap"
        } catch (_: Exception) {
            false
        }
    }

    private fun buildCopyOtpAction(
        context: Context,
        sbn: StatusBarNotification,
        otpCode: String
    ): NotificationCompat.Action {
        val copyIntent = Intent(context, OtpCopyReceiver::class.java).apply {
            action = OtpCopyReceiver.ACTION_COPY_OTP
            putExtra(OtpCopyReceiver.EXTRA_OTP_CODE, otpCode)
        }

        val pendingIntent = PendingIntent.getBroadcast(
            context,
            mirrorIdForKey("${sbn.key}:otp_copy"),
            copyIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Action.Builder(
            IconCompat.createWithResource(context, R.drawable.ic_content_copy_24),
            otpActionLabel(context),
            pendingIntent
        ).build()
    }

    private fun otpActionLabel(context: Context): String {
        return NativeAppStrings.text(context, "Copy code", "Скопировать код", "Copiar código", "Code kopieren")
    }

    private fun copySourceActions(
        context: Context,
        source: Notification,
        builder: NotificationCompat.Builder,
        maxActions: Int,
        preferMediaControls: Boolean = false,
        mediaPlaybackIsPlaying: Boolean? = null,
        useMediaActionSymbols: Boolean = false,
        progressSourceKey: String? = null
    ) {
        val actions = source.actions
            ?.filter { action -> action.remoteInputs.isNullOrEmpty() }
            ?: return
        if (actions.isEmpty()) {
            return
        }

        val safeMaxActions = maxActions.coerceAtLeast(0)
        if (safeMaxActions == 0) {
            return
        }

        if (preferMediaControls) {
            val preferredMediaActions = selectPreferredMediaActions(
                context = context,
                actions = actions.toList(),
                isPlaying = mediaPlaybackIsPlaying,
                useSymbols = useMediaActionSymbols
            )
            if (preferredMediaActions.isNotEmpty()) {
                preferredMediaActions
                    .take(safeMaxActions)
                    .forEach { preferredAction ->
                        val compatAction = toCompatAction(
                            context = context,
                            frameworkAction = preferredAction.action,
                            titleOverride = preferredAction.shortTitle
                        ) ?: return@forEach
                        builder.addAction(compatAction)
                    }
                return
            }
        }

        actions
            .withIndex()
            .sortedWith(
                compareByDescending<IndexedValue<Notification.Action>> {
                    hasRemoteInput(it.value)
                }.thenBy { it.index }
            )
            .take(safeMaxActions)
            .forEach { (_, frameworkAction) ->
            val compatAction = toCompatAction(frameworkAction = frameworkAction, context = context, progressSourceKey = progressSourceKey) ?: return@forEach
            builder.addAction(compatAction)
        }
    }

    private fun addReplyActionIfNotAlreadyCopied(
        source: Notification,
        builder: NotificationCompat.Builder,
        mirrorKey: String? = null,
        context: Context? = null
    ) {
        val actions = source.actions ?: return
        val replyAction = actions
            .firstOrNull { action ->
                !action.remoteInputs.isNullOrEmpty() && action.actionIntent != null
            }
            ?: return
        val compatAction = toCompatAction(replyAction, mirrorKey = mirrorKey, context = context) ?: return
        builder.addAction(compatAction)
    }

    /**
     * Round 118: copies the source's plain actions onto a chat
     * mirror, so they work from the shade / Now Bar expansion too.
     * Chat mirrors only — a mirror is replyable exactly when its
     * source carries a RemoteInput action. Gating here keeps
     * media/download mirrors untouched: their actions are already
     * handled by their own paths, and duplicating them as plain
     * buttons would double the controls. Plain actions keep
     * their original intent verbatim (toCompatAction only proxies
     * RemoteInput actions), which is exactly what tapping the
     * action on the original notification does.
     *
     * Round 133: the round-118 name promised "IfNotAlreadyCopied"
     * but the body never checked. buildMirroredNotification
     * already copies every plain action earlier via
     * copySourceActions (capped at MAX_MIRRORED_ACTIONS), so
     * this append duplicated them — Messenger showed
     * [Like, Mute, Reply, Like, Mute]. Now the builder's
     * current actions are snapshotted (a throwaway build; the
     * builder itself is untouched) and any plain action whose
     * normalized title and intent already match is skipped.
     * Plains beyond copySourceActions' cap are still added, so
     * a late plain action (e.g. a 4th "mark as read") is not
     * lost. If the snapshot build ever throws, the fallback is
     * the old behavior (add everything) rather than dropping
     * buttons. The chat-rebuild path (forceUpdateChatUi) passes
     * requireReplyAction = false: it never runs
     * copySourceActions, and a chat thread's plain actions must
     * show even when the source currently carries no reply
     * action.
     */
    private fun addPlainActionsIfNotAlreadyCopied(
        source: Notification,
        builder: NotificationCompat.Builder,
        mirrorKey: String? = null,
        context: Context? = null,
        requireReplyAction: Boolean = true
    ) {
        val actions = source.actions ?: return
        if (requireReplyAction &&
            actions.none { hasRemoteInput(it) && it.actionIntent != null }
        ) return
        val existing = runCatching { builder.build().actions }.getOrNull().orEmpty()
        actions.filter { action ->
            action.actionIntent != null &&
                !hasRemoteInput(action) &&
                !NotificationTextNormalizer.normalize(action.title).isNullOrBlank()
        }.forEach { action ->
            val title = NotificationTextNormalizer.normalize(action.title)
            val alreadyPresent = existing.any { existingAction ->
                NotificationTextNormalizer.normalize(existingAction.title) == title &&
                    (existingAction.actionIntent == null ||
                        existingAction.actionIntent == action.actionIntent)
            }
            if (alreadyPresent) return@forEach
            val compatAction = toCompatAction(action, mirrorKey = mirrorKey, context = context)
                ?: return@forEach
            builder.addAction(compatAction)
        }
    }

    private fun hasRemoteInput(action: Notification.Action): Boolean {
        return !action.remoteInputs.isNullOrEmpty() ||
                !action.dataOnlyRemoteInputs.isNullOrEmpty()
    }

    private fun selectPreferredMediaActions(
        context: Context,
        actions: List<Notification.Action>,
        isPlaying: Boolean?,
        useSymbols: Boolean
    ): List<MediaPreferredAction> {
        if (actions.isEmpty()) {
            return emptyList()
        }

        val indexed = actions.withIndex()
            .filter { it.value.actionIntent != null }
            .toList()
        if (indexed.isEmpty()) {
            return emptyList()
        }

        val usedIndexes = mutableSetOf<Int>()

        fun pickByKeywords(keywords: List<String>): Notification.Action? {
            val candidate = indexed.firstOrNull { (index, action) ->
                if (index in usedIndexes) {
                    return@firstOrNull false
                }
                val title = NotificationTextNormalizer.normalize(action.title)
                    ?.lowercase(Locale.ROOT)
                    .orEmpty()
                keywords.any(title::contains)
            } ?: return null
            usedIndexes += candidate.index
            return candidate.value
        }

        val previousAction = pickByKeywords(
            listOf("previous", "prev", "назад", "пред", "rewind", "⏮")
        )
        val pauseAction = pickByKeywords(
            listOf("pause", "пауза", "⏸")
        )
        val playAction = pickByKeywords(
            listOf("play", "играть", "воспроиз", "resume", "▶", "⏯")
        )
        val nextAction = pickByKeywords(
            listOf("next", "след", "skip", "forward", "⏭")
        )

        val centerAction = when (isPlaying) {
            true -> pauseAction ?: playAction
            false -> playAction ?: pauseAction
            null -> pauseAction ?: playAction
        }

        fun actionTitle(text: String, symbol: String): String {
            return if (useSymbols) symbol else text
        }

        val centerShortTitle = when {
            centerAction != null && centerAction == playAction ->
                actionTitle(NativeAppStrings.text(context, "Play", "Play", "Reproducir", "Wiedergabe"), MEDIA_SYMBOL_PLAY)

            centerAction != null && centerAction == pauseAction ->
                actionTitle(NativeAppStrings.text(context, "Pause", "Pause", "Pausar", "Pause"), MEDIA_SYMBOL_PAUSE)

            isPlaying == false -> actionTitle(NativeAppStrings.text(context, "Play", "Play", "Reproducir", "Wiedergabe"), MEDIA_SYMBOL_PLAY)
            else -> actionTitle(NativeAppStrings.text(context, "Pause", "Pause", "Pausar", "Pause"), MEDIA_SYMBOL_PAUSE)
        }

        val ordered = listOfNotNull(
            previousAction?.let {
                MediaPreferredAction(it, actionTitle(NativeAppStrings.text(context, "Previous", "Previous", "Anterior", "Zurück"), MEDIA_SYMBOL_PREVIOUS))
            },
            centerAction?.let {
                MediaPreferredAction(
                    action = it,
                    shortTitle = centerShortTitle
                )
            },
            nextAction?.let { MediaPreferredAction(it, actionTitle(NativeAppStrings.text(context, "Next", "Next", "Siguiente", "Weiter"), MEDIA_SYMBOL_NEXT)) }
        )
        return if (ordered.size >= 2) ordered else emptyList()
    }

    private fun toCompatAction(
        frameworkAction: Notification.Action,
        titleOverride: String? = null,
        mirrorKey: String? = null,
        context: Context? = null,
        showsUserInterface: Boolean = true,
        useWearProxy: Boolean = false,
        progressSourceKey: String? = null
    ): NotificationCompat.Action? {
        if (frameworkAction.actionIntent == null) {
            return null
        }

        return try {
            val copied = NotificationCompat.Action.Builder.fromAndroidAction(frameworkAction).build()
            val actionTitle = titleOverride?.takeIf { it.isNotBlank() }
                ?: NotificationTextNormalizer.normalize(copied.title)
                ?: NotificationTextNormalizer.normalize(frameworkAction.title)
                ?: "Action"
            val actionIntent = copied.actionIntent ?: frameworkAction.actionIntent

            // Proxy Interceptor: if this action has RemoteInputs and a mirrorKey
            // is provided, reroute through ReplyInterceptReceiver so we can inject
            // a local-echo "Me" message before forwarding to the original app.
            val hasRemoteInputs = !frameworkAction.remoteInputs.isNullOrEmpty()
            val effectiveIntent = if (hasRemoteInputs && mirrorKey != null && actionIntent != null && context != null) {
                createProxyReplyPendingIntent(
                    context,
                    actionIntent,
                    mirrorKey,
                    frameworkAction.remoteInputs!!.first().resultKey,
                    actionTitle,
                    frameworkAction.remoteInputs!!.first().label?.toString(),
                    useWearProxy
                ) ?: actionIntent
            } else if (!hasRemoteInputs && progressSourceKey != null && context != null) {
                // Progress mirrors proxy their plain actions too
                // (round 66): the tap must be observable, because a
                // cancelled download leaves its snoozed source record
                // behind and nothing else reports that it ended.
                createProgressActionPendingIntent(
                    context,
                    actionIntent,
                    progressSourceKey,
                    actionTitle
                ) ?: actionIntent
            } else {
                actionIntent
            }

            val builder = NotificationCompat.Action.Builder(
                transparentActionIcon,
                actionTitle,
                effectiveIntent
            )

            // Forward RemoteInput descriptors so that Wear OS can display
            // an inline reply keyboard for messaging notifications.
            frameworkAction.remoteInputs?.forEach { frameworkRemoteInput ->
                val compatRemoteInput = RemoteInputCompat.Builder(frameworkRemoteInput.resultKey)
                    .setLabel(frameworkRemoteInput.label)
                    .setAllowFreeFormInput(frameworkRemoteInput.allowFreeFormInput)
                if (frameworkRemoteInput.choices != null && frameworkRemoteInput.choices.isNotEmpty()) {
                    compatRemoteInput.setChoices(frameworkRemoteInput.choices)
                }
                builder.addRemoteInput(compatRemoteInput.build())
            }

            // Reply action flags: Wear-facing copies pass
            // showsUserInterface=false (without it the watch assumes the
            // intent opens a phone Activity and kills its inline UI), while
            // phone-facing copies keep true so One UI can render its native
            // inline reply editor in the shade / Now Bar like a normal
            // notification instead of just firing the intent.
            if (hasRemoteInputs) {
                builder.setShowsUserInterface(showsUserInterface)
                builder.setAllowGeneratedReplies(true)
                builder.setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
            }

            builder.build()
        } catch (_: Exception) {
            val title = titleOverride?.takeIf { it.isNotBlank() }
                ?: NotificationTextNormalizer.normalize(frameworkAction.title)
                ?: "Action"
            val builder = NotificationCompat.Action.Builder(
                transparentActionIcon,
                title,
                frameworkAction.actionIntent
            )

            // Fallback: also attempt to forward RemoteInputs
            val fallbackHasRemoteInputs = !frameworkAction.remoteInputs.isNullOrEmpty()
            frameworkAction.remoteInputs?.forEach { frameworkRemoteInput ->
                runCatching {
                    val compatRemoteInput = RemoteInputCompat.Builder(frameworkRemoteInput.resultKey)
                        .setLabel(frameworkRemoteInput.label)
                        .setAllowFreeFormInput(frameworkRemoteInput.allowFreeFormInput)
                    if (frameworkRemoteInput.choices != null && frameworkRemoteInput.choices.isNotEmpty()) {
                        compatRemoteInput.setChoices(frameworkRemoteInput.choices)
                    }
                    builder.addRemoteInput(compatRemoteInput.build())
                }
            }

            if (fallbackHasRemoteInputs) {
                builder.setShowsUserInterface(showsUserInterface)
                builder.setAllowGeneratedReplies(true)
                builder.setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
            }

            builder.build()
        }
    }

    private fun hasEffectiveProgress(sourcePackageName: String, notification: Notification): Boolean {
        if (!hasProgress(notification)) {
            return false
        }
        return !shouldIgnoreNativeProgress(sourcePackageName, notification)
    }

    private fun hasProgress(notification: Notification): Boolean {
        val extras = notification.extras
        val max = extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0)
        val indeterminate = extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false)
        return max > 0 || indeterminate
    }

    private fun shouldIgnoreNativeProgress(
        sourcePackageName: String,
        notification: Notification
    ): Boolean {
        if (SamsungLiveUpdateReparser.isSamsungDevice()) {
            return false
        }
        if (sourcePackageName.lowercase(Locale.ROOT) != TWO_GIS_PACKAGE) {
            return false
        }
        val extras = notification.extras
        val progressMax = extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0)
        val progressValue = extras.getInt(Notification.EXTRA_PROGRESS, 0)
        val indeterminate = extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false)
        return !indeterminate && progressMax == 100 && progressValue == 0
    }

    private fun extractTitle(
        notification: Notification,
        fallbackName: String,
        allowRemoteViewFallback: Boolean
    ): String {
        val extras = notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)
            ?: extras.getCharSequence(Notification.EXTRA_TITLE_BIG)
        val normalizedTitle = NotificationTextNormalizer.normalize(title)
        if (normalizedTitle != null) {
            return normalizedTitle
        }
        if (!allowRemoteViewFallback) {
            return fallbackName
        }
        val remoteTitle = extractRemoteViewTexts(notification).firstOrNull()
        return remoteTitle ?: fallbackName
    }

    private fun extractText(notification: Notification, allowRemoteViewFallback: Boolean): String {
        val extras = notification.extras
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_SUB_TEXT)
        val normalized = NotificationTextNormalizer.normalize(text)
        if (normalized != null) {
            return normalized
        }
        if (!allowRemoteViewFallback) {
            return "Live update in progress"
        }
        val remoteText = extractRemoteViewTexts(notification).firstOrNull()
        return remoteText ?: "Live update in progress"
    }

    private fun resolveCallMirrorBodyText(
        notification: Notification,
        displayTitle: String,
        displayText: String,
        includeRemoteViewTexts: Boolean
    ): String? {
        val extras = notification.extras
        val titleTexts = linkedSetOf<String>()
        val candidates = linkedSetOf<String>()

        fun normalized(value: CharSequence?): String? {
            return NotificationTextNormalizer.normalize(value)
        }

        fun addTitle(value: CharSequence?) {
            normalized(value)?.let(titleTexts::add)
        }

        fun addCandidate(value: CharSequence?) {
            val text = normalized(value) ?: return
            if (!isGeneratedCallBodyFallback(text)) {
                candidates.add(text)
            }
        }

        addTitle(extras.getCharSequence(Notification.EXTRA_TITLE))
        addTitle(extras.getCharSequence(Notification.EXTRA_TITLE_BIG))
        addTitle(displayTitle)

        addCandidate(extras.getCharSequence(Notification.EXTRA_BIG_TEXT))
        addCandidate(extras.getCharSequence(Notification.EXTRA_TEXT))
        addCandidate(extras.getCharSequence(Notification.EXTRA_SUB_TEXT))
        addCandidate(extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT))
        addCandidate(extras.getCharSequence(Notification.EXTRA_INFO_TEXT))
        extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.forEach(::addCandidate)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            @Suppress("DEPRECATION")
            extras.getParcelableArray(Notification.EXTRA_MESSAGES)
                ?.let(Notification.MessagingStyle.Message::getMessagesFromBundleArray)
                ?.asReversed()
                ?.firstOrNull { message -> !message.text.isNullOrBlank() }
                ?.let { message -> addCandidate(message.text) }
        }
        if (includeRemoteViewTexts) {
            extractRemoteViewTexts(notification).forEach(::addCandidate)
        }
        addCandidate(displayText)

        val nonTitleCandidate = candidates.firstOrNull { candidate ->
            titleTexts.none { title -> isEquivalentText(candidate, title) }
        }
        return nonTitleCandidate
            ?: candidates.firstOrNull()
            ?: titleTexts.firstOrNull { !isGeneratedCallBodyFallback(it) }
    }

    private fun isGeneratedCallBodyFallback(text: String): Boolean {
        return text.equals("Live update in progress", ignoreCase = true)
    }

    private fun collectNotificationText(
        notification: Notification,
        fallbackTitle: String,
        includeRemoteViewTexts: Boolean
    ): String {
        val extras = notification.extras
        val parts = mutableListOf<String>()

        fun add(value: CharSequence?) {
            val text = NotificationTextNormalizer.normalize(value)
            if (text != null) {
                parts.add(text)
            }
        }

        add(extras.getCharSequence(Notification.EXTRA_TITLE))
        add(extras.getCharSequence(Notification.EXTRA_TITLE_BIG))
        add(extras.getCharSequence(Notification.EXTRA_TEXT))
        add(extras.getCharSequence(Notification.EXTRA_BIG_TEXT))
        add(extras.getCharSequence(Notification.EXTRA_SUB_TEXT))
        add(extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT))
        add(extras.getCharSequence(Notification.EXTRA_INFO_TEXT))
        extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.forEach(::add)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            @Suppress("DEPRECATION")
            val messages = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
            messages
                ?.let(Notification.MessagingStyle.Message::getMessagesFromBundleArray)
                ?.asReversed()
                ?.firstOrNull { message -> !message.text.isNullOrBlank() }
                ?.let { message -> add(message.text) }
        }
        if (includeRemoteViewTexts) {
            extractRemoteViewTexts(notification).forEach { add(it) }
        }

        if (parts.isEmpty()) {
            parts.add(fallbackTitle)
        }

        return parts
            .distinct()
            .joinToString(" ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    internal fun needsPeriodicRefresh(notification: Notification): Boolean =
        isLikelyMediaPlaybackNotification(notification)

    private fun isLikelyMediaPlaybackNotification(notification: Notification): Boolean {
        if (notification.category == Notification.CATEGORY_TRANSPORT) {
            return true
        }
        val extras = notification.extras
        if (extras.get(Notification.EXTRA_MEDIA_SESSION) != null) {
            return true
        }
        val template = extras.getString("android.template")
        return template?.contains("MediaStyle", ignoreCase = true) == true
    }

    private fun extractMediaPlaybackSnapshot(
        context: Context,
        notification: Notification,
        sourcePackageName: String
    ): MediaPlaybackSnapshot? {
        val sessionToken = extractMediaSessionToken(notification)
        val mediaController = resolveMediaController(
            context = context,
            sessionToken = sessionToken,
            sourcePackageName = sourcePackageName
        ) ?: return null

        return try {
            val playbackState = mediaController.playbackState ?: return null
            if (playbackState.state == PlaybackState.STATE_STOPPED ||
                playbackState.state == PlaybackState.STATE_NONE
            ) {
                return null
            }

            val metadata = mediaController.metadata
            val durationMs =
                metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.coerceAtLeast(0L) ?: 0L
            val rawPositionMs = resolvePlaybackStatePositionMs(playbackState).coerceAtLeast(0L)
            val positionMs = if (durationMs > 0L) {
                rawPositionMs.coerceIn(0L, durationMs)
            } else {
                rawPositionMs
            }
            val description = metadata?.description
            val title = metadata
                ?.getString(MediaMetadata.METADATA_KEY_TITLE)
                ?.trim()
                ?.ifBlank { null }
                ?: description
                    ?.title
                    ?.toString()
                    ?.trim()
                    ?.ifBlank { null }
            val artist = metadata
                ?.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?.trim()
                ?.ifBlank { null }
                ?: metadata
                    ?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
                    ?.trim()
                    ?.ifBlank { null }
                ?: description
                    ?.subtitle
                    ?.toString()
                    ?.trim()
                    ?.ifBlank { null }
            val albumArt = metadata?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: description?.iconBitmap

            MediaPlaybackSnapshot(
                title = title,
                artist = artist,
                albumArt = albumArt,
                durationMs = durationMs,
                positionMs = positionMs,
                isPlaying = playbackState.state == PlaybackState.STATE_PLAYING
            )
        } catch (error: Throwable) {
            Log.w(TAG, "Failed to resolve media playback snapshot", error)
            null
        }
    }

    private fun resolveMediaController(
        context: Context,
        sessionToken: MediaSession.Token?,
        sourcePackageName: String
    ): MediaController? {
        if (sessionToken != null) {
            try {
                return MediaController(context, sessionToken)
            } catch (_: Throwable) {
            }
        }

        return try {
            val mediaSessionManager =
                context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
                    ?: return null
            val componentName = ComponentName(
                context,
                LiveUpdateNotificationListenerService::class.java
            )
            val activeControllers = mediaSessionManager.getActiveSessions(componentName)
            activeControllers.firstOrNull { it.packageName == sourcePackageName }
                ?: activeControllers.firstOrNull()
        } catch (_: Throwable) {
            null
        }
    }

    private fun extractMediaSessionToken(notification: Notification): MediaSession.Token? {
        val extras = notification.extras
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                extras.getParcelable(Notification.EXTRA_MEDIA_SESSION, MediaSession.Token::class.java)
            } else {
                @Suppress("DEPRECATION")
                extras.getParcelable(Notification.EXTRA_MEDIA_SESSION) as? MediaSession.Token
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun resolvePlaybackStatePositionMs(playbackState: PlaybackState): Long {
        val basePositionMs = playbackState.position.coerceAtLeast(0L)
        if (playbackState.state != PlaybackState.STATE_PLAYING) {
            return basePositionMs
        }

        val lastUpdateElapsedMs = playbackState.lastPositionUpdateTime
        if (lastUpdateElapsedMs <= 0L) {
            return basePositionMs
        }

        val elapsedSinceUpdateMs =
            (SystemClock.elapsedRealtime() - lastUpdateElapsedMs).coerceAtLeast(0L)
        val speed = playbackState.playbackSpeed.takeIf { it > 0f } ?: 1f
        return (basePositionMs + (elapsedSinceUpdateMs * speed)).toLong()
    }

    private fun MediaPlaybackSnapshot.toProgressOverride(): ProgressOverride? {
        if (durationMs <= 0L) {
            return null
        }
        val max = durationMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt().coerceAtLeast(1)
        val value = positionMs.coerceIn(0L, max.toLong()).toInt()
        return ProgressOverride(value = value, max = max)
    }

    private fun buildMediaPlaybackShortText(snapshot: MediaPlaybackSnapshot): String {
        if (!snapshot.title.isNullOrBlank()) {
            return snapshot.title
        }
        if (!snapshot.artist.isNullOrBlank()) {
            return snapshot.artist
        }
        if (snapshot.durationMs > 0L) {
            return formatMillisecondsAsClock(snapshot.positionMs)
        }
        return if (snapshot.isPlaying) "PLAY" else "PAUSE"
    }

    private fun String?.takeIfMeaningfulMediaPlaybackText(): String? {
        val normalized = this?.trim().orEmpty()
        if (normalized.isBlank() || mediaProgressOnlyPattern.matches(normalized)) {
            return null
        }
        return normalized
    }

    private fun formatMillisecondsAsClock(milliseconds: Long): String {
        val totalSeconds = (milliseconds / 1_000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3_600L
        val minutes = (totalSeconds % 3_600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.ROOT, "%d:%02d", minutes, seconds)
        }
    }

    private fun resolveAppName(context: Context, packageName: String): String =
        AppMetadataCache.get(context, packageName).label

    private fun resolveStableWhen(source: Notification, fallbackPostTime: Long): Long {
        val sourceWhen = source.`when`
        return if (sourceWhen > 0L) {
            sourceWhen
        } else {
            fallbackPostTime
        }
    }

    private fun isLikelyNavigationPackage(
        packageName: String,
        parserDictionary: LiveParserDictionary
    ): Boolean {
        val packageLower = packageName.lowercase(Locale.ROOT)
        if (parserDictionary.knownNavigationPackages.contains(packageLower)) {
            return true
        }
        return parserDictionary.navigationPackageMarkers.any(packageLower::contains)
    }

    private fun isLikelyWeatherPackage(
        packageNameLower: String,
        parserDictionary: LiveParserDictionary
    ): Boolean {
        return parserDictionary.weatherPackageHints.any(packageNameLower::contains)
    }

    private fun isLikelySmartRulePackage(
        packageNameLower: String,
        ruleId: String,
        parserDictionary: LiveParserDictionary
    ): Boolean {
        val targetRule = parserDictionary.smartRules.firstOrNull { it.id == ruleId } ?: return false
        return targetRule.packageHints.any(packageNameLower::contains)
    }

    private fun isLikelyVpnPackage(
        packageNameLower: String,
        parserDictionary: LiveParserDictionary
    ): Boolean {
        if (isLikelySmartRulePackage(packageNameLower, "vpn", parserDictionary)) {
            return true
        }
        return parserDictionary.vpnPackageMarkers.any(packageNameLower::contains)
    }

    private fun shouldSuppressVpnWithoutTraffic(
        packageName: String,
        source: Notification,
        parserDictionary: LiveParserDictionary
    ): Boolean {
        val packageLower = packageName.lowercase(Locale.ROOT)
        val combinedText = collectVpnDetectionText(
            notification = source,
            fallbackTitle = packageName,
            includeRemoteViewTexts = true
        )
        if (combinedText.isBlank()) {
            return false
        }
        if (hasVpnSpeedPattern(combinedText, parserDictionary)) {
            return false
        }
        val likelyVpnPackage = isLikelyVpnPackage(packageLower, parserDictionary)
        val hasVpnContext = parserDictionary.vpnContextPattern.containsMatchIn(combinedText)
        return likelyVpnPackage || hasVpnContext
    }

    private fun collectVpnDetectionText(
        notification: Notification,
        fallbackTitle: String,
        includeRemoteViewTexts: Boolean
    ): String {
        val base = collectNotificationText(
            notification = notification,
            fallbackTitle = fallbackTitle,
            includeRemoteViewTexts = includeRemoteViewTexts
        )
        val parts = mutableListOf<String>()
        if (base.isNotBlank()) {
            parts += base
        }
        NotificationTextNormalizer.normalize(notification.tickerText)?.let(parts::add)
        notification.channelId?.trim()?.takeIf { it.isNotBlank() }?.let(parts::add)
        notification.group?.trim()?.takeIf { it.isNotBlank() }?.let(parts::add)
        notification.sortKey?.trim()?.takeIf { it.isNotBlank() }?.let(parts::add)
        notification.category?.trim()?.takeIf { it.isNotBlank() }?.let(parts::add)
        notification.actions
            ?.mapNotNull { NotificationTextNormalizer.normalize(it.title) }
            ?.forEach(parts::add)

        if (parts.isEmpty()) {
            return ""
        }
        return parts
            .joinToString(" ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun hasVpnSpeedPattern(
        text: String,
        parserDictionary: LiveParserDictionary
    ): Boolean {
        if (text.isBlank()) {
            return false
        }
        return parserDictionary.vpnSpeedPattern.containsMatchIn(text)
    }

    /**
     * Resolves the threadKey for a given mirrorKey by looking up the source
     * notification snapshot. Used by [createProxyReplyPendingIntent] to pass
     * the threadKey to [ReplyInterceptReceiver].
     */
    private fun resolveThreadKeyForMirror(mirrorKey: String): String {
        val cachedThreadKey = synchronized(stateLock) {
            threadKeysByMirrorKey[mirrorKey]
        }
        if (!cachedThreadKey.isNullOrBlank()) {
            return cachedThreadKey
        }

        val sourceSbn = synchronized(stateLock) {
            sourceSnapshotsByMirrorKey[mirrorKey]
        } ?: return ""
        return threadKeyForNotification(sourceSbn)
    }

    private fun createProxyReplyPendingIntent(
        context: Context,
        originalIntent: PendingIntent,
        mirrorKey: String,
        resultKey: String,
        replyLabel: String? = null,
        replyHint: String? = null,
        wearProxy: Boolean = false
    ): PendingIntent? {
        return try {
            val threadKey = resolveThreadKeyForMirror(mirrorKey)
            val sourceKey = synchronized(stateLock) {
                sourceSnapshotsByMirrorKey[mirrorKey]?.key
            }?.takeIf { it.isNotBlank() } ?: mirrorKey
            val mirrorNotificationId = synchronized(stateLock) {
                mirrorNotificationIdsByKey[mirrorKey]?.firstOrNull()
            } ?: mirrorIdForKey(mirrorKey)
            if (wearProxy) {
                // Wear OS path: the watch fires a broadcast PendingIntent and
                // ReplyInterceptReceiver handles the reply (local echo, then
                // forward + dismiss mirror/source). An activity PendingIntent
                // is not delivered properly for watch inline replies, which
                // left the Now Bar mirror up after replying from the watch.
                val wearIntent = Intent(context, ReplyInterceptReceiver::class.java).apply {
                    action = ReplyInterceptReceiver.ACTION_PROXY_REPLY
                    putExtra(ReplyInterceptReceiver.EXTRA_ORIGINAL_PENDING_INTENT, originalIntent)
                    putExtra(ReplyInterceptReceiver.EXTRA_MIRROR_KEY, mirrorKey)
                    putExtra(ReplyInterceptReceiver.EXTRA_RESULT_KEY, resultKey)
                    putExtra(ReplyInterceptReceiver.EXTRA_THREAD_KEY, threadKey)
                    putExtra(ReplyInterceptReceiver.EXTRA_MIRROR_NOTIFICATION_ID, mirrorNotificationId)
                    putExtra(ReplyInterceptReceiver.EXTRA_SOURCE_KEY, sourceKey)
                }
                return PendingIntent.getBroadcast(
                    context,
                    (mirrorKey + resultKey + "|wear").hashCode(),
                    wearIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                )
            }
            // Show the conversation context inside the reply editor: the
            // system collapses the Now Bar card when the editor opens, so
            // the editor itself displays who/what is being replied to.
            val sourceNotification = synchronized(stateLock) {
                sourceSnapshotsByMirrorKey[mirrorKey]?.notification
            }
            val conversationTitle = sourceNotification?.extras?.let { extras ->
                extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
                    ?: extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
            }?.takeIf { it.isNotBlank() }
            val latestMessageText = sourceNotification?.let { notification ->
                rawNotificationMessages(notification).lastOrNull()?.text?.toString()
                    ?: notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            }?.takeIf { it.isNotBlank() }?.take(200)

            // The exact accent the mirror's Now Bar pill wears: the
            // per-app custom color when one is configured, otherwise the
            // chip background resolved from the source notification — the
            // same precedence mirrorNotification uses for
            // builderAccentColor. The reply strip reuses it so the editor
            // matches the collapsed Now Bar of that app.
            val replyAccentColor = run {
                val sourcePackageLower = synchronized(stateLock) {
                    sourceSnapshotsByMirrorKey[mirrorKey]?.packageName
                }?.lowercase(Locale.ROOT)
                val customColor = sourcePackageLower?.let { pkgLower ->
                    AppPresentationOverridesLoader
                        .get(ConverterPrefs(context))
                        .resolve(pkgLower)
                        .effectiveNotificationColorArgb()
                }
                customColor ?: sourceNotification?.let {
                    SamsungLiveUpdateReparser.resolveChipBackgroundColor(it)
                }
            }

            // Target the activity directly: an activity PendingIntent fired
            // from a notification action is exempt from background-activity
            // launch restrictions, while a broadcast receiver that then tries
            // to open the reply editor gets blocked silently on modern
            // Android/One UI. ReplyInputActivity forwards host-provided
            // RemoteInput results straight to ReplyProxyService and only
            // shows its editor when the host provided no reply UI.
            val proxyIntent = Intent(context, ReplyInputActivity::class.java).apply {
                action = ReplyProxyService.ACTION_PROXY_REPLY
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(ReplyProxyService.EXTRA_ORIGINAL_PENDING_INTENT, originalIntent)
                putExtra(ReplyProxyService.EXTRA_MIRROR_KEY, mirrorKey)
                putExtra(ReplyProxyService.EXTRA_RESULT_KEY, resultKey)
                putExtra(ReplyProxyService.EXTRA_THREAD_KEY, threadKey)
                putExtra(ReplyProxyService.EXTRA_MIRROR_NOTIFICATION_ID, mirrorNotificationId)
                putExtra(ReplyProxyService.EXTRA_SOURCE_KEY, sourceKey)
                putExtra(ReplyProxyService.EXTRA_REPLY_LABEL, replyLabel)
                putExtra(ReplyProxyService.EXTRA_REPLY_HINT, replyHint)
                putExtra(ReplyProxyService.EXTRA_REPLY_CONVERSATION, conversationTitle)
                putExtra(ReplyProxyService.EXTRA_REPLY_CONTEXT_TEXT, latestMessageText)
                putExtra(
                    ReplyProxyService.EXTRA_REPLY_SOURCE_PACKAGE,
                    synchronized(stateLock) { sourceSnapshotsByMirrorKey[mirrorKey]?.packageName }
                )
                if (replyAccentColor != null) {
                    putExtra(ReplyProxyService.EXTRA_REPLY_ACCENT_COLOR, replyAccentColor)
                }
            }
            PendingIntent.getActivity(
                context,
                (mirrorKey + resultKey).hashCode(),
                proxyIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
            )
        } catch (e: Exception) {
            Log.w(TAG, "Failed to create proxy reply PendingIntent for mirrorKey=$mirrorKey", e)
            null
        }
    }

    private fun createProgressActionPendingIntent(
        context: Context,
        originalIntent: PendingIntent,
        sourceKey: String,
        actionTitle: String
    ): PendingIntent? {
        return try {
            val intent = Intent(context, ProgressActionReceiver::class.java).apply {
                action = ProgressActionReceiver.ACTION_PROGRESS_ACTION
                putExtra(ProgressActionReceiver.EXTRA_ORIGINAL_PENDING_INTENT, originalIntent)
                putExtra(ProgressActionReceiver.EXTRA_SOURCE_KEY, sourceKey)
                putExtra(ProgressActionReceiver.EXTRA_ACTION_TITLE, actionTitle)
            }
            PendingIntent.getBroadcast(
                context,
                (sourceKey + "|progress|" + actionTitle).hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        } catch (e: Exception) {
            Log.w(TAG, "Failed to create progress action proxy for $sourceKey", e)
            null
        }
    }

    /**
     * Builds a fresh editor intent for [mirrorKey]'s current reply
     * session, or null when the mirror no longer has a replyable source.
     * Used by ReplyInputActivity to switch conversations with a swipe,
     * without going through a PendingIntent.
     */
    internal fun replyEditorIntent(context: Context, mirrorKey: String): Intent? {
        val snapshot = synchronized(stateLock) {
            sourceSnapshotsByMirrorKey[mirrorKey]
        } ?: return null
        val source = snapshot.notification
        val replyAction = source.actions?.firstOrNull { action ->
            !action.remoteInputs.isNullOrEmpty() && action.actionIntent != null
        } ?: return null
        val remoteInput = replyAction.remoteInputs!!.first()
        val originalIntent = replyAction.actionIntent ?: return null
        val threadKey = resolveThreadKeyForMirror(mirrorKey)
        val sourceKey = snapshot.key.takeIf { it.isNotBlank() } ?: mirrorKey
        val mirrorNotificationId = synchronized(stateLock) {
            mirrorNotificationIdsByKey[mirrorKey]?.firstOrNull()
        } ?: mirrorIdForKey(mirrorKey)
        val conversationTitle = source.extras.let { extras ->
            extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
                ?: extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        }?.takeIf { it.isNotBlank() }
        val latestMessageText = (
            rawNotificationMessages(source).lastOrNull()?.text?.toString()
                ?: source.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            )?.takeIf { it.isNotBlank() }?.take(200)
        val replyAccentColor = run {
            val customColor = AppPresentationOverridesLoader
                .get(ConverterPrefs(context))
                .resolve(snapshot.packageName.lowercase(Locale.ROOT))
                .effectiveNotificationColorArgb()
            customColor ?: SamsungLiveUpdateReparser.resolveChipBackgroundColor(source)
        }
        val editorIntent = Intent(context, ReplyInputActivity::class.java).apply {
            action = ReplyProxyService.ACTION_PROXY_REPLY
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(ReplyProxyService.EXTRA_ORIGINAL_PENDING_INTENT, originalIntent)
            putExtra(ReplyProxyService.EXTRA_MIRROR_KEY, mirrorKey)
            putExtra(ReplyProxyService.EXTRA_RESULT_KEY, remoteInput.resultKey)
            putExtra(ReplyProxyService.EXTRA_THREAD_KEY, threadKey)
            putExtra(ReplyProxyService.EXTRA_MIRROR_NOTIFICATION_ID, mirrorNotificationId)
            putExtra(ReplyProxyService.EXTRA_SOURCE_KEY, sourceKey)
            putExtra(ReplyProxyService.EXTRA_REPLY_LABEL, replyAction.title?.toString())
            putExtra(ReplyProxyService.EXTRA_REPLY_HINT, remoteInput.label?.toString())
            putExtra(ReplyProxyService.EXTRA_REPLY_CONVERSATION, conversationTitle)
            putExtra(ReplyProxyService.EXTRA_REPLY_CONTEXT_TEXT, latestMessageText)
            putExtra(ReplyProxyService.EXTRA_REPLY_SOURCE_PACKAGE, snapshot.packageName)
            putExtra(ReplyProxyService.EXTRA_REPLY_ACCENT_COLOR, replyAccentColor)
        }
        return editorIntent
    }

    /**
     * Ids of the notifications this app actually has posted right now,
     * per the system — the ground truth for what the Now Bar shows.
     * Null when the query itself failed (callers then trust the
     * internal bookkeeping instead).
     */
    private fun activeMirrorNotificationIds(context: Context): Set<Int>? {
        return try {
            val manager =
                context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            manager?.activeNotifications?.map { it.id }?.toSet()
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Whether [mirrorKey]'s mirror is really up: the internal registry
     * must know it AND (when the system can be asked) at least one of
     * its notification ids must be among the system's active
     * notifications. The registry alone can go stale when a removal
     * path skips its cleanup (e.g. prevent-dismiss swallowing the
     * event), which used to leave phantom cards in the reply editor.
     */
    internal fun isMirrorPosted(context: Context, mirrorKey: String): Boolean {
        if (mirrorKey.isBlank()) return false
        val trackedIds = synchronized(stateLock) {
            mirrorNotificationIdsByKey[mirrorKey]?.let { ids ->
                ids.toSet() + mirrorIdForKey(mirrorKey)
            }
        } ?: return false
        val activeIds = activeMirrorNotificationIds(context) ?: return true
        return trackedIds.any { it in activeIds }
    }

    /**
     * Mirror keys whose source currently offers a reply action and whose
     * mirror is still posted, newest first — the swipe order for the
     * reply editor's card stack.
     */
    internal fun replyableMirrorKeys(context: Context): List<String> {
        val activeIds = activeMirrorNotificationIds(context)
        val entries = synchronized(stateLock) {
            val snapshotEntries = sourceSnapshotsByMirrorKey.entries
                .filter { (key, _) -> mirrorNotificationIdsByKey.containsKey(key) }
                .map { it.key to it.value }
            if (activeIds != null) {
                // Cross-check against the system: a mirror the user
                // already cleared must not surface as an editor card,
                // even if a removal path left its registry entry
                // behind. Forget such stale state so it cannot
                // resurface later either.
                val staleKeys = snapshotEntries
                    .filter { (key, _) ->
                        val trackedIds =
                            mirrorNotificationIdsByKey[key].orEmpty() +
                                mirrorIdForKey(key)
                        trackedIds.none { it in activeIds }
                    }
                    .map { it.first }
                staleKeys.forEach { collectMirrorIdsAndForgetStateLocked(it) }
                snapshotEntries.filter { (key, _) -> key !in staleKeys }
            } else {
                snapshotEntries
            }
        }
        return entries
            .filter { (_, sbn) ->
                sbn.notification.actions?.any { action ->
                    !action.remoteInputs.isNullOrEmpty() && action.actionIntent != null
                } == true
            }
            .sortedByDescending { (_, sbn) -> sbn.postTime }
            .map { (key, _) -> key }
    }

    fun forceUpdateChatUi(context: Context, threadKey: String) {
        if (threadKey.isBlank()) {
            return
        }

        val sourceEntry = synchronized(stateLock) {
            sourceSnapshotsByMirrorKey.entries.firstOrNull { (mirrorKey, sbn) ->
                threadKeysByMirrorKey[mirrorKey] == threadKey ||
                    threadKeyForNotification(sbn) == threadKey
            }
        } ?: run {
            Log.w(TAG, "forceUpdateChatUi: no source snapshot for threadKey=$threadKey")
            return
        }

        val mirrorKey = sourceEntry.key
        val sourceSbn = sourceEntry.value
        val source = sourceSbn.notification
        val appName = resolveAppName(context, sourceSbn.packageName)
        // Robust title resolution: do NOT fall back to the raw extras chain
        // here. If EXTRA_CONVERSATION_TITLE / EXTRA_TITLE carry the app label
        // ("Messenger", "Zalo"), resolveRobustConversationTitle rejects them
        // and infers the sender name from EXTRA_MESSAGES instead.
        val rawConversationTitle: CharSequence = resolveRobustConversationTitle(
            source = source,
            appName = appName
        ) ?: threadKey.substringAfter('_', "")
        // Strip "$appName: " prefix from conversation title for Wear OS / Now Bar display
        val conversationTitle: CharSequence = stripAppNamePrefix(rawConversationTitle.toString(), appName)
        val selfDisplayName = selfDisplayNameFromNotification(source)
        val messages = ChatHistoryStore.getMessages(threadKey)
        val fallbackText = source.extras.getCharSequence(Notification.EXTRA_TEXT)
            ?: source.tickerText
            ?: "New message"
        val style = buildDeterministicMessagingStyle(
            threadKey = threadKey,
            conversationTitle = conversationTitle,
            selfDisplayName = selfDisplayName,
            messages = messages,
            fallbackText = fallbackText
        )

        val activeNotification = ChatHistoryStore.getActiveNotification(threadKey)
        val builder = if (activeNotification != null) {
            NotificationCompat.Builder(context, activeNotification)
        } else {
            NotificationCompat.Builder(context, MirrorNotificationChannel.ALERTS.id)
                .setContentTitle(conversationTitle)
                .setContentText(messages.lastOrNull()?.text ?: fallbackText)
                .setSmallIcon(R.drawable.ic_stat_liveupdate)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        }

        builder
            .setChannelId(MirrorNotificationChannel.ALERTS.id)
            .setContentTitle(conversationTitle)
            .setContentText(messages.lastOrNull()?.text ?: fallbackText)
            .setSubText(appName)
            .setStyle(style)
            .setGroup(threadKey)
            .setSortKey(threadKey)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setDefaults(0)
            .setOngoing(false)
            .setAutoCancel(true)
            .setWhen(System.currentTimeMillis())
            .setShowWhen(false)
            .setLocalOnly(false)

        resolveSourceLargeIconBitmap(context, source)?.let(builder::setLargeIcon)
        applySmallIcon(
            context = context,
            builder = builder,
            sourceIcon = resolveSourceSmallIcon(context, sourceSbn)
                ?: resolveAppIconAssets(context, sourceSbn.packageName)?.smallIcon
        )
        addReplyActionIfNotAlreadyCopied(
            source = source,
            builder = builder,
            mirrorKey = mirrorKey,
            context = context
        )
        addPlainActionsIfNotAlreadyCopied(
            source = source,
            builder = builder,
            mirrorKey = mirrorKey,
            context = context,
            requireReplyAction = false
        )

        val notification = builder.build().also {
            it.flags = it.flags or Notification.FLAG_ONLY_ALERT_ONCE
        }
        val manager = NotificationManagerCompat.from(context)
        notifyMirroredNotification(
            context = context,
            manager = manager,
            notificationId = mirrorIdForKey(mirrorKey),
            notification = notification,
            mirrorKey = mirrorKey,
            sourceSbn = sourceSbn
        )
        ChatHistoryStore.setActiveNotification(threadKey, notification)
        Log.d(TAG, "forceUpdateChatUi: deterministic rebuild posted for threadKey=$threadKey")
    }

    private fun mirrorIdForKey(key: String): Int {
        val value = key.hashCode()
        return if (value == Int.MIN_VALUE) 0 else abs(value)
    }

    private fun forgetMirrorNotificationIdLocked(notificationId: Int): String? {
        val mirrorKey = mirrorKeysByNotificationId.remove(notificationId)
        if (mirrorKey != null) {
            mirrorNotificationIdsByKey[mirrorKey]?.let { ids ->
                ids.remove(notificationId)
                if (ids.isEmpty()) {
                    mirrorNotificationIdsByKey.remove(mirrorKey)
                }
            }
        }
        return mirrorKey
    }

    private fun notifyMirroredNotification(
        context: Context,
        manager: NotificationManagerCompat,
        notificationId: Int,
        notification: Notification,
        mirrorKey: String,
        sourceSbn: StatusBarNotification
    ) {
        val prefs = ConverterPrefs(context)
        if (!prefs.getConverterEnabled() ||
            (prefs.getSyncDndEnabled() && isDoNotDisturbActive(context))) return
        if (isUserDismissedMirror(mirrorKey)) return
        applyWearOsBridging(notification, prefs)
        manager.notify(notificationId, SamsungOneUi7NowBarCompat.markEligible(notification))
        // Disabling can race with background construction; never leave a late mirror behind.
        if (!prefs.getConverterEnabled() || isUserDismissedMirror(mirrorKey)) {
            cancelMirroredNotification(manager, notificationId)
            return
        }
        synchronized(stateLock) {
            pruneProgrammaticMirrorCancelsLocked(SystemClock.elapsedRealtime())
            forgetMirrorNotificationIdLocked(notificationId)
            mirrorKeysByNotificationId[notificationId] = mirrorKey
            mirrorNotificationIdsByKey
                .getOrPut(mirrorKey) { mutableSetOf() }
                .add(notificationId)
            sourceSnapshotsByMirrorKey[mirrorKey] = sourceSbn
            if (rawNotificationMessages(sourceSbn.notification).isNotEmpty() &&
                !threadKeysByMirrorKey.containsKey(mirrorKey)
            ) {
                threadKeysByMirrorKey[mirrorKey] = threadKeyForNotification(sourceSbn)
            }
        }

        if (rawNotificationMessages(sourceSbn.notification).isNotEmpty()) {
            val threadKey = synchronized(stateLock) {
                threadKeysByMirrorKey[mirrorKey]
            } ?: threadKeyForNotification(sourceSbn)
            ChatHistoryStore.setActiveNotification(threadKey, notification)
        }
    }

    /**
     * Cancels the currently-displayed mirrored notification for [mirrorKey]
     * immediately. Used by [ReplyInterceptReceiver] right after a Wear OS
     * inline reply is sent, so the watch exits the "Sending..." state instead
     * of waiting for a UI rebuild. The programmatic-cancel grace period is
     * recorded so the removal is not mistaken for a user dismissal.
     */
    fun cancelMirroredForReply(context: Context, mirrorKey: String) {
        if (mirrorKey.isBlank()) {
            return
        }

        val sourceSnapshot = synchronized(stateLock) {
            val sourceSbn = sourceSnapshotsByMirrorKey[mirrorKey]
            val ids = mutableSetOf(mirrorIdForKey(mirrorKey))
            mirrorNotificationIdsByKey[mirrorKey]?.let(ids::addAll)
            sourceSbn?.key?.takeIf { it.isNotBlank() }?.let { sourceKey ->
                ids.add(mirrorIdForKey(sourceKey))
            }
            ReplyMirrorCancelTarget(
                notificationIds = ids,
                sourceKey = sourceSbn?.key
            )
        }

        val manager = NotificationManagerCompat.from(context)
        sourceSnapshot.notificationIds.forEach { notificationId ->
            cancelMirroredNotification(manager, notificationId)
        }
        cancelActiveMirrorNotificationsByIds(context, manager, sourceSnapshot.notificationIds)
        Log.d(
            TAG,
            "cancelMirroredForReply: cancelled mirrorKey=$mirrorKey ids=${sourceSnapshot.notificationIds}"
        )

        LiveUpdateNotificationListenerService.requestCancelSourceNotification(
            context = context.applicationContext,
            sourceKey = sourceSnapshot.sourceKey?.takeIf { it.isNotBlank() } ?: mirrorKey
        )
    }

    private data class ReplyMirrorCancelTarget(
        val notificationIds: Set<Int>,
        val sourceKey: String?
    )

    private fun cancelActiveMirrorNotificationsByIds(
        context: Context,
        manager: NotificationManagerCompat,
        notificationIds: Set<Int>
    ) {
        if (notificationIds.isEmpty() || Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            return
        }
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching {
            notificationManager.activeNotifications
                .filter { sbn ->
                    sbn.id in notificationIds &&
                        (Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
                            isMirrorNotificationChannel(sbn.notification.channelId))
                }
                .forEach { sbn ->
                    if (sbn.tag.isNullOrBlank()) {
                        manager.cancel(sbn.id)
                    } else {
                        manager.cancel(sbn.tag, sbn.id)
                    }
                }
        }.onFailure { error ->
            Log.w(TAG, "cancelMirroredForReply: active mirror scan failed", error)
        }
    }

    private fun cancelMirroredNotification(
        manager: NotificationManagerCompat,
        notificationId: Int
    ) {
        synchronized(stateLock) {
            programmaticMirrorCancelDeadlines[notificationId] =
                SystemClock.elapsedRealtime() + PROGRAMMATIC_MIRROR_CANCEL_GRACE_MS
            val mirrorKey = forgetMirrorNotificationIdLocked(notificationId)
            if (mirrorKey != null) {
                sourceSnapshotsByMirrorKey.remove(mirrorKey)
                threadKeysByMirrorKey.remove(mirrorKey)
                callMirrorStates.remove(mirrorKey)
                smartAnimationGenerations.remove(mirrorKey)
                smartAnimationStates.remove(mirrorKey)
                otpAnimationGenerations.remove(mirrorKey)
            }
        }
        manager.cancel(notificationId)
    }

    private fun consumeProgrammaticMirrorCancelLocked(
        notificationId: Int,
        now: Long
    ): Boolean {
        val deadline = programmaticMirrorCancelDeadlines[notificationId] ?: return false
        programmaticMirrorCancelDeadlines.remove(notificationId)
        return deadline >= now
    }

    private fun pruneProgrammaticMirrorCancelsLocked(now: Long) {
        val expiredIds = programmaticMirrorCancelDeadlines
            .filterValues { it < now }
            .keys
            .toList()
        expiredIds.forEach(programmaticMirrorCancelDeadlines::remove)
    }

    private fun isUserDismissedMirrorLocked(mirrorKey: String): Boolean {
        return userDismissedMirrorKeys.contains(mirrorKey)
    }

    private fun isUserDismissedMirror(mirrorKey: String): Boolean {
        return synchronized(stateLock) {
            isUserDismissedMirrorLocked(mirrorKey)
        }
    }

    private fun limitIslandText(value: String?, enabled: Boolean, maxLength: Int): String {
        val normalized = value.orEmpty()
        if (!enabled) {
            return normalized
        }
        return safeTakeByGraphemes(normalized, maxLength)
    }

    private fun safeTakeByGraphemes(value: String, maxGraphemes: Int): String {
        if (maxGraphemes <= 0 || value.isEmpty()) {
            return ""
        }

        val iterator = BreakIterator.getCharacterInstance(Locale.ROOT)
        iterator.setText(value)

        var endIndex = 0
        var consumed = 0
        while (consumed < maxGraphemes) {
            val nextBoundary = iterator.next()
            if (nextBoundary == BreakIterator.DONE) {
                break
            }
            endIndex = nextBoundary
            consumed += 1
        }
        return if (endIndex > 0) value.substring(0, endIndex) else ""
    }

    private fun clearAggregateTrackingForSbnKeyLocked(sbnKey: String): List<Int> {
        val idsToCancel = mutableListOf<Int>()
        idsToCancel.addAll(clearSmartTrackingForSbnKeyLocked(sbnKey))
        idsToCancel.addAll(clearOtpTrackingForSbnKeyLocked(sbnKey))
        return idsToCancel
    }

    private fun clearSmartTrackingForSbnKeyLocked(sbnKey: String): List<Int> {
        val idsToCancel = mutableListOf<Int>()
        if (activeVpnMirrorSourceSbn?.key == sbnKey) {
            activeVpnMirrorSourceSbn = null
        }
        latchedSmartMatchesBySbnKey.remove(sbnKey)
        val smartAggregateKey = sbnToAggregateKey.remove(sbnKey)
        if (smartAggregateKey != null) {
            val state = aggregateStates[smartAggregateKey]
            if (state != null) {
                state.activeSbnKeys.remove(sbnKey)
                state.sourcesBySbnKey.remove(sbnKey)
                // A queued frame must not continue to use a removed aggregate member.
                if (smartAnimationStates[smartAggregateKey]?.sbn?.key == sbnKey) {
                    smartAnimationGenerations.remove(smartAggregateKey)
                    smartAnimationStates.remove(smartAggregateKey)
                }
                if (state.activeSbnKeys.isEmpty()) {
                    aggregateStates.remove(smartAggregateKey)
                    smartAnimationGenerations.remove(smartAggregateKey)
                    smartAnimationStates.remove(smartAggregateKey)
                    sourceSnapshotsByMirrorKey.remove(smartAggregateKey)
                    threadKeysByMirrorKey.remove(smartAggregateKey)
                    forgetMirrorNotificationIdLocked(mirrorIdForKey(smartAggregateKey))
                    idsToCancel.add(mirrorIdForKey(smartAggregateKey))
                }
            } else {
                smartAnimationGenerations.remove(smartAggregateKey)
                smartAnimationStates.remove(smartAggregateKey)
                sourceSnapshotsByMirrorKey.remove(smartAggregateKey)
                threadKeysByMirrorKey.remove(smartAggregateKey)
                forgetMirrorNotificationIdLocked(mirrorIdForKey(smartAggregateKey))
                idsToCancel.add(mirrorIdForKey(smartAggregateKey))
            }
        }
        return idsToCancel
    }

    private fun selectSmartSourceEntryLocked(
        aggregateState: AggregateState,
        keepHighestStage: Boolean
    ): SmartSourceEntry? {
        if (aggregateState.sourcesBySbnKey.isEmpty()) {
            return null
        }
        val activeEntries = aggregateState.activeSbnKeys
            .mapNotNull(aggregateState.sourcesBySbnKey::get)
        if (activeEntries.isEmpty()) {
            aggregateState.sourcesBySbnKey.clear()
            return null
        }
        return if (keepHighestStage) {
            activeEntries.maxWithOrNull(
                compareBy<SmartSourceEntry>(
                    { it.stageValue },
                    { it.postTimeMs },
                    { it.sbn.key }
                )
            )
        } else {
            activeEntries.maxWithOrNull(
                compareBy<SmartSourceEntry>(
                    { it.postTimeMs },
                    { it.stageValue },
                    { it.sbn.key }
                )
            )
        }
    }

    private fun clearOtpTrackingForSbnKeyLocked(sbnKey: String): List<Int> {
        val idsToCancel = mutableListOf<Int>()
        val sourceKey = sbnToOtpSourceKey.remove(sbnKey)
        val otpAggregateKey = sbnToOtpAggregateKey.remove(sbnKey)
        if (otpAggregateKey != null) {
            // Delayed OTP frames capture the removed source, even if other members remain.
            otpAnimationGenerations.remove(otpAggregateKey)
            val state = otpAggregateStates[otpAggregateKey]
            if (state != null) {
                state.activeSbnKeys.remove(sbnKey)
                if (state.activeSbnKeys.isEmpty()) {
                    otpAggregateStates.remove(otpAggregateKey)
                    otpAnimationGenerations.remove(otpAggregateKey)
                    sourceSnapshotsByMirrorKey.remove(otpAggregateKey)
                    threadKeysByMirrorKey.remove(otpAggregateKey)
                    forgetMirrorNotificationIdLocked(mirrorIdForKey(otpAggregateKey))
                    idsToCancel.add(mirrorIdForKey(otpAggregateKey))
                }
            } else {
                otpAnimationGenerations.remove(otpAggregateKey)
                sourceSnapshotsByMirrorKey.remove(otpAggregateKey)
                threadKeysByMirrorKey.remove(otpAggregateKey)
                forgetMirrorNotificationIdLocked(mirrorIdForKey(otpAggregateKey))
                idsToCancel.add(mirrorIdForKey(otpAggregateKey))
            }
        }
        if (sourceKey != null) {
            val sourceState = otpSourceStates[sourceKey]
            if (sourceState != null && sourceState.sbnKey == sbnKey) {
                otpSourceStates.remove(sourceKey)
            }
        }
        return idsToCancel
    }

    private fun clearOtpTrackingForSourceLocked(sourceKey: String, exceptSbnKey: String): List<Int> {
        val idsToCancel = mutableListOf<Int>()
        val sbnKeysToClear = sbnToOtpSourceKey.entries
            .filter { it.value == sourceKey && it.key != exceptSbnKey }
            .map { it.key }

        for (sbnKey in sbnKeysToClear) {
            idsToCancel.addAll(clearOtpTrackingForSbnKeyLocked(sbnKey))
        }
        return idsToCancel
    }

    private data class ProgressOverride(
        val value: Int,
        val max: Int
    )

    private data class AggregateState(
        var maxStageSeen: Int,
        val maxStage: Int,
        val activeSbnKeys: MutableSet<String> = mutableSetOf(),
        val sourcesBySbnKey: MutableMap<String, SmartSourceEntry> = mutableMapOf()
    )

    private data class SmartSourceEntry(
        val stageValue: Int,
        val postTimeMs: Long,
        val sbn: StatusBarNotification,
        val compactOrderCode: String?
    )

    private data class OtpAggregateState(
        val activeSbnKeys: MutableSet<String> = mutableSetOf(),
        var lastRenderedAtMs: Long = 0L,
        var lastAutoCopiedCode: String = ""
    )

    private data class OtpSourceState(
        val sbnKey: String,
        val aggregateKey: String,
        val postTimeMs: Long
    )

    private data class OtpRouteState(
        val staleAggregateIds: List<Int>,
        val shouldPublish: Boolean,
        val shouldAutoCopy: Boolean,
        val otpCode: String
    )

    private data class SmartRouteState(
        val staleAggregateIds: List<Int>,
        val stageValue: Int,
        val stageMax: Int,
        val compactOrderCode: String?,
        val sourceSbn: StatusBarNotification
    )

    private data class RemoteDrawableAssets(
        val icon: IconCompat?,
        val bitmap: Bitmap?
    )

    data class MirrorResult(
        val mirrored: Boolean,
        val dedupKind: MirrorDedupKind = MirrorDedupKind.NONE,
        val notificationId: Int? = null,
        val mirrorKey: String? = null,
        val removeSource: Boolean = false,
        val retryNeeded: Boolean = false,
        val retainOriginal: Boolean = false
    )

    enum class MirrorDedupKind {
        NONE,
        OTP,
        STATUS
    }

    private enum class AppLocale {
        EN,
        RU,
        TR,
        PT_BR,
        ZH_HANS,
        ZH_HANT,
        KO,
        VI
    }

    private enum class MirrorNotificationChannel(
        val id: String,
        val legacyId: String? = null
    ) {
        LEGACY(
            "livebridge_promoted_updates_v2",
            "livebridge_promoted_updates"
        ),
        PROGRESS_NOTIFICATIONS(
            "livebridge_progress_notifications_v2",
            "livebridge_progress_notifications"
        ),
        OTP_CODES("livebridge_otp_codes_v2", "livebridge_otp_codes"),
        SMART_CONVERSIONS(
            "livebridge_smart_conversions_v2",
            "livebridge_smart_conversions"
        ),
        MEDIA_PLAYBACK(
            "livebridge_media_playback_v2",
            "livebridge_media_playback"
        ),
        CALLS("livebridge_calls_v2", "livebridge_calls"),
        NETWORK_CONNECTIONS(
            "livebridge_network_connections_v2",
            "livebridge_network_connections"
        ),
        MISCELLANEOUS(
            "livebridge_miscellaneous_conversions_v2",
            "livebridge_miscellaneous_conversions"
        ),
        NOTIFICATION_CAPSULE(
            "livebridge_notification_capsule_v2",
            "livebridge_notification_capsule"
        ),
        CHARGING_INFO(
            "livebridge_charging_info_v5",
            "livebridge_charging_info_v4"
        ),
        CONNECTED_DEVICES(
            "livebridge_connected_devices_v4",
            "livebridge_connected_devices_v3"
        ),
        BUDS_CAPSULE("livebridge_buds_nowbar_v1"),
        WATCH_CAPSULE("livebridge_watch_nowbar_v1"),
        FIT_CAPSULE("livebridge_fit_nowbar_v1"),
        HEADPHONES_CAPSULE("livebridge_headphones_nowbar_v1"),
        ALERTS("livebridge_alerts_v4"),
        BYPASS(
            "livebridge_bypass_applications_v2",
            "livebridge_bypass_applications"
        );

        fun id(audible: Boolean, vibrating: Boolean = false): String =
            id + (if (audible) "_sound" else "") + (if (vibrating) "_vibration" else "")

        fun matches(channelId: String?): Boolean {
            if (channelId == id(false) || channelId == id(true) ||
                channelId == id(false, true) || channelId == id(true, true)
            ) {
                return true
            }
            val legacy = legacyId ?: return false
            return channelId == legacy ||
                channelId == legacy + "_sound" ||
                channelId == legacy + "_vibration" ||
                channelId == legacy + "_sound_vibration"
        }
    }

    private data class MirrorChannelText(
        val name: String,
        val description: String
    )

    private data class BitmapContrastStats(
        val isNearlyWhite: Boolean,
        val visibleRatio: Float
    )

    private data class SmartStageMatch(
        val aggregateKey: String,
        val stageValue: Int,
        val maxStage: Int,
        val compactOrderCode: String?,
        val keepHighestStage: Boolean
    )

    private data class VpnTrafficSpeeds(
        val outgoingSpeed: String?,
        val incomingSpeed: String?
    )

    private data class SmartAnimationState(
        var sbn: StatusBarNotification,
        var appPresentationOverride: AppPresentationOverride,
        var mirrorChannel: MirrorNotificationChannel,
        var progressOverride: ProgressOverride?,
        var smartRuleId: String,
        var tokens: List<String?>,
        var nextIndex: Int,
        var lastShownToken: String?,
        var compactCodeOverride: String?,
        var samsungBridge: SamsungBridgeContext
    )

    private data class SmartAnimationFrame(
        val sbn: StatusBarNotification,
        val appPresentationOverride: AppPresentationOverride,
        val mirrorChannel: MirrorNotificationChannel,
        val progressOverride: ProgressOverride?,
        val smartRuleId: String,
        val token: String,
        val compactCodeOverride: String?,
        val samsungBridge: SamsungBridgeContext
    )

    private data class SmartAnimationToken(
        val token: String,
        val nextIndex: Int
    )

    private data class TextProgressMatch(
        val percent: Int,
        val shortText: String
    )

    private data class CallMirrorSnapshot(
        val explicitStartWallClockMs: Long?,
        val elapsedDurationMs: Long?
    )

    private data class CallTimeSeed(
        val explicitStartWallClockMs: Long?,
        val elapsedDurationMs: Long?
    ) {
        val hasExplicitSource: Boolean
            get() = explicitStartWallClockMs != null || elapsedDurationMs != null
    }

    private data class CallMirrorState(
        var sbn: StatusBarNotification,
        var appPresentationOverride: AppPresentationOverride,
        var samsungBridge: SamsungBridgeContext,
        var startedAtWallClockMs: Long,
        val generation: Long
    )

    private data class CallMirrorFrame(
        val sbn: StatusBarNotification,
        val appPresentationOverride: AppPresentationOverride,
        val samsungBridge: SamsungBridgeContext,
        val startedAtWallClockMs: Long
    )

    private data class DeliveryEtaText(
        val text: String,
        val totalMinutes: Int?
    )

    private data class MediaPlaybackSnapshot(
        val title: String?,
        val artist: String?,
        val albumArt: Bitmap?,
        val durationMs: Long,
        val positionMs: Long,
        val isPlaying: Boolean
    )

    private data class MediaPreferredAction(
        val action: Notification.Action,
        val shortTitle: String
    )

    private data class OtpMatch(
        val code: String,
        val aggregateKey: String
    )

    private data class OtpCandidate(
        val code: String,
        val start: Int,
        val score: Int
    )
}
