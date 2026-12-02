package com.dshpet.tools

import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * 待办提醒 — faithful port of `pet/todo/reminder.py` (desktop 4.4.0).
 *
 * The desktop module is deliberately split into pure functions (no Qt) plus a
 * thin store, so it can be unit tested head-less. This port keeps that split:
 * everything in `object TodoLogic` is pure and clock-injectable, and the
 * persistence lives in `object TodoStore` below.
 *
 * REMINDER SEMANTICS (from the desktop module docstring, translated):
 * each enabled item has TWO trigger phases — `lead` (提前量) and `due` (到点).
 * Inside the window [trigger instant, +grace] a reminder fires and a slot stamp
 * is persisted (so a restart or a wake-from-sleep cannot repeat it). Outside the
 * window the stamp is written silently, which is what stops a machine waking
 * from sleep from firing a burst of stale reminders. A `once` item past
 * due+grace is archived automatically (enabled=false) so it stays visible but
 * greyed out in the panel rather than silently disappearing.
 */
object TodoLogic {

    const val ITEMS_VERSION = 1
    const val ITEMS_LIMIT = 100
    const val TITLE_LIMIT = 80
    val KINDS = listOf("once", "daily")
    const val DEFAULT_GRACE_MINUTES = 10
    const val DEFAULT_TODO_TIME = "09:00"

    private val HHMM_RE = Regex("^([01]?\\d|2[0-3]):([0-5]\\d)$")
    private val DATE_RE = Regex("^\\d{4}-\\d{2}-\\d{2}$")

    data class TodoItem(
        val id: String,
        val title: String,
        val kind: String,          // "once" | "daily"
        val time: String,          // "HH:MM"
        val date: String,          // "yyyy-MM-dd", only meaningful for `once`
        val enabled: Boolean,
        val firedLeadSlot: String,
        val firedDueSlot: String,
    )

    /** One reminder that is due right now. `phase` is "lead" or "due". */
    data class Fire(val id: String, val title: String, val time: String, val phase: String)

    /** Preference bundle, mirroring the desktop `prefs` dict. */
    data class Prefs(
        val enabled: Boolean = false,
        val leadMinutes: Int = 0,
        val graceMinutes: Int = DEFAULT_GRACE_MINUTES,
    )

    // ---------------------------------------------------------------- parsing

    /** Normalises "HH:MM"; accepts a single-digit hour (9:05 → 09:05). "" when invalid. */
    fun normalizeHhmm(raw: String?): String {
        val text = (raw ?: "").trim()
        val m = HHMM_RE.matchEntire(text) ?: return ""
        val h = m.groupValues[1].toInt()
        val min = m.groupValues[2].toInt()
        return String.format(Locale.US, "%02d:%02d", h, min)
    }

    /** Normalises "yyyy-MM-dd"; "" when invalid. */
    fun normalizeIsoDate(raw: String?): String {
        val text = (raw ?: "").trim()
        if (!DATE_RE.matches(text)) return ""
        return try {
            LocalDate.parse(text, DateTimeFormatter.ISO_LOCAL_DATE).toString()
        } catch (_: Throwable) {
            ""
        }
    }

    fun newTodoItem(
        title: String,
        kind: String,
        timeText: String,
        dateText: String,
        today: LocalDate,
    ): TodoItem {
        val k = kind.trim()
        val item = TodoItem(
            id = UUID.randomUUID().toString().replace("-", ""),
            title = title.trim().take(TITLE_LIMIT),
            kind = if (KINDS.contains(k)) k else "once",
            time = normalizeHhmm(timeText).ifEmpty { DEFAULT_TODO_TIME },
            date = "",
            enabled = true,
            firedLeadSlot = "",
            firedDueSlot = "",
        )
        return if (item.kind == "once") {
            item.copy(date = normalizeIsoDate(dateText).ifEmpty { today.toString() })
        } else item
    }

    /** Drops non-dict / blank-title entries, clamps every field, de-dupes ids, caps the list. */
    fun cleanItems(raw: List<TodoItem?>): List<TodoItem> {
        val out = ArrayList<TodoItem>()
        val seen = HashSet<String>()
        for (it in raw) {
            if (it == null) continue
            val title = it.title.trim().take(TITLE_LIMIT)
            if (title.isEmpty()) continue
            if (out.size >= ITEMS_LIMIT) break
            var id = it.id.trim()
            if (id.isEmpty() || seen.contains(id)) id = UUID.randomUUID().toString().replace("-", "")
            seen.add(id)
            val kind = if (KINDS.contains(it.kind.trim())) it.kind.trim() else "once"
            out.add(
                it.copy(
                    id = id,
                    title = title,
                    kind = kind,
                    time = normalizeHhmm(it.time).ifEmpty { DEFAULT_TODO_TIME },
                    date = normalizeIsoDate(it.date),
                )
            )
        }
        return out
    }

    // ------------------------------------------------------------- scheduling

    /**
     * The most recent occurrence of `hour:minute` that is still inside the
     * grace window — `yesterday` when now <= yesterday+grace (i.e. just after
     * midnight, a 23:5x reminder from last night is still owed), otherwise
     * today or tomorrow depending on whether today's slot has passed.
     */
    private fun dailyDue(
        now: LocalDateTime,
        hour: Int,
        minute: Int,
        leadMinutes: Int,
        grace: java.time.Duration,
    ): LocalDateTime {
        val today = LocalDateTime.of(now.year, now.monthValue, now.dayOfMonth, hour, minute)
        val yesterday = today.minusDays(1)
        if (now <= yesterday.plus(grace)) return yesterday
        if (today <= now) {
            val tomorrow = today.plusDays(1)
            val firstTomorrow = if (leadMinutes > 0) tomorrow.minusMinutes(leadMinutes.toLong()) else tomorrow
            if (now >= firstTomorrow) return tomorrow
            return today
        }
        return today
    }

    /** (leadInstant, dueInstant) for one item; either may be null. */
    fun fireDatetimes(
        item: TodoItem,
        leadMinutes: Int,
        now: LocalDateTime,
        grace: java.time.Duration,
    ): Pair<LocalDateTime?, LocalDateTime?> {
        val timeText = normalizeHhmm(item.time)
        if (timeText.isEmpty()) return null to null
        val parts = timeText.split(":")
        val hour = parts[0].toInt()
        val minute = parts[1].toInt()

        if (item.kind == "daily") {
            val due = dailyDue(now, hour, minute, leadMinutes, grace)
            val lead = if (leadMinutes > 0) due.minusMinutes(leadMinutes.toLong()) else null
            return lead to due
        }
        val dateText = normalizeIsoDate(item.date)
        if (dateText.isEmpty()) return null to null
        val day = try {
            LocalDate.parse(dateText, DateTimeFormatter.ISO_LOCAL_DATE)
        } catch (_: Throwable) {
            return null to null
        }
        val due = LocalDateTime.of(day.year, day.monthValue, day.dayOfMonth, hour, minute)
        val lead = if (leadMinutes > 0) due.minusMinutes(leadMinutes.toLong()) else null
        return lead to due
    }

    /**
     * Decides what fires now. Returns (reminders to show, updated item list).
     * Mirrors `advance_todo_state` line for line, including the silent stamping
     * outside the grace window and the automatic archiving of stale `once` items.
     */
    fun advanceState(
        items: List<TodoItem>,
        prefs: Prefs,
        now: LocalDateTime,
        graceMinutes: Int = prefs.graceMinutes,
    ): Pair<List<Fire>, List<TodoItem>> {
        if (!prefs.enabled) return emptyList<Fire>() to items.toList()

        val leadMinutes = prefs.leadMinutes.coerceAtLeast(0)
        val grace = java.time.Duration.ofMinutes(graceMinutes.coerceAtLeast(0).toLong())
        val fires = ArrayList<Fire>()
        val newItems = ArrayList<TodoItem>(items.size)

        for (item in items) {
            if (!item.enabled) {
                newItems.add(item)
                continue
            }
            val (leadDt, dueDt) = fireDatetimes(item, leadMinutes, now, grace)
            val timeText = normalizeHhmm(item.time).ifEmpty { item.time }

            // The two phases share one loop in the desktop code:
            //   for phase, fire_dt, slot_key in (("lead", lead_dt, "fired_lead_slot"),
            //                                    ("due", due_dt, "fired_due_slot")):
            var current = item
            for ((phase, fireDt, slotKey) in listOf(
                Triple("lead", leadDt, "fired_lead_slot"),
                Triple("due", dueDt, "fired_due_slot"),
            )) {
                if (fireDt == null || now < fireDt) continue
                val slot = fireDt.toLocalDate().toString() + "T" + timeText + "#" + phase
                val already = if (slotKey == "fired_lead_slot") current.firedLeadSlot else current.firedDueSlot
                if (already == slot) continue
                current = if (slotKey == "fired_lead_slot") {
                    current.copy(firedLeadSlot = slot)
                } else {
                    current.copy(firedDueSlot = slot)
                }
                if (now <= fireDt.plus(grace)) {
                    fires.add(Fire(current.id, current.title, current.time, phase))
                }
                // else: silently stamped — prevents a wake-from-sleep burst.
            }

            // A `once` item past due+grace is archived (visible but greyed out).
            if (current.kind == "once" && dueDt != null && now > dueDt.plus(grace)) {
                current = current.copy(enabled = false)
            }
            newItems.add(current)
        }
        return fires to newItems
    }

    /** Shared wording for the bubble and the speech, so they cannot drift. */
    fun fireText(fire: Fire): String = "⏰ 待办提醒：" + fire.title + "（" + fire.time + "）"

    /** Human-readable "next reminder" summary for the panel; "" when none. */
    fun summarizeNext(items: List<TodoItem>, now: LocalDateTime): String {
        var best: LocalDateTime? = null
        var bestItem: TodoItem? = null
        for (item in items) {
            if (!item.enabled) continue
            val timeText = normalizeHhmm(item.time)
            if (timeText.isEmpty()) continue
            val parts = timeText.split(":")
            val hour = parts[0].toInt()
            val minute = parts[1].toInt()

            val due = if (item.kind == "daily") {
                val day = now.toLocalDate()
                var d = LocalDateTime.of(day.year, day.monthValue, day.dayOfMonth, hour, minute)
                if (d <= now) d = d.plusDays(1)
                d
            } else {
                val dateText = normalizeIsoDate(item.date)
                if (dateText.isEmpty()) continue
                val day = try {
                    LocalDate.parse(dateText, DateTimeFormatter.ISO_LOCAL_DATE)
                } catch (_: Throwable) {
                    continue
                }
                LocalDateTime.of(day.year, day.monthValue, day.dayOfMonth, hour, minute)
            }
            if (best == null || due < best) {
                best = due
                bestItem = item
            }
        }
        val b = best ?: return ""
        val it2 = bestItem ?: return ""
        val dayLabel = when (b.toLocalDate()) {
            now.toLocalDate() -> "今天"
            now.toLocalDate().plusDays(1) -> "明天"
            else -> "${b.monthValue}月${b.dayOfMonth}日"
        }
        return if (it2.kind == "daily") "每天 " + it2.time + " " + it2.title
        else dayLabel + " " + it2.time + " " + it2.title
    }

    private val ISO = DateTimeFormatter.ISO_LOCAL_DATE

    fun isSameDay(a: LocalDate, b: LocalDate) = a == b
}
