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
 * are decoded once into the cache dir.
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

    init {
        val safeLevel = when (level) {
            "excellent", "good", "fair" -> level
            else -> "attention"
        }
        val file = decodeAsset(context, safeLevel)
        webView.setBackgroundColor(Color.TRANSPARENT)
        webView.isVerticalScrollBarEnabled = false
        webView.isHorizontalScrollBarEnabled = false
        webView.settings.apply {
            javaScriptEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = true
            loadWithOverviewMode = true
            useWideViewPort = true
        }
        val autoplay = if (paused) "" else "autoplay"
        val html = """
            <!doctype html><html><head>
            <meta name="viewport" content="width=device-width,initial-scale=1">
            <style>html,body{margin:0;padding:0;background:transparent;overflow:hidden}
            video{width:100vw;height:100vh;object-fit:contain;display:block}</style>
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

    private fun decodeAsset(context: Context, level: String): File {
        val dir = File(context.cacheDir, "energy-videos")
        if (!dir.exists()) dir.mkdirs()
        val out = File(dir, "energy-$level.webm")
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

    override fun dispose() {
        webView.stopLoading()
        webView.loadUrl("about:blank")
        webView.destroy()
    }
}
