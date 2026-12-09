package com.aura.music.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.aura.music.data.local.TrackListRow
import com.aura.music.data.network.TrackSummary
import com.aura.music.ui.search.SearchBrowseEntry
import com.aura.music.ui.search.SearchTrackEntry
import com.aura.music.ui.search.UnifiedSearchResults
import com.aura.music.ui.theme.DarkGraphite
import com.aura.music.ui.theme.TextSecondary

internal fun LazyListScope.unifiedSearchContent(
    result: UnifiedSearchResults,
    showAll: Boolean,
    onShowAll: () -> Unit,
    artistsFirst: Boolean,
    onOpenArtist: (String) -> Unit,
    onOpenAlbum: (String) -> Unit,
    libraryTrackContent: @Composable (TrackListRow) -> Unit,
    onlineTrackContent: @Composable (TrackSummary) -> Unit,
    albumsFirst: Boolean = false,
) {
    if (result.isEmpty) {
        item(key = "search:empty") {
            EmptyStateSurface("Aucun résultat", "Essaie un autre titre ou artiste", Modifier.padding(horizontal = 16.dp))
        }
        return
    }
    fun LazyListScope.browseRows(kind: String, label: String, rows: List<SearchBrowseEntry>, onOpen: (String) -> Unit) {
        if (rows.isEmpty()) return
        item(key = "search:$kind:heading") { SearchSectionHeading(label) }
        items(if (showAll) rows else rows.take(3), key = { "search:$kind:${it.id}" }) { row ->
            SearchBrowseRow(row, kind == "artists", onOpen)
        }
    }
    if (artistsFirst) browseRows("artists", "Artistes", result.artists, onOpenArtist)
    if (albumsFirst) browseRows("albums", "Albums", result.albums, onOpenAlbum)
    if (result.tracks.isNotEmpty()) {
        item(key = "search:tracks:heading") { SearchSectionHeading("Titres") }
        items(if (showAll) result.tracks else result.tracks.take(10), key = { "search:track:${it.key}" }) { entry ->
            Box(Modifier.padding(horizontal = 16.dp)) {
                when (entry) {
                    is SearchTrackEntry.Library -> libraryTrackContent(entry.track)
                    is SearchTrackEntry.Online -> onlineTrackContent(entry.track)
                }
            }
        }
    }
    if (!artistsFirst) browseRows("artists", "Artistes", result.artists, onOpenArtist)
    if (!albumsFirst) browseRows("albums", "Albums", result.albums, onOpenAlbum)
    if (!showAll && (result.tracks.size > 10 || result.artists.size > 3 || result.albums.size > 3)) {
        item(key = "search:show-all") { TextButton(onClick = onShowAll, modifier = Modifier.fillMaxWidth()) { Text("Voir tous les résultats") } }
    }
}

@Composable private fun SearchSectionHeading(label: String) {
    Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp))
}

@Composable internal fun SearchBrowseRow(row: SearchBrowseEntry, artist: Boolean, onOpen: (String) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onOpen(row.id) }.padding(horizontal = 24.dp, vertical = 4.dp).heightIn(min = 60.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(52.dp).clip(if (artist) CircleShape else RoundedCornerShape(8.dp)).background(DarkGraphite), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.MusicNote, null, tint = TextSecondary)
            AsyncImage(row.image, null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(row.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(row.subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = TextSecondary, modifier = Modifier.size(20.dp))
    }
}
