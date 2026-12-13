package com.aura.music.data.network

import com.aura.music.data.local.TrackEntity
import kotlin.io.encoding.Base64
import com.aura.music.domain.identity.mergeIsrc
import com.aura.music.domain.identity.normalizeIsrc

/** Stored nested metadata is canonical; root is an additive API projection. */
fun SyncedFileResponseData.targetIsrc(): String? = mergeIsrc(recordingMetadata?.isrc, isrc).value
fun MetadataResolveResultDto.targetIsrc(): String? = mergeIsrc(recordingMetadata?.isrc, isrc).value

fun TrackEntity.withTargetIsrc(incoming: String?): TrackEntity = copy(isrc = mergeIsrc(isrc, incoming).value)

/** A linked audio resource cannot acquire an occurrence's different catalogue identity. */
@OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
fun PlaylistTrackMetadata.isrcForTrack(trackId: String): String? {
    val code = normalizeIsrc(isrc) ?: return null
    val id = providerId ?: return null
    val valid = when (provider) {
        "spotify" -> id.matches(Regex("[A-Za-z0-9]{22}"))
        "deezer" -> id.matches(Regex("[1-9][0-9]{0,19}"))
        else -> false
    }
    if (!valid) return null
    // Recognize existing technical aliases; never resolve by title, artist or ISRC here.
    val canonical = "trk_" + Base64.UrlSafe.encode("v1:track:$provider:$id".encodeToByteArray()).trimEnd('=')
    return code.takeIf {
        trackId == canonical || trackId == "$provider:$id" || trackId == "track:$provider:$id" ||
            trackId == "trk_${provider}_$id" || (provider == "deezer" && trackId == id)
    }
}
