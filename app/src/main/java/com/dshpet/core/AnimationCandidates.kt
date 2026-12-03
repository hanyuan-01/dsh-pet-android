package com.dshpet.core

import kotlin.random.Random

/** Runtime executor selected from the clip's immutable source category. */
enum class CandidateExecutor(val family: CandidateFamily) {
    IDLE(CandidateFamily.IDLE),
    TURN(CandidateFamily.TURN),
    ACTS(CandidateFamily.ACTS),
    MOVE(CandidateFamily.MOVE),
    CLICK_VISUAL(CandidateFamily.ACTS),
    DRAG_VISUAL(CandidateFamily.ACTS),
}

enum class CandidateFamily { IDLE, TURN, ACTS, MOVE }

data class AnimationCandidate(
    val id: String,
    val name: String,
    val originalCategory: String,
    val executor: CandidateExecutor,
    val automaticallyEligible: Boolean = true,
    val dedicatedTriggerPreserved: Boolean = true,
)

data class CandidateSource(val id: String, val name: String, val category: String)

/** The manifest stays authoritative: every loaded source clip gets one record. */
object AnimationCandidates {
    val expectedCategories = linkedMapOf(
        "random" to 89, "events" to 6, "click" to 5, "move" to 3,
        "idle" to 1, "turn" to 1, "drag" to 1,
    )

    fun register(sources: List<CandidateSource>): List<AnimationCandidate> =
        sources.map { source ->
            val executor = when (source.category) {
                "random", "events" -> CandidateExecutor.ACTS
                "click" -> CandidateExecutor.CLICK_VISUAL
                "drag" -> CandidateExecutor.DRAG_VISUAL
                "move" -> CandidateExecutor.MOVE
                "idle" -> CandidateExecutor.IDLE
                "turn" -> CandidateExecutor.TURN
                else -> error("Unsupported animation category '${source.category}' for ${source.id}")
            }
            AnimationCandidate(source.id, source.name, source.category, executor)
        }

    fun validate(candidates: List<AnimationCandidate>): List<String> {
        val errors = mutableListOf<String>()
        if (candidates.size != 106) errors += "expected 106 candidates, found ${candidates.size}"
        val duplicates = candidates.groupingBy { it.id }.eachCount().filterValues { it != 1 }.keys
        if (duplicates.isNotEmpty()) errors += "duplicate ids: ${duplicates.sorted().joinToString()}"
        val counts = candidates.groupingBy { it.originalCategory }.eachCount()
        if (counts != expectedCategories) errors += "category counts differ: $counts"
        if (candidates.any { !it.automaticallyEligible }) errors += "candidate excluded from automatic eligibility"
        if (candidates.any { !it.dedicatedTriggerPreserved }) errors += "dedicated trigger not preserved"
        for (c in candidates) {
            if (c.id.substringBefore('/') != c.originalCategory) {
                errors += "manifest category '${c.originalCategory}' differs from source asset path for ${c.id}"
            }
            val expected = runCatching { register(listOf(CandidateSource(c.id, c.name, c.originalCategory)).map { it }) }
                .getOrNull()?.singleOrNull()?.executor
            if (expected != c.executor) errors += "wrong executor for ${c.id}: ${c.executor}, expected $expected"
        }
        return errors
    }
}

/**
 * Weighted, shuffled, without-replacement candidate cycles.
 * Family weights preserve the existing top-level 30/10/40/20 branch weights
 * whenever those families have candidates left. The family that empties is
 * removed and the remaining weights renormalize; otherwise a 106-item unique
 * cycle is mathematically incompatible with fixed 30/10/40/20 item counts.
 */
class FairAnimationScheduler(
    candidates: List<AnimationCandidate>,
    private val rng: Random = Random.Default,
) {
    data class Failure(val count: Int, val retryAtMs: Long, val isolated: Boolean)

    private val all = candidates.toList()
    private val byId = all.associateBy { it.id }
    private var remaining = mutableMapOf<CandidateFamily, MutableList<AnimationCandidate>>()
    private var cycle = 0
    private var lastSelectedId: String? = null
    private val failures = mutableMapOf<String, Failure>()
    private val deferred = mutableMapOf<String, String>()

    val candidateCount: Int get() = all.size
    val cycleNumber: Int get() = cycle
    val remainingInCycle: Int get() = remaining.values.sumOf { it.size }
    val failureSnapshot: Map<String, Failure> get() = failures.toMap()
    val deferredSnapshot: Map<String, String> get() = deferred.toMap()
    fun candidate(id: String): AnimationCandidate? = byId[id]

    init { require(AnimationCandidates.validate(all).isEmpty()) { AnimationCandidates.validate(all).joinToString("; ") } }

    private fun beginCycle(nowMs: Long) {
        remaining = CandidateFamily.entries.associateWith { family ->
            all.filter { it.executor.family == family && (failures[it.id]?.retryAtMs ?: 0L) <= nowMs }
                .shuffled(rng).toMutableList()
        }.toMutableMap()
        cycle++
    }

    /** Returns one candidate per draw; an empty result means all are quarantined or absent. */
    fun next(nowMs: Long): AnimationCandidate? {
        if (remaining.isEmpty() || remaining.values.all { it.isEmpty() }) beginCycle(nowMs)
        val available = remaining.filterValues { it.isNotEmpty() }.keys.toList()
        if (available.isEmpty()) return null
        // Prevent a cycle-boundary duplicate even for singleton IDLE/TURN pools.
        // If that singleton is the previous clip, temporarily give this draw to
        // another non-empty family; it remains pending in this cycle.
        val noImmediateRepeat = available.filter { family ->
            remaining.getValue(family).any { it.id != lastSelectedId }
        }.ifEmpty { available }
        val family = weightedFamily(noImmediateRepeat)
        val entries = remaining.getValue(family)
        val index = entries.indexOfFirst { it.id != lastSelectedId }.takeIf { it >= 0 } ?: 0
        val candidate = entries.removeAt(index)
        deferred.remove(candidate.id)
        lastSelectedId = candidate.id
        return candidate
    }

    /** Keep a condition-blocked candidate out for this cycle; it returns next cycle. */
    fun defer(candidateId: String, reason: String) {
        if (candidateId in byId) deferred[candidateId] = reason
    }

    fun recordSuccess(candidateId: String) {
        failures.remove(candidateId)
        deferred.remove(candidateId)
    }

    /** Failures use bounded backoff and remain eligible for a later retry. */
    fun recordFailure(candidateId: String, nowMs: Long): Failure? {
        if (candidateId !in byId) return null
        val count = (failures[candidateId]?.count ?: 0) + 1
        val delay = FailureRetryBackoff.delayMs(count)
        return Failure(count, nowMs + delay, count >= 3).also { failures[candidateId] = it }
    }

    private fun weightedFamily(available: List<CandidateFamily>): CandidateFamily {
        val total = available.sumOf { weight(it) }
        var roll = rng.nextDouble() * total
        for (family in available) {
            roll -= weight(family)
            if (roll < 0.0) return family
        }
        return available.last()
    }

    private fun weight(family: CandidateFamily): Double = when (family) {
        CandidateFamily.IDLE -> 0.30
        CandidateFamily.TURN -> 0.10
        CandidateFamily.ACTS -> 0.40
        CandidateFamily.MOVE -> 0.20
    }
}
