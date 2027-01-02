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
            isMicroG = appLabel.contains("microg") || appLabel.contains("vanced") || appLabel.contains("revanced") ||
                runCatching { pm.getPackageInfo("app.revanced.android.gms", 0); true }.getOrDefault(false) ||
                runCatching { pm.getPackageInfo("org.microg.gms.droidguard", 0); true }.getOrDefault(false)
        }.onFailure {
            if (runCatching { context.packageManager.getPackageInfo("app.revanced.android.gms", 0); true }.getOrDefault(false)) {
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
            arrayOf("com.google", "app.revanced.android.gms"),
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

    /**
     * Fetches latest videos from user's YouTube subscriptions.
     * Supports plain @handles (e.g. @MKBHD), full channel URLs, OR raw UC... channel IDs!
     */
    suspend fun fetchYouTubeSubscriptions(context: Context, limitPerChannel: Int = 3): List<FeedItem> =
        withContext(Dispatchers.IO) {
            val rawChannels = getSavedChannels(context)
            val entries = rawChannels.split(',', '\n')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .take(10)
            if (entries.isEmpty()) return@withContext emptyList()
            val all = mutableListOf<FeedItem>()
            for (entry in entries) {
                val cid = resolveChannelId(context, entry) ?: continue
                val feedUrl = "https://www.youtube.com/feeds/videos.xml?channel_id=$cid"
                all.addAll(parseAtomFeed(feedUrl, limitPerChannel))
            }
            all.sortedByDescending { it.published }.take(15)
        }

    /** Resolves @MKBHD / https://youtube.com/@MKBHD / https://youtube.com/channel/UC... -> UC... ID (cached!). */
    private fun resolveChannelId(context: Context, rawEntry: String): String? {
        val entry = rawEntry.trim()
        if (entry.startsWith("UC") && entry.length >= 16) return entry
        Regex("""channel/(UC[a-zA-Z0-9_-]{16,})""").find(entry)?.let { return it.groupValues[1] }

        val key = PREF_YT_CACHE_PREFIX + entry.lowercase(Locale.US).replace(Regex("""[^a-z0-9_@-]"""), "_")
        val prefs = context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
        prefs.getString(key, null)?.takeIf { it.startsWith("UC") }?.let { return it }

        val pageUrl = when {
            entry.startsWith("http://") || entry.startsWith("https://") -> entry
            entry.startsWith("@") -> "https://www.youtube.com/$entry"
            else -> "https://www.youtube.com/@$entry"
        }
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(pageUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 6000
                readTimeout = 7000
                setRequestProperty("User-Agent", "Mozilla/5.0 (Android 14; Mobile) AppleWebKit/537.36 Chrome/124.0 Safari/537.36")
            }
            if (conn.responseCode !in 200..299) return null
            val html = conn.inputStream.bufferedReader().use { r ->
                val buf = CharArray(120_000)
                val read = r.read(buf)
                if (read > 0) String(buf, 0, read) else ""
            }
            val match = Regex("\"externalId\"\\s*:\\s*\"(UC[a-zA-Z0-9_-]{16,})\"").find(html)
                ?: Regex("channel_id=(UC[a-zA-Z0-9_-]{16,})").find(html)
                ?: Regex("\"browseId\"\\s*:\\s*\"(UC[a-zA-Z0-9_-]{16,})\"").find(html)
            val cid = match?.groupValues?.get(1)
            if (cid != null) prefs.edit().putString(key, cid).apply()
            cid
        } catch (e: Exception) {
            Log.w(TAG, "Handle resolution failed for '$entry': ${e.message}")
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
                connectTimeout = 9000
                readTimeout = 9000
                setRequestProperty("User-Agent", "GalaxyAgent-Android/1.0")
            }
            if (conn.responseCode !in 200..299) return emptyList()
            val factory = XmlPullParserFactory.newInstance()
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
                        tag = parser.name.orEmpty()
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
                        if (parser.name == "entry" && inEntry) {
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
