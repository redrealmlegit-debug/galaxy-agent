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

data class FeedItem(
    val title: String,
    val source: String,
    val url: String,
    val published: String = "",
    val thumbnailUrl: String = "",
    val summary: String = "",
    val isVideo: Boolean = false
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
    private const val PREF_YT_CACHE_PREFIX = "yt_handle_cache_"

    private val thumbCache = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val ogImageCache = object : LruCache<String, String>(60) {}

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

    /** Loads and caches a downsampled thumbnail bitmap on Dispatchers.IO. */
    suspend fun loadThumbnail(url: String): Bitmap? = withContext(Dispatchers.IO) {
        val clean = url.trim().let {
            if (it.startsWith("http://")) "https://" + it.removePrefix("http://") else it
        }
        if (!clean.startsWith("https://")) return@withContext null
        thumbCache.get(clean)?.let { return@withContext it }
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(clean).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 5000
                readTimeout = 6000
                setRequestProperty("User-Agent", "Mozilla/5.0 (Android 14; Mobile) GalaxyAgent/1.0")
            }
            if (conn.responseCode !in 200..299) return@withContext null
            val bytes = conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var total = 0
                while (total < 3_500_000) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    total += n
                }
                out.toByteArray()
            }
            if (bytes.isEmpty()) return@withContext null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null
            var sample = 1
            val maxDim = 420
            while (bounds.outWidth / sample > maxDim * 2 || bounds.outHeight / sample > maxDim * 2) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return@withContext null
            thumbCache.put(clean, bmp)
            bmp
        } catch (e: Exception) {
            Log.w(TAG, "Thumbnail load failed ($clean): ${e.message}")
            null
        } finally {
            conn?.disconnect()
        }
    }

    /** Best-effort og:image / twitter:image lookup for articles whose RSS lacked an inline thumbnail. */
    suspend fun resolveArticleOgImage(articleUrl: String): String = withContext(Dispatchers.IO) {
        val clean = articleUrl.trim()
        if (!clean.startsWith("http://") && !clean.startsWith("https://")) return@withContext ""
        if (clean.contains("news.google.com/rss/articles", ignoreCase = true)) return@withContext ""
        ogImageCache.get(clean)?.let { return@withContext it }
        var conn: HttpURLConnection? = null
        var found = ""
        try {
            conn = (URL(clean).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 4000
                readTimeout = 4500
                setRequestProperty("User-Agent", "Mozilla/5.0 (Android 14; Mobile) GalaxyAgent/1.0")
            }
            if (conn.responseCode in 200..299) {
                val html = conn.inputStream.bufferedReader().use { reader ->
                    val sb = StringBuilder()
                    val buf = CharArray(8192)
                    while (sb.length < 120_000) {
                        val n = reader.read(buf)
                        if (n <= 0) break
                        sb.append(buf, 0, n)
                        if (sb.contains("</head>", ignoreCase = true)) break
                    }
                    sb.toString()
                }
                val m = Regex(
                    """<meta[^>]+(?:property|name)=["'](?:og:image|twitter:image)["'][^>]+content=["']([^"']+)["']""",
                    RegexOption.IGNORE_CASE
                ).find(html) ?: Regex(
                    """<meta[^>]+content=["']([^"']+)["'][^>]+(?:property|name)=["'](?:og:image|twitter:image)["']""",
                    RegexOption.IGNORE_CASE
                ).find(html)
                val raw = m?.groupValues?.get(1)?.trim().orEmpty()
                if (raw.startsWith("http") &&
                    !raw.contains("news.google", ignoreCase = true) &&
                    !raw.contains("gstatic.com/gnews", ignoreCase = true)
                ) {
                    found = raw
                }
            }
        } catch (_: Exception) {
            // Leave blank so UI shows clean fallback badge
        } finally {
            conn?.disconnect()
        }
        ogImageCache.put(clean, found)
        found
    }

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

    /**
     * Fetches live news headlines tailored to the user's own context!
     * Prefers Bing News RSS because it includes real thumbnails, article summaries, and direct publisher URLs;
     * falls back to Google News RSS if Bing returns empty.
     */
    suspend fun fetchTopNews(context: Context, topic: String = "", limit: Int = 8): List<FeedItem> =
        withContext(Dispatchers.IO) {
            val region = getNewsRegion(context).ifBlank { "US" }
            val effectiveQuery = buildPersonalizedNewsQuery(context, topic)
            val bingQuery = effectiveQuery.replace(" OR ", " ").trim().ifBlank { "latest news" }
            val bingEncoded = URLEncoder.encode(bingQuery, "UTF-8")
            val bingItems = parseRssFeed(
                "https://www.bing.com/news/search?q=$bingEncoded&format=rss&cc=$region",
                defaultSource = "News",
                limit = limit
            )
            if (bingItems.isNotEmpty()) {
                val withThumbs = bingItems.count { it.thumbnailUrl.isNotBlank() }
                if (withThumbs > 0 || effectiveQuery.isNotBlank()) return@withContext bingItems
            }
            val urlStr = if (effectiveQuery.isBlank()) {
                "https://news.google.com/rss?hl=en-$region&gl=$region&ceid=$region:en"
            } else {
                val q = URLEncoder.encode(effectiveQuery, "UTF-8")
                "https://news.google.com/rss/search?q=$q&hl=en-$region&gl=$region&ceid=$region:en"
            }
            val items = parseRssFeed(urlStr, defaultSource = "Google News", limit = limit)
            if (items.isNotEmpty() || effectiveQuery.isBlank()) items
            else parseRssFeed("https://news.google.com/rss?hl=en-$region&gl=$region&ceid=$region:en", defaultSource = "Google News", limit = limit)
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
                // Also cache under saveToken so next fetch is instant (0 HTTP calls!).
                val key = PREF_YT_CACHE_PREFIX + saveToken.lowercase(Locale.US).replace(Regex("""[^a-z0-9_@-]"""), "_")
                context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
                    .edit().putString(key, cid).apply()
                true to "Added YouTube channel: $label"
            } else {
                // Save clean URL/handle anyway so user can see it & retry, and report exact reason!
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
    suspend fun fetchYouTubeSubscriptions(context: Context, limitPerChannel: Int = 3): List<FeedItem> =
        withContext(Dispatchers.IO) {
            fetchYouTubeSubscriptionsDetailed(context, limitPerChannel).first
        }

    suspend fun fetchYouTubeSubscriptionsDetailed(
        context: Context,
        limitPerChannel: Int = 3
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
            val feedUrl = "https://www.youtube.com/feeds/videos.xml?channel_id=$cid"
            val vids = parseAtomFeed(feedUrl, limitPerChannel)
            if (vids.isEmpty()) {
                errors.add("$entry ($cid): feed empty or blocked")
            } else {
                all.addAll(vids)
            }
        }
        all.sortedByDescending { it.published }.take(18) to errors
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
        var clean = raw.trim()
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
                connectTimeout = 9000
                readTimeout = 9000
                setRequestProperty("User-Agent", "Mozilla/5.0 (Android 14; Mobile) GalaxyAgent/1.0")
            }
            if (conn.responseCode !in 200..299) return emptyList()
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
            var thumb = ""
            var imageText = ""
            var tag = ""
            while (event != XmlPullParser.END_DOCUMENT && out.size < limit) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        tag = parser.name.orEmpty().substringAfter(':').lowercase(Locale.US)
                        if (tag == "item") {
                            inItem = true; title = ""; link = ""; source = ""; pub = ""; desc = ""; thumb = ""; imageText = ""
                        } else if (inItem) {
                            when (tag) {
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
                            "link" -> link += rawTxt
                            "source" -> source += rawTxt
                            "pubdate" -> pub += rawTxt
                            "description" -> desc += rawTxt
                            "image" -> imageText += rawTxt
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        val endTag = parser.name.orEmpty().substringAfter(':').lowercase(Locale.US)
                        if (endTag == "item" && inItem) {
                            inItem = false
                            val rawTitle = title.trim()
                            if (rawTitle.isNotBlank()) {
                                val srcRaw = source.trim()
                                val cleanTitle = if (srcRaw.isNotBlank() && rawTitle.endsWith(" - $srcRaw")) {
                                    rawTitle.removeSuffix(" - $srcRaw").trim()
                                } else {
                                    rawTitle.substringBeforeLast(" - ").trim().ifBlank { rawTitle }
                                }
                                val src = srcRaw.ifBlank { rawTitle.substringAfterLast(" - ", defaultSource) }
                                if (thumb.isBlank()) thumb = imageText.trim()
                                if (thumb.isBlank() && desc.isNotBlank()) {
                                    Regex("""<img[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                                        .find(desc)?.groupValues?.get(1)?.let { thumb = it }
                                }
                                val rawSummary = stripHtml(desc)
                                val summary = if (
                                    rawSummary.equals(cleanTitle, ignoreCase = true) ||
                                    (rawSummary.startsWith(cleanTitle, ignoreCase = true) && rawSummary.length < cleanTitle.length + src.length + 10)
                                ) "" else rawSummary.take(320)
                                out.add(
                                    FeedItem(
                                        title = cleanTitle,
                                        source = src.take(28),
                                        url = normalizeNewsUrl(link),
                                        published = pub.trim().take(22),
                                        thumbnailUrl = normalizeThumbUrl(thumb),
                                        summary = summary,
                                        isVideo = false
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
            Log.w(TAG, "RSS parse failed: ${e.message}")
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
                setRequestProperty("User-Agent", "Mozilla/5.0 (Android 14; Mobile) GalaxyAgent/1.0")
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
                                out.add(
                                    FeedItem(
                                        title = cleanTitle,
                                        source = channelName.trim().take(28),
                                        url = finalLink,
                                        published = pub.trim().take(10),
                                        thumbnailUrl = finalThumb,
                                        summary = cleanSummary,
                                        isVideo = true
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
