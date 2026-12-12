package com.yourai.app.ai

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import android.util.Base64
import java.io.IOException

class GeminiProvider(private val http: OkHttpClient) : AiProvider {
    override val name = "Google Gemini"
    private val base = "https://generativelanguage.googleapis.com/v1beta"
    private val jsonType = "application/json".toMediaType()
    private val IMAGE_MODEL = "gemini-2.5-flash-image"

    override suspend fun validateKey(key: String): List<String> = withContext(Dispatchers.IO) {
        val req = Request.Builder().url("$base/models?pageSize=200").header("x-goog-api-key", key).build()
        try {
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw AiException(errorMessage(resp.code, body), resp.code)
                val arr = JSONObject(body).optJSONArray("models") ?: JSONArray()
                (0 until arr.length()).map { arr.getJSONObject(it) }
                    .filter { m ->
                        val ms = m.optJSONArray("supportedGenerationMethods")
                        ms != null && (0 until ms.length()).any { ms.getString(it) == "generateContent" }
                    }
                    .map { it.getString("name").removePrefix("models/") }
                    .filter { it.startsWith("gemini") }
                    .sortedDescending()
            }
        } catch (e: IOException) {
            throw AiException("Ağ bağlantısı kurulamadı. İnternet bağlantınızı kontrol edin.")
        }
    }

    override fun stream(r: ChatRequest): Flow<Chunk> = flow {
        val body = JSONObject()
            .put("contents", r.contents)
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", r.system))))
            .put("generationConfig", JSONObject().put("temperature", r.temperature.toDouble()).put("maxOutputTokens", r.maxTokens))
        r.tools?.let { body.put("tools", it) }
        val call = http.newCall(
            Request.Builder()
                .url("$base/models/${r.model}:streamGenerateContent?alt=sse")
                .header("x-goog-api-key", r.apiKey)
                .post(body.toString().toRequestBody(jsonType)).build()
        )
        val job = currentCoroutineContext()[Job]
        val handle = job?.invokeOnCompletion { call.cancel() }
        try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) throw AiException(errorMessage(resp.code, resp.body?.string().orEmpty()), resp.code)
                val src = resp.body!!.source()
                while (true) {
                    val line = src.readUtf8Line() ?: break
                    if (!line.startsWith("data:")) continue
                    val payload = line.substring(5).trim()
                    if (payload.isEmpty()) continue
                    emit(parseChunk(JSONObject(payload)))
                }
            }
        } catch (e: IOException) {
            if (job?.isActive == false) throw CancellationException("iptal")
            throw AiException("Ağ bağlantısı kesildi. Lütfen tekrar deneyin.")
        } finally {
            handle?.dispose()
        }
    }.flowOn(Dispatchers.IO)

    override suspend fun generate(key: String, model: String, prompt: String, grounded: Boolean): String =
        withContext(Dispatchers.IO) {
            val body = JSONObject().put(
                "contents",
                JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", prompt))))
            )
            if (grounded) body.put("tools", JSONArray().put(JSONObject().put("google_search", JSONObject())))
            val req = Request.Builder().url("$base/models/$model:generateContent")
                .header("x-goog-api-key", key).post(body.toString().toRequestBody(jsonType)).build()
            try {
                http.newCall(req).execute().use { resp ->
                    val txt = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) throw AiException(errorMessage(resp.code, txt), resp.code)
                    val cand = JSONObject(txt).optJSONArray("candidates")?.optJSONObject(0)
                    val parts = cand?.optJSONObject("content")?.optJSONArray("parts") ?: JSONArray()
                    val answer = (0 until parts.length()).mapNotNull { parts.getJSONObject(it).optString("text").takeIf { s -> s.isNotEmpty() } }
                        .joinToString("")
                    val chunks = cand?.optJSONObject("groundingMetadata")?.optJSONArray("groundingChunks")
                    val src = StringBuilder()
                    if (chunks != null) {
                        val seen = HashSet<String>()
                        for (i in 0 until chunks.length()) {
                            val w = chunks.getJSONObject(i).optJSONObject("web") ?: continue
                            val u = w.optString("uri")
                            if (u.isEmpty() || !seen.add(u) || seen.size > 8) continue
                            src.append("\n- ").append(w.optString("title", u)).append(" (").append(u).append(")")
                        }
                    }
                    if (src.isEmpty()) answer else answer + "\n\nKAYNAKLAR:" + src
                }
            } catch (e: IOException) {
                throw AiException("Ağ bağlantısı kurulamadı.")
            }
        }

    private fun post(path: String, key: String, body: JSONObject): JSONObject {
        val req = Request.Builder().url("$base/$path").header("x-goog-api-key", key).post(body.toString().toRequestBody(jsonType)).build()
        try {
            http.newCall(req).execute().use { resp ->
                val txt = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw AiException(errorMessage(resp.code, txt), resp.code)
                return JSONObject(txt)
            }
        } catch (e: IOException) { throw AiException("Ağ bağlantısı kurulamadı.") }
    }

    private fun mediaParts(media: List<Pair<String, ByteArray>>): JSONArray {
        val parts = JSONArray()
        media.forEach { (m, b) ->
            parts.put(JSONObject().put("inline_data", JSONObject().put("mime_type", m).put("data", Base64.encodeToString(b, Base64.NO_WRAP))))
        }
        return parts
    }

    override suspend fun generateWithMedia(key: String, model: String, prompt: String, media: List<Pair<String, ByteArray>>): String =
        withContext(Dispatchers.IO) {
            val parts = mediaParts(media).put(JSONObject().put("text", prompt))
            val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            val arr = post("models/$model:generateContent", key, body).optJSONArray("candidates")?.optJSONObject(0)
                ?.optJSONObject("content")?.optJSONArray("parts") ?: throw AiException("Model yanıt vermedi (içerik engellenmiş olabilir).")
            (0 until arr.length()).joinToString("") { arr.getJSONObject(it).optString("text") }
        }

    override suspend fun editImage(key: String, prompt: String, mime: String, bytes: ByteArray): Pair<String, ByteArray> =
        withContext(Dispatchers.IO) {
            val parts = JSONArray().put(JSONObject().put("text", prompt))
            val img = mediaParts(listOf(mime to bytes)); parts.put(img.getJSONObject(0))
            val body = JSONObject()
                .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
                .put("generationConfig", JSONObject().put("responseModalities", JSONArray(listOf("TEXT", "IMAGE"))))
            val j = post("models/$IMAGE_MODEL:generateContent", key, body)
            val arr = j.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
                ?: throw AiException("Görsel düzenleme isteği engellendi veya sonuç dönmedi.")
            for (i in 0 until arr.length()) {
                val p = arr.getJSONObject(i)
                val d = p.optJSONObject("inlineData") ?: p.optJSONObject("inline_data") ?: continue
                return@withContext (d.optString("mimeType", d.optString("mime_type", "image/png"))) to Base64.decode(d.getString("data"), Base64.DEFAULT)
            }
            val said = (0 until arr.length()).joinToString(" ") { arr.getJSONObject(it).optString("text") }.trim().take(200)
            throw AiException("Model görsel döndürmedi. ${said}".trim())
        }

    /** Önce Gemini görsel modeli; kota/izin yoksa (ücretsiz anahtarlarda sık) ücretsiz yedek servise geçer. */
    override suspend fun generateImage(key: String, prompt: String): Pair<String, ByteArray> =
        try { geminiImage(key, prompt) }
        catch (e: AiException) {
            if (e.code == 429 || e.code == 403 || e.code == 404) freeImage(prompt) else throw e
        }

    private suspend fun freeImage(prompt: String): Pair<String, ByteArray> = withContext(Dispatchers.IO) {
        val q = java.net.URLEncoder.encode(prompt.take(900), "UTF-8").replace("+", "%20")
        val url = "https://image.pollinations.ai/prompt/$q?width=1024&height=1024&nologo=true&seed=${(1..999999).random()}"
        val client = http.newBuilder().readTimeout(120, java.util.concurrent.TimeUnit.SECONDS).callTimeout(150, java.util.concurrent.TimeUnit.SECONDS).build()
        try {
            client.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                val bytes = resp.body?.bytes() ?: ByteArray(0)
                val mime = resp.header("Content-Type").orEmpty().substringBefore(";").trim()
                if (!resp.isSuccessful || !mime.startsWith("image/") || bytes.size < 1000)
                    throw AiException("Görsel üretilemedi: Gemini kotası dolu, ücretsiz yedek servis de yanıt vermedi. Biraz sonra tekrar deneyin.")
                mime to bytes
            }
        } catch (e: IOException) {
            throw AiException("Görsel üretilemedi: Gemini kotası dolu ve yedek servise ulaşılamadı. İnternetinizi kontrol edin.")
        }
    }

    private suspend fun geminiImage(key: String, prompt: String): Pair<String, ByteArray> =
        withContext(Dispatchers.IO) {
            val parts = JSONArray().put(JSONObject().put("text", prompt))
            val body = JSONObject()
                .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
                .put("generationConfig", JSONObject().put("responseModalities", JSONArray(listOf("TEXT", "IMAGE"))))
            val j = post("models/$IMAGE_MODEL:generateContent", key, body)
            val arr = j.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
                ?: throw AiException("Görsel isteği engellendi veya sonuç dönmedi. Farklı bir tarif deneyin.")
            for (i in 0 until arr.length()) {
                val p = arr.getJSONObject(i)
                val d = p.optJSONObject("inlineData") ?: p.optJSONObject("inline_data") ?: continue
                return@withContext (d.optString("mimeType", d.optString("mime_type", "image/png"))) to Base64.decode(d.getString("data"), Base64.DEFAULT)
            }
            val said = (0 until arr.length()).joinToString(" ") { arr.getJSONObject(it).optString("text") }.trim().take(200)
            throw AiException("Model görsel döndürmedi. $said".trim())
        }

    private fun parseChunk(j: JSONObject): Chunk {
        val parts = mutableListOf<JSONObject>()
        val sb = StringBuilder()
        val cand = j.optJSONArray("candidates")?.optJSONObject(0)
        val arr = cand?.optJSONObject("content")?.optJSONArray("parts")
        if (arr != null) for (i in 0 until arr.length()) {
            val p = arr.getJSONObject(i)
            if (p.optBoolean("thought")) continue
            parts += p
            if (p.has("text")) sb.append(p.getString("text"))
        }
        val usage = j.optJSONObject("usageMetadata")?.let {
            Usage(it.optInt("promptTokenCount"), it.optInt("candidatesTokenCount"), it.optInt("totalTokenCount"))
        }
        val blocked = j.optJSONObject("promptFeedback")?.optString("blockReason")?.takeIf { it.isNotEmpty() }
            ?: cand?.optString("finishReason")?.takeIf { it in setOf("SAFETY", "RECITATION", "PROHIBITED_CONTENT") }
        return Chunk(sb.toString(), parts, usage, blocked)
    }

    private fun errorMessage(code: Int, body: String): String {
        val api = runCatching { JSONObject(body).getJSONObject("error").optString("message") }.getOrNull().orEmpty()
        return when (code) {
            400 -> if (api.contains("API key", true)) "API anahtarı geçersiz. Anahtarı kontrol edin." else "İstek reddedildi: ${api.take(160)}"
            401, 403 -> "API anahtarı yetkisiz veya bu model için izni yok."
            404 -> "Seçili model bulunamadı. Model ayarlarından başka bir model seçin."
            429 -> "İstek/kota sınırı aşıldı. Biraz bekleyip tekrar deneyin."
            in 500..599 -> "Gemini sunucusu şu an yanıt vermiyor ($code). Tekrar deneyin."
            else -> "Beklenmeyen API hatası ($code)."
        }
    }
}
