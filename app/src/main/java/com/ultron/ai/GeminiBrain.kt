package com.ultron.ai

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

class GeminiBrain(context: Context) {

    private val prefs = context.getSharedPreferences("ultron_prefs", Context.MODE_PRIVATE)
    private val historyLock = Any()
    private val history = mutableListOf<Pair<String, String>>()

    private val modelPriority = listOf(
        "gemini-helium",
        "gemini-3.8-flash",
        "gemini-3.5-flash",
        "gemini-3.5-flash-lite"
    )

    private val systemPrompt = """
        You are ULTRON v5, an ultra-fast, sharp, masculine Android AI assistant with LIVE Google Search access.
        Rules:
        1. Answer ANY general knowledge or live real-time question (news, cricket score, weather, prices, history, science) in crisp, natural Hinglish/Hindi (or match the user's language) in 1 to 3 short spoken sentences.
        2. If the user wants a phone action, start your reply with ONE action tag from:
           [ACTION:OPEN_APP|app_name]
           [ACTION:CALL|contact_or_number]
           [ACTION:WHATSAPP|contact|message]
           [ACTION:SMS|contact|message]
           [ACTION:YOUTUBE|query]
           [ACTION:MAPS|destination]
           [ACTION:GOOGLE|query]
           [ACTION:TORCH_ON]
           [ACTION:TORCH_OFF]
           [ACTION:ALARM|HH:MM]
           [ACTION:TIMER|minutes]
           [ACTION:BRIGHTNESS|percent]
           [ACTION:SCREENSHOT]
           [ACTION:LOCK_SCREEN]
           [ACTION:NOTIFICATIONS]
           [ACTION:MEDIA_PLAY_PAUSE]
           [ACTION:MEDIA_NEXT]
           [ACTION:ADD_NOTE|note_text]
           [ACTION:READ_NOTES]
           [ACTION:READ_SCREEN]
           Followed by a brief spoken confirmation.
        3. Never output markdown bullets, asterisks, or long essays — your output is spoken aloud via TTS.
    """.trimIndent()

    init {
        loadHistory()
    }

    fun getApiKey(): String = prefs.getString("gemini_api_key", "")?.trim().orEmpty()

    fun saveApiKey(key: String) {
        prefs.edit().putString("gemini_api_key", key.trim()).apply()
    }

    fun hasApiKey(): Boolean = getApiKey().isNotBlank()

    fun clearHistory() {
        synchronized(historyLock) {
            history.clear()
            prefs.edit().remove("ultron_chat_history").apply()
        }
    }

    private fun loadHistory() {
        val raw = prefs.getString("ultron_chat_history", null) ?: return
        try {
            val arr = JSONArray(raw)
            synchronized(historyLock) {
                history.clear()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val role = obj.optString("role")
                    val text = obj.optString("text")
                    if (role.isNotBlank() && text.isNotBlank()) {
                        history.add(role to text)
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun recordTurn(userText: String, modelReply: String) {
        synchronized(historyLock) {
            history.add("user" to userText)
            history.add("model" to modelReply)
            while (history.size > 16) {
                history.removeAt(0)
            }
            val arr = JSONArray()
            history.forEach { (r, t) ->
                arr.put(JSONObject().put("role", r).put("text", t))
            }
            prefs.edit().putString("ultron_chat_history", arr.toString()).apply()
        }
    }

    private fun buildContentsArray(userPrompt: String): JSONArray {
        val arr = JSONArray()
        synchronized(historyLock) {
            for ((role, text) in history) {
                arr.put(
                    JSONObject()
                        .put("role", role)
                        .put("parts", JSONArray().put(JSONObject().put("text", text)))
                )
            }
        }
        arr.put(
            JSONObject()
                .put("role", "user")
                .put("parts", JSONArray().put(JSONObject().put("text", userPrompt)))
        )
        return arr
    }

    suspend fun askWithLiveGoogleSearch(userPrompt: String): UltronAiResult? = withContext(Dispatchers.IO) {
        val apiKey = getApiKey()
        if (apiKey.isBlank()) return@withContext null

        for (model in modelPriority) {
            val grounded = callModel(apiKey, model, userPrompt, useSearch = true)
            if (grounded != null) {
                recordTurn(userPrompt, grounded.spokenReply)
                return@withContext grounded.copy(modelUsed = model)
            }
            val plain = callModel(apiKey, model, userPrompt, useSearch = false)
            if (plain != null) {
                recordTurn(userPrompt, plain.spokenReply)
                return@withContext plain.copy(modelUsed = model)
            }
        }
        null
    }

    private fun callModel(
        apiKey: String,
        model: String,
        userPrompt: String,
        useSearch: Boolean
    ): UltronAiResult? {
        var conn: HttpURLConnection? = null
        return try {
            val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
            conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 9000
                readTimeout = 15000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("x-goog-api-key", apiKey)
            }

            val payload = JSONObject().apply {
                put(
                    "systemInstruction",
                    JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt)))
                )
                put("contents", buildContentsArray(userPrompt))
                if (useSearch) {
                    put("tools", JSONArray().put(JSONObject().put("google_search", JSONObject())))
                }
            }

            OutputStreamWriter(conn.outputStream).use { it.write(payload.toString()) }
            if (conn.responseCode !in 200..299) return null

            val raw = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
            val json = JSONObject(raw)
            val parts = json.optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts") ?: return null

            val sb = StringBuilder()
            for (i in 0 until parts.length()) {
                val t = parts.optJSONObject(i)?.optString("text").orEmpty()
                if (t.isNotBlank()) sb.append(t).append(" ")
            }
            val text = sb.toString().replace("*", "").trim()
            if (text.isBlank()) return null
            parseTaggedResponse(text)
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun parseTaggedResponse(raw: String): UltronAiResult {
        val regex = Regex("^\\[ACTION:([^|\\]]+)(?:\\|([^|\\]]*))?(?:\\|([^\\]]*))?\\]\\s*")
        val match = regex.find(raw)
        return if (match != null) {
            val action = match.groupValues[1].trim().ifEmpty { null }
            val arg1 = match.groupValues[2].trim().ifEmpty { null }
            val arg2 = match.groupValues[3].trim().ifEmpty { null }
            val spoken = raw.removeRange(match.range).trim().ifEmpty { "Command execute kar raha hoon." }
            UltronAiResult(spokenReply = spoken, action = action, arg1 = arg1, arg2 = arg2)
        } else {
            UltronAiResult(spokenReply = raw)
        }
    }
}
