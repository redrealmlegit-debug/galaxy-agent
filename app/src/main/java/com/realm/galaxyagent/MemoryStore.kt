package com.realm.galaxyagent

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class MemoryEntry(
    val id: Long,
    val text: String,
    val createdAt: Long = System.currentTimeMillis()
)

/** Persistent user memory store injected into LLM prompts so Galaxy Agent remembers preferences. */
class MemoryStore(context: Context) {
    companion object {
        private const val KEY_MEMORIES = "user_memories_json"
        private const val MAX_MEMORIES = 60
    }

    private val prefs = context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)

    fun list(): List<MemoryEntry> {
        val raw = prefs.getString(KEY_MEMORIES, "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            val out = mutableListOf<MemoryEntry>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val txt = o.optString("text", "").trim()
                if (txt.isEmpty()) continue
                out.add(
                    MemoryEntry(
                        id = o.optLong("id", i.toLong()),
                        text = txt,
                        createdAt = o.optLong("createdAt", 0L)
                    )
                )
            }
            out.sortedByDescending { it.createdAt }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun add(rawText: String): MemoryEntry? {
        val clean = rawText.trim()
        if (clean.isEmpty()) return null
        val current = list().toMutableList()
        if (current.any { it.text.equals(clean, ignoreCase = true) }) {
            return current.first { it.text.equals(clean, ignoreCase = true) }
        }
        val entry = MemoryEntry(id = System.currentTimeMillis(), text = clean)
        current.add(0, entry)
        save(current.take(MAX_MEMORIES))
        return entry
    }

    fun remove(id: Long) {
        save(list().filterNot { it.id == id })
    }

    fun removeMatching(query: String): Int {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return 0
        val before = list()
        val remaining = before.filterNot { it.text.lowercase().contains(q) }
        val removed = before.size - remaining.size
        if (removed > 0) save(remaining)
        return removed
    }

    fun clearAll() = save(emptyList())

    fun asPromptBlock(): String {
        val items = list()
        if (items.isEmpty()) return ""
        return buildString {
            append("USER MEMORY (preferences & facts to honor):\n")
            for (item in items.take(25)) {
                append("- ").append(item.text).append('\n')
            }
        }
    }

    private fun save(items: List<MemoryEntry>) {
        val arr = JSONArray()
        for (item in items) {
            arr.put(
                JSONObject()
                    .put("id", item.id)
                    .put("text", item.text)
                    .put("createdAt", item.createdAt)
            )
        }
        prefs.edit().putString(KEY_MEMORIES, arr.toString()).apply()
    }
}
