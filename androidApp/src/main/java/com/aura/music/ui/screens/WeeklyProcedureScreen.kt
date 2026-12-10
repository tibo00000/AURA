package com.aura.music.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.aura.music.data.network.*
import com.aura.music.data.repository.LocalLibraryRepository
import com.aura.music.ui.theme.*
import kotlinx.coroutines.CancellationException

@Composable
internal fun WeeklyProcedureScreen(repository: LocalLibraryRepository, onDismiss: () -> Unit, exploration: Boolean = false) {
    val owner by repository.weeklyMixSession.sessionScope.collectAsState()
    var data by remember(owner) { mutableStateOf<WeeklyProcedureData?>(null) }
    var error by remember(owner) { mutableStateOf<String?>(null) }
    var loading by remember(owner) { mutableStateOf(true) }
    var revision by remember(owner) { mutableIntStateOf(0) }
    LaunchedEffect(owner, revision) {
        loading = true
        try { data = repository.weeklyProcedure(exploration); error = null }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { error = "La préparation ne peut pas être chargée. Vérifie ta connexion et réessaie." }
        finally { loading = false }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        WeeklyProcedureContent(data, loading, error, onRetry = { revision++ }, onDismiss = onDismiss)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WeeklyProcedureContent(data: WeeklyProcedureData?, loading: Boolean, error: String?,
    onRetry: () -> Unit, onDismiss: () -> Unit) {
    val expanded = remember(data?.week, data?.events) { mutableStateMapOf<Int, Boolean>() }
    Surface(Modifier.fillMaxSize(), color = DeepBlack, contentColor = TextPrimary) {
        Scaffold(containerColor = DeepBlack, topBar = {
            TopAppBar(title = { Text("Préparation du mix") }, navigationIcon = {
                TextButton(onClick = onDismiss) { Text("Fermer") }
            }, actions = { TextButton(onClick = onRetry, enabled = !loading) { Text("Actualiser") } })
        }) { padding ->
            LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                item("summary") {
                    Text("Comment AURA a choisi tes titres", style = MaterialTheme.typography.titleLarge)
                    Text("Profil → artistes → radios → vérification → sélection", color = TextSecondary,
                        style = MaterialTheme.typography.bodyMedium)
                    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp))
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    if (data != null) {
                        Text("Semaine du ${data.week} · ${data.selected.size}/30 titres retenus", color = TextSecondary)
                        if (!data.available) Text("Les étapes de ce mix n’ont pas été enregistrées. Elles seront visibles après son prochain renouvellement.", color = TextSecondary)
                    }
                }
                data?.events.orEmpty().forEachIndexed { index, event ->
                    val isExpanded = expanded[index] ?: (event.phase in setOf("profile", "seeds", "admission"))
                    item("event-$index") {
                        TextButton(onClick = { expanded[index] = !isExpanded }, contentPadding = PaddingValues(0.dp)) {
                            Text("${event.title} (${event.items.size}) ${if (isExpanded) "−" else "+"}", color = TextPrimary,
                                style = MaterialTheme.typography.titleMedium)
                        }
                    }
                    if (isExpanded) itemsIndexed(event.items, key = { itemIndex, _ -> "event-$index-item-$itemIndex" }) { _, item ->
                        ProcedureItem(item)
                    }
                    item("divider-$index") { HorizontalDivider(color = HairlineDark) }
                }
                if (!data?.selected.isNullOrEmpty()) {
                    item("selected") { Text("Titres retenus", style = MaterialTheme.typography.titleLarge) }
                    itemsIndexed(data!!.selected, key = { index, _ -> "selected-$index" }) { _, item -> ProcedureItem(item) }
                }
            }
        }
    }
}

@Composable
private fun ProcedureItem(item: WeeklyProcedureItem) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(item.title ?: item.id ?: "Référence inconnue", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
        listOfNotNull(item.artist, item.id, item.reason,
            item.available?.let { if (it) "Prêt à écouter" else "En préparation" }).takeIf { it.isNotEmpty() }?.let {
            Text(it.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
    }
}
