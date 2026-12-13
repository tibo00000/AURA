package com.aura.music.data.download

import com.aura.music.data.network.AlbumDetailResponseData
import com.aura.music.data.network.TrackSummary
import com.aura.music.data.network.SyncedFileResponseData
import com.aura.music.data.local.DownloadJobRowModel
import com.aura.music.data.local.TrackListRow
import com.aura.music.domain.identity.mergeIsrc
import kotlinx.coroutines.CancellationException

internal class IncompleteAlbumException : IllegalStateException("La liste complète de l’album est indisponible.")

internal fun canonicalAlbumTracks(album: AlbumDetailResponseData): List<TrackSummary> {
    if (album.tracks.isEmpty() || album.tracks.any { it.id.isBlank() } ||
        (album.trackCount ?: 0) > album.tracks.size) throw IncompleteAlbumException()
    return album.tracks.distinctBy { it.id }
}

/** Display existing target metadata without mutating the acquisition's canonical snapshot or its ID. */
internal fun albumDisplayTrack(track: TrackSummary, local: TrackListRow?): TrackSummary {
    if (local == null || local.id != track.id) return track
    return track.copy(title = local.title, displayArtistName = local.artistName,
        displayAlbumTitle = local.albumTitle, coverUri = local.coverUri ?: track.coverUri,
        durationMs = local.durationMs?.coerceIn(0, Int.MAX_VALUE.toLong())?.toInt() ?: track.durationMs,
        isLiked = local.isLiked, isrc = mergeIsrc(local.isrc, track.isrc).value)
}

/** Resumable submission: the backend owns audio acquisition and deduplicates active requests by account/ID. */
internal class AlbumCloudAcquisition(
    private val loadAlbum: suspend () -> AlbumDetailResponseData,
    private val ownedCloudIds: suspend () -> Set<String>,
    private val requireOwner: () -> Unit,
    private val submit: suspend (TrackSummary) -> Unit,
) {
    suspend fun run(): Int {
        requireOwner()
        val album = loadAlbum()
        val tracks = canonicalAlbumTracks(album).map { track -> track.copy(
            displayAlbumTitle = track.displayAlbumTitle ?: album.title,
            coverUri = track.coverUri ?: album.coverUri,
        ) }
        requireOwner()
        val owned = ownedCloudIds()
        requireOwner()
        var failures = 0
        for (track in tracks) {
            requireOwner()
            if (track.id in owned) continue
            try { submit(track) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { failures++ }
            requireOwner()
        }
        return failures
    }
}

data class AlbumCloudProgress(
    val ready: Int = 0, val total: Int = 0, val preparing: Boolean = false,
    val failed: Boolean = false, val resolutionJobId: String? = null, val completeList: Boolean = false,
) {
    val complete: Boolean get() = completeList && total > 0 && ready == total
}

internal fun albumCloudProgress(album: AlbumDetailResponseData?, files: List<SyncedFileResponseData>,
    jobs: List<DownloadJobRowModel>, submitting: Boolean, submissionFailed: Boolean): AlbumCloudProgress {
    val tracks = album?.let { runCatching { canonicalAlbumTracks(it) }.getOrNull() }
        ?: return AlbumCloudProgress()
    val ids = tracks.map { it.id }.toSet()
    val owned = files.filter { it.synced && it.libraryVisible == true }.map { it.trackId }.toSet()
    val remaining = ids - owned
    val latest = jobs.filter { it.trackId in remaining }.groupBy { it.trackId }
        .values.map { group -> group.maxWith(compareBy<DownloadJobRowModel> { it.createdAt }.thenBy { it.updatedAt }) }
    val entries = album!!.tracks
    return AlbumCloudProgress(entries.count { it.id in owned }, entries.size,
        submitting || latest.any { it.status in setOf("queued", "running") },
        submissionFailed || latest.any { it.status in setOf("failed", "cancelled") },
        latest.firstOrNull { it.status == "requires_resolution" }?.jobId, true)
}
