package com.aura.music.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.aura.music.ui.theme.BlazeOrange
import com.aura.music.ui.theme.ElevatedGraphite
import com.aura.music.ui.theme.TextSecondary
import kotlin.math.roundToInt

/** Displays only progress actually supplied by the acquisition job. */
@Composable
internal fun DownloadJobProgress(progressPercent: Float?, modifier: Modifier = Modifier) {
    val percent = progressPercent?.takeIf { it.isFinite() && it > 0f }?.coerceAtMost(100f)
    val animated by animateFloatAsState((percent ?: 0f) / 100f, tween(250), label = "download-progress")
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(if (percent == null) "Préparation…" else "En cours",
                style = MaterialTheme.typography.labelMedium, color = TextSecondary)
            if (percent != null) Text("${percent.roundToInt()} %", color = BlazeOrange,
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"))
        }
        if (percent == null) LinearProgressIndicator(
            modifier = Modifier.fillMaxWidth().height(6.dp), color = BlazeOrange, trackColor = ElevatedGraphite,
        ) else LinearProgressIndicator(
            progress = { animated }, modifier = Modifier.fillMaxWidth().height(6.dp),
            color = BlazeOrange, trackColor = ElevatedGraphite,
        )
    }
}
