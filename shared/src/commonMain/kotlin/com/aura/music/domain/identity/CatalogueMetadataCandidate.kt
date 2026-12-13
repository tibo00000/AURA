package com.aura.music.domain.identity

import com.aura.music.data.network.TrackSummary
import com.aura.music.domain.search.SearchNormalizer

/** Artwork belongs to an edition: recording equality alone cannot pick another album's cover. */
fun catalogueMetadataCandidate(
    candidates: List<TrackSummary>, targetId: String, isrc: String?, title: String,
    artist: String?, album: String?, sameReference: (String, String) -> Boolean = { a, b -> a == b },
): TrackSummary? {
    val t = SearchNormalizer.normalize(title)
    val a = SearchNormalizer.normalize(artist.orEmpty())
    val albumKey = SearchNormalizer.normalize(album.orEmpty())
    val referenced = candidates.filter { sameReference(it.id, targetId) }
    if (referenced.isNotEmpty()) return selectMusicalCandidates(referenced, isrc, { it.isrc }, sameReference = true).selected
    val compatible = candidates.filter {
        compareMusicalIdentity(isrc, it.isrc, legacyMatch = t.isNotBlank() && a.isNotBlank() &&
            t == SearchNormalizer.normalize(it.title) && a == SearchNormalizer.normalize(it.displayArtistName)).matches
    }
    val edition = if (albumKey.isNotBlank()) compatible.filter {
        SearchNormalizer.normalize(it.displayAlbumTitle.orEmpty()) == albumKey
    } else compatible
    return edition.singleOrNull()
}
