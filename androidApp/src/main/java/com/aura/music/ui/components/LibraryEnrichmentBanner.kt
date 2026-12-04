package com.aura.music.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.aura.music.data.metadata.IsrcEnrichmentProgress

/** Status stays outside navigation/content and never prevents playback or library use. */
@Composable
internal fun LibraryEnrichmentBanner(progress: IsrcEnrichmentProgress?, onReview: () -> Unit = {}, onSettings: () -> Unit) {
    if (progress == null || progress.total == 0 && progress.phase == "completed") return
    var dismissed by rememberSaveable(progress.owner.userId, progress.owner.epoch, progress.localReview) { mutableStateOf(false) }
    var details by rememberSaveable { mutableStateOf(false) }
    if (dismissed && progress.phase == "completed") return
    val title = if (progress.localReview) when (progress.phase) {
        "completed" -> if (progress.review > 0) "Des morceaux restent à identifier" else "Identification terminée"
        "waiting_network" -> "Identification en attente de connexion"
        "waiting_provider" -> "Identification temporairement interrompue"
        else -> "Identification des morceaux sans ISRC"
    } else when (progress.phase) {
        "preparing" -> "Préparation de votre bibliothèque"
        "completed" -> "Informations musicales actualisées"
        "waiting_network" -> "Actualisation en attente de connexion"
        "waiting_provider" -> "Actualisation temporairement interrompue"
        "throttled" -> "Actualisation progressive de la bibliothèque"
        else -> "Actualisation des informations musicales"
    }
    Surface(modifier = Modifier.statusBarsPadding(), color = com.aura.music.ui.theme.ElevatedGraphite,
        contentColor = com.aura.music.ui.theme.TextPrimary) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            if (progress.phase == "preparing") {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
            } else {
                Text("${progress.analysed} / ${progress.total} morceaux analysés · ${progress.added} ISRC ajoutés",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (progress.phase != "completed" && progress.total > 0) LinearProgressIndicator(
                    progress = { progress.analysed.toFloat() / progress.total },
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
            }
            if (details) Text(when (progress.phase) {
                "completed" -> "Certains morceaux peuvent rester sans ISRC. Vos morceaux et versions sont conservés." +
                    if (progress.review > 0) " ${progress.review} rapprochements restent à vérifier." else ""
                "waiting_network" -> "Reprise automatique lorsque votre connexion et vos réglages le permettent."
                "waiting_provider" -> "Reprise automatique au prochain passage. Vous pouvez continuer à écouter."
                else -> "Le traitement avance par petits lots et reprend après interruption. Vous pouvez continuer à écouter."
            }, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (progress.localReview && progress.review > 0) TextButton(onClick = onReview) { Text("Vérifier (${progress.review})") }
                TextButton(onClick = { details = !details }) { Text(if (details) "Réduire" else "Détails") }
                if (progress.phase == "waiting_network") TextButton(onClick = onSettings) { Text("Paramètres") }
                if (progress.phase == "completed") TextButton(onClick = { dismissed = true }) { Text("Fermer") }
            }
        }
    }
}
