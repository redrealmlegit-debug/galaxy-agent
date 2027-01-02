package com.realm.galaxyagent

import android.accounts.AccountManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import java.net.HttpURLConnection
import java.net.URL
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
    val published: String = ""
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
    private const val PREF_YT_CACHE_PREFIX = "yt_handle_cache_"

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

    /** Fetches live Google News / Discover headlines tailored to the user's own context! */
    suspend fun fetchTopNews(context: Context, topic: String = "", limit: Int = 8): List<FeedItem> =
        withContext(Dispatchers.IO) {
            val region = getNewsRegion(context).ifBlank { "US" }
            val effectiveQuery = buildPersonalizedNewsQuery(context, topic)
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

    private fun parseRssFeed(urlStr: String, defaultSource: String, limit: Int): List<FeedItem> {
        var conn: HttpURLConnection? = null
        val out = mutableListOf<FeedItem>()
        try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 9000
                readTimeout = 9000
                setRequestProperty("User-Agent", "GalaxyAgent-Android/1.0")
            }
            if (conn.responseCode !in 200..299) return emptyList()
            val factory = XmlPullParserFactory.newInstance()
            val parser = factory.newPullParser()
            parser.setInput(conn.inputStream, "UTF-8")
            var event = parser.eventType
            var inItem = false
            var title = ""
            var link = ""
            var source = ""
            var pub = ""
            var tag = ""
            while (event != XmlPullParser.END_DOCUMENT && out.size < limit) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        tag = parser.name.orEmpty()
                        if (tag == "item") {
                            inItem = true; title = ""; link = ""; source = ""; pub = ""
                        }
                    }
                    XmlPullParser.TEXT -> if (inItem) {
                        val txt = parser.text.orEmpty().trim()
                        if (txt.isNotEmpty()) when (tag) {
                            "title" -> title += txt
                            "link" -> link += txt
                            "source" -> source += txt
                            "pubDate" -> pub += txt
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        if (parser.name == "item" && inItem) {
                            inItem = false
                            if (title.isNotBlank()) {
                                val cleanTitle = title.substringBeforeLast(" - ").trim().ifBlank { title }
                                val src = source.ifBlank { title.substringAfterLast(" - ", defaultSource) }
                                out.add(FeedItem(cleanTitle, src.take(28), link.trim(), pub.take(22)))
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
            var tag = ""
            while (event != XmlPullParser.END_DOCUMENT && out.size < limit) {
                when (event) {
                    XmlPullParser.START_TAG -> {
                        tag = parser.name.orEmpty().substringAfter(':')
                        if (tag == "entry") {
                            inEntry = true; title = ""; link = ""; pub = ""
                        } else if (tag == "link" && inEntry) {
                            val href = parser.getAttributeValue(null, "href").orEmpty()
                            if (href.isNotBlank()) link = href
                        }
                    }
                    XmlPullParser.TEXT -> {
                        val txt = parser.text.orEmpty().trim()
                        if (txt.isNotEmpty()) {
                            if (!inEntry && tag == "title") channelName = txt
                            else if (inEntry) when (tag) {
                                "title" -> title += txt
                                "published" -> pub += txt
                                "name" -> channelName = txt
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        val endTag = parser.name.orEmpty().substringAfter(':')
                        if (endTag == "entry" && inEntry) {
                            inEntry = false
                            if (title.isNotBlank()) {
                                out.add(FeedItem(title.trim(), channelName.take(28), link.trim(), pub.take(10)))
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
