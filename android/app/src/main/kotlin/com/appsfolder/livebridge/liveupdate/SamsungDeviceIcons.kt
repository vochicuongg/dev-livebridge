package com.kakao.taxi.liveupdate

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.util.Log
import java.util.concurrent.ConcurrentHashMap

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

    private val RESOURCE_NAMES = mapOf(
        ConnectedDeviceKind.WATCH to "ic_watch",
        ConnectedDeviceKind.BUDS to "ic_buds",
        ConnectedDeviceKind.BAND to "ic_fit",
        ConnectedDeviceKind.RING to "ic_ring"
    )

    private val bitmapCache = ConcurrentHashMap<ConnectedDeviceKind, Bitmap>()
    private val missingKinds = ConcurrentHashMap.newKeySet<ConnectedDeviceKind>()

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

    @Volatile
    private var budsIconCache: Bitmap? = null

    @Volatile
    private var budsIconProbed = false

    fun budsIconBitmap(context: Context): Bitmap? {
        budsIconCache?.let { return it }
        if (budsIconProbed) return null
        budsIconProbed = true
        val appContext = context.applicationContext
        for (resourceName in SYSTEMUI_BUDS_RESOURCE_NAMES) {
            val bitmap = loadBitmap(appContext, SYSTEMUI_PACKAGE, resourceName)
            if (bitmap != null) {
                Log.i(
                    TAG,
                    "SamsungIcons: Buds pill icon from SystemUI $resourceName"
                )
                budsIconCache = bitmap
                return bitmap
            }
        }
        // No SystemUI glyph on this build: return null so the
        // caller uses the built-in two-earbud vector instead of
        // the Wearable ring glyph the owner rejected.
        Log.i(TAG, "SamsungIcons: no SystemUI Buds glyph found, using built-in")
        return null
    }

    fun iconBitmap(context: Context, kind: ConnectedDeviceKind): Bitmap? {
        bitmapCache[kind]?.let { return it }
        if (kind in missingKinds) {
            return null
        }
        val bitmap = loadBitmap(context.applicationContext, kind)
        if (bitmap == null) {
            missingKinds.add(kind)
            return null
        }
        bitmapCache[kind] = bitmap
        return bitmap
    }

    private fun loadBitmap(context: Context, kind: ConnectedDeviceKind): Bitmap? {
        val resourceName = RESOURCE_NAMES[kind] ?: return null
        return loadBitmap(context, SOURCE_PACKAGE, resourceName)
    }

    private fun loadBitmap(
        context: Context,
        sourcePackage: String,
        resourceName: String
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
                RENDER_SIZE_PX,
                RENDER_SIZE_PX,
                Bitmap.Config.ARGB_8888
            )
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, RENDER_SIZE_PX, RENDER_SIZE_PX)
            drawable.draw(canvas)
            bitmap
        } catch (error: Exception) {
            null
        }
    }

    // Round 335 (owner request): exact Samsung left/right/case
    // battery icons, not hand-drawn shapes. REA evidence:
    // jellymgr (com.samsung.accessory.jellymgr, Galaxy Buds3
    // Manager) resources.arsc maps drawable
    // ic_battery_left_buds3 / ic_battery_right_buds3 (24dp
    // white vectors) and ic_battery_case_buds3 (72px white
    // PNG); budsunitemgr carries ic_battery_left_buds3 plus
    // the Buds4 set ic_battery_left/right/case_buds4. No
    // SystemUI APK is available offline, so SystemUI is
    // probed first at runtime with the same names (plus
    // generic variants), then the two Samsung manager
    // packages installed on the phone. Nothing is copied
    // into this app; the glyph is loaded from Samsung's
    // package and tinted to the card text colour (Samsung
    // draws them white / #252528, a single-colour mask).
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
            val raw = loadBitmap(appContext, sourcePackage, resourceName)
                ?: continue
            val tinted = tintBitmap(raw, tintColor)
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

    private fun partIconCandidates(
        part: BudsPart,
        model: GalaxyBudsModel?
    ): List<Pair<String, String>> {
        val stem = when (part) {
            BudsPart.LEFT -> "left"
            BudsPart.RIGHT -> "right"
            BudsPart.CASE -> "case"
        }
        // Exact generation first (Buds4 line -> buds4 set,
        // everything else -> buds3 set, the only sets Samsung
        // ships), then the other generation.
        val generations = if (
            model == GalaxyBudsModel.BUDS4 ||
            model == GalaxyBudsModel.BUDS4_PRO
        ) {
            listOf("buds4", "buds3")
        } else {
            listOf("buds3", "buds4")
        }
        val candidates = mutableListOf<Pair<String, String>>()
        for (generation in generations) {
            val exact = "ic_battery_${stem}_$generation"
            candidates += SYSTEMUI_PACKAGE to exact
            candidates += "com.samsung.accessory.jellymgr" to exact
            candidates += "com.samsung.accessory.budsunitemgr" to exact
        }
        // Generic SystemUI / Wearable variants, if a One UI
        // build names them without the generation suffix.
        for (name in listOf(
            "ic_battery_$stem",
            "ic_buds_$stem",
            "buds_$stem",
            "ic_earbud_$stem",
            "stat_sys_buds_$stem"
        )) {
            candidates += SYSTEMUI_PACKAGE to name
            candidates += SOURCE_PACKAGE to name
        }
        return candidates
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
            val tinted = tintBitmap(raw, tintColor)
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
            val tinted = tintBitmap(trimTransparent(raw), tintColor)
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

    // Round 359 (owner request): Samsung draws the standby
    // pill itself from chipIcon + a plain String
    // (chipExpandedText / shortCriticalText); there is no
    // inline-icon span in that bridge (ImageSpan is not a
    // ParcelableSpan, so it cannot cross to SystemUI), and
    // the collapsed RemoteViews segment row is not what the
    // standby pill renders. The one proven drawable slot in
    // the pill is therefore chipIcon itself, so while a part
    // charges the chip icon becomes a composite of the Buds
    // glyph and the real Samsung bolt side by side, and the
    // chip text drops the text glyph for the first charging
    // segment (see LiveUpdateNotifier.budsStandbyChipText).
    // The expanded card keeps the plain Buds icon
    // (nowbarIcon / small icon); only the standby chip icon
    // changes. No Samsung bolt found: null, and the caller
    // keeps the plain icon + text bolt. Nothing is redrawn:
    // both glyphs are Samsung bitmaps loaded at runtime
    // (the built-in earbud vector only stands in when no
    // SystemUI Buds glyph exists, as before).
    internal data class ChipRect(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float
    ) {
        val width: Float get() = right - left
        val height: Float get() = bottom - top
        fun toRectF(): RectF = RectF(left, top, right, bottom)
    }

    internal data class BudsChargingChipLayout(
        val canvasSize: Int,
        val budsRect: ChipRect,
        val boltRect: ChipRect
    )

    internal fun budsChargingChipLayout(
        boltWidth: Int,
        boltHeight: Int
    ): BudsChargingChipLayout {
        val canvas = RENDER_SIZE_PX
        // Buds glyph keeps most of the slot; the bolt sits
        // to its right at roughly digit height relative to
        // the pill text (the chip icon slot renders a little
        // taller than the text digits).
        val budsSize = canvas * 0.75f
        val budsRect = ChipRect(
            0f,
            (canvas - budsSize) / 2f,
            budsSize,
            (canvas + budsSize) / 2f
        )
        val maxBoltHeight = canvas * 0.54f
        val maxBoltWidth = canvas * 0.21f
        val scale = minOf(
            maxBoltHeight / boltHeight.coerceAtLeast(1),
            maxBoltWidth / boltWidth.coerceAtLeast(1)
        )
        val boltDrawWidth = boltWidth * scale
        val boltDrawHeight = boltHeight * scale
        val boltRect = ChipRect(
            canvas - boltDrawWidth - canvas * 0.01f,
            (canvas - boltDrawHeight) / 2f,
            canvas - canvas * 0.01f,
            (canvas + boltDrawHeight) / 2f
        )
        return BudsChargingChipLayout(canvas, budsRect, boltRect)
    }

    @Volatile
    private var budsChargingChipCache: Pair<Int, Bitmap>? = null

    fun budsChargingChipIconBitmap(
        context: Context,
        baseBitmap: Bitmap?,
        fallbackIconRes: Int
    ): Bitmap? {
        val bolt = chargingBoltBitmap(context, 0xFFFFFFFF.toInt())
            ?: return null
        val cacheKey = System.identityHashCode(baseBitmap) xor
            fallbackIconRes
        budsChargingChipCache?.let { (key, bitmap) ->
            if (key == cacheKey) return bitmap
        }
        val base = baseBitmap?.let(::trimTransparent)
            ?: renderResourceBitmap(context, fallbackIconRes)
            ?: return null
        val layout = budsChargingChipLayout(bolt.width, bolt.height)
        val out = Bitmap.createBitmap(
            layout.canvasSize, layout.canvasSize,
            Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or
            Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(base, null, layout.budsRect.toRectF(), paint)
        canvas.drawBitmap(bolt, null, layout.boltRect.toRectF(), paint)
        Log.i(
            TAG,
            "SamsungIcons: standby chip icon is Buds + " +
                "Samsung charging bolt composite"
        )
        budsChargingChipCache = cacheKey to out
        return out
    }

    private fun renderResourceBitmap(
        context: Context,
        resourceId: Int
    ): Bitmap? {
        return try {
            val drawable = context.getDrawable(resourceId)
                ?: return null
            val bitmap = Bitmap.createBitmap(
                RENDER_SIZE_PX, RENDER_SIZE_PX,
                Bitmap.Config.ARGB_8888
            )
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, RENDER_SIZE_PX, RENDER_SIZE_PX)
            drawable.draw(canvas)
            trimTransparent(bitmap)
        } catch (error: Exception) {
            null
        }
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
