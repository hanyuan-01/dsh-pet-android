package com.dshpet.tools

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Weather lookup (desktop `pet.weather`), using the free wttr.in service.
 * No API key needed; falls back to a friendly "查不到" message on failure.
 */
object Weather {

    private const val TAG = "Weather"
    private val pool = Executors.newSingleThreadExecutor { r ->
        Thread(r, "weather").apply { isDaemon = true }
    }

    fun query(city: String, onResult: (String) -> Unit) {
        pool.execute {
            val text = try {
                val url = URL("https://wttr.in/${java.net.URLEncoder.encode(city, "UTF-8")}?format=j1&lang=zh")
                val conn = url.openConnection() as HttpURLConnection
                conn.connectTimeout = 15000
                conn.readTimeout = 20000
                conn.requestMethod = "GET"
                conn.setRequestProperty("User-Agent", "dshpet-android")
                val code = conn.responseCode
                if (code !in 200..299) throw IllegalStateException("HTTP $code")
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val o = JSONObject(body)
                val cur = o.getJSONArray("current_condition").getJSONObject(0)
                val feels = cur.optDouble("FeelsLikeC", 0.0)
                val desc = cur.optJSONArray("lang_zh")?.optJSONObject(0)?.optString("value", "")
                    ?: cur.optString("weatherDesc")
                "现在 ${city}：${desc}，体感 ${feels}°C"
            } catch (t: Throwable) {
                Log.w(TAG, "weather failed: ${t.message}")
                "查不到 ${city} 的天气（需要联网）"
            }
            onResult(text)
        }
    }
}