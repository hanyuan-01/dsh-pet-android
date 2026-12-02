package com.dshpet.core

import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Circle chain entry: `[cx, cy, r]` (desktop `typealias Circle`). */
typealias Circle = DoubleArray

/**
 * Collision physics core, ported 1:1 from the desktop `pet/collision.py` (4.4.0).
 *
 * Pure math and geometry only — no Android types — so the whole solver can be
 * exercised from a standalone JVM harness and compared against the desktop
 * implementation value for value.
 *
 * The desktop module's own summary of what it guarantees:
 *  1. circle-chain / ellipse detection (broad-phase AABB + narrow-phase),
 *  2. mass by area, clamped to 0.5..2.5 (scale² fallback without a base box),
 *  3. impulse solve (restitution 0.82, tangential friction 0.08, Coulomb clamp,
 *     9000 px/s per-mass cap),
 *  4. position separation (inverse-mass split, at most 60 % of the overlap per
 *     pass, 1 px floor / 12 px ceiling, 0.5 px slop, full separation forced on
 *     the 3rd consecutive overlapping tick),
 *  5. a *stable* contact normal for two coincident centres (hash of the two ids,
 *     never random),
 *  6. multi-body impulse merging with iterative separation.
 */
object CollisionMath {

    const val DEFAULT_RESTITUTION = 0.82
    const val DEFAULT_FRICTION = 0.08
    const val DEFAULT_MASS_SCALE = 1.0
    const val DEFAULT_IMPULSE_CAP = 9000.0

    /**
     * Below this approach speed a contact is treated as inelastic (`e = 0`).
     *
     * Without it a resting stack keeps its stored restitution and jitters
     * forever: two bodies touching at 3 px/s would still get a 1.8× bounce.
     */
    const val IMPULSE_MIN_APPROACH_SPEED = 80.0

    /** Desktop `DEFAULT_BASE_SCALE`: the scale a body box is authored at. */
    const val DEFAULT_BASE_SCALE = 0.72

    /**
     * Restitution used when a *static* member (the island) is involved and the
     * moving body is not already thrown.
     *
     * Above 1 on purpose: the desktop wanted a lively bounce off the island's
     * capsule, and the impulse cap plus the screen walls are what keep it sane.
     */
    const val STATIC_RESTITUTION = 1.3

    const val ISLAND_MEMBER_ID = "island"

    const val FLAG_VISIBLE = 1
    const val FLAG_THROWN = 2
    const val FLAG_DRAGGING = 4
    const val FLAG_SLINGSHOT_AIMING = 8
    const val FLAG_LOCK_POSITION = 16
    const val FLAG_NO_MOVE = 32
    const val FLAG_MOUSE_THROUGH = 64
    const val FLAG_AUTO_CURSOR_HIDDEN = 128
    const val FLAG_PAUSED = 256
    const val FLAG_COLLISION_ENABLED = 512
    const val FLAG_PREDICTED_BOUNCE = 1024
    const val FLAG_STATIC = 2048

    /**
     * One body as the solver sees it.
     *
     * Mutable because the solver builds shifted copies for the separation
     * iterations ([movedMember]) and the world keeps the last snapshot.
     */
    class MemberState(
        val runtimeId: String,
        var x: Double,
        var y: Double,
        var radiusX: Double,
        var radiusY: Double,
        var vx: Double = 0.0,
        var vy: Double = 0.0,
        var mass: Double = 1.0,
        var isInfiniteMass: Boolean = false,
        var flags: Int = FLAG_VISIBLE or FLAG_COLLISION_ENABLED,
        var instanceId: String = "",
        var character: String = "",
        var scale: Double = DEFAULT_BASE_SCALE,
        var w: Double = 0.0,
        var h: Double = 0.0,
        var circles: List<Circle>? = null,
    )

    /**
     * One colliding pair, as handed to the world and to listeners.
     *
     * `j` is the normal impulse magnitude; `sep` the total separation distance.
     * `dxA..dyB` are the LAST separation iteration's deltas, while
     * `sepDxA..sepDyB` are the pair's totals across all iterations (their sum
     * over pairs equals the member's total, see [SolveResult.combined]).
     */
    class ImpulseResult(
        val tick: Int,
        val pair: String,
        val a: String,
        val b: String,
        val nx: Double,
        val ny: Double,
        val j: Double,
        val sep: Double,
        val contactX: Double,
        val contactY: Double,
        val flags: Int = 0,
        val ax: Double = 0.0,
        val ay: Double = 0.0,
        val bx: Double = 0.0,
        val by: Double = 0.0,
        val dvxA: Double = 0.0,
        val dvyA: Double = 0.0,
        val dvxB: Double = 0.0,
        val dvyB: Double = 0.0,
        val dxA: Double = 0.0,
        val dyA: Double = 0.0,
        val dxB: Double = 0.0,
        val dyB: Double = 0.0,
        val sepDxA: Double = 0.0,
        val sepDyA: Double = 0.0,
        val sepDxB: Double = 0.0,
        val sepDyB: Double = 0.0,
    )

    /** A swept hit: `[collided, nx, ny, overlap, contactX, contactY]`. */
    class SweptHit(
        val collided: Boolean,
        val nx: Double,
        val ny: Double,
        val overlap: Double,
        val contactX: Double,
        val contactY: Double,
    ) {
        companion object {
            val NONE = SweptHit(false, 0.0, 0.0, 0.0, 0.0, 0.0)
        }
    }

    class SolveResult(
        val impulses: List<ImpulseResult>,
        /** runtimeId -> `[totalDvx, totalDvy, totalDx, totalDy]`. */
        val combined: Map<String, DoubleArray>,
        val overlapHistory: Map<String, Int>,
    )

    /** Detector output: `[collided, nx, ny, overlap, contactX, contactY]`. */
    class Hit(
        val collided: Boolean,
        val nx: Double,
        val ny: Double,
        val overlap: Double,
        val contactX: Double,
        val contactY: Double,
    ) {
        companion object {
            val NONE = Hit(false, 0.0, 0.0, 0.0, 0.0, 0.0)
        }
    }

    // ------------------------------------------------------------------ mass

    /**
     * Area-weighted mass, clamped to 0.5..2.5.
     *
     * With a base box the ratio of areas decides; without one the desktop falls
     * back to `scale²` (a pet drawn at twice the authored scale is 4× the area).
     */
    fun calculateMass(
        radiusX: Double,
        radiusY: Double,
        baseRadiusX: Double? = null,
        baseRadiusY: Double? = null,
        scale: Double = DEFAULT_BASE_SCALE,
        collisionMassScale: Double = DEFAULT_MASS_SCALE,
    ): Double {
        val raw: Double = if (baseRadiusX != null && baseRadiusY != null &&
            baseRadiusX > 0.0001 && baseRadiusY > 0.0001
        ) {
            radiusX * radiusY / (baseRadiusX * baseRadiusY) * collisionMassScale
        } else {
            val scaleRatio = if (DEFAULT_BASE_SCALE > 0.0) scale / DEFAULT_BASE_SCALE else 1.0
            collisionMassScale * scaleRatio * scaleRatio
        }
        return max(0.5, min(2.5, raw))
    }

    // -------------------------------------------------------------- geometry

    /**
     * The contact normal for two centres that are exactly on top of each other.
     *
     * Derived from the *sorted* id pair so both bodies always agree and the
     * direction is stable across ticks — a random normal would make two
     * overlapping pets vibrate in a different direction every frame.
     */
    fun stableHashDirection(idA: String, idB: String): DoubleArray {
        val ordered = if (idA <= idB) listOf(idA, idB) else listOf(idB, idA)
        val key = "${ordered[0]}--${ordered[1]}"
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        val value = ((digest[0].toInt() and 0xFF) shl 24) or
            ((digest[1].toInt() and 0xFF) shl 16) or
            ((digest[2].toInt() and 0xFF) shl 8) or
            (digest[3].toInt() and 0xFF)
        // value is already unsigned 32-bit; keep the low 32 bits positive
        val angle = (value.toLong() and 0xFFFFFFFFL) % 360000L / 1000.0 * (Math.PI / 180.0)
        val ux = cos(angle)
        val uy = sin(angle)
        return if (idA == ordered[0]) doubleArrayOf(ux, uy) else doubleArrayOf(-ux, -uy)
    }

    /**
     * Three inscribed circles for a rectangle.
     *
     * Wide boxes get them along the horizontal centre line, tall boxes along the
     * vertical one. For a *wide flat* box (the island) this leaves a gap in the
     * middle — use [capsuleCircles] there instead.
     */
    fun circlesFromRect(left: Double, top: Double, width: Double, height: Double): List<Circle> {
        val w = max(0.0, width)
        val h = max(0.0, height)
        val radius = min(w, h) / 2.0
        val cx = left + w / 2.0
        val cy = top + h / 2.0
        return if (w >= h) {
            listOf(
                doubleArrayOf(left + radius, cy, radius),
                doubleArrayOf(cx, cy, radius),
                doubleArrayOf(left + w - radius, cy, radius),
            )
        } else {
            listOf(
                doubleArrayOf(cx, top + radius, radius),
                doubleArrayOf(cx, cy, radius),
                doubleArrayOf(cx, top + h - radius, radius),
            )
        }
    }

    /**
     * Stadium ("capsule") circle chain — the island body.
     *
     * Height is first truncated to [heightCap] so an expanded island card does
     * not become a wall; the radius is half of that, and the circles are laid
     * out along the axis at a spacing of at most one radius. This is the same
     * geometry the old `island_collision._island_stadium` clamp used.
     */
    fun capsuleCircles(
        left: Double,
        top: Double,
        width: Double,
        height: Double,
        heightCap: Double,
    ): List<Circle> {
        val h = min(height, heightCap)
        val r = h / 2.0
        val axisY = top + r
        val x0 = left + r
        val x1 = left + width - r
        if (x1 <= x0) return listOf(doubleArrayOf(left + width / 2.0, axisY, r))
        val span = x1 - x0
        val n = max(2, ceil(span / r).toInt() + 1)
        val step = span / (n - 1)
        val out = ArrayList<Circle>(n)
        for (i in 0 until n) out.add(doubleArrayOf(x0 + step * i, axisY, r))
        return out
    }

    /** Narrowest gap between two circle chains, capped at [limit] for early exit. */
    fun circleChainMinGap(circles1: List<Circle>, circles2: List<Circle>, limit: Double): Double {
        var best = limit
        for (c1 in circles1) {
            if (c1.size < 3) continue
            val x1 = c1[0]
            val y1 = c1[1]
            val r1 = max(0.0001, c1[2])
            for (c2 in circles2) {
                if (c2.size < 3) continue
                val x2 = c2[0]
                val y2 = c2[1]
                val r2 = max(0.0001, c2[2])
                val gap = hypot(x2 - x1, y2 - y1) - r1 - r2
                if (gap < best) {
                    best = gap
                    if (best < limit) return best
                }
            }
        }
        return best
    }

    // ------------------------------------------------------------ detection

    /**
     * Circle-chain narrow phase; the deepest overlapping circle pair wins.
     *
     * `nx, ny` points from body 1 towards body 2.
     */
    fun checkCollisionCircles(
        circles1: List<Circle>,
        circles2: List<Circle>,
        id1: String,
        id2: String,
    ): Hit {
        var bestOverlap = Double.NEGATIVE_INFINITY
        var bestNx = 0.0
        var bestNy = 0.0
        var bestCx = 0.0
        var bestCy = 0.0
        var found = false
        for (c1 in circles1) {
            if (c1.size < 3) continue
            val x1 = c1[0]
            val y1 = c1[1]
            val r1 = max(0.0001, c1[2])
            for (c2 in circles2) {
                if (c2.size < 3) continue
                val x2 = c2[0]
                val y2 = c2[1]
                val r2 = max(0.0001, c2[2])
                val dx = x2 - x1
                val dy = y2 - y1
                val distance = hypot(dx, dy)
                if (distance >= r1 + r2) continue
                val nx: Double
                val ny: Double
                if (distance < 1e-06) {
                    val dir = stableHashDirection(id1, id2)
                    nx = dir[0]
                    ny = dir[1]
                } else {
                    nx = dx / distance
                    ny = dy / distance
                }
                val overlap = r1 + r2 - distance
                val contactX = (x1 + nx * r1 + x2 - nx * r2) / 2.0
                val contactY = (y1 + ny * r1 + y2 - ny * r2) / 2.0
                if (!found || overlap > bestOverlap) {
                    found = true
                    bestOverlap = overlap
                    bestNx = nx
                    bestNy = ny
                    bestCx = contactX
                    bestCy = contactY
                }
            }
        }
        return if (!found) Hit.NONE else Hit(true, bestNx, bestNy, bestOverlap, bestCx, bestCy)
    }

    /** Ellipse fallback for members without a circle chain. */
    fun checkCollisionEllipse(
        x1: Double, y1: Double, rx1In: Double, ry1In: Double,
        x2: Double, y2: Double, rx2In: Double, ry2In: Double,
        id1: String, id2: String,
    ): Hit {
        val rx1 = max(0.0001, rx1In)
        val ry1 = max(0.0001, ry1In)
        val rx2 = max(0.0001, rx2In)
        val ry2 = max(0.0001, ry2In)
        val dx = x2 - x1
        val dy = y2 - y1
        if (abs(dx) >= rx1 + rx2 || abs(dy) >= ry1 + ry2) return Hit.NONE
        val rxSum = rx1 + rx2
        val rySum = ry1 + ry2
        val ndx = dx / rxSum
        val ndy = dy / rySum
        val ndistSq = ndx * ndx + ndy * ndy
        if (ndistSq >= 1.0) return Hit.NONE
        val ndist = sqrt(ndistSq)
        var nx: Double
        var ny: Double
        var overlap: Double
        if (ndist < 1e-06) {
            val dir = stableHashDirection(id1, id2)
            nx = dir[0]
            ny = dir[1]
            overlap = min(rxSum, rySum)
        } else {
            val physDist = hypot(dx, dy)
            if (physDist < 1e-06) {
                val dir = stableHashDirection(id1, id2)
                nx = dir[0]
                ny = dir[1]
            } else {
                nx = dx / physDist
                ny = dy / physDist
            }
            val effR1 = hypot(rx1 * nx, ry1 * ny)
            val effR2 = hypot(rx2 * nx, ry2 * ny)
            overlap = max(0.0, effR1 + effR2 - physDist)
        }
        return Hit(true, nx, ny, overlap, x1 + nx * rx1, y1 + ny * ry1)
    }

    /** Broad-phase AABB reject, then circles when both sides have a chain. */
    fun checkCollisionMembers(a: MemberState, b: MemberState): Hit {
        val circlesA = a.circles
        val circlesB = b.circles
        if (circlesA != null && circlesB != null) {
            if (abs(b.x - a.x) >= a.radiusX + b.radiusX ||
                abs(b.y - a.y) >= a.radiusY + b.radiusY
            ) {
                return Hit.NONE
            }
            return checkCollisionCircles(circlesA, circlesB, a.runtimeId, b.runtimeId)
        }
        return checkCollisionEllipse(
            a.x, a.y, a.radiusX, a.radiusY,
            b.x, b.y, b.radiusX, b.radiusY,
            a.runtimeId, b.runtimeId,
        )
    }

    // ----------------------------------------------------------- separation

    /**
     * Split an overlap between two bodies by inverse mass.
     *
     * `overlapRatio` 0.6 means at most 60 % of the *excess* overlap is removed
     * per pass, which is what stops a three-body pile from exploding; [forceFull]
     * (3rd consecutive overlapping tick) removes all of it.
     */
    fun calculatePositionSeparation(
        overlap: Double,
        nx: Double,
        ny: Double,
        invMassA: Double,
        invMassB: Double,
        overlapRatio: Double = 0.6,
        minSep: Double = 1.0,
        maxSep: Double = 12.0,
        slop: Double = 0.5,
        forceFull: Boolean = false,
    ): DoubleArray {
        val sumInvMass = invMassA + invMassB
        if (sumInvMass <= 0.0) return doubleArrayOf(0.0, 0.0, 0.0, 0.0, 0.0)
        val effectiveOverlap = max(0.0, overlap - slop)
        if (effectiveOverlap <= 0.0 && !forceFull) return doubleArrayOf(0.0, 0.0, 0.0, 0.0, 0.0)
        val sepDist: Double = if (forceFull) {
            min(overlap, maxSep * 4.0)
        } else {
            val target = effectiveOverlap * overlapRatio
            max(minSep, min(maxSep, target))
        }
        val fracA = invMassA / sumInvMass
        val fracB = invMassB / sumInvMass
        return doubleArrayOf(
            sepDist,
            -nx * sepDist * fracA,
            -ny * sepDist * fracA,
            nx * sepDist * fracB,
            ny * sepDist * fracB,
        )
    }

    // -------------------------------------------------------------- impulse

    /**
     * Two-body impulse with restitution, Coulomb friction and a per-mass cap.
     *
     * `nx, ny` points from A towards B. Returns
     * `[jNormal, dvxA, dvyA, dvxB, dvyB]`.
     *
     * Branch order matters and is preserved exactly:
     *  1. both infinite → no impulse at all,
     *  2. separating (`vn >= 0`) → nothing,
     *  3. infinite body involved → static member gets 1.3 (or 0 when the mover is
     *     already thrown), a *dragged pet* (infinite, not static) gets 0,
     *  4. slow approach (< 80 px/s) → 0,
     *  5. clamp the impulse to `impulse_cap / max(invMass)`.
     */
    fun solveCollisionImpulse(
        stateA: MemberState,
        stateB: MemberState,
        nx: Double,
        ny: Double,
        restitution: Double,
        friction: Double,
        impulseCap: Double,
    ): DoubleArray {
        val invMassA = if (stateA.isInfiniteMass || stateA.mass <= 0.0) 0.0 else 1.0 / stateA.mass
        val invMassB = if (stateB.isInfiniteMass || stateB.mass <= 0.0) 0.0 else 1.0 / stateB.mass
        if (invMassA == 0.0 && invMassB == 0.0) return doubleArrayOf(0.0, 0.0, 0.0, 0.0, 0.0)

        val vrx = stateB.vx - stateA.vx
        val vry = stateB.vy - stateA.vy
        val vn = vrx * nx + vry * ny
        if (vn >= 0.0) return doubleArrayOf(0.0, 0.0, 0.0, 0.0, 0.0)

        var e = max(0.0, min(1.0, restitution))

        val staticInvolved =
            (stateA.isInfiniteMass && (stateA.flags and FLAG_STATIC) != 0) ||
                (stateB.isInfiniteMass && (stateB.flags and FLAG_STATIC) != 0)
        val dynamicThrown =
            (!stateA.isInfiniteMass && (stateA.flags and FLAG_THROWN) != 0) ||
                (!stateB.isInfiniteMass && (stateB.flags and FLAG_THROWN) != 0)

        if (stateA.isInfiniteMass || stateB.isInfiniteMass) {
            if (staticInvolved) {
                // Only a *non-thrown* pet gets the lively STATIC_RESTITUTION off the
                // island; one that is already airborne keeps the normal restitution,
                // so a tumble that clips the island bounces instead of sticking.
                if (!dynamicThrown) e = STATIC_RESTITUTION
            } else {
                // dragged pet / any other infinite non-static body: dead stop
                e = 0.0
            }
        }
        if (vn >= -IMPULSE_MIN_APPROACH_SPEED) e = 0.0

        val sumInvMass = invMassA + invMassB
        var jn = -(1.0 + e) * vn / sumInvMass
        val maxInv = max(invMassA, invMassB)
        val maxJ = if (maxInv > 0.0) impulseCap / maxInv else impulseCap
        jn = min(jn, maxJ)

        val tx = -ny
        val ty = nx
        val vt = vrx * tx + vry * ty
        var jt = 0.0
        if (abs(vt) > 1e-06 && friction > 0.0) {
            val jtIdeal = -vt / sumInvMass
            val muMax = friction * abs(jn)
            jt = max(-muMax, min(muMax, jtIdeal))
        }
        val jx = jn * nx + jt * tx
        val jy = jn * ny + jt * ty
        return doubleArrayOf(
            jn,
            -jx * invMassA,
            -jy * invMassA,
            jx * invMassB,
            jy * invMassB,
        )
    }

    // ----------------------------------------------------------------- swept

    /**
     * Time-of-impact for two moving circle chains.
     *
     * Returns `[hit, t, nx, ny, overlap, contactX, contactY]`.
     *
     * Deliberately *not* the closest point of approach: there the normal is
     * perpendicular to the motion, so `vn ≈ 0`, [IMPULSE_MIN_APPROACH_SPEED]
     * filters the hit out and a fast throw tunnels straight through. At the
     * instant of impact the normal lies along the centre line, so the approach
     * component is necessarily negative.
     */
    fun sweptCircleChainCollisionAtT(
        aPrev: List<Circle>, aCurr: List<Circle>,
        bPrev: List<Circle>, bCurr: List<Circle>,
    ): DoubleArray {
        var bestT = Double.POSITIVE_INFINITY
        var bestNx = 0.0
        var bestNy = 0.0
        var bestCx = 0.0
        var bestCy = 0.0
        var found = false
        val n = min(min(aPrev.size, aCurr.size), min(bPrev.size, bCurr.size))
        for (i in 0 until n) {
            val a0 = aPrev[i]
            val a1 = aCurr[i]
            val b0 = bPrev[i]
            val b1 = bCurr[i]
            if (a0.size < 3 || a1.size < 3 || b0.size < 3 || b1.size < 3) continue
            val r1 = max(0.0001, a1[2])
            val r2 = max(0.0001, b1[2])
            val startX = a0[0] - b0[0]
            val startY = a0[1] - b0[1]
            val deltaX = (a1[0] - a0[0]) - (b1[0] - b0[0])
            val deltaY = (a1[1] - a0[1]) - (b1[1] - b0[1])
            val radiusSum = r1 + r2
            val aCoef = deltaX * deltaX + deltaY * deltaY
            if (aCoef <= 1e-12) continue
            val bCoef = 2.0 * (startX * deltaX + startY * deltaY)
            val cCoef = startX * startX + startY * startY - radiusSum * radiusSum
            if (cCoef <= 0.0) continue // already overlapping; the static test handles it
            val disc = bCoef * bCoef - 4.0 * aCoef * cCoef
            if (disc < 0.0) continue
            val t = (-bCoef - sqrt(disc)) / (2.0 * aCoef)
            if (t < 0.0 || t > 1.0) continue
            val relX = startX + deltaX * t
            val relY = startY + deltaY * t
            val dist = hypot(relX, relY)
            val nx: Double
            val ny: Double
            if (dist > 1e-06) {
                nx = -relX / dist
                ny = -relY / dist
            } else {
                val deltaLen = sqrt(aCoef)
                nx = deltaX / deltaLen
                ny = deltaY / deltaLen
            }
            if (!found || t < bestT) {
                found = true
                bestT = t
                bestNx = nx
                bestNy = ny
                bestCx = a0[0] + (a1[0] - a0[0]) * t
                bestCy = a0[1] + (a1[1] - a0[1]) * t
            }
        }
        return if (!found) {
            doubleArrayOf(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
        } else {
            // overlap is reported as 1.0: a swept hit has no penetration to split
            doubleArrayOf(1.0, bestT, bestNx, bestNy, 1.0, bestCx, bestCy)
        }
    }

    /** The world's shape of the swept result (drops `t`). */
    fun sweptCircleChainCollision(
        aPrev: List<Circle>, aCurr: List<Circle>,
        bPrev: List<Circle>, bCurr: List<Circle>,
    ): SweptHit {
        val r = sweptCircleChainCollisionAtT(aPrev, aCurr, bPrev, bCurr)
        if (r[0] == 0.0) return SweptHit.NONE
        return SweptHit(true, r[2], r[3], r[4], r[5], r[6])
    }

    // ------------------------------------------------------------- multi-body

    private class PairData(
        val pair: String,
        val m1: MemberState,
        val m2: MemberState,
        val nx: Double,
        val ny: Double,
        val overlap: Double,
        val cx: Double,
        val cy: Double,
        var jn: Double,
        var dvxA: Double,
        var dvyA: Double,
        var dvxB: Double,
        var dvyB: Double,
        val consecutive: Int,
        val swept: Boolean,
    )

    private fun inverseMass(m: MemberState): Double =
        if (m.isInfiniteMass || m.mass <= 0.0) 0.0 else 1.0 / m.mass

    /** Shallow copy of [member] translated to `(x, y)`, with its chain moved too. */
    private fun movedMember(member: MemberState, x: Double, y: Double): MemberState {
        var circles = member.circles
        if (circles != null) {
            val ox = x - member.x
            val oy = y - member.y
            circles = circles.map { doubleArrayOf(it[0] + ox, it[1] + oy, it[2]) }
        }
        return MemberState(
            runtimeId = member.runtimeId,
            x = x, y = y,
            radiusX = member.radiusX, radiusY = member.radiusY,
            vx = member.vx, vy = member.vy,
            mass = member.mass, isInfiniteMass = member.isInfiniteMass,
            flags = member.flags, instanceId = member.instanceId,
            character = member.character, scale = member.scale,
            w = member.w, h = member.h, circles = circles,
        )
    }

    /**
     * Multi-body solve for one snapshot.
     *
     * 1. every unordered pair, sorted by `runtimeId` (a stable order makes the
     *    per-pair history keys and the sweep keys agree),
     * 2. detect + impulse on the *current* snapshot,
     * 3. separation: deepest overlap first, at most
     *    [maxSeparationIterations] passes,
     * 4. merge impulses and displacements per member.
     *
     * `combined` holds `[totalDvx, totalDvy, totalDx, totalDy]` per member,
     * where the displacement is summed across ALL separation passes — the
     * per-pair `sepDx*` breakdown sums to exactly that.
     */
    fun solveMultiBodyCollision(
        members: List<MemberState>,
        tick: Int,
        overlapHistory: Map<String, Int>,
        restitution: Double,
        friction: Double,
        impulseCap: Double,
        maxSeparationIterations: Int = 4,
        sweptCollisions: Map<String, SweptHit> = emptyMap(),
        ignoredPairs: Set<String>? = null,
    ): SolveResult {
        val sorted = members.sortedBy { it.runtimeId }
        val n = sorted.size
        val newOverlapHistory = HashMap<String, Int>()
        val history = overlapHistory
        val pairsData = ArrayList<PairData>()

        for (i in 0 until n) {
            val m1 = sorted[i]
            for (j in i + 1 until n) {
                val m2 = sorted[j]
                // both must be visible AND collision-enabled; either paused skips
                if ((m1.flags and FLAG_VISIBLE) == 0 || (m2.flags and FLAG_VISIBLE) == 0) continue
                if ((m1.flags and FLAG_COLLISION_ENABLED) == 0 ||
                    (m2.flags and FLAG_COLLISION_ENABLED) == 0
                ) {
                    continue
                }
                if ((m1.flags and FLAG_PAUSED) != 0 || (m2.flags and FLAG_PAUSED) != 0) continue

                var hit = checkCollisionMembers(m1, m2)
                var wasSwept = false
                val pairKey = "${m1.runtimeId}|${m2.runtimeId}"
                if (ignoredPairs != null && pairKey in ignoredPairs) continue
                if (!hit.collided && sweptCollisions.isNotEmpty()) {
                    val s = sweptCollisions[pairKey]
                    if (s != null) {
                        hit = Hit(s.collided, s.nx, s.ny, s.overlap, s.contactX, s.contactY)
                        wasSwept = s.collided
                    }
                }
                if (!hit.collided || hit.overlap < 0.0) continue

                val consecutive = (history[pairKey] ?: 0) + 1
                newOverlapHistory[pairKey] = consecutive

                val impulse = solveCollisionImpulse(
                    m1, m2, hit.nx, hit.ny, restitution, friction, impulseCap,
                )
                var jn = impulse[0]
                var dvxA = impulse[1]
                var dvyA = impulse[2]
                var dvxB = impulse[3]
                var dvyB = impulse[4]

                if (consecutive >= 3) {
                    // stuck together for 3+ ticks: replace the elastic impulse with
                    // a pure push-apart so a resting stack cannot keep re-bouncing
                    val invA = inverseMass(m1)
                    val invB = inverseMass(m2)
                    val invSum = invA + invB
                    val vn = (m2.vx - m1.vx) * hit.nx + (m2.vy - m1.vy) * hit.ny
                    if (invSum > 0.0 && vn < -IMPULSE_MIN_APPROACH_SPEED) {
                        jn = vn / invSum
                        dvxA = jn * hit.nx * invA
                        dvyA = jn * hit.ny * invA
                        dvxB = jn * hit.nx * invB
                        dvyB = jn * hit.ny * invB
                    }
                }

                pairsData.add(
                    PairData(
                        pairKey, m1, m2, hit.nx, hit.ny, hit.overlap, hit.contactX, hit.contactY,
                        jn, dvxA, dvyA, dvxB, dvyB, consecutive, wasSwept,
                    ),
                )
            }
        }

        val posMap = HashMap<String, DoubleArray>(n)
        val memberMap = HashMap<String, MemberState>(n)
        val totalPosDeltas = HashMap<String, DoubleArray>(n)
        for (m in sorted) {
            posMap[m.runtimeId] = doubleArrayOf(0.0, 0.0)
            memberMap[m.runtimeId] = m
            totalPosDeltas[m.runtimeId] = doubleArrayOf(0.0, 0.0)
        }
        val pairSepResults = HashMap<String, DoubleArray>()
        val pairPosTotals = HashMap<String, DoubleArray>()
        val forceFullPairs = HashSet<String>()

        // ---- pass 1: one separation per non-swept pair
        for (p in pairsData) {
            if (p.swept) continue
            val invA = inverseMass(p.m1)
            val invB = inverseMass(p.m2)
            val separation = calculatePositionSeparation(p.overlap, p.nx, p.ny, invA, invB)
            val dxa = separation[1]
            val dya = separation[2]
            val dxb = separation[3]
            val dyb = separation[4]
            posMap.getValue(p.m1.runtimeId)[0] += dxa
            posMap.getValue(p.m1.runtimeId)[1] += dya
            posMap.getValue(p.m2.runtimeId)[0] += dxb
            posMap.getValue(p.m2.runtimeId)[1] += dyb
            totalPosDeltas.getValue(p.m1.runtimeId)[0] += dxa
            totalPosDeltas.getValue(p.m1.runtimeId)[1] += dya
            totalPosDeltas.getValue(p.m2.runtimeId)[0] += dxb
            totalPosDeltas.getValue(p.m2.runtimeId)[1] += dyb
            pairSepResults[p.pair] = separation
            pairPosTotals[p.pair] = doubleArrayOf(dxa, dya, dxb, dyb)
        }

        // ---- pass 2: iterative separation, deepest overlap first
        for (iter in 0 until maxSeparationIterations) {
            // (overlap, pair, idA, idB, nx, ny, consecutive)
            val currentOverlaps = ArrayList<Array<Any>>()
            for (p in pairsData) {
                if (p.swept) continue
                val idA = p.m1.runtimeId
                val idB = p.m2.runtimeId
                val pa = posMap.getValue(idA)
                val pb = posMap.getValue(idB)
                val aAtPos = movedMember(p.m1, pa[0], pa[1])
                val bAtPos = movedMember(p.m2, pb[0], pb[1])
                val c = checkCollisionMembers(aAtPos, bAtPos)
                if (c.collided && c.overlap > 0.5) {
                    currentOverlaps.add(
                        arrayOf(c.overlap, p.pair, idA, idB, c.nx, c.ny, p.consecutive),
                    )
                }
            }
            if (currentOverlaps.isEmpty()) break
            currentOverlaps.sortByDescending { it[0] as Double }

            for (entry in currentOverlaps) {
                val curOv = entry[0] as Double
                val pairKey = entry[1] as String
                val idA = entry[2] as String
                val idB = entry[3] as String
                val curNx = entry[4] as Double
                val curNy = entry[5] as Double
                val consecutive = entry[6] as Int
                val mA = memberMap.getValue(idA)
                val mB = memberMap.getValue(idB)
                val invA = inverseMass(mA)
                val invB = inverseMass(mB)
                val forceFull = consecutive >= 3
                val separation = calculatePositionSeparation(
                    curOv, curNx, curNy, invA, invB, forceFull = forceFull,
                )
                val sepDist = separation[0]
                val dxa = separation[1]
                val dya = separation[2]
                val dxb = separation[3]
                val dyb = separation[4]
                if (forceFull) forceFullPairs.add(pairKey)
                posMap.getValue(idA)[0] += dxa
                posMap.getValue(idA)[1] += dya
                posMap.getValue(idB)[0] += dxb
                posMap.getValue(idB)[1] += dyb
                totalPosDeltas.getValue(idA)[0] += dxa
                totalPosDeltas.getValue(idA)[1] += dya
                totalPosDeltas.getValue(idB)[0] += dxb
                totalPosDeltas.getValue(idB)[1] += dyb
                pairSepResults[pairKey] =
                    doubleArrayOf(sepDist, dxa, dya, dxb, dyb)
                val sepTotal = pairPosTotals.getOrPut(pairKey) { doubleArrayOf(0.0, 0.0, 0.0, 0.0) }
                sepTotal[0] += dxa
                sepTotal[1] += dya
                sepTotal[2] += dxb
                sepTotal[3] += dyb
            }
        }

        // ---- assemble results
        val impulseList = ArrayList<ImpulseResult>(pairsData.size)
        val accDv = HashMap<String, DoubleArray>(n)
        for (m in sorted) accDv[m.runtimeId] = doubleArrayOf(0.0, 0.0)

        for (p in pairsData) {
            val sep = pairSepResults[p.pair] ?: doubleArrayOf(0.0, 0.0, 0.0, 0.0, 0.0)
            val totals = pairPosTotals[p.pair] ?: doubleArrayOf(0.0, 0.0, 0.0, 0.0)
            impulseList.add(
                ImpulseResult(
                    tick = tick,
                    pair = p.pair,
                    a = p.m1.runtimeId,
                    b = p.m2.runtimeId,
                    nx = p.nx,
                    ny = p.ny,
                    j = p.jn,
                    sep = sep[0],
                    contactX = p.cx,
                    contactY = p.cy,
                    ax = p.m1.x, ay = p.m1.y,
                    bx = p.m2.x, by = p.m2.y,
                    dvxA = p.dvxA, dvyA = p.dvyA,
                    dvxB = p.dvxB, dvyB = p.dvyB,
                    dxA = sep[1], dyA = sep[2], dxB = sep[3], dyB = sep[4],
                    sepDxA = totals[0], sepDyA = totals[1],
                    sepDxB = totals[2], sepDyB = totals[3],
                ),
            )
            accDv.getValue(p.m1.runtimeId)[0] += p.dvxA
            accDv.getValue(p.m1.runtimeId)[1] += p.dvyA
            accDv.getValue(p.m2.runtimeId)[0] += p.dvxB
            accDv.getValue(p.m2.runtimeId)[1] += p.dvyB
        }

        val combined = HashMap<String, DoubleArray>(n)
        for (m in sorted) {
            val id = m.runtimeId
            val dv = accDv.getValue(id)
            val total = totalPosDeltas.getValue(id)
            combined[id] = doubleArrayOf(dv[0], dv[1], total[0], total[1])
        }
        // a forced full separation ends the consecutive-overlap streak
        for (pair in forceFullPairs) newOverlapHistory[pair] = 0

        return SolveResult(impulseList, combined, newOverlapHistory)
    }
}
