package com.dshpet.core

/** Compact, locale-stable label for the playback-speed menu bubble. */
object PlaybackSpeedLabel {
    fun format(speed: Float): String = speed.toString().removeSuffix(".0")
}
