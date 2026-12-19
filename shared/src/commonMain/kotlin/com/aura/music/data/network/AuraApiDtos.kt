package com.aura.music.data.network

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.doubleOrNull

/**
 * Canonical response envelope for all AURA API responses.
 * Mirrors the backend contract defined in docs/server/api-contract.md
 */
@Serializable
data class AuraResponse<T>(
    @SerialName("data")
    val data: T? = null,
    @SerialName("error")
    val error: ApiError? = null,
    @SerialName("meta")
    val meta: ResponseMeta? = null
)

@Serializable
data class ApiError(
    @SerialName("code")
    val code: String,
    @SerialName("message")
    val message: String,
    @SerialName("retryable")
    val retryable: Boolean = false,
    @SerialName("details")
    val details: JsonObject? = null
)

@Serializable
data class ResponseMeta(
    @SerialName("request_id")
    val requestId: String? = null,
    @SerialName("partial_failure")
    val partialFailure: Boolean = false,
    @SerialName("provider_status")
    val providerStatus: Map<String, String>? = null,
    @SerialName("next_cursor")
    val nextCursor: String? = null
)

// Search response structure
@Serializable
data class SearchResponseData(
    @SerialName("query")
    val query: String,
    @SerialName("best_match")
    val bestMatch: BestMatch?,
    @SerialName("tracks")
    val tracks: List<TrackSummary> = emptyList(),
    @SerialName("artists")
    val artists: List<ArtistSummary> = emptyList(),
    @SerialName("albums")
    val albums: List<AlbumSummary> = emptyList()
)

@Serializable(with = BestMatchSerializer::class)
data class BestMatch(
    val kind: String, // "track" | "artist" | "album"
    val item: BestMatchItem?
)

// Union-like sealed interface to represent different best match types
@Serializable
sealed interface BestMatchItem

// Summary objects matching backend contract
@Serializable
data class TrackSummary(
    @SerialName("id")
    val id: String,
    @SerialName("title")
    val title: String,
    @SerialName("display_artist_name")
    val displayArtistName: String,
    @SerialName("display_album_title")
    val displayAlbumTitle: String?,
    @SerialName("duration_ms")
    val durationMs: Int? = null,
    @SerialName("cover_uri")
    val coverUri: String?,
    @SerialName("artist_id")
    val artistId: String? = null,
    @SerialName("album_id")
    val albumId: String? = null,
    @SerialName("is_explicit")
    val isExplicit: Boolean = false,
    @SerialName("is_liked")
    val isLiked: Boolean = false,
    @SerialName("is_local_available")
    val isLocalAvailable: Boolean = false,
    @SerialName("is_downloaded_by_aura")
    val isDownloadedByAura: Boolean = false,
    @SerialName("is_available_in_cloud")
    val isAvailableInCloud: Boolean = false,
    val artists: List<ArtistCreditDto> = emptyList(),
    @Serializable(with = IsrcSerializer::class) val isrc: String? = null,
) : BestMatchItem

@Serializable
data class ArtistSummary(
    @SerialName("id")
    val id: String,
    @SerialName("name")
    val name: String,
    @SerialName("picture_uri")
    val pictureUri: String? = null
) : BestMatchItem

@Serializable
data class AlbumSummary(
    @SerialName("id")
    val id: String,
    @SerialName("title")
    val title: String,
    @SerialName("primary_artist_name")
    val primaryArtistName: String,
    @SerialName("cover_uri")
    val coverUri: String? = null,
    @SerialName("release_date")
    val releaseDate: String? = null,
    @SerialName("track_count")
    val trackCount: Int? = null,
    @SerialName("release_type")
    val releaseType: String? = null
) : BestMatchItem

// Detail responses for /artists/{id} and /albums/{id}
@Serializable
data class ArtistDetailResponseData(
    @SerialName("id")
    val id: String,
    @SerialName("name")
    val name: String,
    @SerialName("picture_uri")
    val pictureUri: String? = null,
    @SerialName("summary")
    val summary: String? = null,
    @SerialName("top_tracks")
    val topTracks: List<TrackSummary> = emptyList(),
    @SerialName("albums")
    val albums: List<AlbumSummary> = emptyList()
)

@Serializable
data class AlbumDetailResponseData(
    @SerialName("id")
    val id: String,
    @SerialName("title")
    val title: String,
    @SerialName("primary_artist_name")
    val primaryArtistName: String,
    @SerialName("cover_uri")
    val coverUri: String? = null,
    @SerialName("release_date")
    val releaseDate: String? = null,
    @SerialName("track_count")
    val trackCount: Int? = null,
    @SerialName("release_type")
    val releaseType: String? = null,
    @SerialName("tracks")
    val tracks: List<TrackSummary> = emptyList()
)

// Resolve responses
@Serializable
data class ResolvedArtistData(
    @SerialName("id") val id: String,
    @SerialName("name") val name: String,
    @SerialName("picture_uri") val pictureUri: String? = null
)

@Serializable
data class ResolveArtistResponseData(
    @SerialName("resolved") val resolved: Boolean,
    @SerialName("match_confidence") val matchConfidence: Double,
    @SerialName("artist") val artist: ResolvedArtistData?
)

@Serializable
data class ResolvedAlbumData(
    @SerialName("id") val id: String,
    @SerialName("title") val title: String,
    @SerialName("primary_artist_name") val primaryArtistName: String,
    @SerialName("cover_uri") val coverUri: String? = null,
    @SerialName("release_date") val releaseDate: String? = null,
    @SerialName("track_count") val trackCount: Int? = null,
    @SerialName("release_type") val releaseType: String? = null
)

@Serializable
data class ResolveAlbumResponseData(
    @SerialName("resolved") val resolved: Boolean,
    @SerialName("match_confidence") val matchConfidence: Double,
    @SerialName("album") val album: ResolvedAlbumData?
)

// Download & Job API DTOs
@Serializable
data class SourceHintDto(
    @SerialName("provider_name") val providerName: String = "youtube",
    @SerialName("provider_track_id") val providerTrackId: String = "",
    @SerialName("title") val title: String? = null,
    @SerialName("artist_name") val artistName: String? = null,
    @SerialName("album_title") val albumTitle: String? = null,
    @SerialName("cover_uri") val coverUri: String? = null,
    @SerialName("resolved_video_id") val resolvedVideoId: String? = null,
    val artists: List<ArtistCreditDto> = emptyList(),
    @Serializable(with = IsrcSerializer::class) val isrc: String? = null,
)

@Serializable
data class DownloadRequestDto(
    @SerialName("track_id") val trackId: String,
    @SerialName("source_hint") val sourceHint: SourceHintDto? = null
)

@Serializable
data class DownloadCreateResponseData(
    @SerialName("job_id") val jobId: String,
    @SerialName("track_id") val trackId: String,
    @SerialName("status") val status: String
)

@Serializable
data class DownloadTrackMetadataDto(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    @SerialName("duration_ms") val durationMs: Long? = null,
    @SerialName("cover_uri") val coverUri: String? = null,
    val artists: List<ArtistCreditDto> = emptyList(),
    @Serializable(with = IsrcSerializer::class) val isrc: String? = null,
)

@Serializable
data class DownloadJobResponseData(
    @SerialName("id") val id: String,
    @SerialName("track_id") val trackId: String,
    @SerialName("provider_name") val providerName: String,
    @SerialName("status") val status: String,
    @SerialName("progress_percent") val progressPercent: Float = 0f,
    @SerialName("error_code") val errorCode: String? = null,
    @SerialName("error_message") val errorMessage: String? = null,
    @SerialName("attempt_count") val attemptCount: Int = 1,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("operation_type") val operationType: String = "download",
    val metadata: DownloadTrackMetadataDto? = null,
    @SerialName("audio_available") val audioAvailable: Boolean? = null,
)

@Serializable
data class DownloadJobListResponseData(
    @SerialName("items") val items: List<DownloadJobResponseData>
)

@Serializable
data class JobErrorPayload(
    @SerialName("code") val code: String,
    @SerialName("message") val message: String
)

@Serializable
data class YtmCandidateDto(
    @SerialName("video_id") val videoId: String,
    @SerialName("title") val title: String,
    @SerialName("artist") val artist: String,
    @SerialName("album") val album: String? = null,
    @SerialName("duration") val duration: String? = null,
    @SerialName("cover_uri") val coverUri: String? = null,
    @SerialName("provider") val provider: String = "youtube",
    @SerialName("likes_count") val likesCount: Int? = null,
    @SerialName("source_url") val sourceUrl: String? = null
)

@Serializable
data class ResolveDownloadRequestDto(
    @SerialName("video_id") val videoId: String,
    @SerialName("provider") val provider: String = "youtube"
)

@Serializable
data class CandidatesQueryResponseData(
    @SerialName("items") val items: List<YtmCandidateDto>
)

@Serializable
data class ReassignAudioRequestDto(
    @SerialName("track_id") val trackId: String,
    @SerialName("video_id") val videoId: String,
    @SerialName("provider") val provider: String = "youtube",
    @SerialName("source_hint") val sourceHint: SourceHintDto? = null
)

@Serializable
data class JobStatusResponseData(
    @SerialName("id") val id: String,
    @SerialName("kind") val kind: String,
    @SerialName("status") val status: String,
    @SerialName("progress_percent") val progressPercent: Float = 0f,
    @SerialName("error") val error: JobErrorPayload? = null,
    @SerialName("candidates") val candidates: List<YtmCandidateDto>? = null,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String
)

@Serializable
data class CookieUploadRequestDto(
    @SerialName("cookies_text") val cookiesText: String
)

@Serializable
data class CookieUploadResponseData(
    @SerialName("success") val success: Boolean
)

// Sync DTOs
@Serializable
data class SyncTokenDto(
    @SerialName("value") val value: String,
    @SerialName("issued_at") val issuedAt: String
)

@Serializable
data class BootstrapRequestDto(
    @SerialName("device_id") val deviceId: String,
    @SerialName("app_version") val appVersion: String = "0.1.0",
    @SerialName("capabilities") val capabilities: Map<String, String> = emptyMap()
)

@Serializable
data class BootstrapResponseDto(
    @SerialName("sync_token") val syncToken: SyncTokenDto,
    @SerialName("snapshot") val snapshot: JsonObject
)

@Serializable
data class SyncOperationDto(
    @SerialName("operation_id") val operationId: String,
    @SerialName("entity_type") val entityType: String,
    @SerialName("entity_id") val entityId: String,
    @SerialName("operation_type") val operationType: String,
    @SerialName("device_id") val deviceId: String,
    @SerialName("occurred_at") val occurredAt: String,
    @SerialName("base_server_updated_at") val baseServerUpdatedAt: String? = null,
    @SerialName("payload") val payload: JsonObject
)

@Serializable
data class PushBatchRequestDto(
    @SerialName("device_id") val deviceId: String,
    @SerialName("batch_id") val batchId: String,
    @SerialName("sent_at") val sentAt: String,
    @SerialName("operations") val operations: List<SyncOperationDto>
)

@Serializable
data class SyncOperationResultDto(
    @SerialName("operation_id") val operationId: String,
    @SerialName("entity_type") val entityType: String,
    @SerialName("entity_id") val entityId: String,
    @SerialName("status") val status: String, // "applied", "merged", "conflict", "ignored_duplicate"
    @SerialName("server_updated_at") val serverUpdatedAt: String,
    @SerialName("resolved_entity") val resolvedEntity: JsonObject? = null,
    @SerialName("conflict") val conflict: JsonObject? = null,
    @SerialName("playlist_revision") val playlistRevision: Long? = null,
)

@Serializable
data class PushBatchResponseDto(
    @SerialName("batch_id") val batchId: String,
    @SerialName("results") val results: List<SyncOperationResultDto>,
    @SerialName("next_pull_token") val nextPullToken: SyncTokenDto
)

@Serializable
data class PullBatchRequestDto(
    @SerialName("device_id") val deviceId: String,
    @SerialName("since_token") val sinceToken: String,
    @SerialName("limit") val limit: Int = 200,
    @SerialName("entity_types") val entityTypes: List<String>? = null
)

@Serializable
data class ServerChangeDto(
    @SerialName("change_id") val changeId: String,
    @SerialName("entity_type") val entityType: String,
    @SerialName("entity_id") val entityId: String,
    @SerialName("change_type") val changeType: String, // "upsert" or "delete"
    @SerialName("server_updated_at") val serverUpdatedAt: String,
    @SerialName("payload") val payload: JsonObject
)

@Serializable
data class PullBatchResponseDto(
    @SerialName("changes") val changes: List<ServerChangeDto>,
    @SerialName("next_pull_token") val nextPullToken: SyncTokenDto,
    @SerialName("has_more") val hasMore: Boolean
)

// Custom BestMatch Serializer for Kotlinx Serialization
object BestMatchSerializer : KSerializer<BestMatch> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("BestMatch") {
        element("kind", kotlinx.serialization.descriptors.PrimitiveSerialDescriptor("kind", kotlinx.serialization.descriptors.PrimitiveKind.STRING))
        element("item", buildClassSerialDescriptor("item"))
    }

    override fun deserialize(decoder: Decoder): BestMatch {
        val jsonDecoder = decoder as? JsonDecoder ?: throw IllegalStateException("This serializer can only be used with JSON format")
        val jsonObject = jsonDecoder.decodeJsonElement() as JsonObject
        val kind = jsonObject["kind"]?.jsonPrimitive?.contentOrNull ?: ""
        val itemElement = jsonObject["item"] ?: return BestMatch(kind, null)
        
        val item = when (kind) {
            "track" -> jsonDecoder.json.decodeFromJsonElement(TrackSummary.serializer(), itemElement)
            "artist" -> jsonDecoder.json.decodeFromJsonElement(ArtistSummary.serializer(), itemElement)
            "album" -> jsonDecoder.json.decodeFromJsonElement(AlbumSummary.serializer(), itemElement)
            else -> null
        }
        return BestMatch(kind, item)
    }

    override fun serialize(encoder: Encoder, value: BestMatch) {
        val jsonEncoder = encoder as? JsonEncoder ?: throw IllegalStateException("This serializer can only be used with JSON format")
        val json = jsonEncoder.json
        val map = mutableMapOf<String, kotlinx.serialization.json.JsonElement>()
        map["kind"] = kotlinx.serialization.json.JsonPrimitive(value.kind)
        val itemElement = when (val item = value.item) {
            is TrackSummary -> json.encodeToJsonElement(TrackSummary.serializer(), item)
            is ArtistSummary -> json.encodeToJsonElement(ArtistSummary.serializer(), item)
            is AlbumSummary -> json.encodeToJsonElement(AlbumSummary.serializer(), item)
            else -> kotlinx.serialization.json.JsonNull
        }
        map["item"] = itemElement
        jsonEncoder.encodeJsonElement(JsonObject(map))
    }
}

@Serializable
data class LikeResponse(
    @SerialName("track_id") val trackId: String,
    @SerialName("liked_at") val likedAt: String,
    @SerialName("source_context_type") val sourceContextType: String? = null,
    @SerialName("source_context_id") val sourceContextId: String? = null
)

@Serializable
data class PlaylistItemResponse(
    @SerialName("id") val id: String,
    @SerialName("playlist_id") val playlistId: String,
    @SerialName("track_id") val trackId: String,
    @SerialName("position") val position: Int,
    @SerialName("added_at") val addedAt: String,
    @SerialName("added_from_context_type") val addedFromContextType: String? = null,
    @SerialName("added_from_context_id") val addedFromContextId: String? = null,
    @SerialName("source_metadata") val sourceMetadata: PlaylistTrackMetadata? = null,
)

@Serializable
data class PlaylistResponse(
    @SerialName("id") val id: String,
    @SerialName("user_id") val userId: String,
    @SerialName("name") val name: String,
    @SerialName("cover_uri") val coverUri: String? = null,
    @SerialName("is_pinned") val isPinned: Boolean,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("items") val items: List<PlaylistItemResponse> = emptyList()
)

@Serializable
data class PlaylistSnapshotResponse(
    @SerialName("user_id") val userId: String,
    @SerialName("playlist_count") val playlistCount: Int,
    @SerialName("item_count") val itemCount: Int,
    val playlists: List<PlaylistSnapshotEntry>,
    val revision: Long,
    @SerialName("contract_version") val contractVersion: Int,
)

@Serializable
data class PlaylistSnapshotEntry(
    val id: String,
    @SerialName("user_id") val userId: String,
    val name: String,
    @SerialName("cover_uri") val coverUri: String? = null,
    @SerialName("is_pinned") val isPinned: Boolean,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("order_token") val orderToken: String,
    val items: List<PlaylistItemResponse>,
    @SerialName("item_count") val itemCount: Int,
    @SerialName("source_provider") val sourceProvider: String? = null,
    @SerialName("source_external_id") val sourceExternalId: String? = null,
    @SerialName("source_revision") val sourceRevision: Long = 0,
    @SerialName("last_refresh") val lastRefresh: PlaylistRefreshResult? = null,
)

@Serializable
data class PlaylistSourceRequest(
    val provider: String?,
    @SerialName("external_id") val externalId: String?,
    @SerialName("expected_revision") val expectedRevision: Long,
)

@Serializable
data class PlaylistSourceResponse(
    val provider: String?,
    @SerialName("external_id") val externalId: String?,
    @SerialName("source_revision") val sourceRevision: Long,
)

@Serializable
data class PlaylistTrackMetadata(
    val provider: String,
    @SerialName("provider_id") val providerId: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    @SerialName("duration_ms") val durationMs: Long? = null,
    @SerialName("cover_uri") val coverUri: String? = null,
    @SerialName("requires_confirmation") val requiresConfirmation: Boolean = false,
    @SerialName("track_id") val trackId: String? = null,
    val artists: List<ArtistCreditDto> = emptyList(),
    @SerialName("source_added_at") val sourceAddedAt: String? = null,
    @Serializable(with = IsrcSerializer::class) val isrc: String? = null,
)

@Serializable
data class PlaylistRefreshRequest(
    @SerialName("request_id") val requestId: String,
    @SerialName("source_revision") val sourceRevision: Long,
    val tracks: List<PlaylistTrackMetadata>,
    @SerialName("confirmed_distinct") val confirmedDistinct: List<String> = emptyList(),
    @SerialName("confirmed_links") val confirmedLinks: Map<String, String> = emptyMap(),
)

@Serializable
data class PlaylistRefreshResult(
    @SerialName("request_id") val requestId: String,
    @SerialName("source_revision") val sourceRevision: Long,
    @SerialName("completed_at") val completedAt: String,
    @SerialName("added_count") val addedCount: Int,
    @SerialName("excluded_count") val excludedCount: Int,
    @SerialName("present_count") val presentCount: Int,
    val uncertain: List<PlaylistTrackMetadata> = emptyList(),
    @SerialName("source_added_at_by_item") val sourceAddedAtByItem: Map<String, String> = emptyMap(),
)

@Serializable
data class PlaylistAcquisitionStatus(
    @SerialName("track_id") val trackId: String,
    val status: String,
    val availability: String,
    @SerialName("job_id") val jobId: String? = null,
    @SerialName("job_status") val jobStatus: String? = null,
    @SerialName("error_code") val errorCode: String? = null,
    @SerialName("audio_track_id") val audioTrackId: String? = null,
)

@Serializable
data class PlaybackSnapshotResponse(
    @SerialName("current_track_id") val currentTrackId: String? = null,
    @SerialName("playback_context_type") val playbackContextType: String? = null,
    @SerialName("playback_context_id") val playbackContextId: String? = null,
    @SerialName("playback_context_index") val playbackContextIndex: Int? = null,
    @SerialName("position_ms") val positionMs: Long,
    @SerialName("shuffle_enabled") val shuffleEnabled: Boolean,
    @SerialName("repeat_mode") val repeatMode: String,
    @SerialName("updated_at") val updatedAt: String? = null,
    @SerialName("playlist_occurrence_id") val playlistOccurrenceId: String? = null,
)

@Serializable
data class HistoryItemResponse(
    @SerialName("id") val id: String,
    @SerialName("track_id") val trackId: String,
    @SerialName("played_at") val playedAt: String,
    @SerialName("completion_percent") val completionPercent: Double? = null,
    @SerialName("was_skipped") val wasSkipped: Boolean,
    @SerialName("source_context_type") val sourceContextType: String? = null,
    @SerialName("source_context_id") val sourceContextId: String? = null
)

@Serializable
data class HistoryResponseData(
    @SerialName("items") val items: List<HistoryItemResponse>
)

@Serializable
data class PlaylistCreate(
    @SerialName("id") val id: String,
    @SerialName("name") val name: String,
    @SerialName("cover_uri") val coverUri: String? = null,
    @SerialName("is_pinned") val isPinned: Boolean = false
)

@Serializable
data class PlaylistUpdate(
    @SerialName("name") val name: String? = null,
    @SerialName("cover_uri") val coverUri: String? = null,
    @SerialName("is_pinned") val isPinned: Boolean? = null
)

@Serializable
data class PlaylistItemCreate(
    @SerialName("id") val id: String,
    @SerialName("track_id") val trackId: String,
    @SerialName("position") val position: Int,
    @SerialName("added_from_context_type") val addedFromContextType: String? = null,
    @SerialName("added_from_context_id") val addedFromContextId: String? = null
)

@Serializable
data class CloudArtistCorrection(
    @SerialName("previous_name") val previousName: String,
    @SerialName("previous_id") val previousId: String? = null,
)

@Serializable
data class SyncedFileResponseData(
    @SerialName("track_id") val trackId: String,
    @SerialName("synced") val synced: Boolean = true,
    @SerialName("size_bytes") val sizeBytes: Long = 0L,
    @SerialName("mime_type") val mimeType: String? = "audio/mpeg",
    @SerialName("title") val title: String? = null,
    @SerialName("artist_name") val artistName: String? = null,
    @SerialName("album_title") val albumTitle: String? = null,
    @SerialName("duration_ms") val durationMs: Long? = null,
    @SerialName("artist_id") val artistId: String? = null,
    @SerialName("album_id") val albumId: String? = null,
    @SerialName("cover_uri") val coverUri: String? = null,
    @SerialName("uploaded_at") val uploadedAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
    @SerialName("artist_correction") val artistCorrection: CloudArtistCorrection? = null,
    val artists: List<ArtistCreditDto> = emptyList(),
    @SerialName("metadata_transition_version") val metadataTransitionVersion: Int = 0,
    @SerialName("metadata_transition_status") val metadataTransitionStatus: String? = null,
    @Serializable(with = IsrcSerializer::class) val isrc: String? = null,
    @SerialName("recording_metadata") val recordingMetadata: RecordingMetadataDto? = null,
    @SerialName("isrc_conflict") val isrcConflict: Boolean? = null,
    @SerialName("library_visible") val libraryVisible: Boolean? = true,
)

@Serializable
data class SyncedFileListResponseData(
    @SerialName("items") val items: List<SyncedFileResponseData> = emptyList()
)

@Serializable
data class SyncedFileDeleteResponse(
    @SerialName("track_id") val trackId: String,
    @SerialName("deleted") val deleted: Boolean
)

@Serializable
data class SyncedFileMetadataUpdateRequest(
    @SerialName("track_id") val trackId: String,
    @SerialName("title") val title: String? = null,
    @SerialName("artist_name") val artistName: String? = null,
    @SerialName("album_title") val albumTitle: String? = null,
    @SerialName("duration_ms") val durationMs: Long? = null,
    @SerialName("artist_id") val artistId: String? = null,
    @SerialName("album_id") val albumId: String? = null,
    @SerialName("cover_uri") val coverUri: String? = null,
    val artists: List<ArtistCreditDto>? = null,
    @SerialName("fill_missing_only") val fillMissingOnly: Boolean = false,
    @SerialName("expected_updated_at") val expectedUpdatedAt: String? = null,
    @SerialName("metadata_transition_version") val metadataTransitionVersion: Int? = null,
    @Serializable(with = IsrcSerializer::class) val isrc: String? = null,
    @SerialName("replace_isrc") val replaceIsrc: Boolean = false,
    @SerialName("expected_isrc") @Serializable(with = IsrcSerializer::class) val expectedIsrc: String? = null,
)

@Serializable
data class SyncedFileBatchMetadataResponse(
    @SerialName("updated_count") val updatedCount: Int
)

// ============================================================================
// Supabase Auth (GoTrue REST API) Models
// ============================================================================

@Serializable
data class SupabaseAuthRequest(
    @SerialName("email") val email: String,
    @SerialName("password") val password: String
)

@Serializable
data class SupabaseRefreshRequest(
    @SerialName("refresh_token") val refreshToken: String
)

@Serializable
data class SupabaseUserDto(
    @SerialName("id") val id: String,
    @SerialName("email") val email: String? = null
)

@Serializable
data class SupabaseSessionDto(
    @SerialName("access_token") val accessToken: String,
    @SerialName("token_type") val tokenType: String? = "bearer",
    @SerialName("expires_in") val expiresIn: Long? = null,
    @SerialName("refresh_token") val refreshToken: String? = null,
    @SerialName("user") val user: SupabaseUserDto? = null
)

@Serializable
data class SupabaseAuthErrorDto(
    @SerialName("error") val error: String? = null,
    @SerialName("error_description") val errorDescription: String? = null,
    @SerialName("msg") val msg: String? = null,
    @SerialName("message") val message: String? = null
)

@Serializable
data class AppVersionResponseData(
    @SerialName("version_code") val versionCode: Int,
    @SerialName("version_name") val versionName: String,
    @SerialName("download_url") val downloadUrl: String,
    @SerialName("sha256") val sha256: String,
    @SerialName("release_notes") val releaseNotes: String? = null,
    @SerialName("min_supported_version") val minSupportedVersion: Int = 1
)


