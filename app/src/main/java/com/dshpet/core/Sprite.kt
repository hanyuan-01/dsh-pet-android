package com.dshpet.core

/**
 * Mutable runtime state of the on-screen pet.
 *
 * `posX/posY` are the screen position of the sprite stage's top-left corner.
 * The stage is the whole desktop 640x360 canvas scaled by
 * [k] = [Catalog.SRC_SCALE] * [scale], so one pair of coordinates is valid for
 * every clip: switching from `待机呼吸休闲` to `放烟花` cannot shift the pet.
 */
class Sprite(
    @Volatile var posX: Double = 0.0,
    @Volatile var posY: Double = 0.0,
    @Volatile var scale: Double = Catalog.DEFAULT_SCALE,
) {
    @Volatile var facing: String = "right"
    @Volatile var velocityX: Float = 0f
    @Volatile var velocityY: Float = 0f
    @Volatile var interactionState: String = Interaction.NORMAL
    @Volatile var playbackSpeed: Float = 1f
    @Volatile var probeActive: Boolean = false

    /** Current frame index inside the bound clip (advanced by the controller). */
    @Volatile var frameIndex: Int = 0
    @Volatile var frameAccumulator: Double = 0.0

    /** Desktop canvas -> device pixels. */
    @Volatile var k: Double = Catalog.SRC_SCALE * Catalog.DEFAULT_SCALE

    /** Stage size in device px (the whole 640x360 canvas at [k]). */
    var canvasW: Double = Catalog.SRC_W * Catalog.SRC_SCALE * Catalog.DEFAULT_SCALE
    var canvasH: Double = Catalog.SRC_H * Catalog.SRC_SCALE * Catalog.DEFAULT_SCALE

    fun setPosition(x: Double, y: Double) { posX = x; posY = y }

    fun applyScale(s: Double) {
        scale = s
        k = Catalog.SRC_SCALE * s
        canvasW = Catalog.SRC_W * k
        canvasH = Catalog.SRC_H * k
    }

    /** Desktop canvas coordinate -> device px offset from the stage origin. */
    fun cx(x: Double): Double = x * k
    fun cy(y: Double): Double = y * k
}
