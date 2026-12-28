package com.realm.galaxyagent

import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import kotlin.text.isNotBlank

enum class LlmMode { LOCAL, GEMINI }

class LlmClient(private val prefs: android.content.SharedPreferences) {

    private val apiKey by lazy { prefs.getString("gemini_key", "") }
    private val mode by lazy { enumValueOf(prefs.getString("llm_mode", "LOCAL") ?: "LOCAL") }
    private val systemPrompt =
        "You are a UI automation assistant. Always produce output in compact JSON format: {\"action\":\"open_app|tap|type|back|home|done\",\"target\":\"\",\"x\":0,\"y\":0,\"text\":\"\"}. Do not output any other text."

    suspend fun ask(screenContext: String): String = withContext(Dispatchers.IO) {
        val api = apiKey ?: return@withContext "Error: Gemini API key not set"
        val (endpoint1, endpoint2) = when (mode) {
            LlmMode.LOCAL -> {
                val ep = "http://127.0.0.1:8080/v1/chat/completions"
                (ep, ep)
            }
            LlmMode.GEMINI -> {
                val ep1 = "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent?key=$api"
                val ep2 = "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.1-flash-lite:generateContent?key=$api"
                (ep1, ep2)
            }
        }
        val body = when (mode) {
            LlmMode.LOCAL -> """{"messages":[{"role":"system","content":"$systemPrompt"}],"model":"local"}"""
            LlmMode.GEMINI -> """{"contents":[{"parts":[{"text":"$systemPrompt"}]}]}"""
        }

        var lastError = ""
        val endpoints = if (mode == LlmMode.GEMINI) listOf(endpoint1, endpoint2) else listOf(endpoint1)
        for (ep in endpoints) {
            var conn: HttpURLConnection? = null
            var success = false
            try {
                conn = URL(ep).openConnection() as HttpURLConnection
                conn.connectTimeout = 30000
                conn.readTimeout = 30000
                conn.requestMethod = "POST"
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setRequestProperty("Accept", "application/json")
                conn.doOutput = true
                conn.outputStream.write(body.toByte())
                if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                    lastError = readStream(conn.errorStream)
                    continue
                }
                success = true
                val resp = readStream(conn.inputStream)
                return when (mode) {
                    LlmMode.LOCAL -> extractLocal(resp)
                    LlmMode.GEMINI -> extractGemini(resp)
                }
            } catch (e: IOException) {
                lastError = e.message ?: "Network error"
            } catch (e: Exception) {
                lastError = e.message ?: "Unknown error"
            } finally {
                conn?.outputStream.closeQuietly()
                conn?.inputStream.closeQuietly()
            }
            if (success) break
        }
        "Error: $lastError"
    }

    private fun readStream(ist: java.io.InputStream?): String {
        return ist?.use { BufferedReader(InputStreamReader(it)).readText() } ?: ""
    }

    private fun closeQuietly(stream: java.io.Closeable?) {
        stream?.close()
    }

    private fun extractLocal(response: String): String {
        try {
            val json = android.util.JsonParser.parseString(response) as android.util.JsonObject
            val choices = json.getAsJsonArray("choices")
            if (choices != null && choices.size > 0) {
                val content = choices[0]
                    .getAsJsonObject("message")
                    .getAsJsonObject("content")
                    .getAsString
                return content
            }
        } catch (_: Exception) {
            // ignore
        }
        return response
    }

    private fun extractGemini(response: String): String {
        try {
            val json = android.util.JsonParser.parseString(response) as android.util.JsonObject
            val candidates = json.getAsJsonArray("candidates")
            if (candidates != null && candidates.size > 0) {
                val text = candidates[0]
                    .getAsJsonObject("content")
                    .getAsJsonArray("parts")[0]
                    .getAsJsonObject("text")
                    .getAsString
                return text
            }
        } catch (_: Exception) {
            // ignore
        }
        return response
    }
}
