package com.realm.galaxyagent

import android.content.Context
import android.content.Intent
import android.provider.Settings
import java.net.InetSocketAddress
import java.net.Socket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Power-user Developer Options & Wireless Debugging manager (locked behind explicit warning screen). */
object DeveloperOptionsManager {
    const val PREF_DEV_UNLOCKED = "dev_options_unlocked"
    const val PREF_ADB_HOST = "dev_adb_host"
    const val PREF_ADB_PAIR_PORT = "dev_adb_pair_port"
    const val PREF_PREFER_ADB = "dev_prefer_adb_shell"
    const val PREF_VERBOSE_COORDS = "dev_verbose_coords"
    const val PREF_SHIZUKU_MODE = "dev_shizuku_mode"

    fun isShizukuInstalled(context: Context): Boolean = runCatching {
        context.packageManager.getPackageInfo("moe.shizuku.privileged.api", 0)
        true
    }.getOrDefault(false)

    fun isShizukuModeEnabled(context: Context): Boolean =
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(PREF_SHIZUKU_MODE, false)

    fun setShizukuModeEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(PREF_SHIZUKU_MODE, enabled).apply()
    }

    fun openShizuku(context: Context): Boolean = runCatching {
        val i = context.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api") ?: return false
        context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)

    fun isUnlocked(context: Context): Boolean =
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(PREF_DEV_UNLOCKED, false)

    fun setUnlocked(context: Context, unlocked: Boolean) {
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(PREF_DEV_UNLOCKED, unlocked).apply()
    }

    fun getAdbHost(context: Context): String =
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .getString(PREF_ADB_HOST, "127.0.0.1:5555") ?: "127.0.0.1:5555"

    fun getAdbPairPort(context: Context): String =
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .getString(PREF_ADB_PAIR_PORT, "") ?: ""

    fun getPreferAdb(context: Context): Boolean =
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(PREF_PREFER_ADB, false)

    fun getVerboseCoords(context: Context): Boolean =
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(PREF_VERBOSE_COORDS, false)

    fun saveConfig(context: Context, host: String, pairPort: String, preferAdb: Boolean, verboseCoords: Boolean) {
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(PREF_ADB_HOST, host.trim())
            .putString(PREF_ADB_PAIR_PORT, pairPort.trim())
            .putBoolean(PREF_PREFER_ADB, preferAdb)
            .putBoolean(PREF_VERBOSE_COORDS, verboseCoords)
            .apply()
    }

    fun isWirelessDebuggingOn(context: Context): Boolean {
        return runCatching {
            Settings.Global.getInt(context.contentResolver, "adb_wifi_enabled", 0) == 1
        }.getOrDefault(false)
    }

    fun isUsbDebuggingOn(context: Context): Boolean {
        return runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.ADB_ENABLED, 0) == 1
        }.getOrDefault(false)
    }

    fun openDeveloperSettings(context: Context) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
        }
    }

    suspend fun testAdbTcp(rawHostPort: String): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val cleaned = rawHostPort.trim()
        val parts = cleaned.split(':')
        val host = parts.getOrNull(0)?.trim().orEmpty()
        val port = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: 5555
        if (host.isEmpty() || port !in 1..65535) {
            return@withContext false to "Enter valid host:port (e.g. 192.168.1.12:38421 or 127.0.0.1:5555)"
        }
        val start = System.currentTimeMillis()
        try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), 2500)
            }
            val ms = System.currentTimeMillis() - start
            true to "TCP reachable at $host:$port (${ms}ms)"
        } catch (e: Exception) {
            false to "Unreachable ($host:$port): ${e.message ?: e.javaClass.simpleName}"
        }
    }
}
