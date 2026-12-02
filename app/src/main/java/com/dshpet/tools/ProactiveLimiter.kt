package com.dshpet.tools

import android.graphics.Bitmap
import com.dshpet.core.PetConfig
import java.time.LocalDate

/**
 * Port of the desktop `pet/proactive_limiter.py` rate limiter and the frame
 * difference test from `pet/proactive/__init__.py`.
 *
 * Why this exists: the desktop only asks a vision model to look at the screen
 * after a whole chain of cheap local checks pass — right window, dwelled long
 * enough, screen actually changed, not too many times today. Without those
 * checks a port would either nag constantly or never fire at all, and on a phone
 * every miss costs real API money.
 *
 * Everything here is pure logic over an injectable clock so the gates can be
 * proven in a test rather than by waiting 45 real seconds per case.
 */
object ProactiveLimiter {

    /** Desktop `change_threshold` is a Hamming distance over a 64-bit dHash. */
    const val HASH_BITS = 64

    /** Desktop `image_dhash`: greyscale, 9x8 sample grid → 8x8 differences. */
    private const val DHASH_W = 9
    private const val DHASH_H = 8

    /**
     * Difference hash of a bitmap, bit-compatible with the desktop's Pillow
     * version: resize to 9x8 greyscale, then for every row compare each pixel to
     * its right neighbour, MSB-first, giving 64 bits.
     *
     * Sampling instead of decoding every pixel keeps this cheap enough to run on
     * a fresh screen frame without a visible hitch.
     */
    fun dhash(src: Bitmap): Long {
        var hash = 0L
        var bit = 0
        // Nearest-neighbour sampling on an evenly spaced grid: same effect as
        // Pillow's resize(..., NEAREST) without allocating the tiny bitmap.
        val xs = IntArray(DHASH_W) { (it * (src.width - 1)) / (DHASH_W - 1) }
        val ys = IntArray(DHASH_H) { (it * (src.height - 1)) / (DHASH_H - 1) }
        val row = IntArray(DHASH_W)
        for (y in 0 until DHASH_H) {
            for (x in 0 until DHASH_W) row[x] = luma(src.getPixel(xs[x], ys[y]))
            for (x in 0 until DHASH_W - 1) {
                if (row[x] > row[x + 1]) hash = hash or (1L shl bit)
                bit++
            }
        }
        return hash
    }

    private fun luma(argb: Int): Int {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        // Integer luma; the exact weights only need to match between two of our
        // own frames, since the threshold is relative to this same function.
        return (r * 299 + g * 587 + b * 114) / 1000
    }

    /** Desktop `hamming_distance`: how many of the 64 bits differ. */
    fun hamming(a: Long, b: Long): Int = java.lang.Long.bitCount(a xor b)

    /** Outcome of the cheap gates, with a stable reason for logging/UI. */
    enum class Verdict { ALLOWED, DAILY_CAP, MIN_INTERVAL, COOLDOWN, PAUSED, DISABLED }

    /**
     * Desktop `ProactiveLimiter._allow_unlocked`, in the same order:
     * circuit-breaker (paused today) → daily cap → min request interval →
     * cooldown since the last actual trigger.
     */
    fun check(
        cfg: PetConfig,
        now: Long = System.currentTimeMillis(),
        today: LocalDate = LocalDate.now(),
    ): Verdict {
        if (!cfg.proactiveEnabled) return Verdict.DISABLED
        rollDay(cfg, today)

        if (cfg.proactivePausedUntilDate == today.toString()) return Verdict.PAUSED
        if (cfg.proactiveCount >= cfg.proactiveDailyCap) return Verdict.DAILY_CAP

        val lastReq = cfg.proactiveLastRequest
        if (lastReq != 0L && (now - lastReq) / 1000.0 < cfg.proactiveMinInterval) {
            return Verdict.MIN_INTERVAL
        }

        val lastTrig = cfg.proactiveLastTrigger
        val cooldownMs = (cfg.proactiveCooldownMinutes * 60_000).toLong()
        if (lastTrig != 0L && now - lastTrig < cooldownMs) return Verdict.COOLDOWN

        return Verdict.ALLOWED
    }

    /**
     * Desktop `_load_state`: the counter resets when the date changes, so the cap
     * is per calendar day rather than per install.
     */
    fun rollDay(cfg: PetConfig, today: LocalDate = LocalDate.now()) {
        val stamp = today.toString()
        if (cfg.proactiveCountDate != stamp) {
            cfg.proactiveCountDate = stamp
            cfg.proactiveCount = 0
        }
    }

    /** Desktop `record_attempt` — a request was tried (before the answer). */
    fun recordAttempt(cfg: PetConfig, now: Long = System.currentTimeMillis()) {
        cfg.proactiveLastRequest = now
    }

    /** Desktop `record_success` — spends budget and resets the failure streak. */
    fun recordSuccess(cfg: PetConfig, now: Long = System.currentTimeMillis()) {
        cfg.proactiveLastTrigger = now
        cfg.proactiveLastRequest = now
        cfg.proactiveCount = cfg.proactiveCount + 1
        cfg.proactiveConsecutiveFailures = 0
    }

    /**
     * Desktop `record_failure`: three consecutive failures pause the rest of the
     * day, so a broken key or an offline network cannot burn the whole cap.
     */
    fun recordFailure(
        cfg: PetConfig,
        now: Long = System.currentTimeMillis(),
        today: LocalDate = LocalDate.now(),
    ) {
        cfg.proactiveLastRequest = now
        val fails = cfg.proactiveConsecutiveFailures + 1
        cfg.proactiveConsecutiveFailures = fails
        if (fails >= 3) {
            cfg.proactivePausedUntilDate = today.toString()
        }
    }
}
