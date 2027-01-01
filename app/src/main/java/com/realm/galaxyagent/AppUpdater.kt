package com.realm.galaxyagent

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class UpdateInfo(
    val tagName: String,
    val title: String,
    val notes: String,
    val remoteBuild: Long,
    val apkUrl: String,
    val apkBytes: Long,
    val isNewer: Boolean
)

data class UpdateCheckResult(
    val success: Boolean,
    val info: UpdateInfo? = null,
    val message: String = ""
)

data class InstallResult(
    val success: Boolean,
    val needsPermission: Boolean = false,
    val message: String = ""
)

class AppUpdater(
    private val context: Context,
    private val prefs: SharedPreferences
) {
    companion object {
        private const val TAG = "GalaxyAgentUpdater"
        const val DEFAULT_REPO = "redrealmlegit-debug/galaxy-agent"
        const val KEY_AUTO_UPDATE = "auto_update_enabled"
        const val KEY_REPO = "update_repo"
    }

    fun installedVersionName(): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0"
    }.getOrDefault("1.0")

    fun installedBuildCode(): Long = runCatching {
        val pi = context.packageManager.getPackageInfo(context.packageName, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pi.longVersionCode
        else @Suppress("DEPRECATION") pi.versionCode.toLong()
    }.getOrDefault(1L)

    fun autoUpdateEnabled(): Boolean = prefs.getBoolean(KEY_AUTO_UPDATE, false)

    fun setAutoUpdateEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_UPDATE, enabled).apply()
    }

    fun repoPath(): String =
        prefs.getString(KEY_REPO, DEFAULT_REPO)?.trim()?.ifEmpty { DEFAULT_REPO } ?: DEFAULT_REPO

    fun canInstall(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    fun openInstallPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    suspend fun checkLatest(): UpdateCheckResult = withContext(Dispatchers.IO) {
        val repo = repoPath()
        var conn: HttpURLConnection? = null
        try {
            val url = URL("https://api.github.com/repos/$repo/releases/latest")
            conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 10000
                readTimeout = 10000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "GalaxyAgent")
            }
            val status = conn.responseCode
            if (status == 404) {
                return@withContext UpdateCheckResult(false, message = "No release published yet for $repo.")
            }
            if (status !in 200..299) {
                return@withContext UpdateCheckResult(false, message = "GitHub returned HTTP $status.")
            }
            val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val obj = JSONObject(text)
            val tag = obj.optString("tag_name").trim()
            val name = obj.optString("name", tag).trim()
            val body = obj.optString("body").trim()
            val assets = obj.optJSONArray("assets")
            var apkUrl = ""
            var apkSize = 0L
            if (assets != null) {
                for (idx in 0 until assets.length()) {
                    val item = assets.optJSONObject(idx) ?: continue
                    if (item.optString("name").endsWith(".apk", ignoreCase = true)) {
                        apkUrl = item.optString("browser_download_url")
                        apkSize = item.optLong("size", 0L)
                        break
                    }
                }
            }
            if (apkUrl.isBlank()) {
                return@withContext UpdateCheckResult(false, message = "Release $tag has no APK file.")
            }
            val remoteNum = extractBuildNum(tag, name)
            val localNum = installedBuildCode()
            val newer = remoteNum > localNum || (remoteNum == localNum && tag.removePrefix("v") != installedVersionName())
            val info = UpdateInfo(tag, name, body, remoteNum, apkUrl, apkSize, newer)
            val summary = if (newer) "New build $tag ready (installed: v${installedVersionName()})"
            else "Already latest (v${installedVersionName()} / #$localNum)"
            UpdateCheckResult(true, info, summary)
        } catch (e: Exception) {
            Log.e(TAG, "checkLatest error", e)
            UpdateCheckResult(false, message = "Check failed: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            conn?.disconnect()
        }
    }

    suspend fun downloadAndInstall(
        info: UpdateInfo,
        onProgress: (Float, String) -> Unit
    ): InstallResult = withContext(Dispatchers.IO) {
        if (!canInstall()) {
            return@withContext InstallResult(
                success = false,
                needsPermission = true,
                message = "Enable 'Install unknown apps' for GalaxyAgent first."
            )
        }
        val dir = File(context.cacheDir, "updates").apply { if (!exists()) mkdirs() }
        val safeTag = info.tagName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val dest = File(dir, "galaxyagent-$safeTag.apk")
        var conn: HttpURLConnection? = null
        try {
            onProgress(0f, "Starting download...")
            conn = openWithRedirects(info.apkUrl)
            val code = conn.responseCode
            if (code !in 200..299) {
                return@withContext InstallResult(false, message = "Download HTTP $code")
            }
            val total = conn.contentLengthLong.takeIf { it > 0L } ?: info.apkBytes
            var written = 0L
            conn.inputStream.use { src ->
                FileOutputStream(dest).use { out ->
                    val buf = ByteArray(16384)
                    var n: Int
                    var last = -1
                    while (src.read(buf).also { n = it } != -1) {
                        out.write(buf, 0, n)
                        written += n
                        if (total > 0L) {
                            val frac = (written.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                            val pct = (frac * 100f).toInt()
                            if (pct != last) {
                                last = pct
                                onProgress(frac, "Downloading $pct%")
                            }
                        }
                    }
                }
            }
            onProgress(1f, "Opening installer...")
            withContext(Dispatchers.Main) {
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", dest)
                val install = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(install)
            }
            InstallResult(true, message = "Installer opened for ${info.tagName}")
        } catch (e: Exception) {
            if (dest.exists()) dest.delete()
            Log.e(TAG, "downloadAndInstall failed", e)
            InstallResult(false, message = "Update error: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            conn?.disconnect()
        }
    }

    private fun openWithRedirects(startUrl: String): HttpURLConnection {
        var target = startUrl
        repeat(6) {
            val c = (URL(target).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 15000
                readTimeout = 30000
                setRequestProperty("User-Agent", "GalaxyAgent")
            }
            val code = c.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val next = c.getHeaderField("Location")
                c.disconnect()
                if (next.isNullOrBlank()) error("Missing redirect Location")
                target = next
            } else {
                return c
            }
        }
        error("Too many redirects")
    }

    private fun extractBuildNum(tag: String, title: String): Long {
        Regex("""\.(\d+)$""").find(tag.trim())?.groupValues?.get(1)?.toLongOrNull()?.let { return it }
        Regex("""(\d+)""").findAll(tag).lastOrNull()?.value?.toLongOrNull()?.let { return it }
        return Regex("""#(\d+)""").find(title)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
    }
}
