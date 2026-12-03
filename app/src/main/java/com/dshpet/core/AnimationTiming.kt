package com.dshpet.core

/** Pure clip-duration scaling so a configured rate stays testable off-device. */
object AnimationTiming {
    fun atPlaybackSpeed(naturalDuration: Double, speed: Double): Double {
        if (naturalDuration <= 0.0) return naturalDuration
        val safeSpeed = if (speed.isFinite() && speed > 0.0) speed else 1.0
        return naturalDuration / safeSpeed
    }
}
