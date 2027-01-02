package com.realm.galaxyagent

import android.content.Context
import android.net.Uri
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONObject

enum class BackupFrequency(val displayName: String, val minIntervalMs: Long) {
    ON_CHANGE("On change", 0L),
    DAILY("Daily", 24L * 60L * 60L * 1000L),
    WEEKLY("Weekly", 7L * 24L * 60L * 60L * 1000L)
}

/**
 * Complete Backup & Restore manager inspired by the clean Import/Export & Automatic Backup screen:
 * - Manual JSON Export / Import via SAF
 * - Automatic backup keeping the newest 5 copies
 * - Optional "Include API keys" toggle
 * - Tracks last backup time & dirty flag when settings change
 */
object BackupManager {
    private const val PREF_AUTO_BACKUP = "backup_auto_enabled"
    private const val PREF_BACKUP_FREQ = "backup_frequency"
    private const val PREF_BACKUP_INCLUDE_KEYS = "backup_include_api_keys"
    private const val PREF_BACKUP_LAST_MS = "backup_last_timestamp_ms"
    private const val PREF_BACKUP_DIRTY = "backup_settings_dirty"
    private const val PREF_BACKUP_FOLDER_LABEL = "backup_folder_label"
    private const val MAX_KEEP = 5

    private val SECRET_KEY_NAMES = setOf(
        LlmClient.PREF_GEMINI_KEY,
        LlmClient.PREF_OPENAI_KEY,
        LlmClient.PREF_CLAUDE_KEY,
        LlmClient.PREF_OLLAMA_KEY,
        LlmClient.PREF_OPENROUTER_KEY,
        AppUpdater.KEY_GITHUB_TOKEN,
        "app_lock_salt",
        "app_lock_hash",
        "app_lock_enc_secret",
        "app_lock_sec_q",
        "app_lock_sec_a_enc",
        "app_lock_recovery_enc"
    )

    private val LOCK_EXCLUDED_ALWAYS = setOf(
        "app_lock_salt",
        "app_lock_hash",
        "app_lock_enc_secret",
        "app_lock_sec_q",
        "app_lock_sec_a_enc",
        "app_lock_recovery_enc",
        "app_lock_mode"
    )

    fun backupDir(context: Context): File {
        val base = context.getExternalFilesDir(null) ?: context.filesDir
        return File(base, "Galaxy Agent backups").apply { mkdirs() }
    }

    fun folderDisplayPath(context: Context): String {
        val prefs = context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(PREF_BACKUP_FOLDER_LABEL, null)?.takeIf { it.isNotBlank() }
            ?: backupDir(context).absolutePath.replace("/storage/emulated/0/Android/data/com.realm.galaxyagent/files/", ".../Galaxy Agent/")
    }

    fun isAutoEnabled(context: Context): Boolean =
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(PREF_AUTO_BACKUP, true)

    fun setAutoEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(PREF_AUTO_BACKUP, enabled).apply()
    }

    fun getFrequency(context: Context): BackupFrequency {
        val raw = context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .getString(PREF_BACKUP_FREQ, BackupFrequency.WEEKLY.name)
        return runCatching { BackupFrequency.valueOf(raw ?: "") }.getOrDefault(BackupFrequency.WEEKLY)
    }

    fun setFrequency(context: Context, freq: BackupFrequency) {
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(PREF_BACKUP_FREQ, freq.name).apply()
    }

    fun includeApiKeys(context: Context): Boolean =
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(PREF_BACKUP_INCLUDE_KEYS, false)

    fun setIncludeApiKeys(context: Context, include: Boolean) {
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(PREF_BACKUP_INCLUDE_KEYS, include).apply()
    }

    fun markDirty(context: Context) {
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(PREF_BACKUP_DIRTY, true).apply()
    }

    fun lastBackupMs(context: Context): Long =
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(PREF_BACKUP_LAST_MS, 0L)

    fun lastBackupLabel(context: Context): String {
        val last = lastBackupMs(context)
        if (last <= 0L) return "Last backup: Never"
        val diffMin = ((System.currentTimeMillis() - last).coerceAtLeast(0L) / 60_000L)
        return when {
            diffMin < 1L -> "Last backup: 0 min ago"
            diffMin < 60L -> "Last backup: $diffMin min ago"
            diffMin < 1440L -> "Last backup: ${diffMin / 60L}h ago"
            else -> "Last backup: ${diffMin / 1440L}d ago"
        }
    }

    fun listLocalBackups(context: Context): List<File> =
        backupDir(context)
            .listFiles { f -> f.isFile && f.name.endsWith(".json", true) }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()

    fun buildBackupJson(context: Context, includeKeys: Boolean = includeApiKeys(context)): String {
        val prefs = context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
        val root = JSONObject()
        root.put("app", "Galaxy Agent")
        root.put("schema", 1)
        root.put("created_at", System.currentTimeMillis())
        root.put("includes_keys", includeKeys)

        val values = JSONObject()
        for ((k, v) in prefs.all) {
            if (k in LOCK_EXCLUDED_ALWAYS) continue
            if (!includeKeys && k in SECRET_KEY_NAMES) continue
            when (v) {
                is Boolean -> values.put(k, JSONObject().put("t", "b").put("v", v))
                is Int -> values.put(k, JSONObject().put("t", "i").put("v", v))
                is Long -> values.put(k, JSONObject().put("t", "l").put("v", v))
                is Float -> values.put(k, JSONObject().put("t", "f").put("v", v.toDouble()))
                is String -> values.put(k, JSONObject().put("t", "s").put("v", v))
            }
        }
        root.put("prefs", values)
        return root.toString(2)
    }

    fun saveBackupNow(context: Context, includeKeys: Boolean = includeApiKeys(context)): Pair<Boolean, String> {
        return try {
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val file = File(backupDir(context), "galaxy_agent_backup_$stamp.json")
            file.writeText(buildBackupJson(context, includeKeys))
            // Keep only the newest MAX_KEEP backups.
            val all = listLocalBackups(context)
            if (all.size > MAX_KEEP) {
                all.drop(MAX_KEEP).forEach { runCatching { it.delete() } }
            }
            context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putLong(PREF_BACKUP_LAST_MS, System.currentTimeMillis())
                .putBoolean(PREF_BACKUP_DIRTY, false)
                .apply()
            true to "Saved backup (${file.name})"
        } catch (e: Exception) {
            false to "Backup failed: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    fun maybeRunAutoBackup(context: Context) {
        if (!isAutoEnabled(context)) return
        val prefs = context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
        val dirty = prefs.getBoolean(PREF_BACKUP_DIRTY, false)
        val last = prefs.getLong(PREF_BACKUP_LAST_MS, 0L)
        val freq = getFrequency(context)
        val due = when (freq) {
            BackupFrequency.ON_CHANGE -> dirty
            else -> dirty || (System.currentTimeMillis() - last >= freq.minIntervalMs)
        }
        if (due) saveBackupNow(context)
    }

    fun exportToUri(context: Context, uri: Uri): Pair<Boolean, String> {
        return try {
            val json = buildBackupJson(context, includeApiKeys(context))
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(json.toByteArray(Charsets.UTF_8))
            } ?: return false to "Could not open destination file"
            context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE).edit()
                .putLong(PREF_BACKUP_LAST_MS, System.currentTimeMillis())
                .putBoolean(PREF_BACKUP_DIRTY, false)
                .apply()
            true to "Exported settings backup successfully"
        } catch (e: Exception) {
            false to "Export failed: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    fun importFromUri(context: Context, uri: Uri): Pair<Boolean, String> {
        return try {
            val raw = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: return false to "Could not read backup file"
            val root = JSONObject(raw)
            val prefsObj = root.optJSONObject("prefs") ?: return false to "Invalid Galaxy Agent backup file"
            val edit = context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE).edit()
            var count = 0
            val keys = prefsObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                if (k in LOCK_EXCLUDED_ALWAYS) continue
                val entry = prefsObj.optJSONObject(k) ?: continue
                when (entry.optString("t")) {
                    "b" -> { edit.putBoolean(k, entry.optBoolean("v")); count++ }
                    "i" -> { edit.putInt(k, entry.optInt("v")); count++ }
                    "l" -> { edit.putLong(k, entry.optLong("v")); count++ }
                    "f" -> { edit.putFloat(k, entry.optDouble("v").toFloat()); count++ }
                    "s" -> { edit.putString(k, entry.optString("v")); count++ }
                }
            }
            edit.apply()
            true to "Restored $count settings — restart or refresh tabs to see all changes"
        } catch (e: Exception) {
            false to "Import failed: ${e.message ?: e.javaClass.simpleName}"
        }
    }
}
