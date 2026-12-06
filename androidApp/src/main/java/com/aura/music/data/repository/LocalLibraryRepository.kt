package com.aura.music.data.repository

import com.aura.music.domain.identity.mergeIsrc
import com.aura.music.domain.identity.normalizeIsrc
import com.aura.music.data.network.targetIsrc
import com.aura.music.data.playlist.PlaylistRecordingIdentity
import com.aura.music.data.local.AlbumEntity
import com.aura.music.data.local.AlbumBrowseRow
import com.aura.music.data.local.AlbumDetailRow
import com.aura.music.data.local.AuraDatabase
import com.aura.music.data.local.ArtistEntity
import com.aura.music.data.local.ArtistBrowseRow
import com.aura.music.data.local.ArtistDetailRow
import com.aura.music.data.local.PlaybackSnapshotEntity
import com.aura.music.data.local.PlaylistDetailRow
import com.aura.music.data.local.PlaylistEntity
import com.aura.music.data.local.PlaylistListRow
import com.aura.music.data.local.PlaylistItemEntity
import com.aura.music.data.local.PlaylistTrackRow
import com.aura.music.data.local.RecentSearchEntity
import com.aura.music.data.local.TrackEntity
import com.aura.music.data.local.TrackLikeEntity
import com.aura.music.data.local.TrackListRow
import com.aura.music.data.local.TrackMediaLinkEntity
import com.aura.music.data.local.UserSettingsEntity
import com.aura.music.data.media.MediaStoreAudioDataSource
import com.aura.music.data.media.UriPathParser
import com.aura.music.data.network.AuraApiService
import com.aura.music.data.network.NetworkPolicyChecker
import android.util.Log
import androidx.room3.useWriterConnection
import androidx.room3.immediateTransaction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.aura.music.domain.search.LocalSearchEngine
import com.aura.music.domain.search.LocalSearchIndex
import java.util.concurrent.atomic.AtomicReference
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.ensureActive

data class LibraryDashboardSummary(
    val hasAudioPermission: Boolean,
    val roomTrackCount: Int,
    val mediaStoreTrackCount: Int,
    val playlistCount: Int,
    val recentSearchCount: Int,
    val activeSnapshot: PlaybackSnapshotEntity?,
)

data class PlaylistDetail(
    val summary: PlaylistDetailRow,
    val tracks: List<PlaylistTrackRow>,
)

data class ArtistDetail(
    val summary: ArtistDetailRow,
    val topTracks: List<TrackListRow>,
    val albums: List<AlbumBrowseRow>,
)

data class AlbumDetail(
    val summary: AlbumDetailRow,
    val tracks: List<TrackListRow>,
)

class LocalLibraryRepository(
    private val database: AuraDatabase,
    private val mediaStoreAudioDataSource: MediaStoreAudioDataSource,
    private val syncRepositoryProvider: () -> SyncRepository,
    private val cloudFileRepositoryProvider: (() -> CloudFileRepository)? = null,
    private val apiService: AuraApiService,
    private val context: android.content.Context,
) {
    private val repositoryScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    internal val weeklyMixSession get() = com.aura.music.core.AuthSessionManager.getInstance(context)

    suspend fun loadWeeklyMix(register: Boolean = false, refresh: Boolean = false): com.aura.music.data.network.WeeklyMixData = withContext(Dispatchers.IO) {
        val auth = weeklyMixSession
        val owner = auth.captureScope()
        val lease = auth.validSession(scope = owner)
        val response = if (register || refresh) {
            // Apply the server's discovery visibility before building library exclusions.
            cloudFileRepositoryProvider?.invoke()?.getOrFetchCloudFiles(forceRefresh = true)?.getOrThrow()
            val all = database.trackDao().getAllTracks()
            check(all.size <= 50000) { "Bibliothèque trop grande pour ce premier mix expérimental." }
            val liked = database.trackDao().getLikedTracks()
            val recent = getRecentPlaybackHistory(50)
            val identities = database.trackArtistDao().getArtistIdentities().associateBy { it.id }
            val credits = database.trackArtistDao().getAllCredits().groupBy { it.trackId }
            val weights = linkedMapOf<String, Int>()
            fun add(rows: List<TrackListRow>, weight: Int) {
                for (row in rows) {
                    val ids = credits[row.id]?.map { it.artistId }.orEmpty().ifEmpty { listOfNotNull(row.artistId) }
                    for (id in ids) weights[id] = weights.getOrDefault(id, 0) + weight
                }
            }
            add(liked, 4); add(recent, 8)
            if (weights.isEmpty()) add(all, 1)
            val seeds = weights.entries.sortedWith(compareByDescending<Map.Entry<String,Int>> { it.value }.thenBy { it.key })
                .mapNotNull { (id, _) -> identities[id]?.let { artist ->
                    val parts = runCatching { String(java.util.Base64.getUrlDecoder().decode(id.removePrefix("art_")), Charsets.UTF_8).split(':') }.getOrNull()
                    val deezerId = parts?.takeIf { it.size == 4 && it[1] == "artist" && it[2] == "deezer" }?.get(3)?.takeIf { it.matches(Regex("[1-9][0-9]*")) }
                    com.aura.music.data.network.WeeklySeed(artist.name.take(250), deezerId)
                } }.distinctBy { it.deezerId ?: "name:${it.name.lowercase()}" }.take(20)
            apiService.registerWeeklyMix(lease.bearer, com.aura.music.data.network.WeeklyProfile(
                seeds, all.map { it.id }.distinct().take(50000), all.map { it.title.take(250) }.filter { it.isNotBlank() }.distinct().take(50000),
                all.mapNotNull { track -> normalizeIsrc(track.isrc)?.let { code ->
                    com.aura.music.data.network.WeeklyKnownTrack(track.id, track.title.take(250), code)
                } }.take(50000)), refresh)
        } else apiService.weeklyMix(lease.bearer)
        if (!auth.isCurrent(owner)) throw com.aura.music.core.SessionUnavailableException()
        response.data?.takeIf { response.error == null } ?: error("Le mix est temporairement indisponible.")
    }

    suspend fun addWeeklyTrackToLibrary(trackId: String) = withContext(Dispatchers.IO) {
        val owner = weeklyMixSession.captureScope()
        val lease = weeklyMixSession.validSession(scope = owner)
        val response = apiService.addWeeklyTrackToLibrary(lease.bearer, com.aura.music.data.network.WeeklyLibraryAddition(trackId))
        check(weeklyMixSession.isCurrent(owner))
        check(response.error == null && response.data?.libraryVisible != false && response.data != null)
        cloudFileRepositoryProvider?.invoke()?.getOrFetchCloudFiles(forceRefresh = true)?.getOrThrow()
        check(weeklyMixSession.isCurrent(owner))
    }

    suspend fun weeklyFeedback(trackId: String, vote: Int? = null) = withContext(Dispatchers.IO) {
        val owner = weeklyMixSession.captureScope()
        val lease = weeklyMixSession.validSession(scope = owner)
        val response = if (vote == null) apiService.weeklyFeedback(lease.bearer, trackId)
            else apiService.setWeeklyFeedback(lease.bearer, com.aura.music.data.network.WeeklyFeedbackRequest(trackId, vote))
        check(weeklyMixSession.isCurrent(owner))
        val result = response.data?.takeIf { response.error == null } ?: error("Avis indisponible")
        if (vote == 1) cloudFileRepositoryProvider?.invoke()?.getOrFetchCloudFiles(forceRefresh = true)?.getOrThrow()
        check(weeklyMixSession.isCurrent(owner))
        result
    }

    suspend fun weeklyMixQueue(mix: com.aura.music.data.network.WeeklyMixData, withFavorites: Boolean): List<TrackListRow> = withContext(Dispatchers.IO) {
        val owner = weeklyMixSession.captureScope()
        val current = loadWeeklyMix()
        check(current.status == "ready" && current.week == mix.week && current.tracks.map { it.id } == mix.tracks.map { it.id }) { "Le mix est en préparation." }
        cloudFileRepositoryProvider?.invoke()?.getOrFetchCloudFiles(forceRefresh = true)?.getOrThrow()
        check(weeklyMixSession.isCurrent(owner))
        val rows = current.tracks.filter { it.feedback != -1 }.map { database.trackDao().getTrackById(it.id) ?: error("La bibliothèque est en cours de synchronisation.") }
        check(rows.isNotEmpty())
        val queue = if (withFavorites) {
            val favorites = database.trackDao().getLikedTracks()
            val favoriteIds = favorites.mapTo(hashSetOf()) { it.id }
            val distinct = com.aura.music.domain.identity.distinctMusicalRepresentatives(favorites + rows, { it.id }, { it.isrc })
            com.aura.music.domain.player.discoverySequence(distinct.filter { it.id !in favoriteIds }, distinct.filter { it.id in favoriteIds })
                .ifEmpty { favorites.shuffled() }
        } else rows
        check(weeklyMixSession.isCurrent(owner))
        queue
    }

    suspend fun weeklyProcedure() = withContext(Dispatchers.IO) {
        val owner = weeklyMixSession.captureScope()
        val lease = weeklyMixSession.validSession(scope = owner)
        val response = apiService.weeklyProcedure(lease.bearer)
        check(weeklyMixSession.isCurrent(owner))
        response.data?.takeIf { response.error == null } ?: error("Préparation indisponible")
    }
    private val syncRepository: SyncRepository get() = syncRepositoryProvider()
    private val searchIndexRef = AtomicReference<LocalSearchIndex?>(null)
    private val searchIndexLock = Any()
    private val searchIndexBuildMutex = Mutex()
    private val _searchIndexRevision = MutableStateFlow(0L)
    val searchIndexRevision = _searchIndexRevision.asStateFlow()

    private val localMediaScanner by lazy {
        com.aura.music.data.media.LocalMediaScanner(
            database = database,
            mediaStoreAudioDataSource = mediaStoreAudioDataSource,
            context = context,
            onInvalidateSearchIndex = { invalidateSearchIndex() },
            inFlightCloudTrackIdsProvider = { cloudFileRepositoryProvider?.invoke()?.inFlightTrackIds ?: emptySet() }
        )
    }

    private val audioMetadataEditor by lazy {
        com.aura.music.data.metadata.AudioMetadataEditor(
            database = database,
            context = context,
            onInvalidateSearchIndex = { invalidateSearchIndex() }
        )
    }

    private val playlistManager by lazy {
        PlaylistManager(
            database = database,
            syncRepositoryProvider = syncRepositoryProvider,
            ensureTrackExists = { trackId, title, artistName, albumTitle, durationMs, coverUri, contextType, isrc ->
                ensureTrackEntityExistsInTx(
                    trackId = trackId,
                    title = title,
                    artistName = artistName,
                    albumTitle = albumTitle,
                    durationMs = durationMs,
                    coverUri = coverUri,
                    contextType = contextType,
                    isrc = isrc,
                )
            },
            cloudFileRepositoryProvider = cloudFileRepositoryProvider,
            context = context
        )
    }

    private fun getAuthToken(): String = com.aura.music.core.AuthSessionManager.getInstance(context).getBearerHeader()

    suspend fun getOrBuildSearchIndex(): LocalSearchIndex {
        synchronized(searchIndexLock) { searchIndexRef.get()?.let { return it } }
        return withContext(Dispatchers.Default) {
            searchIndexBuildMutex.withLock {
                var ready: LocalSearchIndex? = null
                while (ready == null) {
                    kotlin.coroutines.coroutineContext.ensureActive()
                    val revision = synchronized(searchIndexLock) {
                        ready = searchIndexRef.get()
                        _searchIndexRevision.value
                    }
                    if (ready != null) break
                    val tracks = database.trackDao().getAllTracks()
                    val artists = database.artistDao().getAllBrowseArtists()
                    val albums = database.albumDao().getAllBrowseAlbums()
                    val built = LocalSearchIndex.build(tracks, artists, albums)
                    synchronized(searchIndexLock) {
                        if (_searchIndexRevision.value == revision) {
                            searchIndexRef.set(built)
                            ready = built
                        }
                    }
                }
                requireNotNull(ready)
            }
        }
    }

    fun invalidateSearchIndex() = synchronized(searchIndexLock) {
        searchIndexRef.set(null)
        _searchIndexRevision.value += 1L
    }
    suspend fun ensureDefaults() = withContext(Dispatchers.IO) {
        if (database.userSettingsDao().getSettings() == null) {
            database.userSettingsDao().insertOrReplace(
                UserSettingsEntity(
                    id = DEFAULT_SETTINGS_ID,
                    syncEnabled = false,
                    onlineSearchEnabled = true,
                    onlineSearchNetworkPolicy = "wifi_only",
                    statsSyncNetworkPolicy = "wifi_only",
                    lastSyncAt = null,
                ),
            )
        }
        sweepCorruptOrMissingMediaLinks()
    }

    /**
     * Cold-start O(1) cleanup: sweeps track_media_links to detect missing or 0-byte stub files
     * and atomically purges their media links in Room so they can fallback to cloud streaming.
     * Includes strict guards against unmounted or temporarily inaccessible storage to prevent false positive data loss.
     */
    suspend fun sweepCorruptOrMissingMediaLinks() = withContext(Dispatchers.IO) {
        val downloads = java.io.File(context.filesDir, "downloads")
        if (!downloads.isDirectory || !downloads.canRead()) return@withContext
        for (observed in database.trackDao().getAllMediaLinks()) {
            if (!UriPathParser.isContentUri(observed.contentUri)) {
                com.aura.music.data.media.TrackMediaCoordinator.shared.purgeObserved(database, downloads, observed)
            }
        }
    }

    private suspend fun shouldSyncDirectly(): Boolean {
        val settings = database.userSettingsDao().getSettings()
        return settings != null && settings.syncEnabled && NetworkPolicyChecker.isConnected(context)
    }

    private var ongoingScanDeferred: kotlinx.coroutines.Deferred<Int>? = null
    private val scanLock = Any()

    suspend fun refreshLocalMediaIndex(): Int {
        val deferred = synchronized(scanLock) {
            val existing = ongoingScanDeferred
            if (existing != null && existing.isActive) {
                existing
            } else {
                val newDeferred = repositoryScope.async {
                    try {
                        localMediaScanner.syncLocalMedia()
                    } finally {
                        synchronized(scanLock) {
                            if (ongoingScanDeferred === this) {
                                ongoingScanDeferred = null
                            }
                        }
                    }
                }
                ongoingScanDeferred = newDeferred
                newDeferred
            }
        }
        return try {
            deferred.await()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        }
    }

    fun hasAudioPermission(): Boolean = mediaStoreAudioDataSource.hasReadPermission()

    suspend fun getTrackCount(): Int =
        withContext(Dispatchers.IO) { database.trackDao().getTrackCount() }

    suspend fun getLibraryDashboardSummary(): LibraryDashboardSummary = withContext(Dispatchers.IO) {
        coroutineScope {
            val hasPermission = mediaStoreAudioDataSource.hasReadPermission()
            val roomTrackCountDeferred = async { database.trackDao().getTrackCount() }
            val playlistCountDeferred = async { database.playlistDao().getPlaylistCount() }
            val recentSearchCountDeferred = async { database.recentSearchDao().getRecentSearchCount() }
            val snapshotDeferred = async { database.playbackSnapshotDao().getActiveSnapshot() }
            val mediaCountDeferred = async {
                if (hasPermission) {
                    mediaStoreAudioDataSource.getLocalAudioFiles().size
                } else {
                    0
                }
            }

            LibraryDashboardSummary(
                hasAudioPermission = hasPermission,
                roomTrackCount = roomTrackCountDeferred.await(),
                mediaStoreTrackCount = mediaCountDeferred.await(),
                playlistCount = playlistCountDeferred.await(),
                recentSearchCount = recentSearchCountDeferred.await(),
                activeSnapshot = snapshotDeferred.await(),
            )
        }
    }

    suspend fun getRecentTracks(limit: Int = 12): List<TrackListRow> =
        withContext(Dispatchers.IO) { database.trackDao().getRecentTracks(limit) }

    /** Persist target metadata for history/restoration, never the URI or identity of an equivalent audio. */
    internal suspend fun rememberPlaybackTargets(tracks: List<com.aura.music.domain.player.QueuedTrack>, isCurrent: () -> Boolean) = withContext(Dispatchers.IO) {
        database.useWriterConnection { transactor ->
            transactor.immediateTransaction {
                for (track in tracks.distinctBy { it.trackId }) {
                    if (!isCurrent()) return@immediateTransaction
                    ensureTrackEntityExistsInTx(track.trackId, track.title, track.artistName, track.albumTitle,
                        track.durationMs, track.coverUri, "online_playback", isrc = track.isrc)
                }
            }
        }
    }

    suspend fun recordHistoryItem(
        trackId: String,
        contextType: String? = null,
        contextId: String? = null
    ) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val historyId = "history_item:${UUID.randomUUID()}"
        syncRepository.recordLocalOperation(
            entityType = "history_item",
            entityId = historyId,
            operationType = "create",
            payload = mapOf(
                "track_id" to trackId,
                "played_at" to formatMillisToIsoDate(now),
                "completion_percent" to 1.0,
                "was_skipped" to false,
                "source_context_type" to contextType,
                "source_context_id" to contextId
            )
        )
    }

    suspend fun getRecentPlaybackHistory(limit: Int = 12): List<TrackListRow> = withContext(Dispatchers.IO) {
        if (shouldSyncDirectly()) {
            try {
                val response = apiService.getHistory(getAuthToken())
                val data = response.data
                if (response.error == null && data != null) {
                    val historyItems = data.items.take(limit)
                    val tracks = historyItems.mapNotNull { item ->
                        database.trackDao().getTrackById(item.trackId)
                    }
                    return@withContext tracks
                }
            } catch (e: Exception) {
                Log.e("LocalLibraryRepository", "Failed to fetch live playback history: ${e.message}", e)
            }
        }
        database.trackDao().getRecentTracks(limit)
    }

    suspend fun getAllTracks(): List<TrackListRow> =
        withContext(Dispatchers.IO) { database.trackDao().getAllTracks() }

    suspend fun getTrackById(trackId: String): TrackListRow? =
        withContext(Dispatchers.IO) { database.trackDao().getTrackById(trackId) }

    fun observeLikedTracks() = database.trackDao().getLikedTracksFlow().distinctUntilChanged()

    suspend fun getLikedTrackCount(): Int =
        withContext(Dispatchers.IO) { database.trackDao().getLikedTrackCount() }

    suspend fun getLikedTracks(): List<TrackListRow> =
        withContext(Dispatchers.IO) { database.trackDao().getLikedTracks() }

    suspend fun getDownloadedTracks(): List<TrackListRow> =
        withContext(Dispatchers.IO) { database.trackDao().getDownloadedTracks() }

    suspend fun getRecentDownloadedTracks(limit: Int = 4): List<TrackListRow> =
        withContext(Dispatchers.IO) { database.trackDao().getRecentDownloadedTracks(limit) }

    suspend fun searchLocalTracks(query: String, limit: Int = 12): List<TrackListRow> =
        withContext(Dispatchers.Default) {
            val trimmed = query.trim()
            if (trimmed.isBlank()) {
                emptyList()
            } else {
                val index = getOrBuildSearchIndex()
                LocalSearchEngine.searchTracks(
                    index = index,
                    query = trimmed,
                    limit = limit
                )
            }
        }

    suspend fun upsertCloudTrackPlaceholder(
        title: String,
        artistName: String,
        albumTitle: String? = null,
        durationMs: Long? = null,
        coverUri: String? = null,
        isrc: String? = null,
        provider: String? = null,
        providerId: String? = null,
    ): String = withContext(Dispatchers.IO) {
        val normArtist = normalize(artistName)
        val normTitle = normalize(title)
        val cleanArtist = normArtist.filter { it.isLetterOrDigit() || it == '_' }
        val cleanTitle = normTitle.filter { it.isLetterOrDigit() || it == '_' }
        val reference = PlaylistRecordingIdentity.from(provider, providerId)
        var trackId = reference?.canonicalId ?: "trk_cloud_${cleanArtist}_${cleanTitle}".take(64)
        val previous = database.trackDao().getTrackById(trackId)
        if (reference == null && previous != null &&
            (com.aura.music.domain.identity.compareMusicalIdentity(previous.isrc, isrc) == com.aura.music.domain.identity.MusicalComparison.DISTINCT ||
                (!albumTitle.isNullOrBlank() && !previous.albumTitle.isNullOrBlank() && albumTitle != previous.albumTitle))) {
            trackId = "trk_cloud_${java.util.UUID.randomUUID()}"
        }

        val existing = database.trackDao().getTrackById(trackId)
        if (existing != null) {
            val raw = database.trackDao().getRawTrackById(trackId)
            if (raw != null) {
                val code = mergeIsrc(raw.isrc, isrc)
                if (code.value != raw.isrc) database.trackDao().upsertTrack(raw.copy(isrc = code.value))
            }
            return@withContext trackId
        }

        val now = System.currentTimeMillis()
        val artistId = "art_cloud_${cleanArtist}".take(64)
        val albumId = albumTitle?.takeIf { it.isNotBlank() }?.let { "alb_cloud_${normalize(it).filter { it.isLetterOrDigit() || it == '_' }}".take(64) }

        database.artistDao().insertArtistsIgnore(
            listOf(
                com.aura.music.data.local.ArtistEntity(
                    id = artistId,
                    name = artistName,
                    normalizedName = normArtist,
                    pictureUri = coverUri,
                    createdAt = now,
                    updatedAt = now,
                )
            )
        )

        if (albumId != null && !albumTitle.isNullOrBlank()) {
            database.albumDao().insertAlbumsIgnore(
                listOf(
                    com.aura.music.data.local.AlbumEntity(
                        id = albumId,
                        primaryArtistId = artistId,
                        title = albumTitle,
                        normalizedTitle = normalize(albumTitle),
                        coverUri = coverUri,
                        createdAt = now,
                        updatedAt = now,
                    )
                )
            )
        }

        database.trackDao().upsertTrack(
            com.aura.music.data.local.TrackEntity(
                id = trackId,
                isrc = normalizeIsrc(isrc),
                primaryArtistId = artistId,
                albumId = albumId,
                title = title,
                normalizedTitle = normTitle,
                displayArtistName = artistName,
                displayAlbumTitle = albumTitle,
                durationMs = durationMs,
                coverUri = coverUri,
                canonicalAudioSourceType = "cloud",
                isLiked = false,
                isDownloadedByAura = false, // Pas de téléchargement local automatique sur le téléphone
                createdAt = now,
                updatedAt = now,
            )
        )

        trackId
    }

    suspend fun saveRecentSearch(query: String) = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) {
            return@withContext
        }

        database.recentSearchDao().upsert(
            RecentSearchEntity(
                id = "recent-search:${normalize(trimmed)}",
                query = trimmed,
                searchedAt = System.currentTimeMillis(),
            ),
        )
        database.recentSearchDao().trimTo(10)
    }

    suspend fun getRecentQueries(limit: Int = 10): List<String> =
        withContext(Dispatchers.IO) { database.recentSearchDao().getRecentQueries(limit) }

    fun observePlaylistSourceProviders(userId: String): Flow<Map<String, String>> =
        database.playlistDao().observePlaylistSourceProviders(userId).map { rows ->
            rows.mapNotNull { row -> row.sourceProvider?.let { row.playlistId to it } }.toMap()
        }.distinctUntilChanged()

    suspend fun getPlaylists(): List<PlaylistListRow> =
        withContext(Dispatchers.IO) { database.playlistDao().getPlaylists() }

    suspend fun getPlaylists(limit: Int): List<PlaylistListRow> =
        withContext(Dispatchers.IO) { database.playlistDao().getPlaylists(limit) }

    suspend fun getPlaylistCoverPreviews(playlistId: String): List<String> =
        withContext(Dispatchers.IO) { database.playlistDao().getPlaylistCoverPreviews(playlistId) }

    suspend fun getBrowseArtists(limit: Int = 8): List<ArtistBrowseRow> =
        withContext(Dispatchers.IO) { database.artistDao().getBrowseArtists(limit) }

    suspend fun getAllBrowseArtists(): List<ArtistBrowseRow> =
        withContext(Dispatchers.IO) { database.artistDao().getAllBrowseArtists() }

    suspend fun getBrowseAlbums(limit: Int = 8): List<AlbumBrowseRow> =
        withContext(Dispatchers.IO) { database.albumDao().getBrowseAlbums(limit) }

    suspend fun getAllBrowseAlbums(): List<AlbumBrowseRow> =
        withContext(Dispatchers.IO) { database.albumDao().getAllBrowseAlbums() }

    suspend fun searchLocalArtists(query: String, limit: Int = 8): List<ArtistBrowseRow> =
        withContext(Dispatchers.Default) {
            val trimmed = query.trim()
            if (trimmed.isBlank()) {
                emptyList()
            } else {
                val index = getOrBuildSearchIndex()
                LocalSearchEngine.searchArtists(
                    index = index,
                    query = trimmed,
                    limit = limit
                )
            }
        }

    suspend fun searchLocalAlbums(query: String, limit: Int = 8): List<AlbumBrowseRow> =
        withContext(Dispatchers.Default) {
            val trimmed = query.trim()
            if (trimmed.isBlank()) {
                emptyList()
            } else {
                val index = getOrBuildSearchIndex()
                LocalSearchEngine.searchAlbums(
                    index = index,
                    query = trimmed,
                    limit = limit
                )
            }
        }

    suspend fun getArtistDetail(
        artistId: String,
        topTrackLimit: Int = 8,
        albumLimit: Int = 12,
    ): ArtistDetail? = withContext(Dispatchers.IO) {
        val summary = database.artistDao().getArtistDetail(artistId) ?: return@withContext null
        ArtistDetail(
            summary = summary,
            topTracks = database.trackDao().getTracksForArtist(artistId, topTrackLimit),
            albums = database.albumDao().getAlbumsForArtist(artistId, albumLimit),
        )
    }

    suspend fun getAlbumDetail(albumId: String): AlbumDetail? = withContext(Dispatchers.IO) {
        val summary = database.albumDao().getAlbumDetail(albumId) ?: return@withContext null
        AlbumDetail(
            summary = summary,
            tracks = database.trackDao().getTracksForAlbum(albumId),
        )
    }

    suspend fun getTracksForAlbum(albumId: String): List<TrackListRow> = withContext(Dispatchers.IO) {
        database.trackDao().getTracksForAlbum(albumId)
    }

    suspend fun getTracksForAlbumByText(albumTitle: String, artistName: String): List<TrackListRow> = withContext(Dispatchers.IO) {
        database.trackDao().getTracksForAlbumByText(albumTitle, artistName)
    }

    suspend fun getAlbumByTitleAndArtist(title: String, artistName: String): AlbumBrowseRow? = withContext(Dispatchers.IO) {
        database.albumDao().getAlbumByTitleAndArtist(title, artistName)
    }

    suspend fun getArtistIdByName(artistName: String): String? = withContext(Dispatchers.IO) {
        val normalized = normalize(artistName)
        database.artistDao().getArtistByNormalizedName(normalized)?.id
            ?: database.artistDao().searchArtists(artistName, 1).firstOrNull()?.id
    }

    suspend fun getAlbumIdByTitleAndArtist(title: String, artistName: String?): String? = withContext(Dispatchers.IO) {
        if (!artistName.isNullOrBlank()) {
            database.albumDao().getAlbumByTitleAndArtist(title, artistName)?.id
                ?: database.albumDao().searchAlbums(title, 1).firstOrNull()?.id
        } else {
            database.albumDao().searchAlbums(title, 1).firstOrNull()?.id
        }
    }

    suspend fun getPlaylistDetail(playlistId: String): PlaylistDetail? =
        playlistManager.getPlaylistDetail(playlistId)

    fun observePlaylistDetail(playlistId: String): Flow<PlaylistDetail?> =
        combine(
            database.playlistDao().observePlaylist(playlistId),
            database.playlistDao().getPlaylistTracksFlow(playlistId),
        ) { parent, tracks ->
            parent?.let {
                PlaylistDetail(PlaylistDetailRow(it.id, it.name, it.coverUri, it.isPinned, tracks.size, it.updatedAt), tracks)
            }
        }.distinctUntilChanged()

    suspend fun createPlaylist(name: String, isCurrent: () -> Boolean = { true }): String =
        playlistManager.createPlaylist(name, isCurrent)

    suspend fun renamePlaylist(playlistId: String, name: String) =
        playlistManager.renamePlaylist(playlistId, name)

    suspend fun deletePlaylist(playlistId: String) =
        playlistManager.deletePlaylist(playlistId)

    suspend fun addTrackToPlaylist(
        playlistId: String,
        trackId: String,
        contextType: String = "playlist_detail",
        allowDuplicate: Boolean = false,
        title: String? = null,
        artistName: String? = null,
        albumTitle: String? = null,
        durationMs: Long? = null,
        coverUri: String? = null,
        isrc: String? = null,
        isCurrent: () -> Boolean = { true },
    ): AddToPlaylistResult = playlistManager.addTrackToPlaylist(
        playlistId = playlistId,
        trackId = trackId,
        contextType = contextType,
        allowDuplicate = allowDuplicate,
        title = title,
        artistName = artistName,
        albumTitle = albumTitle,
        durationMs = durationMs,
        coverUri = coverUri,
        isCurrent = isCurrent,
        isrc = isrc,
    )

    suspend fun removeTrackFromPlaylist(playlistId: String, playlistItemId: String) =
        playlistManager.removeTrackFromPlaylist(playlistId, playlistItemId)

    suspend fun deduplicatePlaylist(playlistId: String): Int =
        playlistManager.deduplicatePlaylist(playlistId)

    suspend fun movePlaylistItem(
        playlistId: String,
        playlistItemId: String,
        moveBy: Int,
    ) = playlistManager.movePlaylistItem(playlistId, playlistItemId, moveBy)

    suspend fun getPlaylistTrackQueue(playlistId: String): List<TrackListRow> =
        playlistManager.getPlaylistTrackQueue(playlistId)

    suspend fun getPlaylistCandidateTracks(): List<TrackListRow> =
        withContext(Dispatchers.IO) { database.trackDao().getAllTracks() }

    suspend fun getSettings(): UserSettingsEntity? =
        withContext(Dispatchers.IO) { database.userSettingsDao().getSettings() }

    suspend fun setSyncEnabled(enabled: Boolean) = withContext(Dispatchers.IO) {
        database.userSettingsDao().updateSyncEnabled(enabled)
        // If enabling sync, record it and trigger immediate sync
        if (enabled) {
            recordUserSettingsMutation()
            syncRepository.schedulePeriodicSync()
        }
    }

    suspend fun setOnlineSearchEnabled(enabled: Boolean) = withContext(Dispatchers.IO) {
        database.userSettingsDao().updateOnlineSearchEnabled(enabled)
        recordUserSettingsMutation()
    }

    suspend fun setOnlineSearchNetworkPolicy(policy: String) = withContext(Dispatchers.IO) {
        database.userSettingsDao().updateOnlineSearchNetworkPolicy(policy)
        recordUserSettingsMutation()
    }

    suspend fun setStatsSyncNetworkPolicy(policy: String) = withContext(Dispatchers.IO) {
        database.userSettingsDao().updateStatsSyncNetworkPolicy(policy)
        recordUserSettingsMutation()
    }

    private suspend fun recordUserSettingsMutation() {
        val settings = database.userSettingsDao().getSettings() ?: return
        syncRepository.recordLocalOperation(
            entityType = "user_settings",
            entityId = DEFAULT_SETTINGS_ID,
            operationType = "set",
            payload = mapOf(
                "online_search_enabled" to settings.onlineSearchEnabled,
                "online_search_network_policy" to settings.onlineSearchNetworkPolicy,
                "stats_sync_network_policy" to settings.statsSyncNetworkPolicy
            )
        )
    }

    /**
     * Garantit qu'une TrackEntity (ainsi que ses ArtistEntity et AlbumEntity dépendants)
     * existe dans Room avant l'insertion d'un like ou d'un item de playlist pour une source distante.
     * Doit être appelée au sein d'une transaction SQLite immédiate.
     */
    suspend fun ensureTrackEntityExistsInTx(
        trackId: String,
        title: String? = null,
        artistName: String? = null,
        albumTitle: String? = null,
        durationMs: Long? = null,
        coverUri: String? = null,
        contextType: String? = null,
        now: Long = System.currentTimeMillis(),
        isrc: String? = null,
    ) {
        val existing = database.trackDao().getRawTrackById(trackId)
        if (existing != null) {
            val updated = existing.copy(isrc = mergeIsrc(existing.isrc, isrc).value, coverUri = existing.coverUri ?: coverUri)
            if (updated != existing) database.trackDao().upsertTrack(updated.copy(updatedAt = now))
            return
        }

        val resolvedCloudItem = if (trackId.startsWith("track:cloud:")) {
            cloudFileRepositoryProvider?.invoke()?.getCachedCloudFile(trackId)
        } else null

        val effectiveTitle = title?.ifBlank { null } ?: resolvedCloudItem?.title ?: "Unknown Title"
        val effectiveArtist = artistName?.ifBlank { null } ?: resolvedCloudItem?.artistName ?: "Unknown artist"
        val effectiveAlbum = albumTitle?.ifBlank { null } ?: resolvedCloudItem?.albumTitle
        val effectiveDuration = durationMs ?: resolvedCloudItem?.durationMs ?: 0L
        val effectiveCoverUri = coverUri ?: (if (trackId.startsWith("track:cloud:")) resolvedCloudItem?.coverUri else null)

        val cleanArtistName = effectiveArtist.trim().ifBlank { "Unknown artist" }
        val normArtist = normalize(cleanArtistName)
        val existingArtist = database.artistDao().getArtistByNormalizedName(normArtist)
        val artistId = existingArtist?.id ?: artistIdOf(cleanArtistName)
        if (existingArtist == null) {
            database.artistDao().insertArtistsIgnore(
                listOf(
                    ArtistEntity(
                        id = artistId,
                        name = cleanArtistName,
                        normalizedName = normArtist,
                        pictureUri = null,
                        summary = null,
                        createdAt = now,
                        updatedAt = now,
                    )
                )
            )
        }

        val cleanAlbumTitle = effectiveAlbum?.trim()?.ifBlank { null }
        val albumId = if (cleanAlbumTitle != null) {
            val normAlbum = normalize(cleanAlbumTitle)
            val existingAlbum = database.albumDao().getAlbumByNormalizedTitle(normAlbum, artistId)
            val albId = existingAlbum?.id ?: albumIdOf(cleanArtistName, cleanAlbumTitle)
            if (existingAlbum == null) {
                database.albumDao().insertAlbumsIgnore(
                    listOf(
                        AlbumEntity(
                            id = albId,
                            primaryArtistId = artistId,
                            title = cleanAlbumTitle,
                            normalizedTitle = normAlbum,
                            coverUri = effectiveCoverUri,
                            releaseDate = null,
                            trackCount = null,
                            createdAt = now,
                            updatedAt = now,
                        )
                    )
                )
            }
            albId
        } else null

        val cleanTitle = effectiveTitle.trim().ifBlank { "Unknown Title" }
        val sourceType = when {
            trackId.startsWith("track:cloud:") -> "cloud"
            trackId.startsWith("track:deezer:") -> "deezer"
            trackId.startsWith("track:spotify:") -> "spotify"
            contextType == "cloud" -> "cloud"
            contextType == "online" -> "online"
            else -> "online"
        }

        database.trackDao().upsertTrack(
            TrackEntity(
                id = trackId,
                isrc = mergeIsrc(isrc, resolvedCloudItem?.targetIsrc()).value,
                primaryArtistId = artistId,
                albumId = albumId,
                title = cleanTitle,
                normalizedTitle = normalize(cleanTitle),
                displayArtistName = cleanArtistName,
                displayAlbumTitle = cleanAlbumTitle,
                durationMs = effectiveDuration,
                coverUri = effectiveCoverUri,
                canonicalAudioSourceType = sourceType,
                isLiked = false,
                isDownloadedByAura = false,
                isExplicit = null,
                popularity = null,
                genresJson = null,
                createdAt = now,
                updatedAt = now,
            )
        )
    }

    /**
     * Bascule l'etat de like d'une piste de maniere atomique.
     * La transaction garantit l'invariant : tracks.is_liked reflete track_likes.
     * Gouverne par : docs/android/room-schema.md, docs/android/local-persistence.md
     *
     * @param trackId identifiant AURA de la piste
     * @param currentlyLiked etat connu au moment du toggle (optimise la lecture avant ecriture)
     * @param contextType contexte source du like (optionnel)
     * @param contextId identifiant du contexte source (optionnel)
     */
    suspend fun toggleLike(
        trackId: String,
        currentlyLiked: Boolean,
        contextType: String? = null,
        contextId: String? = null,
        title: String? = null,
        artistName: String? = null,
        albumTitle: String? = null,
        durationMs: Long? = null,
        coverUri: String? = null,
        isrc: String? = null,
    ) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        // 1. Mise à jour Room locale synchrone immédiate (0 ms)
        val outboxOp = syncRepository.createOutboxEntity(
            entityType = "track_like",
            entityId = trackId,
            operationType = "set",
            payload = mapOf(
                "track_id" to trackId,
                "is_liked" to !currentlyLiked,
                "liked_at" to if (!currentlyLiked) formatMillisToIsoDate(now) else null,
                "source_context_type" to contextType,
                "source_context_id" to contextId
            )
        )

        // 1. Mise à jour Room locale et enregistrement Outbox synchrones et atomiques (0 ms)
        database.useWriterConnection { transactor ->
            transactor.immediateTransaction {
                if (currentlyLiked) {
                    database.trackLikeDao().deleteLike(trackId)
                    database.trackLikeDao().setTrackIsLiked(trackId, liked = false, updatedAt = now)
                } else {
                    ensureTrackEntityExistsInTx(
                        trackId = trackId,
                        title = title,
                        artistName = artistName,
                        albumTitle = albumTitle,
                        durationMs = durationMs,
                        coverUri = coverUri,
                        contextType = contextType,
                        now = now,
                        isrc = isrc,
                    )
                    database.trackLikeDao().insertLike(
                        TrackLikeEntity(
                            trackId = trackId,
                            likedAt = now,
                            sourceContextType = contextType,
                            sourceContextId = contextId,
                        ),
                    )
                    database.trackLikeDao().setTrackIsLiked(trackId, liked = true, updatedAt = now)
                }
                database.syncOutboxDao().insert(outboxOp)
            }
        }

        // 2. Déclenchement de la synchronisation en arrière-plan et auto-téléchargement si activé
        repositoryScope.launch {
            try {
                syncRepository.triggerManualSync()

                if (!currentlyLiked) {
                    val prefs = context.getSharedPreferences("aura_prefs", android.content.Context.MODE_PRIVATE)
                    if (prefs.getBoolean("auto_download_favorites", false)) {
                        try {
                            cloudFileRepositoryProvider?.invoke()?.autoDownloadFavoriteTrack(trackId)
                        } catch (e: Exception) {
                            Log.w("LocalLibraryRepository", "Auto download favorite failed: ${e.message}")
                        }
                    }

                    // Auto-upload vers le Cloud s'il s'agit d'une piste locale
                    try {
                        cloudFileRepositoryProvider?.invoke()?.autoUploadFavoriteTrack(trackId)
                    } catch (e: Exception) {
                        Log.w("LocalLibraryRepository", "Auto upload favorite local track failed: ${e.message}")
                    }
                }
            } catch (e: Exception) {
                Log.w("LocalLibraryRepository", "Background like sync error: ${e.message}")
            }
        }
    }

    fun isLikedFlow(trackId: String): kotlinx.coroutines.flow.Flow<Boolean> =
        database.trackLikeDao().isLikedFlow(trackId)

    suspend fun seedPlaybackPreview(trackId: String, contextType: String = "single_track") =
        withContext(Dispatchers.IO) {
            database.playbackSnapshotDao().upsert(
                PlaybackSnapshotEntity(
                    id = ACTIVE_SNAPSHOT_ID,
                    currentTrackId = trackId,
                    playbackContextType = contextType,
                    playbackContextId = null,
                    playbackContextIndex = 0,
                    positionMs = 0L,
                    shuffleEnabled = false,
                    repeatMode = "off",
                    updatedAt = System.currentTimeMillis(),
                ),
            )
        }

    suspend fun removeTrackFromDatabase(trackId: String) = withContext(Dispatchers.IO) {
        com.aura.music.data.media.TrackMediaCoordinator.shared.withTrack(trackId) {
        database.useWriterConnection { transactor ->
            transactor.immediateTransaction {
                val isCloudSynced = cloudFileRepositoryProvider?.invoke()?.isCloudTrackSynced(trackId) == true
                val downloadsDir = java.io.File(context.filesDir, "downloads")
                val targetFile = java.io.File(downloadsDir, "${trackId.replace(':', ';')}.mp3")
                if (targetFile.exists()) {
                    targetFile.delete()
                }
                if (isCloudSynced) {
                    // Conserve la ligne TrackEntity dans Room pour le streaming Cloud, supprime juste le lien local
                    database.trackDao().deleteTrackMediaLinksByTrackId(trackId)
                } else {
                    // Non synchronisé au Cloud : suppression définitive de la base Room
                    database.trackDao().deleteTracksByIds(listOf(trackId))
                }
            }
        }
        }
        invalidateSearchIndex()
    }

    suspend fun deleteTrack(trackId: String): android.app.PendingIntent? = withContext(Dispatchers.IO) {
        var pendingIntent: android.app.PendingIntent? = null
        val track = database.trackDao().getTrackById(trackId)
        
        var securityExceptionThrown = false
        
        track?.contentUri?.let { uriString ->
            if (uriString.startsWith("content://")) {
                try {
                    val uri = android.net.Uri.parse(uriString)
                    context.contentResolver.delete(uri, null, null)
                } catch (securityException: SecurityException) {
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                        val recoverableSecurityException = securityException as? android.app.RecoverableSecurityException
                        if (recoverableSecurityException != null) {
                            pendingIntent = recoverableSecurityException.userAction.actionIntent
                            securityExceptionThrown = true
                        } else if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                            val uriList = listOf(android.net.Uri.parse(uriString))
                            pendingIntent = android.provider.MediaStore.createDeleteRequest(context.contentResolver, uriList)
                            securityExceptionThrown = true
                        } else {
                            securityExceptionThrown = true
                        }
                    } else {
                        securityExceptionThrown = true
                    }
                } catch (e: Exception) {
                    Log.w("LocalLibraryRepository", "MediaStore deletion non-security error: ${e.message}")
                }
            }
        }
        
        if (!securityExceptionThrown) {
            removeTrackFromDatabase(trackId)
        }
        pendingIntent
    }

    suspend fun updateTrackMetadata(
        trackId: String,
        newTitle: String,
        newArtistName: String,
        newAlbumTitle: String?,
        coverSourceUriOrUrl: String? = null,
        coverSourceBytes: ByteArray? = null,
        trackNumber: String? = null,
        year: String? = null,
        newArtistNames: List<String>? = null,
    ): Result<TrackListRow> = audioMetadataEditor.updateTrackMetadata(
        trackId = trackId,
        newTitle = newTitle,
        newArtistName = newArtistName,
        newAlbumTitle = newAlbumTitle,
        coverSourceUriOrUrl = coverSourceUriOrUrl,
        coverSourceBytes = coverSourceBytes,
        trackNumber = trackNumber,
        year = year,
        newArtistNames = newArtistNames,
    )

    suspend fun getTrackArtistNames(trackId: String): List<String> = withContext(Dispatchers.IO) {
        database.trackArtistDao().getArtists(trackId).map { it.name }
    }

    companion object {
        const val ACTIVE_SNAPSHOT_ID = "active"
        private const val DEFAULT_SETTINGS_ID = "default"

        fun trackIdOf(mediaStoreId: Long): String = "track:local:$mediaStoreId"

        fun formatMillisToIsoDate(millis: Long): String {
            return if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                java.time.Instant.ofEpochMilli(millis).toString()
            } else {
                val sdf = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US)
                sdf.timeZone = java.util.TimeZone.getTimeZone("UTC")
                sdf.format(java.util.Date(millis))
            }
        }

        fun artistIdOf(artistName: String): String =
            "artist:${normalize(artistName).ifBlank { "unknown-artist" }}"

        fun albumIdOf(artistName: String, albumTitle: String): String =
            "album:${normalize(artistName).ifBlank { "unknown-artist" }}:${normalize(albumTitle).ifBlank { "unknown-album" }}"

        fun normalize(value: String): String {
            val slug = value
                .trim()
                .lowercase()
                .replace(Regex("[^\\p{L}\\p{N}]+"), "-")
                .trim('-')
            if (slug.isNotBlank()) return slug
            // Fallback deterministe : hash SHA-256 tronque pour les noms
            // composes uniquement de ponctuation ou vides.
            val bytes = value.trim().lowercase().toByteArray(Charsets.UTF_8)
            val digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
            val hex = digest.joinToString("") { "%02x".format(it) }
            return hex.take(16).ifBlank { "unknown" }
        }
    }
}
