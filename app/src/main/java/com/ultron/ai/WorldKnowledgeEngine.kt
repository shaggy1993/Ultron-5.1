package com.ultron.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

class WorldKnowledgeEngine {

    private val weatherKeywords = listOf(
        "weather", "mausam", "temperature", "taapman", "barish", "baarish", "rain", "garmi", "thandi"
    )
    private val newsKeywords = listOf(
        "news", "khabar", "khabre", "samachar", "headlines", "breaking", "taaza"
    )

    suspend fun answerLive(query: String): String = withContext(Dispatchers.IO) {
        val lower = query.lowercase(Locale.ROOT)
        if (weatherKeywords.any { lower.contains(it) }) {
            val city = extractCity(query).ifBlank { "Junagadh" }
            return@withContext fetchLiveWeather(city)
        }
        if (newsKeywords.any { lower.contains(it) }) {
            val topic = query.replace(
                Regex("(?iu)\\b(aaj|ki|ke|ka|live|latest|breaking|today|news|khabar|khabre|samachar|headlines|batao|sunao|taaza)\\b"),
                " "
            ).trim()
            return@withContext fetchLiveNews(topic)
        }

        val cleaned = cleanQuestionForSearch(query)
        fetchDuckDuckGo(cleaned)?.let { return@withContext it }
        fetchWikipediaSummary(cleaned, "en")?.let { return@withContext it }
        fetchWikipediaSummary(cleaned, "hi")?.let { return@withContext it }
        "Live search mein direct summary nahi mili. Gemini API key add karne par full Google Search AI chalega."
    }

    suspend fun fetchLiveWeather(city: String): String = withContext(Dispatchers.IO) {
        val targetCity = city.trim().ifBlank { "Junagadh" }
        fetchOpenMeteoWeather(targetCity)?.let { return@withContext it }
        fetchWttrWeather(targetCity)?.let { return@withContext it }
        "$targetCity ka live weather abhi fetch nahi ho paya."
    }

    suspend fun fetchLiveNews(topic: String = ""): String = withContext(Dispatchers.IO) {
        val url = if (topic.isBlank()) {
            "https://news.google.com/rss?hl=en-IN&gl=IN&ceid=IN:en"
        } else {
            "https://news.google.com/rss/search?q=${URLEncoder.encode(topic, "UTF-8")}&hl=en-IN&gl=IN&ceid=IN:en"
        }
        val xml = httpGet(url) ?: return@withContext "Live news abhi load nahi ho pa rahi."
        val regex = Regex("<item>.*?<title>(?:<!\\[CDATA\\[)?(.*?)(?:\\]\\]>)?</title>", RegexOption.DOT_MATCHES_ALL)
        val headlines = regex.findAll(xml)
            .map { it.groupValues[1].replace("&amp;", "&").replace("&#39;", "'").trim() }
            .filter { it.isNotBlank() }
            .take(3)
            .toList()
        if (headlines.isEmpty()) return@withContext "Koi live headline nahi mili."
        "Taaza headlines: " + headlines.mapIndexed { idx, h -> "${idx + 1}. $h" }.joinToString(". ")
    }

    private fun fetchOpenMeteoWeather(city: String): String? {
        return try {
            val geoUrl = "https://geocoding-api.open-meteo.com/v1/search?name=${URLEncoder.encode(city, "UTF-8")}&count=1&language=en&format=json"
            val geoRaw = httpGet(geoUrl) ?: return null
            val results = JSONObject(geoRaw).optJSONArray("results") ?: return null
            if (results.length() == 0) return null
            val place = results.getJSONObject(0)
            val lat = place.getDouble("latitude")
            val lon = place.getDouble("longitude")
            val name = place.optString("name", city)

            val weatherUrl = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m,relative_humidity_2m,apparent_temperature,weather_code"
            val wRaw = httpGet(weatherUrl) ?: return null
            val current = JSONObject(wRaw).optJSONObject("current") ?: return null
            val temp = current.optDouble("temperature_2m", Double.NaN)
            val feels = current.optDouble("apparent_temperature", temp)
            val hum = current.optInt("relative_humidity_2m", -1)
            val code = current.optInt("weather_code", 0)
            if (temp.isNaN()) return null
            val desc = weatherCodeDesc(code)
            "$name mein abhi ${temp.toInt()} degree Celsius hai, feels like ${feels.toInt()} degree, humidity $hum percent, aur $desc."
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchWttrWeather(city: String): String? {
        return try {
            val raw = httpGet("https://wttr.in/${URLEncoder.encode(city, "UTF-8")}?format=j1") ?: return null
            val cc = JSONObject(raw).optJSONArray("current_condition")?.optJSONObject(0) ?: return null
            val temp = cc.optString("temp_C")
            val desc = cc.optJSONArray("weatherDesc")?.optJSONObject(0)?.optString("value").orEmpty()
            if (temp.isBlank()) return null
            "$city mein abhi $temp degree Celsius aur $desc hai."
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchDuckDuckGo(query: String): String? {
        return try {
            val raw = httpGet("https://api.duckduckgo.com/?q=${URLEncoder.encode(query, "UTF-8")}&format=json&no_html=1&skip_disambig=1")
                ?: return null
            val obj = JSONObject(raw)
            val abstractText = obj.optString("AbstractText").trim()
            if (abstractText.length > 20) return trimForVoice(abstractText)
            val answer = obj.optString("Answer").trim()
            if (answer.isNotEmpty()) return trimForVoice(answer)
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchWikipediaSummary(query: String, lang: String): String? {
        return try {
            val searchRaw = httpGet(
                "https://$lang.wikipedia.org/w/api.php?action=opensearch&search=${URLEncoder.encode(query, "UTF-8")}&limit=1&namespace=0&format=json"
            ) ?: return null
            val arr = org.json.JSONArray(searchRaw)
            val titles = arr.optJSONArray(1) ?: return null
            if (titles.length() == 0) return null
            val title = titles.getString(0)
            val sumRaw = httpGet(
                "https://$lang.wikipedia.org/api/rest_v1/page/summary/${URLEncoder.encode(title.replace(" ", "_"), "UTF-8")}"
            ) ?: return null
            val extract = JSONObject(sumRaw).optString("extract").trim()
            if (extract.length > 20) trimForVoice(extract) else null
        } catch (_: Exception) {
            null
        }
    }

    private fun extractCity(query: String): String {
        return query.replace(
            Regex("(?iu)\\b(aaj|today|ka|ki|ke|mein|me|in|of|what|is|the|weather|mausam|temperature|taapman|batao|kya|hai|kaisa)\\b"),
            " "
        ).replace(Regex("\\s+"), " ").trim()
    }

    private fun cleanQuestionForSearch(query: String): String {
        return query.replace(
            Regex("(?iu)\\b(kaun hai|kaun the|kya hai|kya hota hai|batao|mujhko batao|mujhe batao|who is|who was|what is|what was|tell me about|explain|meaning of)\\b"),
            " "
        ).replace(Regex("\\s+"), " ").trim().ifBlank { query }
    }

    private fun weatherCodeDesc(code: Int): String = when (code) {
        0 -> "aasman saaf hai"
        1, 2, 3 -> "halke badal hain"
        45, 48 -> "kohra hai"
        51, 53, 55, 61, 63, 65 -> "baarish ho rahi hai"
        80, 81, 82 -> "tez baarish ke aasar hain"
        95, 96, 99 -> "tezz toofan aur baarish hai"
        else -> "mausam normal hai"
    }

    private fun trimForVoice(text: String): String {
        val clean = text.replace(Regex("\\s+"), " ").trim()
        return if (clean.length <= 280) clean else clean.substring(0, 277).substringBeforeLast(" ") + "..."
    }

    private fun httpGet(urlStr: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 6000
                readTimeout = 7000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "UltronAI-Android/5.0")
            }
            if (conn.responseCode !in 200..299) return null
            BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }
}
