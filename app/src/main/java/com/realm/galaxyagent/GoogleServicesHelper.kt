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

    /** Fetches live Google News / Discover headlines directly via public RSS (zero browser needed!). */
    suspend fun fetchTopNews(context: Context, topic: String = "", limit: Int = 8): List<FeedItem> =
        withContext(Dispatchers.IO) {
            val region = getNewsRegion(context).ifBlank { "US" }
            val urlStr = if (topic.isBlank()) {
                "https://news.google.com/rss?hl=en-$region&gl=$region&ceid=$region:en"
            } else {
                val q = URLEncoder.encode(topic.trim(), "UTF-8")
                "https://news.google.com/rss/search?q=$q&hl=en-$region&gl=$region&ceid=$region:en"
            }
            parseRssFeed(urlStr, defaultSource = "Google News", limit = limit)
        }

    /**
     * Fetches latest videos from user's configured YouTube subscriptions.
     * Supports comma-separated channel IDs (e.g. UC...) via zero-key YouTube Atom RSS!
     */
    suspend fun fetchYouTubeSubscriptions(context: Context, limitPerChannel: Int = 3): List<FeedItem> =
        withContext(Dispatchers.IO) {
            val rawChannels = getSavedChannels(context)
            val ids = rawChannels.split(',', '\n', ' ')
                .map { it.trim() }
                .filter { it.startsWith("UC") && it.length >= 16 }
                .distinct()
                .take(10)
            if (ids.isEmpty()) return@withContext emptyList()
            val all = mutableListOf<FeedItem>()
            for (id in ids) {
                val feedUrl = "https://www.youtube.com/feeds/videos.xml?channel_id=$id"
                all.addAll(parseAtomFeed(feedUrl, limitPerChannel))
            }
            all.sortedByDescending { it.published }.take(15)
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
