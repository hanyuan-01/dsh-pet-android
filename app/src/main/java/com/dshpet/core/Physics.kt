package com.dshpet.core

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * 1:1 port of the desktop `pet.physics` module.
 * All constants and formulas are copied verbatim from the original Python source
 * (recovered from the PyInstaller bundle) so that drag/throw feel is identical.
 */
object Physics {

    const val SPRING_K = 200.0
    const val SPRING_C = 30.0

    /**
     * Drag-follow spring, from `PetSprite.__init__` in `pet/pet_sprite.py`
     * (`drag_spring_k = 300.0`, `drag_spring_c = 24.0`).
     *
     * Deliberately stiffer than [SPRING_K]/[SPRING_C]: the drag spring has to
     * track the finger, while the general spring is used for settling moves. The
     * port was using 200/30 for dragging too, which is visibly laggy — at 60 Hz a
     * 200/30 spring needs ~120 ms to close a 40 px gap.
     */
    const val DRAG_SPRING_K = 300.0
    const val DRAG_SPRING_C = 24.0

    const val TRAIL_KEEP_SEC = 0.15
    const val RELEASE_WINDOW_SEC = 0.12
    const val RELEASE_STALE_SEC = 0.15
    const val MIN_SPAN_SEC = 0.02
    const val SEG_MIN_DT = 0.008

    const val DEAD_ZONE_SPEED = 500.0
    const val MAX_THROW_SPEED = 6000.0
    const val PEAK_WEIGHT = 0.5
    const val ACCEL_REF = 8000.0
    const val ACCEL_GAIN_MAX = 0.6

    /**
     * `pet.physics.THROW_STRENGTH_CAPS`, read out of the module's
     * `BUILD_CONST_KEY_MAP` (keys `('gentle','standard','strong','crazy')`,
     * values `3600.0 / 4800.0 / 7200.0 / 9000.0`).
     *
     * These are the caps handed to `estimate_release_velocity`; note they are NOT
     * [MAX_THROW_SPEED] (6000) — `standard` is lower and `strong`/`crazy` are
     * higher. The previous Android port used 2200/3400/4600/6000, which made
     * every strength weaker than the desktop and the two strongest identical.
     */
    val THROW_STRENGTH_CAPS = linkedMapOf(
        "gentle" to 3600.0,
        "standard" to 4800.0,
        "strong" to 7200.0,
        "crazy" to 9000.0,
    )

    /** Desktop `throw_speed_cap(strength)`: normalise, then index the map. */
    fun throwSpeedCap(strength: String?): Double =
        THROW_STRENGTH_CAPS[normalizeThrowStrength(strength)] ?: THROW_STRENGTH_CAPS.getValue("standard")

    const val SLINGSHOT_MIN_DISTANCE = 24.0
    const val SLINGSHOT_MAX_DISTANCE = 160.0
    const val SLINGSHOT_BASE_SPEED = 900.0
    const val SLINGSHOT_MAX_DEFORMATION = 1.3

    const val GRAVITY = 1400.0
    const val RESTITUTION = 0.68
    const val GROUND_FRICTION = 2.5
    const val REST_VY = 40.0
    const val GROUND_BOUNCE_STOP_VY = 120.0
    const val REST_VX = 15.0
    const val WALL_BOUNCE_STOP_VX = 60.0

    fun normalizeThrowStrength(value: String?): String {
        val s = (value ?: "").trim().lowercase()
        return if (THROW_STRENGTH_CAPS.containsKey(s)) s else "standard"
    }

    /** Soft ceiling: cap*(1-e^(-s/cap)). Keeps fast throws distinguishable. */
    fun softClampSpeed(speed: Double, cap: Double): Double {
        if (speed <= 0.0 || cap <= 0.0) return 0.0
        return cap * (1.0 - exp(-speed / cap))
    }

    /** Flight animation playback multiplier (frame-skip smoothing at high speed). */
    fun flightAnimSpeed(speedPxS: Double): Double {
        val s = max(0.0, speedPxS)
        return 1.0 + min(s / 1400.0, 1.0) * 0.75
    }

    /** Map pull distance to an ease-out launch speed bounded by cap. */
    fun slingshotSpeed(distance: Double, minimum: Double, maximum: Double, cap: Double): Double {
        if (distance < minimum || maximum <= minimum || cap <= 0.0) return 0.0
        val u = max(0.0, min(1.0, (distance - minimum) / (maximum - minimum)))
        val eased = 1.0 - (1.0 - u).pow(2)
        val raw = SLINGSHOT_BASE_SPEED + (3.0 * cap - SLINGSHOT_BASE_SPEED) * eased
        return softClampSpeed(raw, cap)
    }

    /**
     * Smooth x/y scale factors for an anisotropic slingshot stretch.
     * Returns Pair(scaleX, scaleY).
     */
    fun slingshotDeformation(pullX: Double, pullY: Double, progress0: Double, maximum0: Double): Pair<Double, Double> {
        val progress = max(0.0, min(1.0, progress0))
        val maximum = max(1.0, maximum0)
        val distance = hypot(pullX, pullY)
        if (distance <= 1e-06 || progress <= 0.0) return 1.0 to 1.0
        val ux = pullX / distance
        val uy = pullY / distance
        val stretch = 1.0 + (maximum - 1.0) * progress
        val squeeze = 1.0 - (1.0 - 1.0 / maximum) * progress
        return hypot(stretch * ux, squeeze * uy) to hypot(stretch * uy, squeeze * ux)
    }

    /** Sample a first-flight parabolic path relative to its launch point. */
    fun slingshotTrajectory(vx: Double, vy: Double, duration: Double, points: Int, gravity: Double): List<Pair<Double, Double>> {
        if (duration <= 0.0 || points <= 0) return emptyList()
        if (points == 1) return listOf(0.0 to 0.0)
        val step = duration / (points - 1)
        val out = ArrayList<Pair<Double, Double>>(points)
        for (i in 0 until points) {
            val t = i * step
            out.add((vx * t) to (vy * t + 0.5 * gravity * t * t))
        }
        return out
    }

    /** Over-damped spring single-step velocity (caller then does x += v*dt). */
    fun springVelocity(v: Double, x: Double, target: Double, dt: Double, k: Double = SPRING_K, c: Double = SPRING_C): Double =
        v + ((target - x) * k - v * c) * dt

    private fun window(trail: List<TrailPoint>, now: Double, windowSec: Double): List<TrailPoint> {
        val cut = now - windowSec
        return trail.filter { it.t >= cut }
    }

    data class TrailPoint(val t: Double, val x: Double, val y: Double)

    /** Estimate release velocity from the drag trail. Returns (vx, vy). */
    fun estimateReleaseVelocity(trail: List<TrailPoint>, now: Double, cap: Double): Pair<Double, Double> {
        if (trail.isEmpty()) return 0.0 to 0.0
        if (now - trail.last().t > RELEASE_STALE_SEC) return 0.0 to 0.0
        val win = window(trail, now, RELEASE_WINDOW_SEC)
        if (win.size < 2) return 0.0 to 0.0
        val t0 = win.first().t
        val x0 = win.first().x
        val y0 = win.first().y
        val t1 = win.last().t
        val x1 = win.last().x
        val y1 = win.last().y
        val span = t1 - t0
        if (span < MIN_SPAN_SEC) return 0.0 to 0.0

        val dx = x1 - x0
        val dy = y1 - y0
        val baseVx = dx / span
        val baseVy = dy / span
        val baseSpeed = hypot(baseVx, baseVy)

        // Segments: (speed, timestamp)
        val segSpeeds = ArrayList<Pair<Double, Double>>()
        var px = x0
        var py = y0
        var pt = t0
        for (i in 1 until win.size) {
            val p = win[i]
            val dt = p.t - pt
            if (dt >= SEG_MIN_DT) {
                segSpeeds.add(hypot(p.x - px, p.y - py) / dt to p.t)
                px = p.x; py = p.y; pt = p.t
            }
        }
        var peakSpeed = baseSpeed
        for ((s, _) in segSpeeds) if (s > peakSpeed) peakSpeed = s

        var accel = 0.0
        if (segSpeeds.size >= 2) {
            val first = segSpeeds.first()
            val last = segSpeeds.last()
            accel = (last.first - first.first) / max(last.second - first.second, MIN_SPAN_SEC)
        }

        var speed = (1.0 - PEAK_WEIGHT) * baseSpeed + PEAK_WEIGHT * peakSpeed
        val gain = 1.0 + min(max(accel, 0.0) / ACCEL_REF, 1.0) * ACCEL_GAIN_MAX
        speed = softClampSpeed(speed * gain, cap)

        if (baseSpeed < 1e-06) return 0.0 to speed
        return (baseVx / baseSpeed * speed) to (baseVy / baseSpeed * speed)
    }

    data class ThrowResult(val px: Double, val py: Double, val vx: Double, val vy: Double, val bounced: Boolean)

    /**
     * Single integration step + boundary bounce.
     * bounceStopVy: vertical speed cutoff on landing (small bounces stop simulating).
     * wallStopVx: horizontal speed cutoff on wall hit (slow wall-slide does not rebound).
     */
    fun throwStep(
        px0: Double, py0: Double, vx0: Double, vy0: Double, dt: Double,
        left: Double, top: Double, right: Double, bottom: Double,
        gravity: Double = GRAVITY,
        bounceStopVy: Double = GROUND_BOUNCE_STOP_VY,
        wallStopVx: Double = WALL_BOUNCE_STOP_VX,
    ): ThrowResult {
        var px = px0
        var py = py0
        var vx = vx0
        var vy = vy0

        vy += gravity * dt
        px += vx * dt
        py += vy * dt
        var bounced = false

        if (px < left) {
            px = left
            vx = if (abs(vx) < wallStopVx) 0.0 else abs(vx) * RESTITUTION
            bounced = true
        } else if (px > right) {
            px = right
            vx = if (abs(vx) < wallStopVx) 0.0 else -abs(vx) * RESTITUTION
            bounced = true
        }

        if (py < top) {
            py = top
            vy = abs(vy) * RESTITUTION
            bounced = true
        } else if (py >= bottom) {
            py = bottom
            vx *= max(0.0, 1.0 - GROUND_FRICTION * dt)
            vy = if (abs(vy) < bounceStopVy) 0.0 else -abs(vy) * RESTITUTION
            bounced = true
        }

        return ThrowResult(px, py, vx, vy, bounced)
    }

    /** Throw termination test: grounded + low speed on both axes, or low speed after bouncing. */
    fun isAtRest(py: Double, vx: Double, vy: Double, bottom: Double, bounced: Boolean, speed: Double): Boolean {
        if (py >= bottom - 1.0 && abs(vy) < 1.0 && abs(vx) < REST_VX) return true
        return bounced && speed < REST_VY && abs(vy) < 1.0
    }
}
