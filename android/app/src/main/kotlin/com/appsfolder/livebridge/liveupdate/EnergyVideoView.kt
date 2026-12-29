package com.kakao.taxi.liveupdate

import android.content.Context
import android.graphics.Color
import android.util.Base64
import android.view.View
import android.webkit.WebView
import io.flutter.plugin.common.StandardMessageCodec
import io.flutter.plugin.platform.PlatformView
import io.flutter.plugin.platform.PlatformViewFactory
import java.io.File
import kotlin.concurrent.thread

/**
 * F35: plays the real Energy Score mascot video
 * (12s VP9 WebM with alpha, extracted from the source
 * video, mascot only, no stars) on a loop.
 *
 * Android native decoders (MediaPlayer / ExoPlayer,
 * hence Flutter's video_player) drop the VP9 alpha
 * channel and render opaque. Chromium WebView decodes
 * VP9 alpha, so a transparent WebView is the route
 * that keeps the video borderless over the card.
 * Videos ship as base64 text assets (GitHub connector
 * rejects binary, same route as the Buds images) and
 * are decoded into the cache dir under a versioned
 * name. F38: the old unversioned cache file survived
 * overlay installs, so the phone kept playing the
 * first (aliased) F35 videos after every update.
 * F42: good/fair re-exported softer; version bump
 * forces the new files past the v38 cache.
 * F59: all four mascots re-exported with smoother fur
 * and the existing light outline removed entirely
 * (edge colour decontaminated inward + alpha eroded,
 * no border added); alpha, orange Attention, no
 * stars, loops and 120 fps preserved.
 */
class EnergyVideoViewFactory(
    private val context: Context
) : PlatformViewFactory(StandardMessageCodec.INSTANCE) {
    override fun create(
        context: Context,
        viewId: Int,
        args: Any?
    ): PlatformView {
        val params = args as? Map<*, *>
        val level = params?.get("level") as? String ?: "attention"
        val paused = params?.get("paused") as? Boolean ?: false
        return EnergyVideoView(this.context, level, paused)
    }
}

private class EnergyVideoView(
    context: Context,
    level: String,
    paused: Boolean
) : PlatformView {
    private val webView = WebView(context)
    @Volatile private var disposed = false

    init {
        val safeLevel = when (level) {
            "excellent", "good", "fair" -> level
            else -> "attention"
        }
        webView.setBackgroundColor(Color.TRANSPARENT)
        webView.isVerticalScrollBarEnabled = false
        webView.isHorizontalScrollBarEnabled = false
        webView.settings.apply {
            javaScriptEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = true
            // F38: exact CSS-pixel viewport. Wide viewport
            // + overview mode made Chromium composite the
            // video through an extra scale, softening and
            // aliasing the fur edge.
            loadWithOverviewMode = false
            useWideViewPort = false
            textZoom = 100
        }
        webView.setInitialScale(100)
        // F54: base64 asset decode + file write used to
        // run synchronously on the platform-view (main)
        // thread at first creation. Decode in the
        // background; the transparent WebView simply
        // stays empty until the real file is ready.
        thread(name = "energy-video-decode") {
            val file = runCatching {
                decodeAsset(context, safeLevel)
            }.getOrNull() ?: return@thread
            webView.post {
                if (disposed) return@post
                val autoplay = if (paused) "" else "autoplay"
                val html = """
                    <!doctype html><html><head>
                    <meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no">
                    <style>html,body{margin:0;padding:0;width:100%;height:100%;background:transparent;overflow:hidden}
                    video{width:100%;height:100%;object-fit:contain;display:block;image-rendering:auto}</style>
                    </head><body>
                    <video src="${file.name}" $autoplay muted loop playsinline></video>
                    </body></html>
                """.trimIndent()
                webView.loadDataWithBaseURL(
                    "file://${file.parent}/",
                    html,
                    "text/html",
                    "utf-8",
                    null
                )
            }
        }
    }

    private fun decodeAsset(context: Context, level: String): File {
        val dir = File(context.cacheDir, "energy-videos")
        if (!dir.exists()) dir.mkdirs()
        // Bump VIDEO_VERSION whenever assets change.
        val out = File(
            dir, "energy-$level-v$VIDEO_VERSION.webm"
        )
        if (!out.exists() || out.length() == 0L) {
            val encoded = context.assets.open(
                "flutter_assets/assets/energy/energy-$level.webm.b64"
            ).bufferedReader().use { it.readText() }
            val bytes = Base64.decode(
                encoded.replace(Regex("\\s"), ""),
                Base64.DEFAULT
            )
            out.writeBytes(bytes)
        }
        return out
    }

    override fun getView(): View = webView

    companion object {
        private const val VIDEO_VERSION = 59
    }

    override fun dispose() {
        disposed = true
        webView.stopLoading()
        webView.loadUrl("about:blank")
        webView.destroy()
    }
}
