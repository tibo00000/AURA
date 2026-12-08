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
    onPlayDiscovery: ((TrackListRow, List<TrackListRow>, String, Set<String>) -> Unit)? = null) {
    val owner by repository.weeklyMixSession.sessionScope.collectAsState()
    var data by remember(owner) { mutableStateOf<WeeklyMixData?>(null) }
    var error by remember(owner) { mutableStateOf<String?>(null) }
    var opened by remember(owner) { mutableStateOf(false) }
    var busy by remember(owner) { mutableStateOf(false) }
    var refreshTick by remember(owner) { mutableIntStateOf(0) }
    var procedureOpened by remember(owner) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(owner, refreshTick) {
        if (owner == null) return@LaunchedEffect
        var first = true
        while (true) {
            try {
                data = repository.loadWeeklyMix(register = first)
                first = false
                error = null
                if (!mixReady(data)) opened = false
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = "Connexion au mix indisponible. Réessaie dans un instant." }
            delay(20_000)
        }
    }
    fun renew() {
        if (busy) return
        busy = true
        scope.launch {
            try { data = repository.loadWeeklyMix(register = true, refresh = true); opened = false; error = null }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = "Renouvellement indisponible. Une demande récente peut encore être en cours." }
            finally { busy = false }
        }
    }
    fun play(withFavorites: Boolean) {
        val selected = data ?: return
        if (busy || !mixReady(selected)) return
        busy = true
        scope.launch {
            try {
                val queue = repository.weeklyMixQueue(selected, withFavorites)
                opened = false
                val context = if (withFavorites) "weekly_mix_favorites" else "weekly_mix"
                val discoveries = selected.tracks.filter { it.feedback != -1 }.mapTo(hashSetOf()) { it.id }
                // Favorites retain their own origin even if they once appeared in a mix.
                val favoriteIds = if (withFavorites) repository.getLikedTracks().mapTo(hashSetOf()) { it.id } else emptySet()
                if (onPlayDiscovery != null) onPlayDiscovery(queue.first(), queue, context, discoveries - favoriteIds)
                else onPlay(queue.first(), queue, context)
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
                repository.addWeeklyTrackToLibrary(trackId)
                data = repository.loadWeeklyMix()
                error = null
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = "L’ajout n’a pas pu être confirmé. Réessaie dans un instant." }
            finally { busy = false }
        }
    }
    WeeklyMixContent(data, owner != null, error, busy, opened,
        onOpen = { opened = true }, onDismiss = { opened = false }, onRenew = ::renew,
        onRetry = { refreshTick++ }, onPlay = ::play, onAddToLibrary = ::addToLibrary,
        onProcedure = { procedureOpened = true })
    if (procedureOpened) WeeklyProcedureScreen(repository, onDismiss = { procedureOpened = false })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WeeklyMixContent(
    data: WeeklyMixData?, connected: Boolean, error: String?, busy: Boolean, opened: Boolean,
    onOpen: () -> Unit, onDismiss: () -> Unit, onRenew: () -> Unit, onRetry: () -> Unit,
    onPlay: (Boolean) -> Unit,
    onAddToLibrary: (String) -> Unit = {},
    onProcedure: () -> Unit = {},
) {
    WeeklyMixHero(data, connected, error, busy, onOpen, onRenew, onRetry, onPlay, onProcedure)
    if (opened && mixReady(data)) {
        ModalBottomSheet(onDismissRequest = onDismiss) {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 650.dp), contentPadding = PaddingValues(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Text("Découverte de la semaine", style = MaterialTheme.typography.headlineSmall)
                    Button(onClick = { onPlay(false) }, enabled = !busy) { Text("Écouter le mix") }
                    OutlinedButton(onClick = { onPlay(true) }, enabled = !busy) { Text("Mélanger avec mes favoris") }
                    Text("Deux favoris, puis une découverte", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    TextButton(onClick = onProcedure) { Text("Voir la préparation du mix") }
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
                items(data!!.tracks, key = { it.id }) { track ->
                    Column(Modifier.fillMaxWidth()) {
                        Text(track.title ?: "Titre inconnu", style = MaterialTheme.typography.bodyLarge)
                        Text(track.artistName ?: "Artiste inconnu", style = MaterialTheme.typography.bodySmall)
                        if (track.feedback == -1) Text("Écarté des recommandations", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        if (track.libraryVisible == true) {
                            Text("Dans ta bibliothèque", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        } else {
                            TextButton(onClick = { onAddToLibrary(track.id) }, enabled = !busy) { Text("Ajouter à la bibliothèque") }
                        }
                    }
                }
            }
        }
    }
}
