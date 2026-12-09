package com.aura.music.ui.search

import com.aura.music.data.local.TrackListRow
import com.aura.music.data.network.TrackSummary
import com.aura.music.data.repository.HybridSearchResult
import com.aura.music.domain.identity.normalizeIsrc

internal sealed interface SearchTrackEntry {
    val key: String
    data class Library(val track: TrackListRow) : SearchTrackEntry {
        override val key = "library:${track.id}"
    }
    data class Online(val track: TrackSummary) : SearchTrackEntry {
        override val key = "online:${track.id}"
    }
}

internal data class SearchBrowseEntry(
    val id: String, val title: String, val subtitle: String, val image: String?,
)

internal data class UnifiedSearchResults(
    val tracks: List<SearchTrackEntry>,
    val artists: List<SearchBrowseEntry>,
    val albums: List<SearchBrowseEntry>,
) {
    val isEmpty get() = tracks.isEmpty() && artists.isEmpty() && albums.isEmpty()
}

/** Display-only union: never writes metadata, aliases, library membership or audio links. */
internal fun unifySearchResults(result: HybridSearchResult): UnifiedSearchResults {
    val local = result.localTracks.distinctBy { it.id }
    val byId = local.associateBy { it.id }
    val byIsrc = local.mapNotNull { row -> normalizeIsrc(row.isrc)?.let { it to row } }.groupBy({ it.first }, { it.second })
    val online = result.onlineTracks.distinctBy { it.id }.filter { row ->
        val code = normalizeIsrc(row.isrc)
        val exact = byId[row.id]
        val conflict = exact != null && code != null && normalizeIsrc(exact.isrc)?.let { it != code } == true
        // A shared name is never enough. Ambiguous ISRC buckets remain visible.
        val represented = !conflict && (exact != null || (code != null && byIsrc[code]?.size == 1))
        !represented
    }
    fun <T> interleave(a: List<T>, b: List<T>): List<T> = buildList {
        repeat(maxOf(a.size, b.size)) { index ->
            a.getOrNull(index)?.let(::add)
            b.getOrNull(index)?.let(::add)
        }
    }
    fun browse(a: List<SearchBrowseEntry>, b: List<SearchBrowseEntry>) =
        interleave(a.distinctBy { it.id }, b.filter { remote -> a.none { it.id == remote.id } }.distinctBy { it.id })
    return UnifiedSearchResults(
        tracks = interleave(local.map { SearchTrackEntry.Library(it) }, online.map { SearchTrackEntry.Online(it) }),
        artists = browse(
            result.localArtists.map { SearchBrowseEntry(it.id, it.name, "Artiste · Bibliothèque", it.pictureUri) },
            result.onlineArtists.map { SearchBrowseEntry(it.id, it.name, "Artiste · En ligne", it.pictureUri) },
        ),
        albums = browse(
            result.localAlbums.map { SearchBrowseEntry(it.id, it.title, it.artistName ?: "Album", it.coverUri) },
            result.onlineAlbums.map { SearchBrowseEntry(it.id, it.title, it.primaryArtistName, it.coverUri) },
        ),
    )
}
