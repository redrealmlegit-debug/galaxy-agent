package com.realm.galaxyagent

import android.accessibilityservice.AccessibilityService
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.AlarmClock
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
            "youtube morphe" to "app.morphe.android.youtube",
            "youtube morph" to "app.morphe.android.youtube",
            "morphe youtube" to "app.morphe.android.youtube",
            "morphe" to "app.morphe.android.youtube",
            "yt morphe" to "app.morphe.android.youtube",
            "youtube revanced" to "app.revanced.android.youtube",
            "revanced" to "app.revanced.android.youtube",
            "youtube music" to "com.google.android.apps.youtube.music",
            "chrome" to "com.android.chrome",
            "gmail" to "com.google.android.gm",
            "drive" to "com.google.android.apps.docs",
            "google drive" to "com.google.android.apps.docs",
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
            "google photos" to "com.google.android.apps.photos",
            "files" to "com.sec.android.app.myfiles",
            "my files" to "com.sec.android.app.myfiles",
            "calculator" to "com.sec.android.app.popupcalculator",
            "clock" to "com.sec.android.app.clockpackage",
            "samsung clock" to "com.sec.android.app.clockpackage",
            "timer" to "com.sec.android.app.clockpackage",
            "alarm" to "com.sec.android.app.clockpackage",
            "stopwatch" to "com.sec.android.app.clockpackage",
            "calendar" to "com.samsung.android.calendar",
            "contacts" to "com.samsung.android.app.contacts",
            "phone" to "com.samsung.android.dialer",
            "messages" to "com.samsung.android.messaging",
            "poweramp" to "com.maxmpz.audioplayer",
            "music" to "com.maxmpz.audioplayer",
            "vidmate" to "com.nemo.vidmate",
            "moviebox" to "com.community.oneroom",
            "movie box" to "com.community.oneroom",
            "telegram x" to "org.thunderdog.challegram",
            "tgx" to "org.thunderdog.challegram",
            "playstore" to "com.android.vending",
            "finder" to "com.samsung.android.app.galaxyfinder",
            "samsung finder" to "com.samsung.android.app.galaxyfinder",
            "s finder" to "com.samsung.android.app.galaxyfinder",
            "modes" to "com.samsung.android.app.routines",
            "routines" to "com.samsung.android.app.routines",
            "modes and routines" to "com.samsung.android.app.routines",
            "bixby routines" to "com.samsung.android.app.routines",
            "reminder" to "com.samsung.android.app.reminder",
            "samsung reminder" to "com.samsung.android.app.reminder",
            "reminders" to "com.samsung.android.app.reminder",
            "wispr" to "com.wispr.flowapp",
            "wispr flow" to "com.wispr.flowapp",
            "subway surfers" to "com.kiloo.subwaysurf",
            "offline games" to "com.JindoBlu.OfflineGames",
            "10000 offline games" to "com.JindoBlu.OfflineGames",
            "10,000 offline games" to "com.JindoBlu.OfflineGames",
            "no wifi games" to "com.JindoBlu.OfflineGames",
            "watersort" to "com.JindoBlu.OfflineGames",
            "water sort" to "com.JindoBlu.OfflineGames",
            "water sort puzzle" to "com.JindoBlu.OfflineGames",
            "roblox" to "com.roblox.client",
            "minecraft" to "com.mojang.minecraftpe",
            "discord" to "com.discord",
            "spotify" to "com.spotify.music",
            "netflix" to "com.netflix.mediaclient",
            "instagram" to "com.instagram.android",
            "snapchat" to "com.snapchat.android",
            "whatsapp" to "com.whatsapp",
            "bgmi" to "com.pubg.imobile",
            "free fire" to "com.dts.freefireth"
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

    /** Launches the app or system settings screen best matching [rawQuery] without jumping to Play Store. */
    fun openApp(rawQuery: String): AppLaunchResult {
        val query = normalizeQuery(rawQuery)
        if (query.isEmpty()) {
            return AppLaunchResult(false, "App name is empty")
        }
        val lower = query.lowercase()
        val cleanLower = lower.replace(Regex("""[,;:!?'"]+"""), " ").replace(Regex("""\s+"""), " ").trim()

        SETTINGS_ACTIONS[cleanLower]?.let { action ->
            return startSettingsAction(action, query)
        }

        if (query.contains('.') && !query.contains(' ')) {
            val direct = tryLaunchPackage(query, query)
            if (direct.success) return direct
        }

        if (cleanLower == "finder" || cleanLower == "samsung finder" || cleanLower == "s finder") {
            return if (launchSamsungFinderPackage()) {
                AppLaunchResult(true, "Opened Samsung Finder", "com.samsung.android.app.galaxyfinder")
            } else {
                AppLaunchResult(false, "Samsung Finder package not launchable directly")
            }
        }

        if (cleanLower == "moviebox" || cleanLower == "movie box") {
            val res = openMovieBox()
            if (res.success) return res
        }

        if (cleanLower.contains("youtube") && (cleanLower.contains("morph") || cleanLower.contains("revanced"))) {
            val pkg = if (cleanLower.contains("revanced")) "app.revanced.android.youtube" else "app.morphe.android.youtube"
            val res = tryLaunchPackage(pkg, query)
            if (res.success) return res
        }

        PACKAGE_ALIASES[cleanLower]?.let { aliasPkg ->
            val aliasLaunch = tryLaunchPackage(aliasPkg, query)
            if (aliasLaunch.success) return aliasLaunch
        }

        if (cleanLower == "gallery" || cleanLower == "samsung gallery") {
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

        val firstAttempt = resolvePackageFromCache(cleanLower, buildCache(forceRefresh = false))
            ?: resolvePackageFromCache(cleanLower, buildCache(forceRefresh = true))
        if (firstAttempt != null) {
            val (label, pkg) = firstAttempt
            return tryLaunchPackage(pkg, label)
        }

        return AppLaunchResult(false, "App '$query' not found among installed apps")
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
        val lower = query.lowercase().replace(Regex("""[,;:!?'"]+"""), " ").replace(Regex("""\s+"""), " ").trim()
        val tokens = lower.split(' ').filter { it.length >= 2 }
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
        filtered.firstOrNull { it.key.equals(lower, ignoreCase = true) }?.let {
            return it.key to it.value
        }
        filtered
            .filter { it.key.lowercase().startsWith(lower) }
            .minByOrNull { it.key.length }
            ?.let { return it.key to it.value }
        filtered
            .filter { it.key.lowercase().contains(lower) || it.value.lowercase().contains(lower) }
            .minByOrNull { it.key.length }
            ?.let { return it.key to it.value }
        if (tokens.isNotEmpty()) {
            filtered
                .map { entry ->
                    val hay = "${entry.key.lowercase()} ${entry.value.lowercase()}"
                    val matched = tokens.count { hay.contains(it) }
                    entry to matched
                }
                .filter { it.second == tokens.size }
                .minByOrNull { it.first.key.length }
                ?.let { return it.first.key to it.first.value }
        }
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

    /** Tries known MovieBox package names before cache/Finder. */
    fun openMovieBox(): AppLaunchResult {
        val pkgs = listOf(
            "com.community.oneroom",
            "com.enjoy.moviebox",
            "com.quint.turne",
            "com.moviebox.moviehd"
        )
        for (pkg in pkgs) {
            val res = tryLaunchPackage(pkg, "MovieBox")
            if (res.success) return res
        }
        val cached = resolvePackageFromCache("moviebox", buildCache(forceRefresh = true))
            ?: resolvePackageFromCache("movie box", buildCache(forceRefresh = false))
        if (cached != null) {
            return tryLaunchPackage(cached.second, cached.first)
        }
        return AppLaunchResult(false, "MovieBox not found directly")
    }

    /** Opens Google Play Store search for an app (never opens Google web search). */
    fun openPlayStoreSearch(query: String): AppLaunchResult {
        val encoded = Uri.encode(query.trim())
        val marketIntent = Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=$encoded&c=apps")).apply {
            `package` = "com.android.vending"
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(marketIntent)
            Log.i(TAG, "Opened Play Store search for '$query'")
            return AppLaunchResult(true, "Opened Play Store search for '$query'")
        } catch (_: Exception) {
        }
        val fallbackMarket = Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=$encoded&c=apps")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(fallbackMarket)
            return AppLaunchResult(true, "Opened Play Store search for '$query'")
        } catch (_: Exception) {
        }
        val webStore = Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/search?q=$encoded&c=apps")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(webStore)
            AppLaunchResult(true, "Opened Play Store web search for '$query'")
        } catch (e: Exception) {
            AppLaunchResult(false, "Could not open Play Store for '$query': ${e.message}")
        }
    }

    /** Expands common Indian station codes & short forms for Maps / Q&A (e.g. BDTS -> Bandra Terminus). */
    fun expandLocationSlang(raw: String): String {
        val expansions = mapOf(
            "bdts" to "Bandra Terminus",
            "ndb" to "Nandurbar",
            "nk" to "Nashik",
            "nsk" to "Nashik",
            "csmt" to "Chhatrapati Shivaji Maharaj Terminus",
            "cst" to "CSMT Mumbai",
            "ltt" to "Lokmanya Tilak Terminus",
            "bct" to "Mumbai Central",
            "mmct" to "Mumbai Central",
            "pnq" to "Pune",
            "pune" to "Pune",
            "del" to "New Delhi",
            "ndls" to "New Delhi Railway Station",
            "blr" to "Bengaluru",
            "hyd" to "Hyderabad",
            "adi" to "Ahmedabad",
            "ngp" to "Nagpur",
            "st" to "Surat",
            "brc" to "Vadodara",
            "bsl" to "Bhusaval",
            "jlg" to "Jalgaon",
            "bom" to "Mumbai"
        )
        return raw.trim()
            .split(Regex("""\s+"""))
            .joinToString(" ") { token ->
                val clean = token.trim(',', '.', '!', '?').lowercase()
                expansions[clean] ?: token
            }
    }

    /** Opens Google Maps directly for a place/station query (expands BDTS/NDB etc., never searches Finder). */
    fun openMapsSearch(rawQuery: String): AppLaunchResult {
        val expanded = expandLocationSlang(rawQuery)
        val encoded = Uri.encode(expanded)
        val geoIntent = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$encoded")).apply {
            `package` = "com.google.android.apps.maps"
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(geoIntent)
            Log.i(TAG, "Opened Google Maps for '$expanded'")
            return AppLaunchResult(true, "Showing \"$expanded\" in Google Maps", "com.google.android.apps.maps")
        } catch (_: Exception) {
        }
        val genericGeo = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=$encoded")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(genericGeo)
            AppLaunchResult(true, "Showing \"$expanded\" in Maps")
        } catch (e: Exception) {
            AppLaunchResult(false, "Could not open Maps for '$expanded': ${e.message}")
        }
    }

    /** Opens Google search (used ONLY as a fallback after AI API answers fail/unavailable). */
    fun openGoogleSearch(rawQuery: String): AppLaunchResult {
        val encoded = Uri.encode(expandLocationSlang(rawQuery))
        val url = "https://www.google.com/search?q=$encoded"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            AppLaunchResult(true, "Opened Google search for \"$rawQuery\"")
        } catch (e: Exception) {
            AppLaunchResult(false, "Could not open Google search: ${e.message}")
        }
    }

    /** Opens Samsung Reminder, taps the bottom bar/add area to focus, fills details, and completes multi-stage Set/Save/Tick commit. */
    suspend fun openSamsungReminder(details: String): AppLaunchResult {
        val clean = details.trim()
        val opened = tryLaunchPackage("com.samsung.android.app.reminder", "Samsung Reminder")
        if (!opened.success) return opened
        if (clean.isEmpty()) return opened
        val svc = AgentAccessibilityService.instance
            ?: return AppLaunchResult(true, "Opened Samsung Reminder (turn Accessibility OFF/ON to auto-fill)")
        SystemClock.sleep(1050)
        // Step 1: Click the bottom search / add bar first before filling details.
        val focused = svc.findAndTapByLabelsOrIds(
            labels = listOf("Add reminder", "New reminder", "Write a reminder", "Enter a reminder", "Create", "Add", "Search"),
            idHints = listOf("add_reminder", "quick_add", "bottom_add", "fab", "add_bar", "edit_text", "search"),
            skipEditable = false
        )
        if (!focused.isNullOrBlank()) {
            // Focused the quick-add / bottom bar.
        } else {
            val dm = svc.resources.displayMetrics
            svc.tapAt(dm.widthPixels * 0.5f, dm.heightPixels * 0.89f)
        }
        SystemClock.sleep(520)
        // Step 2: Fill reminder details (text + optional time/date like "tomorrow at 10 pm") into the focused field.
        val typed = svc.focusAndSetText(clean, targetQuery = null, submit = false)
        if (!typed) {
            return AppLaunchResult(false, "Opened Samsung Reminder, but could not fill \"$clean\"")
        }
        SystemClock.sleep(500)
        // Step 3: Multi-stage commit (handles date/time sheet "Done/Set/OK" -> editor "Save/Set reminder/Tick ✓").
        val commitLabels = listOf(
            "Set reminder", "Save reminder", "Save", "Set", "Done", "Add", "Confirm", "OK", "Apply", "Tick", "Check", "Submit", "✓", "✔"
        )
        val commitIds = listOf(
            "menu_save", "btn_save", "action_save", "save_button", "save",
            "menu_done", "btn_done", "action_done", "done_button", "done",
            "btn_set", "set_button", "confirm", "positive", "button1", "tick", "check", "fab_save", "send"
        )
        val tappedSteps = mutableListOf<String>()
        for (attempt in 0 until 3) {
            val clicked = svc.findAndTapByLabelsOrIds(commitLabels, commitIds, skipEditable = true)
            if (clicked != null) {
                tappedSteps.add(clicked)
                SystemClock.sleep(580)
                // If no commit button or cancel button remains, reminder is saved!
                val stillEditing = svc.hasAnyLabelOrId(
                    labels = listOf("Save", "Set reminder", "Cancel", "Discard"),
                    idHints = listOf("menu_save", "btn_save", "cancel")
                )
                if (!stillEditing && attempt >= 0) break
            } else {
                // Fallback: on One UI Reminder, the primary Save/Tick/Set icon can be at the bottom-right corner above the IME.
                if (attempt == 0 && svc.hasAnyLabelOrId(listOf("Cancel", "Discard", "Title"), listOf("cancel", "reminder_title", "edit"))) {
                    val dm = svc.resources.displayMetrics
                    svc.tapAt(dm.widthPixels * 0.88f, dm.heightPixels * 0.90f)
                    tappedSteps.add("bottom-right icon")
                    SystemClock.sleep(550)
                } else {
                    break
                }
            }
        }
        return if (tappedSteps.isNotEmpty()) {
            AppLaunchResult(
                true,
                "Added reminder \"$clean\" (tapped ${tappedSteps.joinToString(" → ")})",
                opened.packageName
            )
        } else {
            AppLaunchResult(true, "Filled reminder \"$clean\" — tap Set / Save / ✓ to finish", opened.packageName)
        }
    }

    /** Opens the Clock app (prefers Samsung Clock). */
    fun openClock(): AppLaunchResult {
        val samsungClock = tryLaunchPackage("com.sec.android.app.clockpackage", "Clock")
        if (samsungClock.success) return samsungClock
        return try {
            context.startActivity(Intent(AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            AppLaunchResult(true, "Opened Clock")
        } catch (e: Exception) {
            AppLaunchResult(false, "Could not open Clock: ${e.message}")
        }
    }

    /** Starts a countdown timer directly in the Clock app (never searches Google). */
    fun startTimer(seconds: Int, label: String = "Galaxy Timer"): AppLaunchResult {
        val safeSeconds = seconds.coerceIn(1, 24 * 3600)
        val candidates = listOf(
            Intent(AlarmClock.ACTION_SET_TIMER).apply {
                `package` = "com.sec.android.app.clockpackage"
                putExtra(AlarmClock.EXTRA_LENGTH, safeSeconds)
                putExtra(AlarmClock.EXTRA_MESSAGE, label)
                putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent(AlarmClock.ACTION_SET_TIMER).apply {
                putExtra(AlarmClock.EXTRA_LENGTH, safeSeconds)
                putExtra(AlarmClock.EXTRA_MESSAGE, label)
                putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
        for (intent in candidates) {
            try {
                context.startActivity(intent)
                val mins = safeSeconds / 60
                val secs = safeSeconds % 60
                val formatted = if (mins > 0 && secs == 0) "${mins}m" else if (mins > 0) "${mins}m ${secs}s" else "${secs}s"
                Log.i(TAG, "Started Clock timer for $formatted")
                return AppLaunchResult(true, "Started $formatted timer in Clock")
            } catch (_: Exception) {
            }
        }
        return openClock()
    }

    /** Creates an alarm directly via the system/Samsung Clock app. */
    fun setSingleAlarm(
        hour: Int,
        minute: Int,
        days: ArrayList<Int>? = null,
        label: String = "Galaxy Alarm",
        skipUi: Boolean = true
    ): Boolean {
        val h = hour.coerceIn(0, 23)
        val m = minute.coerceIn(0, 59)
        val intents = listOf(
            Intent(AlarmClock.ACTION_SET_ALARM).apply {
                `package` = "com.sec.android.app.clockpackage"
                putExtra(AlarmClock.EXTRA_HOUR, h)
                putExtra(AlarmClock.EXTRA_MINUTES, m)
                putExtra(AlarmClock.EXTRA_MESSAGE, label)
                putExtra(AlarmClock.EXTRA_SKIP_UI, skipUi)
                if (!days.isNullOrEmpty()) putIntegerArrayListExtra(AlarmClock.EXTRA_DAYS, days)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_HOUR, h)
                putExtra(AlarmClock.EXTRA_MINUTES, m)
                putExtra(AlarmClock.EXTRA_MESSAGE, label)
                putExtra(AlarmClock.EXTRA_SKIP_UI, skipUi)
                if (!days.isNullOrEmpty()) putIntegerArrayListExtra(AlarmClock.EXTRA_DAYS, days)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
        for (intent in intents) {
            try {
                context.startActivity(intent)
                return true
            } catch (_: Exception) {
            }
        }
        return false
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

    private fun launchSamsungFinderPackage(): Boolean {
        val finderPkg = "com.samsung.android.app.galaxyfinder"
        val pm = context.packageManager
        val discovered = try {
            val probe = Intent(Intent.ACTION_MAIN).setPackage(finderPkg)
            pm.queryIntentActivities(probe, 0).mapNotNull { ri ->
                val cls = ri.activityInfo?.name ?: return@mapNotNull null
                Intent(Intent.ACTION_MAIN).apply {
                    component = ComponentName(finderPkg, cls)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
        val candidates = listOfNotNull(
            pm.getLaunchIntentForPackage(finderPkg)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent().apply {
                component = ComponentName(finderPkg, "$finderPkg.FinderActivity")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent().apply {
                component = ComponentName(finderPkg, "$finderPkg.search.SearchActivity")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent(Intent.ACTION_MAIN).apply {
                `package` = finderPkg
                addCategory(Intent.CATEGORY_LAUNCHER)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent(Intent.ACTION_SEARCH).apply {
                `package` = finderPkg
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent("com.samsung.android.app.galaxyfinder.action.LAUNCH_FINDER").apply {
                `package` = finderPkg
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        ) + discovered
        for (intent in candidates) {
            try {
                context.startActivity(intent)
                Log.i(TAG, "Launched Samsung Finder via ${intent.component ?: intent.action}")
                return true
            } catch (_: Exception) {
            }
        }
        return false
    }

    /** Opens Samsung Finder directly by package, or via One UI App Drawer Search bar. Never opens Play Store. */
    suspend fun openFinderOnly(): AppLaunchResult {
        if (launchSamsungFinderPackage()) {
            return AppLaunchResult(true, "Opened Samsung Finder", "com.samsung.android.app.galaxyfinder")
        }
        val svc = AgentAccessibilityService.instance
            ?: return AppLaunchResult(false, "Samsung Finder could not be launched directly (enable Accessibility for App Drawer search fallback)")
        svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
        SystemClock.sleep(500)
        val dm = svc.resources.displayMetrics
        svc.swipe(dm.widthPixels * 0.5f, dm.heightPixels * 0.78f, dm.widthPixels * 0.5f, dm.heightPixels * 0.25f, 260L)
        SystemClock.sleep(650)
        val clicked = svc.findAndClickAny(listOf("Search", "Search apps", "Finder"), skipEditable = false)
        return if (clicked) {
            AppLaunchResult(true, "Opened Finder via App Drawer Search")
        } else {
            AppLaunchResult(false, "Opened App Drawer, but could not locate the Search bar below")
        }
    }

    /** Opens Samsung Clock (or system Clock), switches to Stopwatch tab, and optionally taps Start. Never searches Google. */
    suspend fun openStopwatch(autoStart: Boolean): AppLaunchResult {
        val opened = openClock()
        if (!opened.success) return opened
        val svc = AgentAccessibilityService.instance
            ?: return AppLaunchResult(true, "Opened Clock (enable Accessibility to open Stopwatch & press Start automatically)")
        SystemClock.sleep(900)
        svc.findAndClickAny(listOf("Stopwatch"), skipEditable = true)
        if (autoStart) {
            SystemClock.sleep(450)
            val started = svc.findAndClickAny(listOf("Start"), skipEditable = true)
            return if (started) {
                AppLaunchResult(true, "Started Stopwatch in Clock", opened.packageName)
            } else {
                AppLaunchResult(true, "Opened Stopwatch in Clock (tap Start if needed)", opened.packageName)
            }
        }
        return AppLaunchResult(true, "Opened Stopwatch in Clock", opened.packageName)
    }

    /** Resolves a widget shortcut label/query to an installed package name (used for rendering real app icons). */
    fun resolvePackageForWidget(rawQuery: String): String? {
        val q = rawQuery.trim()
        if (q.isEmpty()) return null
        if (q.contains('.') && !q.contains(' ')) {
            return if (context.packageManager.getLaunchIntentForPackage(q) != null) q else null
        }
        val clean = q.lowercase().replace(Regex("""[,;:!?'"]+"""), " ").replace(Regex("""\s+"""), " ").trim()
        PACKAGE_ALIASES[clean]?.let { pkg ->
            if (context.packageManager.getLaunchIntentForPackage(pkg) != null) return pkg
        }
        if (clean.contains("youtube") && clean.contains("morph")) {
            if (context.packageManager.getLaunchIntentForPackage("app.morphe.android.youtube") != null) {
                return "app.morphe.android.youtube"
            }
        }
        return resolvePackageFromCache(clean, buildCache(forceRefresh = false))?.second
    }

    /**
     * Strictly deterministic app lookup pipeline:
     * 1) Launch directly by package name / alias / installed label cache
     * 2) Search inside Samsung Finder (com.samsung.android.app.galaxyfinder) and VERIFY launch
     * 3) If still not found/launched, open Google Play Store search automatically!
     */
    suspend fun findApp(query: String): AppLaunchResult {
        val clean = query.trim()
        if (clean.isEmpty()) return AppLaunchResult(false, "App name is empty")

        // Step 1: Direct package / alias / installed app launch
        val direct = openApp(clean)
        if (direct.success) return direct

        // Step 2: Samsung Finder (or One UI App Drawer Search fallback)
        var finderOpened = launchSamsungFinderPackage()
        val svc = AgentAccessibilityService.instance

        if (!finderOpened && svc != null) {
            svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
            SystemClock.sleep(500)
            val dm = svc.resources.displayMetrics
            svc.swipe(dm.widthPixels * 0.5f, dm.heightPixels * 0.78f, dm.widthPixels * 0.5f, dm.heightPixels * 0.25f, 260L)
            SystemClock.sleep(650)
            finderOpened = svc.findAndClickAny(listOf("Search", "Search apps", "Finder"), skipEditable = false)
            if (finderOpened) {
                Log.i(TAG, "Opened Samsung Finder via app-drawer Search bar")
            }
        }

        if (!finderOpened || svc == null || !waitForFocus()) {
            Log.i(TAG, "Finder unavailable/unfocused; opening Play Store for '$clean'")
            return openPlayStoreSearch(clean)
        }

        val typed = svc.setText(clean, submit = false)
        if (!typed) {
            Log.i(TAG, "Finder could not type '$clean'; opening Play Store")
            return openPlayStoreSearch(clean)
        }

        SystemClock.sleep(1500)
        // Skip recent/no-results/play-store suggestions; tap matching app result and VERIFY launch!
        val beforePkg = svc.activePackageName().lowercase()
        val tapped = svc.findAndTapAny(listOf(clean), skipEditable = true)
        if (tapped) {
            SystemClock.sleep(1150)
            val afterPkg = svc.activePackageName().lowercase()
            val launchedRealApp = afterPkg.isNotBlank() &&
                afterPkg != beforePkg &&
                !afterPkg.contains("galaxyfinder") &&
                !afterPkg.contains("launcher") &&
                !afterPkg.contains("honeyboard") &&
                !afterPkg.contains("galaxyagent")
            if (launchedRealApp) {
                return AppLaunchResult(true, "Found and launched '$clean' via Samsung Finder", afterPkg)
            }
        }

        // Step 3: Still not found/launched -> go straight to Play Store!
        Log.i(TAG, "'$clean' not installed via Samsung Finder; opening Play Store")
        return openPlayStoreSearch(clean)
    }

    /** Synchronous Finder helper: tries Samsung Finder package only (never opens Play Store unexpectedly). */
    private fun fallbackFinder(query: String): AppLaunchResult {
        val launchedFinder = launchSamsungFinderPackage()
        if (!launchedFinder) {
            return AppLaunchResult(false, "Could not launch Samsung Finder for '$query'")
        }

        val svc = AgentAccessibilityService.instance
            ?: return AppLaunchResult(
                true,
                "App '$query' not directly matched; opened Samsung Finder (enable Accessibility to auto-type)."
            )

        if (!waitForFocus()) {
            return AppLaunchResult(true, "Opened Samsung Finder for '$query' (tap Search to type)")
        }

        val typed = svc.setText(query, submit = false)
        if (!typed) {
            return AppLaunchResult(false, "Opened Samsung Finder for '$query', but failed to type into search box")
        }

        SystemClock.sleep(850)
        val clicked = svc.findAndClickAny(listOf(query), skipEditable = true)
        return if (clicked) {
            AppLaunchResult(true, "Found and opened '$query' via Samsung Finder")
        } else {
            AppLaunchResult(true, "Searched '$query' in Samsung Finder")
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
