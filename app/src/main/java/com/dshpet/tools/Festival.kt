package com.dshpet.tools

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * Port of the desktop `pet/festival` package (data + pure logic).
 *
 * The desktop keeps a 46-entry festival table plus five quote tables; both are
 * dumped verbatim into `assets/data/festival_data.json` so this port matches the
 * desktop's wording instead of re-inventing greetings. Everything here is pure
 * logic — the timer and the bubble live in `PetService`, exactly like the
 * desktop splits `festival/__init__.py` from `festival/service.py`.
 */
object Festival {

    private const val TAG = "Festival"
    private const val ASSET = "data/festival_data.json"

    // ---- categories / kinds (desktop constants) -------------------------
    const val CATEGORY_CN = "cn"
    const val CATEGORY_SOLAR_TERM = "solar_term"
    const val CATEGORY_WEST = "west"
    val CATEGORY_ORDER = listOf(CATEGORY_CN, CATEGORY_SOLAR_TERM, CATEGORY_WEST)

    private const val KIND_SOLAR = "solar"
    private const val KIND_LUNAR = "lunar"
    private const val KIND_LUNAR_LAST = "lunar_last"
    private const val KIND_SOLAR_TERM = "solar_term"
    private const val KIND_EASTER = "easter"
    private const val KIND_NTH_WEEKDAY = "nth_weekday"

    // ---- reminder window -------------------------------------------------
    const val MODE_TIMES = "times"
    const val MODE_CUSTOM = "custom"
    const val DEFAULT_MODE = MODE_TIMES
    const val DEFAULT_COUNT = 2
    const val MIN_COUNT = 1
    const val MAX_COUNT = 6
    const val DEFAULT_TIMES = "09:00"
    private const val WINDOW_START_MINUTE = 540   // 09:00
    private const val WINDOW_END_MINUTE = 1260    // 21:00
    const val DEFAULT_SHOW_QUOTE = true
    const val NO_FESTIVAL_TEXT = "今天没有特别的节日或节气。"

    /** One row of the desktop festival table. */
    data class F(
        val id: String,
        val name: String,
        val categories: Set<String>,
        val kind: String,
        val month: Int,
        val day: Int,
        val lunarMonth: Int,
        val lunarDay: Int,
        val term: String,
        val weekday: Int,
        val nth: Int,
    )

    /** Normalised reminder configuration (desktop `normalize_festival_config`). */
    data class Cfg(
        val enabled: Boolean = false,
        val cn: Boolean = true,
        val solarTerms: Boolean = true,
        val west: Boolean = true,
        val mode: String = DEFAULT_MODE,
        val count: Int = DEFAULT_COUNT,
        val times: List<String> = listOf(DEFAULT_TIMES),
        val showQuote: Boolean = DEFAULT_SHOW_QUOTE,
        val speak: Boolean = false,
        val customCn: List<String> = emptyList(),
        val customWest: List<String> = emptyList(),
    )

    // ---- tables ----------------------------------------------------------

    /** The 46 festivals, in the desktop's declaration order. */
    val FESTIVALS: List<F> = listOf(
        F("yuandan", "元旦", setOf("cn"), "solar", 1, 1, 0, 0, "", 0, 0),
        F("chunjie", "春节", setOf("cn"), "lunar", 0, 0, 1, 1, "", 0, 0),
        F("yuanxiao", "元宵节", setOf("cn"), "lunar", 0, 0, 1, 15, "", 0, 0),
        F("longtaitou", "龙抬头", setOf("cn"), "lunar", 0, 0, 2, 2, "", 0, 0),
        F("laodongjie", "劳动节", setOf("cn"), "solar", 5, 1, 0, 0, "", 0, 0),
        F("duanwu", "端午节", setOf("cn"), "lunar", 0, 0, 5, 5, "", 0, 0),
        F("ertongjie", "儿童节", setOf("cn"), "solar", 6, 1, 0, 0, "", 0, 0),
        F("qixi", "七夕节", setOf("cn"), "lunar", 0, 0, 7, 7, "", 0, 0),
        F("zhongyuan", "中元节", setOf("cn"), "lunar", 0, 0, 7, 15, "", 0, 0),
        F("zhongqiu", "中秋节", setOf("cn"), "lunar", 0, 0, 8, 15, "", 0, 0),
        F("chongyang", "重阳节", setOf("cn"), "lunar", 0, 0, 9, 9, "", 0, 0),
        F("guoqingjie", "国庆节", setOf("cn"), "solar", 10, 1, 0, 0, "", 0, 0),
        F("labajie", "腊八节", setOf("cn"), "lunar", 0, 0, 12, 8, "", 0, 0),
        F("chuxi", "除夕", setOf("cn"), "lunar_last", 0, 0, 0, 0, "", 0, 0),
        F("term_00", "小寒", setOf("solar_term"), "solar_term", 0, 0, 0, 0, "小寒", 0, 0),
        F("term_01", "大寒", setOf("solar_term"), "solar_term", 0, 0, 0, 0, "大寒", 0, 0),
        F("term_02", "立春", setOf("solar_term"), "solar_term", 0, 0, 0, 0, "立春", 0, 0),
        F("term_03", "雨水", setOf("solar_term"), "solar_term", 0, 0, 0, 0, "雨水", 0, 0),
        F("term_04", "惊蛰", setOf("solar_term"), "solar_term", 0, 0, 0, 0, "惊蛰", 0, 0),
        F("term_05", "春分", setOf("solar_term"), "solar_term", 0, 0, 0, 0, "春分", 0, 0),
        F("qingming", "清明节", setOf("solar_term", "cn"), "solar_term", 0, 0, 0, 0, "清明", 0, 0),
        F("term_07", "谷雨", setOf("solar_term"), "solar_term", 0, 0, 0, 0, "谷雨", 0, 0),
        F("term_08", "立夏", setOf("solar_term"), "solar_term", 0, 0, 0, 0, "立夏", 0, 0),
        F("term_09", "小满", setOf("solar_term"), "solar_term", 0, 0, 0, 0, "小满", 0, 0),
        F("term_10", "芒种", setOf("solar_term"), "solar_term", 0, 0, 0, 0, "芒种", 0, 0),
        F("term_11", "夏至", setOf("solar_term"), "solar_term", 0, 0, 0, 0, "夏至", 0, 0),
        F("term_12", "小暑", setOf("solar_term"), "solar_term", 0, 0, 0, 0, "小暑", 0, 0),
        F("term_13", "大暑", setOf("solar_term"), "solar_term", 0, 0, 0, 0, "大暑", 0, 0),
        F("term_14", "立秋", setOf("solar_term"), "solar_term", 0, 0, 0, 0, "立秋", 0, 0),
        F("term_15", "处暑", setOf("solar_term"), "solar_term", 0, 0, 0, 0, "处暑", 0, 0),
        F("term_16", "白露", setOf("solar_term"), "solar_term", 0, 0, 0, 0, "白露", 0, 0),
        F("term_17", "秋分", setOf("solar_term"), "solar_term", 0, 0, 0, 0, "秋分", 0, 0),
        F("term_18", "寒露", setOf("solar_term"), "solar_term", 0, 0, 0, 0, "寒露", 0, 0),
        F("term_19", "霜降", setOf("solar_term"), "solar_term", 0, 0, 0, 0, "霜降", 0, 0),
        F("term_20", "立冬", setOf("solar_term"), "solar_term", 0, 0, 0, 0, "立冬", 0, 0),
        F("term_21", "小雪", setOf("solar_term"), "solar_term", 0, 0, 0, 0, "小雪", 0, 0),
        F("term_22", "大雪", setOf("solar_term"), "solar_term", 0, 0, 0, 0, "大雪", 0, 0),
        F("term_23", "冬至", setOf("solar_term"), "solar_term", 0, 0, 0, 0, "冬至", 0, 0),
        F("valentine", "情人节", setOf("west"), "solar", 2, 14, 0, 0, "", 0, 0),
        F("april_fools", "愚人节", setOf("west"), "solar", 4, 1, 0, 0, "", 0, 0),
        F("easter", "复活节", setOf("west"), "easter", 0, 0, 0, 0, "", 0, 0),
        F("mothers_day", "母亲节", setOf("west"), "nth_weekday", 5, 0, 0, 0, "", 6, 2),
        F("fathers_day", "父亲节", setOf("west"), "nth_weekday", 6, 0, 0, 0, "", 6, 3),
        F("halloween", "万圣节", setOf("west"), "solar", 10, 31, 0, 0, "", 0, 0),
        F("christmas_eve", "平安夜", setOf("west"), "solar", 12, 24, 0, 0, "", 0, 0),
        F("christmas", "圣诞节", setOf("west"), "solar", 12, 25, 0, 0, "", 0, 0),
    )

    private var quotesCn: Map<String, List<String>> = emptyMap()
    private var quotesWest: Map<String, List<String>> = emptyMap()
    private var quotesWestMovie: Map<String, List<String>> = emptyMap()
    private var quotesWestGame: Map<String, List<String>> = emptyMap()
    private var quotesWestSong: Map<String, List<String>> = emptyMap()

    @Volatile private var loaded = false

    /** Loads the quote tables from assets (idempotent; safe to call repeatedly). */
    @Synchronized
    fun load(ctx: Context) {
        if (loaded) return
        try {
            val text = ctx.assets.open(ASSET).bufferedReader().use { it.readText() }
            val root = JSONObject(text)
            quotesCn = readQuotes(root, "quotes_cn")
            quotesWest = readQuotes(root, "quotes_west")
            quotesWestMovie = readQuotes(root, "quotes_west_movie")
            quotesWestGame = readQuotes(root, "quotes_west_game")
            quotesWestSong = readQuotes(root, "quotes_west_song")
            loaded = true
        } catch (t: Throwable) {
            Log.e(TAG, "festival quotes failed: $t")
        }
    }

    private fun readQuotes(root: JSONObject, key: String): Map<String, List<String>> {
        val node = root.optJSONObject(key) ?: return emptyMap()
        val out = HashMap<String, List<String>>(node.length() * 2)
        for (id in node.keys()) {
            val arr: JSONArray = node.optJSONArray(id) ?: continue
            val list = ArrayList<String>(arr.length())
            for (i in 0 until arr.length()) list.add(arr.optString(i))
            out[id] = list
        }
        return out
    }

    // ---- config ----------------------------------------------------------

    /**
     * Reads the 11 `festival_reminder_*` / `festival_custom_quotes_*` keys from
     * [com.dshpet.core.PetConfig]. Defaults follow the desktop exactly, including
     * `enabled = false` (the feature is an active-interruption one and ships off).
     */
    fun config(cfg: com.dshpet.core.PetConfig): Cfg = Cfg(
        enabled = cfg.festivalReminderEnabled,
        cn = cfg.festivalCn,
        solarTerms = cfg.festivalSolarTerms,
        west = cfg.festivalWest,
        mode = cfg.festivalMode.let { if (it == MODE_CUSTOM) MODE_CUSTOM else MODE_TIMES },
        count = cfg.festivalCount.coerceIn(MIN_COUNT, MAX_COUNT),
        times = cleanTimes(cfg.festivalTimes),
        showQuote = cfg.festivalShowQuote,
        speak = cfg.festivalSpeak,
        customCn = cleanQuotes(cfg.festivalCustomCn),
        customWest = cleanQuotes(cfg.festivalCustomWest),
    )

    /** `clean_custom_times`: keeps only valid `HH:MM`, normalised and de-duplicated. */
    fun cleanTimes(raw: String): List<String> {
        val re = Regex("^([01]?\\d|2[0-3]):([0-5]\\d)$")
        val out = LinkedHashSet<String>()
        raw.split(Regex("[,，;；\\s]+")).forEach { part ->
            val t = part.trim()
            if (t.isEmpty()) return@forEach
            val m = re.find(t) ?: return@forEach
            val h = m.groupValues[1].toInt()
            val mi = m.groupValues[2].toInt()
            out.add(String.format("%02d:%02d", h, mi))
        }
        return out.toList()
    }

    private fun cleanQuotes(raw: String): List<String> =
        raw.split('\n').map { it.trim() }.filter { it.isNotEmpty() }

    fun enabledCategories(cfg: Cfg): Set<String> {
        val out = HashSet<String>(3)
        if (cfg.cn) out.add(CATEGORY_CN)
        if (cfg.solarTerms) out.add(CATEGORY_SOLAR_TERM)
        if (cfg.west) out.add(CATEGORY_WEST)
        return out
    }

    fun isFestivalEnabled(f: F, cfg: Cfg): Boolean =
        f.categories.any { it in enabledCategories(cfg) }

    // ---- matching --------------------------------------------------------

    private fun matches(f: F, day: LocalDate): Boolean = when (f.kind) {
        KIND_SOLAR -> day.monthValue == f.month && day.dayOfMonth == f.day
        KIND_LUNAR -> {
            val lunar = ChineseCalendar.toLunar(day)
            when {
                lunar == null -> false
                lunar.isLeap -> false
                else -> lunar.month == f.lunarMonth && lunar.day == f.lunarDay
            }
        }
        KIND_LUNAR_LAST -> day == ChineseCalendar.newYearEve(day.year)
        KIND_SOLAR_TERM -> ChineseCalendar.solarTermOn(day) == f.term
        KIND_EASTER -> day == ChineseCalendar.easter(day.year)
        KIND_NTH_WEEKDAY -> {
            // Desktop weekday is 0=Monday..6=Sunday; ChineseCalendar uses 1..7.
            val wd = if (f.weekday == 0) 7 else f.weekday + 1
            day == ChineseCalendar.nthWeekday(day.year, f.month, wd, f.nth)
        }
        else -> false
    }

    /** Every festival that falls on [day], in the desktop's priority order. */
    fun festivalsOn(day: LocalDate, cfg: Cfg): List<F> {
        val rank = HashMap<String, Int>(4)
        CATEGORY_ORDER.forEachIndexed { i, c -> rank[c] = i }
        return FESTIVALS
            .filter { isFestivalEnabled(it, cfg) && matches(it, day) }
            .sortedWith(
                compareBy(
                    { f -> f.categories.minOf { rank[it] ?: 99 } },
                    { f -> f.name },
                ),
            )
    }

    // ---- reminder times --------------------------------------------------

    private fun fmtMinutes(minutes: Int): String {
        val m = minutes.coerceIn(0, 1439)
        return String.format("%02d:%02d", m / 60, m % 60)
    }

    /** `reminder_times`: custom list, or [count] slots spread over 09:00–21:00. */
    fun reminderTimes(cfg: Cfg): List<String> {
        if (cfg.mode == MODE_CUSTOM) {
            val times = cfg.times.sorted()
            return if (times.isEmpty()) listOf(DEFAULT_TIMES) else times
        }
        val count = cfg.count.coerceIn(MIN_COUNT, MAX_COUNT)
        if (count == 1) return listOf(fmtMinutes(WINDOW_START_MINUTE))
        val span = WINDOW_END_MINUTE - WINDOW_START_MINUTE
        val step = span.toDouble() / (count - 1)
        return (0 until count).map { index ->
            fmtMinutes(Math.round(WINDOW_START_MINUTE + index * step).toInt())
        }
    }

    // ---- quotes ----------------------------------------------------------

    /** `quote_pool`: the built-in table for this festival, then the user's own. */
    fun quotePool(f: F, cfg: Cfg): List<String> {
        val westOnly = CATEGORY_WEST in f.categories &&
            CATEGORY_CN !in f.categories &&
            CATEGORY_SOLAR_TERM !in f.categories
        val builtin: List<String>
        val custom: List<String>
        if (westOnly) {
            builtin = (quotesWest[f.id] ?: emptyList()) +
                (quotesWestMovie[f.id] ?: emptyList()) +
                (quotesWestGame[f.id] ?: emptyList()) +
                (quotesWestSong[f.id] ?: emptyList())
            custom = cfg.customWest
        } else {
            builtin = quotesCn[f.id] ?: emptyList()
            custom = cfg.customCn
        }
        return builtin + custom
    }

    /** `pick_quote`: stable per (day, index) so the same day yields the same line. */
    fun pickQuote(f: F, day: LocalDate, index: Int, cfg: Cfg): String {
        val pool = quotePool(f, cfg)
        if (pool.isEmpty()) return ""
        val slot = ((day.toEpochDay() + 719163L + index) % pool.size + pool.size) % pool.size
        return pool[slot.toInt()]
    }

    /** `build_festival_text`: "今天是X、Y。" + the first festival's quote. */
    fun buildFestivalText(day: LocalDate, cfg: Cfg, index: Int = 0): String {
        val hits = festivalsOn(day, cfg)
        if (hits.isEmpty()) return ""
        val names = hits.joinToString("、") { it.name }
        var text = "今天是$names。"
        if (cfg.showQuote) {
            val quote = pickQuote(hits.first(), day, index, cfg)
            if (quote.isNotEmpty()) text += quote
        }
        return text
    }

    /** `reminder_slot`: the idempotency key for "this minute has been announced". */
    fun reminderSlot(now: LocalDateTime, cfg: Cfg): String {
        val hhmm = String.format("%02d:%02d", now.hour, now.minute)
        if (hhmm !in reminderTimes(cfg)) return ""
        if (festivalsOn(now.toLocalDate(), cfg).isEmpty()) return ""
        return now.toLocalDate().toString() + "T" + hhmm
    }

    /** `startup_slot`: catch-up key when the app starts after the first slot. */
    fun startupSlot(now: LocalDateTime, cfg: Cfg): String {
        if (festivalsOn(now.toLocalDate(), cfg).isEmpty()) return ""
        val first = reminderTimes(cfg).firstOrNull() ?: return ""
        val hhmm = String.format("%02d:%02d", now.hour, now.minute)
        if (hhmm <= first) return ""
        return now.toLocalDate().toString() + "T" + hhmm + "#startup"
    }

    // ---- menu helpers ----------------------------------------------------

    /** The manual "今日节日" answer (ignores the master switch, like the desktop). */
    fun remindNowText(now: LocalDateTime, cfg: Cfg): String =
        buildFestivalText(now.toLocalDate(), cfg, 0).ifEmpty { NO_FESTIVAL_TEXT }

    /** "今天是什么日子" summary used by the settings preview. */
    fun todaySummary(now: LocalDateTime): String {
        val cfg = Cfg(enabled = true)
        val hits = festivalsOn(now.toLocalDate(), cfg)
        val fmt = DateTimeFormatter.ofPattern("M月d日")
        val wk = arrayOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
        val head = now.format(fmt) + " " + wk[now.dayOfWeek.value - 1] +
            (ChineseCalendar.toLunar(now.toLocalDate())?.let { " 农历$it" } ?: "")
        if (hits.isEmpty()) return "$head · $NO_FESTIVAL_TEXT"
        return head + "\n" + hits.joinToString("\n") { "· ${it.name}" }
    }

    /** Number of days until the next festival, for the settings hint. */
    fun nextFestival(from: LocalDate, limitDays: Int = 400): Pair<LocalDate, F>? {
        val cfg = Cfg(enabled = true)
        var d = from
        repeat(limitDays) {
            val hits = festivalsOn(d, cfg)
            if (hits.isNotEmpty()) return d to hits.first()
            d = d.plusDays(1)
        }
        return null
    }

    /** Days between [a] and [b] (used by the 除夕/元宵 offsets). */
    fun daysBetween(a: LocalDate, b: LocalDate): Long = ChronoUnit.DAYS.between(a, b)
}
