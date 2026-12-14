package com.aura.music.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ListAlt
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.ThumbsUpDown
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.aura.music.data.network.WeeklyMixData
import com.aura.music.ui.components.ShimmerTrackList
import com.aura.music.ui.theme.*

internal enum class MixPageStatus { Loading, Preparing, Ready, Unavailable }

@Immutable internal data class MixPageTrack(
    val id: String, val title: String, val artist: String, val cover: String?,
    val durationMs: Long?, val libraryVisible: Boolean, val feedback: Int,
    val reason: String? = null,
)

/** Presentation contract shared by future mix methods; no resource or acquisition ownership. */
@Immutable internal data class MixPageModel(
    val title: String, val description: String?, val information: String,
    val status: MixPageStatus, val tracks: List<MixPageTrack>,
    val readyCount: Int = 0, val targetCount: Int = 30, val message: String? = null,
    val canRenew: Boolean = true,
    val playEnabled: Boolean = true, val availability: String? = null,
    val details: List<String> = emptyList(), val reversibleFeedback: Boolean = false,
)

internal fun weeklyMixPage(data: WeeklyMixData?, connected: Boolean, error: String?, exploration: Boolean = false): MixPageModel {
    val status = when {
        !connected -> MixPageStatus.Unavailable
        data == null && error == null -> MixPageStatus.Loading
        mixReady(data) -> MixPageStatus.Ready
        data?.status in setOf("pending", "preparing") -> MixPageStatus.Preparing
        else -> MixPageStatus.Unavailable
    }
    return MixPageModel(
        if (exploration) "Exploration artistes" else "Découverte de la semaine",
        if (exploration) null else "À partir de tes écoutes", "30 titres · Chaque lundi",
        status, if (status == MixPageStatus.Ready) data!!.tracks.map {
            MixPageTrack(it.id, it.title ?: "Titre inconnu", it.artistName ?: "Artiste inconnu",
                it.coverUri, it.durationMs, it.libraryVisible == true, it.feedback)
        } else emptyList(), (data?.readyCount ?: 0).coerceIn(0, 30),
        message = when {
            !connected -> "Connecte-toi pour retrouver ton mix."
            status == MixPageStatus.Unavailable -> error ?: data?.message ?: "Ce mix n’est pas encore disponible."
            else -> error
        },
        canRenew = connected && data != null && status !in setOf(MixPageStatus.Loading, MixPageStatus.Preparing),
        reversibleFeedback = exploration,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun MixDetailContent(
    model: MixPageModel, busy: Boolean, onBack: () -> Unit, onPlay: (Boolean) -> Unit,
    onRenew: () -> Unit, onRetry: () -> Unit, onProcedure: () -> Unit,
    onAddToLibrary: (String) -> Unit, onPlayTrack: (String) -> Unit,
    onFeedback: (String, Int) -> Unit,
    onViewArtist: (String) -> Unit = {}, onViewAlbum: (String) -> Unit = {},
) {
    var menu by remember { mutableStateOf(false) }
    val ready = model.status == MixPageStatus.Ready
    val preparing = model.status == MixPageStatus.Preparing
    val covers = remember(model.tracks) { model.tracks.mapNotNull { it.cover?.takeIf(String::isNotBlank) }.distinct().take(4) }
    Scaffold(containerColor = DeepBlack, topBar = {
        TopAppBar(title = { Text("Mix AURA", style = MaterialTheme.typography.titleMedium) }, navigationIcon = {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Retour à l’accueil") }
        }, actions = {
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreHoriz, "Options du mix") }
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Voir la préparation") }, onClick = { menu = false; onProcedure() },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.ListAlt, null) })
                    DropdownMenuItem(text = { Text("Renouveler le mix") }, enabled = !busy && model.canRenew,
                        onClick = { menu = false; onRenew() }, leadingIcon = { Icon(Icons.Rounded.Refresh, null) })
                }
            }
        }, colors = TopAppBarDefaults.topAppBarColors(containerColor = DeepBlack, titleContentColor = TextPrimary))
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item("mix:header") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(176.dp)) {
                            PlaylistMosaicCover(Modifier.fillMaxSize(), previewCovers = covers)
                            Surface(Modifier.align(Alignment.BottomEnd).padding(8.dp), color = DarkGraphite,
                                shape = RoundedCornerShape(8.dp)) { Box(Modifier.padding(6.dp)) { DiscoveryIndicator() } }
                        }
                    }
                    Text(model.title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    model.description?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = TextSecondary) }
                    model.details.forEach { detail ->
                        Text(detail, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                    if (ready) Text(model.information, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    if (preparing) {
                        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("En préparation", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                            Text("${model.readyCount} / ${model.targetCount}", style = MaterialTheme.typography.labelLarge)
                        }
                        LinearProgressIndicator(progress = { model.readyCount / model.targetCount.coerceAtLeast(1).toFloat() },
                            modifier = Modifier.fillMaxWidth(), color = BlazeOrange, trackColor = ElevatedGraphite)
                        Text("Tu peux quitter l’app. Le mix sera disponible dès qu’il sera prêt.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    }
                    if (ready || preparing) {
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledIconButton(onClick = { onPlay(false) }, enabled = ready && model.playEnabled && !busy, modifier = Modifier.size(54.dp), shape = CircleShape,
                                colors = IconButtonDefaults.filledIconButtonColors(containerColor = BlazeOrange, contentColor = TextOnAccent)) {
                                Icon(Icons.Rounded.PlayArrow, "Écouter le mix", Modifier.size(28.dp))
                            }
                            FilledTonalButton(onClick = { onPlay(true) }, enabled = ready && model.playEnabled && !busy,
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp), shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(containerColor = ElevatedGraphite, contentColor = TextPrimary)) {
                                Icon(Icons.Rounded.Shuffle, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                                Text("Avec mes favoris", style = MaterialTheme.typography.labelLarge)
                            }
                            if (ready) IconButton(onClick = onRenew, enabled = !busy) { Icon(Icons.Rounded.Refresh, "Renouveler le mix") }
                        }
                    }
                    TextButton(onClick = onProcedure, contentPadding = PaddingValues(horizontal = 0.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.ListAlt, null, Modifier.size(18.dp), tint = TextSecondary)
                        Spacer(Modifier.width(8.dp)); Text("Voir la préparation", color = TextSecondary)
                        Icon(Icons.Rounded.ChevronRight, null, tint = TextSecondary)
                    }
                    model.availability?.let { Text(it, color = TextSecondary, style = MaterialTheme.typography.bodySmall) }
                    model.message?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                    if (model.status == MixPageStatus.Unavailable || model.message != null) {
                        TextButton(onClick = onRetry, enabled = !busy) { Text("Réessayer") }
                    }
                }
            }
            if (ready) items(model.tracks, key = { "mix:track:${it.id}" }) { track ->
                MixPageTrackRow(track, busy || !model.playEnabled, onAddToLibrary, onPlayTrack, onFeedback, onViewArtist, onViewAlbum, model.reversibleFeedback)
            }
            if (model.status == MixPageStatus.Loading || preparing) item("mix:skeleton") { ShimmerTrackList(count = 3) }
        }
    }
}

@Composable private fun MixPageTrackRow(track: MixPageTrack, busy: Boolean, onAdd: (String) -> Unit,
    onPlay: (String) -> Unit, onFeedback: (String, Int) -> Unit,
    onViewArtist: (String) -> Unit, onViewAlbum: (String) -> Unit, reversibleFeedback: Boolean) {
    var voting by remember(track.id) { mutableStateOf(false) }
    var menu by remember(track.id) { mutableStateOf(false) }
    val selected = when {
        track.feedback == -1 -> -1
        track.libraryVisible || track.feedback == 1 -> 1
        else -> 0
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable(enabled = !busy && track.feedback != -1) { onPlay(track.id) }.padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(46.dp).clip(RoundedCornerShape(6.dp)).background(DarkGraphite), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.MusicNote, null, tint = TextSecondary)
                AsyncImage(track.cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(track.title, style = MaterialTheme.typography.bodyLarge, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (track.feedback == -1) "Écarté · ${track.artist}" else track.artist,
                    style = MaterialTheme.typography.bodySmall, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                track.reason?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            }
        }
        Box {
            IconButton(onClick = { voting = true }, enabled = !busy) {
                Icon(when(selected) { 1 -> Icons.Outlined.ThumbUp; -1 -> Icons.Outlined.ThumbDown; else -> Icons.Outlined.ThumbsUpDown },
                    when(selected) {
                        1 -> "Modifier l’avis sur ${track.title} : ajouté à la bibliothèque"
                        -1 -> "Modifier l’avis sur ${track.title} : écarté des recommandations"
                        else -> "Donner un avis sur ${track.title}"
                    }, modifier = Modifier.size(20.dp), tint = if (selected == 0) TextSecondary else BlazeOrange)
            }
            DropdownMenu(expanded = voting, onDismissRequest = { voting = false },
                containerColor = ElevatedGraphite, shape = RoundedCornerShape(16.dp)) {
                Row(Modifier.padding(horizontal = 8.dp)) {
                    DiscoveryThumb(true, if (reversibleFeedback) track.feedback else selected, busy, track.title,
                        allowUndoPositive = reversibleFeedback) { value ->
                        voting = false
                        if (value == 1) onAdd(track.id) else onFeedback(track.id, value)
                    }
                    DiscoveryThumb(false, track.feedback, busy, track.title) { value -> voting = false; onFeedback(track.id, value) }
                }
            }
        }
        Box {
            IconButton(onClick = { menu = true }, enabled = !busy) { Icon(Icons.Rounded.MoreVert, "Options pour ${track.title}", tint = TextSecondary) }
            DropdownMenu(menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Voir l’artiste") }, onClick = { menu = false; onViewArtist(track.id) },
                    leadingIcon = { Icon(Icons.Rounded.Person, contentDescription = null) })
                DropdownMenuItem(text = { Text("Voir l’album") }, onClick = { menu = false; onViewAlbum(track.id) },
                    leadingIcon = { Icon(Icons.Rounded.Album, contentDescription = null) })
            }
        }
    }
}
