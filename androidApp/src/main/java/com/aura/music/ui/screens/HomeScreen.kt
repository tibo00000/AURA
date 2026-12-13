package com.aura.music.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aura.music.data.local.*
import com.aura.music.data.repository.AddToPlaylistResult
import com.aura.music.data.repository.LocalLibraryRepository
import com.aura.music.data.repository.ResumeItem
import com.aura.music.ui.RouteScaffold
import com.aura.music.ui.components.AuraLazyColumn
import com.aura.music.ui.components.ShimmerCard
import com.aura.music.ui.components.ShimmerTrackList
import com.aura.music.ui.components.rememberShimmerBrush
import com.aura.music.ui.theme.*
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    repository: LocalLibraryRepository, refreshToken: Int, onRequestAudioPermission: () -> Unit,
    onPlayTrackInList: (TrackListRow, List<TrackListRow>, String) -> Unit,
    onOpenPlaylist: (String) -> Unit, onOpenDownloads: () -> Unit, onOpenPlayer: () -> Unit,
    onOpenArtist: (String) -> Unit, onOpenAlbum: (String) -> Unit, onOpenCloudSync: () -> Unit,
    onOpenFavorites: () -> Unit,
    onPlayDiscovery: ((TrackListRow, List<TrackListRow>, String, Set<String>) -> Unit)? = null,
    onAddToQueue: ((TrackListRow) -> Unit)? = null,
    onOpenMix: () -> Unit = {},
    onOpenExploration: () -> Unit = {},
) {
    val owner by repository.weeklyMixSession.sessionScope.collectAsState()
    val store = repository.homeState
    val cached by store.local.collectAsState()
    val home = cached.takeIf { it.owner == owner }
    var playlistTrack by remember(owner) { mutableStateOf<TrackListRow?>(null) }
    var duplicate by remember(owner) { mutableStateOf<AddToPlaylistResult.AlreadyExists?>(null) }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val hasAudioPermission = remember(repository, refreshToken) { repository.hasAudioPermission() }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(store, lifecycle, owner, refreshToken) {
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            while (true) {
                store.refreshLocal()
                store.ensureProfiles()
                kotlinx.coroutines.delay(30_000)
            }
        }
    }
    fun mutate(action: suspend () -> Unit) {
        scope.launch {
            try { action(); store.refreshLocal(changed = true); store.updateProfiles() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { snackbar.showSnackbar("Cette action n’a pas abouti. Réessaie dans un instant.") }
        }
    }
    RouteScaffold(topBar = {
        TopAppBar(title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Image(painterResource(com.aura.music.R.drawable.aura_logo_trimmed), "AURA", Modifier.height(26.dp))
                Text("AURA", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                    letterSpacing = 2.sp, color = TextPrimary)
            }
        }, colors = TopAppBarDefaults.topAppBarColors(containerColor = DeepBlack, titleContentColor = TextPrimary))
    }) {
        Box(Modifier.fillMaxSize()) {
            AuraLazyColumn(Modifier.fillMaxSize().background(DeepBlack),
                verticalArrangement = Arrangement.spacedBy(28.dp), contentPadding = PaddingValues(vertical = 16.dp)) {
                if (!hasAudioPermission) item("permission") {
                    Button(onClick = onRequestAudioPermission, modifier = Modifier.padding(horizontal = 20.dp)) {
                        Text("Autoriser l’audio")
                    }
                }
                item("resume") {
                    ResumeRail(home?.resume.orEmpty(), home?.likedCount ?: 0, home?.resume == null && home?.resumeError == null,
                        onOpenPlaylist, onOpenAlbum, onOpenArtist, onOpenFavorites)
                    home?.resumeError?.let { TextButton(onClick = { store.refreshLocal(changed = true) }, modifier = Modifier.padding(horizontal = 20.dp)) {
                        Text("Réessayer la bibliothèque")
                    } }
                }
                item("weekly-discovery") {
                    WeeklyMixSection(repository, onPlayTrackInList, onPlayDiscovery, onOpenMix = onOpenMix)
                }
                item("artist-exploration") {
                    WeeklyMixSection(repository, onPlayTrackInList, onPlayDiscovery,
                        onOpenMix = onOpenExploration, exploration = true)
                }
                item("recent") {
                    RecentTracksSection(if (owner == null) emptyList() else home?.recent, onPlayTrackInList,
                        onToggleLike = { track -> mutate {
                            repository.toggleLike(track.id, track.isLiked, "recent_downloads", isrc = track.isrc,
                                title = track.title, artistName = track.artistName, albumTitle = track.albumTitle,
                                durationMs = track.durationMs, coverUri = track.coverUri)
                        } }, onAddToQueue = onAddToQueue, onAddToPlaylist = { playlistTrack = it },
                        onOpenArtist = onOpenArtist, onOpenAlbum = onOpenAlbum,
                        error = home?.recentError, onRetry = { store.refreshLocal(changed = true) })
                }
                item("bottom-space") { Spacer(Modifier.height(24.dp)) }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
    }
    playlistTrack?.let { track ->
        val playlists by produceState<List<PlaylistListRow>>(emptyList(), repository, owner) {
            value = repository.getPlaylists()
        }
        SelectPlaylistDialog(playlists, { playlistTrack = null }, { playlist ->
            playlistTrack = null
            mutate {
                val result = repository.addTrackToPlaylist(playlist.id, track.id, contextType = "recent_downloads",
                    title = track.title, artistName = track.artistName, albumTitle = track.albumTitle,
                    durationMs = track.durationMs, coverUri = track.coverUri, isrc = track.isrc)
                duplicate = result as? AddToPlaylistResult.AlreadyExists
            }
        })
    }
    duplicate?.let { prompt ->
        DuplicateTrackInPlaylistDialog(prompt.playlistName, onConfirm = {
            duplicate = null
            mutate { repository.addTrackToPlaylist(prompt.playlistId, prompt.trackId,
                contextType = "recent_downloads", allowDuplicate = true) }
        }, onDismiss = { duplicate = null })
    }
}

@Composable
internal fun ResumeRail(
    items: List<ResumeItem>, likedCount: Int, isLoading: Boolean,
    onOpenPlaylist: (String) -> Unit, onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit, onOpenFavorites: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Reprendre", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
            color = TextPrimary, modifier = Modifier.padding(horizontal = 20.dp))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val cardWidth = ((maxWidth - 56.dp) / 2).coerceIn(120.dp, 200.dp)
            val shimmer = rememberShimmerBrush()
            LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(horizontal = 20.dp)) {
                if (isLoading) {
                    items(4, key = { "loading-$it" }) { ShimmerCard(brush = shimmer, width = cardWidth, height = cardWidth + 52.dp) }
                } else items(items, key = { item -> when (item) {
                    ResumeItem.Favorites -> "favorites"
                    is ResumeItem.Playlist -> "playlist_${item.playlist.id}"
                    is ResumeItem.Album -> "album_${item.album.id}"
                    is ResumeItem.Artist -> "artist_${item.artist.id}"
                } }) { item ->
                    val title: String
                    val subtitle: String
                    val open: () -> Unit
                    when (item) {
                        ResumeItem.Favorites -> { title = "Coups de cœur"; subtitle = "Favoris · $likedCount titres"; open = onOpenFavorites }
                        is ResumeItem.Playlist -> { title = item.playlist.name; subtitle = "Playlist · ${item.playlist.itemCount} titres"; open = { onOpenPlaylist(item.playlist.id) } }
                        is ResumeItem.Album -> { title = item.album.title; subtitle = item.album.artistName ?: "Album"; open = { onOpenAlbum(item.album.id) } }
                        is ResumeItem.Artist -> { title = item.artist.name; subtitle = "Artiste"; open = { onOpenArtist(item.artist.id) } }
                    }
                    Column(Modifier.width(cardWidth).clickable(onClick = open),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (item == ResumeItem.Favorites) Box(Modifier.fillMaxWidth().aspectRatio(1f)
                            .clip(RoundedCornerShape(12.dp)).background(DarkGraphite), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Favorite, null, tint = BlazeOrange, modifier = Modifier.size(48.dp))
                        } else PlaylistMosaicCover(Modifier.fillMaxWidth(),
                            coverUri = when (item) {
                                is ResumeItem.Album -> item.album.coverUri
                                is ResumeItem.Artist -> item.artist.pictureUri
                                else -> null
                            }, previewCovers = (item as? ResumeItem.Playlist)?.covers.orEmpty())
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(title, style = MaterialTheme.typography.titleMedium, color = TextPrimary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun RecentTracksSection(
    tracks: List<TrackListRow>?, onPlayTrackInList: (TrackListRow, List<TrackListRow>, String) -> Unit,
    onToggleLike: (TrackListRow) -> Unit, onAddToQueue: ((TrackListRow) -> Unit)?,
    onAddToPlaylist: (TrackListRow) -> Unit, onOpenArtist: (String) -> Unit, onOpenAlbum: (String) -> Unit,
    error: String? = null, onRetry: () -> Unit = {},
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Téléchargés récemment", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
            color = TextPrimary, modifier = Modifier.padding(horizontal = 20.dp))
        if (error != null) Column(Modifier.padding(horizontal = 20.dp)) {
            Text(error, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            TextButton(onClick = onRetry) { Text("Réessayer") }
        }
        if (tracks == null && error == null) ShimmerTrackList(count = 3, modifier = Modifier.padding(horizontal = 20.dp))
        else if (tracks == null) Unit
        else if (tracks.isEmpty()) Text("Vos téléchargements récents apparaîtront ici.",
            style = MaterialTheme.typography.bodyMedium, color = TextSecondary, modifier = Modifier.padding(horizontal = 20.dp))
        else {
            val recent = remember(tracks) { tracks.take(4) }
            Column {
                recent.forEach { track -> key(track.id) {
                    SharedTrackRowItem(title = track.title, subtitle = track.artistName ?: "Artiste inconnu",
                        coverUri = track.coverUri, isLiked = track.isLiked,
                        onClick = { onPlayTrackInList(track, recent, "recent_downloads") },
                        onLike = { onToggleLike(track) }, onUnlike = { onToggleLike(track) },
                        onAddToQueue = onAddToQueue?.let { add -> { add(track) } },
                        onAddToPlaylist = { onAddToPlaylist(track) },
                        onViewArtist = track.artistId?.let { id -> { onOpenArtist(id) } },
                        onViewAlbum = track.albumId?.let { id -> { onOpenAlbum(id) } })
                } }
            }
        }
    }
}
