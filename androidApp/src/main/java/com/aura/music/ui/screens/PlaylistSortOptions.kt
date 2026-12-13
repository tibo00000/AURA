package com.aura.music.ui.screens

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.aura.music.ui.theme.BlazeOrange
import com.aura.music.ui.theme.TextSecondary

@Composable
internal fun PlaylistSortOptions(selected: PlaylistSort, onSelect: (PlaylistSort) -> Unit, onBack: () -> Unit) {
    DropdownMenuItem(text = { Text("Retour") }, onClick = onBack,
        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.ArrowBack, null) })
    PlaylistSort.entries.forEach { sort ->
        DropdownMenuItem(text = { Text(sort.label) }, onClick = { onSelect(sort) },
            trailingIcon = if (selected == sort) {{ Icon(Icons.Rounded.Check, "Tri sélectionné", tint = BlazeOrange) }} else null)
    }
    Text("Plus récents : date d’ajout à la source si disponible, sinon à Aura.",
        style = MaterialTheme.typography.bodySmall, color = TextSecondary,
        modifier = Modifier.widthIn(max = 280.dp).padding(horizontal = 16.dp, vertical = 8.dp))
}
