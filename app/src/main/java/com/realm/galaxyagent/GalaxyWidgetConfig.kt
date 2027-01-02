package com.realm.galaxyagent

import android.content.Context
import android.graphics.Color as AndroidColor
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject

/** Multiple Pixel-inspired & expressive home-screen widget layouts. */
enum class WidgetStyle(val displayName: String, val shortHint: String) {
    PILL_HUB("Expressive Hub", "Title, Mic/Live & 4 app icons"),
    BENTO_GRID("Bento 2×2", "Sculpted 2×2 expressive app tiles"),
    AT_A_GLANCE("Glance + Bar", "Date greeting, Ask bar & 4 apps"),
    COMPACT_DOCK("Compact Pill", "Minimal floating dock capsule")
}

enum class WidgetTheme(
    val displayName: String,
    val bgResId: Int,
    val accentHex: Int,
    val bgStartHex: Int,
    val bgEndHex: Int
) {
    EXPRESSIVE_SYNC("Match Theme", R.drawable.widget_bg_cyan, AndroidColor.parseColor("#80D8FF"), AndroidColor.parseColor("#0D1526"), AndroidColor.parseColor("#040812")),
    CYAN("Aurora", R.drawable.widget_bg_cyan, AndroidColor.parseColor("#00E5FF"), AndroidColor.parseColor("#081426"), AndroidColor.parseColor("#040812")),
    VIOLET("Lavender", R.drawable.widget_bg_violet, AndroidColor.parseColor("#C4B5FD"), AndroidColor.parseColor("#18102E"), AndroidColor.parseColor("#070512")),
    MINT("Sage Mint", R.drawable.widget_bg_mint, AndroidColor.parseColor("#6EE7B7"), AndroidColor.parseColor("#071D1A"), AndroidColor.parseColor("#030B0A")),
    AMBER("Warm Coral", R.drawable.widget_bg_amber, AndroidColor.parseColor("#FCD34D"), AndroidColor.parseColor("#24140D"), AndroidColor.parseColor("#0D0706")),
    ROSE("Berry Rose", R.drawable.widget_bg_rose, AndroidColor.parseColor("#FDA4AF"), AndroidColor.parseColor("#240C18"), AndroidColor.parseColor("#0B0409")),
    OBSIDIAN("AMOLED", R.drawable.widget_bg_obsidian, AndroidColor.parseColor("#E2E8F0"), AndroidColor.parseColor("#0B0E17"), AndroidColor.parseColor("#020307"))
}

enum class WidgetAppGroup(val label: String) { GOOGLE("Google Apps"), SAMSUNG("Samsung Apps") }

data class WidgetAppShortcut(
    val id: String,
    val label: String,
    val group: WidgetAppGroup,
    val queryOrPackage: String
)

data class CustomWidgetConfig(
    val title: String,
    val subtitle: String,
    val theme: WidgetTheme,
    val selectedIds: List<String>,
    val style: WidgetStyle = WidgetStyle.PILL_HUB,
    val customShortcuts: List<Pair<String, String>> = emptyList(),
    val customAccentHex: Int? = null,
    val customBgStartHex: Int? = null,
    val customBgEndHex: Int? = null
) {
    fun effectiveAccent(context: Context? = null): Int {
        customAccentHex?.let { return it }
        if (theme == WidgetTheme.EXPRESSIVE_SYNC && context != null) {
            return WidgetCatalog.resolveSyncedPalette(context).first
        }
        return theme.accentHex
    }

    fun effectiveBgStart(context: Context? = null): Int {
        customBgStartHex?.let { return it }
        if (theme == WidgetTheme.EXPRESSIVE_SYNC && context != null) {
            return WidgetCatalog.resolveSyncedPalette(context).second
        }
        return theme.bgStartHex
    }

    fun effectiveBgEnd(context: Context? = null): Int {
        customBgEndHex?.let { return it }
        if (theme == WidgetTheme.EXPRESSIVE_SYNC && context != null) {
            return WidgetCatalog.resolveSyncedPalette(context).third
        }
        return theme.bgEndHex
    }

    fun resolvedShortcuts(): List<Pair<String, String>> {
        if (customShortcuts.isNotEmpty()) return customShortcuts.take(4)
        return selectedIds.mapNotNull { WidgetCatalog.byId(it)?.let { s -> s.label to s.queryOrPackage } }.take(4)
    }
}

object WidgetCatalog {
    val ALL_SHORTCUTS = listOf(
        // Google Apps
        WidgetAppShortcut("g_photos", "Photos", WidgetAppGroup.GOOGLE, "Google Photos"),
        WidgetAppShortcut("g_youtube", "YouTube", WidgetAppGroup.GOOGLE, "YouTube"),
        WidgetAppShortcut("g_morphe", "YT Morphe", WidgetAppGroup.GOOGLE, "YouTube Morphe"),
        WidgetAppShortcut("g_gmail", "Gmail", WidgetAppGroup.GOOGLE, "Gmail"),
        WidgetAppShortcut("g_maps", "Maps", WidgetAppGroup.GOOGLE, "Google Maps"),
        WidgetAppShortcut("g_chrome", "Chrome", WidgetAppGroup.GOOGLE, "Chrome"),
        WidgetAppShortcut("g_drive", "Drive", WidgetAppGroup.GOOGLE, "Google Drive"),
        WidgetAppShortcut("g_play", "Play Store", WidgetAppGroup.GOOGLE, "Play Store"),
        // Samsung Apps
        WidgetAppShortcut("s_gallery", "Gallery", WidgetAppGroup.SAMSUNG, "Samsung Gallery"),
        WidgetAppShortcut("s_clock", "Clock", WidgetAppGroup.SAMSUNG, "Clock"),
        WidgetAppShortcut("s_routines", "Routines", WidgetAppGroup.SAMSUNG, "Modes and Routines"),
        WidgetAppShortcut("s_reminder", "Reminder", WidgetAppGroup.SAMSUNG, "Samsung Reminder"),
        WidgetAppShortcut("s_files", "My Files", WidgetAppGroup.SAMSUNG, "My Files"),
        WidgetAppShortcut("s_finder", "Finder", WidgetAppGroup.SAMSUNG, "com.samsung.android.app.galaxyfinder"),
        WidgetAppShortcut("s_camera", "Camera", WidgetAppGroup.SAMSUNG, "Camera"),
        WidgetAppShortcut("s_calendar", "Calendar", WidgetAppGroup.SAMSUNG, "Calendar")
    )

    private const val KEY_TITLE = "widget_title"
    private const val KEY_SUBTITLE = "widget_subtitle"
    private const val KEY_THEME = "widget_theme"
    private const val KEY_STYLE = "widget_style"
    private const val KEY_SLOTS = "widget_slots"
    private const val KEY_CUSTOM_SHORTCUTS = "widget_custom_shortcuts_json"
    private const val KEY_CUSTOM_ACCENT = "widget_custom_accent"
    private const val KEY_CUSTOM_BG_START = "widget_custom_bg_start"
    private const val KEY_CUSTOM_BG_END = "widget_custom_bg_end"

    private val DEFAULT_SLOTS = listOf("g_photos", "s_gallery", "s_clock", "g_youtube")

    /** Resolves (accent, bgStart, bgEnd) matching the user's active ExpressivePalette (incl. Android 12+ wallpaper colors). */
    fun resolveSyncedPalette(context: Context): Triple<Int, Int, Int> {
        val prefs = context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString("expressive_palette", ExpressivePalette.DYNAMIC.name)
        val pal = runCatching { ExpressivePalette.valueOf(raw ?: "") }.getOrDefault(ExpressivePalette.DYNAMIC)
        return when (pal) {
            ExpressivePalette.DYNAMIC -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    runCatching {
                        val accent = context.getColor(android.R.color.system_accent1_200)
                        val bgStart = context.getColor(android.R.color.system_neutral1_900)
                        val bgEnd = context.getColor(android.R.color.system_neutral1_1000)
                        Triple(accent, bgStart, bgEnd)
                    }.getOrElse {
                        Triple(AndroidColor.parseColor("#80D8FF"), AndroidColor.parseColor("#0D1526"), AndroidColor.parseColor("#040812"))
                    }
                } else {
                    Triple(AndroidColor.parseColor("#00E5FF"), AndroidColor.parseColor("#081426"), AndroidColor.parseColor("#040812"))
                }
            }
            ExpressivePalette.OCEAN_TEAL -> Triple(AndroidColor.parseColor("#2DD4BF"), AndroidColor.parseColor("#08243E"), AndroidColor.parseColor("#004E5C"))
            ExpressivePalette.AURORA -> Triple(AndroidColor.parseColor("#00E5FF"), AndroidColor.parseColor("#081426"), AndroidColor.parseColor("#040812"))
            ExpressivePalette.LAVENDER -> Triple(AndroidColor.parseColor("#C4B5FD"), AndroidColor.parseColor("#18102E"), AndroidColor.parseColor("#070512"))
            ExpressivePalette.EMERALD -> Triple(AndroidColor.parseColor("#6EE7B7"), AndroidColor.parseColor("#071D1A"), AndroidColor.parseColor("#030B0A"))
            ExpressivePalette.SUNSET -> Triple(AndroidColor.parseColor("#FCD34D"), AndroidColor.parseColor("#24140D"), AndroidColor.parseColor("#0D0706"))
            ExpressivePalette.BERRY_ROSE -> Triple(AndroidColor.parseColor("#FDA4AF"), AndroidColor.parseColor("#240C18"), AndroidColor.parseColor("#0B0409"))
            ExpressivePalette.MIDNIGHT_INDIGO -> Triple(AndroidColor.parseColor("#818CF8"), AndroidColor.parseColor("#0D1128"), AndroidColor.parseColor("#050714"))
            ExpressivePalette.CYBER_LIME -> Triple(AndroidColor.parseColor("#A3E635"), AndroidColor.parseColor("#0B180E"), AndroidColor.parseColor("#050B06"))
            ExpressivePalette.SOLAR_GOLD -> Triple(AndroidColor.parseColor("#FBBF24"), AndroidColor.parseColor("#1A1308"), AndroidColor.parseColor("#0B0803"))
            ExpressivePalette.CRIMSON_NOIR -> Triple(AndroidColor.parseColor("#F43F5E"), AndroidColor.parseColor("#1B090F"), AndroidColor.parseColor("#0A0306"))
            ExpressivePalette.OBSIDIAN -> Triple(AndroidColor.parseColor("#E2E8F0"), AndroidColor.parseColor("#0B0E17"), AndroidColor.parseColor("#020307"))
        }
    }

    fun load(context: Context): CustomWidgetConfig {
        val prefs = context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
        val title = prefs.getString(KEY_TITLE, "Galaxy Agent")?.takeIf { it.isNotBlank() } ?: "Galaxy Agent"
        val subtitle = prefs.getString(KEY_SUBTITLE, "Google & Samsung Quick Hub") ?: "Google & Samsung Quick Hub"
        val themeName = prefs.getString(KEY_THEME, WidgetTheme.EXPRESSIVE_SYNC.name)
        val theme = runCatching { WidgetTheme.valueOf(themeName ?: "") }.getOrDefault(WidgetTheme.EXPRESSIVE_SYNC)
        val styleName = prefs.getString(KEY_STYLE, WidgetStyle.PILL_HUB.name)
        val style = runCatching { WidgetStyle.valueOf(styleName ?: "") }.getOrDefault(WidgetStyle.PILL_HUB)
        val rawSlots = prefs.getString(KEY_SLOTS, DEFAULT_SLOTS.joinToString(",")) ?: ""
        val parsed = rawSlots.split(',')
            .map { it.trim() }
            .filter { id -> ALL_SHORTCUTS.any { it.id == id } }
            .distinct()
            .take(4)

        val customList = mutableListOf<Pair<String, String>>()
        val customJson = prefs.getString(KEY_CUSTOM_SHORTCUTS, "") ?: ""
        if (customJson.isNotBlank()) {
            runCatching {
                val arr = JSONArray(customJson)
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val l = o.optString("label", "").trim()
                    val q = o.optString("query", "").trim()
                    if (l.isNotEmpty() && q.isNotEmpty()) customList.add(l to q)
                }
            }
        }
        val accent = if (prefs.contains(KEY_CUSTOM_ACCENT)) prefs.getInt(KEY_CUSTOM_ACCENT, theme.accentHex) else null
        val bgStart = if (prefs.contains(KEY_CUSTOM_BG_START)) prefs.getInt(KEY_CUSTOM_BG_START, theme.bgStartHex) else null
        val bgEnd = if (prefs.contains(KEY_CUSTOM_BG_END)) prefs.getInt(KEY_CUSTOM_BG_END, theme.bgEndHex) else null

        return CustomWidgetConfig(
            title = title,
            subtitle = subtitle,
            theme = theme,
            selectedIds = parsed.ifEmpty { DEFAULT_SLOTS },
            style = style,
            customShortcuts = customList,
            customAccentHex = accent,
            customBgStartHex = bgStart,
            customBgEndHex = bgEnd
        )
    }

    fun save(context: Context, config: CustomWidgetConfig) {
        val prefs = context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
        val arr = JSONArray()
        for ((l, q) in config.customShortcuts.take(4)) {
            arr.put(JSONObject().put("label", l).put("query", q))
        }
        val edit = prefs.edit()
            .putString(KEY_TITLE, config.title.trim().ifBlank { "Galaxy Agent" })
            .putString(KEY_SUBTITLE, config.subtitle.trim())
            .putString(KEY_THEME, config.theme.name)
            .putString(KEY_STYLE, config.style.name)
            .putString(KEY_SLOTS, config.selectedIds.take(4).joinToString(","))
            .putString(KEY_CUSTOM_SHORTCUTS, arr.toString())
        if (config.customAccentHex != null) edit.putInt(KEY_CUSTOM_ACCENT, config.customAccentHex) else edit.remove(KEY_CUSTOM_ACCENT)
        if (config.customBgStartHex != null) edit.putInt(KEY_CUSTOM_BG_START, config.customBgStartHex) else edit.remove(KEY_CUSTOM_BG_START)
        if (config.customBgEndHex != null) edit.putInt(KEY_CUSTOM_BG_END, config.customBgEndHex) else edit.remove(KEY_CUSTOM_BG_END)
        edit.apply()
    }

    fun parseAiWidgetJson(raw: String): CustomWidgetConfig? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return try {
            val obj = JSONObject(raw.substring(start, end + 1))
            val title = obj.optString("title", "Galaxy Hub").trim().ifBlank { "Galaxy Hub" }
            val subtitle = obj.optString("subtitle", "AI Custom Widget").trim()
            val themeName = obj.optString("theme", "EXPRESSIVE_SYNC").trim().uppercase()
            val theme = runCatching { WidgetTheme.valueOf(themeName) }.getOrDefault(WidgetTheme.EXPRESSIVE_SYNC)
            val styleName = obj.optString("style", "PILL_HUB").trim().uppercase()
            val style = runCatching { WidgetStyle.valueOf(styleName) }.getOrDefault(WidgetStyle.PILL_HUB)
            val accent = parseHexColor(obj.optString("accent_hex", ""))
            val bgStart = parseHexColor(obj.optString("bg_start", ""))
            val bgEnd = parseHexColor(obj.optString("bg_end", ""))
            val shortcuts = mutableListOf<Pair<String, String>>()
            val arr = obj.optJSONArray("shortcuts")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val s = arr.optJSONObject(i) ?: continue
                    val l = s.optString("label", "").trim()
                    val q = s.optString("query", l).trim()
                    if (l.isNotEmpty() && q.isNotEmpty()) shortcuts.add(l.take(12) to q)
                }
            }
            CustomWidgetConfig(
                title = title.take(24),
                subtitle = subtitle.take(36),
                theme = theme,
                selectedIds = listOf("g_photos", "s_gallery", "s_clock", "g_youtube"),
                style = style,
                customShortcuts = shortcuts.take(4),
                customAccentHex = accent,
                customBgStartHex = bgStart,
                customBgEndHex = bgEnd
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun parseHexColor(raw: String): Int? {
        val s = raw.trim()
        if (!s.startsWith("#")) return null
        return runCatching { AndroidColor.parseColor(s) }.getOrNull()
    }

    fun byId(id: String): WidgetAppShortcut? = ALL_SHORTCUTS.firstOrNull { it.id == id }
}
