package com.aura.music.ui.screens

import com.aura.music.data.local.PlaylistTrackRow
import java.text.Collator
import java.time.Instant
import java.util.Locale

internal enum class PlaylistSort(val label: String) {
    PlaylistOrder("Ordre de la playlist"), Newest("Plus récents"), Artist("Artiste"),
}

internal fun sortedPlaylistTracks(
    rows: List<PlaylistTrackRow>, sort: PlaylistSort, sourceDates: Map<String, String>,
): List<PlaylistTrackRow> {
    val stableOrder = compareBy<PlaylistTrackRow> { it.position }.thenBy { it.playlistItemId }
    val comparator = when (sort) {
        PlaylistSort.PlaylistOrder -> stableOrder
        PlaylistSort.Newest -> compareByDescending<PlaylistTrackRow> {
            sourceDates[it.playlistItemId]?.let { value -> runCatching { Instant.parse(value).toEpochMilli() }.getOrNull() } ?: it.addedAt
        }.then(stableOrder)
        PlaylistSort.Artist -> {
            val collator = Collator.getInstance(Locale.FRENCH).apply { strength = Collator.PRIMARY }
            Comparator<PlaylistTrackRow> { a, b ->
                collator.compare(a.primaryArtistName ?: a.artistName, b.primaryArtistName ?: b.artistName)
                    .takeIf { it != 0 } ?: collator.compare(a.title, b.title)
            }.then(stableOrder)
        }
    }
    return rows.sortedWith(comparator)
}
