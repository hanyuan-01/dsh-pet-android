package com.dshpet.pet

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.dshpet.core.Catalog
import com.dshpet.core.ProbePolicy

/**
 * Port of `pet/edge_probe.py` (边缘探头).
 *
 * The desktop behaviour: when the pet comes to rest with its real visible pixels
 * touching the left or right screen edge, it leans 45° and peeks half off-screen;
 * while peeking only idle/turn animations may play and movement is blocked; a
 * click straightens it up (and a second click / 5 s of idling sends it back);
 * dragging it away cancels the pose and restores the pre-probe x.
 *
 * The desktop computes the pose from the window's *visible pixel* rect, because
 * its window is much wider than the fish. On Android the overlay window is sized
 * exactly to the cropped sprite canvas, so "the window touches the edge" and
 * "the visible pixels touch the edge" are the same condition — the edge test is
 * therefore on the canvas rect, which reproduces the desktop result rather than
 * its arithmetic.
 *
 * State machine (identical names to the desktop):
 *   OFF -> ENTERING -> PEEKING -> STRAIGHTENING -> STRAIGHTENED -> RETURNING -> PEEKING
 */
class EdgeProbe(
    private val canvasW: () -> Double,
    private val screenW: () -> Int,
    private val posX: () -> Double,
    private val setPosX: (Double) -> Unit,
    private val onPose: (angleDeg: Float, x: Int) -> Unit,
    private val onProbeActive: (Boolean) -> Unit,
    private val onRestore: () -> Unit,
) {

    enum class Mode { OFF, ENTERING, PEEKING, STRAIGHTENING, STRAIGHTENED, RETURNING }

    @Volatile var enabled = true
        private set

    @Volatile private var hidden = false
    @Volatile var mode: Mode = Mode.OFF
        private set

    @Volatile var side: String? = null
        private set

    @Volatile var angleDeg: Float = 0f
        private set

    @Volatile var exposure: Float = 1f
        private set

    val active: Boolean get() = mode != Mode.OFF

    private val handler = Handler(Looper.getMainLooper())

    private var transitionStartMs = 0L
    private var transitionDurationMs = 0L
    private var fromAngle = 0f
    private var toAngle = 0f
    private var fromExposure = 1f
    private var toExposure = 1f
    private var lastTickMs = 0L
    private var idleRemaining = 0.0
    private var restoreX: Double? = null

    private var reentryActive = false
    private var reentryRemaining = 0.0
    private var pausedAtMs = 0L

    private fun nowMs(): Long = System.currentTimeMillis()

    // ------------------------------------------------------------- control

    fun setEnabled(v: Boolean) {
        enabled = v
        if (!v) cancel("disabled", restore = true)
    }

    fun pause() {
        if (hidden) return
        hidden = true
        handler.removeCallbacks(tick)
        pausedAtMs = nowMs()
    }

    fun resume() {
        if (!hidden) return
        hidden = false
        if (!active && !reentryActive) return
        val now = nowMs()
        if (isTransition(mode)) {
            // shift the transition start by the paused duration so the eased
            // progress resumes where it stopped
            transitionStartMs += (now - pausedAtMs)
        }
        lastTickMs = now
        handler.post(tick)
    }

    fun onDragStarted() {
        cancelReentry()
        if (active && enabled && !hidden) cancel("drag_away", restore = false)
    }

    fun onRelease(wasDragging: Boolean) {
        if (!enabled || hidden) return
        if (wasDragging) {
            if (active) cancel("drag_away", restore = false)
            maybeEnter()
        }
    }

    fun onThrowSettled() {
        if (!enabled || hidden || active) return
        maybeEnter()
    }

    fun onClicked() {
        if (!active || hidden) return
        when (mode) {
            Mode.PEEKING -> beginTransition(Mode.STRAIGHTENING, EDGE_STRAIGHTEN_MS, 0f, EDGE_ENGAGE_EXPOSURE)
            Mode.STRAIGHTENED -> idleRemaining = EDGE_IDLE_SECONDS
            Mode.RETURNING -> beginTransition(Mode.STRAIGHTENING, EDGE_STRAIGHTEN_MS, 0f, EDGE_ENGAGE_EXPOSURE)
            else -> { /* ENTERING / STRAIGHTENING: nothing */ }
        }
    }

    fun cancel(reason: String, restore: Boolean) {
        val wasActive = active
        val sideBefore = side
        mode = Mode.OFF
        side = null
        angleDeg = 0f
        exposure = 1f
        idleRemaining = 0.0
        handler.removeCallbacks(tick)
        reentryActive = false
        cancelReentry()
        val rx = restoreX
        restoreX = null
        if (wasActive) {
            Log.i(TAG, "[边缘探头] 退出 reason=$reason side=$sideBefore restore=$restore")
            // onPose also writes its x argument into the sprite position. Keep
            // the live coordinate on cancellation (not the old sentinel zero),
            // so dragging away from the right edge cannot teleport to x=0.
            onPose(0f, ProbePolicy.cancelPoseX(posX(), rx, restore).toInt())
            onProbeActive(false)
            if (restore && rx != null) setPosX(rx)
            onRestore()
        }
    }

    private fun cancelReentry() {
        reentryActive = false
        reentryRemaining = 0.0
    }

    // -------------------------------------------------------------- enter

    private fun isTransition(m: Mode): Boolean =
        m == Mode.ENTERING || m == Mode.STRAIGHTENING || m == Mode.RETURNING

    private fun maybeEnter() {
        if (!enabled || hidden || active) return
        val w = canvasW()
        if (w <= 0.0) return
        val maxX = (screenW() - w).coerceAtLeast(0.0)
        val x = posX()
        val s = when {
            x <= EDGE_EPS -> "left"
            x >= maxX - EDGE_EPS -> "right"
            else -> null
        }
        if (s == null) return
        side = s
        restoreX = x
        Log.i(TAG, "[边缘探头] 入场 side=$s x=$x maxX=$maxX")
        onProbeActive(true)
        val sign = if (s == "left") 1f else -1f
        beginTransition(Mode.ENTERING, EDGE_ENTER_MS, sign * EDGE_PROBE_ANGLE, EDGE_PEEK_EXPOSURE)
    }

    private fun beginReturn() {
        val sign = if (side == "left") 1f else -1f
        beginTransition(Mode.RETURNING, EDGE_RETURN_MS, sign * EDGE_PROBE_ANGLE, EDGE_PEEK_EXPOSURE)
    }

    private fun beginTransition(m: Mode, durationMs: Long, toAngleV: Float, toExposureV: Float) {
        val now = nowMs()
        mode = m
        transitionDurationMs = durationMs
        transitionStartMs = now
        lastTickMs = now
        fromAngle = angleDeg
        toAngle = toAngleV
        fromExposure = exposure
        toExposure = toExposureV
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    // --------------------------------------------------------------- tick

    private val tick = object : Runnable {
        override fun run() {
            if (hidden) return
            val now = nowMs()
            if (reentryActive) {
                val dt = ((now - lastTickMs) / 1000.0).coerceAtLeast(0.0)
                lastTickMs = now
                reentryRemaining = (reentryRemaining - dt).coerceAtLeast(0.0)
                if (reentryRemaining <= 0.0) {
                    cancelReentry()
                    maybeEnter()
                }
                return
            }
            if (isTransition(mode)) {
                tickTransition(now)
                return
            }
            if (mode == Mode.STRAIGHTENED) {
                val dt = ((now - lastTickMs) / 1000.0).coerceAtLeast(0.0)
                lastTickMs = now
                idleRemaining = (idleRemaining - dt).coerceAtLeast(0.0)
                if (idleRemaining <= 0.0) {
                    beginReturn()
                    return
                }
            }
            handler.postDelayed(this, TICK_MS)
        }
    }

    private fun tickTransition(now: Long) {
        val elapsedMs = ((now - transitionStartMs)).toDouble().coerceAtLeast(0.0)
        val progress = easedProgress(elapsedMs, transitionDurationMs.toDouble())
        val done = progress >= 1.0
        angleDeg = (fromAngle + (toAngle - fromAngle) * progress).toFloat()
        exposure = (fromExposure + (toExposure - fromExposure) * progress).toFloat()
        applyPose()
        if (!done) {
            handler.postDelayed(tick, TICK_MS)
            return
        }
        when (mode) {
            Mode.ENTERING -> mode = Mode.PEEKING
            Mode.STRAIGHTENING -> {
                mode = Mode.STRAIGHTENED
                idleRemaining = EDGE_IDLE_SECONDS
                lastTickMs = now
            }
            Mode.RETURNING -> mode = Mode.PEEKING
            else -> { }
        }
        handler.postDelayed(tick, TICK_MS)
    }

    /** Desktop `eased_progress(..., OutCubic)`: 1 - (1 - t)^3. */
    private fun easedProgress(elapsedMs: Double, durationMs: Double): Double {
        if (durationMs <= 0.0) return 1.0
        val t = (elapsedMs / durationMs).coerceIn(0.0, 1.0)
        val inv = 1.0 - t
        return 1.0 - inv * inv * inv
    }

    private fun applyPose() {
        val s = side ?: return
        val w = canvasW()
        if (w <= 0.0) return
        val offscreen = (1.0 - exposure.coerceIn(0f, 1f)) * w
        val x = if (s == "left") {
            -offscreen
        } else {
            screenW() - w + offscreen
        }
        onPose(angleDeg, Math.round(x).toInt())
    }

    companion object {
        private const val TAG = "EdgeProbe"

        const val EDGE_PROBE_ANGLE = 45f
        const val EDGE_PEEK_EXPOSURE = 0.55f
        const val EDGE_ENGAGE_EXPOSURE = 0.82f
        const val EDGE_ENTER_MS = 300L
        const val EDGE_STRAIGHTEN_MS = 250L
        const val EDGE_RETURN_MS = 300L
        const val EDGE_IDLE_SECONDS = 5.0
        const val EDGE_REENTRY_SECONDS = 5.0

        /** Sub-pixel slack so "docked at the edge" is reachable after clamping. */
        private const val EDGE_EPS = 2.0
        private const val TICK_MS = 16L

        /** Catalog scaling helper used by callers that need the body rect. */
        fun bodyLeftMargin(scale: Double): Double = Catalog.BODY_BOX[0] * scale
    }
}
