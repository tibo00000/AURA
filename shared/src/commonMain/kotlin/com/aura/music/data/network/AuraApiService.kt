package com.aura.music.data.network

import io.ktor.client.statement.HttpResponse

/**
 * Common Multiplatform interface for the AURA API.
 * Defines all public catalog, download, resolve, and sync endpoints.
 */
interface AuraApiService {
    suspend fun recentCloudAudio(token: String): AuraResponse<RecentCloudAudio> = error("Cloud recency unsupported")
    suspend fun explorationMix(token: String): AuraResponse<WeeklyMixData> = error("Artist exploration unsupported")
    suspend fun registerExplorationMix(token: String, profile: WeeklyProfile, refresh: Boolean): AuraResponse<WeeklyMixData> = error("Artist exploration unsupported")
    suspend fun explorationProcedure(token: String): AuraResponse<WeeklyProcedureData> = error("Artist exploration unsupported")
    suspend fun explorationFeedback(token: String, trackId: String): AuraResponse<WeeklyFeedbackData> = error("Artist exploration unsupported")
    suspend fun setExplorationFeedback(token: String, request: WeeklyFeedbackRequest): AuraResponse<WeeklyFeedbackData> = error("Artist exploration unsupported")
    suspend fun weeklyProcedure(token: String): AuraResponse<WeeklyProcedureData> = error("Weekly procedure unsupported")
    suspend fun addWeeklyTrackToLibrary(token: String, request: WeeklyLibraryAddition): AuraResponse<SyncedFileResponseData> = error("Discovery library unsupported")
    suspend fun weeklyFeedback(token: String, trackId: String): AuraResponse<WeeklyFeedbackData> = error("Discovery feedback unsupported")
    suspend fun setWeeklyFeedback(token: String, request: WeeklyFeedbackRequest): AuraResponse<WeeklyFeedbackData> = error("Discovery feedback unsupported")
    suspend fun weeklyMix(token: String): AuraResponse<WeeklyMixData> = error("Weekly mix unsupported")
    suspend fun registerWeeklyMix(token: String, profile: WeeklyProfile, refresh: Boolean): AuraResponse<WeeklyMixData> = error("Weekly mix unsupported")
    suspend fun resolveMissingMetadata(token: String, request: MetadataResolveRequestDto): AuraResponse<MetadataResolveResultDto> = error("Metadata transition unsupported by this client")

    suspend fun search(
        query: String,
        limitTracks: Int = 10,
        limitArtists: Int = 8,
        limitAlbums: Int = 8
    ): AuraResponse<SearchResponseData>

    suspend fun getArtist(id: String): AuraResponse<ArtistDetailResponseData>

    suspend fun getAlbum(id: String): AuraResponse<AlbumDetailResponseData>

    suspend fun resolveArtist(name: String, trackTitle: String? = null, albumTitle: String? = null): AuraResponse<ResolveArtistResponseData>

    suspend fun resolveAlbum(title: String, artistName: String? = null, trackTitle: String? = null): AuraResponse<ResolveAlbumResponseData>

    suspend fun createDownload(token: String, request: DownloadRequestDto): AuraResponse<DownloadCreateResponseData>

    suspend fun listDownloads(
        token: String,
        status: String? = null,
        limit: Int = 20,
        cursor: String? = null
    ): AuraResponse<DownloadJobListResponseData>

    suspend fun retryDownload(token: String, jobId: String): AuraResponse<DownloadCreateResponseData>

    suspend fun resolveDownload(
        token: String,
        jobId: String,
        request: ResolveDownloadRequestDto
    ): AuraResponse<DownloadCreateResponseData>

    suspend fun searchCandidates(
        token: String,
        artist: String? = null,
        title: String? = null,
        query: String? = null,
        limit: Int = 10
    ): AuraResponse<CandidatesQueryResponseData>

    suspend fun searchSoundCloudCandidates(
        token: String,
        artist: String? = null,
        title: String? = null,
        query: String? = null,
        durationMs: Long? = null,
        limit: Int = 10
    ): AuraResponse<CandidatesQueryResponseData>

    suspend fun reassignAudio(
        token: String,
        request: ReassignAudioRequestDto
    ): AuraResponse<DownloadCreateResponseData>

    suspend fun getJobStatus(token: String, jobId: String): AuraResponse<JobStatusResponseData>

    suspend fun uploadCookies(token: String, request: CookieUploadRequestDto): AuraResponse<CookieUploadResponseData>

    suspend fun downloadFile(token: String, jobId: String): HttpResponse

    suspend fun deleteDownloadJob(token: String, jobId: String): HttpResponse

    suspend fun bootstrap(token: String, request: BootstrapRequestDto): AuraResponse<BootstrapResponseDto>

    suspend fun pushBatch(token: String, request: PushBatchRequestDto): AuraResponse<PushBatchResponseDto>

    suspend fun pullBatch(token: String, request: PullBatchRequestDto): AuraResponse<PullBatchResponseDto>

    suspend fun getPlaylists(token: String): AuraResponse<List<PlaylistResponse>>

    suspend fun getPlaylistSnapshot(token: String): AuraResponse<PlaylistSnapshotResponse>

    suspend fun setPlaylistSource(token: String, id: String, request: PlaylistSourceRequest): HttpResponse

    suspend fun commitPlaylistRefresh(token: String, id: String, request: PlaylistRefreshRequest): HttpResponse

    suspend fun getPlaylistAcquisitions(token: String, id: String): AuraResponse<List<PlaylistAcquisitionStatus>>

    suspend fun requestPlaylistAcquisitions(token: String, id: String, retryTrackId: String? = null): AuraResponse<List<PlaylistAcquisitionStatus>>

    suspend fun getLikes(token: String): AuraResponse<List<LikeResponse>>

    suspend fun likeTrack(
        token: String,
        trackId: String,
        sourceContextType: String? = null,
        sourceContextId: String? = null
    ): AuraResponse<LikeResponse>

    suspend fun unlikeTrack(token: String, trackId: String): AuraResponse<LikeResponse>

    suspend fun getPlaybackSnapshot(token: String): AuraResponse<PlaybackSnapshotResponse?>

    suspend fun updatePlaybackSnapshot(token: String, snapshot: PlaybackSnapshotResponse): AuraResponse<PlaybackSnapshotResponse>

    suspend fun getHistory(token: String): AuraResponse<HistoryResponseData>

    suspend fun createPlaylist(token: String, request: PlaylistCreate): AuraResponse<PlaylistResponse>

    suspend fun updatePlaylist(token: String, id: String, request: PlaylistUpdate): AuraResponse<PlaylistResponse>

    suspend fun deletePlaylist(token: String, id: String): AuraResponse<PlaylistResponse>

    suspend fun appendTrackToPlaylist(
        token: String,
        id: String,
        request: PlaylistItemCreate
    ): AuraResponse<PlaylistItemResponse>

    suspend fun removeTrackFromPlaylist(
        token: String,
        id: String,
        trackId: String
    ): AuraResponse<List<PlaylistItemResponse>>

    suspend fun uploadSyncFile(
        token: String,
        trackId: String,
        fileBytes: ByteArray,
        mimeType: String,
        title: String? = null,
        artistName: String? = null,
        albumTitle: String? = null,
        durationMs: Long? = null,
        artistId: String? = null,
        albumId: String? = null,
        coverUri: String? = null,
        isrc: String? = null
    ): AuraResponse<SyncedFileResponseData>

    suspend fun downloadSyncFile(token: String, trackId: String): HttpResponse

    suspend fun listSyncFiles(token: String): AuraResponse<SyncedFileListResponseData>

    suspend fun updateSyncFileMetadata(
        token: String,
        trackId: String,
        request: SyncedFileMetadataUpdateRequest
    ): AuraResponse<SyncedFileResponseData>

    suspend fun batchUpdateSyncFilesMetadata(
        token: String,
        items: List<SyncedFileMetadataUpdateRequest>
    ): AuraResponse<SyncedFileBatchMetadataResponse>

    suspend fun deleteSyncFile(token: String, trackId: String): AuraResponse<SyncedFileDeleteResponse>
 
    suspend fun getAppVersion(platform: String = "android"): AuraResponse<AppVersionResponseData>
}

