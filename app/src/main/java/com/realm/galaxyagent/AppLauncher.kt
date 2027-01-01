package com.realm.galaxyagent

import android.content.ActivityNotFoundException
import android.content.ComponentName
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
            "whatsapp business" to "com.whatsapp.w4b",
            "telegram" to "org.telegram.messenger",
            "instagram" to "com.instagram.android",
            "spotify" to "com.spotify.music",
            "camera" to "com.sec.android.app.camera",
            "gallery" to "com.sec.android.gallery3d",
            "samsung gallery" to "com.sec.android.gallery3d",
            "photos" to "com.google.android.apps.photos",
            "files" to "com.sec.android.app.myfiles",
            "calculator" to "com.sec.android.app.popupcalculator",
            "clock" to "com.sec.android.app.clockpackage",
            "calendar" to "com.samsung.android.calendar",
            "contacts" to "com.samsung.android.app.contacts",
            "phone" to "com.samsung.android.dialer",
            "messages" to "com.samsung.android.messaging",
            "poweramp" to "com.maxmpz.audioplayer",
            "music" to "com.maxmpz.audioplayer",
            "vidmate" to "com.nemo.vidmate",
            "modes" to "com.samsung.android.app.routines",
            "routines" to "com.samsung.android.app.routines",
            "modes and routines" to "com.samsung.android.app.routines",
            "bixby routines" to "com.samsung.android.app.routines",
            "subway surfers" to "com.kiloo.subwaysurf"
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
            "accessibility settings" to Settings.ACTION_ACCESSIBILITY_SETTINGS,
            "mobile data" to Settings.ACTION_DATA_ROAMING_SETTINGS,
            "network" to Settings.ACTION_WIRELESS_SETTINGS,
            "hotspot" to "android.settings.TETHER_SETTINGS",
            "mobile hotspot" to "android.settings.TETHER_SETTINGS",
            "tethering" to "android.settings.TETHER_SETTINGS",
            "airplane" to Settings.ACTION_AIRPLANE_MODE_SETTINGS,
            "airplane mode" to Settings.ACTION_AIRPLANE_MODE_SETTINGS,
            "dnd" to Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS
        )
    }

    @Volatile
    private var labelCache: Map<String, String>? = null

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

    /** Launches the app or system settings screen best matching [rawQuery], falling back to Finder. */
    fun openApp(rawQuery: String): AppLaunchResult {
        val query = normalizeQuery(rawQuery)
        if (query.isEmpty()) {
            return AppLaunchResult(false, "App name is empty")
        }
        val lower = query.lowercase()

        SETTINGS_ACTIONS[lower]?.let { action ->
            return startSettingsAction(action, query)
        }

        if (query.contains('.') && !query.contains(' ')) {
            val direct = tryLaunchPackage(query, query)
            if (direct.success) return direct
        }

        PACKAGE_ALIASES[lower]?.let { aliasPkg ->
            val aliasLaunch = tryLaunchPackage(aliasPkg, query)
            if (aliasLaunch.success) return aliasLaunch
        }

        if (lower == "gallery" || lower == "samsung gallery") {
            val catIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_APP_GALLERY)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(catIntent)
                Log.i(TAG, "Opened Gallery via CATEGORY_APP_GALLERY")
                return AppLaunchResult(true, "Opened Gallery")
            } catch (_: Exception) {
                // Fall through to filtered package cache.
            }
        }

        val firstAttempt = resolvePackageFromCache(query, buildCache(forceRefresh = false))
            ?: resolvePackageFromCache(query, buildCache(forceRefresh = true))
        if (firstAttempt != null) {
            val (label, pkg) = firstAttempt
            return tryLaunchPackage(pkg, label)
        }

        return fallbackFinder(query)
    }

    fun openSettingsScreen(rawTarget: String): AppLaunchResult {
        val lower = normalizeQuery(rawTarget).lowercase()
        val action = SETTINGS_ACTIONS[lower] ?: Settings.ACTION_SETTINGS
        val label = if (lower.isEmpty()) "Settings" else rawTarget.trim()
        return startSettingsAction(action, label)
    }

    /** Opens the most direct Mobile Hotspot / Tethering control screen available (Samsung One UI first). */
    fun openHotspotSettings(): AppLaunchResult {
        val candidates = listOf(
            Intent().apply {
                component = ComponentName("com.android.settings", "com.samsung.android.settings.wifi.mobileap.WifiApSettings")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent().apply {
                component = ComponentName("com.android.settings", "com.android.settings.TetherSettings")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent("android.settings.TETHER_SETTINGS").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent(Settings.ACTION_WIRELESS_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent(Settings.ACTION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
        for (intent in candidates) {
            try {
                context.startActivity(intent)
                Log.i(TAG, "Opened hotspot settings via ${intent.component ?: intent.action}")
                return AppLaunchResult(true, "Opened Mobile Hotspot settings")
            } catch (_: Exception) {
                // Try next candidate.
            }
        }
        return AppLaunchResult(false, "Could not open Mobile Hotspot settings")
    }

    /** Plays music or searches a song/artist specifically in Poweramp. */
    fun playMusicInPoweramp(rawQuery: String): AppLaunchResult {
        val powerampPkg = "com.maxmpz.audioplayer"
        val query = rawQuery.trim()
            .replace(Regex("""(?i)\b(?:in|on|using|with)\s+poweramp\b"""), "")
            .trim()
        val isGenericResume = query.isEmpty() || query.lowercase() in setOf("music", "song", "songs", "some music", "my music", "audio")

        if (isGenericResume) {
            try {
                val cmdIntent = Intent("com.maxmpz.audioplayer.API_COMMAND").apply {
                    `package` = powerampPkg
                    putExtra("cmd", 3) // TOGGLE_PLAY_PAUSE / RESUME in Poweramp API
                }
                context.startService(cmdIntent)
                Log.i(TAG, "Sent Poweramp API resume command")
            } catch (e: Exception) {
                Log.w(TAG, "Poweramp API_COMMAND service failed; launching UI", e)
            }
            val launch = tryLaunchPackage(powerampPkg, "Poweramp")
            return if (launch.success) {
                AppLaunchResult(true, "Playing music in Poweramp", powerampPkg)
            } else {
                openApp("Poweramp")
            }
        }

        return try {
            val searchIntent = Intent(android.provider.MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
                `package` = powerampPkg
                putExtra(android.app.SearchManager.QUERY, query)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(searchIntent)
            Log.i(TAG, "Started Poweramp play-from-search for '$query'")
            AppLaunchResult(true, "Playing \"$query\" in Poweramp", powerampPkg)
        } catch (e: Exception) {
            Log.w(TAG, "Poweramp play-from-search failed; launching app", e)
            val launch = tryLaunchPackage(powerampPkg, "Poweramp")
            if (launch.success) {
                AppLaunchResult(true, "Opened Poweramp for \"$query\"", powerampPkg)
            } else {
                AppLaunchResult(false, "Poweramp ($powerampPkg) not installed or couldn't launch: ${e.message}")
            }
        }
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
        val wantsAssistantOrWidget = lower.contains("gemini") || lower.contains("bard") || lower.contains("bixby") || lower.contains("widget") || lower.contains("google")
        val filtered = if (wantsAssistantOrWidget) {
            cache.entries.toList()
        } else {
            cache.entries.filter { (_, pkg) ->
                val p = pkg.lowercase()
                !p.contains("bard") && !p.contains("gemini") && !p.contains("widget") &&
                    !p.contains("intelligence") && !p.contains("googlequicksearchbox")
            }.ifEmpty { cache.entries.toList() }
        }
        filtered.firstOrNull { it.key.equals(query, ignoreCase = true) }?.let {
            return it.key to it.value
        }
        filtered
            .filter { it.key.lowercase().startsWith(lower) }
            .minByOrNull { it.key.length }
            ?.let { return it.key to it.value }
        filtered
            .filter { it.key.contains(query, ignoreCase = true) }
            .minByOrNull { it.key.length }
            ?.let { return it.key to it.value }
        return null
    }

    /** Opens Samsung Modes and Routines directly. */
    fun openModesAndRoutines(): AppLaunchResult {
        val pkg = "com.samsung.android.app.routines"
        val res = tryLaunchPackage(pkg, "Modes and Routines")
        if (res.success) return res
        return openSettingsScreen("settings")
    }

    /** Opens Mobile Networks / Connections settings so mobile data toggle can be flipped cleanly. */
    fun openMobileDataSettings(): AppLaunchResult {
        val candidates = listOf(
            Intent().apply {
                component = ComponentName("com.android.settings", "com.android.settings.Settings\$MobileNetworkListActivity")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent().apply {
                component = ComponentName("com.android.settings", "com.samsung.android.settings.connection.ConnectionsSettingsActivity")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent(Settings.ACTION_DATA_ROAMING_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            Intent(Settings.ACTION_WIRELESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        for (intent in candidates) {
            try {
                context.startActivity(intent)
                return AppLaunchResult(true, "Opened Mobile Data settings")
            } catch (_: Exception) {
            }
        }
        return AppLaunchResult(false, "Could not open Mobile Data settings")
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

    /** Opens Samsung Finder or global search, types the query, and tries to click the matching app result. */
    private fun fallbackFinder(query: String): AppLaunchResult {
        val finderCandidates = listOf(
            Intent(Intent.ACTION_MAIN).apply {
                `package` = "com.samsung.android.app.galaxyfinder"
                addCategory(Intent.CATEGORY_LAUNCHER)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            context.packageManager.getLaunchIntentForPackage("com.samsung.android.app.galaxyfinder")?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent("android.search.action.GLOBAL_SEARCH").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        ).filterNotNull()

        var launchedFinder = false
        for (intent in finderCandidates) {
            try {
                context.startActivity(intent)
                launchedFinder = true
                Log.i(TAG, "Opened Finder fallback via ${intent.`package` ?: intent.action}")
                break
            } catch (_: Exception) {
                // Try next Finder candidate.
            }
        }
        if (!launchedFinder) {
            return AppLaunchResult(
                false,
                "App '$query' not found among ${labelCache?.size ?: 0} apps, and Finder/Global Search is unavailable."
            )
        }

        val svc = AgentAccessibilityService.instance
            ?: return AppLaunchResult(
                true,
                "App '$query' not directly matched; opened Finder (enable Accessibility to auto-type & tap it)."
            )

        if (!waitForFocus()) {
            return AppLaunchResult(false, "Opened Finder for '$query', but search field did not gain focus")
        }

        val typed = svc.setText(query, submit = false)
        if (!typed) {
            return AppLaunchResult(false, "Opened Finder for '$query', but failed to type into search box")
        }

        SystemClock.sleep(900)
        val clicked = svc.findAndClickAny(listOf(query), skipEditable = true)
        return if (clicked) {
            AppLaunchResult(true, "Found and opened '$query' via Finder")
        } else {
            AppLaunchResult(true, "Searched '$query' in Finder (tap the result if it appeared)")
        }
    }

    private fun waitForFocus(): Boolean {
        val deadline = SystemClock.elapsedRealtime() + 4000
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
                if (focused != null) return true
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
