package com.aura.music.data.playlist

import com.aura.music.data.local.PlaylistTrackRow
import com.aura.music.data.local.TrackListRow
import com.aura.music.data.network.PlaylistTrackMetadata
import com.aura.music.domain.search.SearchNormalizer
import java.util.Base64
import com.aura.music.domain.identity.*

/** Catalogue proof only. Metadata similarity is reserved for explicit suggestions. */
internal data class PlaylistRecordingIdentity(val provider: String, val id: String) {
    val canonicalId: String get() = "trk_" + Base64.getUrlEncoder().withoutPadding()
        .encodeToString("v1:track:$provider:$id".toByteArray(Charsets.UTF_8))

    fun aliases(): Set<String> = setOf(canonicalId, "$provider:$id", "track:$provider:$id", "trk_${provider}_$id") +
        if (provider == "deezer") setOf(id) else emptySet()

    companion object {
        private val spotifyId = Regex("[A-Za-z0-9]{22}")
        private val deezerId = Regex("[1-9][0-9]{0,19}")
        private val prefixes = listOf("spotify:" to "spotify", "track:spotify:" to "spotify", "trk_spotify_" to "spotify",
            "deezer:" to "deezer", "track:deezer:" to "deezer", "trk_deezer_" to "deezer")
        fun from(provider: String?, id: String?): PlaylistRecordingIdentity? = when {
            provider == "spotify" && id?.matches(spotifyId) == true -> PlaylistRecordingIdentity(provider, id)
            provider == "deezer" && id?.matches(deezerId) == true -> PlaylistRecordingIdentity(provider, id)
            else -> null
        }

        fun parse(trackId: String): PlaylistRecordingIdentity? {
            for ((prefix, provider) in prefixes) {
                if (trackId.startsWith(prefix)) return from(provider, trackId.removePrefix(prefix))
            }
            val decoded = if (trackId.startsWith("trk_djE6dHJhY2s6")) runCatching {
                String(Base64.getUrlDecoder().decode(trackId.removePrefix("trk_")), Charsets.UTF_8)
            }.getOrNull() else null
            if (decoded?.startsWith("v1:track:") == true) {
                val parts = decoded.removePrefix("v1:track:").split(':')
                return if (parts.size == 2) from(parts[0], parts[1]) else null
            }
            return if (trackId.firstOrNull()?.isDigit() == true) from("deezer", trackId) else null
        }
    }
}

internal fun PlaylistTrackMetadata.recordingIdentity() = PlaylistRecordingIdentity.from(provider, providerId)

private val featuringTitle = Regex("\\s*[\\(\\[]\\s*(?:feat|ft)\\.?\\s+[^)\\]]*[\\)\\]]|\\s+(?:feat|ft)\\.?\\s+.*$", RegexOption.IGNORE_CASE)
private val artistSeparator = Regex(",\\s*|\\s+&\\s+|\\s+feat\\.?\\s+|\\s+ft\\.?\\s+|\\s+vs\\.?\\s+|\\s+x\\s+", RegexOption.IGNORE_CASE)

/** A proposal key only: featuring labels differ between libraries and providers. */
internal fun metadataMatchKey(title: String, artist: String): Pair<String, String>? {
    val normalizedTitle = SearchNormalizer.normalize(featuringTitle.replace(title, ""))
    val normalizedArtist = SearchNormalizer.normalize(artistSeparator.split(artist, limit = 2).first())
    return if (normalizedTitle.isBlank() || normalizedArtist.isBlank()) null else normalizedTitle to normalizedArtist
}

/** Proposals only. Occurrence sourceIsrc describes the target, not its selected audio. */
private fun refs(id: String?) = id?.let { listOf(PlaylistRecordingIdentity.parse(it)?.canonicalId ?: it) }.orEmpty()
private fun proposalKey(title: String, artist: String) = metadataMatchKey(title, artist)?.toString()
private fun playlistIndex(rows: List<PlaylistTrackRow>) = MusicalCandidateIndex(rows,
    { it.sourceIsrc }, { refs(it.trackId) }, { proposalKey(it.title, it.artistName) })
private fun libraryIndex(rows: List<TrackListRow>) = MusicalCandidateIndex(rows.distinctBy { it.id },
    { it.isrc }, { refs(it.id) }, { proposalKey(it.title, it.artistName) })
private fun PlaylistTrackMetadata.proposalKey() = proposalKey(title, artist)
private fun PlaylistTrackMetadata.proposalIdentity() = normalizeIsrc(isrc) ?: proposalKey()

internal fun suggestedPlaylistLinks(uncertain: List<PlaylistTrackMetadata>, rows: List<PlaylistTrackRow>): Map<String, String> {
    val index = playlistIndex(rows)
    val counts = uncertain.groupingBy { it.proposalIdentity() }.eachCount()
    return uncertain.mapNotNull { source ->
        if (counts[source.proposalIdentity()] != 1) return@mapNotNull null
        val result = index.resolve(source.isrc, refs(source.trackId), source.proposalKey())
        val row = result.selected?.takeIf { result.candidates.size == 1 } ?: return@mapNotNull null
        source.trackId?.let { it to row.playlistItemId }
    }.let { proposals ->
        val destinations = proposals.groupingBy { it.second }.eachCount()
        proposals.filter { destinations[it.second] == 1 }.toMap()
    }
}

internal fun suggestedLibraryTracks(uncertain: List<PlaylistTrackMetadata>, library: List<TrackListRow>, rows: List<PlaylistTrackRow>): Map<String, TrackListRow> {
    val existing = playlistIndex(rows)
    val index = libraryIndex(library)
    val counts = uncertain.groupingBy { it.proposalIdentity() }.eachCount()
    return uncertain.mapNotNull { source ->
        if (counts[source.proposalIdentity()] != 1) return@mapNotNull null
        if (existing.resolve(source.isrc, refs(source.trackId), source.proposalKey()).candidates.isNotEmpty()) return@mapNotNull null
        val result = index.resolve(source.isrc, refs(source.trackId), source.proposalKey())
        val row = result.selected?.takeIf { result.candidates.size == 1 } ?: return@mapNotNull null
        source.trackId?.let { it to row }
    }.let { proposals ->
        val destinations = proposals.groupingBy { it.second }.eachCount()
        proposals.filter { destinations[it.second] == 1 }.toMap()
    }
}

internal data class PlaylistMatchCandidates(val playlist: List<PlaylistTrackRow> = emptyList(), val library: List<TrackListRow> = emptyList())

/** A contradictory provider reference is visible for explicit review, never selected automatically. */
internal fun playlistMatchCandidates(source: PlaylistTrackMetadata, rows: List<PlaylistTrackRow>, library: List<TrackListRow>): PlaylistMatchCandidates {
    val existingIds = rows.mapTo(hashSetOf()) { it.trackId }
    return PlaylistMatchCandidates(
        playlistIndex(rows).resolve(source.isrc, refs(source.trackId), source.proposalKey()).candidates,
        libraryIndex(library.filter { it.id !in existingIds }).resolve(source.isrc, refs(source.trackId), source.proposalKey())
            .candidates.sortedBy { it.contentUri.isNullOrBlank() },
    )
}
