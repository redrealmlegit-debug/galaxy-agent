package com.realm.galaxyagent

import android.content.Context
import android.graphics.Color as AndroidColor
import org.json.JSONArray
import org.json.JSONObject

enum class WidgetTheme(
    val displayName: String,
    val bgResId: Int,
    val accentHex: Int,
    val bgStartHex: Int,
    val bgEndHex: Int
) {
    CYAN("Cyan", R.drawable.widget_bg_cyan, AndroidColor.parseColor("#00E5FF"), AndroidColor.parseColor("#081426"), AndroidColor.parseColor("#040812")),
    VIOLET("Violet", R.drawable.widget_bg_violet, AndroidColor.parseColor("#A855F7"), AndroidColor.parseColor("#160D2E"), AndroidColor.parseColor("#060712")),
    MINT("Mint", R.drawable.widget_bg_mint, AndroidColor.parseColor("#64FFDA"), AndroidColor.parseColor("#071D1B"), AndroidColor.parseColor("#030C0C")),
    AMBER("Amber", R.drawable.widget_bg_amber, AndroidColor.parseColor("#FFAB40"), AndroidColor.parseColor("#241707"), AndroidColor.parseColor("#0D0903")),
    ROSE("Rose", R.drawable.widget_bg_rose, AndroidColor.parseColor("#FF5C8A"), AndroidColor.parseColor("#240B1A"), AndroidColor.parseColor("#0B0409")),
    OBSIDIAN("AMOLED", R.drawable.widget_bg_obsidian, AndroidColor.parseColor("#E2E8F0"), AndroidColor.parseColor("#0B0E17"), AndroidColor.parseColor("#030408"))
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
    val customShortcuts: List<Pair<String, String>> = emptyList(),
    val customAccentHex: Int? = null,
    val customBgStartHex: Int? = null,
    val customBgEndHex: Int? = null
) {
    fun effectiveAccent(): Int = customAccentHex ?: theme.accentHex
    fun effectiveBgStart(): Int = customBgStartHex ?: theme.bgStartHex
    fun effectiveBgEnd(): Int = customBgEndHex ?: theme.bgEndHex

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
    private const val KEY_SLOTS = "widget_slots"
    private const val KEY_CUSTOM_SHORTCUTS = "widget_custom_shortcuts_json"
    private const val KEY_CUSTOM_ACCENT = "widget_custom_accent"
    private const val KEY_CUSTOM_BG_START = "widget_custom_bg_start"
    private const val KEY_CUSTOM_BG_END = "widget_custom_bg_end"

    private val DEFAULT_SLOTS = listOf("g_photos", "s_gallery", "s_clock", "g_youtube")

    fun load(context: Context): CustomWidgetConfig {
        val prefs = context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
        val title = prefs.getString(KEY_TITLE, "Galaxy Agent")?.takeIf { it.isNotBlank() } ?: "Galaxy Agent"
        val subtitle = prefs.getString(KEY_SUBTITLE, "Google & Samsung Quick Hub") ?: "Google & Samsung Quick Hub"
        val themeName = prefs.getString(KEY_THEME, WidgetTheme.CYAN.name)
        val theme = runCatching { WidgetTheme.valueOf(themeName ?: "") }.getOrDefault(WidgetTheme.CYAN)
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
            val themeName = obj.optString("theme", "CYAN").trim().uppercase()
            val theme = runCatching { WidgetTheme.valueOf(themeName) }.getOrDefault(WidgetTheme.CYAN)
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
                    if (l.isNotEmpty() && q.isNotEmpty()) shortcuts.add(l.take(14) to q)
                }
            }
            CustomWidgetConfig(
                title = title.take(28),
                subtitle = subtitle.take(42),
                theme = theme,
                selectedIds = listOf("g_photos", "s_gallery", "s_clock", "g_youtube"),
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
