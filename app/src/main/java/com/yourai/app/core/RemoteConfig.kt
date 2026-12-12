package com.yourai.app.core

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/** GitHub'daki wrangler.toml → Cloudflare Worker → bu uygulama. APK'yı yeniden derlemeden ayarlar güncellenir. */
data class RemoteCfg(
    val systemPrompt: String = "",
    val model: String = "",
    val announcement: String = "",
    val chips: List<Pair<String, String>> = emptyList(),
)

object RemoteConfig {
    /** Worker yayınlandıktan sonra adresini BİR KEZ buraya yaz, örn. "https://yourai-config.kullanici.workers.dev". Boşsa özellik kapalıdır. */
    const val URL = "https://yourai-config.zakyxpp.workers.dev"
    private const val PREFS = "remote_cfg"

    fun parse(txt: String): RemoteCfg {
        val j = JSONObject(txt)
        val arr = j.optJSONArray("chips")
        val chips = ArrayList<Pair<String, String>>()
        if (arr != null) for (i in 0 until arr.length()) {
            val s = arr.optString(i)
            val k = s.indexOf('|')
            if (k > 0) chips.add(s.substring(0, k).trim() to s.substring(k + 1).trim())
        }
        return RemoteCfg(j.optString("systemPrompt"), j.optString("model"), j.optString("announcement"), chips)
    }

    fun cached(ctx: Context): RemoteCfg =
        runCatching { parse(ctx.getSharedPreferences(PREFS, 0).getString("json", "") ?: "") }.getOrDefault(RemoteCfg())

    suspend fun fetch(ctx: Context, http: OkHttpClient): RemoteCfg? {
        if (URL.isBlank() || !URL.startsWith("https://")) return null
        return withContext(Dispatchers.IO) {
            runCatching {
                val req = Request.Builder().url(URL).header("Cache-Control", "no-cache").build()
                http.newCall(req).execute().use { r ->
                    if (!r.isSuccessful) null
                    else {
                        val body = r.body?.string().orEmpty()
                        val cfg = parse(body)
                        ctx.getSharedPreferences(PREFS, 0).edit().putString("json", body).apply()
                        cfg
                    }
                }
            }.getOrNull()
        }
    }
}
