package com.dshpet.check

import com.dshpet.core.CollisionMath
import com.dshpet.core.CollisionMath.MemberState
import com.dshpet.core.Physics
import com.dshpet.core.SpriteCollisionWorld
import kotlin.math.abs

/**
 * Standalone verification of [CollisionMath] against the desktop 4.4.0 values.
 *
 * Every expected number below was produced by executing the decompiled
 * `pet/collision.py` in-process (see `_math1.txt`.._math4.txt` in build-output),
 * not by reading the source — so a mismatch here is a real porting defect, not a
 * misread comment.
 *
 * Run with: java -cp "<classes>;<kotlin-stdlib>" com.dshpet.check.CollisionCheckKt
 */
private var failures = 0
private var checks = 0

private fun eq(label: String, actual: Double, expected: Double, tol: Double = 1e-6) {
    checks++
    if (abs(actual - expected) > tol) {
        failures++
        println("FAIL $label: expected $expected, got $actual")
    }
}

private fun eqArr(label: String, actual: DoubleArray, expected: DoubleArray, tol: Double = 1e-6) {
    checks++
    if (actual.size != expected.size) {
        failures++
        println("FAIL $label: size ${actual.size} != ${expected.size}")
        return
    }
    for (i in expected.indices) {
        if (abs(actual[i] - expected[i]) > tol) {
            failures++
            println("FAIL $label[$i]: expected ${expected[i]}, got ${actual[i]}")
            return
        }
    }
}

private fun body(
    id: String,
    x: Double,
    y: Double,
    vx: Double = 0.0,
    vy: Double = 0.0,
    flags: Int = CollisionMath.FLAG_VISIBLE or CollisionMath.FLAG_COLLISION_ENABLED,
    infinite: Boolean = false,
    rx: Double = 10.0,
    ry: Double = 10.0,
): MemberState = MemberState(
    runtimeId = id,
    x = x, y = y,
    radiusX = rx, radiusY = ry,
    vx = vx, vy = vy,
    mass = CollisionMath.calculateMass(rx, ry),
    isInfiniteMass = infinite,
    flags = flags,
    w = rx * 2, h = ry * 2,
    circles = CollisionMath.circlesFromRect(x - rx, y - ry, rx * 2, ry * 2),
)

fun main() {
    // ---------------------------------------------------------- calculateMass
    eq("mass(10,10)", CollisionMath.calculateMass(10.0, 10.0), 1.0)
    eq("mass(20,20,base 10,10)", CollisionMath.calculateMass(20.0, 20.0, 10.0, 10.0), 2.5)
    eq("mass(10,10,scale 0.5)", CollisionMath.calculateMass(10.0, 10.0, scale = 0.5), 0.5)

    // ------------------------------------------- calculatePositionSeparation
    eqArr(
        "separation(10,1,0,1,1)",
        CollisionMath.calculatePositionSeparation(10.0, 1.0, 0.0, 1.0, 1.0),
        doubleArrayOf(5.7, -2.85, -0.0, 2.85, 0.0),
    )
    eqArr(
        "separation(10,1,0,1,1,forceFull)",
        CollisionMath.calculatePositionSeparation(10.0, 1.0, 0.0, 1.0, 1.0, forceFull = true),
        doubleArrayOf(10.0, -5.0, -0.0, 5.0, 0.0),
    )
    eqArr(
        "separation(slop only)",
        CollisionMath.calculatePositionSeparation(0.3, 1.0, 0.0, 1.0, 1.0),
        doubleArrayOf(0.0, 0.0, 0.0, 0.0, 0.0),
    )

    // ------------------------------------------------------- circlesFromRect
    val rect = CollisionMath.circlesFromRect(0.0, 0.0, 40.0, 20.0)
    eq("rect circles size", rect.size.toDouble(), 3.0)
    eqArr("rect circle 0", rect[0], doubleArrayOf(10.0, 10.0, 10.0))
    eqArr("rect circle 1", rect[1], doubleArrayOf(20.0, 10.0, 10.0))
    eqArr("rect circle 2", rect[2], doubleArrayOf(30.0, 10.0, 10.0))

    // -------------------------------------------------------- capsuleCircles
    // 400x80 island, cap 44 -> h=44, r=22, x0=22, x1=378, span=356
    // n = max(2, ceil(356/22)+1) = 18, step = 356/17
    val cap = CollisionMath.capsuleCircles(0.0, 0.0, 400.0, 80.0, 44.0)
    eq("capsule count", cap.size.toDouble(), 18.0)
    eqArr("capsule first", cap.first(), doubleArrayOf(22.0, 22.0, 22.0))
    eqArr("capsule last", cap.last(), doubleArrayOf(378.0, 22.0, 22.0))
    // Height cap must be honoured: an 80 px tall card becomes a 44 px stadium, so
    // the radius is 22 and not 40.
    eq("capsule radius", cap.first()[2], 22.0)
    // every consecutive pair must be no further apart than one diameter, or a pet
    // can slip between two circles of the stadium
    var maxGap = 0.0
    for (i in 1 until cap.size) {
        maxGap = maxOf(maxGap, cap[i][0] - cap[i - 1][0])
    }
    checks++
    if (maxGap > 44.0 + 1e-9) {
        failures++
        println("FAIL capsule spacing: $maxGap > 44")
    }
    // A narrow card collapses to a single circle at its centre.
    val narrow = CollisionMath.capsuleCircles(0.0, 0.0, 10.0, 40.0, 44.0)
    eq("narrow capsule count", narrow.size.toDouble(), 1.0)
    eqArr("narrow capsule circle", narrow[0], doubleArrayOf(5.0, 20.0, 20.0))

    // -------------------------------------------------------- impulse values
    // a above b, moving down at 600 px/s, centres 15 px apart, r=10 -> overlap 5
    val petA = body("a", 0.0, 0.0, vy = 600.0)
    val petB = body("b", 0.0, 15.0)
    val petVsPet = CollisionMath.solveCollisionImpulse(
        petA, petB, 0.0, 1.0,
        CollisionMath.DEFAULT_RESTITUTION, CollisionMath.DEFAULT_FRICTION,
        CollisionMath.DEFAULT_IMPULSE_CAP,
    )
    eq("pet->pet j", petVsPet[0], 546.0)
    eq("pet->pet dvxA", petVsPet[1], 0.0)
    eq("pet->pet dvyA", petVsPet[2], -546.0)
    eq("pet->pet dvxB", petVsPet[3], 0.0)
    eq("pet->pet dvyB", petVsPet[4], 546.0)

    val island = body(
        "island", 0.0, 15.0,
        flags = CollisionMath.FLAG_VISIBLE or CollisionMath.FLAG_COLLISION_ENABLED or
            CollisionMath.FLAG_STATIC,
        infinite = true,
    )
    val petVsIsland = CollisionMath.solveCollisionImpulse(
        petA, island, 0.0, 1.0,
        CollisionMath.DEFAULT_RESTITUTION, CollisionMath.DEFAULT_FRICTION,
        CollisionMath.DEFAULT_IMPULSE_CAP,
    )
    eq("pet->island j", petVsIsland[0], 1380.0)

    val thrownA = body(
        "a", 0.0, 0.0, vy = 600.0,
        flags = CollisionMath.FLAG_VISIBLE or CollisionMath.FLAG_COLLISION_ENABLED or
            CollisionMath.FLAG_THROWN,
    )
    val thrownVsIsland = CollisionMath.solveCollisionImpulse(
        thrownA, island, 0.0, 1.0,
        CollisionMath.DEFAULT_RESTITUTION, CollisionMath.DEFAULT_FRICTION,
        CollisionMath.DEFAULT_IMPULSE_CAP,
    )
    // e stays at the normal restitution for an already-thrown pet: (1+0.82)*600
    eq("thrown->island j", thrownVsIsland[0], 1092.0)

    val draggedB = body(
        "b", 0.0, 15.0,
        flags = CollisionMath.FLAG_VISIBLE or CollisionMath.FLAG_COLLISION_ENABLED or
            CollisionMath.FLAG_DRAGGING,
        infinite = true,
    )
    val petVsDragged = CollisionMath.solveCollisionImpulse(
        petA, draggedB, 0.0, 1.0,
        CollisionMath.DEFAULT_RESTITUTION, CollisionMath.DEFAULT_FRICTION,
        CollisionMath.DEFAULT_IMPULSE_CAP,
    )
    eq("pet->dragged j", petVsDragged[0], 600.0)

    val dragVsIsland = CollisionMath.solveCollisionImpulse(
        draggedB, island, 0.0, 1.0,
        CollisionMath.DEFAULT_RESTITUTION, CollisionMath.DEFAULT_FRICTION,
        CollisionMath.DEFAULT_IMPULSE_CAP,
    )
    eq("drag->island j", dragVsIsland[0], 0.0)

    val slow = body("a", 0.0, 0.0, vy = 50.0)
    val slowVsIsland = CollisionMath.solveCollisionImpulse(
        slow, island, 0.0, 1.0,
        CollisionMath.DEFAULT_RESTITUTION, CollisionMath.DEFAULT_FRICTION,
        CollisionMath.DEFAULT_IMPULSE_CAP,
    )
    eq("50px/s->island j", slowVsIsland[0], 50.0)
    val slowVsPet = CollisionMath.solveCollisionImpulse(
        slow, petB, 0.0, 1.0,
        CollisionMath.DEFAULT_RESTITUTION, CollisionMath.DEFAULT_FRICTION,
        CollisionMath.DEFAULT_IMPULSE_CAP,
    )
    eq("50px/s->pet j", slowVsPet[0], 25.0)

    // ------------------------------------------------------------ swept (TOI)
    // a travels 0 -> 100 down; b sits at 50. Radius 10 each -> contact at 30.
    val aPrev = CollisionMath.circlesFromRect(-10.0, -10.0, 20.0, 20.0)
    val aCurr = CollisionMath.circlesFromRect(-10.0, 90.0, 20.0, 20.0)
    val bSame = CollisionMath.circlesFromRect(-10.0, 40.0, 20.0, 20.0)
    val sweep = CollisionMath.sweptCircleChainCollision(aPrev, aCurr, bSame, bSame)
    checks++
    if (!sweep.collided) {
        failures++
        println("FAIL swept: expected a hit between 0 and 100")
    } else {
        // Desktop returns (True, -0.0, 1.0, 1.0, 0.0, 30.0): the normal is
        // (0, +1) and the contact sits at the impact point y=30.
        eq("swept nx", sweep.nx, 0.0)
        eq("swept ny", sweep.ny, 1.0)
        eq("swept contactY", sweep.contactY, 30.0)
        eq("swept overlap", sweep.overlap, 1.0)
    }
    // already overlapping at the start must NOT be a swept hit (c_coef <= 0)
    val overlapStart = CollisionMath.sweptCircleChainCollision(
        CollisionMath.circlesFromRect(-10.0, 40.0, 20.0, 20.0),
        CollisionMath.circlesFromRect(-10.0, 140.0, 20.0, 20.0),
        bSame, bSame,
    )
    checks++
    if (overlapStart.collided) {
        failures++
        println("FAIL swept: overlapping start should not report a TOI hit")
    }

    // ------------------------------------------------------- multi-body solve
    // two pets exactly overlapping: the solver must separate them and report a pair
    val overlapA = body("a", 0.0, 0.0)
    val overlapB = body("b", 0.0, 2.0)
    val solved = CollisionMath.solveMultiBodyCollision(
        members = listOf(overlapA, overlapB),
        tick = 1,
        overlapHistory = emptyMap(),
        restitution = CollisionMath.DEFAULT_RESTITUTION,
        friction = CollisionMath.DEFAULT_FRICTION,
        impulseCap = CollisionMath.DEFAULT_IMPULSE_CAP,
    )
    eq("solve pair count", solved.impulses.size.toDouble(), 1.0)
    checks++
    if (solved.combined.isEmpty()) {
        failures++
        println("FAIL solve: combined map empty")
    } else {
        val total = solved.combined.values.sumOf { abs(it[2]) + abs(it[3]) }
        checks++
        if (total <= 0.0) {
            failures++
            println("FAIL solve: overlapping bodies got no displacement")
        }
    }
    // ignoredPairs must suppress the pair entirely
    val ignored = CollisionMath.solveMultiBodyCollision(
        members = listOf(body("a", 0.0, 0.0), body("b", 0.0, 2.0)),
        tick = 1,
        overlapHistory = emptyMap(),
        restitution = CollisionMath.DEFAULT_RESTITUTION,
        friction = CollisionMath.DEFAULT_FRICTION,
        impulseCap = CollisionMath.DEFAULT_IMPULSE_CAP,
        ignoredPairs = setOf("a|b"),
    )
    eq("solve ignored pair count", ignored.impulses.size.toDouble(), 0.0)
    // a collision-disabled member must be skipped by the flag guard
    val disabledB = body(
        "b", 0.0, 2.0,
        flags = CollisionMath.FLAG_VISIBLE, // COLLISION_ENABLED cleared
    )
    val disabledSolve = CollisionMath.solveMultiBodyCollision(
        members = listOf(body("a", 0.0, 0.0), disabledB),
        tick = 1,
        overlapHistory = emptyMap(),
        restitution = CollisionMath.DEFAULT_RESTITUTION,
        friction = CollisionMath.DEFAULT_FRICTION,
        impulseCap = CollisionMath.DEFAULT_IMPULSE_CAP,
    )
    eq("solve disabled pair count", disabledSolve.impulses.size.toDouble(), 0.0)

    // ------------------------------------------- consecutive-overlap push apart
    // the 3rd consecutive overlap must flip to a pure separating impulse
    val hist = mutableMapOf("a|b" to 2)
    val third = CollisionMath.solveMultiBodyCollision(
        members = listOf(body("a", 0.0, 0.0, vy = 100.0), body("b", 0.0, 2.0)),
        tick = 3,
        overlapHistory = hist,
        restitution = CollisionMath.DEFAULT_RESTITUTION,
        friction = CollisionMath.DEFAULT_FRICTION,
        impulseCap = CollisionMath.DEFAULT_IMPULSE_CAP,
    )
    checks++
    if (third.impulses.isEmpty()) {
        failures++
        println("FAIL third-overlap: no impulse emitted")
    } else {
        val j = third.impulses[0].j
        // the override yields a NEGATIVE normal impulse (pull/push apart), never
        // the -(1+e)*vn form which is always positive here
        checks++
        if (j >= 0.0) {
            failures++
            println("FAIL third-overlap: expected negative j, got $j")
        }
    }

    // ------------------------------------------------------------- softClamp
    // cap*(1-exp(-speed/cap)) saturates FROM BELOW at cap, it does not clip to it.
    eq("softClamp(0,cap)", Physics.softClampSpeed(0.0, 6000.0), 0.0)
    eq("softClamp(6000,6000)", Physics.softClampSpeed(6000.0, 6000.0), 3792.723352971346)
    eq("softClamp(12000,6000)", Physics.softClampSpeed(12000.0, 6000.0), 5187.988300580324)

    // ====================================================== world-level checks
    // A deterministic clock so the debounce and the static-velocity TTL are exact.
    var now = 1000.0
    fun newWorld() = SpriteCollisionWorld(clock = { now })

    // ------------------------------------------------------- W1: idle skip
    run {
        now = 1000.0
        val world = newWorld()
        val a = MutableBody("a", 0.0)
        val b = MutableBody("b", 100.0)
        val r1 = world.tick(listOf(a, b), 0.016)
        val r2 = world.tick(listOf(a, b), 0.016)
        eq("W1 first tick runs", world.tickIndex.toDouble(), 1.0)
        checks++
        if (r1.isNotEmpty() || r2.isNotEmpty()) {
            failures++
            println("FAIL W1: two separated idle pets must never collide")
        }
        checks++
        if (world.tickIndex != 1) {
            failures++
            println("FAIL W1: second identical tick should be skipped entirely")
        }
    }

    // ---------------------------------------------- W2: overlap pushes apart
    run {
        now = 1000.0
        val world = newWorld()
        val a = MutableBody("a", 0.0)
        val b = MutableBody("b", 0.0, top = 10.0)
        world.tick(listOf(a, b), 0.016)
        // a sits above b, so a must move up (negative) and b down (positive)
        checks++
        if (!(a.lastDy < 0.0 && b.lastDy > 0.0)) {
            failures++
            println("FAIL W2: expected opposite separation, got a=${a.lastDy} b=${b.lastDy}")
        }
        eq("W2 no velocity from separation alone", b.velocityY, 0.0)
    }

    // ------------------------------------------- W3: a real hit throws both
    run {
        now = 1000.0
        val world = newWorld()
        val a = MutableBody("a", 0.0, velocityY = 600.0)
        val b = MutableBody("b", 0.0, top = 10.0)
        var events = 0
        world.addListener { events++ }
        world.tick(listOf(a, b), 0.016)
        eq("W3 b thrown velocity", b.velocityY, 546.0)
        eq("W3 a keeps 54", a.velocityY, 54.0)
        checks++
        if (a.interactionState != "thrown" || b.interactionState != "thrown") {
            failures++
            println("FAIL W3: both sides of a 546 px/s hit must become thrown")
        }
        eq("W3 one event", events.toDouble(), 1.0)
    }

    // ------------------------------- W4: a light touch only separates, no throw
    run {
        now = 1000.0
        val world = newWorld()
        val a = MutableBody("a", 0.0, velocityY = 50.0)
        val b = MutableBody("b", 0.0, top = 10.0)
        var events = 0
        world.addListener { events++ }
        world.tick(listOf(a, b), 0.016)
        eq("W4 light touch leaves b still", b.velocityY, 0.0)
        checks++
        if (a.interactionState == "thrown" || b.interactionState == "thrown") {
            failures++
            println("FAIL W4: a 25 px/s contact must not count as a hit")
        }
        eq("W4 no event", events.toDouble(), 0.0)
        checks++
        if (b.lastDy <= 0.0) {
            failures++
            println("FAIL W4: light touch must still separate the pair")
        }
    }

    // ------------------------------------ W5: collision disabled ignores the pair
    run {
        now = 1000.0
        val world = newWorld()
        val a = MutableBody("a", 0.0, velocityY = 600.0)
        a.collisionEnabled = false
        val b = MutableBody("b", 0.0, top = 10.0)
        world.tick(listOf(a, b), 0.016)
        eq("W5 disabled pair: no velocity", b.velocityY, 0.0)
        eq("W5 disabled pair: no translate", b.lastDy, 0.0)
        checks++
        if (b.interactionState == "thrown") {
            failures++
            println("FAIL W5: a disabled body must not throw its neighbour")
        }
    }

    // ------------------------------------------- W6: dragged body is immovable
    run {
        now = 1000.0
        val world = newWorld()
        val held = MutableBody("held", 0.0)
        held.dragging = true
        val mover = MutableBody("mover", 0.0, top = 10.0, velocityY = -600.0)
        world.tick(listOf(held, mover), 0.016)
        // infinite mass: no displacement, no velocity, and it never becomes thrown
        eq("W6 dragged not translated", held.lastDy, 0.0)
        eq("W6 dragged velocity unchanged", held.velocityY, 0.0)
        checks++
        if (held.interactionState == "thrown") {
            failures++
            println("FAIL W6: a held pet must never be thrown by a collision")
        }
        checks++
        if (mover.velocityY == -600.0) {
            failures++
            println("FAIL W6: the mover should have been stopped by the held pet")
        }
    }

    // ---------------------------- W7: thrown body settles on a static member
    run {
        now = 1000.0
        val world = newWorld()
        world.addStaticMember("island", -10.0, 20.0, 20.0, 20.0)
        val pet = MutableBody("pet", 0.0)
        pet.interactionState = "thrown"
        // circle gap is exactly 0 here, i.e. inside SUPPORT_PROXIMITY
        var ticks = 0
        while (pet.interactionState == "thrown" && ticks < 20) {
            now += 0.016
            world.tick(listOf(pet), 0.016)
            ticks++
        }
        eq("W7 settles after 6 ticks", ticks.toDouble(), 6.0)
        checks++
        if (pet.interactionState != "normal") {
            failures++
            println("FAIL W7: a pet resting on the island must leave thrown state")
        }
        eq("W7 velocity zeroed", pet.velocityY, 0.0)
    }

    // ------------------- W8: a settled pet does not re-settle on the next tick
    run {
        now = 1000.0
        val world = newWorld()
        world.addStaticMember("island", -10.0, 20.0, 20.0, 20.0)
        val pet = MutableBody("pet", 0.0)
        pet.interactionState = "thrown"
        repeat(6) { now += 0.016; world.tick(listOf(pet), 0.016) }
        val afterSettle = pet.normalCount
        repeat(6) { now += 0.016; world.tick(listOf(pet), 0.016) }
        eq("W8 settles exactly once", pet.normalCount.toDouble(), afterSettle.toDouble())
        eq("W8 settleCount is 1", pet.normalCount.toDouble(), 1.0)
    }

    // ------------------- W9: a shove is reported so the caller can repaint
    run {
        now = 1000.0
        val world = newWorld()
        val a = MutableBody("a", 0.0)
        val b = MutableBody("b", 0.0, top = 10.0)
        world.tick(listOf(a, b), 0.016)
        // Both overlap, so both get displaced; neither may be silently moved
        // without the service knowing to redraw it.
        checks++
        if (!world.lastMovedIds.contains("a") || !world.lastMovedIds.contains("b")) {
            failures++
            println("FAIL W9: moved bodies must be reported, got ${world.lastMovedIds}")
        }
        checks++
        if (world.lastMovedIds.contains("ghost")) {
            failures++
            println("FAIL W9: only bodies that actually moved may be reported")
        }
    }

    // ---------------- W10: the skipped tick must not leave a stale moved set
    run {
        now = 1000.0
        val world = newWorld()
        val a = MutableBody("a", 0.0)
        val b = MutableBody("b", 0.0, top = 10.0)
        world.tick(listOf(a, b), 0.016)
        checks++
        if (world.lastMovedIds.isEmpty()) {
            failures++
            println("FAIL W10: the overlapping tick should have moved something")
        }
        // now let them stand still: the world skips, and the moved set must clear,
        // or the draw pass repaints these pets forever
        world.tick(listOf(a, b), 0.016)
        checks++
        if (world.lastMovedIds.isNotEmpty()) {
            failures++
            println("FAIL W10: skipped tick kept a stale moved set ${world.lastMovedIds}")
        }
    }

    // ---------------- flight cleanup: a completed/settled throw is inert
    run {
        val flight = com.dshpet.core.PhysicsRuntime()
        flight.startFlight(900.0, -1200.0)
        flight.stopFlight()
        checks++
        if (flight.flying || flight.velocity().any { it != 0.0 }) {
            failures++
            println("FAIL flight cleanup: stopFlight left active motion ${flight.velocity().contentToString()}")
        }
    }

    // ---------------- EdgeProbe: stationary actions remain available
    run {
        val policy = com.dshpet.core.ProbePolicy
        val stationary = policy.allows(true, com.dshpet.core.ProbePolicy.Action.STATIONARY)
        val displacement = policy.allows(true, com.dshpet.core.ProbePolicy.Action.DISPLACING)
        val normalMove = policy.allows(false, com.dshpet.core.ProbePolicy.Action.DISPLACING)
        checks += 3
        if (!stationary || displacement || !normalMove) {
            failures++
            println("FAIL EdgeProbe policy: stationary=$stationary displacement=$displacement normalMove=$normalMove")
        }
    }

    // ---------------- EdgeProbe cancellation preserves current drag coordinate
    run {
        val policy = com.dshpet.core.ProbePolicy
        val right = policy.cancelPoseX(currentX = 870.0, savedX = 100.0, restore = false)
        val left = policy.cancelPoseX(currentX = 35.0, savedX = 0.0, restore = false)
        val normalExit = policy.cancelPoseX(currentX = 500.0, savedX = 12.0, restore = true)
        checks += 3
        if (right != 870.0 || left != 35.0 || normalExit != 12.0) {
            failures++
            println("FAIL EdgeProbe cancel position: right=$right left=$left restore=$normalExit")
        }
    }

    // ---------------- speed bubble labels preserve fractional values
    run {
        val format = com.dshpet.core.PlaybackSpeedLabel::format
        val labels = listOf(format(1f), format(1.5f), format(2f))
        checks += 3
        if (labels != listOf("1", "1.5", "2")) {
            failures++
            println("FAIL playback speed labels: $labels")
        }
    }

    // ---------------- MOVE animation and position share one timed plan
    run {
        val middle = com.dshpet.core.Movement.positionAtTime(
            10.0, 20.0, 110.0, 60.0, 2.0, 1.0, null, 0, 1, 0.0,
        )
        val end = com.dshpet.core.Movement.positionAtTime(
            10.0, 20.0, 110.0, 60.0, 2.0, 2.0, null, 0, 1, 0.0,
        )
        checks += 2
        if (middle.first != 60.0 || middle.second != 40.0 || end.first != 110.0 || end.second != 60.0) {
            failures++
            println("FAIL MOVE interpolation: middle=$middle end=$end")
        }
    }

    // ---------------- complete registry, weighted family distribution, and fair cycles
    run {
        val categoryIds = listOf(
            "random" to 89, "events" to 6, "click" to 5, "drag" to 1,
            "move" to 3, "idle" to 1, "turn" to 1,
        )
        val sources = categoryIds.flatMap { (category, count) ->
            (0 until count).map { i ->
                val id = "$category/$i"
                com.dshpet.core.CandidateSource(id, id, category)
            }
        }
        val candidates = com.dshpet.core.AnimationCandidates.register(sources)
        checks++
        if (com.dshpet.core.AnimationCandidates.validate(candidates).isNotEmpty()) {
            failures++
            println("FAIL candidate registry: ${com.dshpet.core.AnimationCandidates.validate(candidates)}")
        }
        val scheduler = com.dshpet.core.FairAnimationScheduler(candidates, kotlin.random.Random(1701))
        val firstCycle = List(106) { scheduler.next(0L)!! }
        checks += 3
        if (firstCycle.map { it.id }.toSet().size != 106 || firstCycle.map { it.id }.toSet() != candidates.map { it.id }.toSet()) {
            failures++
            println("FAIL candidate cycle coverage: ${firstCycle.map { it.id }.toSet().size}/106")
        }
        val secondCycle = List(106) { scheduler.next(0L)!! }
        if (secondCycle.map { it.id }.toSet().size != 106 || firstCycle.map { it.id } == secondCycle.map { it.id } || firstCycle.last().id == secondCycle.first().id) {
            failures++
            println("FAIL candidate cycle shuffle/uniqueness")
        }
        val families = firstCycle.groupingBy { it.executor.family }.eachCount()
        if (families != mapOf(
                com.dshpet.core.CandidateFamily.IDLE to 1,
                com.dshpet.core.CandidateFamily.TURN to 1,
                com.dshpet.core.CandidateFamily.ACTS to 101,
                com.dshpet.core.CandidateFamily.MOVE to 3,
            )) {
            failures++
            println("FAIL candidate family coverage: $families")
        }

        val probabilityCounts = mutableMapOf<com.dshpet.core.CandidateFamily, Int>()
        repeat(1000) {
            val first = com.dshpet.core.FairAnimationScheduler(candidates, kotlin.random.Random(7000 + it)).next(0L)!!
            probabilityCounts[first.executor.family] = (probabilityCounts[first.executor.family] ?: 0) + 1
        }
        checks++
        val targets = mapOf(
            com.dshpet.core.CandidateFamily.IDLE to 300,
            com.dshpet.core.CandidateFamily.TURN to 100,
            com.dshpet.core.CandidateFamily.ACTS to 400,
            com.dshpet.core.CandidateFamily.MOVE to 200,
        )
        if (targets.any { (family, expected) -> kotlin.math.abs((probabilityCounts[family] ?: 0) - expected) > 50 }) {
            failures++
            println("FAIL top-level first-choice distribution: $probabilityCounts")
        }
    }

    // ---------------- every candidate can be deferred and retried next cycle
    run {
        val sources = listOf("random" to 89, "events" to 6, "click" to 5, "drag" to 1, "move" to 3, "idle" to 1, "turn" to 1)
            .flatMap { (cat, n) -> (0 until n).map { com.dshpet.core.CandidateSource("$cat/$it", "$cat/$it", cat) } }
        val scheduler = com.dshpet.core.FairAnimationScheduler(com.dshpet.core.AnimationCandidates.register(sources), kotlin.random.Random(55))
        val delayed = scheduler.next(10L)!!
        scheduler.defer(delayed.id, "move temporarily unavailable")
        val rest = List(105) { scheduler.next(10L)!! }
        val nextCycle = List(106) { scheduler.next(10L)!! }
        checks += 2
        if (rest.any { it.id == delayed.id } || nextCycle.count { it.id == delayed.id } != 1 || scheduler.deferredSnapshot.containsKey(delayed.id)) {
            failures++
            println("FAIL deferred candidate return: ${delayed.id}")
        }
    }

    // ---------------- retry backoff is bounded, increasing, and shared
    run {
        val delays = listOf(1, 2, 3, 10).map(com.dshpet.core.FailureRetryBackoff::delayMs)
        checks += 4
        if (delays != listOf(5_000L, 30_000L, 300_000L, 300_000L)) {
            failures++
            println("FAIL retry backoff: $delays")
        }
    }

    // ---------------- failed resources are isolated temporarily then retried
    run {
        val sources = listOf("random" to 89, "events" to 6, "click" to 5, "drag" to 1, "move" to 3, "idle" to 1, "turn" to 1)
            .flatMap { (cat, n) -> (0 until n).map { com.dshpet.core.CandidateSource("$cat/$it", "$cat/$it", cat) } }
        val scheduler = com.dshpet.core.FairAnimationScheduler(com.dshpet.core.AnimationCandidates.register(sources), kotlin.random.Random(77))
        val failed = scheduler.next(100L)!!
        var failure = scheduler.recordFailure(failed.id, 100L)!!
        val firstRemainder = List(scheduler.remainingInCycle) { scheduler.next(100L)!! }
        val whileQuarantined = buildList {
            add(scheduler.next(100L)!!)
            repeat(scheduler.remainingInCycle) { add(scheduler.next(100L)!!) }
        }
        var retryCycle = buildList {
            add(scheduler.next(failure.retryAtMs)!!)
            repeat(scheduler.remainingInCycle) { add(scheduler.next(failure.retryAtMs)!!) }
        }
        // Repeat failure after both retry windows to verify explicit isolation.
        repeat(2) {
            failure = scheduler.recordFailure(failed.id, failure.retryAtMs)!!
            repeat(scheduler.remainingInCycle) { scheduler.next(failure.retryAtMs) }
            retryCycle = buildList {
                add(scheduler.next(failure.retryAtMs)!!)
                repeat(scheduler.remainingInCycle) { add(scheduler.next(failure.retryAtMs)!!) }
            }
        }
        checks += 3
        if (!failure.isolated || firstRemainder.any { it.id == failed.id } || whileQuarantined.any { it.id == failed.id } || retryCycle.count { it.id == failed.id } != 1) {
            failures++
            println("FAIL candidate failure recovery: id=${failed.id} failure=$failure")
        }
    }

    // ---------------- configured playback speed is independent of clip rate
    run {
        val atSpeed = com.dshpet.core.AnimationTiming::atPlaybackSpeed
        val half = atSpeed(10.0, 0.5)
        val double = atSpeed(10.0, 2.0)
        val invalid = atSpeed(10.0, 0.0)
        checks += 3
        if (half != 20.0 || double != 5.0 || invalid != 10.0) {
            failures++
            println("FAIL animation timing: half=$half double=$double invalid=$invalid")
        }
        val idleDurationAt2x = atSpeed(241.0 / 24.0, 2.0)
        checks++
        if (kotlin.math.abs(idleDurationAt2x - (241.0 / 48.0)) > 1e-12) {
            failures++
            println("FAIL initial 2x duration: $idleDurationAt2x")
        }
    }

    println(if (failures == 0) "OK: $checks checks passed" else "FAILED: $failures of $checks")
    if (failures != 0) kotlin.system.exitProcess(1)
}

/** Body with observable write-backs, for the world-level checks. */
private class MutableBody(
    override val collisionId: String,
    private var left: Double,
    private var top: Double = 0.0,
    override var velocityY: Double = 0.0,
    override var velocityX: Double = 0.0,
) : com.dshpet.core.CollisionBody {
    override val visible: Boolean = true
    override var collisionEnabled: Boolean = true
    override var dragging: Boolean = false
    override val probeActive: Boolean = false
    override val scale: Double = CollisionMath.DEFAULT_BASE_SCALE
    override val bodyLeft: Double get() = left
    override val bodyTop: Double get() = top
    override val bodyWidth: Double = 20.0
    override val bodyHeight: Double = 20.0
    override var interactionState: String = com.dshpet.core.Interaction.NORMAL
        set(value) {
            if (value == com.dshpet.core.Interaction.NORMAL &&
                field == com.dshpet.core.Interaction.THROWN
            ) {
                normalCount++
            }
            field = value
        }

    var lastDx = 0.0
    var lastDy = 0.0

    /** Counts thrown→normal transitions; the world must perform exactly one. */
    var normalCount = 0

    override fun setVelocity(vx: Double, vy: Double) {
        velocityX = vx
        velocityY = vy
    }

    override fun translateBy(dx: Double, dy: Double) {
        left += dx
        top += dy
        lastDx = dx
        lastDy = dy
    }

    override fun snapIntoView() {}

    override fun resetPlaybackSpeed() {}
}
