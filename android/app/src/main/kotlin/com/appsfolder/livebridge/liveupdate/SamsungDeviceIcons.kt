package com.kakao.taxi.liveupdate

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.util.Log
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Runtime loading of Samsung's own device glyphs (round 77,
 * owner's choice): the connected-devices capsule borrows its
 * icons from the Galaxy Wearable app installed on the phone
 * (com.samsung.android.app.watchmanager), whose drawable table
 * the round-76 probe enumerated on the owner's device. Nothing
 * is copied into this app: the glyph is loaded from Samsung's
 * package at runtime and rendered AS Samsung drew it — the
 * round-78 icon sheets proved these are two-tone glyphs (a
 * white ring over gray straps for the watch, and siblings for
 * buds, fit and ring), and round 77's white-silhouette pass
 * flattened that design into a single solid blob, which is
 * exactly what the owner rejected in the expanded card. The
 * true-color render is used for the capsule's chip/Now Bar
 * icon and its large icon.
 *
 * Only four kinds have a genuine Samsung glyph: the names the
 * probe also surfaced for phone ("ic_perm_group_phone" is a
 * black telephone handset) and generic devices
 * ("ic_galaxy_wearable_for_connected_devices" is the word
 * "Wear") are wordmarks/permission icons, so phone, generic,
 * glasses, headphones and speaker keep the built-in icons.
 * Any failure — package absent, resource renamed, render
 * error — returns null and the caller falls back as well.
 */
internal object SamsungDeviceIcons {

    private const val TAG = "LiveUpdateListener"
    private const val SOURCE_PACKAGE = "com.samsung.android.app.watchmanager"
    private const val RENDER_SIZE_PX = 192

    // Round 427: standard Buds Live Now Bar pill pair
    // height cap, 60% of the canvas (about 140x115px),
    // in line with Samsung's designed pair glyphs.
    // Round 430 owner direction: the standard pill
    // stays exactly that size; only the small-size
    // pill (standby chip) enlarges to the same visual
    // box as the other small pill icons, the generic
    // 29/30 pair box (186px wide).
    internal const val LIVE_PILL_MAX_HEIGHT_FRACTION = 0.60f
    internal const val LIVE_SMALL_PILL_MAX_HEIGHT_FRACTION =
        29f / 30f

    // Round 428: the Buds Live L/R glyph's alpha box is
    // only about 128px tall in the 192px canvas, so in
    // the Now Bar battery row it rendered much smaller
    // than the other part icons. Alpha-normalize just
    // that glyph to 80% of the canvas (about 154px,
    // roughly 16dp in the 20dp row) instead of filling
    // the row edge to edge.
    internal const val LIVE_PART_ICON_TARGET_FRACTION = 0.80f

    private val RESOURCE_NAMES = mapOf(
        ConnectedDeviceKind.WATCH to "ic_watch",
        ConnectedDeviceKind.BUDS to "ic_buds",
        ConnectedDeviceKind.BAND to "ic_fit",
        ConnectedDeviceKind.RING to "ic_ring"
    )

    private val bitmapCache = ConcurrentHashMap<String, Bitmap>()
    private val missingKinds = ConcurrentHashMap.newKeySet<String>()

    // Round 157 (owner request): the Buds pill should carry
    // SystemUI's own Galaxy Buds glyph — the one One UI draws
    // for Buds in the Now Bar / quick panel — not the Galaxy
    // Wearable ring glyph the owner rejected. The exact
    // resource name varies by One UI build, so probe the
    // candidate names in com.android.systemui at runtime and
    // log which one matched; the Wearable ic_buds and then the
    // built-in earbud vector remain the fallbacks.
    private const val SYSTEMUI_PACKAGE = "com.android.systemui"
    private val SYSTEMUI_BUDS_RESOURCE_NAMES = listOf(
        "ic_galaxy_buds",
        "ic_buds",
        "stat_sys_buds",
        "ic_qs_buds",
        "qs_buds",
        "ic_earbuds",
        "stat_sys_earbuds",
        "ic_device_buds",
        "ic_nowbar_buds",
        "nowbar_buds",
        "ic_live_buds",
        "live_notification_buds",
        "sem_ic_buds",
        "ic_sem_buds",
        "buds_icon",
        "ic_buds_connected",
        "stat_sys_galaxy_buds"
    )

    private val budsIconCache = ConcurrentHashMap<String, Bitmap>()
    private val budsIconMissing = ConcurrentHashMap.newKeySet<String>()

    // Round 400 REA: SystemUI Android 16 resource table carries
    // generation glyphs ic_buds / ic_buds2 / ic_buds3_pro /
    // ic_buds3f / list_ic_earbuds_buds4 plus stem and true-
    // wireless generics; Android 15 lacks the Buds4 name.
    // Round 406: the card/pill icon must show the pair. The
    // generation glyphs above are single-earbud silhouettes;
    // ic_buds is SystemUI's two-earbud stem pair (the pre-400
    // card icon) and soundcraft_ic_buds2_pair_solid is the
    // Android 16 Buds2 pair. Probe a pair glyph first where
    // SystemUI ships one, then the exact generation glyph,
    // then Samsung's generic stem/true-wireless glyph, then
    // the older candidate names. Runtime lookup only; nothing
    // is copied or hand-drawn.
    // 2026-12-23 REA (SystemUI pa3q Android 15/16 + manager
    // APKs): ic_buds is the STEM pair, so probing it first
    // for bean models (Buds/+/Live/Pro/FE/Core) showed the
    // wrong shape; SystemUI's bean generation is the Buds2
    // family (ManufacturerData category 21 iconIndex 4 =
    // list_ic_true_wireless_earbuds, solid =
    // systemui_ic_buds2_solid; SoundCraft volume iconType 4
    // = soundcraft_ic_buds2_left_solid on Android 16,
    // ic_buds2 on Android 15). Bean models therefore probe
    // the Buds2 pair first. Android 15 SystemUI ships no
    // bean pair at all, so there the single bean glyphs
    // answer before the stem pair. The pair drawable is
    // 38x22dp: loadBitmap must keep its aspect (see
    // fittedBounds), never squeeze it into the square
    // canvas (owner screenshot 2026-12-23, Buds2 pill).
    fun budsIconBitmap(
        context: Context,
        model: GalaxyBudsModel? = null,
        smallPill: Boolean = false,
        // Round 639: black glyph for light custom Buds
        // discs, where the white glyph would sink.
        tintColor: Int? = null
    ): Bitmap? {
        val key = (model?.name ?: "UNKNOWN") +
            (if (smallPill) "|small" else "|standard") +
            (tintColor?.let { "|tint=$it" } ?: "")
        budsIconCache[key]?.let { return it }
        if (key in budsIconMissing) return null
        val appContext = context.applicationContext
        for (resourceName in budsIconCandidates(model)) {
            // Round 418: the bean pair glyph carries large
            // transparent padding inside its 38x22 viewport,
            // so fitting the viewport made Buds (2019) and
            // the other bean models look much smaller in the
            // Now Bar badge than the Buds3+ stem pair.
            // Normalize by the glyph's alpha bounds instead,
            // preserving aspect and never clipping it.
            val liveDetailGlyph =
                resourceName.endsWith("#livedetailpair")
            val pairGlyph = resourceName.endsWith("#pair") ||
                resourceName.endsWith("#detailpair") ||
                liveDetailGlyph
            val detailGlyph =
                resourceName.endsWith("#detailpair") ||
                    liveDetailGlyph
            val glyphName = resourceName
                .removeSuffix("#livedetailpair")
                .removeSuffix("#detailpair")
                .removeSuffix("#pair")
            val single = loadBitmap(
                appContext,
                SYSTEMUI_PACKAGE,
                glyphName,
                normalizeAlphaBounds =
                    glyphName in BEAN_BUDS_ICON_NAMES,
                // Round 426: render the Live bean at 4x
                // and box-downsample the detailed mask
                // back to 192, so the solid edge is
                // anti-aliased instead of stair-stepped
                // by Round 425's steep alpha ramp.
                renderSizePx = if (liveDetailGlyph) {
                    RENDER_SIZE_PX * 4
                } else {
                    RENDER_SIZE_PX
                }
            )
            val prepared = if (detailGlyph && single != null) {
                // Round 421 REA: SystemUI list_ic_bean is
                // the exact Buds Live bean shape but an
                // outline (#252525 stroke). Round 423:
                // filling it plain (Round 421) erased the
                // overlapping rear-bean arc and left a
                // detail-less blob (owner screenshot
                // 2026-12-23). Fill the enclosed interior
                // solid, then carve Samsung's own stroke
                // back out as a transparent groove, so the
                // pair stays solid with its detail legible.
                // Round 424 adds only the speaker grille
                // and two small holes from the owner's
                // Buds Live photo, mapped onto Samsung's
                // bean shape rather than redrawn freely.
                tintBitmap(
                    detailedSolidBitmap(
                        single,
                        liveDetails = liveDetailGlyph,
                        pillProfile = true
                    ),
                    -1
                )
            } else {
                single
            }
            val bitmap = if (pairGlyph && prepared != null) {
                // Round 430: only the small-size pill
                // fills the 29/30 visual box like the
                // other small pill icons (186px wide);
                // the standard Now Bar pill keeps the
                // Round 427 60% height cap unchanged.
                mirroredPairBitmap(
                    prepared,
                    maxHeightFraction = if (liveDetailGlyph) {
                        if (smallPill) {
                            LIVE_SMALL_PILL_MAX_HEIGHT_FRACTION
                        } else {
                            LIVE_PILL_MAX_HEIGHT_FRACTION
                        }
                    } else {
                        29f / 30f
                    }
                )
            } else {
                prepared
            }
            if (bitmap != null) {
                Log.i(
                    TAG,
                    "SamsungIcons: Buds pill icon $key from SystemUI $resourceName"
                )
                val rendered = tintColor?.let {
                    tintBitmap(bitmap, it)
                } ?: bitmap
                budsIconCache[key] = rendered
                return rendered
            }
        }
        // No SystemUI glyph on this build: return null so the
        // caller uses the built-in two-earbud vector instead of
        // the Wearable ring glyph the owner rejected.
        Log.i(TAG, "SamsungIcons: no SystemUI Buds glyph for $key, using built-in")
        budsIconMissing.add(key)
        return null
    }

    internal fun budsIconCandidates(model: GalaxyBudsModel?): List<String> {
        val exact = when (model) {
            GalaxyBudsModel.BUDS4, GalaxyBudsModel.BUDS4_PRO ->
                listOf(
                    // Round 418: Buds4 uses its own exact
                    // SystemUI glyph. SystemUI ships it as a
                    // single earbud, so the pair is composed
                    // from that glyph plus its mirror (pair
                    // rule), solid before outline.
                    "systemui_ic_buds4_solid#pair",
                    "list_ic_earbuds_buds4#pair",
                    "ic_buds"
                )
            GalaxyBudsModel.BUDS3_PRO ->
                listOf("ic_buds", "ic_buds3_pro")
            GalaxyBudsModel.BUDS3_FE ->
                listOf("ic_buds", "ic_buds3f")
            GalaxyBudsModel.BUDS3 ->
                listOf(
                    "ic_buds",
                    "systemui_ic_buds3_solid",
                    "tw_ic_audio_buds3_solid"
                )
            GalaxyBudsModel.BUDS_LIVE -> listOf(
                // Exact bean glyph, detailed solid above;
                // bean pair remains the fallback.
                "list_ic_bean#livedetailpair",
                "soundcraft_ic_buds2_pair_solid",
                "ic_buds2",
                "systemui_ic_buds2_solid",
                "list_ic_true_wireless_earbuds",
                "tw_ic_audio_buds_solid"
            )
            GalaxyBudsModel.BUDS, GalaxyBudsModel.BUDS_PLUS,
            GalaxyBudsModel.BUDS_PRO,
            GalaxyBudsModel.BUDS2, GalaxyBudsModel.BUDS2_PRO,
            GalaxyBudsModel.BUDS_FE, GalaxyBudsModel.BUDS_CORE ->
                listOf(
                    "soundcraft_ic_buds2_pair_solid",
                    "ic_buds2",
                    "systemui_ic_buds2_solid",
                    "list_ic_true_wireless_earbuds",
                    "tw_ic_audio_buds_solid"
                )
            GalaxyBudsModel.UNKNOWN, null ->
                listOf("ic_buds", "soundcraft_ic_buds2_pair_solid")
        }
        val stem = if (
            model == GalaxyBudsModel.BUDS3 || model == GalaxyBudsModel.BUDS3_PRO ||
            model == GalaxyBudsModel.BUDS3_FE || model == GalaxyBudsModel.BUDS4 ||
            model == GalaxyBudsModel.BUDS4_PRO
        ) {
            // Solid first: list_ic_earbuds_stem is the
            // outline glyph (coverage 0.30, hole 0.27),
            // list_ic_earbuds_steam_solid the filled one
            // (0.50, hole 0.08) — 2026-12-23 REA below.
            listOf("list_ic_earbuds_steam_solid", "list_ic_earbuds_stem")
        } else {
            listOf("list_ic_true_wireless_earbuds")
        }
        return (exact + stem + SYSTEMUI_BUDS_RESOURCE_NAMES).distinct()
    }

    fun iconBitmap(
        context: Context,
        kind: ConnectedDeviceKind,
        deviceName: String? = null,
        // Round 558: a light Watch theme disc takes the
        // glyph tinted black so it does not sink into the
        // case colour; null keeps Samsung's true-colour
        // white/gray glyph untouched.
        tintColor: Int? = null
    ): Bitmap? {
        // Round 525 REA: SystemUI has no per-model Watch/Fit
        // glyphs, only ic_watch/list_ic_wearable and
        // list_ic_band. Galaxy Wearable adds ic_watch8 and
        // ic_fit. Probe those exact Samsung resources at
        // runtime; never copy or draw a substitute.
        val normalizedName = deviceName?.lowercase().orEmpty()
        val watch8 = kind == ConnectedDeviceKind.WATCH &&
            ("watch8" in normalizedName ||
                "watch 8" in normalizedName)
        val key = kind.name +
            (if (watch8) "|watch8" else "") +
            (if (tintColor != null) "|tint$tintColor" else "")
        bitmapCache[key]?.let { return it }
        if (key in missingKinds) return null
        val candidates = when (kind) {
            ConnectedDeviceKind.WATCH -> buildList {
                if (watch8) {
                    add(SOURCE_PACKAGE to "ic_watch8")
                }
                add(SYSTEMUI_PACKAGE to "ic_watch")
                add(SYSTEMUI_PACKAGE to "list_ic_wearable")
                add(SOURCE_PACKAGE to "ic_watch")
            }
            ConnectedDeviceKind.BAND -> listOf(
                SYSTEMUI_PACKAGE to "list_ic_band",
                SOURCE_PACKAGE to "ic_fit"
            )
            else -> listOfNotNull(
                RESOURCE_NAMES[kind]?.let { SOURCE_PACKAGE to it }
            )
        }
        for ((sourcePackage, resourceName) in candidates) {
            val loaded = loadBitmap(
                context.applicationContext,
                sourcePackage,
                resourceName
            ) ?: continue
            val bitmap = if (tintColor != null) {
                tintBitmap(loaded, tintColor)
            } else {
                loaded
            }
            Log.i(
                TAG,
                "SamsungIcons: $kind icon from " +
                    "$sourcePackage $resourceName"
            )
            bitmapCache[key] = bitmap
            return bitmap
        }
        missingKinds.add(key)
        return null
    }

    /**
     * Largest centred [left, top, right, bottom] rect with
     * the drawable's intrinsic aspect inside a square
     * canvas. Unknown intrinsic size (<= 0) fills the
     * canvas, as before.
     */
    /**
     * Two-earbud pair composed from one exact SystemUI
     * single-earbud glyph and its mirror image.
     *
     * Round 419: the single glyph arrives on a square
     * 192px canvas. Drawing that whole canvas into each
     * 96x192 half squeezed Buds4/4 Pro horizontally by
     * 50%, making the stems look stretched. Crop to the
     * glyph's alpha bounds and place both copies with
     * one uniform scale instead: the pair keeps Samsung's
     * proportions, fills the same 29/30 visual box as the
     * other pair icons, and is centred with a small gap.
     * No glyph is redrawn; Samsung's own bitmap is only
     * cropped, mirrored and placed.
     */
    internal fun mirroredPairBitmap(
        single: Bitmap,
        maxHeightFraction: Float = 29f / 30f
    ): Bitmap {
        val alpha = alphaBounds(single) ?: return single
        val pair = Bitmap.createBitmap(
            RENDER_SIZE_PX, RENDER_SIZE_PX,
            Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(pair)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        val source = android.graphics.Rect(
            alpha[0], alpha[1], alpha[2], alpha[3]
        )
        val dest = mirroredPairBounds(
            alpha[2] - alpha[0],
            alpha[3] - alpha[1],
            RENDER_SIZE_PX,
            maxHeightFraction = maxHeightFraction
        )
        val leftDest = android.graphics.Rect(
            dest[0], dest[1], dest[2], dest[3]
        )
        canvas.drawBitmap(single, source, leftDest, paint)
        canvas.save()
        canvas.scale(-1f, 1f, RENDER_SIZE_PX / 2f, 0f)
        canvas.drawBitmap(single, source, leftDest, paint)
        canvas.restore()
        return pair
    }

    /**
     * Left and right destination rects for a mirrored
     * pair whose single-glyph alpha box is
     * [alphaWidth] x [alphaHeight]. Both rects have the
     * alpha box's exact aspect (within rounding); the
     * pair's larger side occupies 29/30 of the canvas,
     * matching the other pair icons' visual size.
     * [maxHeightFraction] can cap the pair height below
     * that box (Round 427 Buds Live pill).
     */
    internal fun mirroredPairBounds(
        alphaWidth: Int,
        alphaHeight: Int,
        canvasSize: Int,
        targetFraction: Float = 29f / 30f,
        gapPx: Int = 8,
        maxHeightFraction: Float = targetFraction
    ): IntArray {
        if (alphaWidth <= 0 || alphaHeight <= 0) {
            return intArrayOf(
                0, 0, canvasSize / 2, canvasSize,
                canvasSize / 2, 0, canvasSize, canvasSize
            )
        }
        val target = canvasSize * targetFraction
        val scale = minOf(
            (target - gapPx) / (2f * alphaWidth),
            canvasSize * maxHeightFraction / alphaHeight
        )
        val destWidth = maxOf(1, (alphaWidth * scale).roundToInt())
        val destHeight = maxOf(1, (alphaHeight * scale).roundToInt())
        val left = (canvasSize - (2 * destWidth + gapPx)) / 2
        val top = (canvasSize - destHeight) / 2
        val rightLeft = left + destWidth + gapPx
        return intArrayOf(
            left, top, left + destWidth, top + destHeight,
            rightLeft, top, rightLeft + destWidth, top + destHeight
        )
    }

    /**
     * Detailed solid version of an outline glyph
     * (Round 423): fill the enclosed interior opaque,
     * then carve the original stroke/detail alpha back
     * out. Samsung's lines survive as transparent
     * grooves in a solid body instead of being erased
     * by a plain fill (Buds Live rear-bean arc, L/R
     * sensor marks, cradle lid line).
     */
    internal fun detailedSolidBitmap(
        source: Bitmap,
        liveDetails: Boolean = false,
        pillProfile: Boolean = false
    ): Bitmap {
        val width = source.width
        val height = source.height
        val pixels = IntArray(width * height)
        source.getPixels(pixels, 0, width, 0, 0, width, height)
        val alpha = IntArray(pixels.size) { pixels[it] ushr 24 }
        val detailed = if (liveDetails) {
            budsLiveDetailedAlphaMask(
                alpha, width, height, pillProfile
            )
        } else {
            detailedAlphaMask(alpha, width, height)
        }
        // Round 426 supersampling: a Live glyph rendered
        // at 4x is area-averaged back to the standard
        // 192 canvas. Box downsampling the alpha mask
        // (instead of a steep per-pixel ramp at 192)
        // keeps the edge crisp and smooth, with no
        // stair-stepping at Now Bar size. Tinting later
        // replaces RGB, so only alpha is averaged.
        val factor = if (
            liveDetails && width > RENDER_SIZE_PX &&
            width % RENDER_SIZE_PX == 0 &&
            height % RENDER_SIZE_PX == 0
        ) {
            width / RENDER_SIZE_PX
        } else {
            1
        }
        val outWidth = width / factor
        val outHeight = height / factor
        val outAlpha = if (factor > 1) {
            boxDownsampleAlpha(
                detailed, width, height, factor
            )
        } else {
            detailed
        }
        val out = Bitmap.createBitmap(
            outWidth, outHeight, Bitmap.Config.ARGB_8888
        )
        out.setPixels(
            IntArray(outAlpha.size) {
                (outAlpha[it] shl 24) or 0x00FFFFFF
            },
            0, outWidth, 0, 0, outWidth, outHeight
        )
        return out
    }

    /**
     * Area-average an alpha mask down by an integer
     * [factor] (Round 426 supersampling). Each output
     * pixel is the mean of its factor x factor block,
     * which is what makes a 4x-rendered glyph edge
     * anti-aliased rather than jagged at final size.
     */
    internal fun boxDownsampleAlpha(
        alpha: IntArray,
        width: Int,
        height: Int,
        factor: Int
    ): IntArray {
        if (factor <= 1) return alpha.copyOf()
        val outWidth = width / factor
        val outHeight = height / factor
        val out = IntArray(outWidth * outHeight)
        val block = factor * factor
        for (oy in 0 until outHeight) {
            for (ox in 0 until outWidth) {
                var sum = 0
                for (dy in 0 until factor) {
                    val row = (oy * factor + dy) * width +
                        ox * factor
                    for (dx in 0 until factor) {
                        sum += alpha[row + dx]
                    }
                }
                out[oy * outWidth + ox] =
                    (sum + block / 2) / block
            }
        }
        return out
    }

    internal fun detailedAlphaMask(
        alpha: IntArray,
        width: Int,
        height: Int,
        largestStrokeOnly: Boolean = false
    ): IntArray {
        val exterior = exteriorMask(alpha, width, height)
        val stroke = if (largestStrokeOnly) {
            largestStrokeAlpha(alpha, width, height)
        } else {
            alpha
        }
        return IntArray(alpha.size) {
            if (exterior[it]) 0 else 255 - stroke[it]
        }
    }

    /**
     * Round 424 Buds Live detail, from the owner's photo
     * of the real earbud: one tilted speaker grille and
     * two small holes on the convex side. Positions are
     * fractions of Samsung's own glyph alpha bounds, so
     * the bean silhouette and rear arc stay Samsung's;
     * only those three details are carved into the solid
     * body. The grille is a transparent tilted oval with
     * a small restored mesh-dot grid, legible at Now Bar
     * size without pretending to reproduce every mesh
     * hole in the photo. Orientation is read from the
     * glyph itself: at mid-height the convex side reaches
     * its alpha bound while the concave side is inset, so
     * the manager L/R glyphs mirror correctly without
     * assuming which resource is which hand. The pill
     * profile differs only because list_ic_bean's bounds
     * include the rear-bean arc above-left of the body.
     * Existing separate interior marks in the manager
     * glyphs are not carved (largest stroke only), so
     * they do not duplicate the photo's holes/grille.
     * Round 430 owner direction: Galaxy Buds Live has
     * no nub, so only the largest solid component (the
     * bean body) survives; the rear-bean crescent atop
     * the glyph and the faint anti-aliased fringe ring
     * outside the stroke both drop, on the pill pair
     * and on L/R alike. Detail placement below still
     * uses the original glyph bounds, so the grille
     * and holes keep their Round 424 positions.
     */
    internal fun budsLiveDetailedAlphaMask(
        alpha: IntArray,
        width: Int,
        height: Int,
        pillProfile: Boolean
    ): IntArray {
        val base = largestComponentOnly(
            detailedAlphaMask(
                alpha, width, height,
                largestStrokeOnly = true
            ),
            width, height
        )
        var left = width
        var top = height
        var right = 0
        var bottom = 0
        for (y in 0 until height) {
            for (x in 0 until width) {
                if (alpha[y * width + x] > 32) {
                    if (x < left) left = x
                    if (y < top) top = y
                    if (x + 1 > right) right = x + 1
                    if (y + 1 > bottom) bottom = y + 1
                }
            }
        }
        if (right <= left || bottom <= top) return base
        val boundsWidth = (right - left).toFloat()
        val boundsHeight = (bottom - top).toFloat()

        var leftInset = Int.MAX_VALUE
        var rightInset = Int.MAX_VALUE
        val midTop = top + (0.43f * boundsHeight).roundToInt()
        val midBottom = top + (0.57f * boundsHeight).roundToInt()
        for (y in midTop until midBottom.coerceAtMost(height)) {
            var rowLeft = -1
            var rowRight = -1
            for (x in 0 until width) {
                if (alpha[y * width + x] > 32) {
                    if (rowLeft < 0) rowLeft = x
                    rowRight = x
                }
            }
            if (rowLeft >= 0) {
                leftInset = minOf(leftInset, rowLeft - left)
                rightInset = minOf(
                    rightInset, (right - 1) - rowRight
                )
            }
        }
        val convexRight = rightInset < leftInset

        val grilleFraction = if (pillProfile) {
            0.52f to 0.50f
        } else {
            0.43f to 0.42f
        }
        val holeFractions = if (pillProfile) {
            listOf(0.74f to 0.35f, 0.74f to 0.67f)
        } else {
            listOf(0.72f to 0.23f, 0.72f to 0.62f)
        }
        fun mapX(fraction: Float): Float =
            left + (if (convexRight) fraction else 1f - fraction) *
                boundsWidth
        fun mapY(fraction: Float): Float =
            top + fraction * boundsHeight

        val grilleX = mapX(grilleFraction.first)
        val grilleY = mapY(grilleFraction.second)
        // Round 426: smaller grille, closer to the
        // photo's proportion of the bean face.
        val grilleRadiusX = 0.066f * boundsWidth
        val grilleRadiusY = 0.074f * boundsHeight
        // Long axis tilted from vertical, top toward the
        // convex side as in the photo; mirrored with the
        // glyph so L/R lean the correct way.
        val tilt = Math.toRadians(
            if (convexRight) -18.0 else 18.0
        ).toFloat()
        val sinTilt = sin(tilt)
        val cosTilt = cos(tilt)
        val holeRadius = maxOf(2f, 0.021f * boundsHeight)
        val holes = holeFractions.map {
            mapX(it.first) to mapY(it.second)
        }
        val meshDots = mutableListOf<Pair<Float, Float>>()
        for (row in -2..2) {
            for (col in -1..1) {
                val along = row * (grilleRadiusY / 2.55f)
                val across = col * (grilleRadiusX / 1.65f) +
                    if (row % 2 != 0) grilleRadiusX * 0.18f else 0f
                val q = (across / grilleRadiusX) *
                    (across / grilleRadiusX) +
                    (along / grilleRadiusY) *
                    (along / grilleRadiusY)
                if (q <= 0.72f) {
                    meshDots += (
                        grilleX + across * cosTilt +
                            along * sinTilt
                        ) to (
                        grilleY - across * sinTilt +
                            along * cosTilt
                        )
                }
            }
        }
        val meshDotRadius = maxOf(1.1f, grilleRadiusX * 0.16f)

        // Carve feather in source pixels: at the 4x
        // supersampled render it must scale too, or the
        // grille/hole edges come back jagged after the
        // box downsample.
        val feather = maxOf(0.8f, width / 240f)
        val out = base.copyOf()
        for (y in 0 until height) {
            for (x in 0 until width) {
                val index = y * width + x
                if (base[index] <= 0) continue
                var value = base[index].toFloat()
                for ((holeX, holeY) in holes) {
                    val dx = x - holeX
                    val dy = y - holeY
                    val distance = sqrt(dx * dx + dy * dy)
                    val carve = (holeRadius + feather - distance)
                        .coerceIn(0f, 1f)
                    value = minOf(value, 255f * (1f - carve))
                }
                val dx = x - grilleX
                val dy = y - grilleY
                val along = dx * sinTilt + dy * cosTilt
                val across = dx * cosTilt - dy * sinTilt
                val q = (across / grilleRadiusX) *
                    (across / grilleRadiusX) +
                    (along / grilleRadiusY) *
                    (along / grilleRadiusY)
                if (q < 1.44f) {
                    val edge = (1f - sqrt(q)) *
                        minOf(grilleRadiusX, grilleRadiusY)
                    val carve = (edge + feather).coerceIn(0f, 1f)
                    value = minOf(value, 255f * (1f - carve))
                    for ((dotX, dotY) in meshDots) {
                        val dotDx = x - dotX
                        val dotDy = y - dotY
                        val distance = sqrt(
                            dotDx * dotDx + dotDy * dotDy
                        )
                        val dot = (meshDotRadius + feather * 0.75f - distance)
                            .coerceIn(0f, 1f)
                        value = maxOf(value, 255f * dot)
                    }
                }
                // Round 426 sharpening without jaggies:
                // a smoothstep S-curve (endpoints and
                // midpoint fixed) firms the edge up, and
                // the 4x render + box downsample in
                // detailedSolidBitmap turns it into a
                // clean anti-aliased ramp at final size.
                // Round 425's clipped linear ramp at 192
                // is what stair-stepped.
                val t = (value / 255f).coerceIn(0f, 1f)
                out[index] = (255f * t * t * (3f - 2f * t))
                    .roundToInt().coerceIn(0, 255)
            }
        }
        return out
    }

    /**
     * Alpha of only the largest connected stroke
     * component (8-connected). Separate interior marks
     * are dropped so Round 424's photo details replace
     * them instead of doubling up.
     */
    private fun largestStrokeAlpha(
        alpha: IntArray,
        width: Int,
        height: Int
    ): IntArray {
        val seen = BooleanArray(alpha.size)
        var largest = emptyList<Int>()
        for (start in alpha.indices) {
            if (alpha[start] <= 32 || seen[start]) continue
            val component = mutableListOf<Int>()
            val queue = ArrayDeque<Int>()
            seen[start] = true
            queue.addLast(start)
            while (queue.isNotEmpty()) {
                val index = queue.removeFirst()
                component += index
                val x = index % width
                val y = index / width
                for (dy in -1..1) {
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val nx = x + dx
                        val ny = y + dy
                        if (nx !in 0 until width ||
                            ny !in 0 until height
                        ) {
                            continue
                        }
                        val next = ny * width + nx
                        if (!seen[next] && alpha[next] > 32) {
                            seen[next] = true
                            queue.addLast(next)
                        }
                    }
                }
            }
            if (component.size > largest.size) {
                largest = component
            }
        }
        val out = IntArray(alpha.size)
        for (index in largest) out[index] = alpha[index]
        return out
    }

    /**
     * Round 430: alpha of only the largest solid
     * component (the Buds Live bean body). The owner
     * directed that Buds Live has no nub, so
     * list_ic_bean's rear-bean crescent drops along
     * with the stroke's outer anti-aliased fringe
     * ring and its fragments, on pill and L/R alike.
     * Components are 8-connected at alpha > 224:
     * fringe pixels cap at 222 (stroke alpha above
     * the exterior flood's 32), so at 224 the fringe
     * cannot bridge through the groove onto the body
     * as dotted speckles the way it did at 128.
     */
    private fun largestComponentOnly(
        mask: IntArray,
        width: Int,
        height: Int
    ): IntArray {
        val seen = BooleanArray(mask.size)
        var body = emptyList<Int>()
        for (start in mask.indices) {
            if (mask[start] <= 224 || seen[start]) continue
            val component = mutableListOf<Int>()
            val queue = ArrayDeque<Int>()
            seen[start] = true
            queue.addLast(start)
            while (queue.isNotEmpty()) {
                val index = queue.removeFirst()
                component += index
                val x = index % width
                val y = index / width
                for (dy in -1..1) {
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val nx = x + dx
                        val ny = y + dy
                        if (nx !in 0 until width ||
                            ny !in 0 until height
                        ) {
                            continue
                        }
                        val next = ny * width + nx
                        if (!seen[next] && mask[next] > 224) {
                            seen[next] = true
                            queue.addLast(next)
                        }
                    }
                }
            }
            if (component.size > body.size) {
                body = component
            }
        }
        val out = IntArray(mask.size)
        for (index in body) {
            out[index] = mask[index]
        }
        return out
    }

    internal fun filledAlphaMask(
        alpha: IntArray,
        width: Int,
        height: Int
    ): IntArray {
        val exterior = exteriorMask(alpha, width, height)
        return IntArray(alpha.size) {
            if (exterior[it]) alpha[it] else 255
        }
    }

    private fun exteriorMask(
        alpha: IntArray,
        width: Int,
        height: Int
    ): BooleanArray {
        val exterior = BooleanArray(width * height)
        val queue = ArrayDeque<Int>()
        fun seed(index: Int) {
            if (!exterior[index] && alpha[index] <= 32) {
                exterior[index] = true
                queue.addLast(index)
            }
        }
        for (x in 0 until width) {
            seed(x)
            seed((height - 1) * width + x)
        }
        for (y in 0 until height) {
            seed(y * width)
            seed(y * width + width - 1)
        }
        while (queue.isNotEmpty()) {
            val index = queue.removeFirst()
            val x = index % width
            val y = index / width
            if (x > 0) seed(index - 1)
            if (x + 1 < width) seed(index + 1)
            if (y > 0) seed(index - width)
            if (y + 1 < height) seed(index + width)
        }
        return exterior
    }

    private fun alphaBounds(bitmap: Bitmap): IntArray? {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        var alphaLeft = width
        var alphaTop = height
        var alphaRight = 0
        var alphaBottom = 0
        for (y in 0 until height) {
            for (x in 0 until width) {
                if (pixels[y * width + x] ushr 24 != 0) {
                    if (x < alphaLeft) alphaLeft = x
                    if (y < alphaTop) alphaTop = y
                    if (x + 1 > alphaRight) alphaRight = x + 1
                    if (y + 1 > alphaBottom) alphaBottom = y + 1
                }
            }
        }
        if (alphaRight <= alphaLeft || alphaBottom <= alphaTop) {
            return null
        }
        return intArrayOf(alphaLeft, alphaTop, alphaRight, alphaBottom)
    }

    internal fun mirroredBitmap(source: Bitmap): Bitmap {
        val mirrored = Bitmap.createBitmap(
            source.width, source.height,
            Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(mirrored)
        canvas.scale(-1f, 1f, source.width / 2f, 0f)
        canvas.drawBitmap(source, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
        return mirrored
    }

    private fun alphaNormalizedBitmap(
        bitmap: Bitmap,
        targetFraction: Float = 29f / 30f
    ): Bitmap {
        val alpha = alphaBounds(bitmap) ?: return bitmap
        val normalized = Bitmap.createBitmap(
            RENDER_SIZE_PX, RENDER_SIZE_PX,
            Bitmap.Config.ARGB_8888
        )
        val dest = alphaNormalizedBounds(
            alpha[0], alpha[1], alpha[2], alpha[3],
            RENDER_SIZE_PX,
            targetFraction
        )
        Canvas(normalized).drawBitmap(
            bitmap, null,
            android.graphics.Rect(dest[0], dest[1], dest[2], dest[3]),
            Paint(Paint.FILTER_BITMAP_FLAG)
        )
        return normalized
    }

    // Only the pair glyph is alpha-normalized: REA
    // measured its alpha box at 29x17.3dp inside the
    // 38x22 viewport, while Buds3+ ic_buds glyph is
    // 30x18.65dp in 30x30. Target 29/30 renders the
    // pair at Samsung's designed scale (186px wide in
    // the 192 canvas, small safe margin). Single-earbud
    // fallbacks are not normalized here; the same
    // target would overshoot them.
    private val BEAN_BUDS_ICON_NAMES = setOf(
        "soundcraft_ic_buds2_pair_solid"
    )

    /**
     * Destination rect that scales an alpha bounding box
     * so its larger side occupies [targetFraction] of the
     * square canvas, centred and aspect-preserving. The
     * returned rect is for drawing the whole source bitmap
     * (including its transparent padding), so it may extend
     * beyond the canvas; only padding is cropped.
     */
    internal fun alphaNormalizedBounds(
        alphaLeft: Int,
        alphaTop: Int,
        alphaRight: Int,
        alphaBottom: Int,
        canvasSize: Int,
        targetFraction: Float = 29f / 30f
    ): IntArray {
        val alphaWidth = alphaRight - alphaLeft
        val alphaHeight = alphaBottom - alphaTop
        if (alphaWidth <= 0 || alphaHeight <= 0) {
            return intArrayOf(0, 0, canvasSize, canvasSize)
        }
        val scale = canvasSize * targetFraction /
            maxOf(alphaWidth, alphaHeight)
        val width = maxOf(1, (canvasSize * scale).toInt())
        val height = maxOf(1, (canvasSize * scale).toInt())
        val left = ((canvasSize - alphaWidth * scale) / 2f -
            alphaLeft * scale).toInt()
        val top = ((canvasSize - alphaHeight * scale) / 2f -
            alphaTop * scale).toInt()
        return intArrayOf(left, top, left + width, top + height)
    }

    internal fun fittedBounds(
        intrinsicWidth: Int,
        intrinsicHeight: Int,
        canvasSize: Int
    ): IntArray {
        if (intrinsicWidth <= 0 || intrinsicHeight <= 0) {
            return intArrayOf(0, 0, canvasSize, canvasSize)
        }
        val scale = minOf(
            canvasSize.toFloat() / intrinsicWidth,
            canvasSize.toFloat() / intrinsicHeight
        )
        val width = maxOf(1, (intrinsicWidth * scale).toInt())
        val height = maxOf(1, (intrinsicHeight * scale).toInt())
        val left = (canvasSize - width) / 2
        val top = (canvasSize - height) / 2
        return intArrayOf(left, top, left + width, top + height)
    }

    private fun loadBitmap(
        context: Context,
        sourcePackage: String,
        resourceName: String,
        normalizeAlphaBounds: Boolean = false,
        renderSizePx: Int = RENDER_SIZE_PX
    ): Bitmap? {
        // Round 80: rounds 77–79 loaded through
        // PackageManager.getResourcesForApplication and silently
        // got nothing — Samsung's glyphs carry theme references
        // that only resolve under the owning package's own
        // context, which is the path the round-78 probe proved
        // (46 PNGs rendered). Every outcome is logged once per
        // kind so a silent fallback can never pass as success
        // again.
        return try {
            val packageContext = context.createPackageContext(
                sourcePackage,
                Context.CONTEXT_IGNORE_SECURITY
            )
            val resources = packageContext.resources
            val resourceId =
                resources.getIdentifier(resourceName, "drawable", sourcePackage)
            if (resourceId == 0) {
                return null
            }
            @Suppress("DEPRECATION")
            val drawable = resources.getDrawable(resourceId, null)
            if (drawable == null) {
                return null
            }
            val bitmap = Bitmap.createBitmap(
                renderSizePx,
                renderSizePx,
                Bitmap.Config.ARGB_8888
            )
            val canvas = Canvas(bitmap)
            // 2026-12-23: fit the drawable's own aspect
            // inside the square canvas, centred, instead
            // of stretching its bounds to the full square.
            // Non-square Samsung glyphs were squeezed:
            // soundcraft_ic_buds2_pair_solid is 38x22dp
            // (owner's Buds2 pill pair came out narrow),
            // widget_buds_cradle_white is 168x108px and
            // soundcraft_ic_buds3_left_solid is 54x66px.
            // The canvas stays square for the chip slot;
            // only the glyph keeps its true proportions.
            val bounds = fittedBounds(
                drawable.intrinsicWidth,
                drawable.intrinsicHeight,
                renderSizePx
            )
            drawable.setBounds(bounds[0], bounds[1], bounds[2], bounds[3])
            drawable.draw(canvas)
            if (normalizeAlphaBounds) {
                alphaNormalizedBitmap(bitmap)
            } else {
                bitmap
            }
        } catch (error: Exception) {
            null
        }
    }

    // Round 335/410 (owner request): exact Samsung
    // left/right/case battery icons, not hand-drawn shapes.
    // Round 410 REA of 12 manager APKs proved only four
    // real sets, chosen atomically per model so L/R/Hộp
    // never mix generations (the Buds3 Pro photo: L took
    // budsunitemgr's lone left_buds3 while R fell through
    // to right_buds4, straight vs slanted stem):
    //  - generic bean set ic_battery_left/right/case:
    //    Buds+ popcornmgr, Live neobeanmgr, Pro atticmgr,
    //    Buds2 berrymgr, Buds2 Pro zenithmgr, FE pearlmgr,
    //    Core pianomgr (Round 411 dex usage; its unused
    //    *_buds3 drawables are shared-library entries).
    //  - Buds3 stem set ic_battery_*_buds3: Buds3 jellymgr,
    //    Buds3 Pro paranmgr, Buds3 FE gemstonemgr
    //    (Round 411 dex usage; full trio in all three).
    //  - Buds4 stem set ic_battery_*_buds4: Buds4/4 Pro
    //    budsunitemgr.
    //  - Buds 2019 fridaymgr: fd_home_gear_triathlon_*
    //    L/R only, no case icon exists.
    // Round 411 REA of pianomgr 7.0.25051551 and
    // gemstonemgr 8.0.25082151 proved the Round 410 family
    // inference exactly; atticmgr 6.0.26031351 re-checked
    // 2026-12-22 as still the latest Buds Pro Manager.
    // SystemUI ships no ic_battery_* part icon (REA of
    // Android 15/16 tables).
    // 2026-12-23 REA: SystemUI's own L/R/Hộp sets are the
    // SoundCraft trios. Android 16 carries
    // soundcraft_ic_buds2_left/right/case_solid (21x22,
    // 21x22, 22x22dp vectors) and
    // soundcraft_ic_buds3_left/right/case_solid (54x66,
    // 54x66, 66x66px webp); Android 15 carries only the
    // buds3 trio, which its SoundCraft battery layout
    // sets as the L/R/Hộp icons. SystemUI maps the whole
    // bean generation to the Buds2 family (see pill note
    // above), so bean models probe the SystemUI buds2
    // trio first; on Android 15 none of the three names
    // exists, so the whole manager generic trio answers
    // instead and generations never mix. The generic
    // manager case is a small outline pill beside solid
    // L/R blobs, which is what read as "not SystemUI".
    // 2026-12-23 solid REA (owner: Buds3 and later must
    // be solid white, not white outline; rasterised every
    // candidate and measured alpha coverage / enclosed
    // hole inside its bbox): the manager trios are
    // outline — ic_battery_left/right_buds3 0.30/0.27,
    // ic_battery_case_buds3 0.34/0.55,
    // ic_battery_left/right_buds4 0.38/0.26,
    // ic_battery_case_buds4 0.47/0.48. The solid trio is
    // SystemUI soundcraft_ic_buds3_left/right/case_solid
    // (0.46/0.07, 0.46/0.07, 0.80/0.00; identical assets
    // on Android 15 and 16), so Buds3/3 Pro/3 FE probe
    // it first. The same solid assets ship in the Buds3
    // managers as ic_buds3_main_left/right_solid plus
    // ic_buds3_mainpair_solid, which despite the name is
    // the solid case (66x66, stats identical to the
    // SoundCraft case; jellymgr/paranmgr/gemstonemgr
    // carry all three, other managers only the case, so
    // only those three packages are listed). No solid
    // Buds4 trio exists in SystemUI Android 15/16 (only
    // the single systemui_ic_buds4_solid, Android 16) or
    // in budsunitemgr 9.0/9.5 or any other manager on
    // hand. Round 418 uses that exact solid glyph for
    // Buds4 L/R; Round 420 puts the solid SoundCraft
    // case before the exact outline Buds4 case, at the
    // cost of its square case instead of Buds4's wide
    // case. The pair icon needs
    // no change: ic_buds is already a solid pair
    // (0.47/0.03), as are ic_buds3_pro/ic_buds3f
    // (0.50/0.08) behind it.
    // Buds 2019 case: fridaymgr has no case/cradle
    // drawable at all (full drawable table REA). The
    // closest Samsung case is popcornmgr's
    // widget_buds_cradle_white (Buds+ wide pill case,
    // 168x108px, outline like fridaymgr's L/R), then
    // SystemUI's soundcraft buds2 case, then the generic
    // manager case.
    // Nothing is copied into this app; the glyph is loaded
    // from Samsung's package and tinted to the card text
    // colour (single-colour mask).
    enum class BudsPart { LEFT, RIGHT, CASE }

    private val partIconCache = ConcurrentHashMap<String, Bitmap>()
    private val partIconMissing = ConcurrentHashMap.newKeySet<String>()

    fun budsPartIconBitmap(
        context: Context,
        part: BudsPart,
        model: GalaxyBudsModel?,
        tintColor: Int
    ): Bitmap? {
        val key = "${part.name}|${model?.name}|$tintColor"
        partIconCache[key]?.let { return it }
        if (key in partIconMissing) return null
        val appContext = context.applicationContext
        for ((sourcePackage, resourceName) in partIconCandidates(part, model)) {
            // Round 426: #livepilldetail is the SystemUI
            // list_ic_bean glyph (nub removed Round 430)
            // used for L/R; #livedetail is the manager
            // bean fallback. Both render at 4x and
            // box-downsample for a jag-free edge.
            val liveDetail = "#livedetail" in resourceName ||
                "#livepilldetail" in resourceName
            val loaded = loadBitmap(
                appContext, sourcePackage,
                resourceName.removeSuffix("#mirror")
                    .removeSuffix("#livepilldetail")
                    .removeSuffix("#livedetail")
                    .removeSuffix("#detail"),
                renderSizePx = if (liveDetail) {
                    RENDER_SIZE_PX * 4
                } else {
                    RENDER_SIZE_PX
                }
            ) ?: continue
            val filled = when {
                liveDetail -> detailedSolidBitmap(
                    loaded,
                    liveDetails = true,
                    pillProfile =
                        "#livepilldetail" in resourceName
                )
                resourceName.endsWith("#detail") ->
                    detailedSolidBitmap(loaded)
                else -> loaded
            }
            // Round 428: enlarge only the SystemUI Buds
            // Live L/R glyph inside its canvas; the
            // manager fallback already fills its canvas,
            // and the case icon and every other model's
            // part icons keep the scale Samsung shipped.
            val sized = if (
                "#livepilldetail" in resourceName &&
                part != BudsPart.CASE
            ) {
                alphaNormalizedBitmap(
                    filled,
                    LIVE_PART_ICON_TARGET_FRACTION
                )
            } else {
                filled
            }
            val raw = if (resourceName.endsWith("#mirror")) {
                mirroredBitmap(sized)
            } else {
                sized
            }
            val tinted = scaledForRemoteViews(tintBitmap(raw, tintColor))
            Log.i(
                TAG,
                "SamsungIcons: Buds part icon $part from " +
                    "$sourcePackage $resourceName"
            )
            partIconCache[key] = tinted
            return tinted
        }
        Log.i(TAG, "SamsungIcons: no Samsung Buds part icon for $part")
        partIconMissing.add(key)
        return null
    }

    // One manager package + one icon set. A set is only
    // listed for a package REA proved carries the full
    // trio (or L/R for Buds 2019), so whichever entry
    // answers first, all three parts come from the same
    // generation. Partial carriers (budsunitemgr's lone
    // left_buds3, jellymgr's lone left_buds4) are never
    // listed for that set.
    private data class PartIconSet(
        val sourcePackage: String,
        val left: String,
        val right: String,
        val case: String?
    ) {
        fun resource(part: BudsPart): String? = when (part) {
            BudsPart.LEFT -> left
            BudsPart.RIGHT -> right
            BudsPart.CASE -> case
        }
    }

    private fun genericSet(pkg: String) = PartIconSet(
        "com.samsung.accessory.$pkg",
        "ic_battery_left", "ic_battery_right", "ic_battery_case"
    )

    private fun buds3Set(pkg: String) = PartIconSet(
        "com.samsung.accessory.$pkg",
        "ic_battery_left_buds3", "ic_battery_right_buds3",
        "ic_battery_case_buds3"
    )

    private val BUDS4_SET = PartIconSet(
        "com.samsung.accessory.budsunitemgr",
        "ic_battery_left_buds4", "ic_battery_right_buds4",
        "ic_battery_case_buds4"
    )

    // SystemUI SoundCraft trios (2026-12-23 REA above).
    private val SYSTEMUI_BUDS2_SET = PartIconSet(
        SYSTEMUI_PACKAGE,
        "soundcraft_ic_buds2_left_solid",
        "soundcraft_ic_buds2_right_solid",
        "soundcraft_ic_buds2_case_solid"
    )

    private val SYSTEMUI_BUDS3_SET = PartIconSet(
        SYSTEMUI_PACKAGE,
        "soundcraft_ic_buds3_left_solid",
        "soundcraft_ic_buds3_right_solid",
        "soundcraft_ic_buds3_case_solid"
    )

    // Manager copy of the same solid trio (2026-12-23
    // REA above); mainpair_solid is the case asset.
    private fun mainSolidSet(pkg: String) = PartIconSet(
        "com.samsung.accessory.$pkg",
        "ic_buds3_main_left_solid",
        "ic_buds3_main_right_solid",
        "ic_buds3_mainpair_solid"
    )

    internal fun partIconCandidates(
        part: BudsPart,
        model: GalaxyBudsModel?
    ): List<Pair<String, String>> {
        val genericFallback = listOf(
            genericSet("berrymgr"), genericSet("zenithmgr"),
            genericSet("pearlmgr"), genericSet("popcornmgr"),
            genericSet("neobeanmgr"), genericSet("atticmgr"),
            genericSet("pianomgr")
        )
        val buds3Fallback = listOf(
            buds3Set("jellymgr"), buds3Set("paranmgr"),
            buds3Set("gemstonemgr")
        )
        // Solid manager trio, only the packages REA
        // proved carry all three (2026-12-23 above).
        val mainSolidFallback = listOf(
            mainSolidSet("jellymgr"), mainSolidSet("paranmgr"),
            mainSolidSet("gemstonemgr")
        )
        val sets = when (model) {
            GalaxyBudsModel.BUDS -> listOf(
                PartIconSet(
                    "com.samsung.accessory.fridaymgr",
                    "fd_home_gear_triathlon_left",
                    "fd_home_gear_triathlon_right",
                    // No fridaymgr case exists; the case
                    // candidates are prepended below.
                    null
                ),
                SYSTEMUI_BUDS2_SET
            ) + genericFallback
            GalaxyBudsModel.BUDS_PLUS -> listOf(
                SYSTEMUI_BUDS2_SET, genericSet("popcornmgr")
            ) + genericFallback
            GalaxyBudsModel.BUDS_LIVE -> listOf(
                // L/R take SystemUI's exact Live glyph
                // list_ic_bean, mirrored for the right
                // ear (Round 430: the native glyph is
                // the left earbud, as in the pill pair;
                // Round 426 had L/R swapped, and the
                // rear-bean nub is removed in the mask
                // because Buds Live has no nub); cradle
                // still comes from neobeanmgr below.
                // Round 424 photo details (smaller grille
                // + two holes) ride along via
                // #livepilldetail.
                PartIconSet(
                    SYSTEMUI_PACKAGE,
                    "list_ic_bean#livepilldetail",
                    "list_ic_bean#livepilldetail#mirror",
                    null
                ),
                // Fallback trio: neobeanmgr widget bean
                // L/R + exact Live cradle,
                // detailed solid (Rounds 423-424).
                PartIconSet(
                    "com.samsung.accessory.neobeanmgr",
                    "widget_buds_left_white#livedetail",
                    "widget_buds_right_white#livedetail",
                    "widget_buds_cradle_white#detail"
                ),
                SYSTEMUI_BUDS2_SET, genericSet("neobeanmgr")
            ) + genericFallback
            GalaxyBudsModel.BUDS_PRO -> listOf(
                SYSTEMUI_BUDS2_SET, genericSet("atticmgr")
            ) + genericFallback
            GalaxyBudsModel.BUDS2 -> listOf(
                SYSTEMUI_BUDS2_SET, genericSet("berrymgr")
            ) + genericFallback
            GalaxyBudsModel.BUDS2_PRO -> listOf(
                SYSTEMUI_BUDS2_SET, genericSet("zenithmgr")
            ) + genericFallback
            GalaxyBudsModel.BUDS_FE -> listOf(
                SYSTEMUI_BUDS2_SET, genericSet("pearlmgr")
            ) + genericFallback
            // pianomgr generic trio proven Round 411.
            GalaxyBudsModel.BUDS_CORE -> listOf(
                SYSTEMUI_BUDS2_SET, genericSet("pianomgr")
            ) + genericFallback
            // Solid trio first (2026-12-23 REA above):
            // SystemUI, then the manager copy with the
            // exact manager first, then the outline
            // manager trios as last resort.
            GalaxyBudsModel.BUDS3 ->
                listOf(SYSTEMUI_BUDS3_SET) + mainSolidFallback +
                    buds3Fallback + listOf(BUDS4_SET)
            GalaxyBudsModel.BUDS3_PRO -> listOf(
                SYSTEMUI_BUDS3_SET,
                mainSolidSet("paranmgr"), mainSolidSet("jellymgr"),
                mainSolidSet("gemstonemgr"),
                buds3Set("paranmgr"), buds3Set("jellymgr"),
                BUDS4_SET
            )
            // gemstonemgr buds3 trio proven Round 411.
            GalaxyBudsModel.BUDS3_FE -> listOf(
                SYSTEMUI_BUDS3_SET, mainSolidSet("gemstonemgr")
            ) + mainSolidFallback + buds3Fallback +
                listOf(BUDS4_SET)
            // Round 418: Buds4 uses its own exact icons:
            // SystemUI solid single glyph for L, its mirror
            // for R. Round 420 REA found no exact solid
            // Buds4 case in SystemUI Android 15/16 or
            // budsunitemgr 9.0/9.5: ic_battery_case_buds4
            // and ic_device_t1_case are both outline. Per
            // the owner, Buds4 and later use a solid case,
            // so SystemUI's solid SoundCraft case (then the
            // identical manager mainpair asset) answers
            // before the exact outline Buds4 trio.
            GalaxyBudsModel.BUDS4, GalaxyBudsModel.BUDS4_PRO ->
                listOf(
                    PartIconSet(
                        SYSTEMUI_PACKAGE,
                        "systemui_ic_buds4_solid",
                        "systemui_ic_buds4_solid#mirror",
                        null
                    ),
                    SYSTEMUI_BUDS3_SET
                ) + mainSolidFallback + listOf(BUDS4_SET) +
                    buds3Fallback
            GalaxyBudsModel.UNKNOWN, null ->
                listOf(SYSTEMUI_BUDS3_SET) + mainSolidFallback +
                    buds3Fallback + listOf(BUDS4_SET)
        }
        val candidates = sets.mapNotNull { set ->
            set.resource(part)?.let { set.sourcePackage to it }
        }
        // Buds 2019 case (2026-12-23 REA above): fridaymgr
        // has no case drawable, so probe the Buds+ pill
        // cradle first, then the SystemUI buds2 case and
        // generic manager cases already in the list.
        val withBudsCase = if (
            model == GalaxyBudsModel.BUDS && part == BudsPart.CASE
        ) {
            listOf(
                "com.samsung.accessory.popcornmgr" to
                    "widget_buds_cradle_white"
            ) + candidates
        } else {
            candidates
        }
        return withBudsCase.distinct()
    }

    // Round 336 (owner request): exact Samsung noise-mode
    // icons for the slider circles, replacing the generic
    // Material person glyph. REA evidence: jellymgr and
    // budsunitemgr resources.arsc both map drawable
    // ic_buds3_anc_off (person + 40% arc), ic_buds3_anc_on
    // (person + solid arc), ic_buds3_ambient_sound (person
    // + sound dots) and ic_buds3_adaptive (person + bars),
    // 44-viewport white vectors; jellymgr also carries the
    // widget PNGs widget_ic_anc / widget_ic_noise_control.
    // SystemUI is probed first at runtime with the exact
    // names, then the two Samsung manager packages.
    // Nothing is copied into this app.
    private val noiseIconCache = ConcurrentHashMap<String, Bitmap>()
    private val noiseIconMissing = ConcurrentHashMap.newKeySet<String>()

    fun budsNoiseIconBitmap(
        context: Context,
        mode: GalaxyBudsNoiseMode,
        tintColor: Int
    ): Bitmap? {
        val key = "${mode.name}|$tintColor"
        noiseIconCache[key]?.let { return it }
        if (key in noiseIconMissing) return null
        val appContext = context.applicationContext
        for ((sourcePackage, resourceName) in noiseIconCandidates(mode)) {
            val raw = loadBitmap(appContext, sourcePackage, resourceName)
                ?: continue
            val tinted = scaledForRemoteViews(tintBitmap(raw, tintColor))
            Log.i(
                TAG,
                "SamsungIcons: Buds noise icon $mode from " +
                    "$sourcePackage $resourceName"
            )
            noiseIconCache[key] = tinted
            return tinted
        }
        Log.i(TAG, "SamsungIcons: no Samsung Buds noise icon for $mode")
        noiseIconMissing.add(key)
        return null
    }

    private fun noiseIconCandidates(
        mode: GalaxyBudsNoiseMode
    ): List<Pair<String, String>> {
        val exact = when (mode) {
            GalaxyBudsNoiseMode.OFF -> "ic_buds3_anc_off"
            GalaxyBudsNoiseMode.ANC -> "ic_buds3_anc_on"
            GalaxyBudsNoiseMode.AMBIENT -> "ic_buds3_ambient_sound"
            GalaxyBudsNoiseMode.ADAPTIVE -> "ic_buds3_adaptive"
        }
        val candidates = mutableListOf<Pair<String, String>>()
        for (sourcePackage in listOf(
            SYSTEMUI_PACKAGE,
            "com.samsung.accessory.jellymgr",
            "com.samsung.accessory.budsunitemgr"
        )) {
            candidates += sourcePackage to exact
        }
        // Secondary Samsung names REA also found, per mode.
        val secondary = when (mode) {
            GalaxyBudsNoiseMode.OFF -> listOf("widget_ic_noise_control")
            GalaxyBudsNoiseMode.ANC -> listOf(
                "widget_ic_anc", "touch_and_hold_ic_anc"
            )
            GalaxyBudsNoiseMode.AMBIENT -> listOf(
                "touch_and_hold_ic_ambient"
            )
            GalaxyBudsNoiseMode.ADAPTIVE -> listOf(
                "touch_and_hold_ic_adaptive"
            )
        }
        for (name in secondary) {
            candidates += SYSTEMUI_PACKAGE to name
            candidates += "com.samsung.accessory.jellymgr" to name
            candidates += "com.samsung.accessory.budsunitemgr" to name
        }
        return candidates
    }

    // Round 617: Tùy chỉnh Galaxy Buds entry icons use
    // Samsung's own Galaxy Buds / Buds3 menu glyphs,
    // loaded at runtime (SystemUI first, then jellymgr
    // and budsunitemgr). REA resources.arsc names:
    // jellymgr image_icon_* menu set plus Buds3/UI8
    // ic_* siblings; budsunitemgr routine icons cover
    // gaming. Nothing is copied; no match returns null
    // and Dart keeps its Material fallback. Earbud
    // lights has no proven Samsung menu drawable in
    // the REA managers, so it deliberately falls back.
    private val entryIconCache = ConcurrentHashMap<String, Bitmap>()
    private val entryIconMissing = ConcurrentHashMap.newKeySet<String>()

    internal fun budsEntryIconCandidates(
        entry: String
    ): List<Pair<String, String>> {
        val names = when (entry) {
            "EQUALIZER" -> listOf(
                "home_settings_ic_equalizer",
                "routines_ic_action_equalizer",
                "ic_able_routine_equalizer"
            )
            "TOUCH_CONTROLS" -> listOf(
                "ic_touch_controls_buds3",
                "ic_touch_controls_ui8",
                "widget_ic_touch_controls",
                "routines_ic_action_touchpad"
            )
            "IN_EAR_DETECTION" -> listOf(
                "ic_inear_detection_buds3"
            )
            "FIND_EARBUDS" -> listOf(
                "ic_fme_buds3",
                "ic_fme_ui8",
                "home_settings_ic_fme",
                "ic_find_my_earbuds_sound"
            )
            "AUDIO" -> listOf(
                "ic_sounds_ui8",
                "ic_sounds",
                "home_settings_ic_sounds"
            )
            "HEARING_ENHANCEMENTS" -> emptyList()
            "AUDIO_360" -> listOf(
                "widget_ic_360_audio",
                "routines_ic_spatial_audio",
                "ic_able_routine_360_audio"
            )
            "NECK_STRETCH" -> emptyList()
            "VOICE_CONTROLS" -> listOf(
                "ic_voice_control_ui8",
                "home_setting_ic_voice_control_non_bixby",
                "routines_ic_action_voice_commands",
                "ic_able_routine_hot_command"
            )
            "NOTIFICATIONS" -> listOf(
                "home_settings_ic_notifications"
            )
            "FIT_TEST" -> listOf(
                "home_settings_ic_fit_test",
                "ic_buds3_left_fit_test",
                "ic_tws_left_fit_test"
            )
            "SEAMLESS_CONNECTION" -> listOf(
                "ic_earbuds_connection_buds3",
                "ic_earbuds_connection_ui8",
                "ic_earbuds_connection_ui9",
                "ic_gw_auto_switching"
            )
            "GAMING_MODE" -> listOf(
                "ic_able_routine_gaming_mode",
                "routines_ic_action_gaming_mode",
                "routines_ic_action_buds_gaming_mode"
            )
            "TIPS" -> listOf(
                "ic_tips_ui8",
                "home_settings_ic_tips"
            )
            "ABOUT" -> listOf(
                "ic_about_earbuds_ui8"
            )
            else -> emptyList()
        }
        val candidates = mutableListOf<Pair<String, String>>()
        for (name in names) {
            candidates += SYSTEMUI_PACKAGE to name
            candidates += "com.samsung.accessory.jellymgr" to name
            candidates += "com.samsung.accessory.budsunitemgr" to name
        }
        return candidates.distinct()
    }

    fun budsEntryIconBitmap(
        context: Context,
        entry: String,
        tintColor: Int
    ): Bitmap? {
        val key = "$entry|$tintColor"
        entryIconCache[key]?.let { return it }
        if (key in entryIconMissing) return null
        val appContext = context.applicationContext
        for ((sourcePackage, resourceName) in
            budsEntryIconCandidates(entry)) {
            val raw = loadBitmap(appContext, sourcePackage, resourceName)
                ?: continue
            // Round 618: several Samsung menu drawables
            // (image_icon_* / Buds3 ic_*) are two-tone:
            // a light disc carrying a dark glyph. The
            // plain SRC_IN tint used for single-colour
            // glyphs filled the whole disc alpha and
            // erased the glyph, leaving the white circles
            // the owner photographed. Extract the glyph
            // by contrast against the disc instead, and
            // reject a candidate that still renders as a
            // near-solid blob so the next Samsung name —
            // or Dart's Material fallback — wins.
            val tinted = entryIconBitmap(raw, tintColor)
                ?: continue
            Log.i(
                TAG,
                "SamsungIcons: Buds entry icon $entry from " +
                    "$sourcePackage $resourceName"
            )
            entryIconCache[key] = tinted
            return tinted
        }
        Log.i(TAG, "SamsungIcons: no Samsung Buds entry icon for $entry")
        entryIconMissing.add(key)
        return null
    }

    private fun entryIconBitmap(
        raw: Bitmap,
        tintColor: Int
    ): Bitmap? {
        val pixels = IntArray(raw.width * raw.height)
        raw.getPixels(
            pixels, 0, raw.width, 0, 0, raw.width, raw.height
        )
        val masked = entryIconMaskPixels(
            pixels, raw.width, raw.height, tintColor
        ) ?: return null
        val out = Bitmap.createBitmap(
            raw.width, raw.height, Bitmap.Config.ARGB_8888
        )
        out.setPixels(
            masked, 0, raw.width, 0, 0, raw.width, raw.height
        )
        return scaledForRemoteViews(out)
    }

    // Pure pixel transform (unit-tested): single-colour
    // glyphs keep their alpha as the mask; two-tone
    // disc+ glyph drawables use luminance distance from
    // the border/disc colour as the mask, so a dark
    // glyph on a light disc (or the inverse) survives
    // tinting. Returns null for empty or near-solid
    // renders so callers fall through to the next
    // candidate instead of showing a white circle.
    internal fun entryIconMaskPixels(
        pixels: IntArray,
        width: Int,
        height: Int,
        tintColor: Int
    ): IntArray? {
        if (width <= 0 || height <= 0 ||
            pixels.size < width * height
        ) return null
        fun alpha(pixel: Int) = pixel ushr 24
        val total = width * height
        var opaque = 0
        val colourCounts = HashMap<Int, Int>()
        for (pixel in pixels) {
            if (alpha(pixel) < 128) continue
            opaque++
            val rgb = pixel and 0x00FFFFFF
            colourCounts[rgb] = (colourCounts[rgb] ?: 0) + 1
        }
        if (opaque == 0) return null
        val dominant = colourCounts.maxByOrNull { it.value }
        // Round 622 REA: real Buds3 menu PNGs
        // (ic_touch_controls_buds3 etc.) are a coloured
        // disc carrying a WHITE glyph, e.g. teal disc
        // 3581px + white glyph 1237px in 84x84. Round 618
        // assumed light disc + dark glyph, so twoTone was
        // false and the alpha mask filled the disc: the
        // white circles still photographed. A disc icon
        // is recognised structurally instead: opaque
        // coverage is high, one dominant disc colour, and
        // a minority of pixels far from that colour (the
        // glyph, either polarity). Mask = RGB distance
        // from the dominant disc colour.
        var far = 0
        var maxDist = 0
        if (dominant != null) {
            val dr = (dominant.key shr 16) and 0xFF
            val dg = (dominant.key shr 8) and 0xFF
            val db = dominant.key and 0xFF
            for (pixel in pixels) {
                if (alpha(pixel) < 128) continue
                val dist = kotlin.math.abs(((pixel shr 16) and 0xFF) - dr) +
                    kotlin.math.abs(((pixel shr 8) and 0xFF) - dg) +
                    kotlin.math.abs((pixel and 0xFF) - db)
                if (dist > maxDist) maxDist = dist
                if (dist > 120) far++
            }
        }
        val disc = dominant != null &&
            opaque > total * 0.35 &&
            dominant.value > opaque * 0.45 &&
            far > opaque * 0.03 && far < opaque * 0.50
        // High opaque coverage without a glyph minority
        // is a solid disc/blob: reject, never show it.
        if (!disc && opaque > total * 0.60) return null
        val tintRgb = tintColor and 0x00FFFFFF
        val out = IntArray(total)
        var maskedOpaque = 0
        val dr = if (dominant != null) (dominant.key shr 16) and 0xFF else 0
        val dg = if (dominant != null) (dominant.key shr 8) and 0xFF else 0
        val db = if (dominant != null) dominant.key and 0xFF else 0
        for (index in 0 until total) {
            val pixel = pixels[index]
            val a = alpha(pixel)
            val mask = if (disc) {
                val dist = kotlin.math.abs(((pixel shr 16) and 0xFF) - dr) +
                    kotlin.math.abs(((pixel shr 8) and 0xFF) - dg) +
                    kotlin.math.abs((pixel and 0xFF) - db)
                // Round 623: normalize to this icon's own
                // glyph distance. Find-my-earbuds uses a
                // light-grey disc + white glyph, whose raw
                // distance only reached partial alpha and
                // rendered grey beside the white icons;
                // coloured discs reached full alpha. The
                // glyph core must land at full tint alpha
                // for every disc colour, edges keep their
                // gradient.
                val range = (maxDist - 60).coerceAtLeast(60)
                val scaled = ((dist - 60).coerceAtLeast(0) * 255 / range)
                    .coerceAtMost(255)
                a * scaled / 255
            } else a
            if (mask >= 128) maskedOpaque++
            out[index] = (mask shl 24) or tintRgb
        }
        if (maskedOpaque == 0 || maskedOpaque > total * 0.60) return null
        return out
    }

    // Round 357 (owner request): the small white charging
    // bolt Samsung draws in the status-bar battery pill,
    // loaded as a real drawable at runtime — never redrawn
    // here. REA evidence: jellymgr and budsunitemgr
    // resources.arsc both map drawable
    // widget_ic_battery_charging_white to a vector bolt
    // (res/V_.xml; dark/low siblings share the same path).
    // SystemUI is probed first with that exact name and
    // bolt-specific status-bar patterns, then the two
    // Samsung manager packages with the REA-proven name,
    // then broader SystemUI battery-charging names last
    // (those may be a whole battery glyph on some builds).
    // The matched package + resource are logged so the
    // owner can confirm the source on device. No match
    // returns null and callers keep the current text bolt.
    private val chargingBoltCache = ConcurrentHashMap<Int, Bitmap>()
    private val chargingBoltMissing = ConcurrentHashMap.newKeySet<Int>()

    internal fun chargingBoltCandidates(): List<Pair<String, String>> {
        val candidates = mutableListOf<Pair<String, String>>()
        for (name in listOf(
            "widget_ic_battery_charging_white",
            "ic_battery_charging_bolt",
            "stat_sys_battery_charging_bolt",
            "ic_charging_bolt",
            "stat_sys_charging_bolt",
            "sem_ic_battery_charging_bolt",
            "ic_sem_battery_charging_bolt",
            "ic_bolt_charging",
            "stat_sys_bolt_charging"
        )) {
            candidates += SYSTEMUI_PACKAGE to name
        }
        candidates +=
            "com.samsung.accessory.jellymgr" to
                "widget_ic_battery_charging_white"
        candidates +=
            "com.samsung.accessory.budsunitemgr" to
                "widget_ic_battery_charging_white"
        for (name in listOf(
            "stat_sys_battery_charging",
            "ic_battery_charging",
            "sem_stat_sys_battery_charging",
            "ic_sem_battery_charging",
            "ic_qs_battery_charging",
            "qs_battery_charging",
            "battery_charging_icon",
            "stat_sys_battery_charge",
            "ic_battery_charge"
        )) {
            candidates += SYSTEMUI_PACKAGE to name
        }
        return candidates.distinct()
    }

    fun chargingBoltBitmap(context: Context, tintColor: Int): Bitmap? {
        chargingBoltCache[tintColor]?.let { return it }
        if (tintColor in chargingBoltMissing) return null
        val appContext = context.applicationContext
        for ((sourcePackage, resourceName) in chargingBoltCandidates()) {
            val raw = loadBitmapPreservingAspect(
                appContext, sourcePackage, resourceName
            ) ?: continue
            val tinted = scaledForRemoteViews(tintBitmap(trimTransparent(raw), tintColor))
            Log.i(
                TAG,
                "SamsungIcons: charging bolt icon from " +
                    "$sourcePackage $resourceName"
            )
            chargingBoltCache[tintColor] = tinted
            return tinted
        }
        Log.i(
            TAG,
            "SamsungIcons: no Samsung charging bolt icon found, " +
                "keeping text bolt"
        )
        chargingBoltMissing.add(tintColor)
        return null
    }

    // The status-bar bolt is tall and narrow; rendering it
    // into the square part/noise canvas would stretch it.
    // Keep the drawable's own aspect, then trim transparent
    // padding so the small inline slot shows the bolt at
    // full height.
    private fun loadBitmapPreservingAspect(
        context: Context,
        sourcePackage: String,
        resourceName: String
    ): Bitmap? {
        return try {
            val packageContext = context.createPackageContext(
                sourcePackage,
                Context.CONTEXT_IGNORE_SECURITY
            )
            val resources = packageContext.resources
            val resourceId =
                resources.getIdentifier(resourceName, "drawable", sourcePackage)
            if (resourceId == 0) {
                return null
            }
            @Suppress("DEPRECATION")
            val drawable = resources.getDrawable(resourceId, null)
                ?: return null
            val intrinsicWidth = drawable.intrinsicWidth
            val intrinsicHeight = drawable.intrinsicHeight
            val width: Int
            val height: Int
            if (intrinsicWidth > 0 && intrinsicHeight > 0) {
                val scale = RENDER_SIZE_PX.toFloat() /
                    maxOf(intrinsicWidth, intrinsicHeight)
                width = maxOf(1, (intrinsicWidth * scale).toInt())
                height = maxOf(1, (intrinsicHeight * scale).toInt())
            } else {
                width = RENDER_SIZE_PX
                height = RENDER_SIZE_PX
            }
            val bitmap = Bitmap.createBitmap(
                width, height, Bitmap.Config.ARGB_8888
            )
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, width, height)
            drawable.draw(canvas)
            bitmap
        } catch (error: Exception) {
            null
        }
    }

    private fun trimTransparent(source: Bitmap): Bitmap {
        var left = source.width
        var top = source.height
        var right = -1
        var bottom = -1
        val row = IntArray(source.width)
        for (y in 0 until source.height) {
            source.getPixels(row, 0, source.width, 0, y, source.width, 1)
            for (x in row.indices) {
                if (row[x] ushr 24 != 0) {
                    if (x < left) left = x
                    if (x > right) right = x
                    if (y < top) top = y
                    if (y > bottom) bottom = y
                }
            }
        }
        if (right < left || bottom < top) return source
        if (left == 0 && top == 0 &&
            right == source.width - 1 && bottom == source.height - 1
        ) {
            return source
        }
        return Bitmap.createBitmap(
            source, left, top, right - left + 1, bottom - top + 1
        )
    }

    // Round 385: part/bolt icons display at most 36dp,
    // but were parcelled into every Buds notification at
    // 192px. Cap the cached RemoteViews bitmap at 96px;
    // the exact Samsung drawable is unchanged, only its
    // raster size matches the slot and cuts binder/GC work
    // on repeated travel/arrival posts.
    private fun scaledForRemoteViews(source: Bitmap): Bitmap {
        val maxSide = maxOf(source.width, source.height)
        if (maxSide <= 96) return source
        val scale = 96f / maxSide
        return Bitmap.createScaledBitmap(
            source,
            maxOf(1, (source.width * scale).toInt()),
            maxOf(1, (source.height * scale).toInt()),
            true
        )
    }

    private fun tintBitmap(source: Bitmap, tintColor: Int): Bitmap {
        val out = Bitmap.createBitmap(
            source.width, source.height, Bitmap.Config.ARGB_8888
        )
        val paint = Paint().apply {
            colorFilter = PorterDuffColorFilter(
                tintColor, PorterDuff.Mode.SRC_IN
            )
        }
        Canvas(out).drawBitmap(source, 0f, 0f, paint)
        return out
    }
}
