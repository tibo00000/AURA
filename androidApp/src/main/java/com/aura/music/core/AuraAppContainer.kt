package com.aura.music.core

import android.content.Context
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collectLatest
import com.aura.music.data.local.AuraDatabase
import com.aura.music.data.media.MediaStoreAudioDataSource
import com.aura.music.data.network.AuraApiService
import com.aura.music.data.player.PlaybackStateStore
import com.aura.music.data.player.QueueManager
import com.aura.music.data.repository.EnrichmentRepository
import com.aura.music.data.repository.LocalLibraryRepository
import com.aura.music.data.repository.SearchRepository
import com.aura.music.data.repository.DownloadRepository
import com.aura.music.ui.downloads.DownloadsViewModel
import com.aura.music.domain.player.PlaybackOrchestrator
import com.aura.music.ui.player.PlayerViewModel

class AuraAppContainer(context: Context) {
    private val appContext = context.applicationContext

    val applicationScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default
    )

    init {
        // No database, token access or network work in the startup window.
        applicationScope.launch {
            kotlinx.coroutines.delay(30_000)
            authSessionManager.sessionScope.collectLatest { owner ->
                isrcEnrichmentCoordinator.clear()
                localIsrcReviewCoordinator.clear()
                if (owner != null) {
                    val legacy = com.aura.music.data.metadata.MetadataTransitionCoordinator(
                        database, authSessionManager, auraApiService,
                        com.aura.music.data.playlist.PlaylistSourceReader(spotifyAuthManager::getValidAccessToken),
                        onChanged = localLibraryRepository::invalidateSearchIndex,
                        networkAllowed = ::enrichmentNetworkAllowed,
                        cloudInventory = { cloudFileRepository.getOrFetchCloudFiles().getOrThrow() },
                    )
                    while (authSessionManager.isCurrent(owner)) {
                        enrichmentSettings = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { database.userSettingsDao().getSettings() }
                        isrcEnrichmentCoordinator.pass(owner)
                        if (isrcEnrichmentCoordinator.progress.value?.phase == "completed") {
                            localIsrcReviewCoordinator.pass(owner)
                            localIsrcReviewCoordinator.verifyHistory(owner)
                        }
                        val localOnly = isrcEnrichmentCoordinator.progress.value?.phase == "running"
                        if (!localOnly) legacy.run(owner, maxTracks = 5)
                        kotlinx.coroutines.delay(if (localOnly) 500 else 60_000)
                    }
                }
            }
        }
    }

    private val database by lazy { AuraDatabase.getInstance(appContext) }
    private fun enrichmentNetworkAllowed(): Boolean = com.aura.music.data.network.NetworkPolicyChecker.isAllowed(
        onlineSearchEnabled = enrichmentSettings?.onlineSearchEnabled ?: false,
        policy = enrichmentSettings?.onlineSearchNetworkPolicy ?: "wifi_only", context = appContext)
    @Volatile private var enrichmentSettings: com.aura.music.data.local.UserSettingsEntity? = null
    internal val isrcEnrichmentCoordinator by lazy {
        com.aura.music.data.metadata.IsrcEnrichmentCoordinator(database, authSessionManager, auraApiService,
            cloudInventory = {
                enrichmentSettings = database.userSettingsDao().getSettings()
                cloudFileRepository.getOrFetchCloudFiles().getOrThrow()
            },
            spotifyMetadata = { com.aura.music.data.playlist.PlaylistSourceReader(spotifyAuthManager::getValidAccessToken).readTrackMetadata(it) },
            networkAllowed = ::enrichmentNetworkAllowed, onChanged = localLibraryRepository::invalidateSearchIndex,
            cachedInventory = cloudFileRepository::currentCachedCloudFiles)
    }
    internal val localIsrcReviewCoordinator by lazy {
        com.aura.music.data.metadata.LocalIsrcReviewCoordinator(database, authSessionManager, auraApiService,
            cloudInventory = { cloudFileRepository.getOrFetchCloudFiles().getOrThrow() },
            networkAllowed = {
                enrichmentSettings = database.userSettingsDao().getSettings()
                enrichmentNetworkAllowed()
            },
            onChanged = localLibraryRepository::invalidateSearchIndex,
            refreshedCloudInventory = { cloudFileRepository.getOrFetchCloudFiles(forceRefresh = true).getOrThrow() })
    }
    private val mediaStoreAudioDataSource by lazy { MediaStoreAudioDataSource(appContext) }

    val authSessionManager by lazy {
        AuthSessionManager.getInstance(appContext)
    }

    val syncRepository by lazy {
        com.aura.music.data.repository.SyncRepository(
            database = database,
            apiService = auraApiService,
            context = appContext,
            authSessionManager = authSessionManager,
        )
    }

    val localLibraryRepository: LocalLibraryRepository by lazy {
        LocalLibraryRepository(
            database = database,
            mediaStoreAudioDataSource = mediaStoreAudioDataSource,
            syncRepositoryProvider = { syncRepository },
            cloudFileRepositoryProvider = { cloudFileRepository },
            apiService = auraApiService,
            context = appContext
        )
    }

    val auraApiService: AuraApiService by lazy {
        authenticatedApi(authSessionManager)
    }

    val cloudFileRepository by lazy {
        com.aura.music.data.repository.CloudFileRepository(
            database = database,
            apiService = auraApiService,
            context = appContext,
            downloadRepositoryProvider = { downloadRepository },
            onLibraryChanged = { localLibraryRepository.invalidateSearchIndex() },
        )
    }

    val enrichmentRepository by lazy {
        EnrichmentRepository(
            database = database,
            apiService = auraApiService,
            context = appContext,
        )
    }

    val searchRepository by lazy {
        SearchRepository(
            localLibraryRepository = localLibraryRepository,
            auraApiService = auraApiService,
            enrichmentRepository = enrichmentRepository,
        )
    }

    val downloadRepository by lazy {
        DownloadRepository(
            database = database,
            apiService = auraApiService,
            context = appContext
        )
    }

    val downloadsViewModelFactory by lazy {
        DownloadsViewModel.Factory(
            downloadRepository = downloadRepository,
            tokenProvider = { authSessionManager.getBearerHeader() }
        )
    }

    val queueManager by lazy { QueueManager() }
    val listeningControlSignals = com.aura.music.data.player.ListeningControlSignals()
    val listeningStatisticsStore by lazy {
        com.aura.music.data.player.ListeningStatisticsStore(database, applicationScope) { syncRepository.triggerManualSync() }
    }

    val playbackStateStore by lazy {
        PlaybackStateStore(
            snapshotDao = database.playbackSnapshotDao(),
            database = database,
            apiService = auraApiService,
            context = appContext
        )
    }

    val trackPlaybackResolver by lazy {
        com.aura.music.domain.player.TrackPlaybackResolver(
            context = appContext,
            database = database
        )
    }

    val musicalPlaybackResources by lazy {
        com.aura.music.domain.player.MusicalPlaybackResources(
            context = appContext, owner = { authSessionManager.sessionScope.value },
            revision = { localLibraryRepository.searchIndexRevision.value },
            files = cloudFileRepository::currentCachedCloudFiles,
            localRows = localLibraryRepository::getAllTracks,
            rememberTargets = localLibraryRepository::rememberPlaybackTargets,
            changes = kotlinx.coroutines.flow.combine(localLibraryRepository.searchIndexRevision,
                cloudFileRepository.cachedCloudFiles, authSessionManager.sessionScope) { version, files, owner ->
                Triple(version, files, owner) as Any
            },
            localResourceRevision = { id ->
                database.trackDao().getMediaLinkByTrackId(id)?.let {
                    "${it.contentUri}:${it.fileSizeBytes}:${it.dateModifiedEpochMs}:${it.availabilityStatus}"
                }
            },
        )
    }

    val playbackOrchestrator by lazy {
        PlaybackOrchestrator(
            context = appContext,
            queueManager = queueManager,
            stateStore = playbackStateStore,
            repository = localLibraryRepository,
            playbackResolver = trackPlaybackResolver,
            playlistPlaybackProvider = { playlistPlayback },
            musicalResourcesProvider = { musicalPlaybackResources },
            onListeningControl = { event, track ->
                val reason = when (event) {
                    com.aura.music.domain.player.PlayerEvent.Next -> "next"
                    com.aura.music.domain.player.PlayerEvent.Previous -> "previous"
                    is com.aura.music.domain.player.PlayerEvent.PlayTrack,
                    is com.aura.music.domain.player.PlayerEvent.PlayPriorityQueueItem,
                    is com.aura.music.domain.player.PlayerEvent.PlayMainQueueItem -> "selection"
                    else -> null
                }
                if (reason != null) listeningControlSignals.mark(track?.internalId, reason)
            },
        )
    }

    val playerViewModelFactory by lazy {
        PlayerViewModel.Factory(playbackOrchestrator, localLibraryRepository)
    }

    val connectivityObserver by lazy {
        ConnectivityObserver(appContext)
    }

    val spotifyAuthManager by lazy {
        com.aura.music.data.spotify.SpotifyAuthManager(appContext)
    }

    val playlistSourceRepository by lazy {
        com.aura.music.data.playlist.PlaylistSourceRepository(
            database, auraApiService, authSessionManager, syncRepository,
            com.aura.music.data.playlist.PlaylistSourceReader(spotifyAuthManager::getValidAccessToken),
        )
    }

    val playlistPlayback by lazy {
        com.aura.music.domain.player.PlaylistPlayback(
            authSessionManager, playlistSourceRepository, applicationScope, cloudFileRepository::getCachedCloudTrackIds,
            resolver = { trackPlaybackResolver },
            mediaStore = mediaStoreAudioDataSource,
            refreshDownloadJobs = { owner ->
                val bearer = authSessionManager.validSession(scope = owner).bearer
                val jobsConfirmed = downloadRepository.syncActiveJobs(bearer)
                if (!authSessionManager.isCurrent(owner)) false else {
                    localLibraryRepository.invalidateSearchIndex()
                    val inventory = cloudFileRepository.getOrFetchCloudFiles(forceRefresh = true)
                    if (!authSessionManager.isCurrent(owner)) false else {
                        jobsConfirmed && inventory.isSuccess
                    }
                }
            },
        )
    }

    val playlistImportExportManager by lazy {
        com.aura.music.data.playlist.PlaylistImportExportManager(
            context = appContext,
            libraryRepository = localLibraryRepository,
            spotifyAuthManager = spotifyAuthManager,
            downloadRepository = downloadRepository,
            sourceRepository = playlistSourceRepository,
            sourceReader = com.aura.music.data.playlist.PlaylistSourceReader(spotifyAuthManager::getValidAccessToken),
        )
    }

    val appUpdateManager by lazy {
        AppUpdateManager(
            context = appContext,
            apiService = auraApiService,
            scope = applicationScope,
        )
    }

    val whatsNewViewModelFactory by lazy {
        com.aura.music.ui.version.WhatsNewViewModel.Factory(
            context = appContext,
            repository = localLibraryRepository,
        )
    }
}


