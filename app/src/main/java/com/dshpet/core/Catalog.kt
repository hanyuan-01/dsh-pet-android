package com.dshpet.core

/**
 * Constants ported from `pet.catalog`, kept in DESKTOP CANVAS coordinates.
 *
 * The desktop draws a 640x360 canvas and places the character by body/head boxes
 * expressed in those units. Our shipped frames are cropped per clip and stored
 * at [SRC_SCALE], so the runtime converts canvas units to device pixels with
 * `SRC_SCALE * petScale` (see [Sprite.k]) and the view re-projects each frame
 * onto the canvas using the crop origin recorded in `clips.json`.
 */
object Catalog {
    // ---- desktop canvas (authoritative source coordinates) --------------
    const val SRC_W = 640
    const val SRC_H = 360

    /** Frame assets are stored at this factor of the desktop canvas. */
    const val SRC_SCALE = 0.8

    const val FPS = 24
    const val FRAME_MS = 1000.0 / FPS

    // ---- behaviour probabilities (verbatim from pet.catalog) ------------
    const val P_IDLE = 0.3
    const val P_TURN = 0.4
    const val P_ACTS = 0.8

    // ---- movement limits (desktop canvas px; scaled at runtime) ---------
    const val MOVE_MIN_PX = 60
    const val MOVE_MAX_PX = 240
    const val MOVE_MARGIN = 20
    const val MOVE_STRIDE_DEFAULT_PX = 120

    const val DRAG_THRESHOLD = 5
    const val CORNER_MARGIN = 24
    const val HEAD_FALLBACK_RATIO = 0.45

    /**
     * Default on-screen scale: a multiplier over the 512x288 stored canvas.
     * At 1.14 the character stands about as large as it did in v1.0.0 while the
     * whole 640x360 stage (props, fireworks, the whale) stays reachable.
     */
    const val DEFAULT_SCALE = 1.14
    val SCALE_STEPS = listOf(0.85, 1.14, 1.45, 1.8)

    const val DEFAULT_CHARACTER = "shenshen"

    // ---- geometry, in DESKTOP CANVAS coordinates ------------------------
    /** body_box (212,60,428,330) from the source canvas. */
    val BODY_BOX = intArrayOf(212, 60, 428, 330)

    /** head_box (185,60,436,195) from the source canvas. */
    val HEAD_BOX = intArrayOf(185, 60, 436, 195)

    /** Feet sit at body_box bottom. */
    const val FEET_Y = 330
}

/** Behaviour states — mirrors the Python STATE_* globals. */
enum class PetState { IDLE, TURN, MOVE, CLICK, ACTS, DRAG, THROWN }

/** Interaction states set by the physics/touch layer. */
object Interaction {
    const val NORMAL = "normal"
    const val DRAG = "drag"
    const val THROWN = "thrown"
}
