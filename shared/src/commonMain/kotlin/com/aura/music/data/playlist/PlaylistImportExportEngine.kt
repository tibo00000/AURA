package com.aura.music.data.playlist

import com.aura.music.data.local.TrackListRow
import com.aura.music.domain.search.SearchNormalizer
import com.aura.music.domain.identity.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class ExportedPlaylistJson(
    val version: Int = 1,
    val name: String,
    val tracks: List<ExportedTrackJson>
)

@Serializable
data class ExportedTrackJson(
    val title: String,
    val artist: String,
    val album: String? = null,
    val durationMs: Long? = null,
    @Serializable(with = com.aura.music.data.network.IsrcSerializer::class) val isrc: String? = null
)

data class ParsedPlaylistItem(
    val rawTitle: String,
    val rawArtist: String?,
    val durationSeconds: Int?,
    val isrc: String? = null,
    val album: String? = null,
)

data class ImportAnalysisResult(
    val playlistName: String,
    val totalEntries: Int,
    val matchedTracks: List<TrackListRow>,
    val unmatchedEntries: List<ParsedPlaylistItem>
)

/**
 * Moteur pur Kotlin Multiplatform pour le parsing, l'export et la réconciliation
 * de fichiers de playlists (.m3u, .m3u8, .json).
 */
object PlaylistImportExportEngine {

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

    // =======================================================================
    // PARSING M3U / M3U8
    // =======================================================================

    fun parseM3u(content: String, defaultName: String = "Playlist importée"): List<ParsedPlaylistItem> {
        val cleanContent = content.removePrefix("\uFEFF") // Supprime UTF-8 BOM
        val lines = cleanContent.lines().map { it.trim() }.filter { it.isNotBlank() }

        val items = mutableListOf<ParsedPlaylistItem>()
        var currentDuration: Int? = null
        var currentTitle: String? = null
        var currentArtist: String? = null

        for (line in lines) {
            if (line.startsWith("#EXTINF:", ignoreCase = true)) {
                val info = line.substring(8).trim()
                val commaIndex = info.indexOf(',')
                if (commaIndex != -1) {
                    val durationStr = info.substring(0, commaIndex).trim()
                    currentDuration = durationStr.toIntOrNull()
                    val titleArtistPart = info.substring(commaIndex + 1).trim()
                    if (titleArtistPart.contains(" - ")) {
                        val parts = titleArtistPart.split(" - ", limit = 2)
                        currentArtist = parts[0].trim()
                        currentTitle = parts[1].trim()
                    } else {
                        currentTitle = titleArtistPart
                        currentArtist = null
                    }
                }
            } else if (!line.startsWith("#")) {
                // Ligne de chemin ou fichier
                val title = currentTitle ?: extractTitleFromPath(line)
                items.add(
                    ParsedPlaylistItem(
                        rawTitle = title,
                        rawArtist = currentArtist,
                        durationSeconds = currentDuration
                    )
                )
                currentDuration = null
                currentTitle = null
                currentArtist = null
            }
        }
        return items
    }

    private fun extractTitleFromPath(path: String): String {
        val clean = path.replace('\\', '/')
        val filename = clean.substringAfterLast('/')
        return filename.substringBeforeLast('.')
    }

    // =======================================================================
    // PARSING JSON
    // =======================================================================

    fun parseJson(content: String): ExportedPlaylistJson? {
        return try {
            json.decodeFromString<ExportedPlaylistJson>(content)
        } catch (e: Exception) {
            null
        }
    }

    // =======================================================================
    // RÉCONCILIATION AVEC LA BASE DE DONNÉES LOCALE (FUZZY MATCHING)
    // =======================================================================

    fun reconcile(
        playlistName: String,
        parsedItems: List<ParsedPlaylistItem>,
        allLocalTracks: List<TrackListRow>
    ): ImportAnalysisResult {
        val matchedTracks = mutableListOf<TrackListRow>()
        val unmatched = mutableListOf<ParsedPlaylistItem>()

        // Cache text once and generate substring candidates through bounded grams, not a library scan per entry.
        data class Candidate(val row: TrackListRow, val title: String, val artist: String)
        val normalized = allLocalTracks.map { Candidate(it, SearchNormalizer.normalize(it.title), SearchNormalizer.normalize(it.artistName)) }
        val grams = mutableMapOf<String, MutableList<Int>>()
        normalized.forEachIndexed { i, value ->
            if (value.title.isNotBlank()) value.title.windowed(minOf(3, value.title.length)).distinct().forEach {
                grams.getOrPut(it) { mutableListOf() }.add(i)
            }
        }
        val index = MusicalCandidateIndex(allLocalTracks, { it.isrc }, { emptyList() }, {
            SearchNormalizer.normalize(it.title)
        })
        for (item in parsedItems) {
            val title = SearchNormalizer.normalize(item.rawTitle)
            val artist = item.rawArtist?.let(SearchNormalizer::normalize)
            val strong = index.resolve(item.isrc)
            val resolution = if (strong.selected != null) strong else {
                val candidates = if (title.isBlank()) emptyList() else (1..minOf(3, title.length)).asSequence()
                    .flatMap { title.windowed(it).asSequence() }.flatMap { grams[it].orEmpty().asSequence() }
                    .distinct().map { normalized[it] }.filter {
                        (it.title.contains(title) || title.contains(it.title)) &&
                            (artist == null || artist == it.artist ||
                                (artist.isNotEmpty() && it.artist.isNotEmpty() &&
                                    (artist.contains(it.artist) || it.artist.contains(artist))))
                    }.map { it.row }.toList()
                selectMusicalCandidates(candidates, item.isrc, { it.isrc }, legacyMatch = true)
            }
            val match = resolution.selected
            if (match != null) matchedTracks.add(match) else unmatched.add(item)
        }

        return ImportAnalysisResult(
            playlistName = playlistName,
            totalEntries = parsedItems.size,
            matchedTracks = matchedTracks,
            unmatchedEntries = unmatched
        )
    }

    // =======================================================================
    // GÉNÉRATION D'EXPORT (.m3u8 & .json)
    // =======================================================================

    fun exportToM3u8(playlistName: String, tracks: List<TrackListRow>): String {
        val sb = StringBuilder()
        sb.appendLine("#EXTM3U")
        sb.appendLine("#PLAYLIST:$playlistName")
        sb.appendLine()

        for (track in tracks) {
            val durationSec = (track.durationMs ?: 0L) / 1000L
            sb.appendLine("#EXTINF:$durationSec,${track.artistName} - ${track.title}")
            sb.appendLine(track.contentUri ?: "${track.title}.mp3")
        }

        return sb.toString()
    }

    fun exportToJson(playlistName: String, tracks: List<TrackListRow>): String {
        val exportData = ExportedPlaylistJson(
            version = 1,
            name = playlistName,
            tracks = tracks.map {
                ExportedTrackJson(
                    title = it.title,
                    artist = it.artistName,
                    album = it.albumTitle,
                    durationMs = it.durationMs,
                    isrc = it.isrc,
                )
            }
        )
        return json.encodeToString(ExportedPlaylistJson.serializer(), exportData)
    }
}
