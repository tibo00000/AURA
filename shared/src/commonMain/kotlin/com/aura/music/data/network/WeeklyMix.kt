package com.aura.music.data.network

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName

@Serializable
data class WeeklySeed(val name: String, @SerialName("deezer_id") val deezerId: String? = null, val weight: Double? = null)

@Serializable
data class WeeklyProfile(
    val artists: List<WeeklySeed>,
    @SerialName("known_ids") val knownIds: List<String>,
    @SerialName("known_titles") val knownTitles: List<String>,
    @SerialName("known_tracks") val knownTracks: List<WeeklyKnownTrack> = emptyList(),
)

@Serializable
data class WeeklyKnownTrack(
    val id: String,
    val title: String? = null,
    @Serializable(with = IsrcSerializer::class) val isrc: String? = null,
)

@Serializable
data class WeeklyMixData(
    val status: String = "uninitialized",
    @SerialName("ready_count") val readyCount: Int = 0,
    val total: Int = 30,
    val week: String = "",
    val message: String? = null,
    val tracks: List<WeeklyMixTrack> = emptyList(),
    val kind: String? = null,
    val coverage: List<ArtistCoverage> = emptyList(),
    val quotas: Map<String, Int> = emptyMap(),
    @SerialName("target_quotas") val targetQuotas: Map<String, Int> = emptyMap(),
    @SerialName("generation_id") val generationId: String? = null,
    @SerialName("verified_at") val verifiedAt: String? = null,
    @SerialName("valid_until") val validUntil: String? = null,
)

@Serializable
data class RecentCloudAudio(val items: List<RecentCloudTrack> = emptyList())

@Serializable
data class RecentCloudTrack(
    val id: String,
    val title: String? = null,
    @SerialName("artist_name") val artistName: String? = null,
    @SerialName("album_title") val albumTitle: String? = null,
    @SerialName("artist_id") val artistId: String? = null,
    @SerialName("album_id") val albumId: String? = null,
    @SerialName("cover_uri") val coverUri: String? = null,
    @SerialName("duration_ms") val durationMs: Long? = null,
    @SerialName("cloud_acquired_at") val acquiredAt: String? = null,
    @Serializable(with = IsrcSerializer::class) val isrc: String? = null,
)

@Serializable
data class WeeklyMixTrack(
    val id: String,
    val title: String? = null,
    @SerialName("artist_name") val artistName: String? = null,
    @SerialName("album_title") val albumTitle: String? = null,
    @SerialName("duration_ms") val durationMs: Long? = null,
    @SerialName("cover_uri") val coverUri: String? = null,
    @Serializable(with = IsrcSerializer::class) val isrc: String? = null,
    @SerialName("library_visible") val libraryVisible: Boolean? = false,
    val feedback: Int = 0,
    val layer: String? = null,
    val reason: String? = null,
)

@Serializable
data class ArtistCoverage(val id: String, val name: String, val known: Int = 0, val total: Int = 0,
    val complete: Boolean = false, val fresh: Boolean = false,
    @SerialName("updated_at") val updatedAt: Double? = null)

@Serializable
data class WeeklyLibraryAddition(@SerialName("track_id") val trackId: String)

@Serializable
data class WeeklyFeedbackRequest(@SerialName("track_id") val trackId: String, val value: Int)
@Serializable
data class WeeklyFeedbackData(val eligible: Boolean = false, val value: Int = 0)

@Serializable
data class WeeklyProcedureData(val available: Boolean = false, val week: String = "", val status: String = "",
    val events: List<WeeklyProcedureEvent> = emptyList(), val selected: List<WeeklyProcedureItem> = emptyList())
@Serializable
data class WeeklyProcedureEvent(val phase: String = "", val title: String = "", val items: List<WeeklyProcedureItem> = emptyList())
@Serializable
data class WeeklyProcedureItem(val id: String? = null, val title: String? = null, val artist: String? = null,
    val reason: String? = null, val available: Boolean? = null)
