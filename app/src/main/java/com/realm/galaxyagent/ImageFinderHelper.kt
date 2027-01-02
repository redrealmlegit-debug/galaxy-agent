package com.realm.galaxyagent

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.util.Log
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class FoundImage(
    val title: String,
    val subtitle: String,
    val accentColor: Int,
    val bitmap: Bitmap
)

/**
 * Free, zero-API-key universal picture finder using Wikipedia REST Summary + MediaWiki PageImages,
 * so Galaxy Agent can show crisp real pictures for animals, cars, landmarks, characters, food,
 * objects, planets, sports, and practically anything the user asks to "draw".
 */
object ImageFinderHelper {
    private const val TAG = "GalaxyImageFinder"
    private const val SUMMARY_BASE = "https://en.wikipedia.org/api/rest_v1/page/summary/"
    private const val SEARCH_BASE = "https://en.wikipedia.org/w/api.php"

    suspend fun fetchImage(context: Context, rawQuery: String): FoundImage? = withContext(Dispatchers.IO) {
        val clean = rawQuery.trim()
            .replace(Regex("""(?i)\b(?:draw|show|paint|display|picture of|photo of|image of|pic of|me|a|an|the|on|screen|please)\b"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (clean.isEmpty()) return@withContext null

        val cacheKey = clean.lowercase(Locale.US).replace(Regex("""[^a-z0-9]+"""), "_").trim('_').take(48)
        if (cacheKey.isEmpty()) return@withContext null

        val dir = File(context.cacheDir, "drawings").apply { mkdirs() }
        val metaFile = File(dir, "$cacheKey.json")
        val imgFile = File(dir, "$cacheKey.jpg")

        if (metaFile.exists() && imgFile.exists()) {
            val cached = runCatching {
                val obj = JSONObject(metaFile.readText())
                val bmp = BitmapFactory.decodeFile(imgFile.absolutePath) ?: return@runCatching null
                FoundImage(
                    title = obj.optString("title", clean),
                    subtitle = obj.optString("subtitle", ""),
                    accentColor = obj.optInt("accent", extractVibrantColor(bmp)),
                    bitmap = bmp
                )
            }.getOrNull()
            if (cached != null) return@withContext cached
        }

        // 1) Try direct Wikipedia REST Summary endpoint first (fastest & cleanest!).
        val direct = trySummaryEndpoint(clean)
        // 2) Fallback: MediaWiki article search -> best page thumbnail.
        // 3) Fallback: Wikimedia Commons media file search -> real photo/illustration.
        val resolved = direct ?: trySearchEndpoint(clean) ?: tryCommonsSearchEndpoint(clean) ?: return@withContext null

        val bytes = downloadBytes(resolved.imageUrl) ?: return@withContext null
        val bmp = decodeScaledBitmap(bytes, maxDim = 760) ?: return@withContext null
        val accent = extractVibrantColor(bmp)

        runCatching {
            val out = JSONObject()
                .put("title", resolved.title)
                .put("subtitle", resolved.subtitle)
                .put("accent", accent)
            metaFile.writeText(out.toString())
            imgFile.writeBytes(bytes)
        }
        FoundImage(resolved.title, resolved.subtitle, accent, bmp)
    }

    private data class ResolvedMeta(val title: String, val subtitle: String, val imageUrl: String)

    private fun trySummaryEndpoint(query: String): ResolvedMeta? {
        val titleSlug = query.split(' ')
            .joinToString("_") { w -> w.replaceFirstChar { it.uppercase(Locale.US) } }
        val encoded = URLEncoder.encode(titleSlug, "UTF-8").replace("+", "%20")
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL("$SUMMARY_BASE$encoded").openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "GalaxyAgent-Android/1.0 (image-card)")
            }
            if (conn.responseCode !in 200..299) return null
            val obj = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            if (obj.optString("type") == "disambiguation") return null
            val imgUrl = obj.optJSONObject("originalimage")?.optString("source", "")
                ?.takeIf { isUsableRasterUrl(it) }
                ?: obj.optJSONObject("thumbnail")?.optString("source", "")
                    ?.takeIf { isUsableRasterUrl(it) }
                ?: return null
            val title = obj.optString("title", query).ifBlank { query }
            val desc = obj.optString("description", "").trim().replaceFirstChar { it.uppercase(Locale.US) }
            ResolvedMeta(title, desc.take(44), imgUrl)
        } catch (e: Exception) {
            Log.w(TAG, "Summary lookup failed for '$query': ${e.message}")
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun trySearchEndpoint(query: String): ResolvedMeta? {
        val enc = URLEncoder.encode(query, "UTF-8")
        val url = "$SEARCH_BASE?action=query&generator=search&gsrsearch=$enc&gsrlimit=5&prop=pageimages|description&pithumbsize=720&piprop=thumbnail&format=json"
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 9000
                readTimeout = 9000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "GalaxyAgent-Android/1.0 (image-card)")
            }
            if (conn.responseCode !in 200..299) return null
            val pages = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                .optJSONObject("query")
                ?.optJSONObject("pages") ?: return null
            var best: ResolvedMeta? = null
            var bestIndex = Int.MAX_VALUE
            val keys = pages.keys()
            while (keys.hasNext()) {
                val p = pages.optJSONObject(keys.next()) ?: continue
                val thumb = p.optJSONObject("thumbnail")?.optString("source", "").orEmpty()
                if (!isUsableRasterUrl(thumb)) continue
                val idx = p.optInt("index", 99)
                if (idx < bestIndex) {
                    bestIndex = idx
                    val title = p.optString("title", query)
                    val desc = p.optString("description", "").trim().replaceFirstChar { it.uppercase(Locale.US) }
                    best = ResolvedMeta(title, desc.take(44), thumb)
                }
            }
            best
        } catch (e: Exception) {
            Log.w(TAG, "Search lookup failed for '$query': ${e.message}")
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun tryCommonsSearchEndpoint(query: String): ResolvedMeta? {
        val enc = URLEncoder.encode("$query filetype:bitmap", "UTF-8")
        val url = "https://commons.wikimedia.org/w/api.php?action=query&generator=search&gsrnamespace=6&gsrsearch=$enc&gsrlimit=6&prop=imageinfo&iiprop=url|mime&iiurlwidth=760&format=json"
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 9000
                readTimeout = 9000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "GalaxyAgent-Android/1.0 (image-card)")
            }
            if (conn.responseCode !in 200..299) return null
            val pages = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                .optJSONObject("query")
                ?.optJSONObject("pages") ?: return null
            var best: ResolvedMeta? = null
            var bestIndex = Int.MAX_VALUE
            val keys = pages.keys()
            while (keys.hasNext()) {
                val p = pages.optJSONObject(keys.next()) ?: continue
                val info = p.optJSONArray("imageinfo")?.optJSONObject(0) ?: continue
                val mime = info.optString("mime", "").lowercase(Locale.US)
                if (!mime.startsWith("image/") || mime.contains("svg") || mime.contains("tiff")) continue
                val thumb = info.optString("thumburl", "").takeIf { isUsableRasterUrl(it) }
                    ?: info.optString("url", "").takeIf { isUsableRasterUrl(it) }
                    ?: continue
                val idx = p.optInt("index", 99)
                if (idx < bestIndex) {
                    bestIndex = idx
                    val rawTitle = p.optString("title", query)
                        .removePrefix("File:")
                        .substringBeforeLast('.')
                        .replace('_', ' ')
                        .trim()
                    best = ResolvedMeta(
                        title = query.split(' ').joinToString(" ") { it.replaceFirstChar { c -> c.uppercase(Locale.US) } },
                        subtitle = rawTitle.take(44),
                        imageUrl = thumb
                    )
                }
            }
            best
        } catch (e: Exception) {
            Log.w(TAG, "Commons lookup failed for '$query': ${e.message}")
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun isUsableRasterUrl(url: String): Boolean {
        val l = url.lowercase(Locale.US)
        return l.startsWith("http") &&
            !l.endsWith(".svg") && !l.endsWith(".pdf") && !l.endsWith(".tif") && !l.endsWith(".tiff") &&
            !l.contains(".svg/") && !l.contains("flag_of_") && !l.contains("commons-logo") && !l.contains("wikimedia-logo")
    }

    private fun downloadBytes(url: String): ByteArray? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 9000
                readTimeout = 11000
                setRequestProperty("User-Agent", "GalaxyAgent-Android/1.0 (image-card)")
            }
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.use { it.readBytes() }
        } catch (e: Exception) {
            Log.w(TAG, "Download failed ($url): ${e.message}")
            null
        } finally {
            conn?.disconnect()
        }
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

    /** Extracts a bright vibrant accent tint from the image so the glowing glass border matches it. */
    private fun extractVibrantColor(bmp: Bitmap): Int {
        return try {
            val hsv = FloatArray(3)
            var bestColor = Color.parseColor("#80D8FF")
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
            Color.parseColor("#80D8FF")
        }
    }
}
