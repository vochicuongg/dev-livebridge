package com.kakao.taxi.liveupdate

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.util.Log
import android.util.Xml
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayOutputStream
import java.io.StringReader
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Feature F24: news + music cards for Now Brief.
 *
 * Layout evidence: FEATURE-REA.md sec. T (Smart
 * Suggestions 7.3.31.4 suggestion_ui_view_news_* /
 * _music_single). Sources are replaced, never Samsung
 * News or a partner account: news is public RSS read
 * directly (title/opening line/image/time/link/source
 * only, no full-text scrape, no API key, no AI), music
 * is the real now-playing MediaSession read through the
 * notification listener LiveBridge already runs.
 * Feed URLs were verified live with curl on 29/12/2026
 * (HTTP 200 + RSS body): VnExpress, Tuổi Trẻ, Thanh
 * Niên, CNBC Tech and CNBC Investing.
 */
internal object NowBriefNews {
    private const val TAG = "LiveUpdateListener"
    private const val PREFS = "livebridge_now_brief_news"
    private const val KEY_ITEMS = "items_json"
    private const val KEY_FETCHED_AT = "fetched_at"
    const val STALE_MS = 30L * 60L * 1000L
    private const val MAX_ITEMS = 10
    private const val MAX_PER_SOURCE = 3
    private const val MAX_PER_FEED = 12

    private data class Feed(
        val source: String,
        val url: String,
        val boostMs: Long
    )

    // Vietnamese general + tech, then US tech/markets
    // (Cường's Feed interests: S&P/Nasdaq/Nvidia/AMD...).
    // Tech/market feeds get a small recency boost so a
    // US story is not buried under fresher local items;
    // watchlist titles get a bigger one. The rule is
    // ours and transparent, not Samsung's ranker
    // (weights unknown, FEATURE-REA sec. M).
    private val feeds = listOf(
        Feed(
            "VnExpress",
            "https://vnexpress.net/rss/tin-moi-nhat.rss",
            0L
        ),
        Feed(
            "VnExpress Số hóa",
            "https://vnexpress.net/rss/so-hoa.rss",
            2L * 60L * 60L * 1000L
        ),
        Feed(
            "Tuổi Trẻ",
            "https://tuoitre.vn/rss/tin-moi-nhat.rss",
            0L
        ),
        Feed(
            "Thanh Niên",
            "https://thanhnien.vn/rss/home.rss",
            0L
        ),
        Feed(
            "CNBC Tech",
            "https://www.cnbc.com/id/19854910/device/rss/rss.html",
            2L * 60L * 60L * 1000L
        ),
        Feed(
            "CNBC Investing",
            "https://www.cnbc.com/id/15839069/device/rss/rss.html",
            2L * 60L * 60L * 1000L
        )
    )

    private val watchlist = listOf(
        "nvidia", "amd", "micron", "broadcom", "tesla",
        "s&p", "nasdaq", "dow jones", "meta platforms",
        "ai chip", "semiconductor"
    )
    private const val WATCHLIST_BOOST_MS =
        6L * 60L * 60L * 1000L

    private data class Item(
        val title: String,
        val summary: String,
        val link: String,
        val imageUrl: String?,
        val source: String,
        val publishedAt: Long,
        val score: Long
    )

    fun statusMap(context: Context): Map<String, Any?> {
        val prefs = prefs(context)
        val raw = prefs.getString(KEY_ITEMS, null)
        val items = mutableListOf<Map<String, Any?>>()
        if (!raw.isNullOrBlank()) {
            runCatching {
                val array = JSONArray(raw)
                for (i in 0 until array.length()) {
                    val o = array.optJSONObject(i) ?: continue
                    items.add(
                        mapOf(
                            "title" to o.optString("title"),
                            "summary" to o.optString("summary"),
                            "link" to o.optString("link"),
                            "imageUrl" to o.optString("imageUrl")
                                .ifBlank { null },
                            "source" to o.optString("source"),
                            "publishedAt" to
                                o.optLong("publishedAt")
                        )
                    )
                }
            }
        }
        return mapOf(
            "items" to items,
            "fetchedAt" to prefs.getLong(KEY_FETCHED_AT, 0L)
        )
    }

    fun isStale(context: Context): Boolean =
        System.currentTimeMillis() -
            prefs(context).getLong(KEY_FETCHED_AT, 0L) >=
            STALE_MS

    // F16 pattern: one fetch at a time, waiters share it;
    // feeds themselves download in parallel so one slow
    // source never blocks the others or the page.
    private val fetchLock = Any()
    private var fetching = false
    private val fetchWaiters = mutableListOf<(Boolean) -> Unit>()

    fun fetch(context: Context, done: (Boolean) -> Unit) {
        val appContext = context.applicationContext
        synchronized(fetchLock) {
            if (fetching) {
                fetchWaiters.add(done)
                return
            }
            fetching = true
        }
        Thread {
            val ok = runCatching { fetchAll(appContext) }
                .getOrDefault(false)
            val waiters: List<(Boolean) -> Unit>
            synchronized(fetchLock) {
                fetching = false
                waiters = fetchWaiters.toList()
                fetchWaiters.clear()
            }
            done(ok)
            waiters.forEach { it(ok) }
        }.start()
    }

    private fun fetchAll(context: Context): Boolean {
        val collected = mutableListOf<Item>()
        val latch = CountDownLatch(feeds.size)
        feeds.forEach { feed ->
            Thread {
                val items = runCatching { fetchFeed(feed) }
                    .getOrDefault(emptyList())
                synchronized(collected) { collected.addAll(items) }
                latch.countDown()
            }.start()
        }
        latch.await(20L, TimeUnit.SECONDS)
        if (collected.isEmpty()) {
            // Network failure keeps the cached stories;
            // the card never blanks over a failed refresh.
            Log.w(TAG, "NowBrief news fetch empty, cache kept")
            return false
        }
        val ranked = rank(collected)
        if (ranked.isEmpty()) return false
        val array = JSONArray()
        ranked.forEach { item ->
            array.put(
                JSONObject()
                    .put("title", item.title)
                    .put("summary", item.summary)
                    .put("link", item.link)
                    .put("imageUrl", item.imageUrl ?: "")
                    .put("source", item.source)
                    .put("publishedAt", item.publishedAt)
            )
        }
        prefs(context).edit()
            .putString(KEY_ITEMS, array.toString())
            .putLong(KEY_FETCHED_AT, System.currentTimeMillis())
            .apply()
        return true
    }

    /** Dedupe by link then normalised title, newest
     * first with the transparent boosts above, at most
     * [MAX_PER_SOURCE] per source. The hero slot needs
     * an image: the first imaged item moves to front. */
    private fun rank(items: List<Item>): List<Item> {
        val seenLinks = mutableSetOf<String>()
        val seenTitles = mutableSetOf<String>()
        val perSource = mutableMapOf<String, Int>()
        val out = mutableListOf<Item>()
        items.sortedByDescending { it.score }.forEach { item ->
            if (out.size >= MAX_ITEMS) return@forEach
            val linkKey = item.link.trim().lowercase(Locale.US)
                .substringBefore('?').trimEnd('/')
            val titleKey = item.title.lowercase(Locale.US)
                .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
            if (linkKey in seenLinks || titleKey in seenTitles) {
                return@forEach
            }
            val count = perSource[item.source] ?: 0
            if (count >= MAX_PER_SOURCE) return@forEach
            seenLinks.add(linkKey)
            seenTitles.add(titleKey)
            perSource[item.source] = count + 1
            out.add(item)
        }
        val heroIndex = out.indexOfFirst {
            !it.imageUrl.isNullOrBlank()
        }
        if (heroIndex > 0) {
            out.add(0, out.removeAt(heroIndex))
        }
        return out
    }

    private fun fetchFeed(feed: Feed): List<Item> {
        val connection =
            URL(feed.url).openConnection() as HttpURLConnection
        connection.connectTimeout = 8_000
        connection.readTimeout = 8_000
        connection.setRequestProperty(
            "User-Agent",
            "Mozilla/5.0 (Linux; Android) LiveBridge NowBrief"
        )
        connection.setRequestProperty(
            "Accept",
            "application/rss+xml, application/xml, text/xml"
        )
        try {
            if (connection.responseCode !=
                HttpURLConnection.HTTP_OK
            ) {
                return emptyList()
            }
            val body = connection.inputStream
                .bufferedReader(Charsets.UTF_8)
                .use { it.readText() }
            return parseFeed(feed, body)
        } finally {
            connection.disconnect()
        }
    }

    private fun parseFeed(feed: Feed, body: String): List<Item> {
        val parser = Xml.newPullParser()
        parser.setFeature(
            XmlPullParser.FEATURE_PROCESS_NAMESPACES, false
        )
        parser.setInput(StringReader(body))
        val out = mutableListOf<Item>()
        var inItem = false
        var title = ""
        var link = ""
        var description = ""
        var pubDate = ""
        var imageUrl: String? = null
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT &&
            out.size < MAX_PER_FEED
        ) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "item" -> {
                        inItem = true
                        title = ""
                        link = ""
                        description = ""
                        pubDate = ""
                        imageUrl = null
                    }
                    "title" -> if (inItem) {
                        title = readElementText(parser).trim()
                    }
                    "link" -> if (inItem) {
                        link = readElementText(parser).trim()
                    }
                    "description" -> if (inItem) {
                        description = readElementText(parser)
                    }
                    "pubDate", "dc:date" -> if (inItem) {
                        pubDate = readElementText(parser).trim()
                    }
                    "enclosure", "media:content",
                    "media:thumbnail" -> if (inItem &&
                        imageUrl.isNullOrBlank()
                    ) {
                        imageUrl = parser.getAttributeValue(
                            null, "url"
                        )?.trim()?.ifBlank { null }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "item" && inItem) {
                        inItem = false
                        if (title.isNotBlank() &&
                            link.startsWith("http")
                        ) {
                            val publishedAt =
                                parseDate(pubDate)
                            val lower =
                                title.lowercase(Locale.US)
                            val boost = feed.boostMs +
                                if (watchlist.any {
                                        lower.contains(it)
                                    }
                                ) {
                                    WATCHLIST_BOOST_MS
                                } else {
                                    0L
                                }
                            out.add(
                                Item(
                                    title = cleanText(title),
                                    summary = cleanText(
                                        description
                                    ).take(220),
                                    link = link,
                                    imageUrl = imageUrl
                                        ?: imageFromHtml(
                                            description
                                        ),
                                    source = feed.source,
                                    publishedAt = publishedAt,
                                    score = publishedAt + boost
                                )
                            )
                        }
                    }
                }
            }
            event = parser.next()
        }
        return out
    }

    /** Text of the current element, tolerating nested
     * markup (some feeds inline HTML in description
     * without CDATA, where nextText would throw). */
    private fun readElementText(parser: XmlPullParser): String {
        val out = StringBuilder()
        var depth = 1
        var event = parser.next()
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_TAG -> {
                    depth--
                    if (depth == 0) return out.toString()
                }
                XmlPullParser.TEXT -> out.append(parser.text)
            }
            event = parser.next()
        }
        return out.toString()
    }

    private fun imageFromHtml(html: String): String? {
        val match = Regex(
            """<img[^>]+src=["']([^"']+)["']""",
            RegexOption.IGNORE_CASE
        ).find(html) ?: return null
        return match.groupValues[1].trim()
            .replace("&amp;", "&")
            .ifBlank { null }
    }

    /** Opening line only: strip markup/entities from the
     * RSS description, never fetch the article body. */
    private fun cleanText(raw: String): String = raw
        .replace(Regex("<[^>]+>"), " ")
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace(Regex("\\s+"), " ")
        .trim()

    // Verified live formats (29/12/2026): VnExpress/CNBC
    // RFC 822 with zone, Thanh Niên 2-digit year, Tuổi
    // Trẻ "MM/dd/yyyy hh:mm:ss a" with no zone (read in
    // the device time zone). Unparseable dates sort as
    // old (0) instead of inventing a time.
    private fun parseDate(rawInput: String): Long {
        // Tuổi Trẻ separates AM/PM with a narrow no-break
        // space; normalise all unicode spaces first.
        val raw = rawInput.replace(
            Regex("[\\u00A0\\u202F\\u2009]"), " "
        ).trim()
        if (raw.isBlank()) return 0L
        val patterns = listOf(
            "EEE, dd MMM yyyy HH:mm:ss Z",
            "EEE, dd MMM yy HH:mm:ss Z",
            "EEE, dd MMM yyyy HH:mm:ss zzz",
            "MM/dd/yyyy hh:mm:ss a",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd HH:mm:ss"
        )
        for (pattern in patterns) {
            val parsed = runCatching {
                SimpleDateFormat(pattern, Locale.US).apply {
                    isLenient = false
                }.parse(raw)?.time
            }.getOrNull()
            if (parsed != null && parsed > 0L) return parsed
        }
        return 0L
    }

    fun openLink(context: Context, url: String): Boolean {
        if (!url.startsWith("https://") &&
            !url.startsWith("http://")
        ) {
            return false
        }
        return runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            true
        }.getOrDefault(false)
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/**
 * Real now-playing session for the music card. Same
 * route LiveUpdateNotifier already proves on device:
 * MediaSessionManager.getActiveSessions with the
 * LiveUpdateNotificationListenerService component
 * (needs notification access, which LiveBridge's Now
 * Bar already requires; no new permission, no settings
 * row). Nothing playing/paused with a title = null =
 * the card hides, honestly.
 */
internal object NowBriefMusic {
    fun statusMap(context: Context): Map<String, Any?>? {
        val controller = activeController(context) ?: return null
        val state = controller.playbackState?.state
        val metadata = controller.metadata
        val description = metadata?.description
        val title = metadata
            ?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?.trim()?.ifBlank { null }
            ?: description?.title?.toString()
                ?.trim()?.ifBlank { null }
            ?: return null
        val artist = metadata
            ?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?.trim()?.ifBlank { null }
            ?: metadata
                ?.getString(
                    MediaMetadata.METADATA_KEY_ALBUM_ARTIST
                )
                ?.trim()?.ifBlank { null }
            ?: description?.subtitle?.toString()
                ?.trim()?.ifBlank { null }
        val art = metadata
            ?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: description?.iconBitmap
        val packageName = controller.packageName
        return mapOf(
            "title" to title,
            "artist" to artist,
            "appName" to appLabel(context, packageName),
            "packageName" to packageName,
            "isPlaying" to
                (state == PlaybackState.STATE_PLAYING),
            "artPng" to art?.let { scaledPng(it) }
        )
    }

    /** Playing session first, then a paused/buffering
     * one with metadata; stopped/none never shows. */
    private fun activeController(
        context: Context
    ): MediaController? {
        val manager = context.getSystemService(
            Context.MEDIA_SESSION_SERVICE
        ) as? MediaSessionManager ?: return null
        val controllers = runCatching {
            manager.getActiveSessions(
                ComponentName(
                    context,
                    LiveUpdateNotificationListenerService::class.java
                )
            )
        }.getOrDefault(emptyList())
        fun usable(controller: MediaController): Boolean {
            val state = controller.playbackState?.state
            return state != null &&
                state != PlaybackState.STATE_NONE &&
                state != PlaybackState.STATE_STOPPED &&
                controller.packageName != context.packageName
        }
        return controllers.firstOrNull {
            usable(it) &&
                it.playbackState?.state ==
                PlaybackState.STATE_PLAYING
        } ?: controllers.firstOrNull { usable(it) }
    }

    private fun appLabel(
        context: Context,
        packageName: String
    ): String = runCatching {
        val info = context.packageManager
            .getApplicationInfo(packageName, 0)
        context.packageManager.getApplicationLabel(info)
            .toString().ifBlank { packageName }
    }.getOrDefault(packageName)

    private fun scaledPng(bitmap: Bitmap): ByteArray? =
        runCatching {
            val maxSide = 240
            val scale = maxSide.toFloat() /
                maxOf(bitmap.width, bitmap.height)
                    .coerceAtLeast(1)
            val scaled = if (scale < 1f) {
                Bitmap.createScaledBitmap(
                    bitmap,
                    (bitmap.width * scale).toInt()
                        .coerceAtLeast(1),
                    (bitmap.height * scale).toInt()
                        .coerceAtLeast(1),
                    true
                )
            } else {
                bitmap
            }
            ByteArrayOutputStream().use { out ->
                scaled.compress(
                    Bitmap.CompressFormat.PNG, 100, out
                )
                out.toByteArray()
            }
        }.getOrNull()

    fun openApp(context: Context, packageName: String): Boolean {
        if (packageName.isBlank()) return false
        val intent = context.packageManager
            .getLaunchIntentForPackage(packageName)
            ?: return false
        return runCatching {
            context.startActivity(
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            true
        }.getOrDefault(false)
    }
}
