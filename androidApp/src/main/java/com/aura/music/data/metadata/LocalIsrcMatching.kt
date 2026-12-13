package com.aura.music.data.metadata

import com.aura.music.data.local.TrackEntity
import com.aura.music.data.network.MetadataResolveResultDto
import com.aura.music.data.network.TrackSummary
import com.aura.music.domain.identity.normalizeIsrc
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

/** Deliberately stricter than search ranking. Version qualifiers and punctuation stay intact. */
internal object LocalIsrcMatching {
    private val accents = Regex("\\p{M}+")
    private val spaces = Regex("\\s+")
    private val unknown = setOf("unknown", "unknown artist", "unknown album", "artiste inconnu", "album inconnu", "sans titre", "<unknown>")
    private fun label(value: String?) = Normalizer.normalize(value.orEmpty(), Normalizer.Form.NFKD)
        .replace(accents, "").lowercase(Locale.ROOT).trim().replace(spaces, " ")
    private fun usable(value: String?) = label(value).let {
        it.isNotBlank() && it !in unknown
    }
    private fun matches(target: TrackEntity, title: String?, artist: String?, album: String?, duration: Long?): Boolean =
        usable(target.title) && usable(target.displayArtistName) && usable(target.displayAlbumTitle) &&
        label(target.title) == label(title) && label(target.displayArtistName) == label(artist) &&
        label(target.displayAlbumTitle) == label(album) &&
        (target.durationMs ?: 0) > 0 && (duration ?: 0) > 0 && abs(target.durationMs!! - duration!!) <= 1_500

    fun uniqueCandidate(target: TrackEntity, rows: List<TrackSummary>): TrackSummary? {
        // A capped response does not establish uniqueness, even if only one returned row matches.
        if (rows.size >= 25) return null
        return rows.filter { matches(target, it.title, it.displayArtistName, it.displayAlbumTitle, it.durationMs?.toLong()) }
            .distinctBy { it.id }.singleOrNull()
    }

    fun confirmed(target: TrackEntity, detail: MetadataResolveResultDto): Boolean =
        detail.status == "resolved" && normalizeIsrc(detail.isrc) != null &&
            matches(target, detail.title, detail.artists.joinToString(", ") { it.name }, detail.albumTitle, detail.durationMs)
}
