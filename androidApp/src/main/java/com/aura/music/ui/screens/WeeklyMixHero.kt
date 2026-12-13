package com.aura.music.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ListAlt
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aura.music.data.network.WeeklyMixData
import com.aura.music.ui.components.rememberShimmerBrush
import com.aura.music.ui.components.shimmer
import com.aura.music.ui.theme.*

/** Presentation only: acquisition and playback remain owned by WeeklyMixSection. */
@Composable
internal fun WeeklyMixHero(
    data: WeeklyMixData?, connected: Boolean, error: String?, busy: Boolean,
    onOpen: () -> Unit, onRenew: () -> Unit, onRetry: () -> Unit,
    onPlay: (Boolean) -> Unit, onProcedure: () -> Unit,
    title: String? = null,
    playEnabled: Boolean = true, availability: String? = null,
) {
    val ready = connected && mixReady(data)
    val failed = data?.status == "failed"
    val preparing = connected && data?.status in setOf("pending", "preparing")
    val loading = connected && data == null && error == null
    val openLabel = title?.let { "Ouvrir $it" } ?: "Ouvrir mon mix"
    if (loading) {
        WeeklyMixLoadingSkeleton()
        return
    }
    val covers = remember(data?.tracks) {
        data?.tracks.orEmpty().mapNotNull { it.coverUri?.takeIf(String::isNotBlank) }.distinct().take(4)
    }
    var menu by remember(ready, connected) { mutableStateOf(false) }
    Surface(Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        shape = RoundedCornerShape(16.dp), color = DarkGraphite, contentColor = TextPrimary) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)
                    .clickable(enabled = connected && data != null && !busy, onClickLabel = openLabel, onClick = onOpen)
                    .semantics { if (connected && data != null) contentDescription = openLabel },
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DiscoveryIndicator()
                    Text(title ?: when {
                        !connected -> "Ton mix t’attend"
                        ready -> "Ton mix\nde la semaine"
                        failed -> "Ton mix\nest en pause"
                        preparing -> "Ton mix\nprend forme"
                        else -> "Ton mix\nde la semaine"
                    }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(when {
                        !connected -> "Connecte-toi pour le découvrir"
                        ready -> "30 titres · Chaque lundi"
                        preparing -> "30 titres pour toi"
                        data?.status == "uninitialized" -> "Aucun mix disponible"
                        else -> "Mix indisponible"
                    },
                        style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
                // Flexible art width preserves readable copy at larger system font scales.
                BoxWithConstraints(Modifier.weight(.85f)) {
                    val size = maxWidth.coerceAtMost(132.dp)
                    if (ready && covers.isNotEmpty()) {
                        PlaylistMosaicCover(Modifier.size(size).clickable(enabled = !busy, onClickLabel = openLabel, onClick = onOpen),
                            previewCovers = covers)
                    } else Box(Modifier.size(size).clip(RoundedCornerShape(12.dp)).background(ElevatedGraphite),
                        contentAlignment = Alignment.Center) {
                        Image(painterResource(com.aura.music.R.drawable.aura_logo_trimmed), null,
                            Modifier.fillMaxWidth(.65f).padding(8.dp))
                    }
                }
            }
            availability?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = TextSecondary) }
            if (ready) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilledIconButton(onClick = { onPlay(false) }, enabled = !busy && playEnabled,
                        modifier = Modifier.size(52.dp), shape = CircleShape,
                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = BlazeOrange, contentColor = TextOnAccent)) {
                        Icon(Icons.Rounded.PlayArrow, "Écouter le mix", Modifier.size(28.dp))
                    }
                    TextButton(onClick = { onPlay(true) }, enabled = !busy && playEnabled,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Icon(Icons.Rounded.Shuffle, null, Modifier.size(18.dp), tint = if (playEnabled && !busy) BlazeOrange else TextSecondary)
                        Spacer(Modifier.width(8.dp))
                        Text("Avec mes favoris", color = if (playEnabled && !busy) TextPrimary else TextSecondary, style = MaterialTheme.typography.labelLarge)
                    }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreHoriz, "Options du mix", tint = TextSecondary) }
                        DropdownMenu(menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("Voir la préparation") }, onClick = { menu = false; onProcedure() },
                                leadingIcon = { Icon(Icons.Rounded.ListAlt, null) })
                            DropdownMenuItem(text = { Text("Renouveler le mix") }, enabled = !busy,
                                onClick = { menu = false; onRenew() }, leadingIcon = { Icon(Icons.Rounded.Refresh, null) })
                        }
                    }
                }
            }
            if (preparing) {
                val count = (data?.readyCount ?: 0).coerceIn(0, 30)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(if (data?.status == "pending") "Préparation en attente" else "Préparation en cours",
                        style = MaterialTheme.typography.bodySmall)
                    Text("$count / 30", style = MaterialTheme.typography.labelMedium)
                }
                LinearProgressIndicator(progress = { count / 30f }, color = BlazeOrange, trackColor = ElevatedGraphite,
                    modifier = Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Tu peux quitter l’app.", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                    IconButton(onClick = onProcedure) {
                        Icon(Icons.Rounded.ListAlt, "Voir la préparation du mix", tint = TextSecondary)
                    }
                }
            }
            if (failed && connected) Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onRenew, enabled = !busy, modifier = Modifier.weight(1f)) { Text("Renouveler le mix") }
                IconButton(onClick = onProcedure) { Icon(Icons.Rounded.ListAlt, "Voir la préparation du mix") }
            }
            data?.message?.takeIf { !ready && it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
            error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                if (connected) TextButton(onClick = onRetry, enabled = !busy) { Text("Réessayer") }
            }
        }
    }
}

@Composable
private fun WeeklyMixLoadingSkeleton() {
    val brush = rememberShimmerBrush()
    Surface(Modifier.fillMaxWidth().padding(horizontal = 20.dp)
        .clearAndSetSemantics { contentDescription = "Chargement du mix" },
        shape = RoundedCornerShape(16.dp), color = DarkGraphite) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(20.dp).shimmer(brush, RoundedCornerShape(4.dp)))
                    Box(Modifier.fillMaxWidth(.7f).height(22.dp).shimmer(brush, RoundedCornerShape(4.dp)))
                    Box(Modifier.fillMaxWidth().height(22.dp).shimmer(brush, RoundedCornerShape(4.dp)))
                    Box(Modifier.fillMaxWidth(.8f).height(12.dp).shimmer(brush, RoundedCornerShape(4.dp)))
                }
                BoxWithConstraints(Modifier.weight(.85f)) {
                    Box(Modifier.size(maxWidth.coerceAtMost(132.dp)).shimmer(brush, RoundedCornerShape(12.dp)))
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Box(Modifier.size(52.dp).shimmer(brush, CircleShape))
                Box(Modifier.weight(1f).height(16.dp).shimmer(brush, RoundedCornerShape(4.dp)))
                Box(Modifier.size(32.dp).shimmer(brush, CircleShape))
            }
        }
    }
}
