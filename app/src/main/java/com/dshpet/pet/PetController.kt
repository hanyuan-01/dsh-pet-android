package com.dshpet.pet

import android.graphics.RectF
import com.dshpet.core.BehaviorController
import com.dshpet.core.Catalog
import com.dshpet.core.ClipLibrary
import com.dshpet.core.ClipLibrary.Clip
import com.dshpet.core.Interaction
import com.dshpet.core.PetConfig
import com.dshpet.core.PetDiag
import com.dshpet.core.Physics
import com.dshpet.core.PhysicsRuntime
import com.dshpet.core.PetState
import com.dshpet.core.Sprite
import kotlin.math.hypot

/**
 * Ties the sprite, the behaviour state machine and the drag physics together and
 * produces the frame that the overlay should display.
 *
 * ## Stage coordinates
 * `sprite.posX/posY` address the origin of the 640x360 **desktop canvas** in
 * device pixels — the "stage". Each clip is stored cropped to its own alpha
 * bbox, so the visible rectangle for the current clip is
 * `stage + (clip.x, clip.y) * k`. Switching clips therefore never moves the
 * character: the stage stays put and only the window rectangle changes.
 *
 * Movement limits follow the desktop exactly — [BehaviorController.bodyReach]
 * keeps the BODY box on screen while props (fireworks, the whale, snow) are free
 * to hang off the edge, because they live inside the canvas, not the window.
 */
class PetController(
    private val library: ClipLibrary,
    private val config: PetConfig,
) {

    val sprite = Sprite()
    val physics = PhysicsRuntime()

    private val behavior = BehaviorController(library, RectF(0f, 0f, 1080f, 1920f))

    /** Screen bounds in px (full display). */
    private var screenW = 1080
    private var screenH = 1920

    /** Screen size, for adapters that clamp the body box. */
    val screenWidth: Double get() = screenW.toDouble()
    val screenHeight: Double get() = screenH.toDouble()

    @Volatile var paused = false
    @Volatile var probeActive = false
        set(v) {
            field = v
            sprite.probeActive = v
        }

    private var lastFrameMs = 0L
    private val diagnosticId = "pet-${Integer.toHexString(System.identityHashCode(this))}"
    private var lastRenderedClipId: String? = null
    private var lastRenderedBitmap: android.graphics.Bitmap? = null

    init {
        sprite.scale = config.scale.toDouble()
        sprite.playbackSpeed = config.playbackSpeed
        behavior.playbackSpeed = config.playbackSpeed.toDouble()
        // The throw cap has to match the stored strength from the very first
        // frame: PhysicsRuntime defaults to MAX_THROW_SPEED (6000), but the
        // desktop default strength is `standard` = 4800. Without this a pet
        // created outside the service's reload path threw 25% too hard.
        physics.throwCap = Physics.throwSpeedCap(config.throwStrength)
        applyBounds()
    }

    // ------------------------------------------------------------ geometry

    fun setScreen(w: Int, h: Int) {
        screenW = w
        screenH = h
        applyBounds()
    }

    fun setScale(scale: Float) {
        // Keep the visible body centre fixed while the stage/crop dimensions
        // change. Bounds below may clamp it only when the new size no longer
        // fits at its old location (for example when enlarged beside an edge).
        val bodyCenterX = sprite.posX +
            (Catalog.BODY_BOX[0] + Catalog.BODY_BOX[2]) / 2.0 * sprite.k
        val bodyCenterY = sprite.posY +
            (Catalog.BODY_BOX[1] + Catalog.BODY_BOX[3]) / 2.0 * sprite.k
        sprite.scale = scale.toDouble()
        applyBounds()
        sprite.posX = (bodyCenterX -
            (Catalog.BODY_BOX[0] + Catalog.BODY_BOX[2]) / 2.0 * sprite.k)
            .coerceIn(stageMinX(), stageMaxX())
        sprite.posY = (bodyCenterY -
            (Catalog.BODY_BOX[1] + Catalog.BODY_BOX[3]) / 2.0 * sprite.k)
            .coerceIn(stageMinY(), stageMaxY())
        behavior.syncAfterResize(sprite)
    }

    /**
     * Desktop `throw_speed_cap(throw_strength)`: gentle 3600, standard 4800,
     * strong 7200, crazy 9000 (from `pet.physics.THROW_STRENGTH_CAPS`).
     *
     * The old mapping here was 2200/3400/4600/6000 — invented numbers, not the
     * desktop's. Every strength was weaker than the desktop and the two
     * strongest collapsed onto the same cap.
     */
    fun setThrowStrength(name: String) {
        physics.throwCap = Physics.throwSpeedCap(name)
    }

    fun setPlaybackSpeed(speed: Float) {
        config.playbackSpeed = speed
        restorePlaybackSpeed()
    }

    fun restorePlaybackSpeed(force: Boolean = false) {
        behavior.playbackSpeed = config.playbackSpeed.toDouble()
        if (force || sprite.interactionState != Interaction.THROWN) {
            sprite.playbackSpeed = config.playbackSpeed
        }
    }

    /** canvas px -> device px for the current pet scale. */
    fun k(): Double = sprite.k

    /** Stage size in device px (the whole 640x360 desktop canvas). */
    private fun stageW(): Double = Catalog.SRC_W * sprite.k
    private fun stageH(): Double = Catalog.SRC_H * sprite.k

    private fun applyBounds() {
        // Keep both animation clocks aligned with persisted settings whenever a
        // controller is created or resized; first-clip durations are planned
        // from BehaviorController.playbackSpeed before any config reload runs.
        sprite.playbackSpeed = config.playbackSpeed
        behavior.playbackSpeed = config.playbackSpeed.toDouble()
        sprite.applyScale(sprite.scale)
        behavior.bounds = RectF(0f, 0f, screenW.toFloat(), screenH.toFloat())
        // desktop movement limits are in 640x360 canvas px; rescale to device px
        val k = sprite.k
        behavior.margin = Catalog.MOVE_MARGIN * k
        behavior.minDistance = (Catalog.MOVE_MIN_PX * k).toInt().coerceAtLeast(8)
        behavior.maxDistance = (Catalog.MOVE_MAX_PX * k).toInt().coerceAtLeast(24)
        behavior.noMove = config.noMove
        behavior.animationGapSeconds = config.animationGapSeconds.toDouble()
        // keep the BODY inside after a resize (desktop clamps the same way)
        sprite.posX = sprite.posX.coerceIn(stageMinX(), stageMaxX())
        sprite.posY = sprite.posY.coerceIn(stageMinY(), stageMaxY())
        behavior.syncAfterResize(sprite)
    }

    /** Stage-x range that keeps the body box fully on screen. */
    fun stageMinX(): Double = -Catalog.BODY_BOX[0] * sprite.k
    fun stageMaxX(): Double = screenW - Catalog.BODY_BOX[2] * sprite.k
    fun stageMinY(): Double = -Catalog.BODY_BOX[1] * sprite.k
    fun stageMaxY(): Double = screenH - Catalog.BODY_BOX[3] * sprite.k

    /** Visible body rectangle in screen px. */
    fun bodyLeft(): Double = sprite.posX + Catalog.BODY_BOX[0] * sprite.k
    fun bodyRight(): Double = sprite.posX + Catalog.BODY_BOX[2] * sprite.k
    fun bodyWidth(): Double = (Catalog.BODY_BOX[2] - Catalog.BODY_BOX[0]) * sprite.k
    fun bodyHeight(): Double = (Catalog.BODY_BOX[3] - Catalog.BODY_BOX[1]) * sprite.k
    fun bodyCenterY(): Double = sprite.posY + (Catalog.BODY_BOX[1] + Catalog.BODY_BOX[3]) / 2.0 * sprite.k

    /**
     * Overlay window rect for the CURRENT clip, in screen px: x, y, w, h.
     * Falls back to the whole stage when the clip is unknown.
     */
    fun windowRect(): IntArray {
        val clip = currentClip()
        val k = sprite.k
        if (clip == null) {
            return intArrayOf(
                sprite.posX.toInt(), sprite.posY.toInt(),
                stageW().toInt().coerceAtLeast(1), stageH().toInt().coerceAtLeast(1),
            )
        }
        val x = sprite.posX + clip.x * k
        val y = sprite.posY + clip.y * k
        val w = clip.w * k
        val h = clip.h * k
        return intArrayOf(x.toInt(), y.toInt(), w.toInt().coerceAtLeast(1), h.toInt().coerceAtLeast(1))
    }

    /** Rotation / mirror pivot (body centre) in window-local px. */
    fun pivotInWindow(rect: IntArray): FloatArray {
        val k = sprite.k
        val cx = (Catalog.BODY_BOX[0] + Catalog.BODY_BOX[2]) / 2.0 * k
        val cy = (Catalog.BODY_BOX[1] + Catalog.BODY_BOX[3]) / 2.0 * k
        return floatArrayOf(
            (sprite.posX + cx - rect[0]).toFloat(),
            (sprite.posY + cy - rect[1]).toFloat(),
        )
    }

    private fun currentClip(): Clip? {
        val id = behavior.animOf() ?: return null
        return library.clip(id)
    }

    /** Identity of the visible window rectangle, used to detect clip switches. */
    fun clipId(): String? = behavior.animOf()

    /** Places the pet at a remembered or default position. */
    fun restorePosition() {
        val sx = config.lastX
        val sy = config.lastY
        if (sx >= 0 && sy >= 0 && sx < 100000 && sy < 100000) {
            sprite.posX = sx.toDouble().coerceIn(stageMinX(), stageMaxX())
            sprite.posY = sy.toDouble().coerceIn(stageMinY(), stageMaxY())
        } else {
            sprite.posX = (stageMaxX() - Catalog.CORNER_MARGIN * sprite.k).coerceAtLeast(stageMinX())
            sprite.posY = stageMaxY()
        }
    }

    fun savePosition() {
        config.lastX = sprite.posX.toInt()
        config.lastY = sprite.posY.toInt()
    }

    // ------------------------------------------------------------- driving

    fun start(nowMs: Long) {
        lastFrameMs = nowMs
        behavior.startIdle(sprite)
    }

    fun noteVisible(nowMs: Long) {
        val id = behavior.animOf()
        PetDiag.onClipChanged(diagnosticId, id, library.clip(id)?.category, nowMs)
    }

    fun noteRemoved(nowMs: Long) {
        PetDiag.onPetRemoved(diagnosticId, nowMs)
    }

    /** Advances simulation. Returns true when the rendered frame changed. */
    fun advance(nowMs: Long): Boolean {
        if (paused) {
            lastFrameMs = nowMs
            return false
        }
        var dtMs = nowMs - lastFrameMs
        lastFrameMs = nowMs
        if (dtMs <= 0L) return false
        // clamp so a stalled process does not teleport the pet across the screen
        if (dtMs > 64L) dtMs = 64L
        val dt = dtMs / 1000.0

        val prevFrame = sprite.frameIndex
        val prevAnim = behavior.animOf()
        val prevState = behavior.petState()
        val prevBindingVersion = behavior.bindingVersion()
        if (sprite.interactionState != Interaction.NORMAL) {
            stepInteraction(dt)
        } else {
            behavior.tick(sprite, dt)
            val animationStarted = behavior.bindingVersion() != prevBindingVersion
            if (animationStarted) sprite.playbackSpeed = config.playbackSpeed
            stepMoveInterpolation(dt)
            if (!animationStarted) stepFrame(dtMs.toDouble())
        }
        // Desktop `_effects_on_click_anim_finished`: the armed golden-spin turn
        // starts when the CLICK clip ends, never on top of it. Only the natural
        // end (CLICK -> IDLE) counts: a click interrupted by a drag must not
        // leave a spin armed that then fires in the middle of the drag.
        if (prevState == PetState.CLICK && behavior.petState() == PetState.IDLE) {
            onClickClipFinished?.invoke()
        }
        // One line per actual clip change is the only way to answer "what did it
        // play for the last ten minutes" after the fact.
        val animNow = behavior.animOf()
        val animationStarted = behavior.bindingVersion() != prevBindingVersion
        if (animationStarted) {
            sprite.frameIndex = 0
            sprite.frameAccumulator = 0.0
        }
        if (animNow != prevAnim) {
            PetDiag.onClipChanged(diagnosticId, animNow, library.clip(animNow)?.category, nowMs)
            if (lastRenderedClipId != animNow) {
                lastRenderedClipId = null
                lastRenderedBitmap = null
            }
        }
        prefetch()
        return sprite.frameIndex != prevFrame || animNow != prevAnim || behavior.petState() != prevState
    }

    private fun stepInteraction(dt: Double) {
        if (sprite.interactionState == Interaction.DRAG) {
            val p = physics.dragStep(sprite.posX, sprite.posY, dt)
            // rubber-band slightly past the body limits, exactly like the desktop
            sprite.posX = p[0].coerceIn(stageMinX() - bodyWidth(), stageMaxX() + bodyWidth())
            sprite.posY = p[1].coerceIn(stageMinY() - bodyHeight(), stageMaxY() + bodyHeight())
            stepFrame(dt * 1000.0)
        } else if (sprite.interactionState == Interaction.THROWN) {
            val p = physics.flightStep(
                sprite.posX, sprite.posY, dt,
                stageMinX(), stageMinY(), stageMaxX(), stageMaxY(),
            )
            sprite.posX = p[0]
            sprite.posY = p[1]
            sprite.playbackSpeed = Physics.flightAnimSpeed(physics.speed()).toFloat()
            stepFrame(dt * 1000.0)
            if (!physics.flying) {
                sprite.playbackSpeed = config.playbackSpeed
                onFlightEnded()
            }
        }
    }

    private fun stepMoveInterpolation(dt: Double) {
        if (behavior.petState() != PetState.MOVE) return
        val target = behavior.movePosition(sprite)
        if (target != null) {
            sprite.posX = target[0]
            sprite.posY = target[1]
        }
    }

    private fun stepFrame(dtMs: Double) {
        val clip = currentClip() ?: return
        val speed = sprite.playbackSpeed.toDouble()
        sprite.frameAccumulator += dtMs * speed
        val frameMs = Catalog.FRAME_MS.toDouble()
        if (sprite.frameAccumulator >= frameMs) {
            val steps = (sprite.frameAccumulator / frameMs).toInt()
            sprite.frameAccumulator -= steps * frameMs
            sprite.frameIndex = (sprite.frameIndex + steps) % clip.frameCount.coerceAtLeast(1)
        }
    }

    private fun onFlightEnded() {
        physics.stopFlight()
        sprite.interactionState = Interaction.NORMAL
        sprite.playbackSpeed = config.playbackSpeed
        behavior.onLanded(sprite)
        sprite.frameIndex = 0
        sprite.frameAccumulator = 0.0
        savePosition()
    }

    // ------------------------------------------------------- interactions

    fun onDragStart() {
        if (sprite.interactionState != Interaction.NORMAL) return
        sprite.playbackSpeed = config.playbackSpeed
        physics.startDrag(sprite.posX, sprite.posY, nowSec())
        sprite.interactionState = Interaction.DRAG
        behavior.enterDrag(sprite, behavior.stateOf())
        sprite.frameIndex = 0
        sprite.frameAccumulator = 0.0
        PetDiag.onPhysics("drag_start", "at=${sprite.posX.toInt()},${sprite.posY.toInt()} physics=${config.dragPhysics}")
    }

    fun onDragMove(x: Double, y: Double) {
        if (sprite.interactionState != Interaction.DRAG) return
        physics.updateDrag(x, y, nowSec())
    }

    fun onDragEnd() {
        if (sprite.interactionState != Interaction.DRAG) return
        val v = physics.endDrag(nowSec())
        val speed = hypot(v[0], v[1])
        PetDiag.onPhysics(
            "drag_end",
            "v=${"%.0f".format(speed)}px/s dead_zone=${Physics.DEAD_ZONE_SPEED.toInt()} cap=${physics.throwCap.toInt()} flying=${physics.flying}",
        )
        if (physics.flying && config.dragPhysics) {
            sprite.interactionState = Interaction.THROWN
            behavior.enterThrown(sprite)
            sprite.frameIndex = 0
            sprite.frameAccumulator = 0.0
            PetDiag.onPhysics("throw", "v=${"%.0f".format(speed)}")
        } else {
            physics.cancel()
            sprite.interactionState = Interaction.NORMAL
            behavior.onDragReleased(sprite)
            savePosition()
        }
    }

    fun onClick(): Boolean {
        if (sprite.interactionState != Interaction.NORMAL) return false
        sprite.playbackSpeed = config.playbackSpeed
        val ok = behavior.onSpriteClicked(sprite)
        if (ok) {
            sprite.frameIndex = 0
            sprite.frameAccumulator = 0.0
        }
        return ok
    }

    fun cancelAutomaticAnimation(reason: String) {
        if (behavior.cancelAutomaticCandidate(sprite, reason)) {
            sprite.frameIndex = 0
            sprite.frameAccumulator = 0.0
        }
    }

    /**
     * Desktop `_effects_route_click_golden_spin` reads `self.clicks` to decide
     * between direct spin and the armed path: a character with no click clips
     * must spin immediately, because there is no clip to wait for.
     */
    fun clickPoolEmpty(): Boolean = library.clicks().isEmpty()

    /** Invoked when a CLICK clip finishes; wired to the armed golden spin. */
    var onClickClipFinished: (() -> Unit)? = null

    /**
     * Plays a clip by NAME (the desktop's `switch_clip(name)` / `trigger_move(name)`).
     * Accepts an id too, so callers holding either form work.
     */
    fun playOnce(clipId: String) {
        if (sprite.interactionState != Interaction.NORMAL) return
        sprite.playbackSpeed = config.playbackSpeed
        val id = if (library.clip(clipId) != null) clipId
                 else library.clipByName(clipId)?.id ?: return
        behavior.playOnce(sprite, id, asActs = true)
        sprite.frameIndex = 0
        sprite.frameAccumulator = 0.0
    }

    /** True while the current clip still has frames left after [frameIndex]. */
    fun isLastFrame(): Boolean {
        val clip = currentClip() ?: return true
        return sprite.frameIndex >= clip.frameCount - 1
    }

    /**
     * Scheduler sampling hook for verification.
     *
     * Plays a random action through the SAME path the idle timer uses
     * ([com.dshpet.core.BehaviorController.enterActs]), so what we measure is the
     * production choice — not a reimplementation of it. Returns the chosen clip
     * id, or null when the pool is empty.
     */
    fun pickRandomActionForTest(): String? {
        val st = behavior.stateOf()
        behavior.enterActs(sprite, st)
        sprite.frameIndex = 0
        sprite.frameAccumulator = 0.0
        return behavior.animOf()
    }

    fun sayLater(ms: Long) = ms

    /** Convenience for bubble anchoring: the head area of the sprite. */
    fun headAnchorX(): Int {
        val k = sprite.k
        val headL = sprite.posX + Catalog.HEAD_BOX[0] * k
        val headR = sprite.posX + Catalog.HEAD_BOX[2] * k
        return (headL + (headR - headL) / 2).toInt()
    }

    fun headAnchorY(): Int = (sprite.posY + Catalog.HEAD_BOX[1] * sprite.k).toInt()

    // ------------------------------------------------------------ reading

    fun currentClipId(): String? = behavior.animOf()
    fun state(): PetState = behavior.petState()
    fun facingLeft(): Boolean = sprite.facing == "left"
    fun isMirroring(): Boolean = sprite.facing == "left"

    fun currentBitmap(): android.graphics.Bitmap? {
        val id = behavior.animOf() ?: return null
        val bitmap = library.frameForRender(id, sprite.frameIndex)
        if (bitmap != null) {
            lastRenderedClipId = id
            lastRenderedBitmap = bitmap
            return bitmap
        }
        val status = library.frameDecodeStatus(id, sprite.frameIndex)
        if (status?.state == "FAILED") {
            behavior.recordCandidateResourceFailure(id, sprite.frameIndex, status.error ?: "decode failed")
        }
        // Hold the previous decoded frame from this same clip during a cache
        // miss; never block the UI thread to decode or flash the pet invisible.
        return lastRenderedBitmap.takeIf { lastRenderedClipId == id }
    }

    fun prefetch() {
        val clip = currentClip() ?: return
        val next = (sprite.frameIndex + 1) % clip.frameCount.coerceAtLeast(1)
        library.prefetch(clip.id, next)
    }

    private fun nowSec(): Double = System.nanoTime() / 1_000_000_000.0

    // ---------------------------------------------------------- collision

    /**
     * Whether the collision world should see this pet at all.
     *
     * A pet whose window is detached is still alive (its controller keeps
     * ticking), but it is not on screen — leaving it in the snapshot would let an
     * invisible body shove the visible ones.
     */
    fun collisionVisible(): Boolean = windowAttached && !paused

    /** Set by the service when the overlay window is attached / detached. */
    @Volatile
    var windowAttached: Boolean = false

    /** Moves the STAGE origin; the collision body offset is applied by the caller. */
    fun moveStageTo(x: Double, y: Double) {
        sprite.posX = x
        sprite.posY = y
    }

    /**
     * Applies a collision impulse.
     *
     * The impulse arrives as a velocity in body px/s, which is the same unit the
     * throw physics uses, so a hit simply becomes the new flight velocity.
     *
     * The branch on [PhysicsRuntime.flying] — not on the interaction state — is
     * load-bearing. The world flips the body to THROWN *before* it writes the
     * velocity, so keying off the state here would route a freshly-hit walking pet
     * into `setFlightVelocity`, which only updates an in-progress flight and would
     * drop the impulse entirely: the pet would flip to THROWN, never move, and
     * settle back the next tick as if nothing had hit it.
     */
    fun applyCollisionVelocity(vx: Double, vy: Double) {
        if (sprite.interactionState == Interaction.DRAG) return // infinite mass, never moved
        if (physics.flying) {
            physics.setFlightVelocity(vx, vy)
            return
        }
        if (kotlin.math.hypot(vx, vy) > Physics.REST_VX) {
            physics.startFlight(vx, vy)
            enterThrownByCollision()
        }
    }

    /**
     * Switches to THROWN because another pet or the island hit it.
     *
     * Mirrors the desktop `_apply_results`: the state flips, the clip restarts
     * from frame 0 so the tumble plays from the beginning, and the behaviour
     * machine is told so it stops trying to run idle/move logic underneath.
     */
    fun enterThrownByCollision() {
        if (sprite.interactionState == Interaction.THROWN) return
        if (sprite.interactionState == Interaction.DRAG) return
        sprite.interactionState = Interaction.THROWN
        behavior.enterThrown(sprite)
        sprite.frameIndex = 0
        sprite.frameAccumulator = 0.0
    }

    /**
     * Releases a thrown pet that came to rest on the island.
     *
     * Without this the pet stays THROWN forever after landing on the island: the
     * throw physics only knows the screen floor, so its own at-rest test never
     * fires, the behaviour machine never rebinds, and the clip freezes on its last
     * frame. The desktop hit exactly this ("碰撞后画面卡住不动").
     */
    fun settleFromSupport() {
        onFlightEnded()
    }
}
