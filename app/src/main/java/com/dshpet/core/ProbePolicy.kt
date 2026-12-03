package com.dshpet.core

/** EdgeProbe constrains displacement while allowing in-place animation. */
object ProbePolicy {
    enum class Action { STATIONARY, DISPLACING }

    fun allows(probeActive: Boolean, action: Action): Boolean =
        !probeActive || action == Action.STATIONARY

    /** EdgeProbe cancellation only restores the saved pose position on request. */
    fun cancelPoseX(currentX: Double, savedX: Double?, restore: Boolean): Double =
        if (restore && savedX != null) savedX else currentX
}
