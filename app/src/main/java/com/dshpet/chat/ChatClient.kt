package com.dshpet.chat

import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * OpenAI-compatible chat client, ported from `pet.chat.service` + `pet.chat.providers`.
 *
 * The desktop app talks to `chat.base_url + chat.path` with a Bearer key and the
 * standard `{model, messages, temperature, max_tokens}` body. DeepSeek, OpenAI and
 * most local runtimes (Ollama / LM Studio / vLLM) all accept that shape, so the
 * same code covers every provider the user can configure.
 */
class ChatClient(
    private val baseUrl: () -> String,
    private val path: () -> String,
    private val model: () -> String,
    private val apiKey: () -> String,
    private val temperature: () -> Float,
    private val maxTokens: () -> Int,
) {
    private val pool = Executors.newSingleThreadExecutor { r ->
        Thread(r, "chat-io").apply { isDaemon = true }
    }
    private val busy = AtomicBoolean(false)

    fun isBusy(): Boolean = busy.get()

    /** One chat turn. [history] must already contain the system prompt. */
    fun send(
        history: List<Message>,
        onDelta: (String) -> Unit,
        onDone: (String) -> Unit,
        onError: (String) -> Unit,
    ) {
        if (!busy.compareAndSet(false, true)) {
            onError("上一条还在回复中")
            return
        }
        pool.execute {
            try {
                val full = callBlocking(history, onDelta)
                onDone(full)
            } catch (t: Throwable) {
                Log.w(TAG, "chat failed", t)
                onError(t.message ?: "请求失败")
            } finally {
                busy.set(false)
            }
        }
    }

    private fun callBlocking(history: List<Message>, onDelta: (String) -> Unit): String {
        val url = URL(baseUrl().trimEnd('/') + "/" + path().trimStart('/'))
        val conn = url.openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.connectTimeout = 20000
        conn.readTimeout = 120000
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        val key = apiKey()
        if (key.isNotBlank()) conn.setRequestProperty("Authorization", "Bearer $key")
        conn.setRequestProperty("Accept", "text/event-stream")

        val body = JSONObject().apply {
            put("model", model())
            put("temperature", temperature().toDouble())
            put("max_tokens", maxTokens())
            put("stream", true)
            put("messages", JSONArray().apply {
                for (m in history) put(JSONObject().put("role", m.role).put("content", m.content))
            })
        }
        conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }

        val code = conn.responseCode
        if (code !in 200..299) {
            val err = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
            throw IllegalStateException("HTTP $code ${err.take(300)}")
        }

        val sb = StringBuilder()
        val reader = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8))
        reader.useLines { lines ->
            for (line in lines) {
                if (!line.startsWith("data:")) continue
                val payload = line.removePrefix("data:").trim()
                if (payload == "[DONE]") break
                if (payload.isEmpty()) continue
                try {
                    val obj = JSONObject(payload)
                    val choices = obj.optJSONArray("choices") ?: continue
                    if (choices.length() == 0) continue
                    val delta = choices.getJSONObject(0).optJSONObject("delta") ?: continue
                    val piece = delta.optString("content", "")
                    if (piece.isNotEmpty()) {
                        sb.append(piece)
                        onDelta(piece)
                    }
                } catch (_: Throwable) {
                    // keep-alive or partial frame
                }
            }
        }
        conn.disconnect()
        if (sb.isEmpty()) throw IllegalStateException("模型没有返回内容")
        return sb.toString()
    }

    data class Message(val role: String, val content: String)

    companion object {
        private const val TAG = "ChatClient"

        fun system(text: String) = Message("system", text)
        fun user(text: String) = Message("user", text)
        fun assistant(text: String) = Message("assistant", text)
    }
}
