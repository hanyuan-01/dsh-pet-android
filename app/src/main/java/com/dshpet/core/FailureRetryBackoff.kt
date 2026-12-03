package com.dshpet.core

/** Bounded delays shared by scheduler candidates and individual frame decodes. */
object FailureRetryBackoff {
    fun delayMs(failureCount: Int): Long = when {
        failureCount <= 1 -> 5_000L
        failureCount == 2 -> 30_000L
        else -> 300_000L
    }
}
