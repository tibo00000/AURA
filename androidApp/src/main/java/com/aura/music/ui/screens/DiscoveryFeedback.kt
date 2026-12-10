package com.aura.music.ui.screens

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.*
import com.aura.music.data.network.WeeklyFeedbackData
import com.aura.music.data.repository.LocalLibraryRepository
import com.aura.music.ui.theme.BlazeOrange
import com.aura.music.ui.theme.TextSecondary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal data class DiscoveryFeedbackState(
    val data: WeeklyFeedbackData, val busy: Boolean, val error: String?, val vote: (Int) -> Unit,
)

@Composable
internal fun rememberDiscoveryFeedback(repository: LocalLibraryRepository?, trackId: String?, active: Boolean,
    onRejected: () -> Unit): DiscoveryFeedbackState {
    val owner = repository?.weeklyMixSession?.sessionScope?.collectAsState()?.value
    var data by remember(owner, trackId, active) { mutableStateOf(WeeklyFeedbackData()) }
    var busy by remember(owner, trackId, active) { mutableStateOf(false) }
    var error by remember(owner, trackId, active) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(owner, trackId, active) {
        if (active && repository != null && trackId != null && owner != null) {
            try { data = repository.weeklyFeedback(trackId) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = "Avis indisponibles pour le moment." }
        }
    }
    return DiscoveryFeedbackState(data, busy, error) { value ->
        if (!busy && data.eligible && repository != null && trackId != null) {
            busy = true
            scope.launch {
                try {
                    data = repository.weeklyFeedback(trackId, value)
                    error = null
                    if (value == -1) onRejected()
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { error = "Ton choix n’a pas pu être confirmé. Réessaie." }
                finally { busy = false }
            }
        }
    }
}

@Composable
internal fun DiscoveryThumb(positive: Boolean, value: Int, busy: Boolean, onVote: (Int) -> Unit) {
    DiscoveryThumb(positive, value, busy, null, onVote)
}

@Composable
internal fun DiscoveryThumb(positive: Boolean, value: Int, busy: Boolean, trackTitle: String?, onVote: (Int) -> Unit) {
    val selected = value == if (positive) 1 else -1
    IconButton(onClick = { onVote(if (positive) 1 else if (selected) 0 else -1) },
        enabled = !busy && !(positive && selected)) {
        Icon(if (positive) Icons.Rounded.ThumbUp else Icons.Rounded.ThumbDown,
            contentDescription = if (positive) {
                if (selected) trackTitle?.let { "$it ajouté à la bibliothèque" } ?: "Ajouté à la bibliothèque"
                else trackTitle?.let { "J’aime, ajouter $it à la bibliothèque" } ?: "J’aime, ajouter à la bibliothèque"
            } else if (selected) trackTitle?.let { "Autoriser à nouveau $it dans les recommandations" } ?: "Autoriser à nouveau dans les recommandations"
            else trackTitle?.let { "Ne plus recommander $it" } ?: "Ne plus recommander ce titre",
            tint = if (selected) BlazeOrange else TextSecondary)
    }
}
