package com.aura.music.data.playlist

import com.aura.music.data.network.PlaylistTrackMetadata
import com.aura.music.domain.identity.normalizeIsrc
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.coroutineContext

internal class PlaylistSourceReadException(message: String, val retryable: Boolean = true) : IOException(message)

internal class PlaylistSourceReader(
    private val spotifyToken: suspend () -> String?,
    private val request: (URI, String?) -> JSONObject = ::readSourceJson,
) {
    suspend fun read(reference: PlaylistSourceReference): List<PlaylistTrackMetadata> = withContext(Dispatchers.IO) {
        if (!reference.isCanonical()) throw PlaylistSourceReadException("La référence de la playlist est invalide.")
        val spotify = reference.provider == "spotify"
        val id = reference.externalId
        val base = URI(if (spotify) "https://api.spotify.com/v1/playlists/$id" else "https://api.deezer.com/playlist/$id")
        val token = if (spotify) spotifyToken() ?: throw PlaylistSourceReadException("Reconnecte Spotify pour actualiser cette playlist.") else null
        val items = if (spotify) {
            val first = request(URI("$base?fields=snapshot_id"), token).requiredText("snapshot_id")
            val page = URI("$base/items?limit=50")
            val entries = readPages(page, page, "items", token)
            val last = request(URI("$base?fields=snapshot_id"), token).requiredText("snapshot_id")
            if (first != last) throw PlaylistSourceReadException("La playlist Spotify a changé pendant la lecture. Réessaie.")
            entries
        } else {
            val page = URI("$base/tracks?limit=100")
            val first = readPages(page, page, "data", null)
            val second = readPages(page, page, "data", null)
            if (first.map { it.requiredText("id") } != second.map { it.requiredText("id") }) {
                throw PlaylistSourceReadException("La playlist Deezer a changé pendant la lecture. Réessaie.")
            }
            second
        }
        items.mapNotNull { entry ->
            val track = if (spotify) {
                if (entry.optBoolean("is_local")) return@mapNotNull null
                val field = when {
                    entry.has("item") -> "item"
                    entry.has("track") -> "track"
                    else -> throw PlaylistSourceReadException("Un élément Spotify est incomplet.")
                }
                if (entry.isNull(field)) return@mapNotNull null
                val value = entry.optJSONObject(field)
                    ?: throw PlaylistSourceReadException("Un élément Spotify est incomplet.")
                if (value.optString("type") == "episode" || value.optBoolean("is_local")) return@mapNotNull null
                value
            } else entry
            parseTrack(track, reference.provider).copy(sourceAddedAt = if (spotify) {
                entry.optionalText("added_at")?.let { value -> runCatching { java.time.Instant.parse(value).toString() }.getOrNull() }
            } else null)
        }.groupBy { it.providerId }.values.map { occurrences ->
            // This importer keeps one occurrence per provider ID. Never attribute
            // one of several different occurrence dates to that merged entry.
            occurrences.first().copy(sourceAddedAt = occurrences.map { it.sourceAddedAt }.distinct().singleOrNull())
        }
    }

    internal suspend fun readTrackMetadata(trackId: String): PlaylistTrackMetadata? = withContext(Dispatchers.IO) {
        val identity = PlaylistRecordingIdentity.parse(trackId) ?: return@withContext null
        val spotify = identity.provider == "spotify"
        val token = if (spotify) spotifyToken() ?: return@withContext null else null
        val url = if (spotify) "https://api.spotify.com/v1/tracks/${identity.id}" else "https://api.deezer.com/track/${identity.id}"
        try { parseTrack(request(URI(url), token), identity.provider) }
        catch (failure: PlaylistSourceReadException) { if (failure.retryable) throw failure else null }
    }

    private fun parseTrack(track: JSONObject, provider: String): PlaylistTrackMetadata {
        val spotify = provider == "spotify"
            val album = track.optJSONObject("album")
            val artist = if (spotify) {
                val artists = track.getJSONArray("artists")
                artists.objects().joinToString(", ") { it.requiredText("name") }
            } else track.getJSONObject("artist").requiredText("name")
            if (artist.isBlank()) throw PlaylistSourceReadException("Un titre n’a pas de nom d’artiste.")
            val cover = if (spotify) album?.optJSONArray("images")?.optJSONObject(0)?.optionalText("url")
            else album?.optionalText("cover_big") ?: album?.optionalText("cover_medium")
            return PlaylistTrackMetadata(
                provider = provider,
                providerId = track.requiredText("id"),
                isrc = normalizeIsrc((if (spotify) track.optJSONObject("external_ids")?.opt("isrc") else track.opt("isrc")) as? String),
                title = track.requiredText(if (spotify) "name" else "title"),
                artist = artist,
                artists = (if (spotify) track.optJSONArray("artists")?.objects().orEmpty() else
                    listOf(track.getJSONObject("artist")) + track.optJSONArray("contributors")?.objects().orEmpty()).mapIndexedNotNull { index, value ->
                        val id = value.optionalText("id") ?: return@mapIndexedNotNull null
                        val name = value.optionalText("name") ?: return@mapIndexedNotNull null
                        com.aura.music.data.network.ArtistCreditDto(
                            id = "art_" + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
                                "v1:artist:${provider}:$id".toByteArray(Charsets.UTF_8)),
                            name = name, provider = provider, providerId = id,
                            role = if (index == 0) "primary" else if (!spotify && value.optString("role") == "Featured") "featured" else "performer",
                        )
                    }.distinctBy { it.id },
                album = album?.optionalText(if (spotify) "name" else "title"),
                durationMs = if (spotify) track.optLong("duration_ms", -1).takeIf { it >= 0 }
                else track.optLong("duration", -1).takeIf { it in 0..999999L }?.times(1000),
                coverUri = cover?.takeIf(allowedCover::matches),
            )
    }

    private suspend fun readPages(start: URI, expected: URI, field: String, token: String?): List<JSONObject> {
        var next: URI? = start
        var expectedTotal: Int? = null
        val offsetKey = if (field == "items") "offset" else "index"
        val visited = mutableSetOf<URI>()
        val entries = mutableListOf<JSONObject>()
        while (next != null) {
            coroutineContext.ensureActive()
            val uri = next
            if (uri.scheme != "https" || uri.host != expected.host || uri.path != expected.path ||
                uri.port != -1 || uri.rawUserInfo != null || !visited.add(uri) || visited.size > 250
            ) throw PlaylistSourceReadException("La pagination de la source est incohérente.")
            val offsets = uri.rawQuery.orEmpty().split('&').filter { it.substringBefore('=') == offsetKey }
            val requestedOffset = if (offsets.isEmpty() && uri == start) 0
                else offsets.singleOrNull()?.substringAfter('=', "")?.toIntOrNull()
            if (requestedOffset != entries.size) {
                throw PlaylistSourceReadException("Une page de titres manque ou a été répétée. Réessaie.")
            }
            val page = request(uri, token)
            if (field == "items" && (page.optInt("offset", -1) != requestedOffset || !page.has("next"))) {
                throw PlaylistSourceReadException("La pagination Spotify est incohérente.")
            }
            val total = page.getInt("total")
            if (total !in 0..10000 || (expectedTotal != null && total != expectedTotal)) {
                throw PlaylistSourceReadException("La liste des titres a changé pendant la lecture.")
            }
            expectedTotal = total
            val pageEntries = page.getJSONArray(field).objects()
            if (pageEntries.isEmpty() && entries.size < total) {
                throw PlaylistSourceReadException("La source a renvoyé une page vide avant la fin de la liste.")
            }
            entries += pageEntries
            if (entries.size > total) throw PlaylistSourceReadException("La pagination de la source est incohérente.")
            next = page.optionalText("next")?.let { link ->
                val target = URI(link)
                // Deezer may emit HTTP pagination links. Keep the same host/path
                // checks on the next iteration and always send the request over TLS.
                if (token == null && target.scheme == "http" && target.host == expected.host && target.port == -1) {
                    URI("https://" + target.rawAuthority + target.rawPath +
                        (target.rawQuery?.let { "?$it" } ?: ""))
                } else target
            }
        }
        if (entries.size != expectedTotal) throw PlaylistSourceReadException("La liste des titres est incomplète. Réessaie.")
        return entries
    }

    private fun JSONArray.objects(): List<JSONObject> = List(length(), ::getJSONObject)
    private fun JSONObject.optionalText(key: String): String? = if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }
    private fun JSONObject.requiredText(key: String): String = optionalText(key)
        ?: throw PlaylistSourceReadException("La source n’a pas fourni toutes les informations du titre.")

    companion object {
        private val allowedCover = Regex("https://(?:i[.]scdn[.]co|cdn-images[.]dzcdn[.]net|e-cdns-images[.]dzcdn[.]net)/[A-Za-z0-9_./?=%&@,+-]+")
    }
}

private fun readSourceJson(uri: URI, token: String?): JSONObject {
    val connection = (uri.toURL().openConnection() as HttpURLConnection).apply {
        instanceFollowRedirects = false
        connectTimeout = 10_000
        readTimeout = 15_000
        if (token != null) setRequestProperty("Authorization", "Bearer $token")
    }
    try {
        when (connection.responseCode) {
            401 -> throw PlaylistSourceReadException("Reconnecte le fournisseur pour actualiser cette playlist.", retryable = false)
            403, 404 -> throw PlaylistSourceReadException("La playlist source est inaccessible avec ce compte.", retryable = false)
            429 -> throw PlaylistSourceReadException("Le fournisseur limite les requêtes. Réessaie plus tard.")
            in 200..299 -> Unit
            else -> throw PlaylistSourceReadException("Le fournisseur est temporairement indisponible.")
        }
        val data = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        if (data.has("error")) throw PlaylistSourceReadException("La playlist source est inaccessible.",
            retryable = data.optJSONObject("error")?.optInt("code") !in setOf(100, 200, 300, 800))
        return data
    } finally {
        connection.disconnect()
    }
}
