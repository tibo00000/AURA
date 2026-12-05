package com.aura.music.data.local

import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Entity
import androidx.room3.Embedded
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query

@Entity(
    tableName = "track_artists",
    primaryKeys = ["track_id", "artist_id"],
    foreignKeys = [
        ForeignKey(entity = TrackEntity::class, parentColumns = ["id"], childColumns = ["track_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = ArtistEntity::class, parentColumns = ["id"], childColumns = ["artist_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index(value = ["artist_id"]), Index(value = ["track_id", "position"], unique = true)],
)
data class TrackArtistEntity(
    @ColumnInfo(name = "track_id") val trackId: String,
    @ColumnInfo(name = "artist_id") val artistId: String,
    val position: Int,
    val role: String,
    val origin: String,
)

@Dao
interface TrackArtistDao {
    @Query("SELECT * FROM tracks")
    suspend fun getTracksForTransition(): List<TrackEntity>
    @Query("SELECT * FROM track_artists ORDER BY track_id, position")
    suspend fun getAllCredits(): List<TrackArtistEntity>

    @Query("SELECT * FROM track_artists WHERE track_id = :trackId ORDER BY position")
    suspend fun getCredits(trackId: String): List<TrackArtistEntity>

    @Query("SELECT artists.* FROM artists JOIN track_artists ON track_artists.artist_id=artists.id WHERE track_artists.track_id=:trackId ORDER BY track_artists.position")
    suspend fun getArtists(trackId: String): List<ArtistEntity>

    @Query("DELETE FROM track_artists WHERE track_id = :trackId")
    suspend fun deleteCredits(trackId: String)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCredits(credits: List<TrackArtistEntity>)

    @Query("SELECT * FROM artists")
    suspend fun getArtistIdentities(): List<ArtistEntity>
}

@Entity(tableName = "metadata_transition_state", primaryKeys = ["user_id", "track_id", "version"],
    foreignKeys = [ForeignKey(entity = TrackEntity::class, parentColumns = ["id"], childColumns = ["track_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["track_id"])])
data class MetadataTransitionStateEntity(
    @ColumnInfo(name = "user_id") val userId: String,
    @ColumnInfo(name = "track_id") val trackId: String,
    val version: Int,
    val status: String,
    val attempts: Int = 0,
    @ColumnInfo(name = "choice_json") val choiceJson: String? = null,
    @ColumnInfo(name = "decided_at") val decidedAt: Long? = null,
)

data class MetadataReviewRow(
    @Embedded val track: TrackEntity,
    @ColumnInfo(name = "review_status") val status: String,
    @ColumnInfo(name = "choice_json") val choiceJson: String?,
    @ColumnInfo(name = "decided_at") val decidedAt: Long?,
    @ColumnInfo(name = "lookup_json") val lookupJson: String? = null,
    @ColumnInfo(name = "lookup_status") val lookupStatus: String? = null,
)

@Dao
interface MetadataTransitionDao {
    @Query("SELECT tracks.*, state.status AS review_status,state.choice_json,state.decided_at,checked.choice_json AS lookup_json,checked.status AS lookup_status FROM tracks INNER JOIN metadata_transition_state AS state ON state.track_id=tracks.id LEFT JOIN metadata_transition_state AS checked ON checked.track_id=tracks.id AND checked.user_id=state.user_id AND checked.version=:lookupVersion WHERE state.user_id=:userId AND state.version=:version AND state.status IN ('resolved','left_without_isrc') AND (:onlyDifferent=0 OR checked.status='different_title') AND (tracks.title LIKE '%'||:query||'%' OR tracks.display_artist_name LIKE '%'||:query||'%' OR state.choice_json LIKE '%'||:query||'%' OR checked.choice_json LIKE '%'||:query||'%') ORDER BY state.decided_at DESC,tracks.title,tracks.id LIMIT :limit")
    suspend fun processedTracks(userId: String, version: Int, query: String, limit: Int, onlyDifferent: Boolean = false, lookupVersion: Int = 4): List<MetadataReviewRow>
    @Query("INSERT OR IGNORE INTO metadata_transition_state(user_id,track_id,version,status,attempts) SELECT :userId,tracks.id,:lookupVersion,'pending',0 FROM tracks INNER JOIN metadata_transition_state AS state ON state.track_id=tracks.id WHERE state.user_id=:userId AND state.version=:choiceVersion AND state.status='resolved' AND tracks.isrc IS NOT NULL")
    suspend fun seedIsrcChecks(userId: String, choiceVersion: Int = 3, lookupVersion: Int = 4)
    @Query("SELECT * FROM metadata_transition_state WHERE user_id=:userId AND version=:version AND track_id=:trackId")
    suspend fun state(userId: String, version: Int, trackId: String): MetadataTransitionStateEntity?
    @Query("SELECT tracks.* FROM tracks INNER JOIN metadata_transition_state AS state ON state.track_id=tracks.id WHERE state.user_id=:userId AND state.version=:version AND state.status IN ('needs_review','skipped_changed') AND tracks.isrc IS NULL ORDER BY tracks.title,tracks.id LIMIT :limit")
    suspend fun reviewTracks(userId: String, version: Int, limit: Int): List<TrackEntity>
    @Query("SELECT COUNT(*) AS total, COALESCE(SUM(CASE WHEN status!='pending' THEN 1 ELSE 0 END),0) AS analysed, COALESCE(SUM(CASE WHEN status='resolved' THEN 1 ELSE 0 END),0) AS added, COALESCE(SUM(CASE WHEN status IN ('needs_review','skipped_changed') AND EXISTS (SELECT 1 FROM tracks WHERE tracks.id=track_id AND tracks.isrc IS NULL) THEN 1 ELSE 0 END),0) AS review FROM metadata_transition_state WHERE user_id=:userId AND version=:version")
    suspend fun progress(userId: String, version: Int): MetadataTransitionCounts
    @Query("INSERT OR IGNORE INTO metadata_transition_state(user_id,track_id,version,status,attempts) SELECT :userId,id,:version,'pending',0 FROM tracks WHERE isrc IS NULL")
    suspend fun seedMissingIsrc(userId: String, version: Int)
    @Query("SELECT * FROM metadata_transition_state WHERE user_id=:userId AND version=:version AND status='pending' ORDER BY track_id LIMIT :limit")
    suspend fun pendingBatch(userId: String, version: Int, limit: Int): List<MetadataTransitionStateEntity>
    @Query("SELECT * FROM metadata_transition_state WHERE user_id=:userId AND version=:version")
    suspend fun states(userId: String, version: Int): List<MetadataTransitionStateEntity>
    @Query("SELECT COUNT(*) FROM metadata_transition_runs WHERE user_id=:userId AND version=:version")
    suspend fun hasRun(userId: String, version: Int): Int
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun beginRun(run: MetadataTransitionRunEntity)
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun seed(rows: List<MetadataTransitionStateEntity>)
    @androidx.room3.Upsert
    suspend fun save(row: MetadataTransitionStateEntity)
    @Query("SELECT * FROM metadata_transition_state WHERE user_id=:userId AND version=:version AND status='pending'")
    suspend fun pending(userId: String, version: Int): List<MetadataTransitionStateEntity>
}

data class MetadataTransitionCounts(val total: Int, val analysed: Int, val added: Int, val review: Int)

@Entity(tableName = "metadata_transition_runs", primaryKeys = ["user_id", "version"])
data class MetadataTransitionRunEntity(@ColumnInfo(name = "user_id") val userId: String, val version: Int)
