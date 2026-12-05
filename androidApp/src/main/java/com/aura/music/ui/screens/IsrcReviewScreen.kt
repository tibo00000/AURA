package com.aura.music.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.aura.music.core.AuthSessionManager
import com.aura.music.data.local.TrackEntity
import com.aura.music.data.metadata.LocalIsrcReviewCoordinator
import com.aura.music.data.metadata.IsrcReviewEntry
import com.aura.music.data.metadata.IsrcReviewChoice
import com.aura.music.data.metadata.hasDifferentTitle
import com.aura.music.data.network.TrackSummary
import com.aura.music.ui.RouteScaffold
import com.aura.music.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException

@Composable
internal fun IsrcReviewScreen(coordinator: LocalIsrcReviewCoordinator, owner: AuthSessionManager.Scope?, onNavigateBack: () -> Unit) {
    val progress by coordinator.progress.collectAsState()
    var revision by remember(owner) { mutableIntStateOf(0) }
    var tracks by remember(owner) { mutableStateOf<List<TrackEntity>>(emptyList()) }
    var candidates by remember(owner) { mutableStateOf<List<TrackSummary>>(emptyList()) }
    var listLoading by remember(owner) { mutableStateOf(true) }
    var searchLoading by remember(owner) { mutableStateOf(false) }
    var saving by remember(owner) { mutableStateOf(false) }
    var error by remember(owner) { mutableStateOf<String?>(null) }
    var notice by remember(owner) { mutableStateOf<String?>(null) }
    var historyMode by rememberSaveable(owner?.userId, owner?.epoch) { mutableStateOf(false) }
    var historyQuery by rememberSaveable(owner?.userId, owner?.epoch) { mutableStateOf("") }
    var onlyDifferent by rememberSaveable(owner?.userId, owner?.epoch) { mutableStateOf(false) }
    val historyProgress by coordinator.historyProgress.collectAsState()
    var history by remember(owner) { mutableStateOf<List<IsrcReviewEntry>>(emptyList()) }
    var selected by remember(owner) { mutableStateOf<IsrcReviewEntry?>(null) }
    var deferred by remember(owner) { mutableStateOf(emptySet<String>()) }
    var searchJob by remember(owner) { mutableStateOf<Job?>(null) }
    var searchTicket by remember(owner) { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val track = if (historyMode) selected?.track else tracks.firstOrNull { it.id !in deferred }
    LaunchedEffect(owner, revision, progress?.analysed, historyMode, historyQuery, onlyDifferent, historyProgress) {
        if (owner == null) { listLoading = false; return@LaunchedEffect }
        listLoading = true
        try {
            if (historyMode) history = coordinator.processedTracks(owner, historyQuery, onlyDifferent)
            else tracks = coordinator.reviewTracks(owner)
        }
        catch (c: CancellationException) { throw c }
        catch (_: Exception) { error = "Liste indisponible. Réessayez." }
        finally { listLoading = false }
    }
    LaunchedEffect(owner, historyMode) {
        if (owner != null && historyMode) {
            try { coordinator.verifyHistory(owner) }
            catch (c: CancellationException) { throw c }
            catch (_: Exception) { error = "Vérification indisponible. Elle reprendra automatiquement." }
        }
    }
    var query by rememberSaveable(owner?.userId, owner?.epoch, track?.id) {
        mutableStateOf(track?.let { "${it.title} ${it.displayArtistName}" }.orEmpty())
    }
    fun cancelSearch() { searchTicket++; searchJob?.cancel(); searchLoading = false; candidates = emptyList() }
    fun search(value: String) {
        val currentOwner = owner ?: return
        if (track == null) return
        cancelSearch()
        val ticket = searchTicket
        searchLoading = true; error = null
        searchJob = scope.launch {
            try {
                val found = coordinator.search(currentOwner, value)
                if (ticket == searchTicket) candidates = found
            } catch (c: CancellationException) { throw c }
            catch (_: SerializationException) {
                if (ticket == searchTicket) error = "La réponse du catalogue est incomplète. Essayez une autre recherche ou passez ce morceau."
            } catch (e: Exception) { if (ticket == searchTicket) error = e.message ?: "Recherche indisponible. Réessayez." }
            finally { if (ticket == searchTicket) searchLoading = false }
        }
    }
    LaunchedEffect(owner, track?.id) {
        cancelSearch(); error = null
        if (track != null) search(query)
    }
    DisposableEffect(owner) { onDispose { searchJob?.cancel() } }
    fun decide(candidate: TrackSummary?) {
        val expected = track ?: return
        val currentOwner = owner ?: return
        saving = true; error = null; notice = null
        scope.launch {
            try {
                if (candidate == null) coordinator.leaveWithoutIsrc(currentOwner, expected)
                else coordinator.confirm(currentOwner, expected, candidate)
                notice = if (candidate == null) "Choix mémorisé : ce morceau reste sans ISRC."
                    else if (expected.isrc != null) "Identification corrigée. Vos informations et votre audio sont conservés."
                    else "ISRC ajouté. Vos informations et votre audio sont conservés."
                if (historyMode) selected = null
                revision++
            } catch (c: CancellationException) { throw c }
            catch (e: Exception) { error = e.message ?: "Choix non enregistré. Réessayez." }
            finally { saving = false }
        }
    }
    val tabs: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !historyMode, enabled = !saving,
                onClick = { cancelSearch(); selected = null; historyMode = false; error = null }, label = { Text("À identifier") })
            FilterChip(selected = historyMode, enabled = !saving,
                onClick = { cancelSearch(); selected = null; historyMode = true; error = null }, label = { Text("Déjà traités") })
        }
    }
    if (historyMode && selected == null) {
        IsrcHistoryContent(history, historyQuery, listLoading, error, notice, tabs,
            onQuery = { historyQuery = it }, onSelect = { selected = it; error = null; notice = null }, onNavigateBack = onNavigateBack,
            onlyDifferent = onlyDifferent, onDifferent = { onlyDifferent = it },
            verification = historyProgress?.takeIf { it.owner == owner }?.let {
                "Vérification des anciens ISRC : ${it.checked}/${it.total} · ${it.different} ${if (it.different == 1) "titre différent" else "titres différents"}" +
                    if (it.unavailable > 0) " · ${it.unavailable} sans résultat vérifiable" else ""
            })
        return
    }
    IsrcReviewContent(track, candidates, listLoading || searchLoading, saving, query,
        error = if (owner == null) "Connectez-vous pour identifier vos morceaux." else error,
        notice = notice, remaining = progress?.takeIf { it.owner == owner }?.review ?: tracks.size,
        automaticPending = progress?.takeIf { it.owner == owner }?.phase != "completed",
        onQuery = { query = it }, onSearch = { search(query) },
        onConfirm = { decide(it) }, onLeave = { decide(null) },
        onRefresh = { cancelSearch(); deferred = emptySet(); revision++ },
        onNavigateBack = { if (historyMode) { cancelSearch(); selected = null } else onNavigateBack() },
        onSkip = { cancelSearch(); if (historyMode) selected = null else track?.let { deferred = deferred + it.id }; error = null; notice = null },
        header = tabs, choice = selected?.choice, lookup = selected?.lookup,
        previousChoiceUnknown = selected?.let { it.status == "resolved" && it.choice == null } == true,
        emptyText = if (track == null && deferred.isNotEmpty()) "Les morceaux passés restent à identifier. Actualisez la liste pour les reprendre." else null)
}

@Composable
internal fun IsrcReviewContent(
    track: TrackEntity?, candidates: List<TrackSummary>, loading: Boolean, saving: Boolean,
    query: String, error: String?, notice: String?, remaining: Int, automaticPending: Boolean,
    onQuery: (String) -> Unit, onSearch: () -> Unit, onConfirm: (TrackSummary) -> Unit,
    onLeave: () -> Unit, onRefresh: () -> Unit, onNavigateBack: () -> Unit,
    onSkip: () -> Unit = {}, header: @Composable () -> Unit = {},
    choice: IsrcReviewChoice? = null, previousChoiceUnknown: Boolean = false, emptyText: String? = null,
    lookup: IsrcReviewChoice? = null,
) {
    var pending by remember(track?.id) { mutableStateOf<TrackSummary?>(null) }
    pending?.let { candidate ->
        AlertDialog(onDismissRequest = { pending = null },
            title = { Text(if (track?.isrc == null) "Confirmer l'identification" else "Corriger l'identification") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Votre morceau : ${track?.title} — ${track?.displayArtistName}")
                Text("Choix : ${candidate.title} — ${candidate.displayArtistName}")
                candidate.displayAlbumTitle?.let { Text(it) }
                if (track != null && hasDifferentTitle(track.title, candidate.title)) DifferentTitleIndicator()
                Text("Seul l'ISRC change. Votre titre, votre pochette et votre audio sont conservés.")
            } },
            confirmButton = { TextButton(onClick = { pending = null; onConfirm(candidate) }) { Text("Confirmer") } },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Annuler") } })
    }
    RouteScaffold(title = "Identifier les morceaux", onNavigateBack = onNavigateBack) {
        LazyColumn(Modifier.fillMaxSize().testTag("isrc_review_list"), contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item(key = "tabs") { header() }
            item(key = "intro") {
                Text("Les correspondances très sûres sont ajoutées automatiquement. Vérifiez les autres versions ici.", color = TextSecondary)
                if (remaining > 0) Text("$remaining ${if (remaining == 1) "morceau" else "morceaux"} à vérifier", style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 8.dp), color = TextPrimary)
            }
            if (notice != null) item(key = "notice") { Text(notice, color = SemanticSuccess) }
            if (error != null) item(key = "error") {
                Text(error, color = SemanticError)
                TextButton(onClick = onRefresh, enabled = !loading && !saving) { Text("Actualiser la liste") }
            }
            if (track != null) {
                item(key = "target") {
                    Text(track.title, style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                    Text(track.displayArtistName, color = TextSecondary)
                    Text("${track.displayAlbumTitle ?: "Album inconnu"} · ${duration(track.durationMs)}", color = TextSecondary)
                    track.isrc?.let { Text("ISRC actuel : $it", style = MaterialTheme.typography.bodySmall, color = TextSecondary) }
                    if (choice != null) RecordedChoice(track, choice)
                    else if (lookup != null) RecordedChoice(track, lookup, retrieved = true)
                    else if (previousChoiceUnknown) Text("Choix d'origine non mémorisé : seul l'ISRC a été conservé.",
                        style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
                item(key = "search") {
                    OutlinedTextField(query, onValueChange = onQuery, label = { Text("Titre et artiste") },
                        modifier = Modifier.fillMaxWidth(), enabled = !loading && !saving, maxLines = 3)
                    TextButton(onClick = onSearch, enabled = !loading && !saving && query.isNotBlank()) { Text("Rechercher") }
                    if (loading || saving) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                item(key = "leave") {
                    TextButton(onClick = onSkip, enabled = !saving, modifier = Modifier.fillMaxWidth()) { Text("Passer ce morceau pour le moment") }
                    if (track.isrc == null) OutlinedButton(onClick = onLeave, enabled = !saving, modifier = Modifier.fillMaxWidth()) { Text("Laisser sans ISRC") }
                    Text("Ce choix est mémorisé. Il ne modifie ni vos informations ni votre audio.",
                        style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
                if (!loading && candidates.isEmpty() && error == null) item(key = "no_results") {
                    Text("Aucun résultat. Essayez un autre titre ou laissez ce morceau sans ISRC.", color = TextSecondary)
                }
                items(candidates, key = { "candidate_${it.id}" }) { candidate ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        HorizontalDivider(color = HairlineDark)
                        Text(candidate.title, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        if (hasDifferentTitle(track.title, candidate.title)) DifferentTitleIndicator()
                        Text(candidate.displayArtistName, color = TextSecondary)
                        Text("${candidate.displayAlbumTitle ?: "Album inconnu"} · ${duration(candidate.durationMs?.toLong())}",
                            style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        Text(candidate.isrc?.let { "ISRC : $it" } ?: "ISRC vérifié à la confirmation",
                            style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        TextButton(onClick = { pending = candidate }, enabled = !saving && !loading) { Text("Choisir cet enregistrement") }
                    }
                }
            } else item(key = "empty") {
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                else if (error == null) Text(emptyText ?: if (automaticPending) "L'analyse automatique est en cours. Les morceaux à vérifier apparaîtront ici."
                    else "Tous les choix ont été traités. Les morceaux laissés sans ISRC ne seront plus proposés.", color = TextSecondary)
                if (error == null) TextButton(onClick = onRefresh, enabled = !loading && !saving) { Text("Actualiser la liste") }
            }
        }
    }
}

@Composable
internal fun DifferentTitleIndicator() {
    Text("Titre différent", style = MaterialTheme.typography.labelSmall, color = BlazeOrange,
        modifier = Modifier.background(BlazeOrange.copy(alpha = 0.12f), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 4.dp))
}

@Composable
private fun RecordedChoice(track: TrackEntity, choice: IsrcReviewChoice, retrieved: Boolean = false) {
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(if (retrieved) "Retrouvé par ISRC" else if (choice.automatic) "Correspondance automatique" else "Votre choix", style = MaterialTheme.typography.labelLarge, color = TextSecondary)
        Text("${choice.title} — ${choice.artist}", color = TextPrimary)
        choice.album?.let { Text(it, color = TextSecondary, style = MaterialTheme.typography.bodySmall) }
        if (hasDifferentTitle(track.title, choice.title)) DifferentTitleIndicator()
    }
}

@Composable
internal fun IsrcHistoryContent(
    entries: List<IsrcReviewEntry>, query: String, loading: Boolean, error: String?, notice: String?,
    header: @Composable () -> Unit = {}, onQuery: (String) -> Unit, onSelect: (IsrcReviewEntry) -> Unit, onNavigateBack: () -> Unit,
    onlyDifferent: Boolean = false, onDifferent: (Boolean) -> Unit = {}, verification: String? = null,
) {
    RouteScaffold(title = "Identifier les morceaux", onNavigateBack = onNavigateBack) {
        LazyColumn(Modifier.fillMaxSize().testTag("isrc_history_list"), contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item(key = "tabs") { header() }
            item(key = "search") {
                Text("Retrouvez un morceau et corrigez son identification. Les choix récents apparaissent en premier.", color = TextSecondary)
                Text("Les anciens choix sont retrouvés par ISRC. Le catalogue peut présenter une autre édition : un titre différent est un point à vérifier.",
                    style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                verification?.let { Text(it, color = TextSecondary, style = MaterialTheme.typography.bodySmall) }
                FilterChip(selected = onlyDifferent, onClick = { onDifferent(!onlyDifferent) }, label = { Text("Titres différents") })
                OutlinedTextField(query, onValueChange = onQuery, label = { Text("Rechercher un morceau traité") }, modifier = Modifier.fillMaxWidth())
            }
            if (loading) item(key = "loading") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            if (error != null) item(key = "error") { Text(error, color = SemanticError) }
            if (notice != null) item(key = "notice") { Text(notice, color = SemanticSuccess) }
            if (!loading && entries.isEmpty()) item(key = "empty") { Text("Aucun morceau traité ne correspond à cette recherche.", color = TextSecondary) }
            items(entries, key = { it.track.id }) { entry ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    HorizontalDivider(color = HairlineDark)
                    Text(entry.track.title, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Text(entry.track.displayArtistName, color = TextSecondary)
                    if (entry.choice != null) RecordedChoice(entry.track, entry.choice)
                    else if (entry.lookup != null) RecordedChoice(entry.track, entry.lookup, retrieved = true)
                    else Text(if (entry.status == "left_without_isrc") "Votre choix : laisser sans ISRC"
                        else if (entry.lookupStatus in setOf("unidentified", "needs_review", "unavailable")) "ISRC sans résultat vérifiable. Vérification manuelle possible."
                        else "Choix d'origine non mémorisé : seul l'ISRC a été conservé.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    entry.track.isrc?.let { Text("ISRC : $it", style = MaterialTheme.typography.bodySmall, color = TextSecondary) }
                    TextButton(onClick = { onSelect(entry) }) { Text("Revoir l'identification") }
                }
            }
            if (entries.size == 100) item(key = "limit") { Text("Affichage limité à 100 morceaux. Précisez la recherche pour retrouver les autres.", color = TextSecondary) }
        }
    }
}

private fun duration(ms: Long?): String = ms?.takeIf { it > 0 }?.let { "${it / 60_000}:${((it / 1_000) % 60).toString().padStart(2, '0')}" } ?: "Durée inconnue"
