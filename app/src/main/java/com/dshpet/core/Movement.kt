package com.dshpet.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * 1:1 port of the desktop `pet.movement` module (pure movement logic, no Qt).
 *
 * Rules single source of truth: facing is decided by "move target + screen position",
 * never by RNG — RNG only picks the direction (when both sides are reachable) and the
 * step length. Displacement is quantized to whole gait loops so that the window speed
 * is exactly the animation gait speed (no foot sliding).
 */
object Movement {

    /** Pick a bounded vertical wander target. */
    fun wanderTargetY(startY: Double, top: Double, bottom: Double, height: Double, margin: Double, rnd: Random): Int {
        val yLo = top + margin
        val yHi = bottom - height - margin
        if (yHi <= yLo) return startY.toInt()
        val maxDy = max(40.0, ((yHi - yLo) * 0.25).toInt().toDouble())
        val dy = rnd.nextInt(-maxDy.toInt(), maxDy.toInt() + 1)
        return min(yHi, max(yLo, startY + dy)).toInt()
    }

    /**
     * Body-frame reachable band. Returns (cx, leftBound, rightBound) where cx is the
     * body rect center and the bounds already include margin and half body width.
     */
    fun bodyReach(availLeft: Double, availRight: Double, bodyLeft: Double, bodyWidth: Double, margin: Double): Triple<Double, Double, Double> {
        val halfW = bodyWidth / 2.0
        return Triple(
            bodyLeft + halfW,
            availLeft + margin + halfW,
            availRight - margin - halfW,
        )
    }

    /** -1 left / +1 right / null both unreachable. */
    fun chooseMoveDirection(cx: Double, leftBound: Double, rightBound: Double, minDistance: Double, rnd: Random): Int? {
        val canLeft = cx - leftBound >= minDistance
        val canRight = rightBound - cx >= minDistance
        if (canLeft && canRight) return if (rnd.nextBoolean()) 1 else -1
        if (canLeft) return -1
        if (canRight) return 1
        return null
    }

    /**
     * When deviating from the center by more than the hysteresis band, return the
     * inward direction; inside the band return null.
     */
    fun inwardFacing(cx: Double, leftBound: Double, rightBound: Double, ratio: Double = 0.07): String? {
        val center = (leftBound + rightBound) / 2.0
        val band = (rightBound - leftBound) * ratio
        if (cx < center - band) return "right"
        if (cx > center + band) return "left"
        return null
    }

    data class MoveQuant(val loops: Int, val distance: Double, val duration: Double)

    /** Quantize target displacement into whole gait loops. */
    fun quantizeMove(distancePx: Double, stridePx: Double, roomPx: Double, loopDuration: Double): MoveQuant {
        val stride = max(1.0, stridePx)
        var loops = max(1, (distancePx / stride).roundToInt())
        while (loops > 1 && loops * stride > roomPx) loops -= 1
        return MoveQuant(loops, min(loops * stride, roomPx), loops * loopDuration)
    }

    data class MovePlan(
        val startX: Double,
        val targetX: Double,
        val startY: Double,
        val targetY: Double,
        val totalFrames: Int,
        val framesPerLoop: Int,
        val loops: Int,
        val loopDuration: Double,
        val duration: Double,
        val curve: DoubleArray?,
    )

    /** Frame-driven window position, decoupled from wall clock / playback speed. */
    fun movePositionAtFrame(plan: MovePlan, framesElapsed: Double): Pair<Double, Double> {
        val curve = plan.curve
        val progress: Double
        if (curve != null && curve.isNotEmpty()) {
            val perLoop = max(1, plan.framesPerLoop)
            val loops = max(1, plan.loops)
            val total = max(1, plan.totalFrames)
            val f = min(total.toDouble(), max(0.0, framesElapsed))
            val loopIdx = min((f.toInt() / perLoop), loops - 1)
            val intra = f - loopIdx * perLoop
            val last = curve.size - 1
            val pos = min(last.toDouble(), intra * last / max(1, perLoop - 1).toDouble())
            val lo = pos.toInt()
            val frac = pos - lo
            val intraProgress = curve[lo] + (curve[min(lo + 1, last)] - curve[lo]) * frac
            progress = (loopIdx + intraProgress) / loops
        } else {
            val total = max(1, plan.totalFrames)
            progress = if (framesElapsed >= total - 1) 1.0
            else min(1.0, max(0.0, framesElapsed / total.toDouble()))
        }
        val x = plan.startX + (plan.targetX - plan.startX) * progress
        val y = plan.startY + (plan.targetY - plan.startY) * progress
        return x to y
    }

    /** Wall-clock progress of the in-loop per-frame displacement curve (0..1). */
    fun curveProgressAtTime(curve: DoubleArray, framesPerLoop: Int, loops: Int, elapsed: Double, loopDuration: Double): Double {
        if (curve.isEmpty() || loopDuration <= 0.0 || loops <= 0) return 0.0
        val total = loopDuration * loops
        val e = min(max(elapsed, 0.0), total)
        val loopIdx = min((e / loopDuration).toInt(), loops - 1)
        val intraTime = e - loopIdx * loopDuration
        val u = min(1.0, max(0.0, intraTime / loopDuration))
        val last = curve.size - 1
        val pos = u * last
        val lo = pos.toInt()
        val frac = pos - lo
        val intra = curve[lo] + (curve[min(lo + 1, last)] - curve[lo]) * frac
        return (loopIdx + intra) / loops
    }

    /** Shared tested position interpolation used by MOVE animation execution. */
    fun positionAtTime(
        startX: Double, startY: Double, targetX: Double, targetY: Double,
        duration: Double, elapsed: Double, curve: DoubleArray?,
        framesPerLoop: Int, loops: Int, loopDuration: Double,
    ): Pair<Double, Double> {
        val progress = if (curve != null) {
            curveProgressAtTime(curve, framesPerLoop, loops, elapsed, loopDuration)
        } else if (duration <= 0.0) 1.0 else (elapsed / duration).coerceIn(0.0, 1.0)
        return (startX + (targetX - startX) * progress) to
            (startY + (targetY - startY) * progress)
    }
}
