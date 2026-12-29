package com.realm.galaxyagent

import android.content.SharedPreferences
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

enum class LlmMode { LOCAL, GEMINI }

class LlmClient(private val prefs: SharedPreferences) {

    private val apiKey by lazy { prefs.getString("gemini_key", "") ?: "" }
    private val mode by lazy {
        runCatching { enumValueOf<LlmMode>(prefs.getString("llm_mode", "LOCAL") ?: "LOCAL") }
            .getOrDefault(LlmMode.LOCAL)
    }
    private val systemPrompt =
        "You are a UI automation assistant. Always produce output in compact JSON format: {\"action\":\"open_app|tap|type|back|home|done\",\"target\":\"\",\"x\":0,\"y\":0,\"text\":\"\"}. Do not output any other text."

    suspend fun ask(screenContext: String): String = withContext(Dispatchers.IO) {
        val endpoints = when (mode) {
            LlmMode.LOCAL -> listOf("http://127.0.0.1:8080/v1/chat/completions")
            LlmMode.GEMINI -> {
                if (apiKey.isBlank()) return@withContext "Error: Gemini API key not set"
                listOf(
                    "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent?key=$apiKey",
                    "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.1-flash-lite:generateContent?key=$apiKey"
                )
            }
        }
        val userPrompt = JSONObject.quote("$systemPrompt\n$screenContext")
        val body = when (mode) {
            LlmMode.LOCAL -> """{"messages":[{"role":"system","content":$userPrompt}],"model":"local"}"""
            LlmMode.GEMINI -> """{"contents":[{"parts":[{"text":$userPrompt}]}]}"""
        }

        var lastError = ""
        for (ep in endpoints) {
            var conn: HttpURLConnection? = null
            try {
                conn = URL(ep).openConnection() as HttpURLConnection
                conn.connectTimeout = 30000
                conn.readTimeout = 30000
                conn.requestMethod = "POST"
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setRequestProperty("Accept", "application/json")
                conn.doOutput = true
                conn.outputStream.use { it.write(body.toByteArray()) }
                if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                    lastError = readStream(conn.errorStream)
                    continue
                }
                val resp = readStream(conn.inputStream)
                return@withContext when (mode) {
                    LlmMode.LOCAL -> extractLocal(resp)
                    LlmMode.GEMINI -> extractGemini(resp)
                }
            } catch (e: IOException) {
                lastError = e.message ?: "Network error"
            } catch (e: Exception) {
                lastError = e.message ?: "Unknown error"
            } finally {
                conn?.disconnect()
            }
        }
        "Error: $lastError"
    }

    private fun readStream(ist: InputStream?): String {
        return ist?.use { BufferedReader(InputStreamReader(it)).readText() } ?: ""
    }

    private fun extractLocal(response: String): String {
        return try {
            val json = JSONObject(response)
            val choices = json.optJSONArray("choices")
            if (choices != null && choices.length() > 0) {
                choices.getJSONObject(0)
                    .getJSONObject("message")
                    .optString("content", response)
            } else response
        } catch (_: Exception) {
            response
        }
    }

    private fun extractGemini(response: String): String {
        return try {
            val json = JSONObject(response)
            val candidates = json.optJSONArray("candidates")
            if (candidates != null && candidates.length() > 0) {
                candidates.getJSONObject(0)
                    .getJSONObject("content")
                    .getJSONArray("parts")
                    .getJSONObject(0)
                    .optString("text", response)
            } else response
        } catch (_: Exception) {
            response
        }
    }
}
