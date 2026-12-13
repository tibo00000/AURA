package com.aura.music.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.aura.music.data.download.AlbumCloudProgress
import com.aura.music.ui.components.AuraCloudIcons
import com.aura.music.ui.theme.*

@Composable
internal fun AlbumActionBar(canPlay: Boolean, canDownload: Boolean, progress: AlbumCloudProgress,
    onPlay: () -> Unit, onShuffle: () -> Unit, onDownload: () -> Unit, onResolve: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconButton(onClick = onPlay, enabled = canPlay,
                modifier = Modifier.size(56.dp).background(BlazeOrange, CircleShape)) {
                Icon(Icons.Rounded.PlayArrow, "Lire l’album", tint = TextOnAccent, modifier = Modifier.size(30.dp))
            }
            IconButton(onClick = onShuffle, enabled = canPlay,
                modifier = Modifier.size(48.dp).background(DarkGraphite, CircleShape)) {
                Icon(Icons.Rounded.Shuffle, "Lecture aléatoire", tint = TextPrimary)
            }
            Spacer(Modifier.weight(1f))
            if (progress.ready > 0 || progress.preparing || progress.failed || progress.resolutionJobId != null) {
                Text("${progress.ready}/${progress.total}", color = TextSecondary,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.semantics { contentDescription = "${progress.ready} titres sur ${progress.total} disponibles dans le cloud" })
            }
            val label = when {
                progress.complete -> "Album disponible dans le cloud AURA"
                progress.preparing -> "Préparation de l’album en cours"
                progress.resolutionJobId != null -> "Choisir la version audio manquante"
                progress.failed -> "Réessayer les titres manquants"
                !progress.completeList -> "Liste complète de l’album indisponible"
                else -> "Télécharger tout l’album dans le cloud AURA"
            }
            IconButton(onClick = {
                progress.resolutionJobId?.let(onResolve) ?: onDownload()
            }, enabled = canDownload && !progress.preparing && !progress.complete,
                modifier = Modifier.size(48.dp).background(DarkGraphite, CircleShape).semantics { contentDescription = label }) {
                if (progress.preparing) CircularProgressIndicator(Modifier.size(24.dp), color = BlazeOrange, strokeWidth = 2.dp)
                else Icon(when {
                    progress.complete -> AuraCloudIcons.CloudDone
                    progress.resolutionJobId != null -> Icons.Rounded.ErrorOutline
                    progress.failed -> Icons.Rounded.Refresh
                    else -> AuraCloudIcons.CloudDownload
                }, contentDescription = null, tint = if (progress.complete) BlazeOrange else TextPrimary)
            }
        }
        if (!progress.complete && !progress.preparing && (progress.failed || progress.resolutionJobId != null)) {
            Text(if (progress.resolutionJobId != null) "Une version à choisir" else "Des titres à reprendre",
                style = MaterialTheme.typography.bodySmall, color = TextSecondary,
                modifier = Modifier.align(Alignment.End).padding(top = 6.dp))
        }
    }
}
