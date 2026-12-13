package com.aura.music.ui.screens

import com.aura.music.ui.utils.rememberTrackLookupIndex
import com.aura.music.ui.utils.TrackLookupIndex

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Downloading
import com.aura.music.ui.theme.TextPrimary
import com.aura.music.ui.theme.TextSecondary
import com.aura.music.ui.components.ShimmerTrackList
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import com.aura.music.data.local.PlaylistListRow
import com.aura.music.ui.screens.SelectPlaylistDialog
import com.aura.music.ui.screens.DuplicateTrackInPlaylistDialog
import com.aura.music.data.repository.AddToPlaylistResult
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.IntentSenderRequest
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalFocusManager
import com.aura.music.ui.theme.BlazeOrange
import coil3.compose.AsyncImage
import com.aura.music.AuraApplication
import com.aura.music.data.local.TrackListRow
import com.aura.music.data.network.ArtistSummary
import com.aura.music.data.network.AlbumSummary
import com.aura.music.data.network.TrackSummary
import com.aura.music.data.repository.BestMatchResult
import com.aura.music.data.repository.LocalLibraryRepository
import com.aura.music.ui.RouteScaffold
import com.aura.music.ui.search.SearchViewModel
import com.aura.music.ui.search.unifySearchResults
import com.aura.music.ui.search.SearchViewModelFactory
import com.aura.music.ui.theme.ElevatedGraphite
import com.aura.music.ui.theme.HairlineDark
import com.aura.music.ui.player.PlayerViewModel
import com.aura.music.domain.player.PlayerEvent
import com.aura.music.ui.toQueuedTrack

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    repository: LocalLibraryRepository,
    refreshToken: Int,
    onRequestAudioPermission: () -> Unit,
    onPlayTrackInList: (TrackListRow, List<TrackListRow>, String) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenDownloads: () -> Unit,
    playerViewModel: PlayerViewModel,
    onRequestJobResolution: (String) -> Unit = {},
) {
    val focusManager = LocalFocusManager.current
    val application = androidx.compose.ui.platform.LocalContext.current.applicationContext as AuraApplication
    val searchRepository = application.container.searchRepository
    val enrichmentRepository = application.container.enrichmentRepository
    val downloadRepository = application.container.downloadRepository
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { androidx.compose.material3.SnackbarHostState() }
    val cloudFileRepository = application.container.cloudFileRepository
    val syncedCloudTrackIds by cloudFileRepository.syncedTrackIds.collectAsState(initial = emptySet())
    
    val allDownloadJobs by downloadRepository.getAllJobsWithTrack().collectAsState(initial = emptyList())
    val trackDownloadStatusMap = remember(allDownloadJobs) {
        allDownloadJobs.associate { job ->
            val status: TrackDownloadStatus = when (job.status) {
                "succeeded" -> TrackDownloadStatus.Downloaded
                "running" -> TrackDownloadStatus.Downloading((job.progressPercent ?: 0f) / 100f)
                "requires_resolution" -> TrackDownloadStatus.RequiresResolution(job.jobId)
                "queued" -> TrackDownloadStatus.Queued
                "failed" -> TrackDownloadStatus.Failed(job.errorCode, job.errorMessage)
                else -> TrackDownloadStatus.Idle
            }
            job.trackId to status
        }
    }

    val viewModel: SearchViewModel = viewModel(
        factory = SearchViewModelFactory(searchRepository, enrichmentRepository, application)
    )
    
    // LazyColumn evaluates its content later: capture one immutable frame, including
    // the derived union below, rather than reading a newer delegated State in it.
    val uiState = viewModel.uiState.collectAsState().value
    val lifecycleOwner = LocalLifecycleOwner.current

    var activeTrackForPlaylist by remember { mutableStateOf<TrackListRow?>(null) }
    var pendingDuplicatePrompt by remember { mutableStateOf<AddToPlaylistResult.AlreadyExists?>(null) }
    var trackToEditMetadata by remember { mutableStateOf<TrackListRow?>(null) }
    var trackToDelete by remember { mutableStateOf<TrackListRow?>(null) }
    var pendingDeleteTrackId by remember { mutableStateOf<String?>(null) }
    val intentSenderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            pendingDeleteTrackId?.let { trackId ->
                scope.launch {
                    repository.removeTrackFromDatabase(trackId)
                    pendingDeleteTrackId = null
                    viewModel.refreshDisplayedLocalResults()
                }
            }
        } else {
            pendingDeleteTrackId = null
        }
    }
    val playlistsState = produceState(initialValue = emptyList<PlaylistListRow>(), repository, refreshToken) {
        value = repository.getPlaylists()
    }
    val playlists = playlistsState.value

    val libraryRevision by repository.searchIndexRevision.collectAsState()
    val localTracksState = produceState(initialValue = emptyList<TrackListRow>(), repository, refreshToken, libraryRevision) {
        value = repository.getAllTracks()
    }
    val localTracks = localTracksState.value

    val cloudFiles by cloudFileRepository.cachedCloudFiles.collectAsState()
    LaunchedEffect(cloudFileRepository, refreshToken) {
        cloudFileRepository.getOrFetchCloudFiles()
    }
    val lookupIndex = rememberTrackLookupIndex(localTracks, cloudFiles, syncedCloudTrackIds)

    LaunchedEffect(refreshToken, libraryRevision, cloudFiles) {
        viewModel.refreshDisplayedLocalResults()
    }

    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshDisplayedLocalResults()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val unifiedResult = remember(uiState.currentFullSearchResult) { uiState.currentFullSearchResult?.let(::unifySearchResults) }
    var showAllResults by remember(uiState.currentFullSearchResult?.query) { mutableStateOf(false) }

    RouteScaffold(
        title = null,
        snackbarHostState = snackbarHostState,
    ) {
        com.aura.music.ui.components.AuraLazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item(key = "search:title") {
                Text("Recherche", style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp))
            }
            // Compact Top Search Bar + Downloads Button
            item(key = "search:input") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SearchBarInput(
                        query = uiState.query,
                        onQueryChange = viewModel::updateQuery,
                        onSubmit = {
                            focusManager.clearFocus(force = true)
                            viewModel.submitSearch()
                        },
                        onClear = viewModel::clearQuery,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onOpenDownloads,
                        modifier = Modifier
                            .size(48.dp)
                            .background(ElevatedGraphite, CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Downloading,
                            contentDescription = "Téléchargements",
                            tint = TextPrimary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }

            // Local and Online suggestions dropdown (only during typing with 3+ chars)
            if (uiState.shouldShowSuggestions) {
                item(key = "search:suggestions") {
                    LocalSuggestionsSection(
                        result = uiState.localSuggestions,
                        onSelectTrack = { track ->
                            focusManager.clearFocus(force = true)
                            viewModel.selectSuggestion(track.title)
                        },
                        onSelectArtist = { artist ->
                            focusManager.clearFocus(force = true)
                            viewModel.selectSuggestion(artist.name)
                        },
                        onSelectAlbum = { album ->
                            focusManager.clearFocus(force = true)
                            viewModel.selectSuggestion(album.title)
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // Recent searches (shown when no search is active and no suggestions)
            if (uiState.query.isBlank() && !uiState.isLoadingFullSearch && !uiState.isSearchComplete && uiState.recentQueries.isNotEmpty()) {
                item(key = "search:history") {
                    RecentSearchesSection(
                        queries = uiState.recentQueries,
                        onSelectQuery = { query ->
                            focusManager.clearFocus(force = true)
                            viewModel.selectRecentQuery(query)
                        },
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
            }

            if (uiState.isLoadingFullSearch) {
                item(key = "search:loading") {
                    ShimmerTrackList(count = 7, modifier = Modifier.padding(horizontal = 16.dp))
                }
            }

            // Error banner
            uiState.errorMessage?.let { message ->
                item(key = "search:error") {
                    ErrorBanner(
                        message = message,
                        onDismiss = viewModel::dismissError,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
            }

            // One scrollable result set, independent of the source of each row.
            val result = uiState.currentFullSearchResult
            if (!uiState.isLoadingFullSearch && uiState.isSearchComplete && result != null && unifiedResult != null) {
                unifiedSearchContent(
                    result = unifiedResult,
                    showAll = showAllResults,
                    onShowAll = { showAllResults = true },
                    artistsFirst = result.bestMatch is BestMatchResult.LocalArtist || result.bestMatch is BestMatchResult.OnlineArtist,
                    albumsFirst = result.bestMatch is BestMatchResult.LocalAlbum || result.bestMatch is BestMatchResult.OnlineAlbum,
                    onOpenArtist = { focusManager.clearFocus(force = true); onOpenArtist(it) },
                    onOpenAlbum = { focusManager.clearFocus(force = true); onOpenAlbum(it) },
                    libraryTrackContent = { selectedLocal ->
                        SearchTrackRowItem(
                                track = selectedLocal,
                                lookupIndex = lookupIndex,
                                tracks = result.localTracks,
                                onPlayTrack = { track, allTracks ->
                                    focusManager.clearFocus(force = true)
                                    onPlayTrackInList(track, allTracks, "search_local")
                                },
                                onLikeTrack = { trackId, isLiked ->
                                    viewModel.likeLocalTrack(trackId, isLiked)
                                },
                                onAddToPlaylist = { track -> activeTrackForPlaylist = track },
                                onOpenArtist = { artistId ->
                                    focusManager.clearFocus(force = true)
                                    onOpenArtist(artistId)
                                },
                                onOpenAlbum = { albumId ->
                                    focusManager.clearFocus(force = true)
                                    onOpenAlbum(albumId)
                                },
                                onDeleteTrack = { track ->
                                    trackToDelete = track
                                },
                                onAddToQueue = { track ->
                                    playerViewModel.onEvent(PlayerEvent.AddToQueue(track.toQueuedTrack()))
                                },
                                cloudFileRepository = cloudFileRepository,
                                syncedCloudTrackIds = syncedCloudTrackIds,
                                cloudFiles = cloudFiles,
                                snackbarHostState = snackbarHostState,
                                scope = scope,
                                localLibraryRepository = repository,
                                onRefresh = { viewModel.refreshDisplayedLocalResults() },
                                onEditMetadata = { track -> trackToEditMetadata = track },
                            )
                    },
                    onlineTrackContent = { selectedOnline ->
                        SearchOnlineTrackRowItem(
                                track = selectedOnline,
                                downloadStatus = lookupIndex.resolveDownloadStatus(selectedOnline.id, trackDownloadStatusMap),
                                isDownloadedLocally = !lookupIndex.findLocalResourceMatch(selectedOnline.id)?.contentUri.isNullOrBlank(),
                                isCloudOnly = (selectedOnline.isAvailableInCloud || lookupIndex.isCloudSynced(selectedOnline.id, selectedOnline.title, selectedOnline.displayArtistName, selectedOnline.displayAlbumTitle)) && lookupIndex.findLocalResourceMatch(selectedOnline.id) == null,
                                artists = result.onlineArtists,
                                albums = result.onlineAlbums,
                                onLikeTrack = { track -> viewModel.likeOnlineTrack(track) },
                                onPlayTrack = { track ->
                                    focusManager.clearFocus(force = true)
                                    val target = TrackListRow(track.id, null, null, track.title, track.displayArtistName,
                                        track.displayAlbumTitle, null, (track.durationMs?.toLong() ?: 0L), track.coverUri, track.isLiked, isrc = track.isrc)
                                    onPlayTrackInList(target, listOf(target), "search_online_tracks")
                                },
                                onAddToQueue = { track ->
                                    playerViewModel.onEvent(com.aura.music.domain.player.PlayerEvent.AddToQueue(
                                        com.aura.music.domain.player.QueuedTrack(track.id, track.title, track.displayArtistName,
                                            track.displayAlbumTitle, durationMs = (track.durationMs?.toLong() ?: 0L), coverUri = track.coverUri,
                                            source = com.aura.music.domain.player.TrackSource.PRIORITY, isrc = track.isrc)))
                                },
                                onDownloadTrack = { track ->
                                    val currentStatus = trackDownloadStatusMap[track.id] ?: TrackDownloadStatus.Idle
                                    when (currentStatus) {
                                        is TrackDownloadStatus.Downloaded -> {
                                            scope.launch {
                                                snackbarHostState.showSnackbar(
                                                    message = "${track.title} est déjà disponible hors-ligne.",
                                                    duration = androidx.compose.material3.SnackbarDuration.Short
                                                )
                                            }
                                        }
                                        is TrackDownloadStatus.RequiresResolution -> {
                                            onRequestJobResolution(currentStatus.jobId)
                                        }
                                        is TrackDownloadStatus.Downloading, TrackDownloadStatus.Queued -> {
                                            onOpenDownloads()
                                        }
                                        else -> {
                                            if (!application.container.authSessionManager.isLoggedIn.value) {
                                                scope.launch {
                                                    snackbarHostState.showSnackbar(
                                                        message = "Connexion requise pour télécharger depuis le Cloud.",
                                                        duration = androidx.compose.material3.SnackbarDuration.Short
                                                    )
                                                }
                                            } else {
                                                scope.launch {
                                                    downloadRepository.triggerDownload(
                                                        trackId = track.id,
                                                        isrc = track.isrc,
                                                        title = track.title,
                                                        artistName = track.displayArtistName,
                                                        albumTitle = track.displayAlbumTitle,
                                                        coverUri = track.coverUri,
                                                        userToken = application.container.authSessionManager.getBearerHeader()
                                                    ).collect { result ->
                                                        if (result.isSuccess) {
                                                            scope.launch {
                                                                val snackbarResult = snackbarHostState.showSnackbar(
                                                                    message = "Téléchargement lancé : ${track.title}",
                                                                    actionLabel = "Voir",
                                                                    duration = androidx.compose.material3.SnackbarDuration.Short
                                                                )
                                                                if (snackbarResult == androidx.compose.material3.SnackbarResult.ActionPerformed) {
                                                                    onOpenDownloads()
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                },
                                onUploadToCloud = { track ->
                                    if (!application.container.authSessionManager.isLoggedIn.value) {
                                        scope.launch {
                                            snackbarHostState.showSnackbar("Connexion requise pour sauvegarder sur le Cloud.")
                                        }
                                    } else {
                                        val matchedLocal = lookupIndex.findLocalResourceMatch(track.id)
                                        val trackIdToUpload = matchedLocal?.id ?: track.id
                                        scope.launch {
                                            snackbarHostState.showSnackbar("Envoi vers le Cloud lancé : ${track.title}")
                                            cloudFileRepository.uploadTrack(trackIdToUpload).collect { res ->
                                                res.onSuccess {
                                                    snackbarHostState.showSnackbar("Sauvegardé sur le Cloud : ${track.title}")
                                                    cloudFileRepository.refreshSyncedTrackIds()
                                                }.onFailure { err ->
                                                    snackbarHostState.showSnackbar("Échec de l'upload : ${err.message}")
                                                }
                                            }
                                        }
                                    }
                                },
                                onDeleteDownload = { trackId ->
                                    trackToDelete = localTracks.firstOrNull { it.id == trackId }
                                },
                                onOpenArtist = { artistId ->
                                    focusManager.clearFocus(force = true)
                                    onOpenArtist(artistId)
                                },
                                onOpenAlbum = { albumId ->
                                    focusManager.clearFocus(force = true)
                                    onOpenAlbum(albumId)
                                },
                            )
                    },
                )
            }

            item { Spacer(modifier = Modifier.height(24.dp)) }
        }
    }

    if (activeTrackForPlaylist != null) {
        SelectPlaylistDialog(
            playlists = playlists,
            onDismiss = { activeTrackForPlaylist = null },
            onPlaylistSelected = { playlist ->
                val track = activeTrackForPlaylist!!
                activeTrackForPlaylist = null
                scope.launch {
                    val result = repository.addTrackToPlaylist(
                        playlistId = playlist.id,
                        trackId = track.id,
                        isrc = track.isrc,
                        contextType = "search",
                        title = track.title,
                        artistName = track.artistName,
                        albumTitle = track.albumTitle,
                        durationMs = track.durationMs,
                        coverUri = track.coverUri
                    )
                    if (result is AddToPlaylistResult.AlreadyExists) {
                        pendingDuplicatePrompt = result
                    }
                }
            }
        )
    }

    pendingDuplicatePrompt?.let { prompt ->
        DuplicateTrackInPlaylistDialog(
            playlistName = prompt.playlistName,
            onConfirm = {
                scope.launch {
                    repository.addTrackToPlaylist(
                        playlistId = prompt.playlistId,
                        trackId = prompt.trackId,
                        contextType = "search",
                        allowDuplicate = true
                    )
                    pendingDuplicatePrompt = null
                }
            },
            onDismiss = { pendingDuplicatePrompt = null }
        )
    }

    if (trackToDelete != null) {
        val isPresentInCloud = lookupIndex.isCloudSynced(trackToDelete!!.id, trackToDelete!!.title, trackToDelete!!.artistName, trackToDelete!!.albumTitle)
        ConfirmDialog(
            title = if (isPresentInCloud) "Supprimer le téléchargement ?" else "Supprimer de l'appareil ?",
            message = if (isPresentInCloud) {
                "Voulez-vous supprimer le fichier local de « ${trackToDelete!!.title} » pour libérer de l'espace ? Le titre restera disponible en streaming sur votre Cloud."
            } else {
                "Voulez-vous vraiment supprimer « ${trackToDelete!!.title} » de votre appareil ? Cette action supprimera définitivement le fichier physique."
            },
            confirmLabel = if (isPresentInCloud) "Supprimer le fichier local" else "Supprimer",
            onDismiss = { trackToDelete = null },
            onConfirm = {
                val t = trackToDelete!!
                trackToDelete = null
                if (isPresentInCloud) {
                    scope.launch {
                        cloudFileRepository.removeLocalFile(t.id)
                        repository.refreshLocalMediaIndex()
                        viewModel.refreshDisplayedLocalResults()
                        snackbarHostState.showSnackbar("Téléchargement local supprimé. Titre conservé sur le Cloud.")
                    }
                } else {
                    val trackId = t.id
                    pendingDeleteTrackId = trackId
                    scope.launch {
                        val pendingIntent = repository.deleteTrack(trackId)
                        if (pendingIntent != null) {
                            try {
                                val intentSenderRequest = IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                                intentSenderLauncher.launch(intentSenderRequest)
                            } catch (e: Exception) {
                                android.util.Log.e("SearchScreen", "Failed to launch intent sender for delete", e)
                                pendingDeleteTrackId = null
                            }
                        } else {
                            pendingDeleteTrackId = null
                            viewModel.refreshDisplayedLocalResults()
                        }
                    }
                }
            }
        )
    }

    if (trackToEditMetadata != null) {
        EditTrackMetadataBottomSheet(
            track = trackToEditMetadata!!,
            apiService = application.container.auraApiService,
            localLibraryRepository = repository,
            onDismiss = { trackToEditMetadata = null },
            onTrackUpdated = {
                trackToEditMetadata = null
                viewModel.refreshDisplayedLocalResults()
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SearchBarInput(
    query: String,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    var textFieldValue by remember(query) {
        mutableStateOf(TextFieldValue(text = query, selection = androidx.compose.ui.text.TextRange(query.length)))
    }
    var submitKeyPressed by remember { mutableStateOf(false) }
    val submit = {
        keyboardController?.hide()
        focusManager.clearFocus(force = true)
        onSubmit()
    }

    OutlinedTextField(
        value = textFieldValue,
        onValueChange = { newValue ->
            textFieldValue = newValue
            onQueryChange(newValue.text)
        },
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .onPreviewKeyEvent { event ->
                // Hardware Enter must use the same path as the IME search action.
                // Leave composing input to the IME (e.g. candidate confirmation).
                if (event.key == Key.Enter || event.key == Key.NumPadEnter) {
                    when (event.type) {
                        KeyEventType.KeyDown -> {
                            submitKeyPressed = textFieldValue.composition == null
                            submitKeyPressed
                        }
                        KeyEventType.KeyUp -> {
                            val handled = submitKeyPressed
                            submitKeyPressed = false
                            if (handled) submit()
                            handled
                        }
                        else -> false
                    }
                } else false
            },
        placeholder = { Text("Rechercher...") },
        leadingIcon = {
            Icon(
                Icons.Rounded.Search,
                contentDescription = "Rechercher",
                modifier = Modifier.size(20.dp)
            )
        },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = onClear, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = "Effacer",
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        },
        singleLine = true,
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = com.aura.music.ui.theme.DarkGraphite,
            unfocusedContainerColor = com.aura.music.ui.theme.DarkGraphite,
            focusedBorderColor = BlazeOrange,
            unfocusedBorderColor = Color.Transparent,
        ),
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Text,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Search
        ),
        keyboardActions = KeyboardActions(
            onSearch = { submit() }
        )
    )
}


/** Local suggestions live in the page, immediately below the search field. */
@Composable
internal fun LocalSuggestionsSection(
    result: com.aura.music.data.repository.HybridSearchResult?,
    onSelectTrack: (TrackListRow) -> Unit,
    onSelectArtist: (com.aura.music.data.local.ArtistBrowseRow) -> Unit,
    onSelectAlbum: (com.aura.music.data.local.AlbumBrowseRow) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (result == null) return
    val suggestions = buildList<Pair<com.aura.music.ui.search.SearchBrowseEntry, () -> Unit>> {
        result.localArtists.take(2).forEach { artist ->
            add(com.aura.music.ui.search.SearchBrowseEntry("artist:${artist.id}", artist.name, "Artiste", artist.pictureUri) to { onSelectArtist(artist) })
        }
        result.localTracks.take(3).forEach { track ->
            add(com.aura.music.ui.search.SearchBrowseEntry("track:${track.id}", track.title, track.artistName, track.coverUri) to { onSelectTrack(track) })
        }
        result.localAlbums.take(2).forEach { album ->
            add(com.aura.music.ui.search.SearchBrowseEntry("album:${album.id}", album.title, album.artistName ?: "Album", album.coverUri) to { onSelectAlbum(album) })
        }
    }.take(5)
    Column(modifier = modifier) {
        suggestions.forEach { (row, select) ->
            androidx.compose.runtime.key(row.id) {
                SearchBrowseRow(row, row.id.startsWith("artist:")) { select() }
            }
        }
    }
}

/**
 * Recent searches section.
 */
@Composable
private fun RecentSearchesSection(
    queries: List<String>,
    onSelectQuery: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            "Récemment",
            style = MaterialTheme.typography.titleMedium,
        )

        queries.forEach { query ->
            androidx.compose.runtime.key(query) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelectQuery(query) }
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                    Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(20.dp))
                    Text(query, style = MaterialTheme.typography.bodyLarge)
            }
            }
        }
    }
}

/**
 * Error banner.
 */
@Composable
private fun ErrorBanner(
    message: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    androidx.compose.material3.Card(
        modifier = modifier.fillMaxWidth(),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF4A2A2A))
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Erreur de recherche",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                Text(
                    message,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.8f)
                )
            }
            IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = "Fermer",
                    modifier = Modifier.size(18.dp),
                    tint = Color.White
                )
            }
        }
    }
}

/**
 * Placeholder cover for missing images.
 */
@Composable
private fun PlaceholderCover(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .background(Color.Gray)
            .clip(RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Rounded.Search, contentDescription = null, tint = Color.White)
    }
}

/**
 * Section title.
 */
@Composable
private fun SectionTitle(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold
        )
        Text(
            subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun normalize(value: String): String {
    val slug = value
        .trim()
        .lowercase()
        .replace(Regex("[^\\p{L}\\p{N}]+"), "-")
        .trim('-')
    if (slug.isNotBlank()) return slug
    val bytes = value.trim().lowercase().toByteArray(Charsets.UTF_8)
    val digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
    val hex = digest.joinToString("") { "%02x".format(it) }
    return hex.take(16).ifBlank { "unknown" }
}

@Composable
private fun SearchTrackRowItem(
    track: TrackListRow,
    lookupIndex: TrackLookupIndex,
    tracks: List<TrackListRow>,
    onPlayTrack: (TrackListRow, List<TrackListRow>) -> Unit,
    onAddToQueue: (TrackListRow) -> Unit,
    onLikeTrack: ((String, Boolean) -> Unit)? = null,
    onAddToPlaylist: ((TrackListRow) -> Unit)? = null,
    onOpenArtist: ((String) -> Unit)? = null,
    onOpenAlbum: ((String) -> Unit)? = null,
    onDeleteTrack: ((TrackListRow) -> Unit)? = null,
    cloudFileRepository: com.aura.music.data.repository.CloudFileRepository,
    syncedCloudTrackIds: Set<String>,
    cloudFiles: List<com.aura.music.data.network.SyncedFileResponseData> = emptyList(),
    snackbarHostState: androidx.compose.material3.SnackbarHostState,
    scope: kotlinx.coroutines.CoroutineScope,
    localLibraryRepository: com.aura.music.data.repository.LocalLibraryRepository,
    onRefresh: () -> Unit,
    onEditMetadata: ((TrackListRow) -> Unit)? = null,
) {
    val currentOnPlay = rememberUpdatedState(onPlayTrack)
    val currentOnQueue = rememberUpdatedState(onAddToQueue)
    val currentOnLike = rememberUpdatedState(onLikeTrack)
    val currentOnPlaylist = rememberUpdatedState(onAddToPlaylist)
    val currentOnArtist = rememberUpdatedState(onOpenArtist)
    val currentOnAlbum = rememberUpdatedState(onOpenAlbum)
    val currentOnDelete = rememberUpdatedState(onDeleteTrack)
    val currentOnEditMetadata = rememberUpdatedState(onEditMetadata)

    val onClick = remember(track.id, tracks) { { currentOnPlay.value(track, tracks) } }
    val onAddToQueueClick = remember(track.id) { { currentOnQueue.value(track) } }
    
    val onLikeClick = remember(track.id, track.isLiked, currentOnLike.value != null) {
        val cb = currentOnLike.value
        if (cb != null) {
            { cb(track.id, track.isLiked) }
        } else null
    }
    
    val onAddToPlaylistClick = remember(track.id, currentOnPlaylist.value != null) {
        val cb = currentOnPlaylist.value
        if (cb != null) {
            { cb(track) }
        } else null
    }

    val artistId = track.artistId
    val hasArtist = !artistId.isNullOrBlank() && currentOnArtist.value != null
    val onViewArtistClick = remember(track.id, artistId, hasArtist) {
        val cb = currentOnArtist.value
        if (hasArtist && cb != null) {
            { cb(artistId!!) }
        } else null
    }

    val albumId = track.albumId
    val hasAlbum = !albumId.isNullOrBlank() && currentOnAlbum.value != null
    val onViewAlbumClick = remember(track.id, albumId, hasAlbum) {
        val cb = currentOnAlbum.value
        if (hasAlbum && cb != null) {
            { cb(albumId!!) }
        } else null
    }

    val onDeleteClick = remember(track.id, currentOnDelete.value != null) {
        val cb = currentOnDelete.value
        if (cb != null) {
            { cb(track) }
        } else null
    }

    val isLocalScanned = track.contentUri?.startsWith("content://") == true || track.contentUri?.startsWith("file://") == true || track.contentUri?.startsWith("/") == true
    val isDownloadedLocally = !track.contentUri.isNullOrBlank()

    val isPresentInCloud = lookupIndex.isCloudSynced(track.id, track.title, track.artistName, track.albumTitle)
    val isAlreadySynced = isPresentInCloud
    val onUploadToCloudLambda = remember(track.id, isLocalScanned, isAlreadySynced) {
        if (isLocalScanned && !isAlreadySynced) {
            {
                scope.launch {
                    snackbarHostState.showSnackbar("Upload lancé pour : ${track.title}")
                    cloudFileRepository.uploadTrack(track.id).collect { res ->
                        res.onSuccess {
                            snackbarHostState.showSnackbar("Upload réussi : ${track.title}")
                            cloudFileRepository.refreshSyncedTrackIds()
                            onRefresh()
                        }.onFailure { err ->
                            snackbarHostState.showSnackbar("Échec de l'upload : ${err.message}")
                        }
                    }
                }
                Unit
            }
        } else null
    }

    val isCloudOnly = !isDownloadedLocally
    val onDownloadFromCloudLambda = remember(track.id, isCloudOnly, isPresentInCloud) {
        if (isCloudOnly && isPresentInCloud) {
            {
                scope.launch {
                    snackbarHostState.showSnackbar("Téléchargement cloud lancé pour : ${track.title}")
                    cloudFileRepository.downloadTrack(
                        trackId = track.id,
                        title = track.title,
                        artistName = track.artistName,
                        albumTitle = track.albumTitle,
                        durationMs = track.durationMs,
                        artistId = track.artistId,
                        albumId = track.albumId,
                        coverUri = track.coverUri
                    ).collect { res ->
                        res.onSuccess {
                            snackbarHostState.showSnackbar("Téléchargement cloud réussi : ${track.title}")
                            localLibraryRepository.refreshLocalMediaIndex()
                            onRefresh()
                        }.onFailure { err ->
                            snackbarHostState.showSnackbar("Échec du téléchargement : ${err.message}")
                        }
                    }
                }
                Unit
            }
        } else null
    }

    val reassignAudioLocalCallback = com.aura.music.ui.components.LocalReassignAudio.current
    val onLocalChangeAudioVersionLambda = remember(track.id, reassignAudioLocalCallback != null) {
        if (reassignAudioLocalCallback != null) {
            {
                reassignAudioLocalCallback(
                    com.aura.music.ui.components.ReassignAudioTarget(
                        trackId = track.id,
                        title = track.title,
                        artist = track.artistName ?: "",
                        album = track.albumTitle,
                        coverUri = track.coverUri
                    )
                )
            }
        } else null
    }

    SharedTrackRowItem(
        title = track.title,
        subtitle = track.artistName ?: "",
        coverUri = track.coverUri,
        onClick = onClick,
        showCover = true,
        contextType = "standard",
        isLiked = track.isLiked,
        downloadStatus = if (isDownloadedLocally) TrackDownloadStatus.Downloaded else TrackDownloadStatus.Idle,
        isCloudOnly = isCloudOnly,
        onLike = onLikeClick,
        onUnlike = onLikeClick,
        onAddToQueue = onAddToQueueClick,
        onAddToPlaylist = onAddToPlaylistClick,
        onViewArtist = onViewArtistClick,
        onViewAlbum = onViewAlbumClick,
        onDeleteDownload = if (isDownloadedLocally) onDeleteClick else null,
        onUploadToCloud = onUploadToCloudLambda,
        onDownloadFromCloud = onDownloadFromCloudLambda,
        onEditMetadata = if (currentOnEditMetadata.value != null) { { currentOnEditMetadata.value?.invoke(track) } } else null,
        onChangeAudioVersion = onLocalChangeAudioVersionLambda
    )
}

@Composable
private fun SearchOnlineTrackRowItem(
    track: TrackSummary,
    artists: List<ArtistSummary>,
    albums: List<AlbumSummary>,
    downloadStatus: TrackDownloadStatus = TrackDownloadStatus.Idle,
    isDownloadedLocally: Boolean = false,
    isCloudOnly: Boolean = false,
    onLikeTrack: ((TrackSummary) -> Unit)? = null,
    onPlayTrack: (TrackSummary) -> Unit,
    onAddToQueue: ((TrackSummary) -> Unit)? = null,
    onDownloadTrack: (TrackSummary) -> Unit,
    onUploadToCloud: ((TrackSummary) -> Unit)? = null,
    onDeleteDownload: ((String) -> Unit)? = null,
    onOpenArtist: (String) -> Unit,
    onOpenAlbum: (String) -> Unit,
) {
    val currentOnPlay = rememberUpdatedState(onPlayTrack)
    val currentOnQueue = rememberUpdatedState(onAddToQueue)
    val currentOnDownload = rememberUpdatedState(onDownloadTrack)
    val currentOnUploadToCloud = rememberUpdatedState(onUploadToCloud)
    val currentOnDeleteDownload = rememberUpdatedState(onDeleteDownload)
    val currentOnArtist = rememberUpdatedState(onOpenArtist)
    val currentOnAlbum = rememberUpdatedState(onOpenAlbum)
    val currentOnLike = rememberUpdatedState(onLikeTrack)

    val onClick = remember(track.id) { { currentOnPlay.value(track) } }
    val onAddToQueueClick = remember(track.id, currentOnQueue.value != null) {
        val cb = currentOnQueue.value
        if (cb != null) {
            { cb(track) }
        } else null
    }
    val onDownload = remember(track.id) { { currentOnDownload.value(track) } }
    val onUpload = remember(track.id, currentOnUploadToCloud.value != null) {
        val cb = currentOnUploadToCloud.value
        if (cb != null) {
            { cb(track) }
        } else null
    }
    val onDelete = remember(track.id, currentOnDeleteDownload.value != null) {
        val cb = currentOnDeleteDownload.value
        if (cb != null) {
            { cb(track.id) }
        } else null
    }
    val onLikeClick = remember(track.id, currentOnLike.value != null) {
        val cb = currentOnLike.value
        if (cb != null) {
            { cb(track) }
        } else null
    }

    val effectiveDownloadStatus = when {
        isDownloadedLocally -> TrackDownloadStatus.Downloaded
        downloadStatus is TrackDownloadStatus.Downloading -> downloadStatus
        downloadStatus is TrackDownloadStatus.RequiresResolution -> downloadStatus
        downloadStatus is TrackDownloadStatus.Queued -> downloadStatus
        downloadStatus is TrackDownloadStatus.Failed -> downloadStatus
        isCloudOnly -> TrackDownloadStatus.Idle
        else -> TrackDownloadStatus.NotDownloaded
    }

    val onViewArtist = remember(track.id, track.artistId, track.displayArtistName, artists) {
        {
            val artistIdToOpen = track.artistId ?: artists.firstOrNull { it.name.trim().equals(track.displayArtistName.trim(), ignoreCase = true) }?.id ?: "artist:${normalize(track.displayArtistName)}"
            currentOnArtist.value(artistIdToOpen)
        }
    }
    val onViewAlbum = remember(track.id, track.albumId, track.displayArtistName, track.displayAlbumTitle, albums) {
        track.displayAlbumTitle?.let { albumTitle ->
            {
                val albumIdToOpen = track.albumId ?: albums.firstOrNull { it.title.trim().equals(albumTitle.trim(), ignoreCase = true) }?.id ?: "album:${normalize(track.displayArtistName)}:${normalize(albumTitle)}"
                currentOnAlbum.value(albumIdToOpen)
            }
        }
    }

    val reassignAudioOnlineCallback = com.aura.music.ui.components.LocalReassignAudio.current
    val onOnlineChangeAudioVersionLambda = remember(track.id, reassignAudioOnlineCallback != null) {
        if (reassignAudioOnlineCallback != null) {
            {
                reassignAudioOnlineCallback(
                    com.aura.music.ui.components.ReassignAudioTarget(
                        trackId = track.id,
                        title = track.title,
                        artist = track.displayArtistName,
                        album = track.displayAlbumTitle,
                        coverUri = track.coverUri
                    )
                )
            }
        } else null
    }

    SharedTrackRowItem(
        title = track.title,
        subtitle = track.displayArtistName,
        coverUri = track.coverUri,
        onClick = onClick,
        showCover = true,
        contextType = "search_online",
        isLiked = track.isLiked,
        downloadStatus = effectiveDownloadStatus,
        isCloudOnly = isCloudOnly,
        onLike = if (isDownloadedLocally || isCloudOnly) onLikeClick else null,
        onUnlike = if (isDownloadedLocally || isCloudOnly) onLikeClick else null,
        onAddToQueue = onAddToQueueClick,
        onDownload = onDownload,
        onUploadToCloud = if (isDownloadedLocally && !isCloudOnly) onUpload else null,
        onDeleteDownload = if (isDownloadedLocally) onDelete else null,
        onViewArtist = onViewArtist,
        onViewAlbum = onViewAlbum,
        onChangeAudioVersion = if (isDownloadedLocally || isCloudOnly) onOnlineChangeAudioVersionLambda else null
    )
}
