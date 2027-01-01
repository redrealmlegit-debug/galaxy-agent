package com.realm.galaxyagent

import android.content.Context
import android.graphics.Color as AndroidColor

enum class WidgetTheme(
    val displayName: String,
    val bgResId: Int,
    val accentHex: Int
) {
    CYAN("Cyan", R.drawable.widget_bg_cyan, AndroidColor.parseColor("#00E5FF")),
    VIOLET("Violet", R.drawable.widget_bg_violet, AndroidColor.parseColor("#A855F7")),
    MINT("Mint", R.drawable.widget_bg_mint, AndroidColor.parseColor("#64FFDA")),
    AMBER("Amber", R.drawable.widget_bg_amber, AndroidColor.parseColor("#FFAB40")),
    ROSE("Rose", R.drawable.widget_bg_rose, AndroidColor.parseColor("#FF5C8A")),
    OBSIDIAN("AMOLED", R.drawable.widget_bg_obsidian, AndroidColor.parseColor("#E2E8F0"))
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
    val selectedIds: List<String>
)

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
        WidgetAppShortcut("s_files", "My Files", WidgetAppGroup.SAMSUNG, "My Files"),
        WidgetAppShortcut("s_finder", "Finder", WidgetAppGroup.SAMSUNG, "Samsung Finder"),
        WidgetAppShortcut("s_camera", "Camera", WidgetAppGroup.SAMSUNG, "Camera"),
        WidgetAppShortcut("s_calendar", "Calendar", WidgetAppGroup.SAMSUNG, "Calendar")
    )

    private const val KEY_TITLE = "widget_title"
    private const val KEY_SUBTITLE = "widget_subtitle"
    private const val KEY_THEME = "widget_theme"
    private const val KEY_SLOTS = "widget_slots"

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
        return CustomWidgetConfig(title, subtitle, theme, parsed.ifEmpty { DEFAULT_SLOTS })
    }

    fun save(context: Context, config: CustomWidgetConfig) {
        val prefs = context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(KEY_TITLE, config.title.trim().ifBlank { "Galaxy Agent" })
            .putString(KEY_SUBTITLE, config.subtitle.trim())
            .putString(KEY_THEME, config.theme.name)
            .putString(KEY_SLOTS, config.selectedIds.take(4).joinToString(","))
            .apply()
    }

    fun byId(id: String): WidgetAppShortcut? = ALL_SHORTCUTS.firstOrNull { it.id == id }
}
