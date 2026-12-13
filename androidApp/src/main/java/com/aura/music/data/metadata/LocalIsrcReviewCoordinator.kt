package com.aura.music.data.metadata

import androidx.room3.immediateTransaction
import androidx.room3.useWriterConnection
import com.aura.music.core.AuthSessionManager
import com.aura.music.data.local.*
import com.aura.music.data.network.*
import com.aura.music.data.playlist.PlaylistRecordingIdentity
import com.aura.music.domain.identity.normalizeIsrc
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** One snapshot, bounded catalogue work, durable decisions. Never edits the audio resource. */
internal class LocalIsrcReviewCoordinator(
    private val database: AuraDatabase,
    private val auth: AuthSessionManager,
    private val api: AuraApiService,
    private val cloudInventory: suspend () -> List<SyncedFileResponseData>,
    private val networkAllowed: suspend () -> Boolean,
    private val onChanged: () -> Unit,
    private val refreshedCloudInventory: suspend () -> List<SyncedFileResponseData> = cloudInventory,
) {
    companion object { const val VERSION = 3; const val BATCH_SIZE = 5 }
    private class ReviewRequired(message: String) : IllegalStateException(message)
    private val mutex = Mutex()
    private val _progress = MutableStateFlow<IsrcEnrichmentProgress?>(null)
    val progress = _progress.asStateFlow()
    private val historyVerifier = IsrcHistoryVerifier(database, auth, api, networkAllowed)
    val historyProgress = historyVerifier.progress
    suspend fun verifyHistory(owner: AuthSessionManager.Scope) = historyVerifier.pass(owner)
    private val searches = linkedMapOf<String, List<TrackSummary>>()
    private val details = linkedMapOf<String, MetadataResolveResultDto>()
    private var cacheOwner: AuthSessionManager.Scope? = null
    private val choiceJson = Json { ignoreUnknownKeys = true }
    private val dao get() = database.metadataTransitionDao()

    fun clear() { _progress.value = null; historyVerifier.clear() }
    private fun requireCurrent(owner: AuthSessionManager.Scope) {
        if (!auth.isCurrent(owner)) throw CancellationException("Review owner changed")
    }
    private fun useOwner(owner: AuthSessionManager.Scope) {
        requireCurrent(owner)
        if (cacheOwner != owner) { searches.clear(); details.clear(); cacheOwner = owner }
    }
    private suspend fun publish(owner: AuthSessionManager.Scope, phase: String) {
        val counts = dao.progress(owner.userId, VERSION)
        requireCurrent(owner)
        _progress.value = IsrcEnrichmentProgress(owner, phase, counts.total, counts.analysed,
            counts.added, counts.review, localReview = true)
    }
    private suspend fun prepare(owner: AuthSessionManager.Scope): Boolean {
        requireCurrent(owner)
        if (dao.hasRun(owner.userId, IsrcEnrichmentCoordinator.VERSION) == 0 ||
            dao.pendingBatch(owner.userId, IsrcEnrichmentCoordinator.VERSION, 1).isNotEmpty()) return false
        database.useWriterConnection { writer -> writer.immediateTransaction {
            requireCurrent(owner)
            if (dao.hasRun(owner.userId, VERSION) == 0) {
                dao.seedMissingIsrc(owner.userId, VERSION)
                dao.beginRun(MetadataTransitionRunEntity(owner.userId, VERSION))
            }
        } }
        return true
    }

    suspend fun pass(owner: AuthSessionManager.Scope) = withContext(Dispatchers.IO) { mutex.withLock {
        useOwner(owner)
        if (!prepare(owner)) return@withLock
        val pending = dao.pendingBatch(owner.userId, VERSION, BATCH_SIZE)
        if (pending.isEmpty()) { publish(owner, "completed"); return@withLock }
        if (!networkAllowed()) { publish(owner, "waiting_network"); return@withLock }
        publish(owner, "throttled")
        var clouds: List<SyncedFileResponseData>? = null
        for (state in pending) {
            requireCurrent(owner)
            val expected = database.trackDao().getRawTrackById(state.trackId) ?: continue
            try {
                if (normalizeIsrc(expected.isrc) != null) { save(owner, state, expected, null, "already_known"); continue }
                // Failed exact references/contradictions require a human, never a new text guess.
                if (PlaylistRecordingIdentity.parse(expected.id) != null) {
                    save(owner, state, expected, null, "needs_review"); continue
                }
                val candidates = searchLocked(owner, "${expected.title} ${expected.displayArtistName}")
                val candidate = LocalIsrcMatching.uniqueCandidate(expected, candidates)
                val detail = candidate?.takeIf { PlaylistRecordingIdentity.parse(it.id)?.provider == "deezer" }?.let { detailLocked(owner, it) }
                if (detail == null || !LocalIsrcMatching.confirmed(expected, detail)) {
                    save(owner, state, expected, null, "needs_review")
                } else {
                    if (clouds == null) clouds = cloudInventory().also { requireCurrent(owner) }
                    applyCode(owner, state, expected, detail, clouds!!, candidate!!, automatic = true)
                }
            } catch (c: CancellationException) { throw c }
            catch (_: ReviewRequired) { save(owner, state, expected, null, "needs_review") }
            catch (_: Exception) {
                save(owner, state, expected, null,
                    if (state.attempts + 1 >= IsrcEnrichmentCoordinator.MAX_ATTEMPTS) "needs_review" else "pending")
                publish(owner, "waiting_provider")
                return@withLock
            }
        }
        publish(owner, if (dao.pendingBatch(owner.userId, VERSION, 1).isEmpty()) "completed" else "throttled")
    } }

    suspend fun reviewTracks(owner: AuthSessionManager.Scope): List<TrackEntity> = withContext(Dispatchers.IO) { mutex.withLock {
        useOwner(owner)
        if (!prepare(owner)) return@withLock emptyList()
        // Changed rows are explicitly reviewed again, not silently auto-attributed.
        dao.reviewTracks(owner.userId, VERSION, 100).also { requireCurrent(owner) }
    } }

    suspend fun search(owner: AuthSessionManager.Scope, query: String): List<TrackSummary> =
        withContext(Dispatchers.IO) { mutex.withLock {
            useOwner(owner)
            searchLocked(owner, query).filter { PlaylistRecordingIdentity.parse(it.id)?.provider == "deezer" }.distinctBy { it.id }
        } }

    suspend fun processedTracks(owner: AuthSessionManager.Scope, query: String = "", onlyDifferent: Boolean = false): List<IsrcReviewEntry> =
        withContext(Dispatchers.IO) { mutex.withLock {
            useOwner(owner)
            dao.processedTracks(owner.userId, VERSION, query.trim().take(200), 100, onlyDifferent).map { row ->
                IsrcReviewEntry(row.track, row.status,
                    row.choiceJson?.let { runCatching { choiceJson.decodeFromString<IsrcReviewChoice>(it) }.getOrNull() }, row.decidedAt,
                    row.lookupJson?.let { runCatching { choiceJson.decodeFromString<MetadataIsrcCheck>(it).result }.getOrNull() }
                        ?.takeIf { normalizeIsrc(it.isrc) == normalizeIsrc(row.track.isrc) }, row.lookupStatus)
            }.also { requireCurrent(owner) }
        } }

    private suspend fun searchLocked(owner: AuthSessionManager.Scope, query: String): List<TrackSummary> {
        requireCurrent(owner)
        check(networkAllowed()) { "La recherche en ligne est en pause. Vérifiez la connexion et les paramètres." }
        val key = query.trim().take(300)
        require(key.isNotBlank()) { "Saisissez un titre et un artiste." }
        searches[key]?.let { return it }
        val response = api.search(key, limitTracks = 25, limitArtists = 1, limitAlbums = 1)
        requireCurrent(owner)
        check(response.error == null && response.meta?.partialFailure != true) { "Catalogue indisponible. Réessayez plus tard." }
        val rows = response.data?.tracks ?: error("Réponse catalogue incomplète.")
        // Only exact Deezer detail resolution is supported here; no fallback text resolution.
        if (searches.size >= 32) searches.remove(searches.keys.first())
        searches[key] = rows
        return rows
    }

    private suspend fun detailLocked(owner: AuthSessionManager.Scope, candidate: TrackSummary): MetadataResolveResultDto {
        check(networkAllowed()) { "La recherche en ligne est en pause." }
        requireCurrent(owner)
        val ref = PlaylistRecordingIdentity.parse(candidate.id)?.takeIf { it.provider == "deezer" }
            ?: error("Référence catalogue non prise en charge.")
        details[ref.canonicalId]?.let { return validateDetail(candidate, it) }
        val response = api.resolveMissingMetadata(auth.validSession(scope = owner).bearer,
            MetadataResolveRequestDto(ref.canonicalId, candidate.title, candidate.displayArtistName, isrcOnly = true))
        requireCurrent(owner)
        check(response.error == null && response.meta?.partialFailure != true) { "Détail catalogue indisponible. Réessayez." }
        val detail = response.data ?: error("Détail catalogue incomplet.")
        validateDetail(candidate, detail)
        if (details.size >= 64) details.remove(details.keys.first())
        details[ref.canonicalId] = detail
        return detail
    }

    private fun validateDetail(candidate: TrackSummary, detail: MetadataResolveResultDto): MetadataResolveResultDto {
        if (normalizeIsrc(candidate.isrc) != null && normalizeIsrc(detail.isrc) != null &&
            normalizeIsrc(candidate.isrc) != normalizeIsrc(detail.isrc)) throw ReviewRequired("Les codes du catalogue se contredisent. Vérifiez un autre résultat.")
        return detail
    }

    suspend fun confirm(owner: AuthSessionManager.Scope, expected: TrackEntity, candidate: TrackSummary) =
        withContext(Dispatchers.IO) { mutex.withLock {
            useOwner(owner)
            val state = dao.state(owner.userId, VERSION, expected.id)
                ?: error("Ce morceau ne fait pas partie de cette vérification.")
            check(state.status in setOf("needs_review", "skipped_changed", "resolved", "left_without_isrc")) { "Ce morceau ne peut pas être corrigé." }
            val detail = detailLocked(owner, candidate)
            check(detail.status == "resolved" && normalizeIsrc(detail.isrc) != null) { "Ce résultat ne fournit pas d'ISRC. Choisissez un autre résultat ou laissez le morceau sans ISRC." }
            val clouds = (if (normalizeIsrc(expected.isrc) != null) refreshedCloudInventory() else cloudInventory())
                .also { requireCurrent(owner) }
            applyCode(owner, state, expected, detail, clouds, candidate,
                allowReplacement = state.status == "resolved")
            publish(owner, if (dao.pendingBatch(owner.userId, VERSION, 1).isEmpty()) "completed" else "throttled")
        } }

    suspend fun leaveWithoutIsrc(owner: AuthSessionManager.Scope, expected: TrackEntity) = withContext(Dispatchers.IO) { mutex.withLock {
        useOwner(owner)
        val state = dao.state(owner.userId, VERSION, expected.id) ?: error("Morceau absent de la vérification.")
        check(state.status in setOf("needs_review", "skipped_changed", "left_without_isrc")) { "Choisissez un nouvel enregistrement pour corriger un ISRC existant." }
        check(save(owner, state, expected, null, "left_without_isrc")) { "Le morceau a changé. Rechargez la liste." }
        publish(owner, if (dao.pendingBatch(owner.userId, VERSION, 1).isEmpty()) "completed" else "throttled")
    } }

    private suspend fun applyCode(owner: AuthSessionManager.Scope, state: MetadataTransitionStateEntity,
        expected: TrackEntity, detail: MetadataResolveResultDto, clouds: List<SyncedFileResponseData>,
        candidate: TrackSummary, automatic: Boolean = false, allowReplacement: Boolean = false) {
        val code = normalizeIsrc(detail.isrc) ?: error("ISRC absent.")
        val previous = normalizeIsrc(expected.isrc)
        requireCurrent(owner)
        check(database.trackDao().getRawTrackById(expected.id) == expected) { "Le morceau a changé. Rechargez la liste." }
        check(previous == null || allowReplacement) { "Un ISRC est déjà présent." }
        // An audio link never supplies the target ID. Exact target only, remote acknowledgement first.
        val targetClouds = clouds.filter { it.trackId == expected.id }
        check(targetClouds.size <= 1) { "Plusieurs références cloud contradictoires. Vérification nécessaire." }
        val cloud = targetClouds.singleOrNull()
        if (cloud != null) {
            val cloudCode = cloud.targetIsrc()
            val replacing = allowReplacement && previous != null && cloudCode == previous && cloudCode != code
            if (cloudCode != null && cloudCode != code && !replacing) throw ReviewRequired("Un autre ISRC est présent dans le cloud. Rechargez la liste avant de corriger.")
            if (cloudCode == null || replacing) {
                check(networkAllowed()) { "Connexion en pause." }
                val response = api.updateSyncFileMetadata(auth.validSession(scope = owner).bearer, expected.id,
                    SyncedFileMetadataUpdateRequest(trackId = expected.id, isrc = code,
                        fillMissingOnly = !replacing, expectedUpdatedAt = cloud.updatedAt,
                        replaceIsrc = replacing, expectedIsrc = if (replacing) previous else null))
                requireCurrent(owner)
                check(response.error == null && response.meta?.partialFailure != true &&
                    response.data?.isrcConflict != true && response.data?.targetIsrc() == code) { "L'ISRC n'a pas été confirmé dans le cloud. Réessayez." }
            }
        }
        val choice = IsrcReviewChoice(candidate.id, candidate.title, candidate.displayArtistName,
            candidate.displayAlbumTitle, candidate.durationMs, code, automatic)
        check(save(owner, state, expected, code, "resolved", choice, allowReplacement)) { "Le morceau a changé. Rechargez la liste." }
    }

    private suspend fun save(owner: AuthSessionManager.Scope, state: MetadataTransitionStateEntity,
        expected: TrackEntity, code: String?, status: String, choice: IsrcReviewChoice? = null,
        allowReplacement: Boolean = false): Boolean {
        var changed = false
        var applied = false
        database.useWriterConnection { writer -> writer.immediateTransaction {
            requireCurrent(owner)
            val live = database.trackDao().getRawTrackById(expected.id) ?: return@immediateTransaction
            applied = live == expected
            if (applied && code != null && (normalizeIsrc(live.isrc) == null || allowReplacement) && code != live.isrc) {
                if (allowReplacement) check(database.trackDao().replaceConfirmedIsrc(live.id, live.isrc, code, System.currentTimeMillis()) == 1) {
                    "Le morceau a changé. Rechargez la liste."
                } else database.trackDao().upsertTrack(live.copy(isrc = code, updatedAt = System.currentTimeMillis()))
                changed = true
            }
            // A stale correction keeps its former decision/snapshot and never becomes a new automatic job.
            val terminal = if (applied) status else if (state.status in setOf("resolved", "left_without_isrc")) state.status else "skipped_changed"
            dao.save(state.copy(status = terminal, attempts = state.attempts + 1,
                choiceJson = if (applied && choice != null) choiceJson.encodeToString(choice) else state.choiceJson,
                decidedAt = if (applied && status in setOf("resolved", "left_without_isrc")) System.currentTimeMillis() else state.decidedAt))
            if (applied && choice != null) dao.save(MetadataTransitionStateEntity(owner.userId, expected.id,
                IsrcHistoryVerifier.VERSION, if (hasDifferentTitle(expected.title, choice.title)) "different_title" else "same_title",
                choiceJson = choiceJson.encodeToString(MetadataIsrcCheck(choice.isrc, choice)), decidedAt = System.currentTimeMillis()))
        } }
        if (changed) { requireCurrent(owner); onChanged() }
        return applied
    }
}
