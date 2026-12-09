package com.aura.music.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aura.music.core.AuthSessionManager
import com.aura.music.data.network.SyncedFileResponseData
import com.aura.music.data.repository.*
import com.aura.music.domain.player.PlayerEvent
import com.aura.music.domain.player.QueuedTrack
import com.aura.music.domain.player.TrackSource
import com.aura.music.ui.RouteScaffold
import com.aura.music.ui.components.*
import com.aura.music.ui.player.PlayerViewModel
import com.aura.music.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

internal enum class StorageLocation { Cloud, Phone }
internal enum class StorageFilter { All, Local, Pending, Size }
internal enum class StorageAction { Play, Download, Upload, Version, DeleteCloud, DeleteLocal }
internal data class StorageRow(
    val id: String, val title: String, val artist: String, val bytes: Long,
    val local: Boolean, val cloud: Boolean, val isProtected: Boolean = false,
    val album: String? = null, val cover: String? = null, val duration: Long? = null,
    val artistId: String? = null, val albumId: String? = null, val isrc: String? = null,
)
internal data class StorageUiState(
    val loading: Boolean = true, val cloudKnown: Boolean = false, val rows: List<StorageRow> = emptyList(),
    val pendingCount: Int? = null, val error: Boolean = false,
)

@Composable
fun CloudSyncScreen(cloudFileRepository: CloudFileRepository, onNavigateBack: () -> Unit,
                    playerViewModel: PlayerViewModel? = null, onChangeAudioVersion: ((ReassignAudioTarget) -> Unit)? = null) {
    StorageScreen(StorageLocation.Cloud, cloudFileRepository, onNavigateBack, playerViewModel, onChangeAudioVersion)
}

@Composable
fun PhoneStorageScreen(cloudFileRepository: CloudFileRepository, onNavigateBack: () -> Unit) {
    StorageScreen(StorageLocation.Phone, cloudFileRepository, onNavigateBack, null, null)
}

@Composable
private fun StorageScreen(location: StorageLocation, repository: CloudFileRepository, onBack: () -> Unit,
                          player: PlayerViewModel?, onVersion: ((ReassignAudioTarget) -> Unit)?) {
    val context = LocalContext.current
    val auth = remember(context) { AuthSessionManager.getInstance(context) }
    val owner by auth.sessionScope.collectAsState()
    key(owner, location) {
        val scope = rememberCoroutineScope()
        val snackbar = remember { SnackbarHostState() }
        var refresh by remember { mutableIntStateOf(0) }
        var busy by remember { mutableStateOf(false) }
        var plan by remember { mutableStateOf<PhoneCleanupPlan?>(null) }
        var cloudDeletion by remember { mutableStateOf<StorageRow?>(null) }
        var backupConfirmation by remember { mutableStateOf(false) }
        val version = onVersion ?: LocalReassignAudio.current
        val state by produceState(StorageUiState(), owner, refresh, repository) {
            value = StorageUiState()
            val loaded = withContext(Dispatchers.IO) {
                try {
                    val files = repository.getPhoneStorageFiles()
                    val cloudResult = repository.getOrFetchCloudFiles(forceRefresh = true)
                    val cloud = cloudResult.getOrNull().orEmpty().filter { it.synced }.distinctBy { it.trackId }
                    val byId = cloud.associateBy { it.trackId }
                    // This is display evidence only. Destructive decisions always use PhoneStorageCleaner.
                    val localIds = files.map { it.track.id }.toSet()
                    val protectedTracks = repository.getAutomaticPhoneTrackIds()
                    val rows = if (location == StorageLocation.Cloud) cloud.map { file ->
                        StorageRow(file.trackId, file.title ?: "Titre inconnu", file.artistName ?: "Artiste inconnu",
                            file.sizeBytes, file.trackId in localIds, true, album = file.albumTitle, cover = file.coverUri,
                            duration = file.durationMs, artistId = file.artistId, albumId = file.albumId, isrc = file.isrc)
                    } else files.map { file ->
                        val t = file.track
                        StorageRow(t.id, t.title, t.artistName, file.link.fileSizeBytes ?: 0L, true,
                            byId[t.id]?.let { PhoneStorageCleaner.validBackup(t.isrc, it) } == true,
                            isProtected = t.id in protectedTracks,
                            album = t.albumTitle, cover = t.coverUri, duration = t.durationMs, isrc = t.isrc)
                    }
                    StorageUiState(false, owner != null && cloudResult.isSuccess, rows,
                        if (owner != null && cloudResult.isSuccess) files.count { byId[it.track.id]?.let { c -> PhoneStorageCleaner.validBackup(it.track.isrc, c) } != true } else null,
                        cloudResult.isFailure || owner == null)
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { StorageUiState(loading = false, error = true) }
            }
            if (auth.sessionScope.value == owner) value = loaded
        }
        fun run(refreshAfter: Boolean = true, action: suspend () -> String) {
            if (busy) return
            busy = true
            scope.launch {
                val message = try { action() }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { "Opération impossible. Vérifie la connexion et les autorisations." }
                finally { busy = false }
                if (auth.sessionScope.value == owner) {
                    if (refreshAfter) refresh++
                    if (message.isNotBlank()) snackbar.showSnackbar(message)
                }
            }
        }
        fun prepare(id: String? = null) = run(refreshAfter = false) {
            val prepared = repository.preparePhoneCleanup(id, requireCloud = id == null)
            if (auth.sessionScope.value == owner && prepared.copies.isNotEmpty()) plan = prepared
            if (prepared.copies.isEmpty()) "Aucun fichier éligible. Les copies protégées sont conservées." else ""
        }
        RouteScaffold(title = if (location == StorageLocation.Cloud) "Cloud AURA" else "Sur ce téléphone",
            onNavigateBack = onBack, snackbarHostState = snackbar, actions = {
                IconButton(onClick = { refresh++ }, enabled = !busy) { Icon(Icons.Rounded.Refresh, "Actualiser", tint = BlazeOrange) }
            }) {
            StorageContent(location, state, busy,
                onRetry = { refresh++ }, onCleanup = { prepare() }, onBackup = { backupConfirmation = true },
                onAction = { row, action -> when (action) {
                    StorageAction.Play -> player?.onEvent(PlayerEvent.PlayTrack(row.id, "cloud_explorer", "cloud",
                        listOf(QueuedTrack(trackId = row.id, isrc = row.isrc, title = row.title, artistName = row.artist,
                            albumTitle = row.album, contentUri = null, durationMs = row.duration ?: 0L,
                            coverUri = row.cover, source = TrackSource.CONTEXT)), 0))
                    StorageAction.Version -> version?.invoke(ReassignAudioTarget(row.id, row.title, row.artist, row.album, row.cover))
                    StorageAction.Download -> run {
                        repository.downloadTrack(row.id, row.title, row.artist, row.album, row.duration, row.artistId, row.albumId, row.cover)
                            .collect { it.getOrThrow() }; "Copie disponible sur ce téléphone"
                    }
                    StorageAction.Upload -> run { repository.uploadTrack(row.id).collect { it.getOrThrow() }; "Titre sauvegardé dans le cloud" }
                    StorageAction.DeleteCloud -> cloudDeletion = row
                    StorageAction.DeleteLocal -> prepare(row.id)
                } })
        }
        plan?.let { prepared -> PhoneCleanupDialog(prepared, onDismiss = { plan = null }, onConfirm = {
            plan = null
            run {
                val result = repository.executePhoneCleanup(prepared)
                "${result.removed} fichier(s) retiré(s) · ${result.skipped} conservé(s) · ${result.failed} échec(s)"
            }
        }) }
        cloudDeletion?.let { row -> AlertDialog(onDismissRequest = { cloudDeletion = null }, title = { Text("Retirer du cloud ?") },
            text = { Text("La copie de « ${row.title} » ne sera plus accessible depuis ton VPS.") },
            confirmButton = { TextButton(onClick = { cloudDeletion = null; run { repository.deleteSyncFile(row.id).collect { it.getOrThrow() }; "Copie cloud retirée" } }) { Text("Retirer", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { cloudDeletion = null }) { Text("Annuler") } }) }
        if (backupConfirmation) AlertDialog(onDismissRequest = { backupConfirmation = false }, title = { Text("Sauvegarder dans le cloud ?") },
            text = { Text("Envoyer les ${state.pendingCount ?: 0} fichiers sans copie cloud détectée vers ton VPS.") },
            confirmButton = { TextButton(onClick = { backupConfirmation = false; run {
                var sent = 0; var failed = 0
                for (row in state.rows.filter { !it.cloud }) {
                    if (auth.sessionScope.value != owner) break
                    try { repository.uploadTrack(row.id).collect { it.getOrThrow() }; sent++ }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { failed++ }
                }
                "$sent fichier(s) envoyé(s) · $failed échec(s)"
            } }) { Text("Envoyer") } }, dismissButton = { TextButton(onClick = { backupConfirmation = false }) { Text("Annuler") } })
    }
}

internal fun storageSize(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> String.format(Locale.FRANCE, "%.1f Go", bytes / (1024.0 * 1024 * 1024))
    bytes > 0 -> String.format(Locale.FRANCE, "%.1f Mo", bytes / (1024.0 * 1024))
    else -> "—"
}

@Composable
internal fun PhoneCleanupDialog(plan: PhoneCleanupPlan, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Libérer de l’espace") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (plan.requireCloud) "Retirer de ce téléphone les copies déjà vérifiées dans le cloud. Les fichiers restent disponibles sur ton VPS."
                else "Retirer la copie de ce téléphone.")
            Text("${plan.copies.size} fichier(s) · environ ${storageSize(plan.bytes)}")
            Text("Les favoris et playlists en téléchargement automatique restent sur ce téléphone. Ta bibliothèque et tes playlists sont conservées.")
            if (plan.copies.any { it.cloud == null }) Text("Attention : certains fichiers n’ont pas de copie cloud vérifiée. Leur suppression sera définitive.", color = MaterialTheme.colorScheme.error)
        }
    }, confirmButton = { TextButton(enabled = plan.copies.isNotEmpty(), onClick = onConfirm) { Text("Libérer l’espace") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } })
}

@Composable
internal fun StorageContent(location: StorageLocation, state: StorageUiState, busy: Boolean,
                            onRetry: () -> Unit, onCleanup: () -> Unit, onBackup: () -> Unit,
                            onAction: (StorageRow, StorageAction) -> Unit) {
    var query by remember(location) { mutableStateOf("") }
    var filter by remember(location) { mutableStateOf(StorageFilter.All) }
    var showFilters by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf<String?>(null) }
    val rows by produceState(state.rows, state.rows, query, filter) {
        value = withContext(Dispatchers.Default) {
            state.rows.filter { (it.title + " " + it.artist).contains(query.trim(), ignoreCase = true) }
                .filter { when (filter) { StorageFilter.Local -> it.local; StorageFilter.Pending -> !it.cloud; else -> true } }
                .let { if (filter == StorageFilter.Size) it.sortedByDescending { row -> row.bytes } else it }
        }
    }
    if (state.loading) { ShimmerTrackList(6); return }
    Column(Modifier.fillMaxSize().background(DeepBlack)) {
        if (state.error) Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Copies cloud non vérifiées", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            TextButton(onClick = onRetry, enabled = !busy) { Text("Réessayer") }
        }
        if (location == StorageLocation.Phone || state.cloudKnown) Text(if (location == StorageLocation.Cloud) "${state.rows.size} titres · ${storageSize(state.rows.sumOf { it.bytes })} sur ton VPS"
             else "${state.rows.size} titres disponibles hors ligne", Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        if (location == StorageLocation.Phone) Column(Modifier.padding(horizontal = 20.dp)) {
            TextButton(onClick = { filter = StorageFilter.Pending; onBackup() }, enabled = !busy && (state.pendingCount ?: 0) > 0,
                contentPadding = PaddingValues(0.dp), modifier = Modifier.fillMaxWidth()) {
                Icon(AuraCloudIcons.CloudUpload, null); Spacer(Modifier.width(12.dp))
                Text("${state.pendingCount?.toString() ?: "—"} titres à sauvegarder", Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Start)
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null)
            }
            TextButton(onClick = onCleanup, enabled = !busy && state.cloudKnown, contentPadding = PaddingValues(0.dp), modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.Storage, null, tint = TextSecondary); Spacer(Modifier.width(12.dp))
                Text("Libérer de l’espace", Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Start, color = TextSecondary)
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = TextSecondary)
            }
        }
        Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(query, { query = it }, Modifier.weight(1f), singleLine = true,
                placeholder = { Text("Rechercher un titre", style = MaterialTheme.typography.bodyMedium) },
                leadingIcon = { Icon(Icons.Rounded.Search, null) }, shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = Color.Transparent, unfocusedContainerColor = DarkGraphite))
            Box {
                IconButton(onClick = { showFilters = true }) { Icon(Icons.Rounded.Tune, "Filtrer et trier") }
                DropdownMenu(showFilters, { showFilters = false }) {
                    val options = buildList {
                        add(StorageFilter.All to "Tous les fichiers")
                        if (location == StorageLocation.Cloud) add(StorageFilter.Local to "Sur le téléphone")
                        else if (state.cloudKnown) add(StorageFilter.Pending to "À sauvegarder")
                        add(StorageFilter.Size to "Plus volumineux")
                    }
                    options.forEach { (value, label) -> DropdownMenuItem(text = { Text(label) }, onClick = { filter = value; showFilters = false }) }
                }
            }
        }
        if (filter != StorageFilter.All) TextButton(onClick = { filter = StorageFilter.All }, modifier = Modifier.padding(horizontal = 12.dp)) { Text("Tout afficher") }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = BlazeOrange)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
            if (rows.isEmpty()) item("empty") { Text(if (state.error && location == StorageLocation.Cloud) "Inventaire indisponible" else "Aucun fichier à afficher",
                Modifier.padding(20.dp), color = TextSecondary) }
            items(rows, key = { it.id }) { row ->
                Row(Modifier.fillMaxWidth().heightIn(min = 76.dp).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Rounded.GraphicEq, null, tint = TextSecondary, modifier = Modifier.size(24.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(row.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(row.artist, Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                            if (location == StorageLocation.Cloud && row.local) Icon(Icons.Rounded.Smartphone, "Disponible hors ligne", Modifier.size(12.dp), tint = TextSecondary)
                        }
                    }
                    Text(storageSize(row.bytes), style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    Box {
                        IconButton(onClick = { menu = row.id }, enabled = !busy) { Icon(Icons.Rounded.MoreVert, "Options pour ${row.title}") }
                        DropdownMenu(menu == row.id, { menu = null }) {
                            val actions = if (location == StorageLocation.Cloud) buildList {
                                add(StorageAction.Play to "Écouter")
                                if (!row.local) add(StorageAction.Download to "Conserver hors ligne")
                                add(StorageAction.Version to "Changer de version audio")
                                add(StorageAction.DeleteCloud to "Retirer du cloud")
                            } else buildList {
                                if (!row.cloud && state.cloudKnown) add(StorageAction.Upload to "Envoyer vers le cloud")
                                add(StorageAction.DeleteLocal to if (row.isProtected) "Conservé automatiquement" else "Retirer du téléphone")
                            }
                            actions.forEach { (action, label) -> DropdownMenuItem(text = { Text(label) }, enabled = !(action == StorageAction.DeleteLocal && row.isProtected),
                                onClick = { menu = null; onAction(row, action) }) }
                        }
                    }
                }
            }
        }
    }
}
