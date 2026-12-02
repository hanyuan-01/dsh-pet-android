package com.dshpet.chat

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Conversation store, ported from `pet.chat.session_store` + `pet.chat.memory`.
 *
 * Keeps the rolling window the desktop uses (`chat.history_max` messages) plus a
 * tiny long-term memory file that the pet can recall in later sessions.
 */
class ChatStore(ctx: Context, private val maxMessages: () -> Int) {

    private val dir = File(ctx.filesDir, "chat").apply { mkdirs() }
    private val historyFile = File(dir, "history.json")
    private val memoryFile = File(dir, "memory.json")

    private val history = ArrayList<ChatClient.Message>()

    init { load() }

    fun messages(): List<ChatClient.Message> = history.toList()

    fun append(m: ChatClient.Message) {
        history.add(m)
        trim()
        save()
    }

    fun replaceLast(text: String) {
        if (history.isEmpty()) return
        val last = history.removeAt(history.size - 1)
        history.add(ChatClient.Message(last.role, text))
        save()
    }

    fun clear() {
        history.clear()
        save()
    }

    private fun trim() {
        val limit = maxMessages().coerceAtLeast(2)
        while (history.size > limit) {
            // never drop the system prompt at index 0
            val idx = if (history.size > 1 && history[0].role == "system") 1 else 0
            if (idx >= history.size) break
            history.removeAt(idx)
        }
    }

    private fun load() {
        try {
            if (!historyFile.exists()) return
            val arr = JSONArray(historyFile.readText())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                history.add(ChatClient.Message(o.getString("role"), o.getString("content")))
            }
        } catch (_: Throwable) {
            history.clear()
        }
    }

    private fun save() {
        try {
            val arr = JSONArray()
            for (m in history) {
                arr.put(JSONObject().put("role", m.role).put("content", m.content))
            }
            historyFile.writeText(arr.toString())
        } catch (_: Throwable) {
        }
    }

    // -------------------------------------------------------------- memory

    fun memory(): List<String> {
        return try {
            if (!memoryFile.exists()) emptyList()
            else {
                val arr = JSONArray(memoryFile.readText())
                (0 until arr.length()).map { arr.getString(it) }
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun addMemory(line: String) {
        if (line.isBlank()) return
        val all = memory().toMutableList()
        all.add(line.trim())
        while (all.size > 40) all.removeAt(0)
        try {
            val arr = JSONArray()
            for (s in all) arr.put(s)
            memoryFile.writeText(arr.toString())
        } catch (_: Throwable) {
        }
    }

    fun clearMemory() {
        try { memoryFile.delete() } catch (_: Throwable) { }
    }
}
