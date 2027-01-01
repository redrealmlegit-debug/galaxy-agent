package com.realm.galaxyagent

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo

data class AppLaunchResult(
    val success: Boolean,
    val message: String,
    val packageName: String? = null
)

class AppLauncher(private val context: Context) {

    companion object {
        private const val TAG = "GalaxyAgentLauncher"

        private val PACKAGE_ALIASES = mapOf(
            "youtube" to "com.google.android.youtube",
            "yt" to "com.google.android.youtube",
            "youtube music" to "com.google.android.apps.youtube.music",
            "chrome" to "com.android.chrome",
            "gmail" to "com.google.android.gm",
            "maps" to "com.google.android.apps.maps",
            "google maps" to "com.google.android.apps.maps",
            "play store" to "com.android.vending",
            "whatsapp" to "com.whatsapp",
            "telegram" to "org.telegram.messenger",
            "instagram" to "com.instagram.android",
            "spotify" to "com.spotify.music",
            "camera" to "com.sec.android.app.camera",
            "gallery" to "com.sec.android.gallery3d",
            "files" to "com.sec.android.app.myfiles",
            "calculator" to "com.sec.android.app.popupcalculator",
            "clock" to "com.sec.android.app.clockpackage",
            "calendar" to "com.samsung.android.calendar",
            "contacts" to "com.samsung.android.app.contacts",
            "phone" to "com.samsung.android.dialer",
            "messages" to "com.samsung.android.messaging"
        )

        private val SETTINGS_ACTIONS = mapOf(
            "settings" to Settings.ACTION_SETTINGS,
            "system settings" to Settings.ACTION_SETTINGS,
            "wifi" to Settings.ACTION_WIFI_SETTINGS,
            "wi-fi" to Settings.ACTION_WIFI_SETTINGS,
            "bluetooth" to Settings.ACTION_BLUETOOTH_SETTINGS,
            "display" to Settings.ACTION_DISPLAY_SETTINGS,
            "sound" to Settings.ACTION_SOUND_SETTINGS,
            "battery" to Settings.ACTION_BATTERY_SAVER_SETTINGS,
            "apps" to Settings.ACTION_APPLICATION_SETTINGS,
            "accessibility" to Settings.ACTION_ACCESSIBILITY_SETTINGS,
            "accessibility settings" to Settings.ACTION_ACCESSIBILITY_SETTINGS
        )
    }

    @Volatile
    private var labelCache: Map<String, String>? = null

    /** Builds a label -> package map from launchable activities. */
    private fun buildCache(forceRefresh: Boolean = false): Map<String, String> {
        if (!forceRefresh) {
            labelCache?.let { return it }
        }
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val matches: List<ResolveInfo> = try {
            pm.queryIntentActivities(intent, 0)
        } catch (e: Exception) {
            Log.e(TAG, "queryIntentActivities failed", e)
            emptyList()
        }
        val result = linkedMapOf<String, String>()
        for (ri in matches) {
            val pkg = ri.activityInfo?.packageName ?: continue
            val label = ri.loadLabel(pm).toString().trim()
            if (label.isEmpty()) continue
            val existing = result[label]
            when {
                existing == null -> result[label] = pkg
                pkg.contains("intelligence") && !existing.contains("intelligence") -> Unit
                existing.contains("intelligence") && !pkg.contains("intelligence") -> result[label] = pkg
            }
        }
        labelCache = result
        Log.i(TAG, "Cached ${result.size} launchable apps")
        return result
    }

    /** Launches the app or system settings screen best matching [rawQuery]. */
    fun openApp(rawQuery: String): AppLaunchResult {
        val query = normalizeQuery(rawQuery)
        if (query.isEmpty()) {
            return AppLaunchResult(false, "App name is empty")
        }
        val lower = query.lowercase()

        // 1. Direct settings intent shortcuts.
        SETTINGS_ACTIONS[lower]?.let { action ->
            return startSettingsAction(action, query)
        }

        // 2. Direct package name launch (e.g. "com.google.android.youtube").
        if (query.contains('.') && !query.contains(' ')) {
            val direct = tryLaunchPackage(query, query)
            if (direct.success) return direct
        }

        // 3. Well-known package alias if installed.
        PACKAGE_ALIASES[lower]?.let { aliasPkg ->
            val aliasLaunch = tryLaunchPackage(aliasPkg, query)
            if (aliasLaunch.success) return aliasLaunch
        }

        // 4. Match against installed app labels (refresh once on miss).
        val firstAttempt = resolvePackageFromCache(query, buildCache(forceRefresh = false))
            ?: resolvePackageFromCache(query, buildCache(forceRefresh = true))
        if (firstAttempt != null) {
            val (label, pkg) = firstAttempt
            return tryLaunchPackage(pkg, label)
        }

        // 5. Fallback to Samsung Finder if available and accessibility is connected.
        return fallbackFinder(query)
    }

    fun openSettingsScreen(rawTarget: String): AppLaunchResult {
        val lower = normalizeQuery(rawTarget).lowercase()
        val action = SETTINGS_ACTIONS[lower] ?: Settings.ACTION_SETTINGS
        val label = if (lower.isEmpty()) "Settings" else rawTarget.trim()
        return startSettingsAction(action, label)
    }

    private fun startSettingsAction(action: String, label: String): AppLaunchResult {
        return try {
            val intent = Intent(action).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            Log.i(TAG, "Opened settings action $action for '$label'")
            AppLaunchResult(true, "Opened $label")
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "Settings action not found: $action", e)
            AppLaunchResult(false, "Settings screen not found for '$label': ${e.message}")
        } catch (e: SecurityException) {
            Log.e(TAG, "Permission denied opening settings $action", e)
            AppLaunchResult(false, "Permission denied opening '$label': ${e.message}")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to open settings $action", e)
            AppLaunchResult(false, "Failed to open '$label': ${e.message}")
        }
    }

    private fun resolvePackageFromCache(query: String, cache: Map<String, String>): Pair<String, String>? {
        val lower = query.lowercase()

        // Exact case-insensitive match.
        cache.entries.firstOrNull { it.key.equals(query, ignoreCase = true) }?.let {
            return it.key to it.value
        }

        // Starts-with match, preferring shortest label (so "YouTube" beats "YouTube Music").
        cache.entries
            .filter { it.key.lowercase().startsWith(lower) }
            .minByOrNull { it.key.length }
            ?.let { return it.key to it.value }

        // Contains match, preferring shortest label.
        cache.entries
            .filter { it.key.contains(query, ignoreCase = true) }
            .minByOrNull { it.key.length }
            ?.let { return it.key to it.value }

        return null
    }

    private fun tryLaunchPackage(pkg: String, displayLabel: String): AppLaunchResult {
        val pm = context.packageManager
        val intent = pm.getLaunchIntentForPackage(pkg)
            ?: return AppLaunchResult(false, "No launch intent for package '$pkg'", pkg)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(intent)
            Log.i(TAG, "Launched '$displayLabel' ($pkg)")
            AppLaunchResult(true, "Opened $displayLabel ($pkg)", pkg)
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "Activity not found for $pkg", e)
            AppLaunchResult(false, "Activity not found for '$displayLabel' ($pkg)", pkg)
        } catch (e: SecurityException) {
            Log.e(TAG, "SecurityException launching $pkg", e)
            AppLaunchResult(false, "Permission denied launching '$displayLabel' ($pkg)", pkg)
        } catch (e: Exception) {
            Log.e(TAG, "Failed launching $pkg", e)
            AppLaunchResult(false, "Failed to open '$displayLabel': ${e.message}", pkg)
        }
    }

    /** Launches Samsung Finder and types query into its search field via the accessibility service. */
    private fun fallbackFinder(query: String): AppLaunchResult {
        val svc = AgentAccessibilityService.instance
        if (svc == null) {
            return AppLaunchResult(
                false,
                "App '$query' not found among ${labelCache?.size ?: 0} launchable apps (enable Accessibility Service for Finder fallback)"
            )
        }
        val finder = Intent(Intent.ACTION_MAIN).apply {
            `package` = "com.samsung.android.app.galaxyfinder"
            addCategory(Intent.CATEGORY_LAUNCHER)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(finder)
        } catch (e: Exception) {
            Log.w(TAG, "Samsung Finder fallback unavailable", e)
            return AppLaunchResult(
                false,
                "App '$query' not found and Samsung Finder fallback failed: ${e.message}"
            )
        }
        if (!waitForFocus()) {
            return AppLaunchResult(false, "Opened Finder for '$query', but search field never gained focus")
        }
        val typed = svc.setText(query)
        return if (typed) {
            AppLaunchResult(true, "App '$query' not directly installed; searched in Samsung Finder")
        } else {
            AppLaunchResult(false, "Opened Finder for '$query', but failed to type into search box")
        }
    }

    /** Polls until an editable node is focused, up to 3 seconds. */
    private fun waitForFocus(): Boolean {
        val deadline = SystemClock.elapsedRealtime() + 3000
        while (SystemClock.elapsedRealtime() < deadline) {
            val svc = AgentAccessibilityService.instance
            if (svc == null) {
                SystemClock.sleep(100)
                continue
            }
            val root = svc.getActiveRoot()
            if (root == null) {
                SystemClock.sleep(100)
                continue
            }
            var focused: AccessibilityNodeInfo? = null
            try {
                focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                    ?: root.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
                if (focused != null) {
                    return true
                }
            } finally {
                if (focused != null && focused !== root) safeRecycle(focused)
                safeRecycle(root)
            }
            SystemClock.sleep(100)
        }
        return false
    }

    private fun normalizeQuery(raw: String): String {
        var cleaned = raw.trim().trim('"', '\'', '.', '!', '?')
        for (prefix in listOf("open the ", "open ", "launch the ", "launch ", "start the ", "start ")) {
            if (cleaned.lowercase().startsWith(prefix)) {
                cleaned = cleaned.substring(prefix.length).trim()
                break
            }
        }
        if (cleaned.lowercase().endsWith(" app")) {
            cleaned = cleaned.substring(0, cleaned.length - 4).trim()
        }
        return cleaned
    }

    private fun safeRecycle(node: AccessibilityNodeInfo) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            try {
                @Suppress("DEPRECATION")
                node.recycle()
            } catch (_: Exception) {
                // Already recycled.
            }
        }
    }
}
