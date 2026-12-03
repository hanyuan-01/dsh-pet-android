package com.dshpet.core

import android.util.Log
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * Runtime diagnostics for the three things that are impossible to judge from a
 * screenshot: which animation the scheduler actually picked, what the gesture
 * layer decided, and whether the click sound reached the mixer.
 *
 * Why this exists: "the pet only looks around" and "the click does nothing" are
 * both reports about a *stream* of decisions, not about a frame. Without a log of
 * the chosen clip plus its category, every fix is a guess. The 60-second rollup
 * turns that stream into the numbers the acceptance criteria ask for (how many
 * idle / turn / acts / move clips in ten minutes).
 *
 * Everything is a plain `Log.i` under the `PetDiag` tag so `adb logcat -s PetDiag`
 * is the whole story, and nothing here allocates on the render path beyond a
 * short string when a clip actually changes.
 */
object PetDiag {

    private const val TAG = "PetDiag"

    /** How often the rolling histogram is printed. */
    const val SUMMARY_PERIOD_MS = 60_000L

    private var windowStartMs = 0L

    private val clipCounts = LinkedHashMap<String, Int>()
    private val clipSeconds = LinkedHashMap<String, Double>()
    private val categoryCounts = LinkedHashMap<String, Int>()
    private val categorySeconds = LinkedHashMap<String, Double>()
    private var transitions = 0
    private var totalSeconds = 0.0

    /** Per-visible-pet clip clocks; spawned pets must not overwrite one another. */
    private data class ActiveClip(val clipId: String, val category: String?, val startedMs: Long)
    private val activeClips = HashMap<String, ActiveClip>()

    private var gestureCount = 0
    private var tapCount = 0
    private var dragCount = 0
    private var longPressCount = 0
    private var soundOk = 0
    private var soundMiss = 0
    private val candidateEvents = LinkedHashMap<String, Long>()
    private val decodedFrameEvents = AtomicLong()
    private val failedFrameEvents = AtomicLong()

    // ------------------------------------------------------------ recording

    /**
     * Called on every animation switch. Credits the time the PREVIOUS clip was
     * on screen to its category before starting the new one, so the rollup
     * measures screen time rather than "number of times rolled".
     */
    fun onClipChanged(petId: String, clipId: String?, category: String?, nowMs: Long) {
        val previous = activeClips[petId]
        if (previous != null && previous.clipId != clipId) creditClip(previous, nowMs)
        if (clipId == null) {
            activeClips.remove(petId)
            return
        }
        if (clipId != previous?.clipId) {
            transitions++
            clipCounts[clipId] = (clipCounts[clipId] ?: 0) + 1
            val cat = category ?: "?"
            categoryCounts[cat] = (categoryCounts[cat] ?: 0) + 1
            Log.i(TAG, "[动作] clip=$clipId cat=$cat #$transitions")
            activeClips[petId] = ActiveClip(clipId, cat, nowMs)
        }
        if (windowStartMs == 0L) windowStartMs = nowMs
        if (nowMs - windowStartMs >= SUMMARY_PERIOD_MS) {
            summarize(nowMs)
        }
    }

    fun onPetRemoved(petId: String, nowMs: Long) {
        activeClips.remove(petId)?.let { creditClip(it, nowMs) }
    }

    private fun creditClip(active: ActiveClip, nowMs: Long) {
        val secs = ((nowMs - active.startedMs).coerceAtLeast(0L)) / 1000.0
        clipSeconds[active.clipId] = (clipSeconds[active.clipId] ?: 0.0) + secs
        active.category?.let { categorySeconds[it] = (categorySeconds[it] ?: 0.0) + secs }
        totalSeconds += secs
    }

    /** Prints the rolling histogram and resets it. */
    fun summarize(nowMs: Long) {
        val span = if (windowStartMs == 0L) 0.0 else (nowMs - windowStartMs) / 1000.0
        val pct = { cat: String ->
            val secs = categorySeconds[cat] ?: 0.0
            if (totalSeconds <= 0.0) 0.0 else secs * 100.0 / totalSeconds
        }
        val top = clipCounts.entries.sortedByDescending { it.value }.take(5)
            .joinToString(", ") { "${it.key}x${it.value}" }
        val candidateSummary = synchronized(candidateEvents) {
            candidateEvents.entries.joinToString(",") { "${it.key}=${it.value}" }
        }
        Log.i(
            TAG,
            String.format(
                Locale.US,
                "[动作统计 %.0fs] 切换=%d 时长=%.1fs | idle=%.0f%% turn=%.0f%% acts=%.0f%% move=%.0f%% drag=%.0f%% | 手势=%d 点击=%d 拖动=%d 长按=%d 音效=成功%d/未就绪%d | 解码=%d失败=%d 候选{%s} | Top: %s",
                span, transitions, totalSeconds,
                pct("idle"), pct("turn"), pct("acts"), pct("move"), pct("drag"),
                gestureCount, tapCount, dragCount, longPressCount, soundOk, soundMiss,
                decodedFrameEvents.get(), failedFrameEvents.get(), candidateSummary, top,
            ),
        )
        clipCounts.clear(); clipSeconds.clear()
        categoryCounts.clear(); categorySeconds.clear()
        activeClips.values.toList().forEach { creditClip(it, nowMs) }
        activeClips.replaceAll { _, active -> active.copy(startedMs = nowMs) }
        synchronized(candidateEvents) { candidateEvents.clear() }
        decodedFrameEvents.set(0); failedFrameEvents.set(0)
        transitions = 0; totalSeconds = 0.0
        windowStartMs = nowMs
    }

    fun onGesture(kind: String, detail: String) {
        when (kind) {
            "tap" -> tapCount++
            "drag" -> dragCount++
            "long_press" -> longPressCount++
        }
        gestureCount++
        Log.i(TAG, "[手势] $kind $detail")
    }

    fun onSound(ok: Boolean, detail: String) {
        if (ok) soundOk++ else soundMiss++
        Log.i(TAG, "[音效] ${if (ok) "played" else "MISS"} $detail")
    }

    fun onPhysics(event: String, detail: String) {
        Log.i(TAG, "[物理] $event $detail")
    }

    fun onCandidate(status: String, clipId: String, category: String, executor: String, detail: String = "") {
        synchronized(candidateEvents) { candidateEvents[status] = (candidateEvents[status] ?: 0L) + 1L }
        Log.i(TAG, "[候选] status=$status id=$clipId category=$category executor=$executor $detail")
    }

    fun onResourceDecode(clipId: String, frame: Int, success: Boolean, detail: String = "") {
        if (success) decodedFrameEvents.incrementAndGet() else failedFrameEvents.incrementAndGet()
        if (!success || frame == 0) {
            onCandidate(
                if (success) "first_frame_decoded" else "frame_decode_failed",
                clipId, "resource", "decode", "frame=$frame $detail",
            )
        }
    }

    /** Reset for a fresh measurement run. */
    fun reset() {
        windowStartMs = 0L
        clipCounts.clear(); clipSeconds.clear()
        categoryCounts.clear(); categorySeconds.clear()
        transitions = 0; totalSeconds = 0.0
        activeClips.clear()
        gestureCount = 0; tapCount = 0; dragCount = 0; longPressCount = 0
        soundOk = 0; soundMiss = 0
        synchronized(candidateEvents) { candidateEvents.clear() }
        decodedFrameEvents.set(0); failedFrameEvents.set(0)
        Log.i(TAG, "[诊断] reset")
    }
}
