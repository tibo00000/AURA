package com.aura.music.desktop.utils

import com.aura.music.data.local.TrackListRow
import com.aura.music.data.network.TrackSummary
import com.aura.music.domain.search.SearchNormalizer
import com.aura.music.domain.identity.*
import java.util.Base64
import java.util.Collections
import java.util.LinkedHashMap

object DesktopTrackMatcher {
    private val idCache: MutableMap<String, String> = Collections.synchronizedMap(
        object : LinkedHashMap<String, String>(256, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) =
                size > 2000
        }
    )

    fun extractDeezerId(id: String?): String? {
        if (id.isNullOrBlank()) return null
        val cached = idCache[id]
        if (cached != null) return if (cached.isEmpty()) null else cached

        val resolved = computeDeezerId(id)
        idCache[id] = resolved ?: ""
        return resolved
    }

    private fun computeDeezerId(id: String): String? {
        if (id.startsWith("trk_")) {
            return try {
                val token = id.removePrefix("trk_")
                val padding = when (token.length % 4) {
                    2 -> "=="
                    3 -> "="
                    else -> ""
                }
                val paddedToken = token + padding
                val bytes = Base64.getUrlDecoder().decode(paddedToken)
                val decoded = String(bytes, Charsets.UTF_8)
                val parts = decoded.split(":")
                if (parts.size >= 4 && parts[2].equals("deezer", ignoreCase = true)) parts[3].trim() else null
            } catch (e: Exception) {
                null
            }
        } else if (id.startsWith("deezer:", ignoreCase = true)) {
            return id.substringAfter(":").trim()
        } else if (id.all { it.isDigit() }) {
            return id.trim()
        }
        return null
    }

    fun isDeezerTrackMatch(trackIdA: String?, trackIdB: String?): Boolean {
        if (trackIdA.isNullOrBlank() || trackIdB.isNullOrBlank()) return false
        if (trackIdA == trackIdB) return true
        val deezerIdA = extractDeezerId(trackIdA)
        val deezerIdB = extractDeezerId(trackIdB)
        return deezerIdA != null && deezerIdB != null && deezerIdA == deezerIdB
    }

    fun isTrackMatch(local: TrackListRow, online: TrackSummary): Boolean {
        return compareMusicalIdentity(local.isrc, online.isrc,
            sameReference = isDeezerTrackMatch(local.id, online.id),
            legacyMatch = key(local.title, local.artistName) == key(online.title, online.displayArtistName) &&
                key(local.title, local.artistName) != null).matches
    }

    private fun refs(id: String) = listOf(id) + listOfNotNull(extractDeezerId(id)?.let { "deezer:$it" })
    private fun key(title: String, artist: String): String? {
        val t = SearchNormalizer.normalize(title)
        val a = SearchNormalizer.normalize(artist)
        return if (t.isBlank() || a.isBlank()) null else "$t\u0000$a"
    }

    fun index(allTracks: List<TrackListRow>) = MusicalCandidateIndex(allTracks, { it.isrc }, { refs(it.id) }, { key(it.title, it.artistName) })
    fun resolve(index: MusicalCandidateIndex<TrackListRow>, online: TrackSummary) =
        index.resolve(online.isrc, refs(online.id), key(online.title, online.displayArtistName))

    fun findMatchingLocalTrack(allTracks: List<TrackListRow>, online: TrackSummary): TrackListRow? = resolve(index(allTracks), online).selected

    fun hasLocalMatch(online: TrackSummary, allTracks: List<TrackListRow>): Boolean {
        return findMatchingLocalTrack(allTracks, online) != null
    }
}
