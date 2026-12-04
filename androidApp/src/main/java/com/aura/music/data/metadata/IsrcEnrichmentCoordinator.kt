package com.aura.music.data.metadata

import androidx.room3.immediateTransaction
import androidx.room3.useWriterConnection
import com.aura.music.core.AuthSessionManager
import com.aura.music.data.local.*
import com.aura.music.data.network.*
import com.aura.music.data.playlist.PlaylistRecordingIdentity
import com.aura.music.domain.identity.mergeIsrc
import com.aura.music.domain.identity.normalizeIsrc
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class IsrcEnrichmentProgress(
    val owner: AuthSessionManager.Scope,
    val phase: String = "preparing",
    val total: Int = 0,
    val analysed: Int = 0,
    val added: Int = 0,
    val review: Int = 0,
    val localReview: Boolean = false,
)

/** Durable ISRC-only pass in the existing transition ledger. No audio or user-intent mutation. */
internal class IsrcEnrichmentCoordinator(
    private val database: AuraDatabase,
    private val auth: AuthSessionManager,
    private val api: AuraApiService,
    private val cloudInventory: suspend () -> List<SyncedFileResponseData>,
    private val spotifyMetadata: suspend (String) -> PlaylistTrackMetadata?,
    private val networkAllowed: () -> Boolean,
    private val onChanged: () -> Unit,
    private val cachedInventory: () -> List<SyncedFileResponseData> = { emptyList() },
) {
    companion object { const val VERSION = 2; const val BATCH_SIZE = 100; const val REMOTE_LIMIT = 10; const val MAX_ATTEMPTS = 3 }
    private data class Update(val state: MetadataTransitionStateEntity, val expected: TrackEntity, val code: String?, val status: String)
    private val _progress = MutableStateFlow<IsrcEnrichmentProgress?>(null)
    val progress = _progress.asStateFlow()

    fun clear() { _progress.value = null }

    suspend fun pass(owner: AuthSessionManager.Scope) = withContext(Dispatchers.IO) {
        val dao = database.metadataTransitionDao()
        fun current() = auth.isCurrent(owner)
        fun requireCurrent() { if (!current()) throw CancellationException("Enrichment owner changed") }
        suspend fun publish(phase: String) {
            val counts = dao.progress(owner.userId, VERSION)
            if (current()) _progress.value = IsrcEnrichmentProgress(owner, phase, counts.total,
                counts.analysed, counts.added, counts.review)
        }
        requireCurrent()
        if (_progress.value?.owner != owner) _progress.value = IsrcEnrichmentProgress(owner)
        database.useWriterConnection { writer -> writer.immediateTransaction {
            requireCurrent()
            dao.seedMissingIsrc(owner.userId, VERSION)
            dao.beginRun(MetadataTransitionRunEntity(owner.userId, VERSION))
        } }
        val pending = dao.pendingBatch(owner.userId, VERSION, BATCH_SIZE)
        if (pending.isEmpty()) { publish("completed"); return@withContext }
        publish("running")
        val clouds = try { (if (networkAllowed()) cloudInventory() else cachedInventory()).also { requireCurrent() } }
        catch (c: CancellationException) { throw c }
        catch (_: Exception) { publish("waiting_provider"); return@withContext }
        val byId = clouds.associateBy { it.trackId }
        val byReference = withContext(Dispatchers.Default) { clouds.groupBy {
            PlaylistRecordingIdentity.parse(it.trackId)?.canonicalId ?: it.trackId
        } }
        val ready = mutableListOf<Update>()
        suspend fun persistReady() {
            if (ready.isEmpty()) return
            var changed = false
            database.useWriterConnection { writer -> writer.immediateTransaction {
                for ((state, expected, code, status) in ready) {
                    requireCurrent()
                    val live = database.trackDao().getRawTrackById(expected.id) ?: continue
                    val merge = mergeIsrc(live.isrc, code)
                    val terminal = when {
                        merge.conflict -> "needs_review"
                        live != expected -> "skipped_changed"
                        else -> status
                    }
                    if (terminal == "resolved" && merge.value != live.isrc) {
                        database.trackDao().upsertTrack(live.copy(isrc = merge.value, updatedAt = System.currentTimeMillis()))
                        changed = true
                    }
                    dao.save(state.copy(status = terminal, attempts = state.attempts + 1))
                }
            } }
            ready.clear()
            if (changed && current()) onChanged()
        }
        var remote = 0
        var paused = false
        for (state in pending) {
            requireCurrent()
            val expected = database.trackDao().getRawTrackById(state.trackId) ?: continue
            try {
                var status = "unidentified"
                var code = normalizeIsrc(expected.isrc)
                val identity = PlaylistRecordingIdentity.parse(expected.id)
                // Legacy aliases prove the same provider reference, never merely equivalent audio.
                val copies = byReference[identity?.canonicalId ?: expected.id].orEmpty()
                val codes = copies.mapNotNull { it.targetIsrc() }.distinct()
                val cloud = byId[expected.id]?.takeIf { it.targetIsrc() != null }
                    ?: copies.firstOrNull { it.targetIsrc() != null } ?: byId[expected.id] ?: copies.firstOrNull()
                if (code != null) status = "already_known"
                else {
                    if (codes.size > 1) status = "needs_review" else code = cloud?.targetIsrc()
                    if (code == null && identity != null && status != "needs_review") {
                        if (!networkAllowed()) { paused = true; break }
                        if (remote >= REMOTE_LIMIT) break
                        remote++
                    }
                    if (code == null && identity?.provider == "spotify" && status != "needs_review") {
                        val direct = spotifyMetadata(expected.id)
                        requireCurrent()
                        if (direct != null && (direct.provider != identity.provider || direct.providerId != identity.id)) status = "needs_review"
                        else code = normalizeIsrc(direct?.isrc)
                    } else if (code == null && identity?.provider == "deezer" && status != "needs_review") {
                        val result = api.resolveMissingMetadata(auth.validSession(scope = owner).bearer,
                            MetadataResolveRequestDto(identity.canonicalId, expected.title.ifBlank { "Sans titre" }, expected.displayArtistName.ifBlank { "Artiste inconnu" },
                                expected.displayAlbumTitle, expected.durationMs, isrcOnly = true))
                        requireCurrent()
                        if (result.error != null || result.meta?.partialFailure == true) error("Unconfirmed ISRC")
                        val data = result.data ?: error("Missing ISRC response")
                        if (data.status == "needs_review") status = "needs_review" else code = data.targetIsrc()
                    }
                    if (code != null && status != "needs_review") {
                        status = "resolved"
                        if (cloud != null && cloud.targetIsrc() == null) {
                            requireCurrent()
                            if (!networkAllowed()) { paused = true; break }
                            val stored = api.updateSyncFileMetadata(auth.validSession(scope = owner).bearer, cloud.trackId,
                                SyncedFileMetadataUpdateRequest(trackId = cloud.trackId, isrc = code,
                                    fillMissingOnly = true, expectedUpdatedAt = cloud.updatedAt))
                            requireCurrent()
                            val confirmed = stored.data
                            if (stored.error != null || stored.meta?.partialFailure == true || confirmed == null) error("Unconfirmed ISRC persistence")
                            if (confirmed.isrcConflict == true || mergeIsrc(code, confirmed.targetIsrc()).conflict) status = "needs_review"
                            else code = confirmed.targetIsrc() ?: error("ISRC not persisted")
                        }
                    }
                }
                ready.add(Update(state, expected, code, status))
            } catch (c: CancellationException) { throw c }
            catch (_: Exception) {
                persistReady()
                database.useWriterConnection { writer -> writer.immediateTransaction {
                    requireCurrent()
                    dao.save(state.copy(attempts = state.attempts + 1,
                        status = if (state.attempts + 1 >= MAX_ATTEMPTS) "unavailable" else "pending"))
                } }
                publish("waiting_provider")
                return@withContext // Provider failure never causes a request storm.
            }
        }
        persistReady()
        publish(when {
            paused -> "waiting_network"
            dao.pendingBatch(owner.userId, VERSION, 1).isEmpty() -> "completed"
            remote > 0 -> "throttled"
            else -> "running"
        })
    }
}
