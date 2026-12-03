package com.dshpet.pet

import com.dshpet.core.Catalog
import com.dshpet.core.CollisionBody
import com.dshpet.core.CollisionMath
import com.dshpet.core.Interaction
import com.dshpet.core.PetConfig
import com.dshpet.core.Physics
import com.dshpet.core.SpriteCollisionWorld
import kotlin.math.hypot

/**
 * Binds one [PetController] to the shared [SpriteCollisionWorld].
 *
 * The desktop world owned the sprites directly, so `_member_from_sprite` could
 * read `sprite.pos`, `sprite.velocity`, `sprite.rect()` and write back through
 * `set_pos` / `set_velocity`. On Android the sprite is a field of a controller
 * that also owns the behaviour machine, the clip library and the overlay window,
 * and its coordinates are split in two:
 *
 * - `posX/posY` are the STAGE origin (the 640x360 art canvas scaled by `k`),
 * - the collision body is the `BODY_BOX` sub-rectangle of that stage.
 *
 * The world only ever sees body coordinates — its numbers (the 300 px/s hit
 * floor, the 44 px island capsule, the 2.5 px support gap) are all body-scale —
 * so this adapter converts in both directions and keeps the stage offset here.
 */
class PetCollisionBody(
    private val controller: PetController,
    private val config: PetConfig,
) : CollisionBody {

    /**
     * Stable per-process identity.
     *
     * The desktop used `id(sprite)` (object identity). Android has no such
     * primitive, but the controller instance lives exactly as long as the pet, so
     * its identity hash is the closest equivalent: constant while the pet exists
     * and distinct from every other live pet.
     */
    override val collisionId: String =
        "pet-" + Integer.toHexString(System.identityHashCode(controller))

    private val sprite get() = controller.sprite

    override val visible: Boolean get() = controller.collisionVisible()

    override val collisionEnabled: Boolean get() = config.collisionEnabled

    override val dragging: Boolean
        get() = controller.physics.dragging || sprite.interactionState == Interaction.DRAG

    override val probeActive: Boolean get() = controller.probeActive

    override val scale: Double get() = sprite.scale

    override val bodyLeft: Double get() = controller.bodyLeft()
    override val bodyTop: Double get() = sprite.posY + Catalog.BODY_BOX[1] * sprite.k
    override val bodyWidth: Double get() = controller.bodyWidth()
    override val bodyHeight: Double get() = controller.bodyHeight()

    /**
     * Interaction state, routed through the controller.
     *
     * The world flips a body to THROWN on a real hit and back to NORMAL when it
     * settles on the island. Writing the sprite field alone would leave the
     * behaviour machine on its old branch — the pet would look thrown while still
     * running idle logic — so both transitions go through the controller methods
     * that also rebind the machine and restart the clip.
     */
    override var interactionState: String
        get() = sprite.interactionState
        set(value) {
            when (value) {
                Interaction.THROWN -> controller.enterThrownByCollision()
                Interaction.NORMAL -> controller.settleFromSupport()
                else -> sprite.interactionState = value
            }
        }

    /**
     * Velocity, in body px/s — the unit the throw physics already uses.
     *
     * Read through the physics runtime rather than the sprite fields: while
     * flying, the runtime is the authority, and the sprite's own velocity fields
     * are a leftover of the old direct-write model.
     */
    override val velocityX: Double get() = controller.physics.velocity()[0]
    override val velocityY: Double get() = controller.physics.velocity()[1]

    override fun setVelocity(vx: Double, vy: Double) {
        controller.applyCollisionVelocity(vx, vy)
    }

    /** Deltas arrive in screen px, which is also the unit the stage lives in. */
    override fun translateBy(dx: Double, dy: Double) {
        controller.moveStageTo(sprite.posX + dx, sprite.posY + dy)
    }

    /** Pull the pet back inside the screen after it settles on the island. */
    override fun snapIntoView() {
        val k = sprite.k
        val minX = -Catalog.BODY_BOX[0] * k
        val maxX = controller.screenWidth - Catalog.BODY_BOX[2] * k
        val minY = -Catalog.BODY_BOX[1] * k
        val maxY = controller.screenHeight - Catalog.BODY_BOX[3] * k
        controller.moveStageTo(
            sprite.posX.coerceIn(minOf(minX, maxX), maxOf(minX, maxX)),
            sprite.posY.coerceIn(minOf(minY, maxY), maxOf(minY, maxY)),
        )
    }

    override fun resetPlaybackSpeed() {
        controller.restorePlaybackSpeed(force = true)
    }
}

/**
 * The dynamic-island card as a static collision member.
 *
 * Kept apart from the world so the registration rules stay readable: an island
 * whose geometry is unknown, hidden, or non-finite must leave NO wall behind. A
 * ghost wall is the worst failure mode here — pets would bounce off empty space
 * with no way for the user to see why.
 *
 * NOTE: the Android port has no island window yet (the desktop 4.4.0 dynamic
 * island is a desktop-only surface). This object is the seam the island UI will
 * call once it exists; until then nothing registers a static member and the
 * world simply solves pet-against-pet.
 */
object IslandCollision {

    /**
     * Registers the island, or removes the wall when it cannot be registered.
     *
     * Returns true when a wall is now present.
     */
    fun sync(
        world: SpriteCollisionWorld,
        enabled: Boolean,
        visible: Boolean,
        left: Double,
        top: Double,
        width: Double,
        height: Double,
        vx: Double = 0.0,
        vy: Double = 0.0,
    ): Boolean {
        val memberId = CollisionMath.ISLAND_MEMBER_ID
        if (!enabled || !visible ||
            !left.isFinite() || !top.isFinite() || !width.isFinite() || !height.isFinite() ||
            width <= 0.0 || height <= 0.0
        ) {
            world.removeStaticMember(memberId)
            return false
        }

        // Stadium chain, not the default three inscribed circles: a wide flat card
        // (400x80) leaves a pass-through gap in the middle with three circles, and
        // a pet walking into it would sink through the island.
        val circles = CollisionMath.capsuleCircles(
            left, top, width, height, SpriteCollisionWorld.ISLAND_CAPSULE_HEIGHT,
        )
        world.addStaticMember(
            memberId = memberId,
            left = left,
            top = top,
            width = width,
            height = height,
            circles = circles,
            vx = vx,
            vy = vy,
        )
        return true
    }

    fun clear(world: SpriteCollisionWorld) {
        world.removeStaticMember(CollisionMath.ISLAND_MEMBER_ID)
    }
}
