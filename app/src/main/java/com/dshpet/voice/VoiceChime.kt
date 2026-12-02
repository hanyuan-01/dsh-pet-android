package com.dshpet.voice

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Port of `pet/voice_chime.py` (scheduling + text) and `pet/voice_chime_quotes.py`.
 *
 * The desktop announces the time through edge-tts on a schedule the user picks.
 * Android keeps the exact same scheduling and text logic and speaks through the
 * platform TTS engine (`Voice`), which is the documented Android replacement for
 * the bundled edge-tts provider.
 */
object VoiceChime {

    @Volatile private var quotes: List<String> = emptyList()

    /** Loads the 120 desktop quotes (`assets/data/chime_quotes_zh.txt`). */
    fun loadQuotes(ctx: android.content.Context) {
        if (quotes.isNotEmpty()) return
        try {
            val list = ctx.assets.open("data/chime_quotes_zh.txt")
                .bufferedReader()
                .readLines()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            quotes = list
        } catch (t: Throwable) {
            android.util.Log.e("VoiceChime", "quote load failed: $t")
        }
    }

    fun quotePool(): List<String> = quotes

    // ---- desktop constants, verbatim -------------------------------------
    const val SCHEDULE_HOURLY = "hourly"
    const val SCHEDULE_30 = "every_30"
    const val SCHEDULE_15 = "every_15"
    const val SCHEDULE_5 = "every_5"
    const val SCHEDULE_MINUTE = "every_minute"
    const val SCHEDULE_CUSTOM = "custom"

    private const val SHUFFLE_MASK = -1L // 2^64 - 1 as a signed long
    private const val SHUFFLE_MUL = 6364136223846793005L
    private const val SHUFFLE_ADD = 1442695040888963407L
    private const val SHUFFLE_SALT = -7046029254386353131L // 11400714819323198485 unsigned

    private val HOUR_CN = arrayOf(
        "十二", "一", "二", "三", "四", "五", "六", "七", "八", "九", "十", "十一",
    )

    val SCHEDULE_KEYS = arrayOf(
        SCHEDULE_HOURLY, SCHEDULE_30, SCHEDULE_15, SCHEDULE_5, SCHEDULE_MINUTE, SCHEDULE_CUSTOM,
    )

    val SCHEDULE_LABELS = arrayOf(
        "整点报时", "每 30 分钟", "每 15 分钟", "每 5 分钟", "每分钟", "自定义时间点",
    )

    fun scheduleLabel(key: String): String {
        val i = SCHEDULE_KEYS.indexOf(key)
        return if (i >= 0) SCHEDULE_LABELS[i] else SCHEDULE_LABELS[0]
    }

    // ---- period -----------------------------------------------------------

    /** `_period_cn`: <5 凌晨, <9 早上, <12 上午, ==12 中午, <18 下午, else 晚上. */
    fun periodCn(hour: Int): String = when {
        hour < 5 -> "凌晨"
        hour < 9 -> "早上"
        hour < 12 -> "上午"
        hour == 12 -> "中午"
        hour < 18 -> "下午"
        else -> "晚上"
    }

    // ---- spoken / bubble text --------------------------------------------

    /** `build_chime_text`: Chinese numerals, used for TTS input and cache keys. */
    fun chimeText(now: LocalDateTime): String {
        val h = now.hour
        val hour12 = if (h % 12 == 0) 12 else h % 12
        val hourCn = HOUR_CN[hour12 % 12]
        val period = periodCn(h)
        return if (now.minute == 0) {
            "现在是$period${hourCn}点整"
        } else {
            "现在$period${hourCn}点%02d分".format(now.minute)
        }
    }

    /** `build_chime_bubble_text`: Arabic 24h digits, used for the on-screen bubble. */
    fun chimeBubbleText(now: LocalDateTime): String {
        val period = periodCn(now.hour)
        return "现在$period %02d:%02d".format(now.hour, now.minute)
    }

    // ---- schedule ---------------------------------------------------------

    /** `is_chime_minute`. */
    fun isChimeMinute(now: LocalDateTime, schedule: String, customTimes: Set<String>): Boolean {
        val minute = now.minute
        return when (schedule) {
            SCHEDULE_HOURLY -> minute == 0
            SCHEDULE_30 -> minute % 30 == 0
            SCHEDULE_15 -> minute % 15 == 0
            SCHEDULE_5 -> minute % 5 == 0
            SCHEDULE_MINUTE -> true
            SCHEDULE_CUSTOM -> "%02d:%02d".format(now.hour, minute) in customTimes
            else -> false
        }
    }

    /** `chime_slot`: `YYYY-MM-DDTHH:MM#mode`, or "" when this minute is not a chime point. */
    fun chimeSlot(now: LocalDateTime, schedule: String, customTimes: Set<String>): String {
        if (!isChimeMinute(now, schedule, customTimes)) return ""
        return now.format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")) + "#" + schedule
    }

    /** `chime_index_in_day`: how many chimes have happened up to and including this one. */
    fun chimeIndexInDay(now: LocalDateTime, schedule: String, customTimes: Set<String>): Int {
        val minute = now.minute
        return when (schedule) {
            SCHEDULE_30 -> now.hour * 2 + (if (minute >= 30) 1 else 0)
            SCHEDULE_15 -> now.hour * 4 + minute / 15
            SCHEDULE_5 -> now.hour * 12 + minute / 5
            SCHEDULE_MINUTE -> now.hour * 60 + minute
            SCHEDULE_CUSTOM -> {
                val hhmm = "%02d:%02d".format(now.hour, minute)
                val passed = customTimes.count { it <= hhmm }
                maxOf(passed - 1, 0)
            }
            else -> now.hour
        }
    }

    // ---- quotes -----------------------------------------------------------

    /**
     * `quote_day_order`: deterministic per-day shuffle. A tiny LCG seeded with the
     * day ordinal feeds a Fisher-Yates pass, so every day has a fresh order but a
     * re-launch on the same day picks the same sequence.
     */
    fun quoteDayOrder(pool: List<String>, dayOrdinal: Long): List<String> {
        val items = pool.toMutableList()
        var state = dayOrdinal * SHUFFLE_MUL + SHUFFLE_SALT
        if (items.size < 2) return items
        for (i in items.size - 1 downTo 1) {
            state = state * SHUFFLE_MUL + SHUFFLE_ADD
            val j = ((state ushr 33) % (i + 1)).toInt()
            val t = items[j]
            items[j] = items[i]
            items[i] = t
        }
        return items
    }

    /** `pick_quote`: today's order, advanced by how many chimes already happened. */
    fun pickQuote(
        now: LocalDateTime,
        pool: List<String>,
        schedule: String,
        customTimes: Set<String>,
    ): String {
        if (pool.isEmpty()) return ""
        val order = quoteDayOrder(pool, dayOrdinal(now.toLocalDate()))
        val idx = chimeIndexInDay(now, schedule, customTimes)
        return order[((idx % order.size) + order.size) % order.size]
    }

    /** Full spoken sentence: chime text + "。" + today's quote. */
    fun chimeSentence(
        now: LocalDateTime,
        schedule: String,
        customTimes: Set<String>,
        pool: List<String>,
        showQuote: Boolean,
    ): String {
        val text = chimeText(now)
        if (!showQuote) return text
        val q = pickQuote(now, pool, schedule, customTimes)
        return if (q.isNotEmpty()) "$text。$q" else text
    }

    /** Full bubble sentence: Arabic chime text + "。" + today's quote. */
    fun bubbleSentence(
        now: LocalDateTime,
        schedule: String,
        customTimes: Set<String>,
        pool: List<String>,
        showQuote: Boolean,
    ): String {
        val text = chimeBubbleText(now)
        if (!showQuote) return text
        val q = pickQuote(now, pool, schedule, customTimes)
        return if (q.isNotEmpty()) "$text。$q" else text
    }

    /** `clean_custom_times`: split on `[,，;；\s]+`, keep only valid HH:MM. */
    fun cleanCustomTimes(raw: String): Set<String> {
        val out = LinkedHashSet<String>()
        val re = Regex("""^([01]?\d|2[0-3]):([0-5]\d)$""")
        for (piece in raw.split(Regex("[,，;；\\s]+"))) {
            val p = piece.trim()
            if (p.isEmpty()) continue
            val m = re.matchEntire(p) ?: continue
            val hh = m.groupValues[1].toInt()
            val mm = m.groupValues[2].toInt()
            out.add("%02d:%02d".format(hh, mm))
        }
        return out
    }

    /** Seconds until the next chime minute (used to wake the scheduler cheaply). */
    fun secondsToNextChime(
        now: LocalDateTime,
        schedule: String,
        customTimes: Set<String>,
    ): Long {
        if (schedule == SCHEDULE_CUSTOM) {
            val cur = now.hour * 60 + now.minute
            val sorted = customTimes.mapNotNull {
                val parts = it.split(":")
                if (parts.size == 2) parts[0].toIntOrNull()?.times(60)?.plus(parts[1].toIntOrNull() ?: 0) else null
            }.sorted()
            val next = sorted.firstOrNull { it > cur }
                ?: (sorted.firstOrNull()?.plus(24 * 60) ?: (cur + 60))
            return ((next - cur) * 60L).coerceIn(1L, 86_400L)
        }
        val step = when (schedule) {
            SCHEDULE_30 -> 30
            SCHEDULE_15 -> 15
            SCHEDULE_5 -> 5
            SCHEDULE_MINUTE -> 1
            else -> 60
        }
        val minuteOfDay = now.hour * 60 + now.minute
        val nextMinute = ((minuteOfDay / step) + 1) * step
        val deltaMin = nextMinute - minuteOfDay
        return (deltaMin * 60L - now.second).coerceIn(1L, 3600L)
    }

    /**
     * Python's `date.toordinal()` (1 = 0001-01-01), which is what the desktop feeds
     * into the shuffle. `LocalDate.toEpochDay()` counts from 1970-01-01, so the
     * constant offset matters: without it every day would pick a different quote
     * than the desktop does.
     */
    fun dayOrdinal(date: LocalDate): Long = date.toEpochDay() + 719_163L
}
