package com.aura.music.ui.utils

import androidx.compose.runtime.Immutable
import com.aura.music.data.local.TrackListRow
import com.aura.music.data.network.targetIsrc
import com.aura.music.domain.identity.*
import com.aura.music.data.network.SyncedFileResponseData
import com.aura.music.ui.screens.TrackDownloadStatus
import java.util.Base64
import kotlin.coroutines.coroutineContext
import kotlin.math.round
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Moteur de mémoïsation thread-safe pour le décodage d'identifiants Deezer (Base64 / token URL safe).
 */
object DeezerIdMemoizer {
    private const val MAX_CACHE_SIZE = 1000
    private val cache = object : LinkedHashMap<String, String>(MAX_CACHE_SIZE, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean {
            return size > MAX_CACHE_SIZE
        }
    }

    fun extractDeezerId(id: String?): String? {
        if (id.isNullOrBlank()) return null
        val cached = synchronized(cache) { cache[id] }
        if (cached != null) return if (cached.isEmpty()) null else cached

        val resolved = computeDeezerId(id)
        synchronized(cache) { cache[id] = resolved ?: "" }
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
}

/**
 * Clé normalisée pour la réconciliation rapide par triplet (Titre + Artiste + Album).
 */
data class NormalizedTrackKey(
    val titleNorm: String,
    val artistNorm: String,
    val albumNorm: String
) {
    companion object {
        fun normalizeText(text: String?): String = text?.trim()?.lowercase().orEmpty()

        fun from(title: String?, artistName: String?, albumTitle: String?): NormalizedTrackKey =
            NormalizedTrackKey(
                titleNorm = normalizeText(title),
                artistNorm = normalizeText(artistName),
                albumNorm = normalizeText(albumTitle)
            )
    }
}

data class NormalizedDoubletKey(
    val titleNorm: String,
    val artistNorm: String
) {
    companion object {
        fun from(title: String?, artistName: String?): NormalizedDoubletKey =
            NormalizedDoubletKey(
                titleNorm = NormalizedTrackKey.normalizeText(title),
                artistNorm = NormalizedTrackKey.normalizeText(artistName)
            )
    }
}

/**
 * Index en mémoire précalculé en O(N) permettant des vérifications en temps constant O(1).
 *
 * Résout les collisions en privilégiant systématiquement les fichiers téléchargés (contentUri != null).
 */
@Immutable
class TrackLookupIndex(
    private val localByExactId: Map<String, List<TrackListRow>>,
    private val localByDeezerId: Map<String, List<TrackListRow>>,
    private val localByTriplet: Map<NormalizedTrackKey, List<TrackListRow>>,
    private val localByDoublet: Map<NormalizedDoubletKey, List<TrackListRow>>,
    private val syncedCloudExactIds: Set<String>,
    private val syncedCloudDeezerIds: Set<String>,
    private val cloudFilesByDeezerId: Map<String, List<SyncedFileResponseData>>,
    private val cloudFilesByTriplet: Map<NormalizedTrackKey, List<SyncedFileResponseData>>,
    private val cloudFilesByDoublet: Map<NormalizedDoubletKey, List<SyncedFileResponseData>>,
    private val localByIsrc: Map<String, List<TrackListRow>> = emptyMap(),
    private val cloudFilesByExactId: Map<String, List<SyncedFileResponseData>> = emptyMap(),
    private val cloudFilesByIsrc: Map<String, List<SyncedFileResponseData>> = emptyMap(),
    private val preferredLocalByIsrc: Map<String, TrackListRow> = emptyMap(),
) {
    /** Music lookup only. The selected ID/URI belongs to the actual resource. */
    fun findLocalMatch(trackId: String?, title: String?, artistName: String?, albumTitle: String?, isrc: String? = null): TrackListRow? =
        resolveLocalMatch(trackId, title, artistName, albumTitle, isrc).let { result ->
            val selected = result.selected ?: return@let null
            if (!selected.contentUri.isNullOrBlank()) selected else {
                val code = normalizeIsrc(isrc) ?: normalizeIsrc(selected.isrc)
                code?.let { preferredLocalByIsrc[it]?.takeIf { row -> !row.contentUri.isNullOrBlank() } } ?: selected
            }
        }

    fun resolveLocalMatch(trackId: String?, title: String?, artistName: String?, albumTitle: String?, isrc: String? = null): MusicalResolution<TrackListRow> {
        fun result(rows: List<TrackListRow>, sameReference: Boolean, legacy: Boolean) = resolveBucket(
            rows, isrc, sameReference, legacy, { it.isrc },
            { matches -> matches.firstOrNull { !it.contentUri.isNullOrBlank() } ?: matches.firstOrNull() })
        if (!trackId.isNullOrBlank()) {
            localByExactId[trackId]?.let { return result(it, true, false) }
            DeezerIdMemoizer.extractDeezerId(trackId)?.let { ref ->
                localByDeezerId[ref]?.let { return result(it, true, false) }
            }
        }
        normalizeIsrc(isrc)?.let { code -> localByIsrc[code]?.let { rows ->
            return MusicalResolution(MusicalComparison.STRONG, rows,
                preferredLocalByIsrc[code] ?: rows.firstOrNull())
        } }
        val key = NormalizedTrackKey.from(title, artistName, albumTitle)
        if (key.titleNorm.isEmpty() || key.artistNorm.isEmpty()) return MusicalResolution(MusicalComparison.UNKNOWN)
        if (key.albumNorm.isNotEmpty()) localByTriplet[key]?.let { rows ->
            val match = result(rows, false, true)
            if (match.comparison != MusicalComparison.UNKNOWN) return match
        }
        val rows = localByDoublet[NormalizedDoubletKey(key.titleNorm, key.artistNorm)].orEmpty().filter {
            val album = NormalizedTrackKey.normalizeText(it.albumTitle)
            key.albumNorm.isEmpty() || album.isEmpty() || key.albumNorm == album
        }
        return result(rows, false, true)
    }

    /** Exact registered local resource, never an equivalent ISRC or title. */
    fun findLocalReferenceTrack(trackId: String?): TrackListRow? {
        if (trackId.isNullOrBlank()) return null
        return (localByExactId[trackId] ?: DeezerIdMemoizer.extractDeezerId(trackId)?.let { localByDeezerId[it] })?.firstOrNull()
    }

    fun findLocalResourceMatch(trackId: String?): TrackListRow? {
        if (trackId.isNullOrBlank()) return null
        val rows = localByExactId[trackId] ?: DeezerIdMemoizer.extractDeezerId(trackId)?.let { localByDeezerId[it] }
        return rows?.firstOrNull { !it.contentUri.isNullOrBlank() }
    }

    fun findCloudResourceMatch(trackId: String): SyncedFileResponseData? =
        (cloudFilesByExactId[trackId] ?: DeezerIdMemoizer.extractDeezerId(trackId)?.let { cloudFilesByDeezerId[it] })?.firstOrNull()

    fun findCloudMatch(trackId: String?, title: String?, artistName: String?, albumTitle: String?, isrc: String? = null): SyncedFileResponseData? =
        resolveCloudMatch(trackId, title, artistName, albumTitle, isrc).selected

    fun resolveCloudMatch(trackId: String?, title: String?, artistName: String?, albumTitle: String?, isrc: String? = null): MusicalResolution<SyncedFileResponseData> {
        fun result(rows: List<SyncedFileResponseData>, sameReference: Boolean, legacy: Boolean) =
            resolveBucket(rows, isrc, sameReference, legacy, { it.targetIsrc() }, { it.firstOrNull() })
        if (!trackId.isNullOrBlank()) {
            cloudFilesByExactId[trackId]?.let { return result(it, true, false) }
            DeezerIdMemoizer.extractDeezerId(trackId)?.let { ref ->
                cloudFilesByDeezerId[ref]?.let { return result(it, true, false) }
            }
        }
        normalizeIsrc(isrc)?.let { code -> cloudFilesByIsrc[code]?.let { rows ->
            return MusicalResolution(MusicalComparison.STRONG, rows, rows.firstOrNull())
        } }
        val key = NormalizedTrackKey.from(title, artistName, albumTitle)
        if (key.titleNorm.isEmpty() || key.artistNorm.isEmpty()) return MusicalResolution(MusicalComparison.UNKNOWN)
        if (key.albumNorm.isNotEmpty()) cloudFilesByTriplet[key]?.let { rows ->
            val match = result(rows, false, true)
            if (match.comparison != MusicalComparison.UNKNOWN) return match
        }
        val rows = cloudFilesByDoublet[NormalizedDoubletKey(key.titleNorm, key.artistNorm)].orEmpty().filter {
            val album = NormalizedTrackKey.normalizeText(it.albumTitle)
            key.albumNorm.isEmpty() || album.isEmpty() || key.albumNorm == album
        }
        return result(rows, false, true)
    }

    /** Exact cloud reference only. Musical equivalence is not a saved-file proof. */
    @Suppress("UNUSED_PARAMETER")
    fun isCloudSynced(trackId: String?, title: String?, artistName: String?, albumTitle: String?): Boolean {
        if (trackId.isNullOrBlank()) return false
        if (trackId in syncedCloudExactIds || trackId in cloudFilesByExactId) return true
        val ref = DeezerIdMemoizer.extractDeezerId(trackId) ?: return false
        return ref in syncedCloudDeezerIds || ref in cloudFilesByDeezerId
    }

    private fun <T> resolveBucket(
        rows: List<T>, isrc: String?, sameReference: Boolean, legacy: Boolean,
        codeOf: (T) -> String?, choose: (List<T>) -> T?,
    ): MusicalResolution<T> {
        if (rows.isEmpty()) return MusicalResolution(MusicalComparison.UNKNOWN)
        if (sameReference && rows.mapNotNull { normalizeIsrc(codeOf(it)) }.distinct().size > 1)
            return MusicalResolution(MusicalComparison.CONFLICT, rows)
        val strong = mutableListOf<T>()
        val approximate = mutableListOf<T>()
        val conflicts = mutableListOf<T>()
        var distinct = false
        for (row in rows) when (compareMusicalIdentity(isrc, codeOf(row), sameReference, legacy)) {
            MusicalComparison.STRONG -> strong.add(row)
            MusicalComparison.APPROXIMATE -> approximate.add(row)
            MusicalComparison.CONFLICT -> conflicts.add(row)
            MusicalComparison.DISTINCT -> distinct = true
            MusicalComparison.UNKNOWN -> Unit
        }
        if (conflicts.isNotEmpty()) return MusicalResolution(MusicalComparison.CONFLICT, conflicts)
        if (strong.isNotEmpty()) return MusicalResolution(MusicalComparison.STRONG, strong, choose(strong))
        if (approximate.isNotEmpty()) {
            val ambiguous = approximate.mapNotNull { normalizeIsrc(codeOf(it)) }.distinct().size > 1
            return MusicalResolution(MusicalComparison.APPROXIMATE, approximate, if (ambiguous) null else choose(approximate))
        }
        return MusicalResolution(if (distinct) MusicalComparison.DISTINCT else MusicalComparison.UNKNOWN)
    }

    /**
     * Résout le statut de téléchargement d'un morceau en O(1) avec fallback sur le Deezer ID memoizé.
     */
    fun resolveDownloadStatus(
        trackId: String?,
        downloadStatusMap: Map<String, TrackDownloadStatus>
    ): TrackDownloadStatus {
        if (trackId.isNullOrBlank() || downloadStatusMap.isEmpty()) return TrackDownloadStatus.Idle
        downloadStatusMap[trackId]?.let { return it }

        val deezerId = DeezerIdMemoizer.extractDeezerId(trackId)
        if (deezerId != null) {
            for ((key, status) in downloadStatusMap) {
                if (DeezerIdMemoizer.extractDeezerId(key) == deezerId) {
                    return status
                }
            }
        }
        return TrackDownloadStatus.Idle
    }

    companion object {
        val EMPTY = TrackLookupIndex(
            localByExactId = emptyMap(),
            localByDeezerId = emptyMap(),
            localByTriplet = emptyMap(),
            localByDoublet = emptyMap(),
            syncedCloudExactIds = emptySet(),
            syncedCloudDeezerIds = emptySet(),
            cloudFilesByDeezerId = emptyMap(),
            cloudFilesByTriplet = emptyMap(),
            cloudFilesByDoublet = emptyMap()
        )

        fun buildCloudOnly(
            cloudFiles: List<SyncedFileResponseData> = emptyList(),
            syncedCloudTrackIds: Set<String> = emptySet()
        ): TrackLookupIndex = build(
            allLibraryTracks = emptyList(),
            cloudFiles = cloudFiles,
            syncedCloudTrackIds = syncedCloudTrackIds
        )

        suspend fun buildAsync(
            allLibraryTracks: List<TrackListRow> = emptyList(),
            cloudFiles: List<SyncedFileResponseData> = emptyList(),
            syncedCloudTrackIds: Set<String> = emptySet(),
            dispatcher: CoroutineDispatcher = Dispatchers.Default
        ): TrackLookupIndex = withContext(dispatcher) {
            buildInternal(
                allLibraryTracks = allLibraryTracks,
                cloudFiles = cloudFiles,
                syncedCloudTrackIds = syncedCloudTrackIds,
                checkActive = { kotlin.coroutines.coroutineContext.ensureActive() }
            )
        }

        fun build(
            allLibraryTracks: List<TrackListRow>,
            cloudFiles: List<SyncedFileResponseData> = emptyList(),
            syncedCloudTrackIds: Set<String> = emptySet()
        ): TrackLookupIndex = buildInternal(
            allLibraryTracks = allLibraryTracks,
            cloudFiles = cloudFiles,
            syncedCloudTrackIds = syncedCloudTrackIds,
            checkActive = {}
        )

        private inline fun buildInternal(
            allLibraryTracks: List<TrackListRow>,
            cloudFiles: List<SyncedFileResponseData>,
            syncedCloudTrackIds: Set<String>,
            checkActive: () -> Unit
        ): TrackLookupIndex {
            val localByIsrc = mutableMapOf<String, MutableList<TrackListRow>>()
            val preferredLocalByIsrc = mutableMapOf<String, TrackListRow>()
            val localByExactId = mutableMapOf<String, MutableList<TrackListRow>>()
            val localByDeezerId = mutableMapOf<String, MutableList<TrackListRow>>()
            val localByTriplet = mutableMapOf<NormalizedTrackKey, MutableList<TrackListRow>>()
            val localByDoublet = mutableMapOf<NormalizedDoubletKey, MutableList<TrackListRow>>()

            for (track in allLibraryTracks) {
                checkActive()
                normalizeIsrc(track.isrc)?.let { code ->
                    localByIsrc.getOrPut(code) { mutableListOf() }.add(track)
                    val previous = preferredLocalByIsrc[code]
                    if (previous == null || previous.contentUri.isNullOrBlank() && !track.contentUri.isNullOrBlank())
                        preferredLocalByIsrc[code] = track
                }
                localByExactId.getOrPut(track.id) { mutableListOf() }.add(track)
                val deezerId = DeezerIdMemoizer.extractDeezerId(track.id)
                if (deezerId != null) {
                    localByDeezerId.getOrPut(deezerId) { mutableListOf() }.add(track)
                }
                val normTitle = NormalizedTrackKey.normalizeText(track.title)
                if (normTitle.isNotEmpty()) {
                    val normArtist = NormalizedTrackKey.normalizeText(track.artistName)
                    val normAlbum = NormalizedTrackKey.normalizeText(track.albumTitle)
                    if (normArtist.isNotEmpty()) {
                        localByDoublet.getOrPut(NormalizedDoubletKey(normTitle, normArtist)) { mutableListOf() }.add(track)
                        if (normAlbum.isNotEmpty()) {
                            localByTriplet.getOrPut(NormalizedTrackKey(normTitle, normArtist, normAlbum)) { mutableListOf() }.add(track)
                        }
                    }
                }
            }

            val syncedCloudExactIds = HashSet<String>(syncedCloudTrackIds)
            val syncedCloudDeezerIds = HashSet<String>()
            for (id in syncedCloudTrackIds) {
                checkActive()
                val deezerId = DeezerIdMemoizer.extractDeezerId(id)
                if (deezerId != null) {
                    syncedCloudDeezerIds.add(deezerId)
                }
            }

            val cloudFilesByExactId = mutableMapOf<String, MutableList<SyncedFileResponseData>>()
            val cloudFilesByIsrc = mutableMapOf<String, MutableList<SyncedFileResponseData>>()
            val cloudFilesByDeezerId = mutableMapOf<String, MutableList<SyncedFileResponseData>>()
            val cloudFilesByTriplet = mutableMapOf<NormalizedTrackKey, MutableList<SyncedFileResponseData>>()
            val cloudFilesByDoublet = mutableMapOf<NormalizedDoubletKey, MutableList<SyncedFileResponseData>>()

            for (cloud in cloudFiles) {
                checkActive()
                cloudFilesByExactId.getOrPut(cloud.trackId) { mutableListOf() }.add(cloud)
                cloud.targetIsrc()?.let { cloudFilesByIsrc.getOrPut(it) { mutableListOf() }.add(cloud) }
                val deezerId = DeezerIdMemoizer.extractDeezerId(cloud.trackId)
                if (deezerId != null) {
                    cloudFilesByDeezerId.getOrPut(deezerId) { mutableListOf() }.add(cloud)
                }
                val normTitle = NormalizedTrackKey.normalizeText(cloud.title)
                if (normTitle.isNotEmpty()) {
                    val normArtist = NormalizedTrackKey.normalizeText(cloud.artistName)
                    val normAlbum = NormalizedTrackKey.normalizeText(cloud.albumTitle)
                    if (normArtist.isNotEmpty()) {
                        cloudFilesByDoublet.getOrPut(NormalizedDoubletKey(normTitle, normArtist)) { mutableListOf() }.add(cloud)
                        if (normAlbum.isNotEmpty()) {
                            cloudFilesByTriplet.getOrPut(NormalizedTrackKey(normTitle, normArtist, normAlbum)) { mutableListOf() }.add(cloud)
                        }
                    }
                }
            }

            return TrackLookupIndex(
                localByExactId = localByExactId,
                localByDeezerId = localByDeezerId,
                localByTriplet = localByTriplet,
                localByDoublet = localByDoublet,
                syncedCloudExactIds = syncedCloudExactIds,
                syncedCloudDeezerIds = syncedCloudDeezerIds,
                cloudFilesByDeezerId = cloudFilesByDeezerId,
                cloudFilesByTriplet = cloudFilesByTriplet,
                cloudFilesByDoublet = cloudFilesByDoublet,
                localByIsrc = localByIsrc,
                preferredLocalByIsrc = preferredLocalByIsrc,
                cloudFilesByExactId = cloudFilesByExactId,
                cloudFilesByIsrc = cloudFilesByIsrc,
            )
        }
    }
}

/**
 * Formateur ultra-léger évitant les instanciations de String.format et le parsing de regex.
 */
object FastTimeFormatter {
    fun formatDuration(ms: Long): String {
        if (ms <= 0L) return "0:00"
        val totalSec = ms / 1000
        val hours = totalSec / 3600
        val min = (totalSec % 3600) / 60
        val sec = totalSec % 60
        return if (hours > 0) {
            val minStr = if (min < 10) "0$min" else "$min"
            val secStr = if (sec < 10) "0$sec" else "$sec"
            "$hours:$minStr:$secStr"
        } else {
            if (sec < 10) "$min:0$sec" else "$min:$sec"
        }
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0) return "0.0 MB"
        val mb = bytes.toDouble() / (1024.0 * 1024.0)
        val roundedTenths = round(mb * 10.0).toLong()
        val intPart = roundedTenths / 10
        val decPart = (roundedTenths % 10).coerceIn(0, 9)
        return "$intPart.$decPart MB"
    }
}

/** Prepared only from an owned inventory. Target fields and occurrence ID never come from the audio row. */
fun com.aura.music.domain.player.QueuedTrack.withMusicalCloudResource(
    index: TrackLookupIndex, allowEquivalence: Boolean = true,
): com.aura.music.domain.player.QueuedTrack {
    if (!isAutomaticAudioSource && (playlistCloudTrackId != null || playlistCloudAvailable == false)) return this
    val local = if (allowEquivalence) index.findLocalMatch(trackId, title, artistName, albumTitle, isrc)
        else index.findLocalResourceMatch(trackId)
    if (!local?.contentUri.isNullOrBlank()) return copy(contentUri = local!!.contentUri,
        playlistCloudTrackId = local.id, playlistCloudAvailable = true,
        automaticAudioSourceRevision = "local:${local.contentUri}:${local.updatedAt}")
    val cloud = if (allowEquivalence) index.findCloudMatch(trackId, title, artistName, albumTitle, isrc)
        else index.findCloudResourceMatch(trackId)
    return if (cloud != null) copy(contentUri = null, playlistCloudTrackId = cloud.trackId,
        playlistCloudAvailable = true, automaticAudioSourceRevision = "cloud:${cloud.updatedAt}:${cloud.sizeBytes}")
    else copy(contentUri = null, playlistCloudTrackId = playlistCloudTrackId, playlistCloudAvailable = false,
        automaticAudioSourceRevision = "unavailable")
}
