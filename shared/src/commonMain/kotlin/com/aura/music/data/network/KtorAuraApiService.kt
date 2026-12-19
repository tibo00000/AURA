package com.aura.music.data.network

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.delete
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.timeout
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.appendPathSegments
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.encodeToJsonElement

/**
 * Concrete implementation of [AuraApiService] using Ktor HTTP Client.
 */
class KtorAuraApiService(
    private val client: HttpClient,
    baseUrl: String = BuildConfig.API_BASE_URL
) : AuraApiService {

    private val cleanBaseUrl = baseUrl.removeSuffix("/")

    override suspend fun recentCloudAudio(token: String): AuraResponse<RecentCloudAudio> =
        client.get("$cleanBaseUrl/me/catalogue/audio/recent") { header("Authorization", token) }.body()

    override suspend fun explorationMix(token: String): AuraResponse<WeeklyMixData> =
        client.get("$cleanBaseUrl/me/artist-exploration") { header("Authorization", token) }.body()

    override suspend fun registerExplorationMix(token: String, profile: WeeklyProfile, refresh: Boolean): AuraResponse<WeeklyMixData> =
        client.post("$cleanBaseUrl/me/artist-exploration" + if (refresh) "/refresh" else "") {
            header("Authorization", token); contentType(ContentType.Application.Json); setBody(profile)
        }.body()

    override suspend fun explorationProcedure(token: String): AuraResponse<WeeklyProcedureData> =
        client.get("$cleanBaseUrl/me/artist-exploration/procedure") { header("Authorization", token) }.body()

    override suspend fun explorationFeedback(token: String, trackId: String): AuraResponse<WeeklyFeedbackData> =
        client.get("$cleanBaseUrl/me/artist-exploration/feedback") {
            header("Authorization", token); url { parameters.append("track_id", trackId) }
        }.body()

    override suspend fun setExplorationFeedback(token: String, request: WeeklyFeedbackRequest): AuraResponse<WeeklyFeedbackData> =
        client.post("$cleanBaseUrl/me/artist-exploration/feedback") {
            header("Authorization", token); contentType(ContentType.Application.Json); setBody(request)
        }.body()

    override suspend fun weeklyProcedure(token: String): AuraResponse<WeeklyProcedureData> =
        client.get("$cleanBaseUrl/me/weekly-mix/procedure") { header("Authorization", token) }.body()

    override suspend fun addWeeklyTrackToLibrary(token: String, request: WeeklyLibraryAddition): AuraResponse<SyncedFileResponseData> =
        client.post("$cleanBaseUrl/me/weekly-mix/library") {
            header("Authorization", token)
            contentType(ContentType.Application.Json)
            setBody(request)
        }.body()

    override suspend fun weeklyFeedback(token: String, trackId: String): AuraResponse<WeeklyFeedbackData> =
        client.get("$cleanBaseUrl/me/weekly-mix/feedback") {
            header("Authorization", token)
            url { parameters.append("track_id", trackId) }
        }.body()
    override suspend fun setWeeklyFeedback(token: String, request: WeeklyFeedbackRequest): AuraResponse<WeeklyFeedbackData> =
        client.post("$cleanBaseUrl/me/weekly-mix/feedback") {
            header("Authorization", token)
            contentType(ContentType.Application.Json)
            setBody(request)
        }.body()

    override suspend fun weeklyMix(token: String): AuraResponse<WeeklyMixData> =
        client.get("$cleanBaseUrl/me/weekly-mix") { header("Authorization", token) }.body()

    override suspend fun registerWeeklyMix(token: String, profile: WeeklyProfile, refresh: Boolean): AuraResponse<WeeklyMixData> =
        client.post("$cleanBaseUrl/me/weekly-mix" + if (refresh) "/refresh" else "") {
            header("Authorization", token)
            contentType(ContentType.Application.Json)
            setBody(profile)
        }.body()

    override suspend fun resolveMissingMetadata(token: String, request: MetadataResolveRequestDto): AuraResponse<MetadataResolveResultDto> =
        client.post("$cleanBaseUrl/me/metadata/resolve") {
            header("Authorization", token)
            contentType(ContentType.Application.Json)
            setBody(request)
        }.body()

    override suspend fun search(
        query: String,
        limitTracks: Int,
        limitArtists: Int,
        limitAlbums: Int
    ): AuraResponse<SearchResponseData> = client.get("$cleanBaseUrl/search") {
        parameter("q", query)
        parameter("limit_tracks", limitTracks)
        parameter("limit_artists", limitArtists)
        parameter("limit_albums", limitAlbums)
    }.body()

    override suspend fun getArtist(id: String): AuraResponse<ArtistDetailResponseData> = client.get("$cleanBaseUrl/artists/$id").body()

    override suspend fun getAlbum(id: String): AuraResponse<AlbumDetailResponseData> = client.get("$cleanBaseUrl/albums/$id").body()

    override suspend fun resolveArtist(name: String, trackTitle: String?, albumTitle: String?): AuraResponse<ResolveArtistResponseData> = client.get("$cleanBaseUrl/resolve/artist") {
        parameter("name", name)
        trackTitle?.let { parameter("track_title", it) }
        albumTitle?.let { parameter("album_title", it) }
    }.body()

    override suspend fun resolveAlbum(title: String, artistName: String?, trackTitle: String?): AuraResponse<ResolveAlbumResponseData> = client.get("$cleanBaseUrl/resolve/album") {
        parameter("title", title)
        artistName?.let { parameter("artist_name", it) }
        trackTitle?.let { parameter("track_title", it) }
    }.body()

    override suspend fun createDownload(token: String, request: DownloadRequestDto): AuraResponse<DownloadCreateResponseData> = client.post("$cleanBaseUrl/downloads") {
        header("Authorization", token)
        contentType(ContentType.Application.Json)
        setBody(request)
    }.body()

    override suspend fun listDownloads(
        token: String,
        status: String?,
        limit: Int,
        cursor: String?
    ): AuraResponse<DownloadJobListResponseData> = client.get("$cleanBaseUrl/downloads") {
        header("Authorization", token)
        status?.let { parameter("status", it) }
        parameter("limit", limit)
        cursor?.let { parameter("cursor", it) }
    }.body()

    override suspend fun retryDownload(token: String, jobId: String): AuraResponse<DownloadCreateResponseData> = client.post("$cleanBaseUrl/downloads/$jobId/retry") {
        header("Authorization", token)
    }.body()

    override suspend fun resolveDownload(
        token: String,
        jobId: String,
        request: ResolveDownloadRequestDto
    ): AuraResponse<DownloadCreateResponseData> = client.post("$cleanBaseUrl/downloads/$jobId/resolve") {
        header("Authorization", token)
        contentType(ContentType.Application.Json)
        setBody(request)
    }.body()

    override suspend fun searchCandidates(
        token: String,
        artist: String?,
        title: String?,
        query: String?,
        limit: Int
    ): AuraResponse<CandidatesQueryResponseData> = client.get("$cleanBaseUrl/downloads/candidates") {
        header("Authorization", token)
        artist?.let { parameter("artist", it) }
        title?.let { parameter("title", it) }
        query?.let { parameter("query", it) }
        parameter("limit", limit)
    }.audioVersionBody()

    override suspend fun searchSoundCloudCandidates(
        token: String,
        artist: String?,
        title: String?,
        query: String?,
        durationMs: Long?,
        limit: Int
    ): AuraResponse<CandidatesQueryResponseData> = client.get("$cleanBaseUrl/downloads/soundcloud/candidates") {
        header("Authorization", token)
        artist?.let { parameter("artist", it) }
        title?.let { parameter("title", it) }
        query?.let { parameter("query", it) }
        durationMs?.takeIf { it > 0L }?.let { parameter("duration_ms", it) }
        parameter("limit", limit)
    }.audioVersionBody()

    override suspend fun reassignAudio(
        token: String,
        request: ReassignAudioRequestDto
    ): AuraResponse<DownloadCreateResponseData> = client.post("$cleanBaseUrl/downloads/reassign") {
        header("Authorization", token)
        contentType(ContentType.Application.Json)
        setBody(request)
    }.audioVersionBody()

    override suspend fun getJobStatus(token: String, jobId: String): AuraResponse<JobStatusResponseData> = client.get("$cleanBaseUrl/jobs/$jobId") {
        header("Authorization", token)
    }.body()

    override suspend fun uploadCookies(token: String, request: CookieUploadRequestDto): AuraResponse<CookieUploadResponseData> = client.post("$cleanBaseUrl/me/settings/cookies") {
        header("Authorization", token)
        contentType(ContentType.Application.Json)
        setBody(request)
    }.body()

    override suspend fun downloadFile(token: String, jobId: String): HttpResponse = client.get("$cleanBaseUrl/downloads/$jobId/file") {
        header("Authorization", token)
    }

    override suspend fun deleteDownloadJob(token: String, jobId: String): HttpResponse = client.delete("$cleanBaseUrl/downloads/$jobId") {
        header("Authorization", token)
    }

    override suspend fun bootstrap(token: String, request: BootstrapRequestDto): AuraResponse<BootstrapResponseDto> = client.post("$cleanBaseUrl/me/sync/bootstrap") {
        header("Authorization", token)
        contentType(ContentType.Application.Json)
        setBody(request)
    }.body()

    override suspend fun pushBatch(token: String, request: PushBatchRequestDto): AuraResponse<PushBatchResponseDto> = client.post("$cleanBaseUrl/me/sync/push-batch") {
        header("Authorization", token)
        contentType(ContentType.Application.Json)
        setBody(request)
        timeout {
            requestTimeoutMillis = 120_000L
            socketTimeoutMillis = 60_000L
        }
    }.body()

    override suspend fun pullBatch(token: String, request: PullBatchRequestDto): AuraResponse<PullBatchResponseDto> = client.post("$cleanBaseUrl/me/sync/pull-batch") {
        header("Authorization", token)
        contentType(ContentType.Application.Json)
        setBody(request)
        timeout {
            requestTimeoutMillis = 120_000L
            socketTimeoutMillis = 60_000L
        }
    }.body()

    override suspend fun getPlaylists(token: String): AuraResponse<List<PlaylistResponse>> = client.get("$cleanBaseUrl/me/playlists") {
        header("Authorization", token)
    }.body()

    override suspend fun getPlaylistSnapshot(token: String): AuraResponse<PlaylistSnapshotResponse> =
        client.get("$cleanBaseUrl/me/playlists/snapshot") {
            header("Authorization", token)
        }.body()

    override suspend fun setPlaylistSource(token: String, id: String, request: PlaylistSourceRequest): HttpResponse =
        client.put("$cleanBaseUrl/me/playlists") {
            url { appendPathSegments(id, "source", encodeSlash = true) }
            header("Authorization", token)
            contentType(ContentType.Application.Json)
            setBody(request)
        }

    override suspend fun commitPlaylistRefresh(token: String, id: String, request: PlaylistRefreshRequest): HttpResponse =
        client.post("$cleanBaseUrl/me/playlists") {
            url { appendPathSegments(id, "refresh", encodeSlash = true) }
            header("Authorization", token)
            contentType(ContentType.Application.Json)
            setBody(request)
        }

    override suspend fun getPlaylistAcquisitions(token: String, id: String): AuraResponse<List<PlaylistAcquisitionStatus>> =
        client.get("$cleanBaseUrl/me/playlists") {
            url { appendPathSegments(id, "acquisitions", encodeSlash = true) }
            header("Authorization", token)
        }.body()

    override suspend fun requestPlaylistAcquisitions(token: String, id: String, retryTrackId: String?): AuraResponse<List<PlaylistAcquisitionStatus>> =
        client.post("$cleanBaseUrl/me/playlists") {
            url { appendPathSegments(id, "acquisitions", encodeSlash = true) }
            header("Authorization", token)
            retryTrackId?.let { parameter("retry_track_id", it) }
            if (retryTrackId == null) parameter("retry_failed", true)
        }.body()

    override suspend fun getLikes(token: String): AuraResponse<List<LikeResponse>> = client.get("$cleanBaseUrl/me/likes") {
        header("Authorization", token)
    }.body()

    override suspend fun likeTrack(
        token: String,
        trackId: String,
        sourceContextType: String?,
        sourceContextId: String?
    ): AuraResponse<LikeResponse> = client.put("$cleanBaseUrl/me/tracks/$trackId/like") {
        header("Authorization", token)
        contentType(ContentType.Application.Json)
        setBody(mapOf(
            "source_context_type" to sourceContextType,
            "source_context_id" to sourceContextId
        ))
    }.body()

    override suspend fun unlikeTrack(token: String, trackId: String): AuraResponse<LikeResponse> = client.delete("$cleanBaseUrl/me/tracks/$trackId/like") {
        header("Authorization", token)
    }.body()

    override suspend fun getPlaybackSnapshot(token: String): AuraResponse<PlaybackSnapshotResponse?> = client.get("$cleanBaseUrl/me/playback-snapshot") {
        header("Authorization", token)
    }.body()

    override suspend fun updatePlaybackSnapshot(
        token: String,
        snapshot: PlaybackSnapshotResponse
    ): AuraResponse<PlaybackSnapshotResponse> = client.put("$cleanBaseUrl/me/playback-snapshot") {
        header("Authorization", token)
        contentType(ContentType.Application.Json)
        setBody(snapshot)
    }.body()

    override suspend fun getHistory(token: String): AuraResponse<HistoryResponseData> = client.get("$cleanBaseUrl/me/history") {
        header("Authorization", token)
    }.body()

    override suspend fun createPlaylist(token: String, request: PlaylistCreate): AuraResponse<PlaylistResponse> = client.post("$cleanBaseUrl/me/playlists") {
        header("Authorization", token)
        contentType(ContentType.Application.Json)
        setBody(request)
    }.body()

    override suspend fun updatePlaylist(token: String, id: String, request: PlaylistUpdate): AuraResponse<PlaylistResponse> = client.patch("$cleanBaseUrl/me/playlists/$id") {
        header("Authorization", token)
        contentType(ContentType.Application.Json)
        setBody(request)
    }.body()

    override suspend fun deletePlaylist(token: String, id: String): AuraResponse<PlaylistResponse> = client.delete("$cleanBaseUrl/me/playlists/$id") {
        header("Authorization", token)
    }.body()

    override suspend fun appendTrackToPlaylist(
        token: String,
        id: String,
        request: PlaylistItemCreate
    ): AuraResponse<PlaylistItemResponse> = client.post("$cleanBaseUrl/me/playlists/$id/tracks") {
        header("Authorization", token)
        contentType(ContentType.Application.Json)
        setBody(request)
    }.body()

    override suspend fun removeTrackFromPlaylist(
        token: String,
        id: String,
        trackId: String
    ): AuraResponse<List<PlaylistItemResponse>> = client.delete("$cleanBaseUrl/me/playlists/$id/tracks/$trackId") {
        header("Authorization", token)
    }.body()

    override suspend fun uploadSyncFile(
        token: String,
        trackId: String,
        fileBytes: ByteArray,
        mimeType: String,
        title: String?,
        artistName: String?,
        albumTitle: String?,
        durationMs: Long?,
        artistId: String?,
        albumId: String?,
        coverUri: String?,
        isrc: String?
    ): AuraResponse<SyncedFileResponseData> = client.post("$cleanBaseUrl/me/sync/files/$trackId") {
        header("Authorization", token)
        setBody(io.ktor.client.request.forms.MultiPartFormDataContent(
            io.ktor.client.request.forms.formData {
                append("file", fileBytes, io.ktor.http.Headers.build {
                    append(io.ktor.http.HttpHeaders.ContentType, mimeType)
                    append(io.ktor.http.HttpHeaders.ContentDisposition, "form-data; name=\"file\"; filename=\"$trackId.mp3\"")
                })
                if (title != null) append("title", title)
                if (artistName != null) append("artist_name", artistName)
                if (albumTitle != null) append("album_title", albumTitle)
                if (durationMs != null) append("duration_ms", durationMs.toString())
                if (artistId != null) append("artist_id", artistId)
                if (albumId != null) append("album_id", albumId)
                if (coverUri != null) append("cover_uri", coverUri)
                com.aura.music.domain.identity.normalizeIsrc(isrc)?.let { append("isrc", it) }
            }
        ))
    }.body()

    override suspend fun downloadSyncFile(token: String, trackId: String): HttpResponse = client.get("$cleanBaseUrl/me/sync/files/$trackId") {
        header("Authorization", token)
        timeout {
            requestTimeoutMillis = 600_000L // 10 minutes for large audio downloads
            socketTimeoutMillis = 180_000L  // 3 minutes socket timeout
        }
    }

    override suspend fun listSyncFiles(token: String): AuraResponse<SyncedFileListResponseData> = client.get("$cleanBaseUrl/me/sync/files") {
        header("Authorization", token)
    }.body()

    override suspend fun updateSyncFileMetadata(
        token: String,
        trackId: String,
        request: SyncedFileMetadataUpdateRequest
    ): AuraResponse<SyncedFileResponseData> = client.put("$cleanBaseUrl/me/sync/files/$trackId/metadata") {
        header("Authorization", token)
        contentType(ContentType.Application.Json)
        // A legacy server ignores replace_isrc. Omit default null metadata so it cannot clear covers/albums.
        if (request.replaceIsrc) setBody(Json.encodeToJsonElement(request)) else setBody(request)
    }.body()

    override suspend fun batchUpdateSyncFilesMetadata(
        token: String,
        items: List<SyncedFileMetadataUpdateRequest>
    ): AuraResponse<SyncedFileBatchMetadataResponse> = client.post("$cleanBaseUrl/me/sync/files/batch-metadata") {
        header("Authorization", token)
        contentType(ContentType.Application.Json)
        setBody(items)
    }.body()

    override suspend fun deleteSyncFile(token: String, trackId: String): AuraResponse<SyncedFileDeleteResponse> = client.delete("$cleanBaseUrl/me/sync/files/$trackId") {
        header("Authorization", token)
    }.body()

    override suspend fun getAppVersion(platform: String): AuraResponse<AppVersionResponseData> = 
        client.get("$cleanBaseUrl/app/version") {
            url {
                parameters.append("platform", platform)
            }
        }.body()



    companion object {
        /**
         * Helper to create a configured KtorAuraApiService.
         */
        fun createDefault(baseUrl: String = BuildConfig.API_BASE_URL): KtorAuraApiService {
            val json = Json {
                ignoreUnknownKeys = true
                coerceInputValues = true
                prettyPrint = true
                encodeDefaults = true
            }
            val client = HttpClient {
                install(ContentNegotiation) {
                    json(json)
                }
                install(HttpTimeout) {
                    requestTimeoutMillis = 300_000L // 5 minutes overall
                    connectTimeoutMillis = 30_000L  // 30 seconds to connect
                    socketTimeoutMillis = 120_000L  // 2 minutes socket timeout
                }
            }
            return KtorAuraApiService(client, baseUrl)
        }
    }
}
