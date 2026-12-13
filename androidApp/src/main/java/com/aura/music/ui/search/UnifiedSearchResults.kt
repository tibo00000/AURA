package com.aura.music.ui.search

import com.aura.music.data.local.TrackListRow
import com.aura.music.data.network.TrackSummary
import com.aura.music.data.repository.HybridSearchResult
import com.aura.music.domain.identity.normalizeIsrc
import com.aura.music.domain.search.SearchNormalizer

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
    val ranker = SearchDisplayRanker(result.query)
    fun <T> ranked(rows: List<T>, score: (T) -> Int): List<T> =
        rows.map { score(it) to it }.sortedByDescending { it.first }.map { it.second }
    fun browse(a: List<SearchBrowseEntry>, b: List<SearchBrowseEntry>) =
        ranked(interleave(a.distinctBy { it.id }, b.filter { remote -> a.none { it.id == remote.id } }.distinctBy { it.id })) {
            ranker.score(it.title, it.subtitle)
        }
    return UnifiedSearchResults(
        tracks = ranked(interleave(local.map { SearchTrackEntry.Library(it) }, online.map { SearchTrackEntry.Online(it) })) {
            entry -> when (entry) {
                is SearchTrackEntry.Library -> ranker.score(entry.track.title, entry.track.artistName, entry.track.albumTitle)
                is SearchTrackEntry.Online -> ranker.score(entry.track.title, entry.track.displayArtistName, entry.track.displayAlbumTitle)
            } },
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

/** Small bounded display ranking. Provider/local relevance order breaks ties;
 * no fuzzy matrix, identity matching, persistence or network work happens here. */
private class SearchDisplayRanker(query: String) {
    private val normalized = SearchNormalizer.normalize(query)
    private val tokens = SearchNormalizer.tokenize(query)

    fun score(primary: String?, vararg secondary: String?): Int {
        if (normalized.isEmpty()) return 0
        val name = SearchNormalizer.normalize(primary)
        val words = (listOf(primary) + secondary).flatMap(SearchNormalizer::tokenize)
        val matched = tokens.count { queryToken -> words.any { it.startsWith(queryToken) } }
        val tier = when {
            name == normalized -> 5
            name.startsWith(normalized) -> 4
            " $name ".contains(" $normalized ") -> 3
            tokens.isNotEmpty() && matched == tokens.size -> 2
            matched > 0 -> 1
            else -> 0
        }
        return tier * 1000 + if (tokens.isEmpty()) 0 else matched * 100 / tokens.size
    }
}
