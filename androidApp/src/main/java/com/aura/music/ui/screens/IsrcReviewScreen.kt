package com.aura.music.ui.screens

import androidx.compose.foundation.layout.*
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
import com.aura.music.data.network.TrackSummary
import com.aura.music.ui.RouteScaffold
import com.aura.music.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun IsrcReviewScreen(coordinator: LocalIsrcReviewCoordinator, owner: AuthSessionManager.Scope?, onNavigateBack: () -> Unit) {
    val progress by coordinator.progress.collectAsState()
    var revision by remember(owner) { mutableIntStateOf(0) }
    var tracks by remember(owner) { mutableStateOf<List<TrackEntity>>(emptyList()) }
    var candidates by remember(owner) { mutableStateOf<List<TrackSummary>>(emptyList()) }
    var loading by remember(owner) { mutableStateOf(true) }
    var saving by remember(owner) { mutableStateOf(false) }
    var error by remember(owner) { mutableStateOf<String?>(null) }
    var notice by remember(owner) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val track = tracks.firstOrNull()
    LaunchedEffect(owner, revision, progress?.analysed) {
        if (owner == null) { loading = false; return@LaunchedEffect }
        try { tracks = coordinator.reviewTracks(owner) }
        catch (c: CancellationException) { throw c }
        catch (_: Exception) { error = "Liste indisponible. Réessayez." }
        loading = false
    }
    var query by rememberSaveable(owner?.userId, owner?.epoch, track?.id) {
        mutableStateOf(track?.let { "${it.title} ${it.displayArtistName}" }.orEmpty())
    }
    suspend fun search(value: String) {
        if (owner == null) return
        loading = true; error = null; candidates = emptyList()
        try { candidates = coordinator.search(owner, value) }
        catch (c: CancellationException) { throw c }
        catch (e: Exception) { error = e.message ?: "Recherche indisponible. Réessayez." }
        finally { loading = false }
    }
    LaunchedEffect(owner, track?.id) {
        candidates = emptyList(); error = null
        if (track != null) search(query)
    }
    fun decide(candidate: TrackSummary?) {
        val expected = track ?: return
        val currentOwner = owner ?: return
        saving = true; error = null; notice = null
        scope.launch {
            try {
                if (candidate == null) coordinator.leaveWithoutIsrc(currentOwner, expected)
                else coordinator.confirm(currentOwner, expected, candidate)
                notice = if (candidate == null) "Choix mémorisé : ce morceau reste sans ISRC." else "ISRC ajouté. Vos informations et votre audio sont conservés."
                revision++
            } catch (c: CancellationException) { throw c }
            catch (e: Exception) { error = e.message ?: "Choix non enregistré. Réessayez." }
            finally { saving = false }
        }
    }
    IsrcReviewContent(track, candidates, loading, saving, query,
        error = if (owner == null) "Connectez-vous pour identifier vos morceaux." else error,
        notice = notice, remaining = progress?.takeIf { it.owner == owner }?.review ?: tracks.size,
        automaticPending = progress?.takeIf { it.owner == owner }?.phase != "completed",
        onQuery = { query = it }, onSearch = { scope.launch { search(query) } },
        onConfirm = { decide(it) }, onLeave = { decide(null) },
        onRefresh = { revision++ }, onNavigateBack = onNavigateBack)
}

@Composable
internal fun IsrcReviewContent(
    track: TrackEntity?, candidates: List<TrackSummary>, loading: Boolean, saving: Boolean,
    query: String, error: String?, notice: String?, remaining: Int, automaticPending: Boolean,
    onQuery: (String) -> Unit, onSearch: () -> Unit, onConfirm: (TrackSummary) -> Unit,
    onLeave: () -> Unit, onRefresh: () -> Unit, onNavigateBack: () -> Unit,
) {
    RouteScaffold(title = "Identifier les morceaux", onNavigateBack = onNavigateBack) {
        LazyColumn(Modifier.fillMaxSize().testTag("isrc_review_list"), contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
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
                }
                item(key = "search") {
                    OutlinedTextField(query, onValueChange = onQuery, label = { Text("Titre et artiste") },
                        modifier = Modifier.fillMaxWidth(), enabled = !loading && !saving, maxLines = 3)
                    TextButton(onClick = onSearch, enabled = !loading && !saving && query.isNotBlank()) { Text("Rechercher") }
                    if (loading || saving) LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                item(key = "leave") {
                    OutlinedButton(onClick = onLeave, enabled = !saving, modifier = Modifier.fillMaxWidth()) { Text("Laisser sans ISRC") }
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
                        Text(candidate.displayArtistName, color = TextSecondary)
                        Text("${candidate.displayAlbumTitle ?: "Album inconnu"} · ${duration(candidate.durationMs.toLong())}",
                            style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        Text(candidate.isrc?.let { "ISRC : $it" } ?: "ISRC vérifié à la confirmation",
                            style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        TextButton(onClick = { onConfirm(candidate) }, enabled = !saving && !loading) { Text("Choisir cet enregistrement") }
                    }
                }
            } else item(key = "empty") {
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                else if (error == null) Text(if (automaticPending) "L'analyse automatique est en cours. Les morceaux à vérifier apparaîtront ici."
                    else "Tous les choix ont été traités. Les morceaux laissés sans ISRC ne seront plus proposés.", color = TextSecondary)
                if (error == null) TextButton(onClick = onRefresh, enabled = !loading && !saving) { Text("Actualiser la liste") }
            }
        }
    }
}

private fun duration(ms: Long?): String = ms?.takeIf { it > 0 }?.let { "${it / 60_000}:${((it / 1_000) % 60).toString().padStart(2, '0')}" } ?: "Durée inconnue"
