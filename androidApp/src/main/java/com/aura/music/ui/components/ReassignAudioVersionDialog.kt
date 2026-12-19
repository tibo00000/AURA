package com.aura.music.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import coil3.compose.AsyncImage
import com.aura.music.data.network.YtmCandidateDto
import com.aura.music.data.repository.DownloadRepository
import com.aura.music.ui.screens.PlaceholderCover
import com.aura.music.ui.theme.BlazeOrange
import com.aura.music.ui.theme.ElevatedGraphite
import com.aura.music.ui.theme.OffBlack
import com.aura.music.ui.theme.SemanticError
import com.aura.music.ui.theme.TextMuted
import com.aura.music.ui.theme.TextPrimary
import com.aura.music.ui.theme.TextSecondary
import java.util.Locale
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

data class ReassignAudioTarget(
    val trackId: String,
    val title: String,
    val artist: String,
    val album: String? = null,
    val coverUri: String? = null
)

val LocalReassignAudio = androidx.compose.runtime.staticCompositionLocalOf<((ReassignAudioTarget) -> Unit)?> { null }

internal fun formatCandidateLikes(likes: Int): String {
    if (likes >= 1000) {
        val value = String.format(Locale.FRANCE, "%.1f", likes / 1000.0)
        return "$value k"
    }
    return likes.toString()
}

internal fun candidatePreviewUrl(candidate: YtmCandidateDto): String {
    val explicit = candidate.sourceUrl?.trim()
    if (!explicit.isNullOrEmpty() && explicit.startsWith("https://")) {
        return explicit
    }
    return "https://www.youtube.com/watch?v=${candidate.videoId}"
}

@Composable
internal fun SoundCloudSourceHeader(
    enabled: Boolean,
    onBackToYouTube: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(enabled = enabled, onClick = onBackToYouTube)
                .padding(vertical = 4.dp, horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Retour vers YouTube",
                tint = TextSecondary,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "YouTube",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                fontWeight = FontWeight.Medium
            )
        }
        Text(
            text = "SoundCloud",
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted
        )
    }
}

@Composable
internal fun SoundCloudFallbackTextButton(
    enabled: Boolean,
    onClick: () -> Unit
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(vertical = 8.dp)
    ) {
        Text(
            text = "Chercher sur SoundCloud",
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary
        )
        Spacer(Modifier.width(4.dp))
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = TextSecondary,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
internal fun SoundCloudFallbackTonalButton(
    enabled: Boolean,
    onClick: () -> Unit
) {
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.heightIn(min = 44.dp),
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = ElevatedGraphite,
            contentColor = TextPrimary
        )
    ) {
        Text(
            text = "Chercher sur SoundCloud",
            style = MaterialTheme.typography.labelLarge
        )
    }
}

@Composable
internal fun AudioCandidateRow(
    candidate: YtmCandidateDto,
    isSubmitting: Boolean,
    isCurrentSubmitting: Boolean,
    onChoose: () -> Unit
) {
    val context = LocalContext.current
    val isSoundCloud = candidate.provider == "soundcloud"
    val previewLabel = if (isSoundCloud) "Écouter sur SoundCloud" else "Écouter sur YouTube"
    val likes = candidate.likesCount

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = ElevatedGraphite)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (candidate.coverUri != null) {
                AsyncImage(
                    model = candidate.coverUri,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(6.dp))
                )
            } else {
                PlaceholderCover(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(6.dp))
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = candidate.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val subtitle = if (isSoundCloud) {
                    candidate.artist
                } else {
                    candidate.artist + (candidate.album?.let { " • $it" } ?: "")
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val candidateDuration = candidate.duration
                if (candidateDuration != null || (isSoundCloud && likes != null)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        if (candidateDuration != null) {
                            Text(
                                text = candidateDuration,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                        }
                        if (candidateDuration != null && isSoundCloud && likes != null) {
                            Text(
                                text = "·",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                        }
                        if (isSoundCloud && likes != null) {
                            Text(
                                text = formatCandidateLikes(likes),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                            Icon(
                                imageVector = Icons.Rounded.Favorite,
                                contentDescription = "Likes",
                                tint = TextMuted,
                                modifier = Modifier.size(11.dp)
                            )
                        }
                    }
                }
            }

            IconButton(
                enabled = !isSubmitting,
                onClick = {
                    try {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(candidatePreviewUrl(candidate)))
                        context.startActivity(intent)
                    } catch (_: Exception) {
                        // Ignore external intent failure
                    }
                },
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.OpenInNew,
                    contentDescription = previewLabel,
                    tint = TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }

            Button(
                onClick = onChoose,
                colors = ButtonDefaults.buttonColors(
                    containerColor = BlazeOrange,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(8.dp),
                enabled = !isSubmitting,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                modifier = Modifier.height(36.dp)
            ) {
                if (isCurrentSubmitting) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp)
                    )
                } else {
                    Text("Choisir", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

/**
 * Dialogue permettant à l'utilisateur de rechercher et de choisir une version audio alternative
 * sur YouTube Music (avec repli manuel SoundCloud) pour un morceau donné.
 */
@Composable
fun ReassignAudioVersionDialog(
    trackId: String,
    initialTitle: String,
    initialArtist: String,
    initialAlbum: String? = null,
    initialCoverUri: String? = null,
    downloadRepository: DownloadRepository,
    userToken: String,
    onDismiss: () -> Unit,
    onAudioReassigned: (jobId: String) -> Unit = {}
) {
    key(trackId) {
        var durationMs by remember(trackId) { mutableStateOf<Long?>(null) }
        LaunchedEffect(trackId) {
            durationMs = downloadRepository.getTrackDurationMs(trackId)
        }
        ReassignAudioVersionDialogContent(
            initialTitle = initialTitle,
            initialArtist = initialArtist,
            userToken = userToken,
            searchCandidates = { query ->
                downloadRepository.searchCandidates(userToken, initialArtist, initialTitle, query, limit = 10)
            },
            searchSoundCloudCandidates = { query ->
                downloadRepository.searchSoundCloudCandidates(
                    userToken = userToken,
                    artist = initialArtist,
                    title = initialTitle,
                    query = query,
                    durationMs = durationMs,
                    limit = 10
                )
            },
            reassignAudio = { candidate ->
                downloadRepository.reassignAudio(
                    userToken = userToken,
                    trackId = trackId,
                    videoId = candidate.videoId,
                    title = initialTitle,
                    artistName = initialArtist,
                    albumTitle = initialAlbum,
                    coverUri = candidate.coverUri ?: initialCoverUri,
                    provider = candidate.provider
                )
            },
            onDismiss = onDismiss,
            onAudioReassigned = onAudioReassigned
        )
    }
}

@Composable
internal fun ReassignAudioVersionDialogContent(
    initialTitle: String,
    initialArtist: String,
    userToken: String,
    searchCandidates: suspend (String) -> Result<List<YtmCandidateDto>>,
    reassignAudio: suspend (YtmCandidateDto) -> Result<String>,
    onDismiss: () -> Unit,
    onAudioReassigned: (String) -> Unit = {},
    searchSoundCloudCandidates: (suspend (String) -> Result<List<YtmCandidateDto>>)? = null
) {
    val coroutineScope = rememberCoroutineScope()
    val currentSearch by rememberUpdatedState(searchCandidates)
    val currentSoundCloudSearch by rememberUpdatedState(searchSoundCloudCandidates)
    val currentReassignment by rememberUpdatedState(reassignAudio)

    var searchQuery by remember { mutableStateOf("$initialArtist $initialTitle".trim()) }
    var activeSource by remember { mutableStateOf("youtube") }
    var ytCandidates by remember { mutableStateOf<List<YtmCandidateDto>?>(null) }
    var ytError by remember { mutableStateOf<String?>(null) }
    var scCandidates by remember { mutableStateOf<List<YtmCandidateDto>?>(null) }
    var scError by remember { mutableStateOf<String?>(null) }
    var lastYtQuery by remember { mutableStateOf<String?>(null) }
    var isLoading by remember { mutableStateOf(false) }
    var isSubmitting by remember { mutableStateOf(false) }
    var selectedKey by remember { mutableStateOf<String?>(null) }
    var submitError by remember { mutableStateOf<String?>(null) }

    val isSoundCloud = activeSource == "soundcloud"

    LaunchedEffect(searchQuery, userToken, activeSource) {
        val query = searchQuery.trim()
        submitError = null
        if (activeSource == "youtube" && query == lastYtQuery && ytCandidates != null) {
            isLoading = false
            return@LaunchedEffect
        }
        if (activeSource == "youtube") {
            ytCandidates = null
            ytError = null
        } else {
            scCandidates = null
            scError = null
        }
        if (query.isEmpty()) {
            if (activeSource == "youtube") {
                ytCandidates = emptyList()
                lastYtQuery = ""
            } else {
                scCandidates = emptyList()
            }
            isLoading = false
            return@LaunchedEffect
        }

        isLoading = true
        delay(400)

        val results = if (activeSource == "soundcloud") {
            val scFn = currentSoundCloudSearch
            scFn?.invoke(query) ?: Result.success(emptyList())
        } else {
            currentSearch(query)
        }
        currentCoroutineContext().ensureActive()
        val filtered = results.getOrNull()
            ?.filter { it.videoId.isNotBlank() }
            ?.distinctBy { "${it.provider}:${it.videoId}" }
        val error = results.exceptionOrNull()?.message
            ?: if (results.isFailure) {
                if (activeSource == "soundcloud") "Impossible de rechercher sur SoundCloud."
                else "Impossible de rechercher les versions audio."
            } else null

        if (activeSource == "youtube") {
            ytCandidates = filtered
            ytError = error
            lastYtQuery = query
        } else {
            scCandidates = filtered
            scError = error
        }
        isLoading = false
    }

    // LazyColumn composes/measures later: capture immutable lists.
    val displayedCandidates = if (isSoundCloud) scCandidates else ytCandidates
    val displayedError = submitError ?: if (isSoundCloud) scError else ytError

    Dialog(onDismissRequest = { if (!isSubmitting) onDismiss() }) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.85f),
            shape = RoundedCornerShape(16.dp),
            color = OffBlack
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Changer la version audio",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Text(
                        text = "$initialArtist · $initialTitle",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Remplace la version partagée.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                }

                if (isSoundCloud) {
                    SoundCloudSourceHeader(
                        enabled = !isSubmitting,
                        onBackToYouTube = {
                            submitError = null
                            activeSource = "youtube"
                        }
                    )
                }

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    enabled = !isSubmitting,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = {
                        Text(
                            if (isSoundCloud) "Rechercher sur SoundCloud…" else "Rechercher sur YouTube Music…",
                            color = TextMuted
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = "Rechercher",
                            tint = TextSecondary
                        )
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }, enabled = !isSubmitting) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Effacer",
                                    tint = TextSecondary
                                )
                            }
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = BlazeOrange,
                        unfocusedBorderColor = ElevatedGraphite,
                        cursorColor = BlazeOrange,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    shape = RoundedCornerShape(10.dp)
                )

                if (displayedError != null) {
                    Text(
                        text = displayedError,
                        color = SemanticError,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        isLoading -> {
                            CircularProgressIndicator(color = BlazeOrange, strokeWidth = 2.5.dp)
                        }
                        displayedCandidates == null && displayedError != null -> Unit
                        displayedCandidates == null -> {
                            CircularProgressIndicator(color = BlazeOrange, strokeWidth = 2.5.dp)
                        }
                        displayedCandidates.isEmpty() -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    text = if (isSoundCloud) {
                                        "Aucun résultat sur SoundCloud"
                                    } else {
                                        "Aucune proposition trouvée pour cette recherche."
                                    },
                                    color = TextSecondary,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                if (!isSoundCloud && searchQuery.isNotBlank() && searchSoundCloudCandidates != null) {
                                    SoundCloudFallbackTonalButton(
                                        enabled = !isSubmitting,
                                        onClick = {
                                            submitError = null
                                            activeSource = "soundcloud"
                                        }
                                    )
                                }
                            }
                        }
                        else -> {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(displayedCandidates, key = { "${it.provider}:${it.videoId}" }) { candidate ->
                                    val candidateKey = "${candidate.provider}:${candidate.videoId}"
                                    AudioCandidateRow(
                                        candidate = candidate,
                                        isSubmitting = isSubmitting,
                                        isCurrentSubmitting = isSubmitting && selectedKey == candidateKey,
                                        onChoose = {
                                            if (!isSubmitting) {
                                                isSubmitting = true
                                                selectedKey = candidateKey
                                                coroutineScope.launch {
                                                    val result = currentReassignment(candidate)
                                                    if (result.isSuccess) {
                                                        val newJobId = result.getOrThrow()
                                                        onAudioReassigned(newJobId)
                                                        onDismiss()
                                                    } else {
                                                        submitError = result.exceptionOrNull()?.message
                                                            ?: "Erreur lors de la réassignation audio"
                                                        isSubmitting = false
                                                        selectedKey = null
                                                    }
                                                }
                                            }
                                        }
                                    )
                                }
                                if (!isSoundCloud && searchSoundCloudCandidates != null) {
                                    item(key = "sc_fallback_button") {
                                        SoundCloudFallbackTextButton(
                                            enabled = !isSubmitting,
                                            onClick = {
                                                submitError = null
                                                activeSource = "soundcloud"
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = onDismiss,
                        enabled = !isSubmitting
                    ) {
                        Text(text = "Annuler", color = TextSecondary, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}
