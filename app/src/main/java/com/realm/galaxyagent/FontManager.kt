package com.realm.galaxyagent

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.FontFamily
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

/** Built-in font choices plus imported .ttf/.otf/.zip font packs. */
enum class AppFontChoice(val displayName: String) {
    SYSTEM("System"),
    COMIC_SANS("Comic Sans"),
    ROUNDED("Rounded"),
    SERIF("Serif"),
    MONO("Mono"),
    CONDENSED("Condensed"),
    LIGHT("Light"),
    CUSTOM("Custom (ZIP)")
}

data class FontImportResult(
    val success: Boolean,
    val message: String,
    val importedFiles: List<File> = emptyList()
)

object FontManager {
    const val PREF_FONT_CHOICE = "visual_font_choice"
    const val PREF_CUSTOM_FONT_PATH = "visual_custom_font_path"
    const val PREF_UI_SCALE = "visual_ui_scale"

    private fun fontsDir(context: Context): File = File(context.filesDir, "custom_fonts").apply { mkdirs() }

    fun listImportedFonts(context: Context): List<File> {
        return fontsDir(context)
            .listFiles { f -> f.isFile && (f.extension.equals("ttf", true) || f.extension.equals("otf", true)) }
            ?.sortedBy { it.name.lowercase() }
            ?: emptyList()
    }

    fun getSavedFontChoice(context: Context): AppFontChoice {
        val raw = context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .getString(PREF_FONT_CHOICE, AppFontChoice.SYSTEM.name)
        return runCatching { AppFontChoice.valueOf(raw ?: "") }.getOrDefault(AppFontChoice.SYSTEM)
    }

    fun getSavedCustomFontPath(context: Context): String {
        return context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .getString(PREF_CUSTOM_FONT_PATH, "") ?: ""
    }

    fun saveFontSelection(context: Context, choice: AppFontChoice, customPath: String? = null) {
        val edit = context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(PREF_FONT_CHOICE, choice.name)
        if (customPath != null) edit.putString(PREF_CUSTOM_FONT_PATH, customPath)
        edit.apply()
    }

    fun getSavedUiScale(context: Context): Float {
        return context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .getFloat(PREF_UI_SCALE, 1.0f)
            .coerceIn(0.82f, 1.24f)
    }

    fun saveUiScale(context: Context, scale: Float) {
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putFloat(PREF_UI_SCALE, scale.coerceIn(0.82f, 1.24f))
            .apply()
    }

    /** Imports a single .ttf/.otf font OR safely extracts all .ttf/.otf fonts inside a .zip pack. */
    fun importFontsFromUri(context: Context, uri: Uri, displayName: String?): FontImportResult {
        val dir = fontsDir(context)
        val safeName = (displayName ?: "font_${System.currentTimeMillis()}").replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val imported = mutableListOf<File>()
        return try {
            val isZip = safeName.endsWith(".zip", true) ||
                (context.contentResolver.getType(uri)?.contains("zip", true) == true)

            if (isZip) {
                context.contentResolver.openInputStream(uri)?.use { rawIn ->
                    ZipInputStream(rawIn).use { zis ->
                        val canonicalRoot = dir.canonicalPath + File.separator
                        while (true) {
                            val entry = zis.nextEntry ?: break
                            if (!entry.isDirectory) {
                                val baseName = File(entry.name).name.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                                val ext = baseName.substringAfterLast('.', "").lowercase()
                                if (ext == "ttf" || ext == "otf") {
                                    val target = File(dir, baseName)
                                    // Protect against Zip Slip path traversal.
                                    if (target.canonicalPath.startsWith(canonicalRoot)) {
                                        FileOutputStream(target).use { out ->
                                            val buf = ByteArray(8192)
                                            var total = 0L
                                            while (true) {
                                                val read = zis.read(buf)
                                                if (read <= 0) break
                                                total += read
                                                if (total > 24L * 1024L * 1024L) break // 24MB safety cap per font
                                                out.write(buf, 0, read)
                                            }
                                        }
                                        if (target.length() > 128L) imported.add(target)
                                    }
                                }
                            }
                            zis.closeEntry()
                        }
                    }
                } ?: return FontImportResult(false, "Could not open selected ZIP file")

                if (imported.isEmpty()) {
                    return FontImportResult(false, "No .ttf or .otf fonts found inside ZIP")
                }
                saveFontSelection(context, AppFontChoice.CUSTOM, imported.first().absolutePath)
                FontImportResult(true, "Imported ${imported.size} font(s) from ZIP — applied ${imported.first().name}", imported)
            } else {
                val outName = if (safeName.endsWith(".ttf", true) || safeName.endsWith(".otf", true)) safeName else "$safeName.ttf"
                val target = File(dir, outName)
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(target).use { output -> input.copyTo(output) }
                } ?: return FontImportResult(false, "Could not read font file")
                if (target.length() < 128L) {
                    target.delete()
                    return FontImportResult(false, "Selected font file looks empty/invalid")
                }
                saveFontSelection(context, AppFontChoice.CUSTOM, target.absolutePath)
                FontImportResult(true, "Imported & applied font: ${target.name}", listOf(target))
            }
        } catch (e: Exception) {
            FontImportResult(false, "Font import failed: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    fun resolveFontFamily(context: Context, choice: AppFontChoice, customPath: String): FontFamily {
        return when (choice) {
            AppFontChoice.SYSTEM -> FontFamily.Default
            AppFontChoice.COMIC_SANS -> {
                // Prefer any imported comic font first, otherwise Android's built-in playful "casual" typeface!
                val comicImported = listImportedFonts(context).firstOrNull {
                    it.name.contains("comic", true) || it.name.contains("balsamiq", true)
                }
                if (comicImported != null) {
                    runCatching { FontFamily(Typeface.createFromFile(comicImported)) }.getOrNull()
                        ?: FontFamily(Typeface.create("casual", Typeface.NORMAL))
                } else {
                    runCatching { FontFamily(Typeface.create("casual", Typeface.NORMAL)) }.getOrDefault(FontFamily.Cursive)
                }
            }
            AppFontChoice.ROUNDED -> runCatching {
                FontFamily(Typeface.create("sans-serif-rounded", Typeface.NORMAL))
            }.getOrElse {
                runCatching { FontFamily(Typeface.create("casual", Typeface.NORMAL)) }.getOrDefault(FontFamily.Default)
            }
            AppFontChoice.SERIF -> FontFamily.Serif
            AppFontChoice.MONO -> FontFamily.Monospace
            AppFontChoice.CONDENSED -> runCatching {
                FontFamily(Typeface.create("sans-serif-condensed", Typeface.NORMAL))
            }.getOrDefault(FontFamily.Default)
            AppFontChoice.LIGHT -> runCatching {
                FontFamily(Typeface.create("sans-serif-light", Typeface.NORMAL))
            }.getOrDefault(FontFamily.Default)
            AppFontChoice.CUSTOM -> {
                val f = File(customPath).takeIf { customPath.isNotBlank() && it.exists() }
                    ?: listImportedFonts(context).firstOrNull()
                if (f != null) {
                    runCatching { FontFamily(Typeface.createFromFile(f)) }.getOrDefault(FontFamily.Default)
                } else {
                    FontFamily.Default
                }
            }
        }
    }

    fun buildTypography(family: FontFamily): Typography {
        val base = Typography()
        return Typography(
            displayLarge = base.displayLarge.copy(fontFamily = family),
            displayMedium = base.displayMedium.copy(fontFamily = family),
            displaySmall = base.displaySmall.copy(fontFamily = family),
            headlineLarge = base.headlineLarge.copy(fontFamily = family),
            headlineMedium = base.headlineMedium.copy(fontFamily = family),
            headlineSmall = base.headlineSmall.copy(fontFamily = family),
            titleLarge = base.titleLarge.copy(fontFamily = family),
            titleMedium = base.titleMedium.copy(fontFamily = family),
            titleSmall = base.titleSmall.copy(fontFamily = family),
            bodyLarge = base.bodyLarge.copy(fontFamily = family),
            bodyMedium = base.bodyMedium.copy(fontFamily = family),
            bodySmall = base.bodySmall.copy(fontFamily = family),
            labelLarge = base.labelLarge.copy(fontFamily = family),
            labelMedium = base.labelMedium.copy(fontFamily = family),
            labelSmall = base.labelSmall.copy(fontFamily = family)
        )
    }
}
