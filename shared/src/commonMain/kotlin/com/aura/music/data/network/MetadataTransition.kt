package com.aura.music.data.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class MetadataResolveRequestDto(
    @SerialName("track_id") val trackId: String,
    val title: String,
    @SerialName("artist_name") val artistName: String,
    @SerialName("album_title") val albumTitle: String? = null,
    @SerialName("duration_ms") val durationMs: Long? = null,
    val artists: List<ArtistCreditDto> = emptyList(),
    @Serializable(with = IsrcSerializer::class) val isrc: String? = null,
    @SerialName("isrc_only") val isrcOnly: Boolean = false,
    @SerialName("lookup_isrc") val lookupIsrc: Boolean = false,
)

@Serializable
data class MetadataResolveResultDto(
    val status: String,
    val version: Int = 1,
    val artists: List<ArtistCreditDto> = emptyList(),
    val title: String? = null,
    @SerialName("album_title") val albumTitle: String? = null,
    @SerialName("album_id") val albumId: String? = null,
    @SerialName("duration_ms") val durationMs: Long? = null,
    @SerialName("cover_uri") val coverUri: String? = null,
    @Serializable(with = IsrcSerializer::class) val isrc: String? = null,
    @SerialName("recording_metadata") val recordingMetadata: RecordingMetadataDto? = null,
    val reason: String? = null,
    @SerialName("catalogue_track_id") val catalogueTrackId: String? = null,
)
