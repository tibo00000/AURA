package com.aura.music.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aura.music.data.local.TrackListRow
import com.aura.music.data.network.WeeklyMixData
import com.aura.music.data.repository.LocalLibraryRepository
import com.aura.music.ui.theme.ElevatedGraphite
import com.aura.music.ui.theme.TextPrimary
import com.aura.music.ui.theme.TextSecondary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal fun mixReady(data: WeeklyMixData?) = data?.status == "ready" && data.tracks.size == 30 && data.tracks.map { it.id }.distinct().size == 30

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeeklyMixSection(repository: LocalLibraryRepository, onPlay: (TrackListRow, List<TrackListRow>, String) -> Unit,
    onPlayDiscovery: ((TrackListRow, List<TrackListRow>, String, Set<String>) -> Unit)? = null,
    detailPage: Boolean = false, onOpenMix: () -> Unit = {}, onBack: () -> Unit = {},
    onOpenArtist: (String) -> Unit = {}, onOpenAlbum: (String) -> Unit = {}, exploration: Boolean = false) {
    val owner by repository.weeklyMixSession.sessionScope.collectAsState()
    var data by remember(owner) { mutableStateOf<WeeklyMixData?>(null) }
    var error by remember(owner) { mutableStateOf<String?>(null) }
    var busy by remember(owner) { mutableStateOf(false) }
    var refreshTick by remember(owner) { mutableIntStateOf(0) }
    var procedureOpened by remember(owner) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(owner, refreshTick) {
        if (owner == null) return@LaunchedEffect
        var first = true
        while (true) {
            try {
                data = repository.loadWeeklyMix(register = first && !detailPage, exploration = exploration)
                first = false
                error = null
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = "Connexion au mix indisponible. Réessaie dans un instant." }
            delay(20_000)
        }
    }
    fun renew() {
        if (busy) return
        busy = true
        scope.launch {
            try { data = repository.loadWeeklyMix(register = true, refresh = true, exploration = exploration); error = null }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = "Renouvellement indisponible. Une demande récente peut encore être en cours." }
            finally { busy = false }
        }
    }
    fun play(withFavorites: Boolean, startId: String? = null) {
        val selected = data ?: return
        if (busy || !mixReady(selected)) return
        busy = true
        scope.launch {
            try {
                val queue = repository.weeklyMixQueue(selected, withFavorites, exploration)
                val start = if (startId == null) queue.first() else queue.firstOrNull { it.id == startId }
                    ?: error("Le titre n’est pas disponible dans cette file")
                val context = (if (exploration) "artist_exploration" else "weekly_mix") + if (withFavorites) "_favorites" else ""
                val discoveries = selected.tracks.filter { it.feedback != -1 }.mapTo(hashSetOf()) { it.id }
                // Favorites retain their own origin even if they once appeared in a mix.
                val favoriteIds = if (withFavorites) repository.getLikedTracks().mapTo(hashSetOf()) { it.id } else emptySet()
                if (onPlayDiscovery != null) onPlayDiscovery(start, queue, context, discoveries - favoriteIds)
                else onPlay(start, queue, context)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = "La lecture n’est pas encore disponible. Réessaie après la synchronisation." }
            finally { busy = false }
        }
    }
    fun addToLibrary(trackId: String) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                repository.weeklyFeedback(trackId, 1, exploration)
                data = repository.loadWeeklyMix(exploration = exploration)
                error = null
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = "L’ajout n’a pas pu être confirmé. Réessaie dans un instant." }
            finally { busy = false }
        }
    }
    fun feedback(trackId: String, value: Int) {
        if (busy) return
        busy = true
        scope.launch {
            try { repository.weeklyFeedback(trackId, value, exploration); data = repository.loadWeeklyMix(exploration = exploration); error = null }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = "Ton avis n’a pas pu être enregistré. Réessaie dans un instant." }
            finally { busy = false }
        }
    }
    fun openTrackDetail(trackId: String, artist: Boolean) {
        if (busy) return
        val selectedOwner = owner ?: return
        busy = true
        scope.launch {
            try {
                val track = repository.getTrackById(trackId)
                if (!repository.weeklyMixSession.isCurrent(selectedOwner)) return@launch
                val id = (if (artist) track?.artistId else track?.albumId)?.takeIf(String::isNotBlank)
                if (id == null) error = "Ces informations ne sont pas encore disponibles. Réessaie après la synchronisation."
                else { error = null; if (artist) onOpenArtist(id) else onOpenAlbum(id) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = "Ces informations n’ont pas pu être ouvertes. Réessaie dans un instant." }
            finally { busy = false }
        }
    }
    WeeklyMixContent(data, owner != null, error, busy, detailPage,
        onOpen = onOpenMix, onDismiss = onBack, onRenew = ::renew,
        onRetry = { refreshTick++ }, onPlay = { play(it) }, onAddToLibrary = ::addToLibrary,
        onProcedure = { procedureOpened = true }, onPlayTrack = { play(false, it) }, onFeedback = ::feedback,
        onViewArtist = { openTrackDetail(it, true) }, onViewAlbum = { openTrackDetail(it, false) }, exploration = exploration)
    if (procedureOpened) WeeklyProcedureScreen(repository, onDismiss = { procedureOpened = false }, exploration = exploration)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WeeklyMixContent(
    data: WeeklyMixData?, connected: Boolean, error: String?, busy: Boolean, opened: Boolean,
    onOpen: () -> Unit, onDismiss: () -> Unit, onRenew: () -> Unit, onRetry: () -> Unit,
    onPlay: (Boolean) -> Unit,
    onAddToLibrary: (String) -> Unit = {},
    onProcedure: () -> Unit = {},
    onPlayTrack: (String) -> Unit = {},
    onFeedback: (String, Int) -> Unit = { _, _ -> },
    onViewArtist: (String) -> Unit = {}, onViewAlbum: (String) -> Unit = {},
    exploration: Boolean = false,
) {
    if (opened) MixDetailContent(weeklyMixPage(data, connected, error, exploration), busy, onDismiss, onPlay, onRenew,
        onRetry, onProcedure, onAddToLibrary, onPlayTrack, onFeedback, onViewArtist, onViewAlbum)
    else WeeklyMixHero(data, connected, error, busy, onOpen, onRenew, onRetry, onPlay, onProcedure,
        title = if (exploration) "Exploration artistes" else null)
}
