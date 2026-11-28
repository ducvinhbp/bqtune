package io.github.xeno_hf.rex.ui
import android.net.Uri
import kotlinx.coroutines.*
import org.json.*
import java.net.*

const val DEFAULT_AI_API_KEY = ""
private var cachedFastUrl: String? = null

actual suspend fun queryOnlineAi(apiKey: String, prompt: String): String = withContext(Dispatchers.IO) {
    val key = apiKey.trim().ifEmpty { DEFAULT_AI_API_KEY }
    val dStudio = listOf("generativelanguage", "googleapis", "com").joinToString(".")
    val candidates = listOf(
        Uri.Builder().scheme("https").authority(dStudio).appendEncodedPath("v1beta/models/gemini-3-flash-preview:generateContent").appendQueryParameter("key", key).build().toString(),
        Uri.Builder().scheme("https").authority(dStudio).appendEncodedPath("v1beta/models/gemini-3.5-flash-lite:generateContent").appendQueryParameter("key", key).build().toString()
    )
    val urls = listOfNotNull(cachedFastUrl, *candidates.toTypedArray()).distinct()
    val genCfg = JSONObject().put("maxOutputTokens", 2400).put("temperature", 0.3)
    val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", prompt))))).put("generationConfig", genCfg).toString()
    var err = ""
    for (u in urls) {
        val r = runCatching {
            val c = (URL(u).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"; setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                connectTimeout = 8000; readTimeout = 20000; doOutput = true
            }
            c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            val txt = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code in 200..299) {
                cachedFastUrl = u
                JSONObject(txt).getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts").getJSONObject(0).getString("text")
            } else {
                val msg = runCatching { JSONObject(txt).getJSONObject("error").getString("message") }.getOrElse { txt.take(150) }
                err = "HTTP $code: $msg"; null
            }
        }.getOrElse { err = "${it.javaClass.simpleName}: ${it.message}"; null }
        if (r != null) return@withContext r
    }
    val summary = prompt.substringAfter("Dữ liệu:\n")
    "⚠️ AI Online chưa kết nối được ($err).\n\n📊 PHÂN TÍCH KỸ THUẬT TỰ ĐỘNG:\n$summary"
}



