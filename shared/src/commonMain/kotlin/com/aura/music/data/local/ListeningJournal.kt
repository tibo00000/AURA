package com.aura.music.data.local

import androidx.room3.immediateTransaction
import androidx.room3.useWriterConnection
import com.aura.music.domain.player.ListeningMeasurement
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*

/** Durable measurement + outbox finalization are indivisible. Checkpoints are local buffers. */
class ListeningJournal(private val database: AuraDatabase, private val iso: (Long) -> String) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun save(value: ListeningMeasurement) {
        database.useWriterConnection { writer -> writer.immediateTransaction {
            val dao = database.listeningAttemptDao()
            val previous = dao.get(value.id)
            require(previous == null || previous.ownerId == value.ownerId && previous.trackId == value.trackId)
            if (previous?.endedAt != null || previous != null && json.decodeFromString<ListeningMeasurement>(previous.snapshotJson).sequence > value.sequence) return@immediateTransaction
            val finished = value.outcome != "active"
            dao.upsert(ListeningAttemptEntity(value.id, value.ownerId, value.trackId, value.startedAt, value.updatedAt,
                value.updatedAt.takeIf { finished }, value.durationMs, value.listenedMs, value.completionPercent,
                value.qualified, value.complete, value.outcome, value.pauseCount, value.seekCount, json.encodeToString(value)))
            if (!finished || value.ownerId == LOCAL_OWNER) return@immediateTransaction
            suspend fun enqueue(type: String, id: String, payload: JsonObject) {
                database.syncOutboxDao().insert(SyncOutboxEntity("$id:op", type, id, "create", payload.toString(),
                    "stats_pending", createdAt = value.updatedAt, updatedAt = value.updatedAt, userId = value.ownerId))
            }
            enqueue("listening_session", value.id, buildJsonObject {
                put("started_at", iso(value.startedAt)); put("ended_at", iso(value.updatedAt))
                put("total_listening_ms", value.listenedMs); put("device_type", "android")
                put("source_type", if (value.discovery) "${value.contextType ?: "weekly_mix"}:discovery" else value.contextType)
                put("source_id", value.contextId)
            })
            suspend fun event(suffix: String, type: String) = enqueue("playback_event", "${value.id}:$suffix", buildJsonObject {
                put("session_id", value.id); put("track_id", value.trackId); put("event_type", type)
                put("occurred_at", iso(value.updatedAt)); put("position_start_ms", value.ranges.firstOrNull()?.start ?: value.positionMs)
                put("position_end_ms", value.positionMs); put("completion_percent", value.completionPercent)
                put("skip_reason", value.skipReason)
            })
            event("end", "listen_v1_${value.outcome}")
            if (value.qualified) event("qualified", "listen_v1_qualified")
            if (value.complete) event("complete", "listen_v1_complete_play")
            if (value.coverageLimited) event("coverage-limited", "listen_v1_coverage_limited")
            enqueue("history_item", "${value.id}:history", buildJsonObject {
                put("track_id", value.trackId); put("listening_session_id", value.id); put("played_at", iso(value.startedAt))
                put("completion_percent", value.completionPercent); put("was_skipped", value.outcome == "skipped")
                put("source_context_type", value.contextType); put("source_context_id", value.contextId)
            })
        } }
    }

    suspend fun recoverInterrupted(): Int {
        val open = database.listeningAttemptDao().openAttempts()
        for (row in open) {
            val previous = json.decodeFromString<ListeningMeasurement>(row.snapshotJson)
            save(previous.copy(outcome = "interrupted", sequence = previous.sequence + 1))
        }
        return open.size
    }

    companion object {
        const val LOCAL_OWNER = "device-local"
    }
}
