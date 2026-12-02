package com.dshpet.tools

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Persistence for [TodoLogic.TodoItem] — port of the desktop `TodoStore`
 * (`pet/todo/reminder.py`, `todo_items[-instance].json`).
 *
 * Two deliberate deviations from the old Android `TodoStore`, both required by
 * the reminder engine:
 *  - it stores structured items (time / kind / date / fired stamps), because a
 *    reminder without a time is not a reminder;
 *  - it writes ATOMICALLY (temp file + rename). The desktop does the same for
 *    the same reason: a partial write during a `QTimer` slot would otherwise
 *    lose every item. On Android the equivalent hazard is the process being
 *    killed mid-write.
 *
 * The legacy `todo.json` (a flat array of strings) is migrated on first read so
 * nothing the user already wrote is lost.
 */
object TodoItemStore {

    private const val FILE_NAME = "todo_items.json"
    private const val LEGACY_FILE = "todo.json"
    private const val VERSION = TodoLogic.ITEMS_VERSION

    private fun file(ctx: Context) = File(ctx.filesDir, FILE_NAME)
    private fun legacyFile(ctx: Context) = File(ctx.filesDir, LEGACY_FILE)

    fun load(ctx: Context): List<TodoLogic.TodoItem> {
        val f = file(ctx)
        if (!f.exists()) return migrateLegacy(ctx)
        return try {
            val root = JSONObject(f.readText())
            val arr = root.optJSONArray("items") ?: JSONArray()
            val items = ArrayList<TodoLogic.TodoItem>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                items.add(
                    TodoLogic.TodoItem(
                        id = o.optString("id", ""),
                        title = o.optString("title", ""),
                        kind = o.optString("kind", "once"),
                        time = o.optString("time", TodoLogic.DEFAULT_TODO_TIME),
                        date = o.optString("date", ""),
                        enabled = o.optBoolean("enabled", true),
                        firedLeadSlot = o.optString("fired_lead_slot", ""),
                        firedDueSlot = o.optString("fired_due_slot", ""),
                    )
                )
            }
            TodoLogic.cleanItems(items)
        } catch (_: Throwable) {
            emptyList()
        }
    }

    /** Atomic write: full content to `.tmp`, then rename over the real file. */
    fun save(ctx: Context, items: List<TodoLogic.TodoItem>): Boolean {
        val f = file(ctx)
        val tmp = File(f.parentFile, f.name + ".tmp")
        return try {
            val arr = JSONArray()
            for (it in items) {
                arr.put(
                    JSONObject()
                        .put("id", it.id)
                        .put("title", it.title)
                        .put("kind", it.kind)
                        .put("time", it.time)
                        .put("date", it.date)
                        .put("enabled", it.enabled)
                        .put("fired_lead_slot", it.firedLeadSlot)
                        .put("fired_due_slot", it.firedDueSlot)
                )
            }
            val root = JSONObject().put("version", VERSION).put("items", arr)
            tmp.writeText(root.toString())
            if (f.exists()) f.delete()
            tmp.renameTo(f)
        } catch (_: Throwable) {
            try {
                tmp.delete()
            } catch (_: Throwable) {
            }
            false
        }
    }

    /**
     * Old flat list of strings → structured items. Every migrated entry becomes
     * a disabled `once` item with no time, because inventing a time would make
     * the pet start reminding the user about things they never scheduled. The
     * user turns them on and gives them a time in the panel.
     */
    private fun migrateLegacy(ctx: Context): List<TodoLogic.TodoItem> {
        val legacy = legacyFile(ctx)
        if (!legacy.exists()) return emptyList()
        val items = try {
            val arr = JSONArray(legacy.readText())
            (0 until arr.length()).mapNotNull { i ->
                val text = arr.optString(i, "").trim()
                if (text.isEmpty()) null else TodoLogic.TodoItem(
                    id = java.util.UUID.randomUUID().toString().replace("-", ""),
                    title = text.take(TodoLogic.TITLE_LIMIT),
                    kind = "once",
                    time = TodoLogic.DEFAULT_TODO_TIME,
                    date = "",
                    enabled = false,
                    firedLeadSlot = "",
                    firedDueSlot = "",
                )
            }
        } catch (_: Throwable) {
            emptyList()
        }
        if (items.isNotEmpty()) save(ctx, items)
        try {
            legacy.delete()
        } catch (_: Throwable) {
        }
        return items
    }
}
