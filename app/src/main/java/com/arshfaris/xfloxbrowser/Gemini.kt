package com.arshfaris.xfloxbrowser

import android.content.Context
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private const val BASE = "https://generativelanguage.googleapis.com/v1beta"
const val DEFAULT_MODEL = "gemini-flash-latest"

// A key typed in the app wins over the one baked in at build time from the GitHub secret
fun aiKey(c: Context): String = token(c, "ai").ifEmpty { BuildConfig.GEMINI_API_KEY }

fun aiModel(c: Context): String = c.getSharedPreferences("dev", 0).getString("model", DEFAULT_MODEL) ?: DEFAULT_MODEL

fun setAiModel(c: Context, m: String) = c.getSharedPreferences("dev", 0).edit().putString("model", m).apply()

private fun open(url: String, key: String): HttpURLConnection {
    val x = URL(url).openConnection() as HttpURLConnection
    x.connectTimeout = 15000; x.readTimeout = 120000
    x.setRequestProperty("x-goog-api-key", key)
    x.setRequestProperty("Content-Type", "application/json")
    return x
}

private fun fail(x: HttpURLConnection): Nothing {
    val raw = x.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
    val msg = runCatching { JSONObject(raw).getJSONObject("error").getString("message") }.getOrDefault(raw).take(250)
    if (x.responseCode == 429) error("Gemini की लिमिट पूरी हो गई। थोड़ी देर बाद कोशिश करें या दूसरा model चुनें।\n$msg")
    error("Gemini ${x.responseCode}: $msg")
}

fun geminiModels(key: String): List<String> {
    val x = open("$BASE/models?pageSize=200", key)
    if (x.responseCode != 200) fail(x)
    val a = JSONObject(x.inputStream.bufferedReader().use { it.readText() }).getJSONArray("models")
    val skip = listOf("image", "tts", "live", "audio", "transcribe", "embedding")
    return (0 until a.length()).map { a.getJSONObject(it) }
        .filter { it.optJSONArray("supportedGenerationMethods")?.toString()?.contains("generateContent") == true }
        .map { it.getString("name").removePrefix("models/") }
        .filter { n -> n.startsWith("gemini") && skip.none { it in n } }
}

// Reads the reply as server-sent events so text appears while it is being written
suspend fun geminiStream(key: String, model: String, system: String, contents: JSONArray,
                         started: (HttpURLConnection) -> Unit, onText: suspend (String) -> Unit) {
    val x = open("$BASE/models/$model:streamGenerateContent?alt=sse", key)
    started(x)
    x.requestMethod = "POST"; x.doOutput = true
    val body = JSONObject()
        .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
        .put("contents", contents)
    x.outputStream.use { it.write(body.toString().toByteArray()) }
    if (x.responseCode != 200) fail(x)
    var finish = ""
    x.inputStream.bufferedReader().use { r ->
        while (true) {
            val line = r.readLine() ?: break
            currentCoroutineContext().ensureActive()
            if (!line.startsWith("data:")) continue
            val cand = JSONObject(line.substring(5).trim()).optJSONArray("candidates")?.optJSONObject(0) ?: continue
            val parts = cand.optJSONObject("content")?.optJSONArray("parts")
            if (parts != null) {
                val text = (0 until parts.length()).map { parts.getJSONObject(it) }
                    .filter { !it.optBoolean("thought") }.joinToString("") { it.optString("text") }
                if (text.isNotEmpty()) onText(text)
            }
            finish = cand.optString("finishReason", finish)
        }
    }
    if (finish != "STOP") error(if (finish.isEmpty()) "जवाब बीच में कट गया" else "जवाब रुक गया: $finish")
}
