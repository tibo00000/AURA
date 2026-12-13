package com.aura.music.domain.player

import kotlinx.serialization.Serializable
import kotlin.math.min

@Serializable
data class HeardRange(val start: Long, val end: Long)

@Serializable
data class ListeningMeasurement(
    val id: String, val ownerId: String, val trackId: String, val occurrenceId: String,
    val startedAt: Long, val updatedAt: Long, val durationMs: Long? = null,
    val listenedMs: Long = 0, val positionMs: Long = 0, val ranges: List<HeardRange> = emptyList(),
    val outcome: String = "active", val skipReason: String? = null,
    val contextType: String? = null, val contextId: String? = null, val discovery: Boolean = false,
    val targetIsrc: String? = null, val pauseCount: Int = 0, val seekCount: Int = 0,
    val coverageLimited: Boolean = false, val version: Int = 1,
    val sequence: Long = 0,
) {
    val completionPercent: Double? get() = durationMs?.takeIf { it > 0 }?.let { duration ->
        ranges.sumOf { (min(it.end, duration) - min(it.start, duration)).coerceAtLeast(0) }
            .toDouble().div(duration).times(100).coerceIn(0.0, 100.0)
    }
    val qualified: Boolean get() = listenedMs >= min(30_000L, durationMs?.takeIf { it > 0 }?.div(2)?.coerceAtLeast(1) ?: 30_000L)
    val complete: Boolean get() = qualified && outcome == "completed" && (completionPercent ?: 0.0) >= 90.0
}

/** Monotone samples only; no clock, database or player dependency. */
class ListeningAccumulator(initial: ListeningMeasurement, elapsedMs: Long, positionMs: Long, speed: Float = 1f) {
    private var measurement = initial
    private var lastElapsed = elapsedMs
    private var lastPosition = positionMs.coerceAtLeast(0)
    private var lastPlaying = true
    private var lastSpeed = speed.toDouble().takeIf { it.isFinite() && it > 0 } ?: 1.0

    fun sample(elapsedMs: Long, wallMs: Long, positionMs: Long, durationMs: Long?, playing: Boolean, speed: Float = 1f): ListeningMeasurement {
        val position = positionMs.coerceAtLeast(0)
        val elapsed = (elapsedMs - lastElapsed).coerceAtLeast(0)
        val advance = position - lastPosition
        var ranges = measurement.ranges
        var heard = 0L
        var limited = measurement.coverageLimited
        if (lastPlaying && advance > 0 && advance <= elapsed * lastSpeed + 500) {
            heard = min(elapsed, (advance / lastSpeed).toLong())
            val covered = min(advance, (elapsed * lastSpeed).toLong())
            if (covered > 0) {
                val joined = merge(ranges, HeardRange(lastPosition, lastPosition + covered))
                if (joined.size <= 512) ranges = joined else limited = true // conservative coverage, never invent a heard gap
            }
        }
        measurement = measurement.copy(updatedAt = wallMs, durationMs = durationMs?.takeIf { it > 0 } ?: measurement.durationMs,
            listenedMs = measurement.listenedMs + heard, positionMs = position, ranges = ranges, coverageLimited = limited, sequence = measurement.sequence + 1)
        lastElapsed = elapsedMs
        lastPosition = position
        lastPlaying = playing
        lastSpeed = speed.toDouble().takeIf { it.isFinite() && it > 0 } ?: 1.0
        return measurement
    }

    fun seek(elapsedMs: Long, wallMs: Long, oldPosition: Long, newPosition: Long, durationMs: Long?, playing: Boolean, speed: Float): ListeningMeasurement {
        sample(elapsedMs, wallMs, oldPosition, durationMs, playing, speed)
        lastPosition = newPosition.coerceAtLeast(0)
        measurement = measurement.copy(positionMs = lastPosition, seekCount = measurement.seekCount + 1, sequence = measurement.sequence + 1)
        return measurement
    }

    fun pause() { measurement = measurement.copy(pauseCount = measurement.pauseCount + 1, sequence = measurement.sequence + 1) }
    fun finish(outcome: String, skipReason: String? = null): ListeningMeasurement {
        lastPlaying = false
        measurement = measurement.copy(outcome = outcome, skipReason = skipReason, sequence = measurement.sequence + 1)
        return measurement
    }

    private fun merge(values: List<HeardRange>, added: HeardRange): List<HeardRange> {
        val result = ArrayList<HeardRange>(values.size + 1)
        var start = added.start; var end = added.end; var inserted = false
        for (range in values) {
            when {
                range.end < start -> result.add(range)
                range.start > end -> { if (!inserted) { result.add(HeardRange(start, end)); inserted = true }; result.add(range) }
                else -> { start = minOf(start, range.start); end = maxOf(end, range.end) }
            }
        }
        if (!inserted) result.add(HeardRange(start, end))
        return result
    }
}
