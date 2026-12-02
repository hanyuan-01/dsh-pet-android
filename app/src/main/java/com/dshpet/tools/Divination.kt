package com.dshpet.tools

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * Faithful port of `pet/divination/{__init__,quotes}.py` (每日一签).
 *
 * Core invariant from the desktop module: **the same day must yield the same
 * quote**, and no quote may repeat inside one round of 48 draws. That is why the
 * desktop does not use `random` at all — it derives a seed from the date ordinal
 * through a `splitmix64` mix and walks the 48-quote book in weight order. The
 * same arithmetic is reproduced here bit for bit, so Android and the desktop
 * give identical results for a given date.
 *
 * Seed mix (exact desktop steps):
 *   x = (x + 0x9E3779B97F4A7C15) & MASK
 *   x = ((x ^ (x >>> 30)) * 0xBF58476D1CE4E5B9) & MASK
 *   x = ((x ^ (x >>> 27)) * 0x94D049BB133111EB) & MASK
 *   return x ^ (x >>> 31)
 */
object Divination {

    private const val TAG = "Divination"

    /** Desktop `TIERS`, in weight order. */
    val TIERS = listOf("上上", "上", "中平", "下")

    /** Desktop `TIER_WEIGHTS` = {上上: 4, 上: 18, 中平: 56, 下: 22} (sums to 100). */
    private val TIER_WEIGHTS = mapOf("上上" to 4, "上" to 18, "中平" to 56, "下" to 22)

    /** Desktop `WAITING_TEXT`, spoken before the quote itself. */
    const val WAITING_TEXT = "抽签中..."

    /** Python `date.toordinal()` of 1970-01-01. */
    private const val EPOCH_ORDINAL = 719_163L

    private const val SEED_SALT = 2685821657736338717L

    data class Quote(
        val id: Int,
        val tier: String,
        val title: String,
        val verses: List<String>,
        val reading: String,
    )

    @Volatile private var quotes: List<Quote> = emptyList()

    /** Loads the 48-quote book from `assets/data/divination_quotes.json`. */
    fun load(ctx: Context) {
        if (quotes.isNotEmpty()) return
        try {
            val raw = ctx.assets.open("data/divination_quotes.json")
                .bufferedReader().use { it.readText() }
            val arr = JSONArray(raw)
            val list = ArrayList<Quote>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val verses = ArrayList<String>(4)
                val vs = o.getJSONArray("verses")
                for (j in 0 until vs.length()) verses.add(vs.getString(j))
                list.add(
                    Quote(
                        id = o.getInt("id"),
                        tier = o.getString("tier"),
                        title = o.getString("title"),
                        verses = verses,
                        reading = o.getString("reading"),
                    ),
                )
            }
            quotes = list
            Log.i(TAG, "loaded ${list.size} quotes")
        } catch (t: Throwable) {
            Log.e(TAG, "quote book failed to load: $t")
        }
    }

    fun quoteCount(): Int = quotes.size

    // ------------------------------------------------------------- seeding

    private fun splitmix64(seed: Long): Long {
        var x = seed + -7046029254386353131L // 0x9E3779B97F4A7C15
        x = (x xor (x ushr 30)) * -4658895280553007687L // 0xBF58476D1CE4E5B9
        x = (x xor (x ushr 27)) * -7723592293110705685L // 0x94D049BB133111EB
        return x xor (x ushr 31)
    }

    /** Python `int(day.toordinal() * 2685821657736338717)` then splitmix. */
    private fun seedFor(day: LocalDate): Long {
        val ordinal = day.toEpochDay() + EPOCH_ORDINAL
        return splitmix64(ordinal * SEED_SALT)
    }

    /**
     * `_tier_for`: cuts the weighted [0, total) integer space at `(seed >> 11) % total`
     * and returns the tier that owns the point. `available` restricts the cut to
     * tiers that still have undrawn quotes so a round always finishes all 48.
     */
    private fun tierFor(seed: Long, available: Set<String>?): String {
        val tiers = if (available.isNullOrEmpty()) {
            TIERS
        } else {
            TIERS.filter { it in available }.ifEmpty { TIERS }
        }
        val total = tiers.sumOf { TIER_WEIGHTS[it] ?: 0 }
        if (total <= 0) return tiers.last()
        // Desktop seed is an UNSIGNED 64-bit value, so Python's `seed >> 11` and
        // `% total` both run on a non-negative integer. Kotlin's Long holds the
        // same bits with a possibly negative sign, so the shift must be `ushr`
        // (logical) and the remainder must be unsigned — a signed remainder
        // differs because 2^64 is not a multiple of the divisor.
        val point = (seed ushr 11) % total
        var acc = 0
        for (t in tiers) {
            acc += TIER_WEIGHTS[t] ?: 0
            if (point < acc) return t
        }
        return tiers.last()
    }

    /**
     * `_pick_in_tier`: equal chance among the undrawn quotes of that tier. The
     * tier ordinal (not `hashCode`) is mixed in so the result is stable across
     * processes, exactly like the desktop's anti-`hash(tier)` note.
     */
    private fun pickInTier(tier: String, seed: Long, pool: List<Quote>): Quote? {
        val candidates = pool.filter { it.tier == tier }.ifEmpty { pool }
        if (candidates.isEmpty()) return null
        val idx = TIERS.indexOf(tier).let { if (it < 0) 0 else it }
        val v = splitmix64(seed xor idx.toLong())
        // splitmix64 yields an UNSIGNED 64-bit value on the desktop, so its `%`
        // runs on the unsigned magnitude. A Kotlin Long holds the same bits with
        // a possibly negative sign, and 2^64 is not a multiple of the divisor, so
        // a signed remainder lands on a different quote. remainderUnsigned is the
        // exact unsigned operation.
        val slot = java.lang.Long.remainderUnsigned(v, candidates.size.toLong())
        return candidates[slot.toInt()]
    }

    /**
     * `draw_for_day`: deterministic draw for [day] excluding [drawnIds] (the ids
     * already seen this round, which the caller resets after 48 draws).
     */
    fun drawForDay(day: LocalDate, drawnIds: Collection<Int> = emptyList()): Quote? {
        val book = quotes
        if (book.isEmpty()) return null
        val drawn = drawnIds.toSet()
        val remaining = book.filter { it.id !in drawn }.ifEmpty { book }
        val seed = seedFor(day)
        val tier = tierFor(seed, remaining.map { it.tier }.toSet())
        return pickInTier(tier, seed, remaining)
    }

    fun quoteById(id: Int): Quote? = quotes.firstOrNull { it.id == id }

    // ----------------------------------------------------------- rendering

    /** `bubble_lines`: header + reading only (four verses do not fit a bubble). */
    fun bubbleLines(q: Quote): List<String> = listOf("〔${q.tier}〕${q.title}", q.reading)

    /** `card_lines`: header / four verses / reading. */
    fun cardLines(q: Quote): List<String> {
        val out = ArrayList<String>(6)
        out.add("〔${q.tier}〕${q.title}")
        out.addAll(q.verses)
        out.add("解签：${q.reading}")
        return out
    }

    /**
     * `speech_text`: "今日上上签，云开见月。签文：上句，下句。上句，下句。解签：…"
     * The verses are joined in pairs so TTS breathes at the full stop; a plain
     * seven-character run comes out garbled.
     */
    fun speechText(q: Quote): String {
        val upper = q.verses.take(2).joinToString("，")
        val lower = q.verses.drop(2).joinToString("，")
        return "今日${q.tier}签，${q.title}。签文：$upper。$lower。解签：${q.reading}"
    }

    /** Bubbled one-line summary used by the menu action. */
    fun bubbleText(q: Quote): String = bubbleLines(q).joinToString("\n")

    fun cardText(q: Quote): String = cardLines(q).joinToString("\n")
}
