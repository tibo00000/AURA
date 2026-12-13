package com.aura.music.data.repository

import android.content.Context
import android.net.Uri
import androidx.room3.immediateTransaction
import androidx.room3.useWriterConnection
import com.aura.music.core.AuthSessionManager
import com.aura.music.data.local.AuraDatabase
import com.aura.music.data.local.TrackListRow
import com.aura.music.data.local.TrackMediaLinkEntity
import com.aura.music.data.media.TrackMediaCoordinator
import com.aura.music.data.media.UriPathParser
import com.aura.music.data.network.SyncedFileResponseData
import com.aura.music.domain.identity.normalizeIsrc
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File

internal data class PhoneStorageFile(val track: TrackListRow, val link: TrackMediaLinkEntity)
internal data class CleanupCopy(val file: PhoneStorageFile, val cloud: SyncedFileResponseData?)
internal data class PhoneCleanupPlan(
    val owner: AuthSessionManager.Scope?, val copies: List<CleanupCopy>, val requireCloud: Boolean,
    val protectedCount: Int,
) {
    val bytes: Long get() = copies.sumOf { it.file.link.fileSizeBytes?.coerceAtLeast(0) ?: 0L }
}
internal data class PhoneCleanupResult(val removed: Int, val skipped: Int, val failed: Int)

/** Local copies only. Never deletes a track, credit, like, playlist item or cloud association. */
internal class PhoneStorageCleaner(
    private val database: AuraDatabase,
    private val context: Context,
    private val owner: () -> AuthSessionManager.Scope?,
    private val loadCloud: suspend () -> List<SyncedFileResponseData>,
    private val deletePhysical: (TrackMediaLinkEntity) -> Boolean = { link -> deleteCopy(context, link) },
) {
    suspend fun localFiles(): List<PhoneStorageFile> = withContext(Dispatchers.IO) {
        val links = database.trackDao().getAllMediaLinks().filter { it.availabilityStatus == "present" }
        val tracks = links.map { it.trackId }.chunked(400).flatMap { database.trackDao().getTracksByIds(it) }.associateBy { it.id }
        links.mapNotNull { link -> tracks[link.trackId]?.let { PhoneStorageFile(it, link) } }
    }

    private suspend fun protectedIds(): Set<String> {
        val prefs = context.getSharedPreferences("aura_prefs", Context.MODE_PRIVATE)
        val ids = mutableSetOf<String>()
        if (prefs.getBoolean("auto_download_favorites", false)) ids += database.trackDao().getLikedTracks().map { it.id }
        for (playlist in database.playlistDao().getPlaylists()) {
            if (prefs.getBoolean("auto_download_playlist_${playlist.id}", false))
                ids += database.playlistDao().getPlaylistTracks(playlist.id).map { it.trackId }
        }
        return ids
    }

    suspend fun automaticDownloadTrackIds(): Set<String> = withContext(Dispatchers.IO) { protectedIds() }

    private suspend fun isProtected(id: String, liked: Boolean): Boolean {
        val settings = context.getSharedPreferences("aura_prefs", Context.MODE_PRIVATE).all
        if (liked && settings["auto_download_favorites"] == true) return true
        for ((key, enabled) in settings) {
            if (enabled == true && key.startsWith("auto_download_playlist_") &&
                database.playlistDao().isTrackInPlaylist(key.removePrefix("auto_download_playlist_"), id)) return true
        }
        return false
    }

    suspend fun prepare(trackId: String? = null, requireCloud: Boolean = true): PhoneCleanupPlan = withContext(Dispatchers.IO) {
        val captured = owner()
        check(!requireCloud || captured != null) { "Connecte-toi pour vérifier les copies cloud." }
        val cloud = if (captured != null) loadCloud() else emptyList()
        check(owner() == captured) { "Le compte a changé. Réessaie." }
        val byId = cloud.groupBy { it.trackId }.filterValues { it.size == 1 }.mapValues { it.value.single() }
        val files = localFiles()
        val protectedTracks = protectedIds()
        val shared = database.trackDao().getAllMediaLinks().groupingBy { resource(it) }.eachCount()
        val copies = files.filter { trackId == null || it.track.id == trackId }.mapNotNull { file ->
            val backup = byId[file.track.id]?.takeIf { validBackup(file.track.isrc, it) }
            if (file.track.id in protectedTracks || shared[resource(file.link)] != 1 ||
                (requireCloud && backup == null) || !supported(context, file.link)) null
            else CleanupCopy(file, backup)
        }
        PhoneCleanupPlan(captured, copies, requireCloud, files.count { it.track.id in protectedTracks })
    }

    suspend fun execute(plan: PhoneCleanupPlan): PhoneCleanupResult = withContext(Dispatchers.IO) {
        check(owner() == plan.owner) { "Le compte a changé. Aucun nettoyage effectué." }
        // Fresh remote evidence before touching a physical file. Network failure aborts the whole operation.
        val freshCloud = if (plan.owner != null) loadCloud() else emptyList()
        check(owner() == plan.owner) { "Le compte a changé. Aucun nettoyage effectué." }
        val byId = freshCloud.groupBy { it.trackId }.filterValues { it.size == 1 }.mapValues { it.value.single() }
        var removed = 0; var skipped = 0; var failed = 0
        for (copy in plan.copies) {
            val id = copy.file.track.id
            val outcome = TrackMediaCoordinator.shared.withTrack(id) {
                withContext(NonCancellable) {
                    try {
                        database.useWriterConnection { writer -> writer.immediateTransaction {
                            val current = database.trackDao().getMediaLinkByTrackId(id)
                            val raw = database.trackDao().getRawTrackById(id)
                            val backup = byId[id]
                            // Recheck local generation, current preferences/membership, account and shared resources.
                            if (owner() != plan.owner || current != copy.file.link || raw == null ||
                                isProtected(id, raw.isLiked) || database.trackDao().getAllMediaLinks().count { resource(it) == resource(copy.file.link) } != 1 ||
                                (plan.requireCloud && (backup != copy.cloud || backup == null || !validBackup(raw.isrc, backup)))) return@immediateTransaction 0
                            if (!deletePhysical(current)) return@immediateTransaction 2
                            check(database.trackDao().deleteObservedMediaLink(id, current.contentUri, current.lastScannedAt) == 1)
                            database.trackDao().upsertTrack(raw.copy(
                                canonicalAudioSourceType = if (backup?.let { validBackup(raw.isrc, it) } == true) "cloud" else "local",
                                isDownloadedByAura = false))
                            1
                        } }
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { 2 }
                }
            }
            when (outcome) { 1 -> removed++; 2 -> failed++; else -> skipped++ }
        }
        PhoneCleanupResult(removed, skipped, failed)
    }

    companion object {
        internal fun validBackup(localIsrc: String?, cloud: SyncedFileResponseData): Boolean {
            val local = normalizeIsrc(localIsrc); val remote = normalizeIsrc(cloud.isrc)
            return cloud.synced && cloud.sizeBytes > 0 && cloud.isrcConflict != true &&
                (local == null || remote == null || local == remote)
        }
        private fun resource(link: TrackMediaLinkEntity): String =
            UriPathParser.parseLocalFile(link.contentUri)?.canonicalPath ?: link.contentUri

        private fun supported(context: Context, link: TrackMediaLinkEntity): Boolean {
            if (link.contentUri.startsWith("content://media/")) return true
            val file = UriPathParser.parseLocalFile(link.contentUri) ?: return false
            val downloads = File(context.filesDir, "downloads").canonicalFile.toPath()
            return file.canonicalFile.toPath().startsWith(downloads) && file.isFile && file.length() > 0
        }

        private fun deleteCopy(context: Context, link: TrackMediaLinkEntity): Boolean {
            if (!supported(context, link)) return false
            return if (link.contentUri.startsWith("content://media/"))
                context.contentResolver.delete(Uri.parse(link.contentUri), null, null) > 0
            else UriPathParser.parseLocalFile(link.contentUri)?.delete() == true
        }
    }
}
