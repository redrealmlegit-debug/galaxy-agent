package com.realm.galaxyagent

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/** Switchable Material Expressive launcher icon styles backed by manifest activity-alias entries. */
enum class AppIconVariant(
    val displayName: String,
    val aliasClassName: String,
    val bgStartHex: Long,
    val bgEndHex: Long,
    val accentHex: Long
) {
    EXPRESSIVE("Expressive", "com.realm.galaxyagent.MainActivityExpressive", 0xFF0A1633, 0xFF1E1042, 0xFF00E5FF),
    OCEAN("Ocean Teal", "com.realm.galaxyagent.MainActivityOcean", 0xFF06253A, 0xFF004F5B, 0xFF2DD4BF),
    LAVENDER("Lavender", "com.realm.galaxyagent.MainActivityLavender", 0xFF1F123B, 0xFF3B1A5A, 0xFFC4B5FD),
    MINT("Sage Mint", "com.realm.galaxyagent.MainActivityMint", 0xFF07261E, 0xFF0D4438, 0xFF6EE7B7),
    SUNSET("Sunset", "com.realm.galaxyagent.MainActivitySunset", 0xFF2E1418, 0xFF52202A, 0xFFFCD34D),
    OBSIDIAN("AMOLED", "com.realm.galaxyagent.MainActivityObsidian", 0xFF050608, 0xFF111622, 0xFFE2E8F0)
}

/** Switchable icon displayed inside the floating overlay pill. */
enum class PillIconStyle(val displayName: String, val glyph: String) {
    EXPRESSIVE_LOGO("Logo", "G"),
    SPARKLE("Sparkle", "✦"),
    ORBIT("Orbit", "◉"),
    FROST("Crystal", "❄"),
    MINIMAL_G("Minimal G", "G")
}

object AppIconManager {
    const val PREF_APP_ICON = "app_icon_variant"
    const val PREF_PILL_ICON = "pill_icon_style"

    fun getSavedAppIcon(context: Context): AppIconVariant {
        val prefs = context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(PREF_APP_ICON, AppIconVariant.EXPRESSIVE.name)
        return runCatching { AppIconVariant.valueOf(raw ?: "") }.getOrDefault(AppIconVariant.EXPRESSIVE)
    }

    fun getSavedPillIcon(context: Context): PillIconStyle {
        val prefs = context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(PREF_PILL_ICON, PillIconStyle.EXPRESSIVE_LOGO.name)
        return runCatching { PillIconStyle.valueOf(raw ?: "") }.getOrDefault(PillIconStyle.EXPRESSIVE_LOGO)
    }

    fun savePillIcon(context: Context, style: PillIconStyle) {
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(PREF_PILL_ICON, style.name)
            .apply()
    }

    fun applyAppIcon(context: Context, selected: AppIconVariant) {
        val prefs = context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(PREF_APP_ICON, selected.name).apply()
        val pm = context.packageManager
        for (variant in AppIconVariant.values()) {
            val state = if (variant == selected) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            runCatching {
                pm.setComponentEnabledSetting(
                    ComponentName(context.packageName, variant.aliasClassName),
                    state,
                    PackageManager.DONT_KILL_APP
                )
            }
        }
    }

    fun resolvePillDrawableRes(style: PillIconStyle): Int = when (style) {
        PillIconStyle.EXPRESSIVE_LOGO -> R.drawable.ic_pill_expressive
        PillIconStyle.SPARKLE -> R.drawable.ic_pill_sparkle
        PillIconStyle.ORBIT -> R.drawable.ic_pill_orbit
        PillIconStyle.FROST -> R.drawable.ic_pill_frost
        PillIconStyle.MINIMAL_G -> R.drawable.ic_launcher_monochrome
    }
}
