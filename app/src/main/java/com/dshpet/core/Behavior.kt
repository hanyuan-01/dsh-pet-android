package com.dshpet.core

import android.graphics.RectF
import kotlin.math.max
import kotlin.random.Random

/**
 * Faithful port of `pet.sprite_behavior.BehaviorController`.
 *
 * The desktop controller drives one sprite through the state machine
 * IDLE / TURN / MOVE / ACTS / CLICK plus the DRAG and THROWN interaction
 * states. Randomly selected clips are drawn from the complete manifest-backed
 * candidate cycle and dispatched by their original category.
 */
class BehaviorController(
    private val library: ClipLibrary,
    @Volatile var bounds: RectF,
    @Volatile var margin: Double = Catalog.MOVE_MARGIN.toDouble(),
    @Volatile var minDistance: Int = Catalog.MOVE_MIN_PX,
    @Volatile var maxDistance: Int = Catalog.MOVE_MAX_PX,
    @Volatile var noMove: Boolean = false,
    animationGapSeconds: Double = 6.0,
    private val rng: Random = Random.Default,
) {
    @Volatile
    var animationGapSeconds: Double = animationGapSeconds.coerceIn(0.0, 3600.0)
        set(value) { field = value.coerceIn(0.0, 3600.0) }

    /** Desired rate for newly bound clips; the active clip keeps its own rate. */
    @Volatile var playbackSpeed: Double = 1.0

    /** Per-sprite animation state. */
    class SpriteState {
        var state: PetState = PetState.IDLE
        var anim: String? = null
        var elapsed: Double = 0.0
        var duration: Double = 0.0
        var pendingMove: MovePlan? = null
        var moveTargetX: Double = 0.0
        var moveTargetY: Double = 0.0
        var moveStartX: Double = 0.0
        var moveStartY: Double = 0.0
        var curve: DoubleArray? = null
        var framesPerLoop: Int = 0
        var loops: Int = 1
        var loopDuration: Double = 0.0
        var gapRemaining: Double = 0.0
        var suspended: Boolean = false
    }

    class MovePlan(
        val anim: String,
        val targetX: Double,
        val targetY: Double,
        val duration: Double,
        val facing: String,
        val curve: DoubleArray?,
        val framesPerLoop: Int,
        val loops: Int,
        val loopDuration: Double,
    )

    private val state: SpriteState = SpriteState()
    private val candidateScheduler = FairAnimationScheduler(library.automaticCandidates(), rng)
    /** Selected candidates remain here while their async first-frame decode finishes. */
    private val resourcePendingCandidates = LinkedHashMap<String, AnimationCandidate>()
    private var runningCandidateId: String? = null
    private val reportedFrameFailureAttempts = mutableMapOf<String, Int>()
    private var runningCandidateFailed = false
    private var movePlanDeferredReason: String? = null
    private var bindingVersion = 0L

    fun stateOf(): SpriteState = state
    fun animOf(): String? = state.anim
    fun petState(): PetState = state.state
    fun bindingVersion(): Long = bindingVersion

    /** Fresh start: bind the first idle clip and reset the machine. */
    fun startIdle(sprite: Sprite) {
        state.gapRemaining = 0.0
        state.suspended = false
        runningCandidateId = null
        enterIdle(sprite, state, categories())
    }

    /** Called after a throw comes to rest. */
    fun onLanded(sprite: Sprite) {
        state.gapRemaining = 0.0
        enterIdle(sprite, state, categories())
    }

    /** Stop an automatic candidate immediately when a pointer gesture begins. */
    fun cancelAutomaticCandidate(sprite: Sprite, reason: String): Boolean {
        if (runningCandidateId == null) return false
        interruptCandidate(reason)
        enterIdle(sprite, state, categories())
        return true
    }

    fun recordCandidateResourceFailure(clipId: String, frame: Int, detail: String) {
        if (runningCandidateId != clipId || runningCandidateFailed) return
        runningCandidateFailed = true
        val failure = candidateScheduler.recordFailure(clipId, System.currentTimeMillis())
        PetDiag.onCandidate(
            "decode_failed", clipId, library.clip(clipId)?.category ?: "?",
            "${candidateSchedulerCandidateExecutor(clipId)}", "frame=$frame retryAt=${failure?.retryAtMs} $detail",
        )
    }

    /** Keep the machine consistent after the screen/scale changed. */
    fun syncAfterResize(sprite: Sprite) {
        val st = state
        if (st.state == PetState.MOVE) {
            // a move plan computed for the old bounds is no longer valid
            st.moveTargetX = sprite.posX
            st.moveTargetY = sprite.posY
            st.duration = 0.0
            st.elapsed = 0.0
        }
        st.pendingMove = null
    }

    // ---------------------------------------------------------------- pools

    class Cats(
        val idles: List<String>,
        val turns: List<String>,
        val moves: List<String>,
        val clicks: List<String>,
        val acts: List<String>,
        val drag: String?,
    )

    private fun categories(): Cats = Cats(
        idles = library.idles(),
        turns = library.turns(),
        moves = library.moves(),
        clicks = library.clicks(),
        acts = library.acts(),
        drag = library.drags().firstOrNull(),
    )

    private fun pick(pool: List<String>, exclude: String? = null): String? {
        val entries = pool.filter { it != exclude }.ifEmpty { pool }
        if (entries.isEmpty()) return null
        return entries[rng.nextInt(entries.size)]
    }

    private fun gapPool(cats: Cats): List<String> {
        val moves = cats.moves.toSet()
        return (cats.idles + cats.turns).filter { it !in moves }
    }

    // -------------------------------------------------------------- helpers

    /** Returns (offX, offY, bodyWidth, bodyHeight) in device pixels. */
    private fun bodyGeometry(sprite: Sprite): DoubleArray {
        // body box lives in desktop 640x360 canvas units, so it scales by k
        val s = sprite.k
        val b = Catalog.BODY_BOX
        return doubleArrayOf(
            b[0] * s,
            b[1] * s,
            (b[2] - b[0]) * s,
            (b[3] - b[1]) * s,
        )
    }

    private fun planDuration(name: String?): Double {
        if (name == null) return 0.0
        val d = library.durationOf(name)
        if (d <= 0.0) return d
        return AnimationTiming.atPlaybackSpeed(d, playbackSpeed)
    }

    private fun bind(st: SpriteState, name: String) {
        st.anim = name
        bindingVersion++
        library.warm(name, 4)
    }

    // ---------------------------------------------------------- entry points

    fun onDragStarted(sprite: Sprite) {
        enterDrag(sprite, state, categories())
    }

    fun onDragReleased(sprite: Sprite) {
        if (sprite.interactionState == Interaction.THROWN) return
        enterIdle(sprite, state, categories())
    }

    fun onSpriteClicked(sprite: Sprite): Boolean {
        if (sprite.interactionState != Interaction.NORMAL) return false
        val cats = categories()
        if (cats.clicks.isEmpty()) return false
        val name = pick(cats.clicks, state.anim) ?: return false
        interruptCandidate("user_click")
        state.state = PetState.CLICK
        state.anim = name
        state.elapsed = 0.0
        state.duration = planDuration(name)
        state.pendingMove = null
        cancelGap(state)
        bind(state, name)
        sprite.velocityX = 0f
        sprite.velocityY = 0f
        return true
    }

    fun enterDrag(sprite: Sprite, st: SpriteState, cats: Cats = categories()) {
        interruptCandidate("user_drag")
        val name = cats.drag ?: pick(cats.idles)
        st.state = PetState.DRAG
        st.pendingMove = null
        cancelGap(st)
        st.elapsed = 0.0
        st.anim = name
        st.duration = planDuration(name)
        if (name != null) bind(st, name)
    }

    fun enterThrown(sprite: Sprite, st: SpriteState = state) {
        interruptCandidate("throw_or_collision")
        val cats = categories()
        val name = cats.drag ?: pick(cats.idles)
        st.state = PetState.THROWN
        st.pendingMove = null
        cancelGap(st)
        st.elapsed = 0.0
        st.anim = name
        st.duration = planDuration(name)
        if (name != null) bind(st, name)
    }

    private fun cancelGap(st: SpriteState) { st.gapRemaining = 0.0 }

    // ------------------------------------------------------------------ tick

    fun tick(sprite: Sprite, dt: Double) {
        val st = state
        val istate = sprite.interactionState
        if (istate != Interaction.NORMAL) {
            st.suspended = true
            return
        }
        if (st.suspended) {
            st.suspended = false
            if (st.state == PetState.MOVE || st.state == PetState.TURN) {
                enterIdle(sprite, st, categories())
            }
        }
        tickSprite(sprite, st, dt)
    }

    private fun tickSprite(sprite: Sprite, st: SpriteState, dt: Double) {
        if (!ProbePolicy.allows(sprite.probeActive, ProbePolicy.Action.DISPLACING) &&
            st.state == PetState.MOVE
        ) {
            deferCandidate("edge_probe_became_active")
            enterIdle(sprite, st, categories())
        }
        st.elapsed += dt
        if (st.gapRemaining > 0.0) st.gapRemaining = max(0.0, st.gapRemaining - dt)
        val cats = categories()
        when (st.state) {
            PetState.IDLE -> {
                if (st.anim == null) { enterIdle(sprite, st, cats); return }
                if (resourcePendingCandidates.isNotEmpty()) {
                    val nowMs = System.currentTimeMillis()
                    resourcePendingCandidates.entries.toList().forEach { (id, candidate) ->
                        val status = library.frameDecodeStatus(id, 0)
                        val reported = reportedFrameFailureAttempts[id] ?: 0
                        if (status?.state == "FAILED" && status.attempts > reported) {
                            reportedFrameFailureAttempts[id] = status.attempts
                            resourcePendingCandidates.remove(id)
                            val failure = candidateScheduler.recordFailure(id, nowMs)
                            candidateScheduler.defer(id, "first_frame_decode_failed")
                            PetDiag.onCandidate(
                                "first_frame_failed", id, candidate.originalCategory, candidate.executor.name,
                                "retryAt=${failure?.retryAtMs} ${status.error}",
                            )
                        }
                    }
                    val ready = resourcePendingCandidates.keys.any { library.isFrameDecoded(it, 0) }
                    if (ready) {
                        // Resume as soon as the async decode lands instead of making
                        // a candidate wait for the current idle clip or next 106-item cycle.
                        rollNext(sprite, st, cats)
                        return
                    }
                    resourcePendingCandidates.keys.toList().forEach { library.prefetch(it, 0) }
                }
                if (st.elapsed >= st.duration) {
                    completeCandidate()
                    if (st.gapRemaining > 0.0) playAnimationGapStep(sprite, st, cats)
                    else rollNext(sprite, st, cats)
                }
            }
            PetState.MOVE -> {
                if (st.elapsed >= st.duration) {
                    sprite.posX = st.moveTargetX
                    sprite.posY = st.moveTargetY
                    sprite.velocityX = 0f
                    sprite.velocityY = 0f
                    completeCandidate()
                    if (!startAnimationGap(sprite, st, cats)) enterIdle(sprite, st, cats)
                }
            }
            PetState.TURN -> {
                if (st.elapsed >= st.duration) {
                    sprite.facing = if (sprite.facing == "left") "right" else "left"
                    val pending = st.pendingMove
                    st.pendingMove = null
                    if (pending == null) {
                        completeCandidate()
                        if (!startAnimationGap(sprite, st, cats)) enterIdle(sprite, st, cats)
                    } else if (!ProbePolicy.allows(sprite.probeActive, ProbePolicy.Action.DISPLACING)) {
                        // Keep the in-place turn, but discard its now-illegal
                        // movement continuation while the edge pose is active.
                        deferCandidate("edge_probe_blocked_move")
                        enterIdle(sprite, st, cats)
                    } else {
                        if (!startMove(sprite, st, pending)) {
                            deferCandidate("move_start_failed_after_turn")
                            enterIdle(sprite, st, cats)
                        }
                    }
                }
            }
            PetState.ACTS -> {
                if (st.elapsed >= st.duration) {
                    completeCandidate()
                    if (!startAnimationGap(sprite, st, cats)) rollNext(sprite, st, cats)
                }
            }
            PetState.CLICK -> {
                if (st.elapsed >= st.duration) enterIdle(sprite, st, cats)
            }
            else -> Unit
        }
    }

    // ------------------------------------------------------------------ roll

    private fun rollNext(sprite: Sprite, st: SpriteState, cats: Cats) {
        val readyPendingId = resourcePendingCandidates.entries.firstOrNull {
            library.isFrameDecoded(it.key, 0)
        }?.key
        val resumedPending = readyPendingId != null
        val candidate = if (readyPendingId != null) {
            resourcePendingCandidates.remove(readyPendingId)
        } else {
            candidateScheduler.next(System.currentTimeMillis())
        }
        if (candidate == null) {
            runningCandidateId = null
            enterIdle(sprite, st, cats)
            return
        }
        if (!resumedPending) {
            PetDiag.onCandidate("selected", candidate.id, candidate.originalCategory, candidate.executor.name)
        }
        if (!library.isFrameDecoded(candidate.id, 0)) {
            if (candidate.id in resourcePendingCandidates) {
                candidateScheduler.defer(candidate.id, "resource_decode_still_pending")
                enterIdle(sprite, st, cats)
                return
            }
            library.prefetch(candidate.id, 0)
            val status = library.frameDecodeStatus(candidate.id, 0)
            val reportedAttempts = reportedFrameFailureAttempts[candidate.id] ?: 0
            if (status?.state == "FAILED" && status.attempts > reportedAttempts) {
                reportedFrameFailureAttempts[candidate.id] = status.attempts
                val failure = candidateScheduler.recordFailure(candidate.id, System.currentTimeMillis())
                PetDiag.onCandidate("first_frame_failed", candidate.id, candidate.originalCategory, candidate.executor.name, "retryAt=${failure?.retryAtMs} ${status?.error}")
                candidateScheduler.defer(candidate.id, "first_frame_decode_failed")
            } else {
                PetDiag.onCandidate("waiting_for_first_frame", candidate.id, candidate.originalCategory, candidate.executor.name)
                if (status?.state == "FAILED") {
                    candidateScheduler.defer(candidate.id, "first_frame_retry_backoff")
                } else {
                    // The cycle draw is consumed once, but execution resumes as soon as
                    // its asynchronous first-frame decode completes; it need not wait
                    // for all 106 candidates to finish another cycle.
                    resourcePendingCandidates[candidate.id] = candidate
                }
            }
            runningCandidateId = null
            enterIdle(sprite, st, cats)
            return
        }
        val started = when (candidate.executor) {
            CandidateExecutor.IDLE -> {
                enterIdle(sprite, st, cats, forcedName = candidate.id)
                true
            }
            CandidateExecutor.TURN -> {
                val want = facingWant(sprite)
                if (candidate.id in cats.turns && want != null && want != sprite.facing) {
                    enterTurn(sprite, st, cats, forcedName = candidate.id)
                    true
                } else false
            }
            CandidateExecutor.MOVE -> {
                movePlanDeferredReason = if (noMove) "movement_disabled" else null
                !noMove && planMove(sprite, st, cats, forcedMoveName = candidate.id)
            }
            CandidateExecutor.ACTS,
            CandidateExecutor.CLICK_VISUAL,
            CandidateExecutor.DRAG_VISUAL -> {
                enterCandidateVisual(sprite, st, candidate.id)
                true
            }
        }
        if (started) {
            runningCandidateId = candidate.id
            runningCandidateFailed = false
            PetDiag.onCandidate("executor_started", candidate.id, candidate.originalCategory, candidate.executor.name)
        } else {
            val reason = if (candidate.executor == CandidateExecutor.MOVE) movePlanDeferredReason ?: "no_legal_move_plan" else "executor_precondition"
            candidateScheduler.defer(candidate.id, reason)
            PetDiag.onCandidate("deferred", candidate.id, candidate.originalCategory, candidate.executor.name, reason)
            runningCandidateId = null
            enterIdle(sprite, st, cats)
        }
    }

    // -------------------------------------------------------------- planning

    private fun planMove(sprite: Sprite, st: SpriteState, cats: Cats, forcedMoveName: String? = null): Boolean {
        if (!ProbePolicy.allows(sprite.probeActive, ProbePolicy.Action.DISPLACING)) {
            movePlanDeferredReason = "edge_probe_blocks_displacement"
            return false
        }
        val moves = cats.moves
        if (moves.isEmpty()) { movePlanDeferredReason = "move_pool_empty"; return false }
        val geo = bodyGeometry(sprite)
        val offX = geo[0]; val offY = geo[1]; val bw = geo[2]; val bh = geo[3]
        val reach = Movement.bodyReach(
            bounds.left.toDouble(), bounds.right.toDouble(),
            sprite.posX + offX, bw, margin,
        )
        val cx = reach.first
        val left = reach.second
        val right = reach.third
        val dirSign = Movement.chooseMoveDirection(cx, left, right, minDistance.toDouble(), rng)
            ?: run { movePlanDeferredReason = "no_legal_direction"; return false }
        val room = if (dirSign < 0) cx - left else right - cx
        val far = minOf(maxDistance.toDouble(), room)
        if (far < minDistance) { movePlanDeferredReason = "insufficient_screen_room"; return false }
        val farInt = far.toInt()
        val distanceRaw = if (farInt <= minDistance) minDistance.toDouble()
        else (minDistance + rng.nextInt(farInt - minDistance + 1)).toDouble()
        val name = forcedMoveName ?: pick(moves) ?: run { movePlanDeferredReason = "move_pool_empty"; return false }
        if (name !in moves) { movePlanDeferredReason = "executor_category_mismatch"; return false }
        val stride = (library.strideOf(name) ?: Catalog.MOVE_STRIDE_DEFAULT_PX).toDouble() * sprite.k
        val loopDuration = planDuration(name)
        if (loopDuration <= 0.0) { movePlanDeferredReason = "invalid_move_duration"; return false }
        val q = Movement.quantizeMove(distanceRaw, stride, room, loopDuration)
        val targetCx = cx + dirSign * q.distance
        val targetX = targetCx - bw / 2.0 - offX
        val targetY = Movement.wanderTargetY(
            sprite.posY + offY,
            bounds.top.toDouble(), bounds.bottom.toDouble(),
            bh, margin, rng,
        ) - offY
        val curve = library.curveOf(name)
        val facing = if (dirSign > 0) "right" else "left"
        val plan = MovePlan(
            anim = name,
            targetX = targetX,
            targetY = targetY,
            duration = q.duration,
            facing = facing,
            curve = curve,
            framesPerLoop = framesPerLoop(name, curve),
            loops = q.loops,
            loopDuration = loopDuration,
        )
        if (plan.facing != sprite.facing && cats.turns.isNotEmpty()) {
            val turn = pick(cats.turns) ?: return false
            if (!library.isFrameDecoded(turn, 0)) {
                movePlanDeferredReason = "turn_prerequisite_first_frame_pending"
                library.prefetch(turn, 0)
                return false
            }
            enterTurn(sprite, st, cats, forcedName = turn, pendingMove = plan)
            return true
        }
        return startMove(sprite, st, plan)
    }

    private fun framesPerLoop(name: String, curve: DoubleArray?): Int {
        val count = library.clip(name)?.frameCount ?: 0
        if (count > 0) return count
        return curve?.size ?: 0
    }

    private fun startMove(sprite: Sprite, st: SpriteState, plan: MovePlan): Boolean {
        bind(st, plan.anim)
        sprite.facing = plan.facing
        st.state = PetState.MOVE
        st.anim = plan.anim
        st.elapsed = 0.0
        st.duration = plan.duration
        st.moveTargetX = plan.targetX
        st.moveTargetY = plan.targetY
        st.moveStartX = sprite.posX
        st.moveStartY = sprite.posY
        st.pendingMove = null
        st.curve = plan.curve
        st.framesPerLoop = plan.framesPerLoop
        st.loops = plan.loops
        st.loopDuration = plan.loopDuration
        if (plan.duration <= 0.0) {
            sprite.posX = plan.targetX
            sprite.posY = plan.targetY
            sprite.velocityX = 0f
            sprite.velocityY = 0f
        } else if (plan.curve != null) {
            sprite.velocityX = 0f
            sprite.velocityY = 0f
        } else {
            sprite.velocityX = ((plan.targetX - sprite.posX) / plan.duration).toFloat()
            sprite.velocityY = ((plan.targetY - sprite.posY) / plan.duration).toFloat()
        }
        return true
    }

    /** Position for the current MOVE plan, interpolated exactly like the desktop. */
    fun movePosition(st: SpriteState, elapsed: Double): DoubleArray? {
        if (st.state != PetState.MOVE) return null
        val pos = Movement.positionAtTime(
            st.moveStartX, st.moveStartY, st.moveTargetX, st.moveTargetY,
            st.duration, elapsed, st.curve, st.framesPerLoop, st.loops, st.loopDuration,
        )
        return doubleArrayOf(pos.first, pos.second)
    }

    /** Convenience: position for the current MOVE plan using the live elapsed time. */
    fun movePosition(sprite: Sprite): DoubleArray? = movePosition(state, state.elapsed)

    // --------------------------------------------------------------- entries

    fun enterIdle(
        sprite: Sprite,
        st: SpriteState,
        cats: Cats = categories(),
        forcedName: String? = null,
    ) {
        st.state = PetState.IDLE
        st.pendingMove = null
        sprite.velocityX = 0f
        sprite.velocityY = 0f
        val name = forcedName ?: pick(cats.idles, st.anim)
        st.elapsed = 0.0
        st.anim = name
        st.duration = planDuration(name)
        if (name != null) bind(st, name)
    }

    fun enterTurn(
        sprite: Sprite,
        st: SpriteState,
        cats: Cats = categories(),
        forcedName: String? = null,
        pendingMove: MovePlan? = null,
    ) {
        val name = forcedName ?: pick(cats.turns, st.anim)
        if (name == null) { enterIdle(sprite, st, cats); return }
        st.state = PetState.TURN
        st.anim = name
        st.elapsed = 0.0
        st.duration = planDuration(name)
        st.pendingMove = pendingMove
        sprite.velocityX = 0f
        sprite.velocityY = 0f
        bind(st, name)
    }

    fun enterActs(sprite: Sprite, st: SpriteState, cats: Cats = categories()) {
        val name = pick(cats.acts, st.anim)
        if (name == null) { enterIdle(sprite, st, cats); return }
        st.state = PetState.ACTS
        st.pendingMove = null
        sprite.velocityX = 0f
        sprite.velocityY = 0f
        st.elapsed = 0.0
        st.anim = name
        st.duration = planDuration(name)
        bind(st, name)
    }

    fun playOnce(sprite: Sprite, name: String, asActs: Boolean = true) {
        interruptCandidate("manual_play_once")
        val st = state
        val cats = categories()
        st.state = if (asActs) PetState.ACTS else PetState.CLICK
        st.anim = name
        st.elapsed = 0.0
        st.duration = planDuration(name)
        st.pendingMove = null
        cancelGap(st)
        sprite.velocityX = 0f
        sprite.velocityY = 0f
        bind(st, name)
        if (st.duration <= 0.0) enterIdle(sprite, st, cats)
    }

    private fun enterCandidateVisual(sprite: Sprite, st: SpriteState, name: String) {
        st.state = PetState.ACTS
        st.pendingMove = null
        sprite.velocityX = 0f
        sprite.velocityY = 0f
        st.elapsed = 0.0
        st.anim = name
        st.duration = planDuration(name)
        cancelGap(st)
        bind(st, name)
    }

    private fun completeCandidate() {
        runningCandidateId?.let { id ->
            if (!runningCandidateFailed) candidateScheduler.recordSuccess(id)
            PetDiag.onCandidate(
                if (runningCandidateFailed) "state_clock_completed_with_decode_error" else "state_clock_completed",
                id, library.clip(id)?.category ?: "?", candidateSchedulerCandidateExecutor(id),
            )
        }
        runningCandidateId = null
        runningCandidateFailed = false
    }

    private fun deferCandidate(reason: String) {
        runningCandidateId?.let {
            candidateScheduler.defer(it, reason)
            PetDiag.onCandidate("deferred", it, library.clip(it)?.category ?: "?", candidateSchedulerCandidateExecutor(it), reason)
        }
        runningCandidateId = null
        runningCandidateFailed = false
    }

    private fun interruptCandidate(reason: String) {
        runningCandidateId?.let {
            candidateScheduler.defer(it, reason)
            PetDiag.onCandidate("interrupted", it, library.clip(it)?.category ?: "?", candidateSchedulerCandidateExecutor(it), reason)
        }
        runningCandidateId = null
        runningCandidateFailed = false
    }

    private fun candidateSchedulerCandidateExecutor(id: String): String =
        candidateScheduler.candidate(id)?.executor?.name ?: "?"

    // ------------------------------------------------------------------ gap

    private fun startAnimationGap(sprite: Sprite, st: SpriteState, cats: Cats): Boolean {
        if (animationGapSeconds <= 0.0) return false
        if (gapPool(cats).isEmpty()) return false
        st.gapRemaining = animationGapSeconds
        playAnimationGapStep(sprite, st, cats)
        return true
    }

    private fun playAnimationGapStep(sprite: Sprite, st: SpriteState, cats: Cats) {
        val name = pick(gapPool(cats), st.anim)
        if (name == null) { enterIdle(sprite, st, cats); return }
        if (name in cats.turns) {
            val want = facingWant(sprite)
            if (cats.idles.isEmpty() || want == null || want == sprite.facing) {
                enterIdle(sprite, st, cats)
                return
            }
            enterTurn(sprite, st, cats, forcedName = name)
            return
        }
        enterIdle(sprite, st, cats, forcedName = name)
    }

    // --------------------------------------------------------------- facing

    fun facingWant(sprite: Sprite): String? {
        val geo = bodyGeometry(sprite)
        val reach = Movement.bodyReach(
            bounds.left.toDouble(), bounds.right.toDouble(),
            sprite.posX + geo[0], geo[2], margin,
        )
        return Movement.inwardFacing(reach.first, reach.second, reach.third)
    }

    // --------------------------------------------------------------- ground

    fun feetY(sprite: Sprite): Double = sprite.posY + Catalog.FEET_Y * sprite.k
    fun headTopY(sprite: Sprite): Double = sprite.posY + Catalog.BODY_BOX[1] * sprite.k
    fun bodyLeft(sprite: Sprite): Double = sprite.posX + Catalog.BODY_BOX[0] * sprite.k
    fun bodyRight(sprite: Sprite): Double = sprite.posX + Catalog.BODY_BOX[2] * sprite.k
}
