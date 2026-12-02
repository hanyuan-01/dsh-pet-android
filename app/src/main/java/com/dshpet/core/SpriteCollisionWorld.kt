package com.dshpet.core

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/**
 * One body as [SpriteCollisionWorld] needs to see it.
 *
 * The world deliberately does not know about [Sprite], [PetController] or
 * Android: the desktop version talked to a duck-typed sprite (`pos`, `velocity`,
 * `rect()`, `body_rect()`, `set_pos`, `set_velocity`), and keeping the same
 * seam here means the whole tick can run in a JVM harness against fake bodies.
 *
 * Coordinates are *stage* coordinates — the same space [Sprite.posX]/[Sprite.posY]
 * live in — and the body box is the screen-space rectangle the collision shape is
 * built from (desktop `body_rect()`), not the clip window.
 */
interface CollisionBody {

    /** Stable id for this body; `null` falls back to the identity hash. */
    val collisionId: String?

    /** Hidden bodies leave the snapshot entirely (desktop `sprite.visible`). */
    val visible: Boolean

    /** Per-body collision switch (the desktop settings checkbox). */
    val collisionEnabled: Boolean

    /** True while the user is holding this body. */
    val dragging: Boolean

    /** True while an edge probe pose is active — see `ignoredPairs`. */
    val probeActive: Boolean

    /** One of `Interaction.NORMAL` / `DRAG` / `THROWN`. */
    var interactionState: String

    val scale: Double

    /** Screen-space body box, already scaled. */
    val bodyLeft: Double
    val bodyTop: Double
    val bodyWidth: Double
    val bodyHeight: Double

    /** Velocity in px/s; a dragged body reports whatever it had (usually 0). */
    val velocityX: Double
    val velocityY: Double

    /**
     * Replace both velocity components at once.
     *
     * Deliberately NOT two assignable properties. On the desktop velocity was a
     * plain vector, so writing `v.x` then `v.y` was harmless. Here a velocity write
     * can *promote* a walking pet into a flight, and a split write would do that
     * promotion with half the new velocity: writing `vx` alone can fall under the
     * flight threshold and be dropped, and the following `vy` write then starts a
     * flight that has lost `vx` entirely.
     */
    fun setVelocity(vx: Double, vy: Double)

    /** Move by a delta in stage coordinates. */
    fun translateBy(dx: Double, dy: Double)

    /** Pull the body back inside the screen after a settle (desktop `_snap_into_screen_if_needed`). */
    fun snapIntoView()

    /** Clear a throw's animation speed multiplier (desktop `reset_playback_speed`). */
    fun resetPlaybackSpeed()
}

/** A real collision: a pair that produced an impulse above the pair's floor. */
class CollisionEvent(
    val tick: Int,
    val pair: String,
    val a: String,
    val b: String,
    val j: Double,
    val nx: Double,
    val ny: Double,
    val contactX: Double,
    val contactY: Double,
)

/**
 * The per-screen collision world: sprite snapshots in, impulses and small
 * position corrections out.
 *
 * Ported 1:1 from the desktop `pet/sprite_collision.py`. The responsibilities it
 * owns beyond the math in [CollisionMath]:
 *
 *  - a **static motion signature**: when nothing moved and no bookkeeping is
 *    pending, the whole tick is skipped (a screen full of idle pets costs
 *    nothing),
 *  - **drag velocity estimation**, because a dragged sprite reports zero
 *    velocity but must still shove its neighbours,
 *  - **probe and per-sprite exemptions** (`ignoredPairs`),
 *  - **write-back** with the hit thresholds that turn a contact into a "thrown"
 *    state change, a squash and a sound,
 *  - **island support settling**: a pet resting on a static member is held up by
 *    contact impulses, so throw physics never reports "at rest" — without this
 *    exit it stays thrown forever and the animation freezes on its last frame.
 */
class SpriteCollisionWorld(
    var restitution: Double = CollisionMath.DEFAULT_RESTITUTION,
    var friction: Double = CollisionMath.DEFAULT_FRICTION,
    var impulseCap: Double = CollisionMath.DEFAULT_IMPULSE_CAP,
    var massScale: Double = CollisionMath.DEFAULT_MASS_SCALE,
    var hitMinDv: Double = HIT_MIN_DV,
    var staticHitMinDv: Double = STATIC_HIT_MIN_DV,
    var contactDvFloor: Double = CONTACT_DV_FLOOR,
    var speedCap: Double = Physics.MAX_THROW_SPEED,
    var separationDebounceSecs: Double = SEPARATION_DEBOUNCE_SECS,
    var maxSeparationIterations: Int = 4,    var supportProximity: Double = SUPPORT_PROXIMITY,
    var supportSettleSpeed: Double = SUPPORT_SETTLE_SPEED,
    var supportSettleTicks: Int = SUPPORT_SETTLE_TICKS,
    private val clock: () -> Double = { System.nanoTime() / 1e9 },
) {

    companion object {
        /** Island body height cap; a taller card would otherwise become a wall. */
        const val ISLAND_CAPSULE_HEIGHT = 44.0

        /**
         * Impulse (in px/s of velocity change) that counts as a real hit between
         * two pets. Below it the contact is just "leaning", not "hit".
         */
        const val HIT_MIN_DV = 300.0

        /**
         * Same idea against the island. Much lower because the island is the
         * only thing a thrown pet lands on, and the landing must still read as
         * a hit at modest speeds.
         */
        const val STATIC_HIT_MIN_DV = 60.0

        /** While already thrown, any contact this strong counts as another hit. */
        const val CONTACT_DV_FLOOR = 50.0

        /**
         * Window in which a pure position separation on the same pair is not
         * applied again — stops two pets standing still from buzzing as they
         * trade one-pixel corrections every frame.
         */
        const val SEPARATION_DEBOUNCE_SECS = 0.24

        /** A static member's velocity goes stale after this long. */
        const val STATIC_VELOCITY_TTL_SECS = 0.15

        /** Cap on the estimated drag velocity (a flick can read absurdly high). */
        const val DRAG_VELOCITY_CAP = 3000.0

        /** Distance within which a body counts as resting on a static member. */
        const val SUPPORT_PROXIMITY = 2.5

        /** A body slower than this on a static member is settling. */
        const val SUPPORT_SETTLE_SPEED = 90.0

        /** Consecutive settle ticks before "thrown" is released. */
        const val SUPPORT_SETTLE_TICKS = 6
    }

    private var tickCount = 0
    private var overlapHistory: MutableMap<String, Int> = HashMap()
    private var prevCircles: MutableMap<String, List<DoubleArray>> = HashMap()
    private val positionOnlyAt = HashMap<String, Double>()
    private val supportStreak = HashMap<String, Int>()
    private val staticMembers = LinkedHashMap<String, DoubleArray>()
    private val staticMemberVelocity = HashMap<String, DoubleArray>()
    private val staticMemberCircles = HashMap<String, List<DoubleArray>>()
    private val dragVelocities = HashMap<String, DoubleArray>()
    private val prevSpritePos = HashMap<String, DoubleArray>()
    private val listeners = ArrayList<(CollisionEvent) -> Unit>()
    private var lastMotionSig: List<Any?>? = null
    private var staticDirty = false

    /** Last tick's results, for callers that want to inspect them after the fact. */
    var lastResults: List<CollisionMath.ImpulseResult> = emptyList()
        private set

    val tickIndex: Int get() = tickCount

    fun addListener(listener: (CollisionEvent) -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: (CollisionEvent) -> Unit) {
        listeners.remove(listener)
    }

    /**
     * Register a static body (the island).
     *
     * [circles] should be a [CollisionMath.capsuleCircles] chain for a wide flat
     * card; without it the default three inscribed circles leave a gap a pet can
     * be pushed through. [vx]/[vy] is the static member's own speed and matters
     * because the solver only ever sees *relative* velocity — a dragged island
     * with zero velocity would only push pets by position separation.
     */
    fun addStaticMember(
        memberId: String,
        left: Double,
        top: Double,
        width: Double,
        height: Double,
        circles: List<DoubleArray>? = null,
        vx: Double = 0.0,
        vy: Double = 0.0,
    ) {
        staticMembers[memberId] = doubleArrayOf(left, top, width, height)
        staticMemberVelocity[memberId] = doubleArrayOf(vx, vy, clock())
        if (circles != null) {
            staticMemberCircles[memberId] = circles.map { doubleArrayOf(it[0], it[1], it[2]) }
        } else {
            staticMemberCircles.remove(memberId)
        }
        staticDirty = true
    }

    fun removeStaticMember(memberId: String) {
        staticMembers.remove(memberId)
        staticMemberVelocity.remove(memberId)
        staticMemberCircles.remove(memberId)
        staticDirty = true
    }

    val hasStaticMembers: Boolean get() = staticMembers.isNotEmpty()

    /** True when [memberId] is a registered static member (the sound floor needs this). */
    fun isStaticMember(memberId: String): Boolean = staticMembers.containsKey(memberId)

    /**
     * Run one tick.
     *
     * Returns the colliding pairs of this tick. Bodies that are hidden are left
     * out of the snapshot entirely; bodies with collision disabled stay in it but
     * every pair they take part in is ignored (they still occlude nothing, they
     * just never react).
     */
    fun tick(bodies: List<CollisionBody>, dt: Double): List<CollisionMath.ImpulseResult> {
        val sig = motionSignature(bodies)
        if (sig == lastMotionSig && !staticDirty && overlapHistory.isEmpty() &&
            positionOnlyAt.isEmpty() && supportStreak.isEmpty()
        ) {
            // 静止豁免：全静止且无待办状态 → 整 tick 跳过
            //
            // The moved set has to be cleared here: the caller reads it every
            // frame, so a stale set would make the pets from some earlier shove
            // redraw forever.
            lastMovedIds = emptySet()
            return emptyList()
        }
        tickCount += 1
        sampleDragVelocities(bodies)

        val members = ArrayList<CollisionMath.MemberState>(bodies.size + staticMembers.size)
        val bodyById = HashMap<String, CollisionBody>(bodies.size)
        val disabledIds = HashSet<String>()
        for (body in bodies) {
            if (!body.visible) continue
            val member = memberFromBody(body)
            members.add(member)
            bodyById[member.runtimeId] = body
            if (!body.collisionEnabled) disabledIds.add(member.runtimeId)
        }
        for ((memberId, rect) in staticMembers) {
            members.add(staticMemberState(memberId, rect))
        }
        prunePositionOnlyMembers(members.map { it.runtimeId }.toSet())

        var results: List<CollisionMath.ImpulseResult> = emptyList()
        var moved: Set<String> = emptySet()
        if (members.size >= 2) {
            val swept = sweptCollisions(members)
            val solved = CollisionMath.solveMultiBodyCollision(
                members = members,
                tick = tickCount,
                overlapHistory = overlapHistory,
                restitution = restitution,
                friction = friction,
                impulseCap = impulseCap,
                maxSeparationIterations = maxSeparationIterations,
                sweptCollisions = swept,
                ignoredPairs = ignoredPairs(disabledIds, bodyById),
            )
            results = solved.impulses
            overlapHistory = solved.overlapHistory.toMutableMap()
            moved = applyResults(results, bodyById, solved.combined)
        }
        settleSupported(members, bodyById)
        prevCircles = members.associate { it.runtimeId to (it.circles ?: emptyList()) }.toMutableMap()
        prunePositionOnlyTicks()
        lastMotionSig = sig
        staticDirty = false
        lastResults = results
        lastMovedIds = moved
        return results
    }

    /**
     * Members the last [tick] physically moved.
     *
     * The caller needs this to redraw: a settled pet reports "nothing changed"
     * from its own frame step, so without it a shove would move the sprite and
     * never repaint until the pet happened to animate again.
     */
    var lastMovedIds: Set<String> = emptySet()
        private set

    // ------------------------------------------------------------ identity

    fun memberId(body: CollisionBody): String =
        body.collisionId?.takeIf { it.isNotEmpty() } ?: "sprite-${System.identityHashCode(body)}"

    private fun isDragging(body: CollisionBody): Boolean =
        body.dragging || body.interactionState == Interaction.DRAG

    /**
     * Everything that, when unchanged, guarantees the solver has nothing to do.
     *
     * `collisionEnabled` and `visible` are in the signature even though they do
     * not affect position: toggling them changes nothing else, so without them
     * "all static + toggle a checkbox" would be skipped as "no change".
     */
    private fun motionSignature(bodies: List<CollisionBody>): List<Any?> =
        bodies.map { b ->
            listOf(
                memberId(b), b.bodyLeft, b.bodyTop, b.velocityX, b.velocityY,
                b.interactionState, isDragging(b), b.scale, b.collisionEnabled, b.visible,
            )
        }

    // ------------------------------------------------------ drag velocity

    /**
     * Estimate the velocity of dragged bodies from successive positions.
     *
     * A dragged sprite reports `velocity == 0` (the press zeroes it and the move
     * handler only calls `set_pos`), so without this a dragged pet would shove
     * its neighbours by position separation only and never transfer any impulse.
     *
     * A released throw does NOT come through here — `estimate_release_velocity`
     * writes that into the sprite's own velocity before the state flips.
     */
    private fun sampleDragVelocities(bodies: List<CollisionBody>) {
        val now = clock()
        val newPrev = HashMap<String, DoubleArray>(bodies.size)
        for (body in bodies) {
            val id = memberId(body)
            val x = body.bodyLeft
            val y = body.bodyTop
            val dragging = isDragging(body)
            val prev = prevSpritePos[id]
            if (dragging && prev != null) {
                val dtw = now - prev[2]
                if (dtw > 0.001) {
                    var vx = (x - prev[0]) / dtw
                    var vy = (y - prev[1]) / dtw
                    val speed = hypot(vx, vy)
                    if (speed > DRAG_VELOCITY_CAP) {
                        vx *= DRAG_VELOCITY_CAP / speed
                        vy *= DRAG_VELOCITY_CAP / speed
                    }
                    dragVelocities[id] = doubleArrayOf(vx, vy)
                }
            } else if (!dragging) {
                dragVelocities.remove(id)
            }
            newPrev[id] = doubleArrayOf(x, y, now)
        }
        prevSpritePos.clear()
        prevSpritePos.putAll(newPrev)
    }

    // ------------------------------------------------------- ignored pairs

    /**
     * Pairs the solver must not touch this tick.
     *
     * Two sources: pets with collision disabled (every pair they are in), and an
     * active edge-probe pose against the island. The probe exemption exists
     * because the probe pose deliberately hangs the body off-screen; if an island
     * wall sits on top of it the solver's separation and impulse would shove it
     * out of the pose, breaking the pose, the relaxed clamp and the bubble anchor
     * all at once. It covers *only* probe×static — a probing pet is still a legal
     * collision target for other pets.
     */
    private fun ignoredPairs(
        disabledIds: Set<String>,
        bodyById: Map<String, CollisionBody>,
    ): Set<String>? {
        val ignored = ignoredPetPairs(disabledIds, bodyById)
        if (staticMembers.isEmpty()) return ignored
        val probeIds = bodyById.entries
            .filter { it.value.probeActive }
            .map { it.key }
        if (probeIds.isEmpty()) return ignored
        val extra = HashSet<String>()
        for (probeId in probeIds) {
            for (staticId in staticMembers.keys) {
                extra.add(pairKey(probeId, staticId))
            }
        }
        if (ignored == null) return extra
        ignored.addAll(extra)
        return ignored
    }

    /**
     * Every pair that contains a collision-disabled pet.
     *
     * `null` when nothing is disabled — the solver then skips building and
     * testing a table at all. Static members never enter this table.
     */
    private fun ignoredPetPairs(
        disabledIds: Set<String>,
        bodyById: Map<String, CollisionBody>,
    ): MutableSet<String>? {
        if (disabledIds.isEmpty()) return null
        val out = HashSet<String>()
        for (disabledId in disabledIds) {
            for (otherId in bodyById.keys) {
                if (otherId == disabledId) continue
                out.add(pairKey(disabledId, otherId))
            }
        }
        return out
    }

    private fun pairKey(a: String, b: String): String = if (a < b) "$a|$b" else "$b|$a"

    // ---------------------------------------------------------- snapshots

    private fun memberFromBody(body: CollisionBody): CollisionMath.MemberState {
        val left = body.bodyLeft
        val top = body.bodyTop
        val w = body.bodyWidth
        val h = body.bodyHeight
        val circles = CollisionMath.circlesFromRect(left, top, w, h)
        val dragging = isDragging(body)
        var flags = CollisionMath.FLAG_VISIBLE or CollisionMath.FLAG_COLLISION_ENABLED
        if (dragging) flags = flags or CollisionMath.FLAG_DRAGGING
        if (body.interactionState == Interaction.THROWN) flags = flags or CollisionMath.FLAG_THROWN
        val scale = if (body.scale > 0.0) body.scale else CollisionMath.DEFAULT_BASE_SCALE
        var vx = body.velocityX
        var vy = body.velocityY
        if (dragging) {
            val estimated = dragVelocities[memberId(body)]
            vx = estimated?.get(0) ?: 0.0
            vy = estimated?.get(1) ?: 0.0
        }
        return CollisionMath.MemberState(
            runtimeId = memberId(body),
            x = left + w / 2.0,
            y = top + h / 2.0,
            radiusX = w / 2.0,
            radiusY = h / 2.0,
            vx = vx,
            vy = vy,
            mass = CollisionMath.calculateMass(
                w / 2.0, h / 2.0, scale = scale, collisionMassScale = massScale,
            ),
            isInfiniteMass = dragging,
            flags = flags,
            scale = scale,
            w = w,
            h = h,
            circles = circles,
        )
    }

    private fun staticMemberState(memberId: String, rect: DoubleArray): CollisionMath.MemberState {
        val left = rect[0]
        val top = rect[1]
        val w = rect[2]
        val h = rect[3]
        val stored = staticMemberVelocity[memberId]
        var vx = 0.0
        var vy = 0.0
        if (stored != null && clock() - stored[2] <= STATIC_VELOCITY_TTL_SECS) {
            vx = stored[0]
            vy = stored[1]
        }
        return CollisionMath.MemberState(
            runtimeId = memberId,
            x = left + w / 2.0,
            y = top + h / 2.0,
            radiusX = w / 2.0,
            radiusY = h / 2.0,
            vx = vx,
            vy = vy,
            mass = CollisionMath.calculateMass(w / 2.0, h / 2.0, collisionMassScale = massScale),
            isInfiniteMass = true,
            flags = CollisionMath.FLAG_VISIBLE or
                CollisionMath.FLAG_COLLISION_ENABLED or
                CollisionMath.FLAG_STATIC,
            w = w,
            h = h,
            circles = staticMemberCircles[memberId]
                ?: CollisionMath.circlesFromRect(left, top, w, h),
        )
    }

    /**
     * Time-of-impact sweep for every pair, against last tick's circles.
     *
     * Rebuilt in full each tick (the body count is small) so a fast throw cannot
     * tunnel through a pet or the island between two frames.
     */
    private fun sweptCollisions(
        members: List<CollisionMath.MemberState>,
    ): Map<String, CollisionMath.SweptHit> {
        if (prevCircles.isEmpty()) return emptyMap()
        val ordered = members.sortedBy { it.runtimeId }
        val out = HashMap<String, CollisionMath.SweptHit>()
        for (i in ordered.indices) {
            val a = ordered[i]
            val currA = a.circles ?: continue
            val prevA = prevCircles[a.runtimeId] ?: continue
            if (prevA.isEmpty()) continue
            for (j in i + 1 until ordered.size) {
                val b = ordered[j]
                val currB = b.circles ?: continue
                val prevB = prevCircles[b.runtimeId] ?: continue
                if (prevB.isEmpty()) continue
                val hit = CollisionMath.sweptCircleChainCollision(prevA, currA, prevB, currB)
                if (hit.collided) {
                    out["${a.runtimeId}|${b.runtimeId}"] = hit
                }
            }
        }
        return out
    }

    // ----------------------------------------------------------- write-back

    /**
     * Turn solver output into sprite state.
     *
     * Order matters: debounce bookkeeping, then impulse accumulation with the hit
     * thresholds (a real hit flips the body to THROWN), then one `translate` per
     * body using the accumulated displacement, then velocity with the soft clamp,
     * then events. A dragged body is skipped for impulses entirely — it is
     * infinite mass, so it neither receives nor stores any.
     */
    private fun applyResults(
        results: List<CollisionMath.ImpulseResult>,
        bodyById: Map<String, CollisionBody>,
        combined: Map<String, DoubleArray>,
    ): Set<String> {
        // identity hash -> accumulated [dvx, dvy], plus the body it belongs to
        val dvAcc = HashMap<Int, DoubleArray>()
        val dvBodies = HashMap<Int, CollisionBody>()
        val fired = ArrayList<CollisionMath.ImpulseResult>()
        val suppressedByMember = HashMap<String, DoubleArray>()

        /** Members this tick actually moved — the caller must redraw those. */
        val movedIds = HashSet<String>()

        for (res in results) {
            val bodyA = bodyById[res.a] ?: continue
            val bodyB = bodyById[res.b] ?: continue

            // 1) pure position separation: debounce repeats on the same pair
            if (res.j == 0.0 && res.sep > 0.0) {
                val now = clock()
                val last = positionOnlyAt[res.pair]
                if (last != null && now - last < separationDebounceSecs) {
                    // the correction this pair would apply is dropped; remember it
                    // so a dragged body can be compensated in step 3
                    for ((memberId, dx, dy) in listOf(
                        Triple(res.a, res.sepDxA, res.sepDyA),
                        Triple(res.b, res.sepDxB, res.sepDyB),
                    )) {
                        val cut = suppressedByMember.getOrPut(memberId) { doubleArrayOf(0.0, 0.0) }
                        cut[0] += dx
                        cut[1] += dy
                    }
                } else {
                    positionOnlyAt[res.pair] = now
                }
            }

            // 2) impulses and displacements, merged per body
            var realHit = false
            for (side in 0 until 2) {
                val body: CollisionBody
                val otherId: String
                val dvx: Double
                val dvy: Double
                if (side == 0) {
                    body = bodyA; otherId = res.b; dvx = res.dvxA; dvy = res.dvyA
                } else {
                    body = bodyB; otherId = res.a; dvx = res.dvxB; dvy = res.dvyB
                }
                if (isDragging(body)) continue // 拖拽中无限质量：不收冲量
                val hitDv = hypot(dvx, dvy)
                val floor = if (staticMembers.containsKey(otherId)) staticHitMinDv else hitMinDv
                val isRealHit = hitDv >= floor
                val alreadyThrown = body.interactionState == Interaction.THROWN
                if (isRealHit || (alreadyThrown && hitDv >= contactDvFloor)) {
                    val key = System.identityHashCode(body)
                    val acc = dvAcc.getOrPut(key) { doubleArrayOf(0.0, 0.0) }
                    acc[0] += dvx
                    acc[1] += dvy
                    dvBodies[key] = body
                    if (isRealHit) {
                        realHit = true
                        if (!alreadyThrown) body.interactionState = Interaction.THROWN // 被撞飞
                    }
                }
            }
            if (realHit) fired.add(res)
        }

        // 3) displacement: one translate per body, using the accumulated delta
        for ((memberId, value) in combined) {
            val body = bodyById[memberId] ?: continue
            var totalDx = value[2]
            var totalDy = value[3]
            if (isDragging(body)) {
                // a dragged body must not be pushed by the separation it caused
                val cut = suppressedByMember[memberId]
                if (cut != null) {
                    totalDx -= cut[0]
                    totalDy -= cut[1]
                }
            }
            if (translate(body, totalDx, totalDy)) movedIds.add(memberId)
        }

        // 4) velocity write-back with the soft speed clamp
        for ((key, acc) in dvAcc) {
            val body = dvBodies[key] ?: continue
            var vx = body.velocityX + acc[0]
            var vy = body.velocityY + acc[1]
            val speed = hypot(vx, vy)
            if (speedCap > 0.0 && speed > speedCap) {
                val clamped = Physics.softClampSpeed(speed, speedCap)
                vx *= clamped / speed
                vy *= clamped / speed
            }
            body.setVelocity(vx, vy)
        }

        // 5) events, only for real hits
        if (listeners.isNotEmpty()) {
            for (res in fired) {
                val event = CollisionEvent(
                    tick = res.tick,
                    pair = res.pair,
                    a = res.a,
                    b = res.b,
                    j = res.j,
                    nx = res.nx,
                    ny = res.ny,
                    contactX = res.contactX,
                    contactY = res.contactY,
                )
                for (listener in listeners.toList()) listener(event)
            }
        }
        return movedIds
    }

    private fun translate(body: CollisionBody, dx: Double, dy: Double): Boolean {
        if (abs(dx) < 1e-09 && abs(dy) < 1e-09) return false
        body.translateBy(dx, dy)
        return true
    }

    // -------------------------------------------------------- island settle

    /**
     * Release a thrown body that has come to rest on a static member.
     *
     * Throw physics only knows the screen floor. A pet landing on the island is
     * held up by contact impulses and its speed is wiped by them, so
     * `Physics.isAtRest` never fires: it would stay THROWN forever, the behaviour
     * machine would never rebind and the clip would freeze on its last frame
     * ("碰撞后画面卡住不动"). This is that exit.
     */
    private fun settleSupported(
        members: List<CollisionMath.MemberState>,
        bodyById: Map<String, CollisionBody>,
    ) {
        if (staticMembers.isEmpty()) {
            supportStreak.clear()
            return
        }
        val staticCircles = members
            .filter { staticMembers.containsKey(it.runtimeId) }
            .mapNotNull { it.circles }
        if (staticCircles.isEmpty()) {
            supportStreak.clear()
            return
        }
        val held = HashSet<String>()
        for (member in members) {
            val body = bodyById[member.runtimeId] ?: continue
            if (body.interactionState != Interaction.THROWN) {
                supportStreak.remove(member.runtimeId)
                continue
            }
            if (hypot(body.velocityX, body.velocityY) > supportSettleSpeed) continue
            val circles = member.circles ?: continue
            if (!touchesStatic(circles, staticCircles)) continue
            held.add(member.runtimeId)
            val streak = (supportStreak[member.runtimeId] ?: 0) + 1
            if (streak >= supportSettleTicks) {
                supportStreak.remove(member.runtimeId)
                body.setVelocity(0.0, 0.0)
                body.resetPlaybackSpeed()
                body.snapIntoView()
                body.interactionState = Interaction.NORMAL
            } else {
                supportStreak[member.runtimeId] = streak
            }
        }
        val stale = supportStreak.keys.filter { it !in held }
        for (memberId in stale) supportStreak.remove(memberId)
    }

    private fun touchesStatic(
        circles: List<DoubleArray>,
        staticCircles: List<List<DoubleArray>>,
    ): Boolean {
        val limit = supportProximity
        for (chain in staticCircles) {
            if (CollisionMath.circleChainMinGap(circles, chain, limit) < limit) return true
        }
        return false
    }

    // ------------------------------------------------------------- pruning

    private fun prunePositionOnlyTicks() {
        if (positionOnlyAt.isEmpty()) return
        val cutoff = clock() - separationDebounceSecs * 4.0
        val stale = positionOnlyAt.entries.filter { it.value < cutoff }.map { it.key }
        for (key in stale) positionOnlyAt.remove(key)
    }

    /**
     * Drop debounce entries for bodies that are no longer in the snapshot.
     *
     * Wall-clock pruning alone would let a departed body keep its slot inside the
     * window, so its first contact after re-entering would be wrongly suppressed
     * as "贴贴抖动".
     */
    private fun prunePositionOnlyMembers(present: Set<String>) {
        if (positionOnlyAt.isEmpty()) return
        val stale = positionOnlyAt.keys.filter { key ->
            val parts = key.split('|')
            parts.size != 2 || parts[0] !in present || parts[1] !in present
        }
        for (key in stale) positionOnlyAt.remove(key)
    }

    /** Test seam: number of debounce entries currently tracked. */
    val positionOnlyEntryCount: Int get() = positionOnlyAt.size
}
