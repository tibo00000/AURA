package com.aura.music.data.local

import androidx.room3.*

@Entity(tableName = "listening_attempts", indices = [Index(value = ["owner_id", "track_id"])])
data class ListeningAttemptEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "owner_id") val ownerId: String,
    @ColumnInfo(name = "track_id") val trackId: String,
    @ColumnInfo(name = "started_at") val startedAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "ended_at") val endedAt: Long?,
    @ColumnInfo(name = "duration_ms") val durationMs: Long?,
    @ColumnInfo(name = "listened_ms") val listenedMs: Long,
    @ColumnInfo(name = "completion_percent") val completionPercent: Double?,
    val qualified: Boolean, val complete: Boolean, val outcome: String,
    @ColumnInfo(name = "pause_count") val pauseCount: Int,
    @ColumnInfo(name = "seek_count") val seekCount: Int,
    @ColumnInfo(name = "snapshot_json") val snapshotJson: String,
)

data class ListeningStatistics(
    val attempts: Long, @ColumnInfo(name = "play_count") val playCount: Long,
    @ColumnInfo(name = "skip_count") val skipCount: Long,
    @ColumnInfo(name = "complete_play_count") val completePlayCount: Long,
    @ColumnInfo(name = "total_listening_ms") val totalListeningMs: Long,
    @ColumnInfo(name = "average_completion_percent") val averageCompletionPercent: Double?,
    @ColumnInfo(name = "pause_count") val pauseCount: Long,
    @ColumnInfo(name = "seek_count") val seekCount: Long,
)

@Dao
interface ListeningAttemptDao {
    @Upsert suspend fun upsert(value: ListeningAttemptEntity)
    @Query("SELECT * FROM listening_attempts WHERE id = :id") suspend fun get(id: String): ListeningAttemptEntity?
    @Query("SELECT * FROM listening_attempts WHERE ended_at IS NULL") suspend fun openAttempts(): List<ListeningAttemptEntity>
    @Query("SELECT COUNT(*) AS attempts, COALESCE(SUM(qualified),0) AS play_count, COALESCE(SUM(outcome='skipped'),0) AS skip_count, COALESCE(SUM(complete),0) AS complete_play_count, COALESCE(SUM(listened_ms),0) AS total_listening_ms, AVG(completion_percent) AS average_completion_percent, COALESCE(SUM(pause_count),0) AS pause_count, COALESCE(SUM(seek_count),0) AS seek_count FROM listening_attempts WHERE owner_id=:ownerId AND ended_at IS NOT NULL AND (:trackId IS NULL OR track_id=:trackId)")
    suspend fun statistics(ownerId: String, trackId: String? = null): ListeningStatistics
}
