package com.realm.galaxyagent

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject

enum class ImageResolution(val label: String, val maxDimPx: Int) {
    P240("240p", 426),
    P360("360p", 640),
    P480("480p", 854),
    P720("720p", 1280),
    P1080("1080p", 1920),
    P1440("2K (1440p)", 2560),
    P2160("4K (2160p)", 3840),
    P4320("8K (4320p)", 7680)
}

data class FoundImage(
    val title: String,
    val subtitle: String,
    val accentColor: Int,
    val bitmap: Bitmap,
    val sourceUrl: String = "",
    val transparentFriendly: Boolean = false
)

/**
 * Free, zero-API-key universal picture finder using Wikipedia REST Summary + MediaWiki PageImages
 * + Wikimedia Commons with:
 * - Rendered PNG thumbnails for SVGs (fixes molecules like Benzene & brand logos!)
 * - Relevance review scoring (rejects human portraits for logo/molecule queries!)
 * - Network-aware Wi-Fi / Mobile Data resolution control (240p..8K)
 * - Generation-ordered series fetching (e.g. Samsung Galaxy S1..S26 Ultra!)
 */
object ImageFinderHelper {
    private const val TAG = "GalaxyImageFinder"
    private const val SUMMARY_BASE = "https://en.wikipedia.org/api/rest_v1/page/summary/"
    private const val SEARCH_BASE = "https://en.wikipedia.org/w/api.php"
    private const val PREF_WIFI_RES = "img_res_wifi"
    private const val PREF_DATA_RES = "img_res_mobile"

    fun getWifiResolution(context: Context): ImageResolution {
        val raw = context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .getString(PREF_WIFI_RES, ImageResolution.P1080.name).orEmpty()
        return runCatching { ImageResolution.valueOf(raw) }.getOrDefault(ImageResolution.P1080)
    }

    fun setWifiResolution(context: Context, res: ImageResolution) {
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(PREF_WIFI_RES, res.name).apply()
    }

    fun getMobileResolution(context: Context): ImageResolution {
        val raw = context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .getString(PREF_DATA_RES, ImageResolution.P720.name).orEmpty()
        return runCatching { ImageResolution.valueOf(raw) }.getOrDefault(ImageResolution.P720)
    }

    fun setMobileResolution(context: Context, res: ImageResolution) {
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(PREF_DATA_RES, res.name).apply()
    }

    fun currentTargetResolution(context: Context): ImageResolution {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val caps = cm.getNetworkCapabilities(cm.activeNetwork)
            if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true ||
                caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true
            ) getWifiResolution(context) else getMobileResolution(context)
        } catch (_: Exception) {
            getMobileResolution(context)
        }
    }

    suspend fun fetchImage(context: Context, rawQuery: String): FoundImage? = withContext(Dispatchers.IO) {
        val hint = UniversalLibrary.refineSearch(rawQuery)
        val clean = hint.refinedQuery.trim()
        if (clean.isEmpty()) return@withContext null

        val targetRes = currentTargetResolution(context)
        val targetWidth = targetRes.maxDimPx.coerceIn(320, 2560) // Cap remote thumb request gracefully; local decode honors targetRes.maxDimPx

        val cacheKey = "${clean}_${targetRes.name}".lowercase(Locale.US)
            .replace(Regex("""[^a-z0-9]+"""), "_").trim('_').take(56)
        val dir = File(context.cacheDir, "drawings_v3").apply { mkdirs() }
        val metaFile = File(dir, "$cacheKey.json")
        val imgFile = File(dir, "$cacheKey.img")

        if (metaFile.exists() && imgFile.exists()) {
            val cached = runCatching {
                val obj = JSONObject(metaFile.readText())
                val bmp = BitmapFactory.decodeFile(imgFile.absolutePath) ?: return@runCatching null
                FoundImage(
                    title = obj.optString("title", clean),
                    subtitle = obj.optString("subtitle", hint.categoryLabel),
                    accentColor = obj.optInt("accent", extractVibrantColor(bmp)),
                    bitmap = bmp,
                    sourceUrl = obj.optString("sourceUrl", ""),
                    transparentFriendly = obj.optBoolean("transparentFriendly", hint.preferDiagram)
                )
            }.getOrNull()
            if (cached != null) return@withContext cached
        }

        // Gather candidates quickly: return IMMEDIATELY on a strong exact Wikipedia Summary hit!
        val candidates = mutableListOf<ResolvedMeta>()
        if (!hint.preferLogo && !hint.preferDiagram) {
            trySummaryEndpoint(clean, targetWidth, preferDiagram = false)?.let { sum ->
                if (scoreCandidate(sum, clean, hint) >= 16) {
                    finalizeImage(sum, targetRes, metaFile, imgFile)?.let { return@withContext it }
                }
                candidates.add(sum)
            }
        }
        if (hint.preferLogo) {
            candidates.addAll(searchCommonsCandidates(clean, targetWidth, preferLogo = true, preferDiagram = true))
            if (candidates.isEmpty()) {
                candidates.addAll(searchWikiCandidates(clean, targetWidth, preferDiagram = true))
            }
        } else if (hint.preferDiagram) {
            val bare = clean.replace(Regex("""(?i)\bchemical structure\b"""), "").trim()
            trySummaryEndpoint(bare, targetWidth, preferDiagram = true)?.let { sum ->
                if (scoreCandidate(sum, bare, hint) >= 24) {
                    finalizeImage(sum, targetRes, metaFile, imgFile)?.let { return@withContext it }
                }
                candidates.add(sum)
            }
            candidates.addAll(searchCommonsCandidates(bare, targetWidth, preferLogo = false, preferDiagram = true))
            if (candidates.isEmpty()) {
                candidates.addAll(searchWikiCandidates(bare, targetWidth, preferDiagram = true))
            }
        } else {
            candidates.addAll(searchWikiCandidates(clean, targetWidth, preferDiagram = false))
            candidates.addAll(searchCommonsCandidates(clean, targetWidth, preferLogo = false, preferDiagram = false))
        }

        // Review & try top 4 highest-scoring verified candidates in case a CDN/size fails!
        val ranked = candidates
            .distinctBy { it.imageUrl }
            .map { it to scoreCandidate(it, clean, hint) }
            .filter { it.second > -20 }
            .sortedByDescending { it.second }
            .take(4)

        for ((cand, _) in ranked) {
            finalizeImage(cand, targetRes, metaFile, imgFile)?.let { return@withContext it }
        }
        null
    }

    private fun finalizeImage(
        best: ResolvedMeta,
        targetRes: ImageResolution,
        metaFile: File,
        imgFile: File
    ): FoundImage? {
        val bytes = downloadBytes(best.imageUrl)
            ?: best.fallbackUrl.takeIf { it.isNotBlank() && it != best.imageUrl }?.let { downloadBytes(it) }
            ?: return null
        val safeDecodeCap = targetRes.maxDimPx.coerceAtMost(2048)
        val bmp = decodeScaledBitmap(bytes, maxDim = safeDecodeCap) ?: return null
        val accent = extractVibrantColor(bmp)

        runCatching {
            val out = JSONObject()
                .put("title", best.title)
                .put("subtitle", best.subtitle)
                .put("accent", accent)
                .put("sourceUrl", best.sourceUrl)
                .put("transparentFriendly", best.isDiagram)
            metaFile.writeText(out.toString())
            imgFile.writeBytes(bytes)
        }
        return FoundImage(best.title, best.subtitle, accent, bmp, best.sourceUrl, best.isDiagram)
    }

    /** Fetches an ordered generation series (e.g. Samsung Galaxy S1 -> S26 Ultra) in parallel. */
    suspend fun fetchSeries(context: Context, queries: List<String>): List<FoundImage> = coroutineScope {
        queries.take(18).map { q ->
            async(Dispatchers.IO) {
                runCatching { fetchImage(context, q) }.getOrNull()
            }
        }.awaitAll().filterNotNull()
    }

    private data class ResolvedMeta(
        val title: String,
        val subtitle: String,
        val imageUrl: String,
        val sourceUrl: String,
        val isDiagram: Boolean,
        val mimeHint: String = "",
        val fileOrDesc: String = "",
        val fallbackUrl: String = ""
    )

    private fun scoreCandidate(c: ResolvedMeta, query: String, hint: UniversalLibrary.SearchHint): Int {
        val titleL = c.title.lowercase(Locale.US)
        val fileL = c.fileOrDesc.lowercase(Locale.US)
        val hay = "$titleL ${c.subtitle.lowercase(Locale.US)} $fileL ${c.imageUrl.lowercase(Locale.US)}"
        val cleanQ = query.lowercase(Locale.US)
            .replace(Regex("""\b(?:logo|structure|chemical|the|of)\b"""), "")
            .replace(Regex("""\s+"""), " ").trim()
        val tokens = cleanQ.split(Regex("""\s+""")).filter { it.length >= 2 }
        var score = 0
        if (titleL == cleanQ) score += 60
        for (t in tokens) {
            if (titleL.contains(t)) score += 18
            if (hay.contains(t)) score += 8
        }
        // Anti-hallucination / review guards!
        if (hint.preferLogo) {
            if (hay.contains("logo") || hay.contains("wordmark") || hay.contains("icon") || hay.contains(".svg")) score += 45
            if (hay.contains("portrait") || hay.contains("headshot") || hay.contains("speaking") || hay.contains("interview")) score -= 65
        }
        if (hint.preferDiagram && !hint.preferLogo) {
            if (hay.contains(".svg") || hay.contains("skeletal") || hay.contains("structure") || hay.contains("formula")) score += 45
            if (hay.contains("chemist") || hay.contains("professor") || hay.contains("portrait") || hay.contains("laboratory")) score -= 80
            // Reject compound derivatives that merely CONTAIN the target molecule (e.g. nitrobenzene when asking for benzene)!
            if (tokens.size == 1 && tokens[0].length >= 4) {
                val word = tokens[0]
                if (Regex("""[a-z]{3,}$word|$word[a-z]{3,}|derivative|substituted|oxide|chloride|bromide|acid""").containsMatchIn(fileL)) {
                    score -= 75
                }
                if (titleL != word && Regex("""$word\w+|\w+$word""").containsMatchIn(titleL)) {
                    score -= 70
                }
            }
        }
        if (!hint.preferLogo && !hint.preferDiagram && hay.contains("flag_of_")) score -= 50
        if (c.imageUrl.lowercase(Locale.US).contains(".png")) score += 4
        if (hay.contains("disambiguation") || hay.contains("stub")) score -= 40
        return score
    }

    private fun trySummaryEndpoint(query: String, targetWidth: Int, preferDiagram: Boolean): ResolvedMeta? {
        val titleSlug = query.split(' ')
            .filter { it.isNotBlank() }
            .joinToString("_") { w -> w.replaceFirstChar { it.uppercase(Locale.US) } }
        val encoded = URLEncoder.encode(titleSlug, "UTF-8").replace("+", "%20")
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL("$SUMMARY_BASE$encoded").openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 6000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "GalaxyAgent-Android/1.0 (https://github.com/redrealmlegit-debug/galaxy-agent)")
            }
            if (conn.responseCode !in 200..299) return null
            val obj = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            if (obj.optString("type") == "disambiguation") return null
            val orig = obj.optJSONObject("originalimage")?.optString("source", "").orEmpty()
            val thumb = obj.optJSONObject("thumbnail")?.optString("source", "").orEmpty()
            val imgUrl = pickBestThumb(orig, thumb, targetWidth) ?: return null
            val fallback = when {
                imgUrl != thumb && isUsableImageUrl(thumb) -> thumb
                imgUrl != orig && isUsableImageUrl(orig) -> orig
                else -> ""
            }
            val title = obj.optString("title", query).ifBlank { query }
            val desc = obj.optString("description", "").trim().replaceFirstChar { it.uppercase(Locale.US) }
            val pageUrl = obj.optJSONObject("content_urls")?.optJSONObject("mobile")?.optString("page", "")
                ?.ifBlank { obj.optJSONObject("content_urls")?.optJSONObject("desktop")?.optString("page", "") ?: "" }
                ?: "https://en.wikipedia.org/wiki/$encoded"
            val isDiag = preferDiagram || imgUrl.lowercase(Locale.US).contains(".svg")
            ResolvedMeta(title, desc.take(52), imgUrl, pageUrl, isDiag, fileOrDesc = desc, fallbackUrl = fallback)
        } catch (e: Exception) {
            Log.w(TAG, "Summary lookup failed for '$query': ${e.message}")
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun searchWikiCandidates(query: String, targetWidth: Int, preferDiagram: Boolean): List<ResolvedMeta> {
        val enc = URLEncoder.encode(query, "UTF-8")
        val thumbPx = snapWikiThumbWidth(targetWidth)
        val url = "$SEARCH_BASE?action=query&generator=search&gsrsearch=$enc&gsrlimit=6&prop=pageimages|description|info&inprop=url&pithumbsize=$thumbPx&piprop=thumbnail|original&format=json"
        var conn: HttpURLConnection? = null
        val out = mutableListOf<ResolvedMeta>()
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 6500
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "GalaxyAgent-Android/1.0 (https://github.com/redrealmlegit-debug/galaxy-agent)")
            }
            if (conn.responseCode !in 200..299) return emptyList()
            val pages = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                .optJSONObject("query")
                ?.optJSONObject("pages") ?: return emptyList()
            val keys = pages.keys()
            while (keys.hasNext()) {
                val p = pages.optJSONObject(keys.next()) ?: continue
                val thumb = p.optJSONObject("thumbnail")?.optString("source", "").orEmpty()
                val orig = p.optJSONObject("original")?.optString("source", "").orEmpty()
                val chosen = thumb.takeIf { isUsableImageUrl(it) } ?: orig.takeIf { isUsableImageUrl(it) } ?: continue
                val fallback = orig.takeIf { it != chosen && isUsableImageUrl(it) }.orEmpty()
                val title = p.optString("title", query)
                val desc = p.optString("description", "").trim().replaceFirstChar { it.uppercase(Locale.US) }
                val pageUrl = p.optString("fullurl", "https://en.wikipedia.org/wiki/${URLEncoder.encode(title.replace(' ', '_'), "UTF-8")}")
                val isDiag = preferDiagram || chosen.lowercase(Locale.US).contains(".svg")
                out.add(ResolvedMeta(title, desc.take(52), chosen, pageUrl, isDiag, fileOrDesc = desc, fallbackUrl = fallback))
            }
            out
        } catch (e: Exception) {
            Log.w(TAG, "Wiki search failed for '$query': ${e.message}")
            emptyList()
        } finally {
            conn?.disconnect()
        }
    }

    private fun searchCommonsCandidates(
        query: String,
        targetWidth: Int,
        preferLogo: Boolean,
        preferDiagram: Boolean
    ): List<ResolvedMeta> {
        val enc = URLEncoder.encode(query, "UTF-8")
        val thumbPx = snapWikiThumbWidth(targetWidth)
        val url = "https://commons.wikimedia.org/w/api.php?action=query&generator=search&gsrnamespace=6&gsrsearch=$enc&gsrlimit=6&prop=imageinfo&iiprop=url|mime|extmetadata&iiurlwidth=$thumbPx&format=json"
        var conn: HttpURLConnection? = null
        val out = mutableListOf<ResolvedMeta>()
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 6500
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "GalaxyAgent-Android/1.0 (https://github.com/redrealmlegit-debug/galaxy-agent)")
            }
            if (conn.responseCode !in 200..299) return emptyList()
            val pages = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                .optJSONObject("query")
                ?.optJSONObject("pages") ?: return emptyList()
            val keys = pages.keys()
            while (keys.hasNext()) {
                val p = pages.optJSONObject(keys.next()) ?: continue
                val info = p.optJSONArray("imageinfo")?.optJSONObject(0) ?: continue
                val mime = info.optString("mime", "").lowercase(Locale.US)
                if (!mime.startsWith("image/") || mime.contains("tiff") || mime.contains("pdf")) continue
                val thumbRaw = info.optString("thumburl", "")
                val origRaw = info.optString("url", "")
                val chosen = thumbRaw.takeIf { isUsableImageUrl(it) }
                    ?: origRaw.takeIf { isUsableImageUrl(it) }
                    ?: continue
                val fallback = origRaw.takeIf { it != chosen && isUsableImageUrl(it) }.orEmpty()
                val rawTitle = p.optString("title", query)
                    .removePrefix("File:")
                    .substringBeforeLast('.')
                    .replace('_', ' ')
                    .trim()
                val desc = info.optJSONObject("extmetadata")
                    ?.optJSONObject("ImageDescription")
                    ?.optString("value", "")
                    ?.replace(Regex("<[^>]*>"), "")
                    ?.trim().orEmpty()
                val srcPage = info.optString("descriptionurl", "https://commons.wikimedia.org/wiki/${URLEncoder.encode(p.optString("title", ""), "UTF-8")}")
                val isDiag = preferDiagram || preferLogo || mime.contains("svg")
                out.add(
                    ResolvedMeta(
                        title = query.split(' ').joinToString(" ") { it.replaceFirstChar { c -> c.uppercase(Locale.US) } },
                        subtitle = rawTitle.take(52),
                        imageUrl = chosen,
                        sourceUrl = srcPage,
                        isDiagram = isDiag,
                        mimeHint = mime,
                        fileOrDesc = "$rawTitle $desc",
                        fallbackUrl = fallback
                    )
                )
            }
            out
        } catch (e: Exception) {
            Log.w(TAG, "Commons lookup failed for '$query': ${e.message}")
            emptyList()
        } finally {
            conn?.disconnect()
        }
    }

    /** Standard Wikimedia allowed thumbnail steps (https://w.wiki/GHai) to prevent HTTP 400 rejections. */
    private fun snapWikiThumbWidth(targetWidth: Int): Int {
        return when {
            targetWidth <= 300 -> 250
            targetWidth <= 420 -> 330
            targetWidth <= 720 -> 500
            targetWidth <= 1120 -> 960
            else -> 1280
        }
    }

    /**
     * Picks exact verified rendered PNG/JPEG URLs returned by Wikipedia without mutating sizes
     * into invalid Wikimedia widths (which cause HTTP 400).
     */
    private fun pickBestThumb(orig: String, thumb: String, targetWidth: Int): String? {
        if (orig.lowercase(Locale.US).substringBefore('?').endsWith(".svg")) {
            return if (isUsableImageUrl(thumb)) thumb else null
        }
        // Prefer Wikipedia's verified 960px/orig asset directly when user wants crisp 720p+ quality.
        if (targetWidth >= 600 && isUsableImageUrl(orig)) {
            return if (orig.contains("thumb.wikimedia.org")) orig else {
                // Keep exact original for sharp display (capped at decode time)
                orig
            }
        }
        if (isUsableImageUrl(thumb)) return thumb
        if (isUsableImageUrl(orig)) return orig
        return null
    }

    /** Allows rendered `.svg.png` thumbnails while blocking raw unrendered `.svg`/`.pdf`/`.tif`. */
    private fun isUsableImageUrl(url: String): Boolean {
        val l = url.lowercase(Locale.US)
        if (!l.startsWith("http")) return false
        val path = l.substringBefore('?')
        if (path.endsWith(".svg") || path.endsWith(".pdf") || path.endsWith(".tif") || path.endsWith(".tiff")) {
            return false
        }
        if (l.contains("commons-logo") || l.contains("wikimedia-logo") || l.contains("question_book")) {
            return false
        }
        return true
    }

    private fun downloadBytes(rawUrl: String): ByteArray? {
        var current = rawUrl.trim()
        var redirects = 0
        while (redirects < 4) {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(current).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 6000
                    readTimeout = 8000
                    setRequestProperty("Accept", "image/webp,image/png,image/jpeg,image/*,*/*;q=0.8")
                    setRequestProperty("User-Agent", "GalaxyAgent-Android/1.0 (https://github.com/redrealmlegit-debug/galaxy-agent)")
                }
                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location").orEmpty()
                    if (loc.isBlank()) return null
                    current = URL(URL(current), loc).toString()
                    redirects++
                    continue
                }
                if (code !in 200..299) {
                    Log.w(TAG, "Image HTTP $code for $current")
                    return null
                }
                return conn.inputStream.use { it.readBytes() }
            } catch (e: Exception) {
                Log.w(TAG, "Download failed ($current): ${e.message}")
                return null
            } finally {
                conn?.disconnect()
            }
        }
        return null
    }

    private fun decodeScaledBitmap(bytes: ByteArray, maxDim: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / sample > maxDim * 2 || bounds.outHeight / sample > maxDim * 2) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    private fun extractVibrantColor(bmp: Bitmap): Int {
        return try {
            val hsv = FloatArray(3)
            var bestColor = Color.parseColor("#00E5FF")
            var bestScore = 0f
            val stepX = (bmp.width / 10).coerceAtLeast(1)
            val stepY = (bmp.height / 10).coerceAtLeast(1)
            var x = stepX
            while (x < bmp.width) {
                var y = stepY
                while (y < bmp.height) {
                    val c = bmp.getPixel(x, y)
                    if (Color.alpha(c) > 180) {
                        Color.colorToHSV(c, hsv)
                        val score = hsv[1] * hsv[2]
                        if (score > bestScore && hsv[2] > 0.35f) {
                            bestScore = score
                            hsv[1] = hsv[1].coerceAtLeast(0.55f)
                            hsv[2] = hsv[2].coerceAtLeast(0.82f)
                            bestColor = Color.HSVToColor(hsv)
                        }
                    }
                    y += stepY
                }
                x += stepX
            }
            bestColor
        } catch (_: Exception) {
            Color.parseColor("#00E5FF")
        }
    }
}
