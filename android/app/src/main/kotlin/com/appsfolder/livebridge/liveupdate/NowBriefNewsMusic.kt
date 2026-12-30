package com.kakao.taxi.liveupdate

import android.content.ComponentName
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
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
 * Feed URLs were verified live on 29/12/2026:
 * Vietnamese VnExpress/Tuổi Trẻ/Thanh Niên, English
 * CNBC Tech/Investing, Russian Lenta/RBC/Interfax.
 * F38: feeds and cache are split by app language, so
 * changing language never shows the previous language.
 * F40: the cache is re-validated by source/host (and,
 * for Vietnamese, by clearly-English wording) on every
 * read; a mismatched cache is purged and refetched, so
 * English stories can never render in a Vietnamese app
 * from cache, fallback or offline state. The Dart page
 * applies the same check before rendering/summary.
 * F42: personalisation is on-device and explicit —
 * user-chosen topics select section feeds and boost
 * matching stories; opening/dismissing a story nudges
 * topic weights (decaying, capped). No interest is
 * baked in for any person; native weights/signals are
 * server/Moneta-side and unknown (FEATURE-REA sec. AA).
 */
internal object NowBriefNews {
    private const val TAG = "LiveUpdateListener"
    private const val PREFS = "livebridge_now_brief_news"
    // F38: cache keys carry the language; the old mixed
    // items_json cache is deliberately never read again.
    private fun keyItems(language: String) =
        "items_json_$language"
    private fun keyFetchedAt(language: String) =
        "fetched_at_$language"

    fun normalizeLanguage(raw: String?): String =
        when (raw?.lowercase(Locale.US)?.take(2)) {
            "vi" -> "vi"
            "ru" -> "ru"
            else -> "en"
        }
    const val STALE_MS = 30L * 60L * 1000L
    private const val MAX_ITEMS = 10
    private const val MAX_PER_SOURCE = 3
    private const val MAX_PER_FEED = 8

    // F42 topics. Ids are stable storage keys; labels
    // live in Dart strings. ai/security have no section
    // feed of their own in vi/en/ru sources below: they
    // are classified from technology/general items by
    // the keyword sets further down.
    val TOPICS = listOf(
        "technology", "ai", "security", "markets",
        "business", "sports", "entertainment", "world"
    )

    private data class Feed(
        val source: String,
        val url: String,
        val topic: String? = null
    )

    // Section RSS URLs verified live 29/12/2026
    // (HTTP 200, real items) for every vi/en feed and
    // the Lenta section feeds; RBC/Interfax stay
    // general. topic=null is the general feed.
    private val feedsVi = listOf(
        Feed("VnExpress",
            "https://vnexpress.net/rss/tin-moi-nhat.rss"),
        Feed("Tuổi Trẻ",
            "https://tuoitre.vn/rss/tin-moi-nhat.rss"),
        Feed("Thanh Niên",
            "https://thanhnien.vn/rss/home.rss"),
        Feed("VnExpress Số hóa",
            "https://vnexpress.net/rss/so-hoa.rss",
            "technology"),
        Feed("Tuổi Trẻ Công nghệ",
            "https://tuoitre.vn/rss/cong-nghe.rss",
            "technology"),
        Feed("Thanh Niên Công nghệ",
            "https://thanhnien.vn/rss/cong-nghe.rss",
            "technology"),
        Feed("VnExpress Kinh doanh",
            "https://vnexpress.net/rss/kinh-doanh.rss",
            "markets"),
        Feed("Tuổi Trẻ Kinh doanh",
            "https://tuoitre.vn/rss/kinh-doanh.rss",
            "business"),
        Feed("Thanh Niên Kinh tế",
            "https://thanhnien.vn/rss/kinh-te.rss",
            "business"),
        Feed("VnExpress Thể thao",
            "https://vnexpress.net/rss/the-thao.rss",
            "sports"),
        Feed("Tuổi Trẻ Thể thao",
            "https://tuoitre.vn/rss/the-thao.rss",
            "sports"),
        Feed("Thanh Niên Thể thao",
            "https://thanhnien.vn/rss/the-thao.rss",
            "sports"),
        Feed("VnExpress Giải trí",
            "https://vnexpress.net/rss/giai-tri.rss",
            "entertainment"),
        Feed("Tuổi Trẻ Giải trí",
            "https://tuoitre.vn/rss/giai-tri.rss",
            "entertainment"),
        Feed("Thanh Niên Giải trí",
            "https://thanhnien.vn/rss/giai-tri.rss",
            "entertainment"),
        Feed("VnExpress Thế giới",
            "https://vnexpress.net/rss/the-gioi.rss",
            "world"),
        Feed("Tuổi Trẻ Thế giới",
            "https://tuoitre.vn/rss/the-gioi.rss",
            "world"),
        Feed("Thanh Niên Thế giới",
            "https://thanhnien.vn/rss/the-gioi.rss",
            "world")
    )
    private val feedsEn = listOf(
        Feed("CNBC Top News",
            "https://www.cnbc.com/id/100003114/device/rss/rss.html"),
        Feed("CNBC Tech",
            "https://www.cnbc.com/id/19854910/device/rss/rss.html",
            "technology"),
        Feed("CNBC Investing",
            "https://www.cnbc.com/id/15839069/device/rss/rss.html",
            "markets"),
        Feed("CNBC Business",
            "https://www.cnbc.com/id/10001147/device/rss/rss.html",
            "business"),
        Feed("CNBC World",
            "https://www.cnbc.com/id/100727362/device/rss/rss.html",
            "world")
    )
    private val feedsRu = listOf(
        Feed("Lenta.ru", "https://lenta.ru/rss/news"),
        Feed("РБК",
            "https://rssexport.rbc.ru/rbcnews/news/30/full.rss"),
        Feed("Интерфакс", "https://www.interfax.ru/rss.asp"),
        Feed("Lenta.ru Наука",
            "https://lenta.ru/rss/articles/science",
            "technology"),
        Feed("Lenta.ru Экономика",
            "https://lenta.ru/rss/articles/economics",
            "markets"),
        Feed("Lenta.ru Спорт",
            "https://lenta.ru/rss/articles/sport",
            "sports"),
        Feed("Lenta.ru Мир",
            "https://lenta.ru/rss/articles/world",
            "world"),
        Feed("Lenta.ru Культура",
            "https://lenta.ru/rss/articles/culture",
            "entertainment")
    )

    private fun feedsFor(language: String): List<Feed> =
        when (language) {
            "vi" -> feedsVi
            "ru" -> feedsRu
            else -> feedsEn
        }

    // F40: allowlists mirror the Dart page check.
    private fun sourcesFor(language: String): Set<String> =
        feedsFor(language).map { it.source }.toSet()

    private fun hostsFor(language: String): Set<String> =
        when (language) {
            "vi" -> setOf(
                "vnexpress.net", "tuoitre.vn",
                "thanhnien.vn"
            )
            "ru" -> setOf(
                "lenta.ru", "rbc.ru", "interfax.ru"
            )
            else -> setOf("cnbc.com")
        }

    // ---- F42 personalisation state (on-device) ----
    private const val KEY_SELECTED_TOPICS = "selected_topics"
    private const val KEY_TOPIC_WEIGHTS = "topic_weights"
    private const val KEY_DISMISSED = "dismissed_links"
    private const val SELECTED_BOOST_MS =
        12L * 60L * 60L * 1000L
    private const val LEARNED_STEP_MS =
        2L * 60L * 60L * 1000L

    fun selectedTopics(context: Context): List<String> =
        prefs(context)
            .getStringSet(KEY_SELECTED_TOPICS, emptySet())
            .orEmpty().filter { it in TOPICS }
            .sortedBy { TOPICS.indexOf(it) }

    /** Saving topics invalidates freshness so the next
     * refresh really refetches the chosen sections. */
    fun setSelectedTopics(
        context: Context,
        topics: List<String>
    ) {
        val clean = topics.filter { it in TOPICS }.toSet()
        val edit = prefs(context).edit()
            .putStringSet(KEY_SELECTED_TOPICS, clean)
        for (lang in listOf("vi", "en", "ru")) {
            edit.remove(keyFetchedAt(lang))
        }
        edit.apply()
        Log.i(TAG, "NowBrief news topics=$clean")
    }

    private fun dismissedLinks(
        context: Context
    ): Set<String> = prefs(context)
        .getStringSet(KEY_DISMISSED, emptySet()).orEmpty()

    /** Learned topic weights in [-3, 5], decaying with
     * a 14-day half-life so old taps fade. Stored as
     * JSON {topic: [weight, updatedAtMs]}. */
    internal fun topicWeights(
        context: Context,
        now: Long = System.currentTimeMillis()
    ): Map<String, Double> {
        val raw = prefs(context)
            .getString(KEY_TOPIC_WEIGHTS, null)
            ?: return emptyMap()
        val out = mutableMapOf<String, Double>()
        runCatching {
            val obj = JSONObject(raw)
            for (topic in TOPICS) {
                val arr = obj.optJSONArray(topic)
                    ?: continue
                val weight = arr.optDouble(0, 0.0)
                val at = arr.optLong(1, now)
                val ageDays =
                    (now - at).coerceAtLeast(0L) /
                        86_400_000.0
                val decayed = weight *
                    Math.pow(0.5, ageDays / 14.0)
                if (kotlin.math.abs(decayed) > 0.01) {
                    out[topic] = decayed
                }
            }
        }
        return out
    }

    /** open: +0.35 per story topic; dismiss: -0.6 and
     * the story itself never shows again. */
    fun recordSignal(
        context: Context,
        link: String,
        topics: List<String>,
        action: String
    ) {
        val now = System.currentTimeMillis()
        val weights = topicWeights(context, now)
            .toMutableMap()
        val delta = if (action == "dismiss") -0.6 else 0.35
        for (topic in topics.filter { it in TOPICS }) {
            weights[topic] = ((weights[topic] ?: 0.0) +
                delta).coerceIn(-3.0, 5.0)
        }
        val obj = JSONObject()
        weights.forEach { (topic, weight) ->
            obj.put(topic, JSONArray()
                .put(weight).put(now))
        }
        val edit = prefs(context).edit()
            .putString(KEY_TOPIC_WEIGHTS, obj.toString())
        if (action == "dismiss" && link.isNotBlank()) {
            val dismissed =
                (dismissedLinks(context) + link)
                    .toList().takeLast(200).toSet()
            edit.putStringSet(KEY_DISMISSED, dismissed)
        }
        edit.apply()
        Log.i(
            TAG,
            "NowBrief news signal=$action topics=$topics"
        )
    }

    // Generic topic vocabulary (vi/en/ru), not any
    // person's watchlist: classification only.
    private val topicKeywords: Map<String, List<String>> =
        mapOf(
            "ai" to listOf(
                "trí tuệ nhân tạo", "artificial intelligence",
                "chatgpt", "openai", "gemini", "claude",
                "mô hình ngôn ngữ", "llm", "ai tạo sinh",
                "generative ai", "нейросет",
                "искусственный интеллект"
            ),
            "security" to listOf(
                "an ninh mạng", "bảo mật", "mã độc",
                "ransomware", "phishing", "lừa đảo trực tuyến",
                "lỗ hổng", "hacker", "cybersecurity",
                "malware", "data breach", "кибер",
                "мошенник"
            ),
            "technology" to listOf(
                "công nghệ", "điện thoại", "iphone",
                "samsung", "galaxy", "chip", "bán dẫn",
                "phần mềm", "ứng dụng", "android", "ios",
                "semiconductor", "smartphone", "software",
                "технолог", "смартфон"
            ),
            "markets" to listOf(
                "chứng khoán", "cổ phiếu", "vn-index",
                "s&p", "nasdaq", "dow jones", "nvidia",
                "amd", "micron", "broadcom", "tesla",
                "stock", "shares", "акци", "бирж"
            ),
            "business" to listOf(
                "kinh doanh", "doanh nghiệp", "thương mại",
                "xuất khẩu", "lãi suất", "ngân hàng",
                "business", "economy", "trade", "банк",
                "экономик"
            ),
            "sports" to listOf(
                "bóng đá", "thể thao", "v-league",
                "ngoại hạng", "football", "soccer",
                "спорт", "футбол"
            ),
            "entertainment" to listOf(
                "giải trí", "phim", "âm nhạc", "ca sĩ",
                "movie", "music", "celebrity", "кино",
                "музык"
            ),
            "world" to listOf(
                "thế giới", "quốc tế", "ukraine",
                "trung đông", "world", "global", "мир",
                "международ"
            )
        )

    /** Feed section + RSS <category> + keywords. */
    internal fun classify(
        feedTopic: String?,
        categories: List<String>,
        title: String,
        summary: String
    ): List<String> {
        val found = linkedSetOf<String>()
        if (feedTopic != null) found.add(feedTopic)
        val haystack = (title + " " + summary + " " +
            categories.joinToString(" "))
            .lowercase(Locale.ROOT)
        for ((topic, words) in topicKeywords) {
            if (words.any { haystack.contains(it) }) {
                found.add(topic)
            }
        }
        // Standalone "AI" token (keyword list cannot
        // carry it without matching inside words).
        if (Regex("(^|[^a-z])ai([^a-z]|$)")
                .containsMatchIn(haystack)
        ) {
            found.add("ai")
        }
        return found.sortedBy { TOPICS.indexOf(it) }
    }

    private val vietnameseMarks = Regex(
        "[àáâãèéêìíòóôõùúýăđơưạảấầẩẫậắằẳẵặẹẻẽếềểễệỉị" +
            "ọỏốồổỗộớờởỡợụủứừửữựỳỵỷỹ\u0300-\u036f]",
        RegexOption.IGNORE_CASE
    )

    // Unambiguous English function words; tokens that
    // are also Vietnamese words (in, to, on...) absent.
    private val englishStopwords = setOf(
        "the", "and", "of", "for", "with", "from",
        "will", "says", "said", "after", "before",
        "over", "under", "into", "about", "against",
        "between", "through", "during", "without",
        "within", "across", "behind", "beyond",
        "except", "but", "not", "are", "was", "were",
        "has", "have", "had", "its", "this", "that",
        "these", "those", "than", "then", "when",
        "while", "who", "what", "where", "why", "how",
        "all", "any", "more", "most", "other", "some",
        "such", "only", "own", "same", "too", "very",
        "can", "could", "would", "should", "now",
        "new", "first", "last", "year", "years", "day",
        "days", "week", "market", "stock", "stocks",
        "shares", "company", "world", "global"
    )

    internal fun looksEnglish(text: String): Boolean {
        if (vietnameseMarks.containsMatchIn(text)) {
            return false
        }
        var hits = 0
        for (token in text.lowercase(Locale.US)
            .split(Regex("[^a-z]+"))) {
            if (token in englishStopwords) {
                hits++
                if (hits >= 2) return true
            }
        }
        return false
    }

    internal fun itemAllowed(
        language: String,
        source: String,
        link: String,
        title: String,
        summary: String
    ): Boolean {
        if (source.trim() !in sourcesFor(language)) {
            return false
        }
        // java.net.URI, not android.net.Uri, so the
        // guard stays unit-testable on the JVM.
        val host = runCatching {
            java.net.URI(link.trim()).host
                ?.lowercase(Locale.US)
        }.getOrNull() ?: return false
        if (hostsFor(language).none {
                host == it || host.endsWith(".$it")
            }
        ) {
            return false
        }
        if (language == "vi" &&
            looksEnglish("$title $summary")
        ) {
            return false
        }
        return true
    }

    private data class Item(
        val title: String,
        val summary: String,
        val link: String,
        val imageUrl: String?,
        val source: String,
        val publishedAt: Long,
        val topics: List<String>
    )

    // F77: statusMap is called on entry, resume, widget
    // and topics paths; re-parsing the JSON cache each
    // time is wasted work on the caller's thread.
    // Memoised by the raw cache string + dismissed set.
    private var statusMemoKey: String? = null
    private var statusMemoValue: Map<String, Any?>? = null

    fun statusMap(
        context: Context,
        languageRaw: String?
    ): Map<String, Any?> {
        val language = normalizeLanguage(languageRaw)
        val prefs = prefs(context)
        val raw = prefs.getString(keyItems(language), null)
        val memoKey = language + "|" +
            (raw?.hashCode() ?: 0) + "|" +
            prefs.getLong(keyFetchedAt(language), 0L) + "|" +
            dismissedLinks(context).hashCode() + "|" +
            selectedTopics(context).joinToString(",")
        synchronized(this) {
            if (memoKey == statusMemoKey) {
                statusMemoValue?.let { return it }
            }
        }
        val result = statusMapUncached(context, language, raw)
        synchronized(this) {
            statusMemoKey = memoKey
            statusMemoValue = result
        }
        return result
    }

    private fun statusMapUncached(
        context: Context,
        language: String,
        raw: String?
    ): Map<String, Any?> {
        val prefs = prefs(context)
        val items = mutableListOf<Map<String, Any?>>()
        var poisoned = false
        if (!raw.isNullOrBlank()) {
            runCatching {
                val array = JSONArray(raw)
                for (i in 0 until array.length()) {
                    val o = array.optJSONObject(i) ?: continue
                    // F88: caches written before entity
                    // decoding can still carry literal
                    // "&ecirc;" headlines; decode on read
                    // so widget/card never render them.
                    val cachedTitle = NowBriefHtmlEntities
                        .decode(o.optString("title"))
                    val cachedSummary = NowBriefHtmlEntities
                        .decode(o.optString("summary"))
                    val cachedLink = NowBriefHtmlEntities
                        .decode(o.optString("link"))
                    val cachedSource = NowBriefHtmlEntities
                        .decode(o.optString("source"))
                    // F40: never trust the cache key alone.
                    if (!itemAllowed(
                            language,
                            cachedSource,
                            cachedLink,
                            cachedTitle,
                            cachedSummary
                        )
                    ) {
                        poisoned = true
                        continue
                    }
                    if (cachedLink in
                        dismissedLinks(context)
                    ) {
                        continue
                    }
                    val topics = mutableListOf<String>()
                    val rawTopics =
                        o.optJSONArray("topics")
                    if (rawTopics != null) {
                        for (j in 0 until rawTopics.length()) {
                            rawTopics.optString(j)
                                .takeIf { it in TOPICS }
                                ?.let { topics.add(it) }
                        }
                    }
                    items.add(
                        mapOf(
                            "title" to cachedTitle,
                            "summary" to cachedSummary,
                            "link" to cachedLink,
                            "imageUrl" to NowBriefHtmlEntities
                                .decode(o.optString("imageUrl"))
                                .ifBlank { null },
                            "source" to cachedSource,
                            "publishedAt" to
                                o.optLong("publishedAt"),
                            "topics" to topics
                        )
                    )
                }
            }.onFailure { poisoned = true }
        }
        if (poisoned) {
            // F40: drop the whole mismatched cache and
            // its freshness stamp so the next refresh
            // really refetches this language; offline
            // then shows the honest empty state.
            Log.w(
                TAG,
                "NowBrief news cache purged lang=$language"
            )
            prefs.edit()
                .remove(keyItems(language))
                .remove(keyFetchedAt(language))
                .apply()
            return mapOf(
                "items" to emptyList<Map<String, Any?>>(),
                "language" to language,
                "fetchedAt" to 0L,
                "selectedTopics" to selectedTopics(context)
            )
        }
        return mapOf(
            "items" to items,
            "language" to language,
            "fetchedAt" to
                prefs.getLong(keyFetchedAt(language), 0L),
            "selectedTopics" to selectedTopics(context)
        )
    }

    fun isStale(
        context: Context,
        languageRaw: String?
    ): Boolean {
        val language = normalizeLanguage(languageRaw)
        return System.currentTimeMillis() -
            prefs(context)
                .getLong(keyFetchedAt(language), 0L) >=
            STALE_MS
    }

    // F16 pattern: one fetch at a time, waiters share it;
    // feeds themselves download in parallel so one slow
    // source never blocks the others or the page.
    private val fetchLock = Any()
    private val fetching = mutableSetOf<String>()
    private val fetchWaiters =
        mutableMapOf<String, MutableList<(Boolean) -> Unit>>()

    fun fetch(
        context: Context,
        languageRaw: String?,
        done: (Boolean) -> Unit
    ) {
        val language = normalizeLanguage(languageRaw)
        val appContext = context.applicationContext
        synchronized(fetchLock) {
            if (language in fetching) {
                fetchWaiters.getOrPut(language) {
                    mutableListOf()
                }.add(done)
                return
            }
            fetching.add(language)
        }
        Thread {
            val ok = runCatching {
                fetchAll(appContext, language)
            }.getOrDefault(false)
            val waiters: List<(Boolean) -> Unit>
            synchronized(fetchLock) {
                fetching.remove(language)
                waiters =
                    fetchWaiters.remove(language) ?: emptyList()
            }
            // F74: fresh headlines can win the widget
            // highlight; re-rank as soon as they land.
            if (ok) {
                runCatching { NowBriefWidget.updateAll(appContext) }
            }
            done(ok)
            waiters.forEach { it(ok) }
        }.start()
    }

    private fun fetchAll(
        context: Context,
        language: String
    ): Boolean {
        val selected = selectedTopics(context)
        // Chosen topics: their section feeds + general.
        // ai/security ride the technology sections.
        // Nothing chosen yet: every section, ranked by
        // recency + learned weights with topic caps, so
        // the card is broad until the user picks.
        val wanted = selected.flatMap { topic ->
            when (topic) {
                "ai", "security" ->
                    listOf(topic, "technology")
                else -> listOf(topic)
            }
        }.toSet()
        val feeds = feedsFor(language).filter { feed ->
            selected.isEmpty() || feed.topic == null ||
                feed.topic in wanted
        }
        val collected = mutableListOf<Item>()
        val latch = CountDownLatch(feeds.size)
        feeds.forEach { feed ->
            Thread {
                val items = runCatching { fetchFeed(feed) }
                    .getOrDefault(emptyList())
                synchronized(collected) { collected.addAll(items) }
                latch.countDown()
            }.apply { isDaemon = true }.start()
        }
        // F77: do not wait for every feed. Vietnamese
        // has 18 section feeds; one slow source used to
        // hold the whole card for up to 20s. Return as
        // soon as enough real stories from enough
        // sources are in (ranking caps per source/topic
        // anyway), with a hard 6s ceiling. Late feeds
        // are daemon threads and simply land unused;
        // the next stale refresh picks them up.
        val deadline = System.currentTimeMillis() + 6_000L
        while (System.currentTimeMillis() < deadline) {
            if (latch.await(150L, TimeUnit.MILLISECONDS)) {
                break
            }
            val snapshot = synchronized(collected) {
                collected.toList()
            }
            val sources = snapshot.map { it.source }.toSet()
            val elapsed = 6_000L -
                (deadline - System.currentTimeMillis())
            if (snapshot.size >= 40 && sources.size >= 3 &&
                elapsed >= 1_200L
            ) {
                break
            }
            if (snapshot.size >= 24 && sources.size >= 3 &&
                elapsed >= 2_500L
            ) {
                break
            }
        }
        if (collected.isEmpty()) {
            // Network failure keeps the cached stories;
            // the card never blanks over a failed refresh.
            Log.w(TAG, "NowBrief news fetch empty, cache kept")
            return false
        }
        // F40: syndicated wrong-language items inside a
        // feed are dropped before ranking/caching.
        val allowed = collected.filter { item ->
            itemAllowed(
                language, item.source, item.link,
                item.title, item.summary
            )
        }
        if (allowed.isEmpty()) return false
        val ranked = rank(
            allowed.filter {
                it.link !in dismissedLinks(context)
            },
            selected,
            topicWeights(context)
        )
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
                    .put("topics", JSONArray(item.topics))
            )
        }
        prefs(context).edit()
            .putString(keyItems(language), array.toString())
            .putLong(
                keyFetchedAt(language),
                System.currentTimeMillis()
            )
            .apply()
        return true
    }

    /** Dedupe by link then normalised title. Score is
     * recency plus transparent personalisation: a
     * chosen-topic match is worth 12h, each learned
     * weight point 2h (weights decay, capped). Caps
     * per source and per primary topic keep one section
     * from flooding the card. The hero slot needs an
     * image and, when topics are chosen, a match. */
    internal fun scoreOf(
        publishedAt: Long,
        topics: List<String>,
        selected: List<String>,
        weights: Map<String, Double>
    ): Long {
        var score = publishedAt
        val matched = topics.count { it in selected }
        score += matched.coerceAtMost(2) *
            SELECTED_BOOST_MS
        for (topic in topics) {
            score += ((weights[topic] ?: 0.0) *
                LEARNED_STEP_MS).toLong()
        }
        return score
    }

    private fun rank(
        items: List<Item>,
        selected: List<String>,
        weights: Map<String, Double>
    ): List<Item> {
        val seenLinks = mutableSetOf<String>()
        val seenTitles = mutableSetOf<String>()
        val perSource = mutableMapOf<String, Int>()
        val perTopic = mutableMapOf<String, Int>()
        val out = mutableListOf<Item>()
        items.sortedByDescending {
            scoreOf(
                it.publishedAt, it.topics, selected, weights
            )
        }.forEach { item ->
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
            val primary = item.topics.firstOrNull()
            if (primary != null) {
                val topicCount = perTopic[primary] ?: 0
                if (topicCount >= 3) return@forEach
                perTopic[primary] = topicCount + 1
            }
            seenLinks.add(linkKey)
            seenTitles.add(titleKey)
            perSource[item.source] = count + 1
            out.add(item)
        }
        val heroIndex = out.indexOfFirst {
            !it.imageUrl.isNullOrBlank() &&
                (selected.isEmpty() ||
                    it.topics.any { t -> t in selected })
        }.takeIf { it >= 0 } ?: out.indexOfFirst {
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
        connection.connectTimeout = 4_000
        connection.readTimeout = 4_000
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
            // F77: bounded body — RSS heads carry the
            // newest items first, and parseFeed stops at
            // MAX_PER_FEED anyway; a huge feed must not
            // be read whole into memory.
            val body = connection.inputStream
                .bufferedReader(Charsets.UTF_8)
                .use { reader ->
                    val out = StringBuilder()
                    val buffer = CharArray(8192)
                    while (out.length < 512_000) {
                        val read = reader.read(buffer)
                        if (read < 0) break
                        out.append(buffer, 0, read)
                    }
                    out.toString()
                }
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
        var categories = mutableListOf<String>()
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
                        categories = mutableListOf()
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
                    "category" -> if (inItem) {
                        categories.add(
                            NowBriefHtmlEntities.decode(
                                readElementText(parser)
                            ).trim()
                        )
                    }
                    "enclosure", "media:content",
                    "media:thumbnail" -> if (inItem &&
                        imageUrl.isNullOrBlank()
                    ) {
                        imageUrl = parser.getAttributeValue(
                            null, "url"
                        )?.let {
                            NowBriefHtmlEntities.decode(it)
                        }?.trim()?.ifBlank { null }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "item" && inItem) {
                        inItem = false
                        val cleanLink = NowBriefHtmlEntities
                            .decode(link).trim()
                        if (title.isNotBlank() &&
                            cleanLink.startsWith("http")
                        ) {
                            val publishedAt =
                                parseDate(pubDate)
                            val cleanTitle = cleanText(title)
                            val cleanSummary =
                                cleanText(description)
                                    .take(220)
                            out.add(
                                Item(
                                    title = cleanTitle,
                                    summary = cleanSummary,
                                    link = cleanLink,
                                    imageUrl = imageUrl
                                        ?: imageFromHtml(
                                            description
                                        ),
                                    source = feed.source,
                                    publishedAt = publishedAt,
                                    topics = classify(
                                        feed.topic,
                                        categories,
                                        cleanTitle,
                                        cleanSummary
                                    )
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
        // nextToken (not next) exposes CDSECT and
        // ENTITY_REF; next() folds both into TEXT and
        // can throw on an undefined HTML entity.
        var event = parser.nextToken()
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_TAG -> {
                    depth--
                    if (depth == 0) return out.toString()
                }
                XmlPullParser.TEXT,
                XmlPullParser.CDSECT,
                XmlPullParser.IGNORABLE_WHITESPACE ->
                    out.append(parser.text)
                XmlPullParser.ENTITY_REF -> {
                    // Preserve the reference for the
                    // entity decoder instead of trusting
                    // a parser-specific replacement.
                    // XmlPullParser exposes the entity
                    // name through getName() here.
                    val name = parser.name
                    if (!name.isNullOrBlank()) {
                        out.append('&').append(name)
                            .append(';')
                    } else {
                        out.append(parser.text.orEmpty())
                    }
                }
            }
            event = parser.nextToken()
        }
        return out.toString()
    }

    private fun imageFromHtml(html: String): String? {
        val match = Regex(
            """<img[^>]+src=["']([^"']+)["']""",
            RegexOption.IGNORE_CASE
        ).find(html) ?: return null
        return NowBriefHtmlEntities
            .decode(match.groupValues[1]).trim()
            .ifBlank { null }
    }

    /** Opening line only: strip markup/entities from the
     * RSS description, never fetch the article body. */
    private fun cleanText(raw: String): String =
        NowBriefHtmlEntities.decode(raw)
            .replace(Regex("<[^>]+>"), " ")
            .replace(Regex("[\\s\\u00A0\\u202F\\u2009]+"), " ")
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
 * row).
 *
 * F47: this is why the card was absent — the old code
 * returned null whenever nothing was playing/paused
 * with a title, and Dart only built the card for a
 * non-null map. Native Now Brief instead lets the user
 * select "Music and podcasts" in Content to include.
 * The status is therefore always a map now: a real
 * session when one exists, otherwise hasSession=false
 * plus the user's selected installed music platform
 * the card can open (F58). No track, artist or app
 * name is invented.
 */
internal object NowBriefMusic {
    private const val PREFS = "livebridge_now_brief_music"
    private const val KEY_PREFERRED_PACKAGE =
        "preferred_package"

    // F58/F83: known platforms are only a fallback probe
    // for apps that declare neither CATEGORY_APP_MUSIC
    // nor ApplicationInfo.CATEGORY_AUDIO. Discovery below
    // scans the device, including third-party players and
    // podcast apps, so this list is not the picker limit.
    private val KNOWN_PACKAGES = listOf(
        "com.google.android.apps.youtube.music",
        "com.spotify.music",
        "com.spotify.lite",
        "com.soundcloud.android",
        "com.sec.android.app.music",
        "com.apple.android.music",
        "com.amazon.mp3",
        "com.amazon.music",
        "deezer.android.app",
        "com.aspiro.tidal",
        "com.qobuz.music",
        "vng.mp3",
        "com.nct.nhaccuatui",
        "com.zing.mp3",
        "au.com.shiftyjelly.pocketcasts",
        "com.bambuna.podcastaddict",
        "fm.player",
        "com.podcast.podcasts",
        "org.antennapod",
        "com.google.android.apps.podcasts"
    )

    fun statusMap(context: Context): Map<String, Any?> {
        val platforms = installedPlatforms(context)
        val preferred = preferredPackage(context)
        val selected = platforms.firstOrNull {
            it.first == preferred
        } ?: platforms.firstOrNull()
        val platformMaps = platforms.map { platform ->
            mapOf<String, Any?>(
                "packageName" to platform.first,
                "appName" to platform.second,
                "selected" to
                    (platform.first == selected?.first)
            )
        }
        for (controller in activeControllers(context)) {
            sessionMap(context, controller)?.let { session ->
                return session + mapOf(
                    "platforms" to platformMaps,
                    "preferredPackageName" to preferred,
                    "selectedPackageName" to selected?.first,
                    "selectedAppName" to selected?.second
                )
            }
        }
        return mapOf(
            "hasSession" to false,
            "title" to null,
            "artist" to null,
            "appName" to selected?.second,
            "packageName" to selected?.first,
            "isPlaying" to false,
            "artPng" to null,
            "platforms" to platformMaps,
            "preferredPackageName" to preferred,
            "selectedPackageName" to selected?.first,
            "selectedAppName" to selected?.second
        )
    }

    /**
     * Persist the user's empty-state platform. An empty
     * package means Automatic (system default first).
     * A non-empty package is accepted only when it is a
     * currently installed, launchable music platform;
     * arbitrary package names from Dart are never stored
     * or launched through this preference.
     */
    fun setPreferredPackage(
        context: Context,
        packageName: String
    ): Map<String, Any?>? {
        val clean = packageName.trim()
        if (clean.isNotEmpty() &&
            installedPlatforms(context).none {
                it.first == clean
            }
        ) {
            return null
        }
        context.getSharedPreferences(
            PREFS,
            Context.MODE_PRIVATE
        ).edit()
            .putString(KEY_PREFERRED_PACKAGE, clean)
            .apply()
        return statusMap(context)
    }

    private fun preferredPackage(context: Context): String =
        context.getSharedPreferences(
            PREFS,
            Context.MODE_PRIVATE
        ).getString(KEY_PREFERRED_PACKAGE, "")
            ?.trim()
            .orEmpty()

    private fun sessionMap(
        context: Context,
        controller: MediaController
    ): Map<String, Any?>? {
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
            "hasSession" to true,
            "title" to title,
            "artist" to artist,
            "appName" to appLabel(context, packageName),
            "packageName" to packageName,
            "isPlaying" to
                (state == PlaybackState.STATE_PLAYING),
            "artPng" to art?.let { scaledPng(it) }
        )
    }

    /** Playing sessions first, then paused/buffering;
     * stopped/none never count. Every candidate is
     * tried, so a title-less first session cannot hide
     * a real second one. Now-playing is deliberately
     * not filtered by the selected platform: whatever
     * app is really playing is what the card reports. */
    private fun activeControllers(
        context: Context
    ): List<MediaController> {
        val manager = context.getSystemService(
            Context.MEDIA_SESSION_SERVICE
        ) as? MediaSessionManager ?: return emptyList()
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
        val usableControllers = controllers.filter(::usable)
        return usableControllers.filter {
            it.playbackState?.state ==
                PlaybackState.STATE_PLAYING
        } + usableControllers.filter {
            it.playbackState?.state !=
                PlaybackState.STATE_PLAYING
        }
    }

    /**
     * F83 device scan for installed music/audio apps.
     *
     * Android has no single "list every music app" API,
     * so legitimate PackageManager signals are combined
     * and ranked by confidence:
     *  0 MAIN + CATEGORY_APP_MUSIC;
     *  1 launcher app whose manifest category is AUDIO,
     *    a MediaBrowserService, or a known package;
     *  2 MEDIA_PLAY_FROM_SEARCH / MUSIC_PLAYER handlers;
     *  3 VIEW handlers for audio content, accepted
     *    only with an audio category, known package, or
     *    a music/podcast/radio/player label signal.
     * QUERY_ALL_PACKAGES is already declared for
     * LiveBridge's device features and no new permission
     * is introduced. Matching <queries> intents are also
     * declared, so the intent routes remain visible if
     * broad package visibility is ever removed. An app
     * that declares none of these signals and is not a
     * known package cannot honestly be classified as a
     * music app from PackageManager alone.
     */
    private fun installedPlatforms(
        context: Context
    ): List<Pair<String, String>> {
        val pm = context.packageManager
        val tiers = linkedMapOf<String, Int>()
        fun add(packageName: String?, tier: Int) {
            val clean = packageName?.trim().orEmpty()
            if (clean.isEmpty()) return
            val old = tiers[clean]
            if (old == null || tier < old) tiers[clean] = tier
        }
        fun addIntent(intent: Intent, tier: Int) {
            runCatching {
                pm.queryIntentActivities(
                    intent,
                    PackageManager.MATCH_ALL
                )
            }.getOrDefault(emptyList()).forEach { info ->
                add(info.activityInfo?.packageName, tier)
            }
        }

        val appMusicIntent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_APP_MUSIC)
        addIntent(appMusicIntent, 0)

        // Third-party players often omit APP_MUSIC but do
        // declare android:appCategory="audio".
        val launcherPackages = runCatching {
            pm.queryIntentActivities(
                Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER),
                PackageManager.MATCH_ALL
            )
        }.getOrDefault(emptyList()).mapNotNull {
            it.activityInfo?.packageName
        }.distinct()
        launcherPackages.forEach { packageName ->
            val category = runCatching {
                pm.getApplicationInfo(packageName, 0).category
            }.getOrDefault(ApplicationInfo.CATEGORY_UNDEFINED)
            if (category == ApplicationInfo.CATEGORY_AUDIO) {
                add(packageName, 1)
            }
        }
        KNOWN_PACKAGES.forEach { add(it, 1) }
        // MediaBrowserService is the Android Auto / media
        // browsing contract used by real music and podcast
        // apps. It catches third-party players that omit
        // both APP_MUSIC and appCategory="audio".
        runCatching {
            pm.queryIntentServices(
                Intent(
                    "android.media.browse.MediaBrowserService"
                ),
                PackageManager.MATCH_ALL
            )
        }.getOrDefault(emptyList()).forEach { info ->
            add(info.serviceInfo?.packageName, 1)
        }
        addIntent(
            Intent("android.media.action.MEDIA_PLAY_FROM_SEARCH"),
            2
        )
        addIntent(Intent("android.intent.action.MUSIC_PLAYER"), 2)
        addIntent(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(
                    Uri.parse(
                        "content://media/external/audio/media"
                    ),
                    "audio/*"
                )
                .addCategory(Intent.CATEGORY_DEFAULT),
            3
        )

        val defaultPackage = runCatching {
            pm.resolveActivity(
                appMusicIntent,
                PackageManager.MATCH_DEFAULT_ONLY
            )?.activityInfo?.packageName
        }.getOrNull()
        val candidates = tiers.mapNotNull { (packageName, tier) ->
            val info = runCatching {
                pm.getApplicationInfo(packageName, 0)
            }.getOrNull() ?: return@mapNotNull null
            NowBriefMusicDiscoveryPolicy.Candidate(
                packageName = packageName,
                label = appLabel(context, packageName),
                tier = tier,
                launchable =
                    pm.getLaunchIntentForPackage(packageName) != null,
                enabled = info.enabled,
                appCategory = info.category,
                known = packageName in KNOWN_PACKAGES
            )
        }
        return NowBriefMusicDiscoveryPolicy.rank(
            candidates = candidates,
            ownPackage = context.packageName,
            defaultPackage = defaultPackage
        ).map { it.packageName to it.label }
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

/**
 * Pure F83 ranking/filtering for music-app discovery.
 * Kept Android-free apart from category constants so
 * dedupe and generic-handler exclusion are unit-testable.
 */
internal object NowBriefMusicDiscoveryPolicy {
    data class Candidate(
        val packageName: String,
        val label: String,
        val tier: Int,
        val launchable: Boolean,
        val enabled: Boolean,
        val appCategory: Int,
        val known: Boolean
    )

    // Apps that can open an audio file but are not music
    // players. Only weak intent tiers need this guard;
    // an explicit APP_MUSIC declaration still wins.
    private val GENERIC_AUDIO_HANDLERS = setOf(
        "android",
        "com.android.documentsui",
        "com.google.android.documentsui",
        "com.sec.android.app.myfiles",
        "com.google.android.apps.docs",
        "com.google.android.apps.drive",
        "com.android.chrome",
        "com.sec.android.app.sbrowser",
        "com.sec.android.gallery3d",
        "com.google.android.apps.photos",
        "com.sec.android.app.videoplayer",
        "com.android.providers.media.module",
        "com.google.android.providers.media.module"
    )

    private val MUSIC_LABEL_SIGNALS = listOf(
        "music", "nhạc", "nhac", "podcast", "radio",
        "audio player", "mp3 player", "music player",
        "streaming music", "музык", "подкаст", "радио"
    )
    private val NON_MUSIC_LABEL_SIGNALS = listOf(
        "video", "files", "file manager", "gallery",
        "social", "browser", "drive", "documents"
    )

    private fun normalized(candidate: Candidate): String =
        (candidate.label + " " + candidate.packageName)
            .lowercase()
            .replace('.', ' ')
            .replace('_', ' ')
            .replace('-', ' ')

    private fun hasMusicLabelSignal(
        candidate: Candidate
    ): Boolean {
        val text = normalized(candidate)
        return MUSIC_LABEL_SIGNALS.any { it in text } ||
            text.split(' ').any {
                it in setOf("player", "audio", "mp3", "fm")
            }
    }

    private fun hasNonMusicLabelSignal(
        candidate: Candidate
    ): Boolean {
        val text = normalized(candidate)
        return NON_MUSIC_LABEL_SIGNALS.any { it in text }
    }

    fun rank(
        candidates: List<Candidate>,
        ownPackage: String,
        defaultPackage: String?
    ): List<Candidate> {
        val bestByPackage = linkedMapOf<String, Candidate>()
        candidates.forEach { candidate ->
            val old = bestByPackage[candidate.packageName]
            if (old == null || candidate.tier < old.tier) {
                bestByPackage[candidate.packageName] = candidate
            }
        }
        return bestByPackage.values
            .filter { candidate ->
                candidate.packageName.isNotBlank() &&
                    candidate.packageName != ownPackage &&
                    candidate.launchable &&
                    candidate.enabled &&
                    candidate.tier in 0..3 &&
                    !(candidate.tier >= 1 &&
                        candidate.packageName in
                        GENERIC_AUDIO_HANDLERS) &&
                    !(candidate.tier >= 3 &&
                        !candidate.known &&
                        candidate.appCategory !=
                        ApplicationInfo.CATEGORY_AUDIO &&
                        !hasMusicLabelSignal(candidate)) &&
                    !(candidate.tier >= 2 &&
                        !candidate.known &&
                        candidate.appCategory !=
                        ApplicationInfo.CATEGORY_AUDIO &&
                        hasNonMusicLabelSignal(candidate)) &&
                    !(candidate.tier >= 2 &&
                        !candidate.known &&
                        candidate.appCategory !=
                        ApplicationInfo.CATEGORY_UNDEFINED &&
                        candidate.appCategory !=
                        ApplicationInfo.CATEGORY_AUDIO)
            }
            .sortedWith(
                compareBy<Candidate> {
                    if (it.packageName == defaultPackage) 0 else 1
                }.thenBy { it.tier }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) {
                        it.label
                    }
                    .thenBy { it.packageName }
            )
    }
}
