package com.realm.galaxyagent

import android.accounts.AccountManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.text.Html
import android.util.Log
import android.util.LruCache
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

enum class YouTubeFeedKind(val label: String) {
    VIDEOS("Videos"),
    SHORTS("Shorts")
}

data class ArticlePreview(
    val imageUrl: String = "",
    val summary: String = ""
)

data class FeedItem(
    val title: String,
    val source: String,
    val url: String,
    val published: String = "",
    val thumbnailUrl: String = "",
    val summary: String = "",
    val isVideo: Boolean = false,
    val isShort: Boolean = false
)

data class GoogleServicesStatus(
    val gmsInstalled: Boolean,
    val isMicroG: Boolean,
    val serviceLabel: String,
    val savedEmail: String
)

/**
 * Google Play Services / microG ReServices detection & real zero-mock News / YouTube RSS feeds.
 * Fetches live headlines directly without opening Chrome or YouTube!
 */
object GoogleServicesHelper {
    private const val TAG = "GalaxyGoogleSvc"
    private const val PREF_EMAIL = "google_account_email"
    private const val PREF_YT_CHANNELS = "youtube_sub_channel_ids"
    private const val PREF_YT_API_KEY = "youtube_data_api_key"
    private const val PREF_NEWS_REGION = "google_news_region"
    private const val PREF_NEWS_TOPICS = "google_news_topics"
    private const val PREF_NEWS_USE_MEMORY = "google_news_use_memory"
    private const val PREF_NEWS_TAP_DETAILS = "google_news_tap_details"
    private const val PREF_READ_NEWS_URLS = "google_read_news_urls"
    private const val PREF_YT_CACHE_PREFIX = "yt_handle_cache_"

    private val thumbCache = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val previewCache = object : LruCache<String, ArticlePreview>(80) {}

    fun getStatus(context: Context): GoogleServicesStatus {
        val prefs = context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
        val email = prefs.getString(PREF_EMAIL, "").orEmpty()
        var gmsInstalled = false
        var isMicroG = false
        runCatching {
            val pm = context.packageManager
            val info = pm.getPackageInfo("com.google.android.gms", 0)
            gmsInstalled = true
            val appLabel = info.applicationInfo?.let { pm.getApplicationLabel(it).toString() }
                .orEmpty()
                .lowercase(Locale.US)
            isMicroG = appLabel.contains("microg") || appLabel.contains("vanced") || appLabel.contains("revanced") || appLabel.contains("morphe") ||
                runCatching { pm.getPackageInfo("app.revanced.android.gms", 0); true }.getOrDefault(false) ||
                runCatching { pm.getPackageInfo("app.morphe.android.gms", 0); true }.getOrDefault(false) ||
                runCatching { pm.getPackageInfo("org.microg.gms.droidguard", 0); true }.getOrDefault(false)
        }.onFailure {
            if (runCatching { context.packageManager.getPackageInfo("app.morphe.android.gms", 0); true }.getOrDefault(false) ||
                runCatching { context.packageManager.getPackageInfo("app.revanced.android.gms", 0); true }.getOrDefault(false)
            ) {
                gmsInstalled = true
                isMicroG = true
            }
        }
        val label = when {
            isMicroG -> "microG ReServices detected"
            gmsInstalled -> "Google Play Services active"
            else -> "No GMS/microG detected (RSS feeds still work!)"
        }
        return GoogleServicesStatus(gmsInstalled, isMicroG, label, email)
    }

    fun buildAccountPickerIntent(context: Context): Intent {
        return AccountManager.newChooseAccountIntent(
            null,
            null,
            arrayOf("com.google", "app.morphe.android.gms", "app.revanced.android.gms"),
            null,
            null,
            null,
            null
        )
    }

    fun saveAccountEmail(context: Context, email: String) {
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(PREF_EMAIL, email.trim()).apply()
    }

    fun getSavedChannels(context: Context): String =
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .getString(PREF_YT_CHANNELS, "").orEmpty()

    fun saveChannels(context: Context, csv: String) {
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(PREF_YT_CHANNELS, csv.trim()).apply()
    }

    fun appendChannel(context: Context, entry: String): String {
        val current = getSavedChannels(context)
            .split(',', '\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toMutableList()
        val clean = entry.trim()
        if (clean.isNotEmpty() && current.none { it.equals(clean, ignoreCase = true) }) {
            current.add(clean)
        }
        val joined = current.joinToString(", ")
        saveChannels(context, joined)
        return joined
    }

    fun getYoutubeApiKey(context: Context): String =
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .getString(PREF_YT_API_KEY, "").orEmpty()

    fun saveYoutubeApiKey(context: Context, key: String) {
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(PREF_YT_API_KEY, key.trim()).apply()
    }

    fun getNewsRegion(context: Context): String =
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .getString(PREF_NEWS_REGION, "IN") ?: "IN"

    fun saveNewsRegion(context: Context, region: String) {
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(PREF_NEWS_REGION, region.uppercase(Locale.US).take(2)).apply()
    }

    fun getNewsTopics(context: Context): String =
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .getString(PREF_NEWS_TOPICS, "").orEmpty()

    fun saveNewsTopics(context: Context, topics: String) {
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(PREF_NEWS_TOPICS, topics.trim()).apply()
    }

    fun isNewsUsingMemory(context: Context): Boolean =
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(PREF_NEWS_USE_MEMORY, true)

    fun setNewsUsingMemory(context: Context, enabled: Boolean) {
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(PREF_NEWS_USE_MEMORY, enabled).apply()
    }

    fun isNewsTapShowsDetails(context: Context): Boolean =
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(PREF_NEWS_TAP_DETAILS, false)

    fun setNewsTapShowsDetails(context: Context, showDetails: Boolean) {
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(PREF_NEWS_TAP_DETAILS, showDetails).apply()
    }

    /**
     * Opens a YouTube URL in YouTube Morphe first, falling back to ReVanced YouTube,
     * stock YouTube, and finally the default browser. Returns the app label launched or null.
     */
    fun openInYouTubeMorphe(context: Context, url: String): String? {
        val clean = url.trim()
        if (clean.isBlank()) return null
        val uri = runCatching { Uri.parse(clean) }.getOrNull() ?: return null
        val targets = listOf(
            "app.morphe.android.youtube" to "YouTube Morphe",
            "app.revanced.android.youtube" to "YouTube ReVanced",
            "com.google.android.youtube" to "YouTube"
        )
        for ((pkg, label) in targets) {
            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                setPackage(pkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (intent.resolveActivity(context.packageManager) != null) {
                if (runCatching { context.startActivity(intent) }.isSuccess) return label
            }
        }
        return if (openUrlInBrowser(context, clean)) "Browser" else null
    }

    fun openUrlInBrowser(context: Context, url: String): Boolean {
        val clean = url.trim()
        if (clean.isBlank()) return false
        val uri = runCatching { Uri.parse(clean) }.getOrNull() ?: return false
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { context.startActivity(intent) }.isSuccess
    }

    // ===== READ / ALREADY-READ TRACKING =====

    fun getReadUrls(context: Context): Set<String> =
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .getStringSet(PREF_READ_NEWS_URLS, emptySet())
            ?.toSet() ?: emptySet()

    fun isArticleRead(context: Context, url: String): Boolean {
        val clean = url.trim()
        return clean.isNotBlank() && getReadUrls(context).contains(clean)
    }

    fun setArticleRead(context: Context, url: String, read: Boolean): Set<String> {
        val clean = url.trim()
        if (clean.isBlank()) return getReadUrls(context)
        val prefs = context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
        val next = getReadUrls(context).toMutableSet()
        if (read) next.add(clean) else next.remove(clean)
        // Keep bounded so SharedPreferences stays fast forever.
        val bounded = if (next.size > 400) next.toList().takeLast(400).toSet() else next
        prefs.edit().putStringSet(PREF_READ_NEWS_URLS, bounded).apply()
        return bounded
    }

    private fun downloadImageBytes(rawUrl: String): ByteArray? {
        var current = rawUrl.trim().replace("&amp;", "&")
        if (current.startsWith("http://")) current = "https://" + current.removePrefix("http://")
        if (!current.startsWith("https://")) return null
        var redirects = 0
        while (redirects < 4) {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(current).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 6000
                    readTimeout = 8000
                    setRequestProperty("Accept", "image/webp,image/png,image/jpeg,image/*,*/*;q=0.8")
                    setRequestProperty(
                        "User-Agent",
                        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
                    )
                }
                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location").orEmpty()
                    if (loc.isBlank()) return null
                    current = URL(URL(current), loc).toString()
                    redirects++
                    continue
                }
                if (code !in 200..299) return null
                return conn.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    var total = 0
                    while (total < 4_000_000) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        total += n
                    }
                    out.toByteArray()
                }
            } catch (e: Exception) {
                Log.w(TAG, "Thumbnail download failed ($current): ${e.message}")
                return null
            } finally {
                conn?.disconnect()
            }
        }
        return null
    }

    /** Loads and caches a crisp downsampled thumbnail bitmap on Dispatchers.IO with fallback URLs. */
    suspend fun loadThumbnail(url: String, fallbackUrl: String = ""): Bitmap? = withContext(Dispatchers.IO) {
        val candidates = buildList {
            val primary = url.trim().replace("&amp;", "&")
            if (primary.isNotBlank()) {
                add(primary)
                // If YouTube maxres/sd thumb is missing on an older video, gracefully retry hqdefault/mqdefault.
                if (primary.contains("ytimg.com/vi/")) {
                    val vidId = Regex("""ytimg\.com/vi/([A-Za-z0-9_-]{11})/""").find(primary)?.groupValues?.get(1)
                    if (!vidId.isNullOrBlank()) {
                        add("https://i.ytimg.com/vi/$vidId/hqdefault.jpg")
                        add("https://i.ytimg.com/vi/$vidId/mqdefault.jpg")
                    }
                }
            }
            if (fallbackUrl.isNotBlank()) add(fallbackUrl.trim().replace("&amp;", "&"))
        }.distinct()

        for (candidate in candidates) {
            val key = if (candidate.startsWith("http://")) "https://" + candidate.removePrefix("http://") else candidate
            thumbCache.get(key)?.let { return@withContext it }
            val bytes = downloadImageBytes(candidate) ?: continue
            if (bytes.size < 200) continue
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) continue
            var sample = 1
            val maxDim = 720
            while (bounds.outWidth / sample > maxDim * 2 || bounds.outHeight / sample > maxDim * 2) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: continue
            thumbCache.put(key, bmp)
            return@withContext bmp
        }
        null
    }

    /** Fetches both og:image/twitter:image AND preview summary (og:description / meta / first paragraph). */
    suspend fun fetchArticlePreview(articleUrl: String): ArticlePreview = withContext(Dispatchers.IO) {
        val clean = articleUrl.trim()
        if (!clean.startsWith("http://") && !clean.startsWith("https://")) return@withContext ArticlePreview()
        if (clean.contains("news.google.com/rss/articles", ignoreCase = true)) return@withContext ArticlePreview()
        previewCache.get(clean)?.let { return@withContext it }

        var current = clean
        var redirects = 0
        var imageFound = ""
        var summaryFound = ""
        while (redirects < 4) {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(current).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 4500
                    readTimeout = 5500
                    setRequestProperty(
                        "User-Agent",
                        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
                    )
                    setRequestProperty("Accept", "text/html,application/xhtml+xml")
                }
                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location").orEmpty()
                    if (loc.isBlank()) break
                    current = URL(URL(current), loc).toString()
                    redirects++
                    continue
                }
                if (code !in 200..299) break
                val html = conn.inputStream.bufferedReader().use { reader ->
                    val sb = StringBuilder()
                    val buf = CharArray(8192)
                    while (sb.length < 180_000) {
                        val n = reader.read(buf)
                        if (n <= 0) break
                        sb.append(buf, 0, n)
                        if (sb.length > 60_000 && sb.contains("</article>", ignoreCase = true)) break
                    }
                    sb.toString()
                }
                // 1) Image meta tag
                val imgM = Regex(
                    """<meta[^>]+(?:property|name)=["'](?:og:image|twitter:image|og:image:url)["'][^>]+content=["']([^"']+)["']""",
                    RegexOption.IGNORE_CASE
                ).find(html) ?: Regex(
                    """<meta[^>]+content=["']([^"']+)["'][^>]+(?:property|name)=["'](?:og:image|twitter:image|og:image:url)["']""",
                    RegexOption.IGNORE_CASE
                ).find(html)
                val rawImg = imgM?.groupValues?.get(1)?.replace("&amp;", "&")?.trim().orEmpty()
                if (rawImg.startsWith("http") &&
                    !rawImg.contains("news.google", ignoreCase = true) &&
                    !rawImg.contains("gstatic.com/gnews", ignoreCase = true)
                ) {
                    imageFound = normalizeThumbUrl(rawImg)
                }

                // 2) Summary meta tag (og:description / twitter:description / description)
                val descM = Regex(
                    """<meta[^>]+(?:property|name)=["'](?:og:description|twitter:description|description)["'][^>]+content=["']([^"']+)["']""",
                    RegexOption.IGNORE_CASE
                ).find(html) ?: Regex(
                    """<meta[^>]+content=["']([^"']+)["'][^>]+(?:property|name)=["'](?:og:description|twitter:description|description)["']""",
                    RegexOption.IGNORE_CASE
                ).find(html)
                val rawDesc = stripHtml(descM?.groupValues?.get(1).orEmpty())
                if (rawDesc.length >= 35) {
                    summaryFound = rawDesc.take(420)
                } else {
                    // Fallback: first substantive <p> paragraph inside body.
                    val pMatch = Regex("""<p[^>]*>([\s\S]{60,800}?)</p>""", RegexOption.IGNORE_CASE)
                        .findAll(html)
                        .map { stripHtml(it.groupValues[1]) }
                        .firstOrNull { p ->
                            p.length >= 55 &&
                                !p.contains("cookie", ignoreCase = true) &&
                                !p.contains("subscribe", ignoreCase = true) &&
                                !p.contains("sign in", ignoreCase = true)
                        }
                    if (!pMatch.isNullOrBlank()) summaryFound = pMatch.take(420)
                }
                break
            } catch (_: Exception) {
                break
            } finally {
                conn?.disconnect()
            }
        }
        val preview = ArticlePreview(imageFound, summaryFound)
        previewCache.put(clean, preview)
        preview
    }

    /** Backwards-compatible helper returning only the article's og:image URL. */
    suspend fun resolveArticleOgImage(articleUrl: String): String =
        fetchArticlePreview(articleUrl).imageUrl

    /** Builds the user's personalized context query from explicit topic + saved interests + Memories. */
    fun buildPersonalizedNewsQuery(context: Context, explicitTopic: String = ""): String {
        val parts = mutableListOf<String>()
        if (explicitTopic.isNotBlank()) parts.add(explicitTopic.trim())
        val saved = getNewsTopics(context)
            .split(',', ';', '\n')
            .map { it.trim() }
            .filter { it.length >= 2 }
        parts.addAll(saved.take(3))
        if (isNewsUsingMemory(context)) {
            val stop = setOf(
                "prefer", "like", "love", "want", "live", "using", "use", "mode", "dark", "light",
                "always", "never", "please", "remember", "my", "the", "and", "for", "with", "that",
                "this", "from", "have", "units", "metric", "font", "app", "phone", "settings"
            )
            val memKeywords = MemoryStore(context).list()
                .flatMap { it.text.split(Regex("""[^a-zA-Z0-9+]+""")) }
                .map { it.trim() }
                .filter { it.length >= 4 && it.lowercase(Locale.US) !in stop }
                .distinctBy { it.lowercase(Locale.US) }
                .take(4)
            parts.addAll(memKeywords)
        }
        return parts.distinctBy { it.lowercase(Locale.US) }.take(4).joinToString(" OR ")
    }

    private fun extractKeywords(text: String): List<String> {
        val stop = setOf(
            "the", "and", "for", "with", "that", "this", "from", "have", "into", "over", "after",
            "about", "what", "when", "your", "will", "says", "said", "more", "than", "just", "here",
            "latest", "news", "today", "india", "world", "update", "updates", "report", "new", "best"
        )
        return text.lowercase(Locale.US)
            .split(Regex("""[^a-z0-9+]+"""))
            .filter { it.length >= 3 && it !in stop }
            .distinct()
    }

    private fun selectRichFeedsForContext(context: Context, query: String): List<Pair<String, String>> {
        val l = query.lowercase(Locale.US)
        val region = getNewsRegion(context).uppercase(Locale.US)
        val feeds = mutableListOf<Pair<String, String>>()
        val wantsTech = Regex("""\b(?:android|ai|tech|phone|samsung|galaxy|pixel|google|apple|iphone|app|software|chip|laptop|gaming|game)\b""").containsMatchIn(l)
        val wantsSports = Regex("""\b(?:cricket|ipl|sport|sports|football|match|world cup|fifa|tennis|f1)\b""").containsMatchIn(l)
        val wantsSpace = Regex("""\b(?:space|nasa|isro|rocket|mars|moon|science|astronomy|orbit)\b""").containsMatchIn(l)

        if (wantsTech || l.isBlank()) {
            feeds.add("Gadgets 360" to "https://feeds.feedburner.com/gadgets360-latest")
            feeds.add("BBC Tech" to "https://feeds.bbci.co.uk/news/technology/rss.xml")
            feeds.add("Android Police" to "https://www.androidpolice.com/feed/")
            feeds.add("The Hindu Sci-Tech" to "https://www.thehindu.com/sci-tech/technology/feeder/default.rss")
            feeds.add("The Verge" to "https://www.theverge.com/rss/index.xml")
        }
        if (wantsSports) {
            feeds.add("ESPNcricinfo" to "https://www.espncricinfo.com/rss/content/story/feeds/0.xml")
        }
        if (wantsSpace) {
            feeds.add("NASA" to "https://www.nasa.gov/rss/dyn/breaking_news.rss")
        }
        if (region == "IN" || l.isBlank()) {
            feeds.add("NDTV Top Stories" to "https://feeds.feedburner.com/ndtvnews-top-stories")
        }
        feeds.add("BBC World" to "https://feeds.bbci.co.uk/news/world/rss.xml")
        return feeds.distinctBy { it.second }
    }

    /**
     * Fetches live news headlines tailored to the user's own context!
     * Uses verified rich RSS feeds (real thumbnails + real preview summaries + direct publisher URLs),
     * optionally blended with Bing News RSS (only when Bing returns actual XML, never HTML!).
     */
    suspend fun fetchTopNews(context: Context, topic: String = "", limit: Int = 14): List<FeedItem> =
        withContext(Dispatchers.IO) {
            val region = getNewsRegion(context).ifBlank { "US" }
            val effectiveQuery = buildPersonalizedNewsQuery(context, topic)
            val keywords = extractKeywords(effectiveQuery)
            val pool = mutableListOf<FeedItem>()

            // 1) Try Bing News RSS for single concise keyword (skip complex OR queries which return HTML!)
            val singleBingTopic = keywords.firstOrNull() ?: ""
            if (singleBingTopic.isNotBlank()) {
                val enc = URLEncoder.encode(singleBingTopic, "UTF-8")
                pool.addAll(
                    parseRssFeed(
                        "https://www.bing.com/news/search?q=$enc&format=rss&cc=$region",
                        defaultSource = "News",
                        limit = 8
                    )
                )
            }

            // 2) Pull rich multi-source RSS feeds with REAL thumbnails + REAL summaries!
            val richFeeds = selectRichFeedsForContext(context, effectiveQuery)
            for ((srcName, feedUrl) in richFeeds.take(4)) {
                pool.addAll(parseRssFeed(feedUrl, defaultSource = srcName, limit = 12))
                if (pool.size >= limit * 3) break
            }

            // 3) Rank items matching user's context keywords & having real thumbnails/summaries first!
            val ranked = pool
                .filter { it.title.isNotBlank() && it.url.isNotBlank() }
                .distinctBy { it.title.lowercase(Locale.US).take(48) }
                .sortedByDescending { item ->
                    val hay = "${item.title} ${item.summary} ${item.source}".lowercase(Locale.US)
                    var score = 0
                    for (kw in keywords) {
                        if (hay.contains(kw)) score += 12
                    }
                    if (item.thumbnailUrl.isNotBlank()) score += 8
                    if (item.summary.length >= 40) score += 6
                    score
                }

            if (ranked.isNotEmpty()) return@withContext ranked.take(limit)

            // 4) Last resort fallback: Google News RSS
            val urlStr = if (effectiveQuery.isBlank()) {
                "https://news.google.com/rss?hl=en-$region&gl=$region&ceid=$region:en"
            } else {
                val q = URLEncoder.encode(effectiveQuery, "UTF-8")
                "https://news.google.com/rss/search?q=$q&hl=en-$region&gl=$region&ceid=$region:en"
            }
            parseRssFeed(urlStr, defaultSource = "Google News", limit = limit)
        }

    /** Recommends more articles relevant to a given headline/topic, excluding the current article. */
    suspend fun fetchRelatedNews(context: Context, article: FeedItem, limit: Int = 5): List<FeedItem> =
        withContext(Dispatchers.IO) {
            val kws = extractKeywords("${article.title} ${article.source}").take(3)
            val query = kws.joinToString(" ").ifBlank { article.source }
            val candidates = fetchTopNews(context, query, limit = limit + 8)
            val normCurTitle = article.title.lowercase(Locale.US).take(40)
            candidates.filter { cand ->
                cand.url != article.url &&
                    cand.title.lowercase(Locale.US).take(40) != normCurTitle
            }.take(limit)
        }

    /** Extracts a YouTube URL from arbitrary Android Share text (handles channel links, videos, Shorts, youtu.be). */
    fun extractYouTubeUrl(sharedText: String): String? {
        val m = Regex("""https?://(?:www\.|m\.)?(?:youtube\.com|youtu\.be)/[^\s]+""").find(sharedText)
            ?: return null
        return m.value.trimEnd('.', ',', ';', ')', ']')
    }

    /**
     * Resolves a shared YouTube channel URL, video URL, @handle, or UC... ID into a clean saved entry.
     * Returns Pair(displayLabel, success).
     */
    suspend fun addSharedYouTubeLink(context: Context, rawText: String): Pair<Boolean, String> =
        withContext(Dispatchers.IO) {
            val url = extractYouTubeUrl(rawText) ?: rawText.trim()
            if (url.isBlank()) return@withContext false to "No YouTube link found in shared text"
            val resolved = resolveChannelIdDetailed(context, url)
            val cid = resolved.first
            if (cid != null) {
                val label = resolved.second?.ifBlank { cid } ?: cid
                val saveToken = extractCleanHandle(url) ?: cid
                appendChannel(context, saveToken)
                val key = PREF_YT_CACHE_PREFIX + saveToken.lowercase(Locale.US).replace(Regex("""[^a-z0-9_@-]"""), "_")
                context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
                    .edit().putString(key, cid).apply()
                true to "Added YouTube channel: $label"
            } else {
                val fallback = extractCleanHandle(url) ?: url
                false to "Couldn't resolve YouTube channel ($fallback): ${resolved.third ?: "network/page mismatch"}"
            }
        }

    private fun extractCleanHandle(url: String): String? {
        Regex("""youtube\.com/(@[a-zA-Z0-9._-]+)""").find(url)?.let { return it.groupValues[1] }
        Regex("""channel/(UC[a-zA-Z0-9_-]{16,})""").find(url)?.let { return it.groupValues[1] }
        return null
    }

    /**
     * Fetches latest videos from user's YouTube subscriptions.
     * Supports plain @handles, full channel URLs, video URLs (auto-mapped to channel!), OR UC... IDs.
     */
    suspend fun fetchYouTubeSubscriptions(context: Context, limitPerChannel: Int = 8): List<FeedItem> =
        withContext(Dispatchers.IO) {
            fetchYouTubeFeedDetailed(context, YouTubeFeedKind.VIDEOS, limitPerChannel).first
        }

    suspend fun fetchYouTubeSubscriptionsDetailed(
        context: Context,
        limitPerChannel: Int = 12
    ): Pair<List<FeedItem>, List<String>> =
        fetchYouTubeFeedDetailed(context, YouTubeFeedKind.VIDEOS, limitPerChannel)

    /**
     * Fetches strictly long-form Videos (`UULF...` playlist) OR Shorts (`UUSH...` playlist)
     * for every saved channel, with graceful fallback to filtering `channel_id=UC...`.
     */
    suspend fun fetchYouTubeFeedDetailed(
        context: Context,
        kind: YouTubeFeedKind,
        limitPerChannel: Int = 15
    ): Pair<List<FeedItem>, List<String>> = withContext(Dispatchers.IO) {
        val rawChannels = getSavedChannels(context)
        val entries = rawChannels.split(',', '\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(12)
        if (entries.isEmpty()) return@withContext emptyList<FeedItem>() to listOf("No channels added yet.")
        val all = mutableListOf<FeedItem>()
        val errors = mutableListOf<String>()
        for (entry in entries) {
            val (cid, _, err) = resolveChannelIdDetailed(context, entry)
            if (cid == null) {
                errors.add("$entry: ${err ?: "channel ID not found"}")
                continue
            }
            val playlistPrefix = if (kind == YouTubeFeedKind.SHORTS) "UUSH" else "UULF"
            val playlistId = if (cid.startsWith("UC")) playlistPrefix + cid.removePrefix("UC") else ""
            var items = if (playlistId.isNotBlank()) {
                parseAtomFeed("https://www.youtube.com/feeds/videos.xml?playlist_id=$playlistId", limitPerChannel)
            } else emptyList()

            if (items.isEmpty()) {
                val general = parseAtomFeed("https://www.youtube.com/feeds/videos.xml?channel_id=$cid", 15)
                items = if (kind == YouTubeFeedKind.SHORTS) {
                    general.filter { it.isShort }
                } else {
                    general.filter { !it.isShort }
                }
            }
            if (items.isEmpty()) {
                errors.add("$entry: no ${kind.label.lowercase(Locale.US)} found yet")
            } else {
                all.addAll(
                    items.map {
                        it.copy(
                            isVideo = true,
                            isShort = kind == YouTubeFeedKind.SHORTS || it.isShort
                        )
                    }
                )
            }
        }
        all.distinctBy { it.url }.sortedByDescending { it.published }.take(60) to errors
    }

    /** Returns Triple(channelId, channelDisplayName, errorMessage). */
    private fun resolveChannelIdDetailed(context: Context, rawEntry: String): Triple<String?, String?, String?> {
        val entry = rawEntry.trim()
        if (entry.startsWith("UC") && entry.length >= 16) return Triple(entry, entry, null)
        Regex("""channel/(UC[a-zA-Z0-9_-]{16,})""").find(entry)?.let {
            return Triple(it.groupValues[1], it.groupValues[1], null)
        }

        val cleanEntry = entry.substringBefore('?')
        val key = PREF_YT_CACHE_PREFIX + cleanEntry.lowercase(Locale.US).replace(Regex("""[^a-z0-9_@-]"""), "_")
        val prefs = context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
        prefs.getString(key, null)?.takeIf { it.startsWith("UC") }?.let {
            return Triple(it, extractCleanHandle(entry) ?: entry, null)
        }

        // If user shared/pasted a VIDEO / SHORT URL, resolve its owner via fast YouTube oEmbed first!
        val isVideoUrl = Regex("""(?:youtu\.be/|youtube\.com/(?:watch\?|shorts/|live/))""").containsMatchIn(entry)
        var targetPageUrl = when {
            entry.startsWith("http://") || entry.startsWith("https://") -> entry
            entry.startsWith("@") -> "https://www.youtube.com/$entry"
            else -> "https://www.youtube.com/@$entry"
        }
        var oembedAuthorName: String? = null
        if (isVideoUrl) {
            val oembed = fetchOembedAuthor(entry)
            if (oembed != null) {
                oembedAuthorName = oembed.first
                targetPageUrl = oembed.second
                Regex("""channel/(UC[a-zA-Z0-9_-]{16,})""").find(targetPageUrl)?.let {
                    val cid = it.groupValues[1]
                    prefs.edit().putString(key, cid).apply()
                    return Triple(cid, oembedAuthorName, null)
                }
            }
        }

        // Properly stream-read up to 1.2 MB of HTML (old single r.read() truncated after 1 TCP packet!)
        // and stop as soon as we spot externalId / canonical / channelId!
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(targetPageUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 7000
                readTimeout = 10000
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36")
                setRequestProperty("Accept-Language", "en-US,en;q=0.9")
                setRequestProperty("Cookie", "SOCS=CAI; CONSENT=YES+cb")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                return Triple(null, null, "HTTP $code")
            }
            val cidPatterns = listOf(
                Regex("\"externalId\"\\s*:\\s*\"(UC[a-zA-Z0-9_-]{20,28})\""),
                Regex("itemprop=\"channelId\"\\s+content=\"(UC[a-zA-Z0-9_-]{20,28})\""),
                Regex("youtube\\.com/channel/(UC[a-zA-Z0-9_-]{20,28})"),
                Regex("channel_id=(UC[a-zA-Z0-9_-]{20,28})"),
                Regex("\"browseId\"\\s*:\\s*\"(UC[a-zA-Z0-9_-]{20,28})\"")
            )
            var foundCid: String? = null
            var foundName: String? = oembedAuthorName
            val sb = StringBuilder()
            val buf = CharArray(8192)
            var totalRead = 0
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { r ->
                while (totalRead < 1_200_000) {
                    val n = r.read(buf)
                    if (n <= 0) break
                    sb.append(buf, 0, n)
                    totalRead += n
                    // Check every ~32KB so we stop early the instant we find the channel ID!
                    if (totalRead % 32768 < 8192 || totalRead >= 1_200_000) {
                        val text = sb.toString()
                        for (pat in cidPatterns) {
                            val m = pat.find(text)
                            if (m != null) {
                                foundCid = m.groupValues[1]
                                break
                            }
                        }
                        if (foundName == null) {
                            foundName = Regex("<meta\\s+property=\"og:title\"\\s+content=\"([^\"]{1,60})\"").find(text)?.groupValues?.get(1)
                        }
                        if (foundCid != null) break
                    }
                }
            }
            // Final pass on full accumulated buffer
            if (foundCid == null) {
                val text = sb.toString()
                for (pat in cidPatterns) {
                    val m = pat.find(text)
                    if (m != null) {
                        foundCid = m.groupValues[1]
                        break
                    }
                }
            }
            if (foundCid != null) {
                prefs.edit().putString(key, foundCid).apply()
                Triple(foundCid, foundName ?: extractCleanHandle(entry) ?: entry, null)
            } else {
                Triple(null, null, "ID not found in page (${totalRead / 1024}KB read)")
            }
        } catch (e: Exception) {
            Log.w(TAG, "Handle resolution failed for '$entry': ${e.message}")
            Triple(null, null, e.message ?: e.javaClass.simpleName)
        } finally {
            conn?.disconnect()
        }
    }

    /** Uses YouTube's lightweight JSON oEmbed API to turn any shared video URL into (authorName, authorUrl). */
    private fun fetchOembedAuthor(videoUrl: String): Pair<String, String>? {
        var conn: HttpURLConnection? = null
        return try {
            val enc = URLEncoder.encode(videoUrl, "UTF-8")
            conn = (URL("https://www.youtube.com/oembed?url=$enc&format=json").openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 6000
                setRequestProperty("User-Agent", "GalaxyAgent-Android/1.0")
            }
            if (conn.responseCode !in 200..299) return null
            val obj = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            val authorName = obj.optString("author_name", "").trim()
            val authorUrl = obj.optString("author_url", "").trim()
            if (authorUrl.isNotBlank()) authorName.ifBlank { authorUrl } to authorUrl else null
        } catch (e: Exception) {
            Log.w(TAG, "oEmbed lookup failed for '$videoUrl': ${e.message}")
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun extractVideoId(url: String): String {
        Regex("""[?&]v=([A-Za-z0-9_-]{11})""").find(url)?.let { return it.groupValues[1] }
        Regex("""youtu\.be/([A-Za-z0-9_-]{11})""").find(url)?.let { return it.groupValues[1] }
        Regex("""/shorts/([A-Za-z0-9_-]{11})""").find(url)?.let { return it.groupValues[1] }
        return ""
    }

    private fun normalizeNewsUrl(rawLink: String): String {
        val clean = rawLink.trim()
        if (clean.contains("bing.com/news/apiclick", ignoreCase = true)) {
            Regex("""[?&]url=([^&]+)""").find(clean)?.groupValues?.get(1)?.let { enc ->
                val decoded = runCatching { URLDecoder.decode(enc, "UTF-8") }.getOrNull().orEmpty()
                if (decoded.startsWith("http://") || decoded.startsWith("https://")) return decoded
            }
        }
        return clean
    }

    private fun normalizeThumbUrl(raw: String): String {
        var clean = raw.replace("&amp;", "&").trim()
        if (clean.isBlank()) return ""
        if (clean.startsWith("http://")) clean = "https://" + clean.removePrefix("http://")
        if (!clean.startsWith("https://")) return ""
        if (clean.contains("bing.com/th", ignoreCase = true) && !clean.contains("&w=")) {
            clean += "&w=480&h=270&c=14"
        }
        return clean
    }

    private fun stripHtml(raw: String): String {
        if (raw.isBlank()) return ""
        return runCatching {
            Html.fromHtml(raw, Html.FROM_HTML_MODE_COMPACT).toString()
        }.getOrElse {
            raw.replace(Regex("""<[^>]+>"""), " ")
        }.replace(Regex("""\s+"""), " ").trim()
    }

    private fun parseRssFeed(urlStr: String, defaultSource: String, limit: Int): List<FeedItem> {
        var conn: HttpURLConnection? = null
        val out = mutableListOf<FeedItem>()
        try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 7000
                readTimeout = 8000
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14; Mobile) GalaxyAgent/1.0")
                setRequestProperty("Accept", "application/rss+xml,application/atom+xml,application/xml,text/xml;q=0.9")
            }
            if (conn.responseCode !in 200..299) return emptyList()
            val ct = conn.contentType.orEmpty().lowercase(Locale.US)
            // Bing News occasionally returns text/html for multi-word queries — skip immediately!
            if (ct.contains("text/html")) return emptyList()
            val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }
            val parser = factory.newPullParser()
            parser.setInput(conn.inputStream, "UTF-8")
            var event = parser.eventType
            var inItem = false
            var title = ""
            var link = ""
            var source = ""
            var pub = ""
            var desc = ""
            var extraBody = ""
            var thumb = ""
            var imageText = ""
            var tag = ""
            while (event != XmlPullParser.END_DOCUMENT && out.size < limit) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        tag = parser.name.orEmpty().substringAfter(':').lowercase(Locale.US)
                        if (tag == "item" || tag == "entry") {
                            inItem = true; title = ""; link = ""; source = ""; pub = ""; desc = ""; extraBody = ""; thumb = ""; imageText = ""
                        } else if (inItem) {
                            when (tag) {
                                "link" -> {
                                    val rel = parser.getAttributeValue(null, "rel").orEmpty()
                                    val href = parser.getAttributeValue(null, "href").orEmpty()
                                    if (href.isNotBlank() && (rel.isBlank() || rel == "alternate" || link.isBlank())) {
                                        link = href
                                    }
                                }
                                "thumbnail" -> {
                                    val u = parser.getAttributeValue(null, "url").orEmpty()
                                    if (u.isNotBlank() && thumb.isBlank()) thumb = u
                                }
                                "content" -> {
                                    val u = parser.getAttributeValue(null, "url").orEmpty()
                                    val medium = parser.getAttributeValue(null, "medium").orEmpty()
                                    val type = parser.getAttributeValue(null, "type").orEmpty()
                                    val looksLikeImg = medium.equals("image", ignoreCase = true) ||
                                        type.startsWith("image/", ignoreCase = true) ||
                                        Regex("""\.(?:jpe?g|png|webp)(?:\?|$)""", RegexOption.IGNORE_CASE).containsMatchIn(u)
                                    if (looksLikeImg && u.isNotBlank() && thumb.isBlank()) thumb = u
                                }
                                "enclosure" -> {
                                    val u = parser.getAttributeValue(null, "url").orEmpty()
                                    val type = parser.getAttributeValue(null, "type").orEmpty()
                                    if (type.startsWith("image/", ignoreCase = true) && u.isNotBlank() && thumb.isBlank()) {
                                        thumb = u
                                    }
                                }
                            }
                        }
                    }
                    XmlPullParser.TEXT -> if (inItem) {
                        val rawTxt = parser.text.orEmpty()
                        if (rawTxt.isNotEmpty()) when (tag) {
                            "title" -> title += rawTxt
                            "link" -> if (rawTxt.isNotBlank()) link += rawTxt
                            "source" -> source += rawTxt
                            "pubdate", "published", "updated" -> if (pub.isBlank()) pub += rawTxt
                            "description", "summary" -> desc += rawTxt
                            "encoded", "content" -> extraBody += rawTxt
                            "image" -> imageText += rawTxt
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        val endTag = parser.name.orEmpty().substringAfter(':').lowercase(Locale.US)
                        if ((endTag == "item" || endTag == "entry") && inItem) {
                            inItem = false
                            val rawTitle = stripHtml(title)
                            if (rawTitle.isNotBlank()) {
                                val srcRaw = source.trim()
                                val cleanTitle = if (srcRaw.isNotBlank() && rawTitle.endsWith(" - $srcRaw")) {
                                    rawTitle.removeSuffix(" - $srcRaw").trim()
                                } else if (defaultSource == "Google News" || defaultSource == "News") {
                                    rawTitle.substringBeforeLast(" - ").trim().ifBlank { rawTitle }
                                } else {
                                    rawTitle
                                }
                                val src = srcRaw.ifBlank {
                                    if (defaultSource == "Google News") rawTitle.substringAfterLast(" - ", defaultSource)
                                    else defaultSource
                                }
                                val combinedHtml = "$desc\n$extraBody"
                                if (thumb.isBlank()) thumb = imageText.trim()
                                if (thumb.isBlank() && combinedHtml.isNotBlank()) {
                                    Regex("""<img[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                                        .find(combinedHtml)?.groupValues?.get(1)?.let { thumb = it }
                                }
                                val bestRawSummary = listOf(desc, extraBody)
                                    .map { stripHtml(it) }
                                    .filter { s ->
                                        s.length >= 25 &&
                                            !s.equals(cleanTitle, ignoreCase = true) &&
                                            !(s.startsWith(cleanTitle, ignoreCase = true) && s.length < cleanTitle.length + src.length + 14)
                                    }
                                    .maxByOrNull { it.length }
                                    .orEmpty()
                                out.add(
                                    FeedItem(
                                        title = cleanTitle,
                                        source = src.take(28),
                                        url = normalizeNewsUrl(link),
                                        published = pub.trim().take(22),
                                        thumbnailUrl = normalizeThumbUrl(thumb),
                                        summary = bestRawSummary.take(400),
                                        isVideo = false,
                                        isShort = false
                                    )
                                )
                            }
                        }
                        tag = ""
                    }
                }
                event = parser.next()
            }
        } catch (e: Exception) {
            Log.w(TAG, "RSS parse failed ($urlStr): ${e.message}")
        } finally {
            conn?.disconnect()
        }
        return out
    }

    private fun parseAtomFeed(urlStr: String, limit: Int): List<FeedItem> {
        var conn: HttpURLConnection? = null
        val out = mutableListOf<FeedItem>()
        try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 9000
                readTimeout = 9000
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14; Mobile) GalaxyAgent/1.0")
            }
            if (conn.responseCode !in 200..299) {
                Log.w(TAG, "YouTube Atom HTTP ${conn.responseCode} for $urlStr")
                return emptyList()
            }
            val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }
            val parser = factory.newPullParser()
            parser.setInput(conn.inputStream, "UTF-8")
            var event = parser.eventType
            var inEntry = false
            var channelName = "YouTube"
            var title = ""
            var link = ""
            var pub = ""
            var videoId = ""
            var thumb = ""
            var desc = ""
            var tag = ""
            while (event != XmlPullParser.END_DOCUMENT && out.size < limit) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        tag = parser.name.orEmpty().substringAfter(':')
                        if (tag == "entry") {
                            inEntry = true; title = ""; link = ""; pub = ""; videoId = ""; thumb = ""; desc = ""
                        } else if (inEntry && tag == "link") {
                            val rel = parser.getAttributeValue(null, "rel").orEmpty()
                            val href = parser.getAttributeValue(null, "href").orEmpty()
                            if (href.isNotBlank() && (rel.isBlank() || rel == "alternate" || link.isBlank())) {
                                link = href
                            }
                        } else if (inEntry && tag == "thumbnail") {
                            val u = parser.getAttributeValue(null, "url").orEmpty()
                            if (u.isNotBlank()) thumb = u
                        }
                    }
                    XmlPullParser.TEXT -> {
                        val rawTxt = parser.text.orEmpty()
                        val txt = rawTxt.trim()
                        if (txt.isNotEmpty()) {
                            if (!inEntry && tag == "title") channelName = txt
                            else if (inEntry) when (tag) {
                                "title" -> title += rawTxt
                                "published" -> pub += txt
                                "name" -> channelName = txt
                                "videoId" -> videoId += txt
                                "description" -> desc += rawTxt
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        val endTag = parser.name.orEmpty().substringAfter(':')
                        if (endTag == "entry" && inEntry) {
                            inEntry = false
                            val cleanTitle = title.trim()
                            if (cleanTitle.isNotBlank()) {
                                val finalVidId = videoId.trim().ifBlank { extractVideoId(link) }
                                val finalLink = link.trim().ifBlank {
                                    if (finalVidId.isNotBlank()) "https://www.youtube.com/watch?v=$finalVidId" else ""
                                }
                                val finalThumb = normalizeThumbUrl(thumb).ifBlank {
                                    if (finalVidId.isNotBlank()) "https://i.ytimg.com/vi/$finalVidId/hqdefault.jpg" else ""
                                }
                                val cleanSummary = desc.replace(Regex("""\s+"""), " ").trim().take(280)
                                val shortDetected = finalLink.contains("/shorts/", ignoreCase = true) ||
                                    cleanTitle.contains("#short", ignoreCase = true)
                                out.add(
                                    FeedItem(
                                        title = cleanTitle,
                                        source = channelName.trim().take(28),
                                        url = finalLink,
                                        published = pub.trim().take(10),
                                        thumbnailUrl = finalThumb,
                                        summary = cleanSummary,
                                        isVideo = true,
                                        isShort = shortDetected
                                    )
                                )
                            }
                        }
                        tag = ""
                    }
                }
                event = parser.next()
            }
        } catch (e: Exception) {
            Log.w(TAG, "YouTube Atom parse failed: ${e.message}")
        } finally {
            conn?.disconnect()
        }
        return out
    }
}
