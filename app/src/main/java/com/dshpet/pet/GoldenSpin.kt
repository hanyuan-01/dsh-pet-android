package com.dshpet.pet

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.view.animation.AccelerateDecelerateInterpolator
import kotlin.math.max

/**
 * Port of `pet/golden_spin.py`.
 *
 * The desktop spins the pet a full counter-clockwise turn in place: the sprite
 * stays put, the rendered frame rotates 0 -> -360 degrees. Clicking while a turn
 * is running queues one more turn and rushes the current one; every later turn
 * is faster than the one before it.
 *
 * Constants are the desktop's, verbatim:
 *   GOLDEN_SPIN_DURATION_MS   = 700
 *   GOLDEN_SPIN_END_ANGLE     = -360.0
 *   GOLDEN_SPIN_ACCEL         = 0.82
 *   GOLDEN_SPIN_MIN_REV_MS    = 200
 *   GOLDEN_SPIN_CLICK_RUSH_MS = 130
 */
class GoldenSpin(
    /** Called continuously with the current absolute rotation in degrees. */
    private val onAngle: (Float) -> Unit,
    /** Called once when the last queued turn has finished. */
    private val onFinished: () -> Unit,
) {
    private var animator: ValueAnimator? = null
    private var durationMs: Long = GOLDEN_SPIN_DURATION_MS
    private var queued = 0
    private var angle = 0f
    private var pendingAfterClick = false

    val isSpinning: Boolean get() = animator != null || queued > 0

    /** Starts one turn, or queues one more (and rushes the current one) while spinning. */
    fun spin() {
        if (isSpinning) {
            queued += 1
            rush()
            return
        }
        startTurn(0f)
    }

    /**
     * Desktop `arm_after_click`: do not spin yet — wait for the click clip to
     * finish so the spin does not fight the response animation.
     */
    fun armAfterClick() {
        pendingAfterClick = true
    }

    /** Desktop `consume_click_finished`: start the armed turn, if one is armed. */
    fun consumeClickFinished() {
        if (!pendingAfterClick) return
        pendingAfterClick = false
        spin()
    }

    /** Desktop `cancel_pending`: drop the armed turn without touching a running one. */
    fun cancelPending() {
        pendingAfterClick = false
    }

    /** Cuts the running turn short so the queued one starts sooner. */
    private fun rush() {
        val a = animator ?: return
        val played = a.currentPlayTime.coerceAtLeast(1L)
        val remaining = durationMs - played
        if (remaining <= GOLDEN_SPIN_CLICK_RUSH_MS) return
        a.cancel()
        animator = null
        startTurn(angle, startDelayMs = 0L, overrideDuration = played + GOLDEN_SPIN_CLICK_RUSH_MS)
    }

    private fun startTurn(
        fromAngle: Float,
        startDelayMs: Long = 0L,
        overrideDuration: Long = durationMs,
    ) {
        val total = max(GOLDEN_SPIN_MIN_REV_MS, overrideDuration)
        val a = ValueAnimator.ofFloat(fromAngle, GOLDEN_SPIN_END_ANGLE)
        a.startDelay = startDelayMs
        a.duration = total
        a.interpolator = AccelerateDecelerateInterpolator()
        a.addUpdateListener {
            angle = it.animatedValue as Float
            onAngle(angle)
        }
        a.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                if (animator !== animation) return
                animator = null
                angle = 0f
                onAngle(0f)
                if (queued > 0) {
                    queued -= 1
                    // every later turn is faster, but never below the floor
                    durationMs = max(
                        GOLDEN_SPIN_MIN_REV_MS,
                        (durationMs * GOLDEN_SPIN_ACCEL).toLong(),
                    )
                    startTurn(0f, overrideDuration = durationMs)
                } else {
                    durationMs = GOLDEN_SPIN_DURATION_MS
                    onFinished()
                }
            }
        })
        animator = a
        a.start()
    }

    fun cancel() {
        queued = 0
        val a = animator
        animator = null
        a?.cancel()
        angle = 0f
        onAngle(0f)
    }

    companion object {
        const val GOLDEN_SPIN_DURATION_MS = 700L
        const val GOLDEN_SPIN_END_ANGLE = -360f
        const val GOLDEN_SPIN_ACCEL = 0.82f
        const val GOLDEN_SPIN_MIN_REV_MS = 200L
        const val GOLDEN_SPIN_CLICK_RUSH_MS = 130L
    }
}
