package com.aura.music.desktop

import androidx.room3.immediateTransaction
import androidx.room3.useWriterConnection
import com.aura.music.data.local.*
import com.aura.music.data.network.AuraApiService
import com.aura.music.data.network.TrackSummary
import com.aura.music.data.player.QueueManager
import com.aura.music.desktop.domain.DesktopCloudSyncManager
import com.aura.music.desktop.domain.DesktopDownloadManager
import com.aura.music.desktop.domain.DesktopPlaylistManager
import com.aura.music.desktop.domain.DesktopTrackHydrator
import com.aura.music.desktop.media.DesktopMediaMetadataReader
import com.aura.music.domain.player.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.UUID

/**
 * Orchestrateur de lecture audio pour le client Desktop AURA.
 * Recentré exclusivement sur le moteur audio (DesktopAudioPlayer), la gestion
 * de file d'attente (QueueManager), les snapshots LWW debouncés et le streaming à la demande.
 */
class DesktopPlaybackOrchestrator(
    val database: AuraDatabase,
    val audioPlayer: AudioPlayer,
    val queueManager: QueueManager,
    val apiService: AuraApiService,
    var playlistManager: DesktopPlaylistManager? = null,
    var cloudSyncManager: DesktopCloudSyncManager? = null,
    var downloadManager: DesktopDownloadManager? = null,
    val secureStorage: com.aura.music.desktop.security.DesktopSecureStorage? = null
) {
    companion object {
        private const val KEY_VOLUME = "desktop_player_volume"
        private const val KEY_MUTED = "desktop_player_muted"
        private const val KEY_PREV_VOLUME = "desktop_player_prev_volume"
    }

    var apiToken: String?
        get() = cloudSyncManager?.apiToken
        set(value) {
            cloudSyncManager?.apiToken = value
            downloadManager?.apiToken = value
        }

    var autoSyncEnabled: Boolean
        get() = cloudSyncManager?.autoSyncEnabled ?: true
        set(value) {
            cloudSyncManager?.autoSyncEnabled = value
        }

    var isWindowVisible: Boolean = true

    @OptIn(ExperimentalCoroutinesApi::class)
    val loomDispatcher = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor().asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private val _volume = MutableStateFlow(1.0f)
    val volume: StateFlow<Float> = _volume.asStateFlow()

    private val _isMuted = MutableStateFlow(false)
    val isMuted: StateFlow<Boolean> = _isMuted.asStateFlow()

    private var previousVolumeBeforeMute: Float = 1.0f

    private var progressJob: Job? = null
    private var snapshotDebounceJob: Job? = null
    private var volumeSaveDebounceJob: Job? = null

    init {
        restorePersistedVolume()
    }

    private fun restorePersistedVolume() {
        val storage = secureStorage ?: return
        try {
            val savedVol = storage.getSecret(KEY_VOLUME)?.toFloatOrNull()?.coerceIn(0f, 1f) ?: 1.0f
            val savedMuted = storage.getSecret(KEY_MUTED)?.toBooleanStrictOrNull() ?: false
            val savedPrev = storage.getSecret(KEY_PREV_VOLUME)?.toFloatOrNull()?.coerceIn(0.05f, 1f) ?: 1.0f
            previousVolumeBeforeMute = savedPrev
            _isMuted.value = savedMuted
            val effectiveVol = if (savedMuted) 0f else savedVol
            _volume.value = effectiveVol
            audioPlayer.setVolume(effectiveVol)
        } catch (_: Exception) {}
    }

    private fun scheduleVolumePersistence() {
        val storage = secureStorage ?: return
        volumeSaveDebounceJob?.cancel()
        volumeSaveDebounceJob = scope.launch(Dispatchers.IO) {
            delay(300)
            try {
                storage.saveSecret(KEY_VOLUME, _volume.value.toString())
                storage.saveSecret(KEY_MUTED, _isMuted.value.toString())
                storage.saveSecret(KEY_PREV_VOLUME, previousVolumeBeforeMute.toString())
            } catch (_: Exception) {}
        }
    }

    fun connect(onDataChanged: (() -> Unit)? = null) {
        audioPlayer.onCompletionListener = {
            scope.launch(Dispatchers.Default) {
                next()
            }
        }

        audioPlayer.onErrorListener = { error ->
            _uiState.update { it.copy(playbackState = PlaybackState.Error, errorMessage = error) }
        }

        // Rafraîchissement périodique de la timeline (mis en pause si la fenêtre est masquée)
        progressJob = scope.launch(Dispatchers.Default) {
            while (isActive) {
                if (isWindowVisible && audioPlayer.isPlaying()) {
                    val pos = audioPlayer.getCurrentPosition()
                    val dur = audioPlayer.getDuration()
                    _uiState.update { current ->
                        current.copy(
                            positionMs = pos,
                            durationMs = if (dur > 0L) dur else current.durationMs
                        )
                    }
                }
                delay(250)
            }
        }

        // Restauration de session LWW
        scope.launch {
            try {
                restoreSnapshot()
            } catch (e: Exception) {
                System.err.println("Failed to restore playback snapshot: ${e.message}")
            }
        }

        // Démarrage des boucles de fond via les managers dédiés
        downloadManager?.startLoop()
        cloudSyncManager?.startLoop()

        downloadManager?.let { dm ->
            scope.launch {
                dm.audioVersionReassignedFlow.collect { trackId ->
                    onAudioVersionReassigned(trackId)
                }
            }
        }

        val token = apiToken
        if (!token.isNullOrBlank()) {
            scope.launch(Dispatchers.IO) {
                // Légère temporisation pour permettre à l'UI de s'afficher instantanément depuis la base locale Room
                delay(1500)
                cloudSyncManager?.performCloudSync(token) {
                    onDataChanged?.invoke()
                }
            }
        }
    }

    fun disconnect() {
        progressJob?.cancel()
        snapshotDebounceJob?.cancel()
        volumeSaveDebounceJob?.cancel()
        try {
            runBlocking(NonCancellable + Dispatchers.IO) {
                secureStorage?.let { storage ->
                    try {
                        storage.saveSecret(KEY_VOLUME, _volume.value.toString())
                        storage.saveSecret(KEY_MUTED, _isMuted.value.toString())
                        storage.saveSecret(KEY_PREV_VOLUME, previousVolumeBeforeMute.toString())
                    } catch (_: Exception) {}
                }
                val result = withTimeoutOrNull(800L) {
                    saveSnapshotDirect()
                }
                if (result == null) {
                    System.err.println("WARN: Snapshot save timed out (>800ms) on disconnect.")
                }
            }
        } catch (e: Exception) {
            System.err.println("Error flushing snapshot on disconnect: ${e.message}")
        }
        audioPlayer.stop()
        downloadManager?.stopLoop()
        cloudSyncManager?.stopLoop()
        scope.cancel()
    }

    // =======================================================================
    // CONTRÔLES DE LECTURE
    // =======================================================================

    private fun prefetchNextCloudTrack() {
        val token = apiToken ?: return
        val nextTrack = queueManager.peekNext() ?: return
        if (!nextTrack.contentUri.isNullOrBlank()) return  // déjà local, pas besoin
        scope.launch(Dispatchers.IO) {
            try {
                cloudSyncManager?.cacheCloudStream(
                    token = token,
                    trackId = nextTrack.trackId,
                    title = nextTrack.title,
                    artistName = nextTrack.artistName,
                    albumTitle = nextTrack.albumTitle,
                    durationMs = nextTrack.durationMs ?: 0L,
                    coverUri = nextTrack.coverUri
                )
            } catch (_: Exception) { /* best-effort, silencieux */ }
        }
    }

    private fun playTrackItem(track: QueuedTrack, initialPositionMs: Long = 0L) {
        val uri = track.contentUri
        val localFile = if (!uri.isNullOrBlank()) {
            try {
                if (uri.startsWith("file:")) {
                    File(java.net.URI(uri))
                } else {
                    File(uri)
                }
            } catch (_: Exception) {
                null
            }
        } else null

        if (localFile != null && localFile.exists() && localFile.length() > 0) {
            audioPlayer.play(localFile.toURI().toString())
            if (initialPositionMs > 0L) {
                audioPlayer.seekTo(initialPositionMs)
            }
            scheduleDebouncedSnapshotSave()
            syncUiState(PlaybackState.Playing)
            prefetchNextCloudTrack()
        } else {
            // Piste sur le cloud (ou fichier local déplacé/introuvable) : streaming à la demande via cache temporaire
            scope.launch(Dispatchers.IO) {
                val token = apiToken ?: run {
                    System.err.println("Cannot stream cloud track ${track.trackId}: not authenticated")
                    withContext(Dispatchers.Main) {
                        _uiState.update { it.copy(playbackState = PlaybackState.Error, errorMessage = "Morceau non disponible localement. Connectez-vous pour streamer depuis le cloud.") }
                    }
                    return@launch
                }
                withContext(Dispatchers.Main) {
                    syncUiState(PlaybackState.Buffering)
                }
                try {
                    val cachedFile = cloudSyncManager?.cacheCloudStream(
                        token = token,
                        trackId = track.trackId,
                        title = track.title,
                        artistName = track.artistName,
                        albumTitle = track.albumTitle,
                        durationMs = track.durationMs ?: 0L,
                        coverUri = track.coverUri
                    )
                    if (cachedFile != null && cachedFile.exists()) {
                        audioPlayer.play(cachedFile.toURI().toString())
                        if (initialPositionMs > 0L) {
                            audioPlayer.seekTo(initialPositionMs)
                        }
                        scheduleDebouncedSnapshotSave()
                        withContext(Dispatchers.Main) {
                            syncUiState(PlaybackState.Playing)
                            prefetchNextCloudTrack()
                        }
                    } else {
                        withContext(Dispatchers.Main) {
                            syncUiState(PlaybackState.Idle)
                        }
                    }
                } catch (e: Exception) {
                    System.err.println("Failed on-demand cloud stream for ${track.trackId}: ${e.message}")
                    withContext(Dispatchers.Main) {
                        _uiState.update { it.copy(playbackState = PlaybackState.Error, errorMessage = e.message) }
                    }
                }
            }
        }
    }

    fun playTrack(
        trackId: String,
        contextType: String,
        contextId: String,
        contextTracks: List<QueuedTrack>,
        startIndex: Int
    ) {
        queueManager.setContext(
            type = contextType,
            id = contextId,
            tracks = contextTracks,
            startIndex = startIndex
        )
        val track = queueManager.state.value.currentTrack ?: return
        playTrackItem(track)
    }

    fun playTrackDirectly(track: QueuedTrack) {
        playTrackItem(track)
    }

    fun jumpToPriorityTrack(index: Int) {
        val target = queueManager.jumpToPriorityTrack(index) ?: return
        playTrackItem(target)
    }

    fun jumpToUpcomingContextTrack(internalId: String) {
        val target = queueManager.jumpToUpcomingContextTrack(internalId) ?: return
        playTrackItem(target)
    }

    fun playOnlineTrack(
        track: TrackSummary,
        contextTracks: List<TrackSummary>,
        localRepresentatives: Map<String, TrackListRow> = emptyMap(),
    ) {
        val queuedTracks = contextTracks.map { t ->
            QueuedTrack(
                trackId = t.id,
                isrc = t.isrc,
                title = t.title,
                artistName = t.displayArtistName,
                albumTitle = t.displayAlbumTitle,
                contentUri = localRepresentatives[t.id]?.contentUri,
                durationMs = (t.durationMs?.toLong() ?: 0L),
                coverUri = t.coverUri,
                source = TrackSource.CONTEXT
            )
        }

        val startIndex = contextTracks.indexOfFirst { it.id == track.id }.coerceAtLeast(0)

        queueManager.setContext(
            type = "online_search",
            id = "search_${track.id}",
            tracks = queuedTracks,
            startIndex = startIndex
        )

        val currentTrack = queueManager.state.value.currentTrack ?: return
        playTrackItem(currentTrack)
    }

    fun togglePlayPause() {
        val currentTrack = queueManager.state.value.currentTrack ?: return
        if (audioPlayer.isPlaying()) {
            val posBeforePause = audioPlayer.getCurrentPosition()
            audioPlayer.pause()
            if (posBeforePause > 0L) {
                _uiState.update { it.copy(positionMs = posBeforePause) }
            }
            syncUiState(PlaybackState.Paused)
            scheduleDebouncedSnapshotSave()
        } else {
            val currentPos = _uiState.value.positionMs.coerceAtLeast(audioPlayer.getCurrentPosition())
            if (audioPlayer.hasLoadedMedia()) {
                audioPlayer.resume()
                syncUiState(PlaybackState.Playing)
                scheduleDebouncedSnapshotSave()
            } else {
                playTrackItem(currentTrack, initialPositionMs = currentPos)
            }
        }
    }

    fun pause() {
        if (audioPlayer.isPlaying()) {
            val posBeforePause = audioPlayer.getCurrentPosition()
            audioPlayer.pause()
            if (posBeforePause > 0L) {
                _uiState.update { it.copy(positionMs = posBeforePause) }
            }
            syncUiState(PlaybackState.Paused)
            scheduleDebouncedSnapshotSave()
        }
    }

    fun seekTo(positionMs: Long) {
        audioPlayer.seekTo(positionMs)
        _uiState.update { it.copy(positionMs = positionMs) }
        scheduleDebouncedSnapshotSave()
    }

    fun setVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        _volume.value = clamped
        if (clamped > 0f) {
            _isMuted.value = false
            previousVolumeBeforeMute = clamped
        } else {
            _isMuted.value = true
        }
        audioPlayer.setVolume(clamped)
        scheduleVolumePersistence()
    }

    fun toggleMute() {
        if (_isMuted.value || _volume.value == 0f) {
            val restored = if (previousVolumeBeforeMute > 0.01f) previousVolumeBeforeMute else 0.5f
            _isMuted.value = false
            _volume.value = restored
            audioPlayer.setVolume(restored)
        } else {
            previousVolumeBeforeMute = _volume.value
            _isMuted.value = true
            _volume.value = 0f
            audioPlayer.setVolume(0f)
        }
        scheduleVolumePersistence()
    }

    fun next() {
        val nextTrack = queueManager.next()
        if (nextTrack != null) {
            playTrackItem(nextTrack)
        } else {
            audioPlayer.stop()
            syncUiState(PlaybackState.Idle)
        }
        scheduleDebouncedSnapshotSave()
    }

    fun previous() {
        val currentPos = audioPlayer.getCurrentPosition()
        val prevTrack = queueManager.previous(currentPos)
        if (prevTrack != null) {
            if (currentPos > 3000L) {
                audioPlayer.seekTo(0)
            } else {
                playTrackItem(prevTrack)
            }
            syncUiState(PlaybackState.Playing)
        } else {
            audioPlayer.seekTo(0)
            syncUiState(PlaybackState.Playing)
        }
        scheduleDebouncedSnapshotSave()
    }

    fun toggleShuffle() {
        queueManager.toggleShuffle()
        syncUiState(if (audioPlayer.isPlaying()) PlaybackState.Playing else PlaybackState.Paused)
        scheduleDebouncedSnapshotSave()
    }

    fun cycleRepeatMode() {
        queueManager.cycleRepeatMode()
        syncUiState(if (audioPlayer.isPlaying()) PlaybackState.Playing else PlaybackState.Paused)
        scheduleDebouncedSnapshotSave()
    }

    fun toggleRepeat() {
        cycleRepeatMode()
    }

    fun playNext(track: QueuedTrack) {
        queueManager.playNext(track)
        syncUiState(if (audioPlayer.isPlaying()) PlaybackState.Playing else PlaybackState.Paused)
    }

    fun addToQueue(track: QueuedTrack) {
        queueManager.addToQueue(track)
        syncUiState(if (audioPlayer.isPlaying()) PlaybackState.Playing else PlaybackState.Paused)
    }

    fun removeFromQueue(index: Int) {
        queueManager.removeFromQueue(index)
        syncUiState(if (audioPlayer.isPlaying()) PlaybackState.Playing else PlaybackState.Paused)
    }

    fun reorderQueue(fromIndex: Int, toIndex: Int) {
        queueManager.reorderQueue(fromIndex, toIndex)
        syncUiState(if (audioPlayer.isPlaying()) PlaybackState.Playing else PlaybackState.Paused)
    }

    fun removeFromMainQueue(internalId: String) {
        queueManager.removeUpcomingContextTrack(internalId)
        syncUiState(if (audioPlayer.isPlaying()) PlaybackState.Playing else PlaybackState.Paused)
    }

    fun reorderMainQueue(fromInternalId: String, toInternalId: String) {
        queueManager.reorderUpcomingContextTrack(fromInternalId, toInternalId)
        syncUiState(if (audioPlayer.isPlaying()) PlaybackState.Playing else PlaybackState.Paused)
    }

    fun toQueuedTrack(row: TrackListRow): QueuedTrack {
        return QueuedTrack(
            trackId = row.id,
            isrc = row.isrc,
            title = row.title,
            artistName = row.artistName,
            albumTitle = row.albumTitle,
            contentUri = row.contentUri,
            durationMs = row.durationMs,
            coverUri = row.coverUri,
            source = TrackSource.CONTEXT,
            internalId = UUID.randomUUID().toString()
        )
    }

    // =======================================================================
    // ATOMIC LIKES & OUTBOX (RÈGLE #3)
    // =======================================================================

    fun toggleLike(
        trackId: String,
        title: String? = null,
        artistName: String? = null,
        albumTitle: String? = null,
        durationMs: Long? = null,
        coverUri: String? = null,
        onComplete: (() -> Unit)? = null
    ) {
        scope.launch {
            val currentTrack = _uiState.value.currentTrack
            val effectiveTitle = title ?: if (currentTrack?.trackId == trackId) currentTrack.title else "Unknown Title"
            val effectiveArtist = artistName ?: if (currentTrack?.trackId == trackId) currentTrack.artistName else "Unknown artist"
            val effectiveAlbum = albumTitle ?: if (currentTrack?.trackId == trackId) currentTrack.albumTitle else null
            val effectiveDuration = durationMs ?: if (currentTrack?.trackId == trackId) currentTrack.durationMs ?: 0L else 0L
            val effectiveCover = coverUri ?: if (currentTrack?.trackId == trackId) currentTrack.coverUri else null

            val currentlyLiked = database.trackLikeDao().isTrackLiked(trackId)
            val now = System.currentTimeMillis()
            val opId = "outbox_like_${UUID.randomUUID().toString().take(12)}"

            database.useWriterConnection { transactor ->
                transactor.immediateTransaction {
                    if (currentlyLiked) {
                        database.trackLikeDao().deleteLike(trackId)
                        database.trackLikeDao().setTrackIsLiked(trackId, liked = false, updatedAt = now)
                        database.syncOutboxDao().insert(
                            SyncOutboxEntity(
                                id = opId,
                                entityType = "track_like",
                                entityId = trackId,
                                operationType = "delete",
                                payloadJson = "",
                                status = "pending",
                                createdAt = now,
                                updatedAt = now
                            )
                        )
                    } else {
                        // Garantir l'existence de TrackEntity pour éviter tout échec de clé étrangère
                        val existingTrack = database.trackDao().getRawTrackById(trackId)
                        if (existingTrack == null) {
                            val cleanArtist = effectiveArtist.trim().ifBlank { "Unknown artist" }
                            val normArtist = cleanArtist.lowercase().trim()
                            val existingArtist = database.artistDao().getArtistByNormalizedName(normArtist)
                            val artistId = existingArtist?.id ?: "artist:${normArtist.ifBlank { "unknown-artist" }}"
                            if (existingArtist == null) {
                                database.artistDao().insertArtistsIgnore(
                                    listOf(
                                        ArtistEntity(
                                            id = artistId,
                                            name = cleanArtist,
                                            normalizedName = normArtist,
                                            pictureUri = null,
                                            summary = null,
                                            createdAt = now,
                                            updatedAt = now
                                        )
                                    )
                                )
                            }

                            val cleanAlbum = effectiveAlbum?.trim()?.ifBlank { null }
                            val albumId = if (cleanAlbum != null) {
                                val normAlbum = cleanAlbum.lowercase().trim()
                                val existingAlbum = database.albumDao().getAlbumByNormalizedTitle(normAlbum, artistId)
                                val albId = existingAlbum?.id ?: "album:${normArtist.ifBlank { "unknown-artist" }}:${normAlbum.ifBlank { "unknown-album" }}"
                                if (existingAlbum == null) {
                                    database.albumDao().insertAlbumsIgnore(
                                        listOf(
                                            AlbumEntity(
                                                id = albId,
                                                primaryArtistId = artistId,
                                                title = cleanAlbum,
                                                normalizedTitle = normAlbum,
                                                coverUri = effectiveCover,
                                                releaseDate = null,
                                                trackCount = null,
                                                createdAt = now,
                                                updatedAt = now
                                            )
                                        )
                                    )
                                }
                                albId
                            } else null

                            val cleanTrackTitle = effectiveTitle.trim().ifBlank { "Unknown Title" }
                            database.trackDao().upsertTrack(
                                TrackEntity(
                                    id = trackId,
                                    primaryArtistId = artistId,
                                    albumId = albumId,
                                    title = cleanTrackTitle,
                                    normalizedTitle = cleanTrackTitle.lowercase().trim(),
                                    displayArtistName = cleanArtist,
                                    displayAlbumTitle = cleanAlbum,
                                    durationMs = effectiveDuration,
                                    coverUri = effectiveCover,
                                    canonicalAudioSourceType = if (trackId.startsWith("track:cloud:")) "cloud" else "online",
                                    isLiked = false,
                                    isDownloadedByAura = false,
                                    isExplicit = null,
                                    popularity = null,
                                    genresJson = null,
                                    createdAt = now,
                                    updatedAt = now
                                )
                            )
                        }

                        database.trackLikeDao().insertLike(
                            TrackLikeEntity(
                                trackId = trackId,
                                likedAt = now,
                                sourceContextType = _uiState.value.contextType,
                                sourceContextId = _uiState.value.contextId,
                            )
                        )
                        database.trackLikeDao().setTrackIsLiked(trackId, liked = true, updatedAt = now)
                        database.syncOutboxDao().insert(
                            SyncOutboxEntity(
                                id = opId,
                                entityType = "track_like",
                                entityId = trackId,
                                operationType = "set",
                                payloadJson = "",
                                status = "pending",
                                createdAt = now,
                                updatedAt = now
                            )
                        )
                    }
                }
            }

            if (currentTrack != null && currentTrack.trackId == trackId) {
                _uiState.update { it.copy(isCurrentTrackLiked = !currentlyLiked) }
            }

            withContext(Dispatchers.Main) {
                onComplete?.invoke()
            }

            cloudSyncManager?.triggerFlush()

            // Auto-upload vers le Cloud si c'est un morceau physique local
            val rawTrack = database.trackDao().getRawTrackById(trackId)
            val isLocal = trackId.startsWith("track:local:") || trackId.startsWith("local:") || (rawTrack?.canonicalAudioSourceType == "local")
            if (!currentlyLiked && isLocal) {
                val token = apiToken
                if (token != null) {
                    try {
                        cloudSyncManager?.uploadCloudTrack(token, trackId)
                    } catch (e: Exception) {
                        System.err.println("Auto-upload of favorite local track failed: ${e.message}")
                    }
                }
            }
        }
    }

    // =======================================================================
    // SNAPSHOT DE LECTURE (DEBOUNCED 1500ms - RÈGLE #5)
    // =======================================================================

    private fun scheduleDebouncedSnapshotSave() {
        snapshotDebounceJob?.cancel()
        snapshotDebounceJob = scope.launch(Dispatchers.IO) {
            delay(1500)
            saveSnapshot()
        }
    }

    suspend fun saveSnapshotDirect() = withContext(Dispatchers.IO) {
        val state = queueManager.state.value
        val currentPos = audioPlayer.getCurrentPosition()
        database.playbackSnapshotDao().upsert(
            PlaybackSnapshotEntity(
                id = "active",
                currentTrackId = state.currentTrack?.trackId,
                playbackContextType = state.context?.type,
                playbackContextId = state.context?.id,
                playbackContextIndex = state.context?.currentIndex,
                positionMs = currentPos,
                shuffleEnabled = state.shuffleEnabled,
                repeatMode = state.repeatMode.name.lowercase(),
                updatedAt = System.currentTimeMillis()
            )
        )

        val token = apiToken
        if (token != null) {
            try {
                apiService.updatePlaybackSnapshot(
                    token = token,
                    snapshot = com.aura.music.data.network.PlaybackSnapshotResponse(
                        currentTrackId = state.currentTrack?.trackId,
                        playbackContextType = state.context?.type,
                        playbackContextId = state.context?.id,
                        playbackContextIndex = state.context?.currentIndex,
                        positionMs = currentPos,
                        shuffleEnabled = state.shuffleEnabled,
                        repeatMode = state.repeatMode.name.lowercase()
                    )
                )
            } catch (e: Exception) {
                System.err.println("Failed to sync playback snapshot to backend: ${e.message}")
            }
        }
    }

    fun saveSnapshot() {
        scope.launch(Dispatchers.IO) {
            saveSnapshotDirect()
        }
    }

    private suspend fun restoreSnapshot() {
        val localEntity = database.playbackSnapshotDao().getActiveSnapshot()
        var targetTrackId = localEntity?.currentTrackId
        var targetContextType = localEntity?.playbackContextType
        var targetContextId = localEntity?.playbackContextId
        var targetPositionMs = localEntity?.positionMs ?: 0L
        var targetShuffle = localEntity?.shuffleEnabled ?: false
        var targetRepeatStr = localEntity?.repeatMode ?: "off"

        val token = apiToken
        if (!token.isNullOrBlank()) {
            try {
                val cloudResp = apiService.getPlaybackSnapshot(token)
                val cloudSnap = cloudResp.data
                if (cloudSnap != null && cloudSnap.currentTrackId != null) {
                    val localUpdatedAt = localEntity?.updatedAt ?: 0L
                    val cloudEpochMs = try {
                        cloudSnap.updatedAt?.let { java.time.Instant.parse(it).toEpochMilli() } ?: 0L
                    } catch (e: Exception) {
                        0L
                    }
                    if (localEntity == null || cloudEpochMs >= localUpdatedAt) {
                        targetTrackId = cloudSnap.currentTrackId
                        targetContextType = cloudSnap.playbackContextType
                        targetContextId = cloudSnap.playbackContextId
                        targetPositionMs = cloudSnap.positionMs
                        targetShuffle = cloudSnap.shuffleEnabled
                        targetRepeatStr = cloudSnap.repeatMode
                    }
                }
            } catch (e: Exception) {
                System.err.println("Could not fetch remote playback snapshot: ${e.message}")
            }
        }

        val trackId = targetTrackId ?: return
        val trackRow = database.trackDao().getTrackById(trackId)
        val rawTrack = if (trackRow == null) database.trackDao().getRawTrackById(trackId) else null
        if (trackRow == null && rawTrack == null) {
            return
        }

        val trackTitle = trackRow?.title ?: rawTrack?.title ?: "Piste $trackId"
        val artistName = trackRow?.artistName ?: rawTrack?.displayArtistName ?: "Artiste inconnu"
        val albumTitle = trackRow?.albumTitle ?: rawTrack?.displayAlbumTitle
        val contentUri = trackRow?.contentUri ?: (if (rawTrack != null) database.trackDao().getTrackContentUri(rawTrack.id) else null)
        val durationMs = trackRow?.durationMs ?: rawTrack?.durationMs ?: 0L
        val coverUri = trackRow?.coverUri ?: rawTrack?.coverUri
        val isLiked = trackRow?.isLiked ?: rawTrack?.isLiked ?: false

        val queuedTrack = QueuedTrack(
            trackId = trackId,
            title = trackTitle,
            artistName = artistName,
            albumTitle = albumTitle,
            contentUri = contentUri,
            durationMs = durationMs,
            coverUri = coverUri,
            source = TrackSource.CONTEXT
        )

        val contextType = targetContextType ?: "single_track"
        val contextId = targetContextId ?: trackId

        val contextTracks = reloadContextTracks(contextType, contextId)
        var startIndex = contextTracks.indexOfFirst { it.trackId == trackId }
        if (startIndex == -1) startIndex = 0

        val repeat = when (targetRepeatStr) {
            "one" -> RepeatMode.One
            "all" -> RepeatMode.All
            else -> RepeatMode.Off
        }

        queueManager.restoreModes(targetShuffle, repeat)
        queueManager.setContext(
            type = contextType,
            id = contextId,
            tracks = contextTracks.ifEmpty { listOf(queuedTrack) },
            startIndex = startIndex
        )

        val currentTrack = queueManager.state.value.currentTrack
        _uiState.update { current ->
            current.copy(
                playbackState = PlaybackState.Paused,
                currentTrack = currentTrack,
                positionMs = targetPositionMs,
                durationMs = durationMs,
                shuffleEnabled = targetShuffle,
                repeatMode = repeat,
                priorityQueue = queueManager.state.value.priorityQueue,
                mainQueueTracks = queueManager.getUpcomingContextTracks(),
                contextType = contextType,
                contextId = contextId,
                isCurrentTrackLiked = isLiked
            )
        }

        if (contentUri != null) {
            val localExists = try {
                if (contentUri.startsWith("file:")) File(java.net.URI(contentUri)).exists() else File(contentUri).exists()
            } catch (_: Exception) { false }
            if (localExists) {
                audioPlayer.play(contentUri)
                audioPlayer.pause()
                audioPlayer.seekTo(targetPositionMs)
            }
        }
    }

    private suspend fun reloadContextTracks(type: String, id: String): List<QueuedTrack> = withContext(Dispatchers.IO) {
        return@withContext when (type) {
            "library_tracks" -> database.trackDao().getAllTracks().map { toQueuedTrack(it) }
            "favorites" -> database.trackDao().getLikedTracks().map { toQueuedTrack(it) }
            "playlist" -> database.playlistDao().getPlaylistTracks(id).map { row ->
                QueuedTrack(
                    trackId = row.trackId,
                    isrc = row.isrc,
                    title = row.title,
                    artistName = row.artistName,
                    albumTitle = row.albumTitle,
                    contentUri = row.contentUri,
                    durationMs = row.durationMs,
                    coverUri = row.coverUri,
                    source = TrackSource.CONTEXT
                )
            }
            "album" -> database.trackDao().getTracksForAlbum(id).map { toQueuedTrack(it) }
            "artist" -> database.trackDao().getTracksForArtist(id, 20).map { toQueuedTrack(it) }
            else -> emptyList()
        }
    }

    private fun syncUiState(state: PlaybackState) {
        val queueState = queueManager.state.value
        val track = queueState.currentTrack
        val previousTrackId = _uiState.value.currentTrack?.trackId

        when {
            track == null -> {
                // Arrêt complet : réinitialiser isLiked, pas de requête DB
                _uiState.update { current ->
                    current.copy(
                        playbackState = state,
                        currentTrack = null,
                        positionMs = 0L,
                        durationMs = 0L,
                        shuffleEnabled = queueState.shuffleEnabled,
                        repeatMode = queueState.repeatMode,
                        priorityQueue = queueState.priorityQueue,
                        mainQueueTracks = emptyList(),
                        contextType = null,
                        contextId = null,
                        isCurrentTrackLiked = false
                    )
                }
            }
            track.trackId != previousTrackId -> {
                // Mise à jour immédiate de l'état UI pour éviter toute latence ou écrasement concurrent de playbackState/positionMs
                val playerPos = audioPlayer.getCurrentPosition()
                val playerDur = audioPlayer.getDuration()
                _uiState.update { current ->
                    current.copy(
                        playbackState = state,
                        currentTrack = track,
                        positionMs = playerPos,
                        durationMs = if (playerDur > 0L) playerDur else (track.durationMs ?: 0L),
                        shuffleEnabled = queueState.shuffleEnabled,
                        repeatMode = queueState.repeatMode,
                        priorityQueue = queueState.priorityQueue,
                        mainQueueTracks = queueManager.getUpcomingContextTracks(),
                        contextType = queueState.context?.type,
                        contextId = queueState.context?.id,
                        isCurrentTrackLiked = false
                    )
                }
                // Changement de piste : 1 requête DB ciblée en arrière-plan uniquement pour isCurrentTrackLiked
                scope.launch(Dispatchers.IO) {
                    val isLiked = database.trackDao().getTrackById(track.trackId)?.isLiked ?: false
                    _uiState.update { current ->
                        if (current.currentTrack?.trackId == track.trackId) {
                            current.copy(isCurrentTrackLiked = isLiked)
                        } else {
                            current
                        }
                    }
                }
            }
            else -> {
                // Même piste (pause, buffer, shuffle, repeat, progressJob) : 0 requête DB
                val playerPos = audioPlayer.getCurrentPosition()
                val playerDur = audioPlayer.getDuration()
                _uiState.update { current ->
                    current.copy(
                        playbackState = state,
                        currentTrack = track,
                        positionMs = if (playerPos > 0L || state == PlaybackState.Idle) playerPos else current.positionMs,
                        durationMs = if (playerDur > 0L) playerDur else if (current.durationMs > 0L) current.durationMs else (track.durationMs ?: 0L),
                        shuffleEnabled = queueState.shuffleEnabled,
                        repeatMode = queueState.repeatMode,
                        priorityQueue = queueState.priorityQueue,
                        mainQueueTracks = queueManager.getUpcomingContextTracks(),
                        contextType = queueState.context?.type,
                        contextId = queueState.context?.id
                        // isCurrentTrackLiked non modifié — valeur courante conservée
                    )
                }
            }
        }
    }

    // =======================================================================
    // SCAN DE DOSSIERS LOCAUX (VIRTUAL THREADS LOOM)
    // =======================================================================

    suspend fun scanDirectory(dir: File) = withContext(loomDispatcher) {
        scanLocalFolder(dir, {}, {})
    }

    fun scanLocalFolder(
        folder: File,
        onProgress: (String) -> Unit,
        onComplete: (Int) -> Unit
    ) {
        scope.launch(loomDispatcher) {
            try {
                val now = System.currentTimeMillis()
                val audioExtensions = setOf("mp3", "wav", "m4a", "flac", "aac")
                val files = folder.walkTopDown().filter {
                    it.isFile && it.extension.lowercase() in audioExtensions
                }.toList()

                val BATCH_SIZE = 50
                val batchArtists = mutableListOf<ArtistEntity>()
                val batchAlbums = mutableListOf<AlbumEntity>()
                val batchTracks = mutableListOf<TrackEntity>()
                val batchLinks = mutableListOf<TrackMediaLinkEntity>()
                var addedCount = 0

                suspend fun flushBatch() {
                    if (batchTracks.isEmpty()) return
                    database.useWriterConnection { transactor ->
                        transactor.immediateTransaction {
                            if (batchArtists.isNotEmpty()) database.artistDao().upsertArtists(batchArtists.toList())
                            if (batchAlbums.isNotEmpty()) database.albumDao().upsertAlbums(batchAlbums.toList())
                            database.trackDao().upsertTracks(batchTracks.toList())
                            if (batchLinks.isNotEmpty()) database.trackDao().upsertTrackMediaLinks(batchLinks.toList())
                        }
                    }
                    batchArtists.clear()
                    batchAlbums.clear()
                    batchTracks.clear()
                    batchLinks.clear()
                }

                for ((index, file) in files.withIndex()) {
                    if (index % BATCH_SIZE == 0) {
                        onProgress("Indexation: ${index + 1}/${files.size}...")
                    }
                    try {
                        val meta = DesktopMediaMetadataReader.readMetadata(file)

                        val trackId = "track_${file.absolutePath.hashCode()}"
                        val artistId = "artist_${meta.artist.hashCode()}"
                        val currentAlbum = meta.album
                        val albumId = if (currentAlbum != null) "album_${(meta.artist + "_" + currentAlbum).hashCode()}" else null

                        val artist = ArtistEntity(
                            id = artistId,
                            name = meta.artist,
                            normalizedName = meta.artist.lowercase(),
                            pictureUri = meta.localCoverUri,
                            createdAt = now,
                            updatedAt = now
                        )
                        val album = if (albumId != null && currentAlbum != null) {
                            AlbumEntity(
                                id = albumId,
                                primaryArtistId = artistId,
                                title = currentAlbum,
                                normalizedTitle = currentAlbum.lowercase(),
                                coverUri = meta.localCoverUri,
                                createdAt = now,
                                updatedAt = now
                            )
                        } else null
                        val track = TrackEntity(
                            id = trackId,
                            primaryArtistId = artistId,
                            albumId = albumId,
                            title = meta.title,
                            normalizedTitle = meta.title.lowercase(),
                            displayArtistName = meta.artist,
                            displayAlbumTitle = meta.album,
                            durationMs = meta.durationMs,
                            coverUri = meta.localCoverUri,
                            canonicalAudioSourceType = "local",
                            isLiked = false,
                            isDownloadedByAura = false,
                            createdAt = file.lastModified(),
                            updatedAt = file.lastModified()
                        )
                        val mediaLink = TrackMediaLinkEntity(
                            id = "media_link_${file.absolutePath.hashCode()}",
                            trackId = trackId,
                            mediaStoreId = file.absolutePath.hashCode().toLong(),
                            contentUri = file.toURI().toString(),
                            fileSizeBytes = file.length(),
                            mimeType = "audio/" + file.extension.lowercase(),
                            dateModifiedEpochMs = file.lastModified(),
                            availabilityStatus = "present",
                            lastScannedAt = now
                        )

                        batchArtists.add(artist)
                        if (album != null) batchAlbums.add(album)
                        batchTracks.add(track)
                        batchLinks.add(mediaLink)
                        addedCount++
                    } catch (e: Exception) {
                        System.err.println("Scan: skipping ${file.name}: ${e.message}")
                    }
                    if (batchTracks.size >= BATCH_SIZE || index == files.size - 1) {
                        flushBatch()
                    }
                }
                onComplete(addedCount)
            } catch (e: Exception) {
                System.err.println("Error scanning local folder: ${e.message}")
                onComplete(0)
            }
        }
    }

    // =======================================================================
    // DÉLÉGATIONS PRATIQUES POUR LES COMPOSANTS UI
    // =======================================================================

    suspend fun createPlaylist(name: String) = playlistManager?.createPlaylist(name) ?: ""
    suspend fun renamePlaylist(id: String, newName: String) = playlistManager?.renamePlaylist(id, newName)
    suspend fun deletePlaylist(id: String) = playlistManager?.deletePlaylist(id)
    suspend fun addTrackToPlaylist(playlistId: String, trackId: String) = playlistManager?.addTrackToPlaylist(playlistId, trackId)
    suspend fun removeTrackFromPlaylist(playlistId: String, playlistItemId: String) = playlistManager?.removeTrackFromPlaylist(playlistId, playlistItemId)
    suspend fun deduplicatePlaylist(playlistId: String): Int = playlistManager?.deduplicatePlaylist(playlistId) ?: 0

    fun triggerTrackDownload(track: TrackSummary) {
        scope.launch(Dispatchers.IO) {
            downloadManager?.createDownload(track)
        }
    }
    fun clearCompletedDownloadJobs() {
        scope.launch(Dispatchers.IO) {
            downloadManager?.clearCompletedJobs()
        }
    }
    fun retryDownloadJob(jobId: String) {
        scope.launch(Dispatchers.IO) {
            downloadManager?.retryJob(jobId)
        }
    }
    fun cancelDownloadJob(jobId: String) {
        scope.launch(Dispatchers.IO) {
            downloadManager?.cancelJob(jobId)
        }
    }

    suspend fun searchCandidates(
        artist: String,
        title: String,
        query: String? = null,
        limit: Int = 10
    ): List<com.aura.music.data.network.YtmCandidateDto> {
        return downloadManager?.searchCandidates(artist, title, query, limit) ?: emptyList()
    }

    suspend fun reassignAudio(
        trackId: String,
        videoId: String,
        title: String,
        artistName: String,
        albumTitle: String? = null,
        coverUri: String? = null
    ): Result<String> {
        return downloadManager?.reassignAudio(trackId, videoId, title, artistName, albumTitle, coverUri)
            ?: Result.failure(IllegalStateException("DownloadManager not initialized"))
    }

    fun onAudioVersionReassigned(trackId: String) {
        downloadManager?.evictTrackCache(trackId)
        val current = _uiState.value.currentTrack
        if (current != null && current.trackId == trackId) {
            val currentPos = audioPlayer.getCurrentPosition()
            val wasPlaying = audioPlayer.isPlaying()
            scope.launch(Dispatchers.Default) {
                val newContentUri = database.trackDao().getTrackContentUri(trackId)
                val updatedQueued = current.copy(contentUri = newContentUri)
                playTrackItem(updatedQueued)
                if (currentPos > 0) {
                    audioPlayer.seekTo(currentPos)
                }
                if (!wasPlaying) {
                    audioPlayer.pause()
                }
            }
        }
    }

    fun triggerSingleFileDownload(track: TrackListRow) {
        scope.launch(Dispatchers.IO) {
            val token = apiToken ?: return@launch
            cloudSyncManager?.downloadCloudTrack(
                token = token,
                trackId = track.id,
                title = track.title,
                artistName = track.artistName,
                albumTitle = track.albumTitle,
                durationMs = track.durationMs ?: 0L,
                coverUri = track.coverUri
            )
        }
    }

    fun triggerSingleFileUpload(track: TrackListRow) {
        scope.launch(Dispatchers.IO) {
            val token = apiToken ?: return@launch
            cloudSyncManager?.uploadCloudTrack(token, track.id)
        }
    }

    fun triggerCloudDownloadAll(tracks: List<TrackListRow>) {
        scope.launch(Dispatchers.IO) {
            val token = apiToken ?: return@launch
            tracks.forEach { trk ->
                cloudSyncManager?.downloadCloudTrack(
                    token = token,
                    trackId = trk.id,
                    title = trk.title,
                    artistName = trk.artistName,
                    albumTitle = trk.albumTitle,
                    durationMs = trk.durationMs ?: 0L,
                    coverUri = trk.coverUri
                )
            }
        }
    }

    fun triggerCloudUploadAll(tracks: List<TrackListRow>) {
        scope.launch(Dispatchers.IO) {
            val token = apiToken ?: return@launch
            tracks.forEach { trk ->
                cloudSyncManager?.uploadCloudTrack(token, trk.id)
            }
        }
    }

    val cloudFileIds: StateFlow<Set<String>>
        get() = cloudSyncManager?.cloudFileIds ?: MutableStateFlow<Set<String>>(emptySet()).asStateFlow()

    fun triggerSingleFileDelete(track: TrackListRow, onComplete: ((Boolean) -> Unit)? = null) {
        scope.launch(Dispatchers.IO) {
            val token = apiToken ?: return@launch
            val success = cloudSyncManager?.deleteCloudTrack(token, track.id) ?: false
            withContext(Dispatchers.Main) {
                onComplete?.invoke(success)
            }
        }
    }

    suspend fun syncCloudData(token: String, onFinished: (() -> Unit)? = null) =
        performCloudSync(token, onFinished)

    suspend fun performCloudSync(token: String, onFinished: (() -> Unit)? = null) =
        cloudSyncManager?.performCloudSync(token, onFinished)

    suspend fun downloadCloudTrack(
        token: String,
        trackId: String,
        title: String,
        artistName: String,
        albumTitle: String?,
        durationMs: Long,
        coverUri: String?
    ) = cloudSyncManager?.downloadCloudTrack(token, trackId, title, artistName, albumTitle, durationMs, coverUri)

    suspend fun uploadCloudTrack(token: String, trackId: String) =
        cloudSyncManager?.uploadCloudTrack(token, trackId)

    suspend fun deleteCloudTrack(token: String, trackId: String): Boolean =
        cloudSyncManager?.deleteCloudTrack(token, trackId) ?: false

    fun clearStreamCache(): Long =
        cloudSyncManager?.clearStreamCache() ?: 0L
}
