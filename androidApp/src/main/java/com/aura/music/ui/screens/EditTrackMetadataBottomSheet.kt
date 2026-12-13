package com.aura.music.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.aura.music.data.local.TrackListRow
import com.aura.music.data.network.AuraApiService
import com.aura.music.data.network.TrackSummary
import com.aura.music.data.repository.LocalLibraryRepository
import com.aura.music.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditTrackMetadataBottomSheet(
    track: TrackListRow,
    apiService: AuraApiService,
    localLibraryRepository: LocalLibraryRepository,
    onDismiss: () -> Unit,
    onTrackUpdated: (TrackListRow) -> Unit
) {
    EditTrackMetadataSheet(
        track = track,
        loadArtistNames = { localLibraryRepository.getTrackArtistNames(track.id) },
        searchSuggestions = { query ->
            val response = apiService.search(query, limitTracks = 6, limitArtists = 1, limitAlbums = 1)
            check(response.error == null && response.meta?.partialFailure != true) { "Suggestions unavailable" }
            response.data?.tracks ?: error("Missing suggestions response")
        },
        saveChanges = { draft ->
            localLibraryRepository.updateTrackMetadata(
                trackId = track.id,
                newTitle = draft.title,
                newArtistName = draft.artistNames.joinToString(", "),
                newArtistNames = draft.artistNames,
                newAlbumTitle = draft.albumTitle,
                coverSourceUriOrUrl = draft.coverUriOrUrl,
                trackNumber = draft.trackNumber,
                year = draft.year
            )
        },
        canWriteFileTags = android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R ||
            com.aura.music.core.StoragePermissionHelper.hasFullStorageAccess(LocalContext.current),
        onDismiss = onDismiss,
        onTrackUpdated = onTrackUpdated
    )
}

internal data class TrackMetadataDraft(
    val title: String,
    val artistNames: List<String>,
    val albumTitle: String?,
    val coverUriOrUrl: String?,
    val trackNumber: String?,
    val year: String?
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EditTrackMetadataSheet(
    track: TrackListRow,
    loadArtistNames: suspend () -> List<String>,
    searchSuggestions: suspend (String) -> List<TrackSummary>,
    saveChanges: suspend (TrackMetadataDraft) -> Result<TrackListRow>,
    canWriteFileTags: Boolean,
    onDismiss: () -> Unit,
    onTrackUpdated: (TrackListRow) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentLoadArtists by rememberUpdatedState(loadArtistNames)
    val currentSearch by rememberUpdatedState(searchSuggestions)
    val currentSave by rememberUpdatedState(saveChanges)

    var title by remember(track.id) { mutableStateOf(track.title) }
    var artistNames by remember(track.id) { mutableStateOf(listOf(ArtistNameField(name = track.artistName))) }
    var isLoadingArtists by remember(track.id) { mutableStateOf(true) }
    var albumTitle by remember(track.id) { mutableStateOf(track.albumTitle ?: "") }
    var trackNumber by remember(track.id) { mutableStateOf("") }
    var year by remember(track.id) { mutableStateOf("") }

    // Pochette sélectionnée : soit une URI locale (galerie), soit une URL Deezer, soit celle d'origine
    var selectedCoverUriOrUrl by remember(track.id) { mutableStateOf(track.coverUri) }

    // État de recherche de suggestions Deezer
    var isSearchingSuggestions by remember(track.id) { mutableStateOf(false) }
    var suggestedTracks by remember(track.id) { mutableStateOf<List<TrackSummary>>(emptyList()) }
    var suggestionsQuery by remember(track.id) { mutableStateOf("") }
    var suggestionError by remember(track.id) { mutableStateOf<String?>(null) }
    var isSaving by remember(track.id) { mutableStateOf(false) }
    var errorMessage by remember(track.id) { mutableStateOf<String?>(null) }

    // PhotoPicker pour choisir une image de la galerie
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            selectedCoverUriOrUrl = uri.toString()
        }
    }

    // Load ordered credits once; searches follow the unsaved fields below.
    LaunchedEffect(track.id) {
        try {
            val names = currentLoadArtists()
            if (names.isNotEmpty()) artistNames = names.map { ArtistNameField(name = it) }
            isLoadingArtists = false
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) {
            isSearchingSuggestions = false
            errorMessage = "Impossible de charger les artistes. Ferme cette fenêtre puis réessaie."
            return@LaunchedEffect
        }
    }

    val suggestionQuery = (listOf(title.trim()) + artistNames.map { it.name.trim() })
        .filter(String::isNotBlank).joinToString(" ")
    LaunchedEffect(track.id, suggestionQuery, isLoadingArtists) {
        suggestionError = null
        if (isLoadingArtists || title.isBlank() || suggestionQuery.length < 2) {
            suggestedTracks = emptyList()
            isSearchingSuggestions = false
            return@LaunchedEffect
        }
        isSearchingSuggestions = true
        delay(400)
        val search = currentSearch
        val result = try {
            Result.success(withContext(Dispatchers.IO) { search(suggestionQuery) })
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) { Result.failure(error) }
        currentCoroutineContext().ensureActive()
        suggestedTracks = result.getOrNull().orEmpty().filter { it.id.isNotBlank() }.distinctBy { it.id }
        suggestionsQuery = suggestionQuery
        suggestionError = if (result.isFailure) "Suggestions indisponibles pour le moment. Tu peux continuer la modification." else null
        isSearchingSuggestions = false
    }
    val displayedSuggestions = suggestedTracks
    val canApplySuggestion = !isSaving && !isSearchingSuggestions && suggestionsQuery == suggestionQuery && !isLoadingArtists

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = DeepBlack,
        dragHandle = {
            Surface(
                modifier = Modifier
                    .padding(vertical = 12.dp)
                    .size(width = 36.dp, height = 4.dp),
                shape = RoundedCornerShape(2.dp),
                color = HairlineDark
            ) {}
        }
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("edit_metadata_list")
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
            contentPadding = PaddingValues(bottom = 32.dp)
        ) {
            // En-tête
            item(key = "header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Modifier les métadonnées",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Fermer", tint = TextMuted)
                    }
                }
            }

            // Bannière de permission de stockage permanent si nécessaire (Android 11+)
            if (!canWriteFileTags) {
                item(key = "storage_permission") {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = ElevatedGraphite)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                Icons.Rounded.Folder,
                                contentDescription = null,
                                tint = BlazeOrange,
                                modifier = Modifier.size(24.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "Écriture permanente dans le MP3",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary
                                )
                                Text(
                                    "Autorise AURA à modifier directement les tags du fichier pour que vos modifications soient permanentes.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                            Button(
                                onClick = {
                                    com.aura.music.core.StoragePermissionHelper.requestFullStorageAccess(context)
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = BlazeOrange),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text("Activer", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }

            // Aperçu de la pochette (140x140dp) avec bouton pour changer
            item(key = "cover") {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(140.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(DarkGraphite)
                            .clickable {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (!selectedCoverUriOrUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = selectedCoverUriOrUrl,
                                contentDescription = "Pochette",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.MusicNote,
                                contentDescription = null,
                                tint = TextMuted,
                                modifier = Modifier.size(48.dp)
                            )
                        }

                        // Badge overlay "Changer"
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(8.dp)
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(BlazeOrange),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = "Changer la pochette",
                                tint = TextOnAccent,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    TextButton(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                    ) {
                        Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp), tint = BlazeOrange)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Choisir une image de la galerie", color = BlazeOrange, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            // Section 1 : Suggestions Deezer (Cas 1)
            if (displayedSuggestions.isNotEmpty() || isSearchingSuggestions || suggestionError != null) {
                item(key = "suggestions_header") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = BlazeOrange, modifier = Modifier.size(18.dp))
                            Text(
                                text = "Suggestions officielles (Deezer)",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                        }
                        Text(
                            text = when {
                                isSearchingSuggestions -> "Recherche des suggestions…"
                                suggestionError != null -> suggestionError.orEmpty()
                                else -> "Cliquez sur une version pour auto-compléter les métadonnées et la pochette."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }

                items(displayedSuggestions, key = { "suggestion:${it.id}" }) { suggestion ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = canApplySuggestion) {
                                title = suggestion.title
                                artistNames = (suggestion.artists.map { it.name }.ifEmpty { listOf(suggestion.displayArtistName) }).map { ArtistNameField(name = it) }
                                albumTitle = suggestion.displayAlbumTitle ?: ""
                                if (!suggestion.coverUri.isNullOrBlank()) {
                                    selectedCoverUriOrUrl = suggestion.coverUri
                                }
                            },
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(containerColor = DarkGraphite)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            if (!suggestion.coverUri.isNullOrBlank()) {
                                AsyncImage(
                                    model = suggestion.coverUri,
                                    contentDescription = null,
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(8.dp)),
                                    contentScale = ContentScale.Crop
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(ElevatedGraphite),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = TextMuted)
                                }
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = suggestion.title,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${suggestion.displayArtistName} • ${suggestion.displayAlbumTitle ?: "Single"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            TextButton(
                                enabled = canApplySuggestion,
                                onClick = {
                                    title = suggestion.title
                                    artistNames = (suggestion.artists.map { it.name }.ifEmpty { listOf(suggestion.displayArtistName) }).map { ArtistNameField(name = it) }
                                    albumTitle = suggestion.displayAlbumTitle ?: ""
                                    if (!suggestion.coverUri.isNullOrBlank()) {
                                        selectedCoverUriOrUrl = suggestion.coverUri
                                    }
                                }
                            ) {
                                Text("Appliquer", color = BlazeOrange, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            // Section 2 : Formulaire d'édition manuelle (Cas 2)
            item(key = "fields") {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(
                        text = "Informations du morceau",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )

                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Titre") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = BlazeOrange,
                            unfocusedBorderColor = HairlineDark,
                            focusedLabelColor = BlazeOrange,
                            unfocusedLabelColor = TextMuted,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        ),
                        shape = RoundedCornerShape(12.dp)
                    )

                    TrackArtistFields(artistNames, { artistNames = it }, enabled = !isSaving && !isLoadingArtists)

                    OutlinedTextField(
                        value = albumTitle,
                        onValueChange = { albumTitle = it },
                        label = { Text("Album") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = BlazeOrange,
                            unfocusedBorderColor = HairlineDark,
                            focusedLabelColor = BlazeOrange,
                            unfocusedLabelColor = TextMuted,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        ),
                        shape = RoundedCornerShape(12.dp)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedTextField(
                            value = trackNumber,
                            onValueChange = { trackNumber = it },
                            label = { Text("N° Piste") },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = BlazeOrange,
                                unfocusedBorderColor = HairlineDark,
                                focusedLabelColor = BlazeOrange,
                                unfocusedLabelColor = TextMuted,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary
                            ),
                            shape = RoundedCornerShape(12.dp)
                        )

                        OutlinedTextField(
                            value = year,
                            onValueChange = { year = it },
                            label = { Text("Année") },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = BlazeOrange,
                                unfocusedBorderColor = HairlineDark,
                                focusedLabelColor = BlazeOrange,
                                unfocusedLabelColor = TextMuted,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary
                            ),
                            shape = RoundedCornerShape(12.dp)
                        )
                    }
                }
            }

            if (errorMessage != null) {
                item(key = "save_error") {
                    Text(
                        text = errorMessage ?: "",
                        color = Color.Red,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            // Boutons d'action : Enregistrer / Annuler
            item(key = "actions") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp),
                        shape = RoundedCornerShape(12.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, HairlineDark),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary)
                    ) {
                        Text("Annuler")
                    }

                    Button(
                        onClick = {
                            if (title.isBlank()) {
                                errorMessage = "Le titre ne peut pas être vide"
                                return@Button
                            }
                            if (artistNames.any { it.name.isBlank() }) {
                                errorMessage = "Renseigne chaque artiste ou retire le champ vide."
                                return@Button
                            }
                            isSaving = true
                            errorMessage = null
                            val draft = TrackMetadataDraft(title, artistNames.map { it.name.trim() },
                                albumTitle.ifBlank { null }, selectedCoverUriOrUrl,
                                trackNumber.ifBlank { null }, year.ifBlank { null })
                            scope.launch {
                                val result = currentSave(draft)
                                isSaving = false
                                result.onSuccess { updatedTrack ->
                                    onTrackUpdated(updatedTrack)
                                    onDismiss()
                                }.onFailure { err ->
                                    errorMessage = "Erreur lors de la sauvegarde : ${err.message}"
                                }
                            }
                        },
                        modifier = Modifier
                            .weight(1.5f)
                            .height(50.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BlazeOrange,
                            contentColor = TextOnAccent
                        ),
                        enabled = !isSaving && !isLoadingArtists
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                color = TextOnAccent,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Enregistrer", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

internal data class ArtistNameField(val key: String = java.util.UUID.randomUUID().toString(), val name: String)

@Composable
internal fun TrackArtistFields(fields: List<ArtistNameField>, onChange: (List<ArtistNameField>) -> Unit, enabled: Boolean = true) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        fields.forEachIndexed { index, field -> key(field.key) {
            OutlinedTextField(
                value = field.name,
                onValueChange = { value -> onChange(fields.map { if (it.key == field.key) it.copy(name = value) else it }) },
                label = { Text(if (index == 0) "Artiste principal" else "Artiste ${index + 1}") },
                modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = enabled,
                trailingIcon = if (fields.size > 1) {{ IconButton(
                    onClick = { onChange(fields.filterNot { it.key == field.key }) }, enabled = enabled,
                ) { Icon(Icons.Rounded.Close, "Retirer ${field.name.ifBlank { "l’artiste ${index + 1}" }}", tint = TextMuted) } }} else null,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = BlazeOrange, unfocusedBorderColor = HairlineDark,
                    focusedLabelColor = BlazeOrange, unfocusedLabelColor = TextMuted,
                    focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary,
                ), shape = RoundedCornerShape(12.dp),
            )
        } }
        TextButton(onClick = { onChange(fields + ArtistNameField(name = "")) }, enabled = enabled && fields.size < 32) {
            Icon(Icons.Rounded.Add, null, tint = BlazeOrange, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Ajouter un artiste", color = BlazeOrange)
        }
    }
}
