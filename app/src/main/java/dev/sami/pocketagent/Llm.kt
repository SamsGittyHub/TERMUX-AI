package dev.sami.pocketagent

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Minimal OpenAI-compatible client (vLLM, llama.cpp server, Ollama, OpenRouter, Groq, ...). */
class Llm(private val baseUrl: String, private val apiKey: String) {

    private fun open(path: String, method: String): HttpURLConnection =
        (URL(baseUrl + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 600_000
            setRequestProperty("Content-Type", "application/json")
            if (apiKey.isNotBlank()) setRequestProperty("Authorization", "Bearer $apiKey")
        }

    private fun HttpURLConnection.body(): String {
        val ok = responseCode in 200..299
        val text = (if (ok) inputStream else errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        if (!ok) throw RuntimeException("HTTP $responseCode: ${text.take(800)}")
        return text
    }

    fun listModels(): List<String> {
        val json = JSONObject(open("/models", "GET").body())
        val data = json.optJSONArray("data") ?: return emptyList()
        return (0 until data.length()).map { data.getJSONObject(it).getString("id") }.sorted()
    }

    /** Returns the assistant message object (may contain tool_calls). */
    fun chat(model: String, messages: JSONArray, tools: JSONArray, temperature: Float): JSONObject {
        val req = JSONObject()
            .put("model", model)
            .put("messages", messages)
            .put("tools", tools)
            .put("tool_choice", "auto")
            .put("temperature", temperature.toDouble())
        val conn = open("/chat/completions", "POST")
        conn.doOutput = true
        conn.outputStream.use { it.write(req.toString().toByteArray()) }
        val resp = JSONObject(conn.body())
        val choice = resp.getJSONArray("choices").getJSONObject(0)
        return choice.getJSONObject("message")
    }
}
