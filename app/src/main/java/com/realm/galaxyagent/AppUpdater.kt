package com.realm.galaxyagent

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileInputStream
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
    val signatureMismatch: Boolean = false,
    val downloadedApk: File? = null,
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
        const val KEY_PRERELEASE = "update_prerelease_enabled"
        const val KEY_WIFI_ONLY = "update_wifi_only"
        const val KEY_GITHUB_TOKEN = "update_github_token"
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

    fun prereleaseEnabled(): Boolean = prefs.getBoolean(KEY_PRERELEASE, false)

    fun setPrereleaseEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PRERELEASE, enabled).apply()
    }

    fun wifiOnlyEnabled(): Boolean = prefs.getBoolean(KEY_WIFI_ONLY, false)

    fun setWifiOnlyEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_WIFI_ONLY, enabled).apply()
    }

    fun githubToken(): String = prefs.getString(KEY_GITHUB_TOKEN, "")?.trim().orEmpty()

    fun setGithubToken(token: String) {
        prefs.edit().putString(KEY_GITHUB_TOKEN, token.trim()).apply()
    }

    fun isOnUnmeteredWifi(): Boolean {
        return runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager ?: return true
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) &&
                !cm.isActiveNetworkMetered
        }.getOrDefault(true)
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
        val includePre = prereleaseEnabled()
        val token = githubToken()
        var conn: HttpURLConnection? = null
        try {
            val endpoint = if (includePre) {
                "https://api.github.com/repos/$repo/releases?per_page=10"
            } else {
                "https://api.github.com/repos/$repo/releases/latest"
            }
            val url = URL(endpoint)
            conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 10000
                readTimeout = 10000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "GalaxyAgent")
                if (token.isNotBlank()) setRequestProperty("Authorization", "Bearer $token")
            }
            val status = conn.responseCode
            if (status == 404) {
                return@withContext UpdateCheckResult(false, message = "No release published yet for $repo.")
            }
            if (status !in 200..299) {
                return@withContext UpdateCheckResult(false, message = "GitHub returned HTTP $status.")
            }
            val text = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val obj = if (includePre) {
                val arr = org.json.JSONArray(text)
                if (arr.length() == 0) return@withContext UpdateCheckResult(false, message = "No releases found for $repo.")
                arr.optJSONObject(0) ?: return@withContext UpdateCheckResult(false, message = "Malformed release entry.")
            } else {
                JSONObject(text)
            }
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
            val summary = if (newer) "New build $tag ready (installed: v${installedVersionName()} / #$localNum)"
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
                message = "Enable 'Install unknown apps' for Galaxy Agent first."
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

            onProgress(1f, "Verifying APK signature...")
            val validation = validateArchiveAndSignature(dest)
            if (validation == SignatureCheck.INVALID_ARCHIVE) {
                dest.delete()
                return@withContext InstallResult(false, message = "Downloaded APK is corrupt or incomplete.")
            }
            if (validation == SignatureCheck.MISMATCH) {
                return@withContext InstallResult(
                    success = false,
                    signatureMismatch = true,
                    downloadedApk = dest,
                    message = "Signing key changed from your older installed build. Uninstall Galaxy Agent once, then install ${info.tagName}. Future updates will install directly without uninstalling!"
                )
            }

            onProgress(1f, "Starting Package Installer session...")
            val committed = installViaPackageInstaller(dest)
            if (committed) {
                InstallResult(true, downloadedApk = dest, message = "Confirm update in Package Installer for ${info.tagName}")
            } else {
                withContext(Dispatchers.Main) { openWithFileProvider(dest) }
                InstallResult(true, downloadedApk = dest, message = "Opened installer for ${info.tagName}")
            }
        } catch (e: Exception) {
            Log.e(TAG, "downloadAndInstall failed", e)
            InstallResult(false, message = "Update error: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            conn?.disconnect()
        }
    }

    private enum class SignatureCheck { MATCH, MISMATCH, INVALID_ARCHIVE }

    private fun validateArchiveAndSignature(apkFile: File): SignatureCheck {
        return try {
            val pm = context.packageManager
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                @Suppress("DEPRECATION")
                PackageManager.GET_SIGNATURES
            }
            val archiveInfo = pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
                ?: return SignatureCheck.INVALID_ARCHIVE
            if (archiveInfo.packageName != context.packageName) {
                Log.w(TAG, "Archive package mismatch: ${archiveInfo.packageName}")
                return SignatureCheck.INVALID_ARCHIVE
            }
            val installedInfo = pm.getPackageInfo(context.packageName, flags)
            val archiveSigs = readSignaturesHex(archiveInfo)
            val installedSigs = readSignaturesHex(installedInfo)
            if (archiveSigs.isNotEmpty() && installedSigs.isNotEmpty() && archiveSigs != installedSigs) {
                Log.w(TAG, "APK signing certificate differs from installed app")
                SignatureCheck.MISMATCH
            } else {
                SignatureCheck.MATCH
            }
        } catch (e: Exception) {
            Log.w(TAG, "Signature check skipped due to error", e)
            SignatureCheck.MATCH
        }
    }

    private fun readSignaturesHex(info: android.content.pm.PackageInfo): Set<String> {
        val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val si = info.signingInfo ?: return emptySet()
            if (si.hasMultipleSigners()) si.apkContentsSigners else si.signingCertificateHistory
        } else {
            @Suppress("DEPRECATION")
            info.signatures
        } ?: return emptySet()
        return sigs.map { it.toCharsString() }.toSet()
    }

    private fun installViaPackageInstaller(apkFile: File): Boolean {
        return try {
            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(context.packageName)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                }
            }
            val sessionId = installer.createSession(params)
            val session = installer.openSession(sessionId)
            session.use { s ->
                FileInputStream(apkFile).use { input ->
                    s.openWrite("galaxyagent_update.apk", 0, apkFile.length()).use { out ->
                        input.copyTo(out)
                        s.fsync(out)
                    }
                }
                val callbackIntent = Intent(context, UpdateInstallReceiver::class.java)
                val pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT or
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                val pendingIntent = PendingIntent.getBroadcast(context, sessionId, callbackIntent, pendingFlags)
                s.commit(pendingIntent.intentSender)
            }
            Log.i(TAG, "Committed PackageInstaller session $sessionId")
            true
        } catch (e: Exception) {
            Log.w(TAG, "PackageInstaller session failed; falling back to ACTION_VIEW", e)
            false
        }
    }

    fun openWithFileProvider(apkFile: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val install = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(install)
    }

    fun openUninstallSelf() {
        val intent = Intent(Intent.ACTION_DELETE, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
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
