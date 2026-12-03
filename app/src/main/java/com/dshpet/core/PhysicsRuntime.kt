package com.dshpet.core

import kotlin.math.abs
import kotlin.math.hypot

/**
 * Drag / throw runtime built on top of [Physics].
 *
 * The desktop pet follows the cursor through a damped spring and, on release, is
 * thrown with a velocity estimated from the recent pointer trail (mean of the
 * window blended with peak segment speed, accelerated by recent gain), then
 * bounces off the screen edges with restitution and ground friction until
 * [Physics.isAtRest].
 */
class PhysicsRuntime {

    private val trail = ArrayList<Physics.TrailPoint>(48)

    var dragging = false; private set
    var flying = false; private set
    var bounced = false; private set

    private var vx = 0.0
    private var vy = 0.0
    private var targetX = 0.0
    private var targetY = 0.0

    /** Throw cap in px/s, derived from the configured strength. */
    var throwCap: Double = Physics.MAX_THROW_SPEED

    // ------------------------------------------------------------- dragging

    fun startDrag(x: Double, y: Double, now: Double) {
        dragging = true
        flying = false
        bounced = false
        vx = 0.0; vy = 0.0
        targetX = x; targetY = y
        trail.clear()
        trail.add(Physics.TrailPoint(now, x, y))
    }

    fun updateDrag(x: Double, y: Double, now: Double) {
        if (!dragging) return
        targetX = x; targetY = y
        trail.add(Physics.TrailPoint(now, x, y))
        val cutoff = now - maxOf(Physics.TRAIL_KEEP_SEC, Physics.RELEASE_WINDOW_SEC) - 0.1
        while (trail.size > 2 && trail[0].t < cutoff) trail.removeAt(0)
        if (trail.size > 64) trail.removeAt(0)
    }

    fun releaseVelocity(now: Double): DoubleArray {
        val (vxr, vyr) = Physics.estimateReleaseVelocity(trail, now, throwCap)
        return doubleArrayOf(vxr, vyr)
    }

    /**
     * Ends the drag and starts the flight. Returns the launch velocity.
     *
     * Desktop `mouseReleaseEvent` refuses to throw a slow release: when the
     * estimated speed is under [Physics.DEAD_ZONE_SPEED] (500 px/s) it just
     * settles the window where it is instead of launching it. Without this a
     * careful, slow drag still ended in a throw, which is what "松手就飞" means.
     */
    fun endDrag(now: Double): DoubleArray {
        val v = releaseVelocity(now)
        dragging = false
        vx = v[0]; vy = v[1]
        flying = hypot(vx, vy) > Physics.DEAD_ZONE_SPEED
        if (!flying) { vx = 0.0; vy = 0.0 }
        bounced = false
        trail.clear()
        return v
    }

    fun cancel() {
        dragging = false
        flying = false
        vx = 0.0; vy = 0.0
        trail.clear()
    }

    fun startFlight(velX: Double, velY: Double) {
        dragging = false
        vx = velX; vy = velY
        flying = hypot(vx, vy) > Physics.REST_VX
        bounced = false
        trail.clear()
    }

    /**
     * Replaces the in-flight velocity without restarting the flight.
     *
     * Used by the collision world: a hit changes the velocity of a pet that is
     * already airborne, and calling [startFlight] again would reset [bounced] and
     * re-run the launch bookkeeping for what is really a mid-flight impulse.
     */
    fun setFlightVelocity(velX: Double, velY: Double) {
        if (!flying) return
        vx = velX; vy = velY
    }

    /** Freezes the flight in place (used when a pet settles onto the island). */
    fun stopFlight() {
        flying = false
        vx = 0.0; vy = 0.0
    }

    // ------------------------------------------------------------- stepping

    /** Spring follow step while dragging. Returns new (x, y). */
    fun dragStep(curX: Double, curY: Double, dt: Double): DoubleArray {
        if (!dragging || dt <= 0.0) return doubleArrayOf(curX, curY)
        vx = Physics.springVelocity(vx, curX, targetX, dt, Physics.DRAG_SPRING_K, Physics.DRAG_SPRING_C)
        vy = Physics.springVelocity(vy, curY, targetY, dt, Physics.DRAG_SPRING_K, Physics.DRAG_SPRING_C)
        var nx = curX + vx * dt
        var ny = curY + vy * dt
        if (abs(nx - targetX) < 0.5) nx = targetX
        if (abs(ny - targetY) < 0.5) ny = targetY
        return doubleArrayOf(nx, ny)
    }

    /**
     * Ballistic step. [left]/[top]/[right]/[bottom] bound the sprite origin.
     * Returns (x, y) and updates [flying].
     */
    fun flightStep(
        x: Double, y: Double, dt: Double,
        left: Double, top: Double, right: Double, bottom: Double,
    ): DoubleArray {
        if (!flying || dt <= 0.0) return doubleArrayOf(x, y)
        val r = Physics.throwStep(
            x, y, vx, vy, dt,
            left, top, right, bottom,
            Physics.GRAVITY, Physics.GROUND_BOUNCE_STOP_VY, Physics.WALL_BOUNCE_STOP_VX,
        )
        vx = r.vx; vy = r.vy
        if (r.bounced) bounced = true
        if (Physics.isAtRest(r.py, vx, vy, bottom, bounced, hypot(vx, vy))) {
            flying = false
            vx = 0.0; vy = 0.0
        }
        return doubleArrayOf(r.px, r.py)
    }

    fun velocity(): DoubleArray = doubleArrayOf(vx, vy)
    fun speed(): Double = hypot(vx, vy)
}
