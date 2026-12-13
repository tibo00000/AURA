package com.aura.music.data.metadata

import android.os.SystemClock
import androidx.room3.immediateTransaction
import androidx.room3.useWriterConnection
import com.aura.music.core.AuthSessionManager
import com.aura.music.data.local.*
import com.aura.music.data.network.*
import com.aura.music.domain.identity.normalizeIsrc
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal data class IsrcHistoryProgress(val owner: AuthSessionManager.Scope, val total: Int,
    val checked: Int, val different: Int, val unavailable: Int, val phase: String)

/** Read-only catalogue checks. Version 3 user decisions and Track are never written here. */
internal class IsrcHistoryVerifier(
    private val database: AuraDatabase, private val auth: AuthSessionManager,
    private val api: AuraApiService, private val networkAllowed: suspend () -> Boolean,
    private val elapsed: () -> Long = SystemClock::elapsedRealtime,
) {
    companion object { const val VERSION = 4; const val BATCH_SIZE = 5 }
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }
    private val _progress = MutableStateFlow<IsrcHistoryProgress?>(null)
    val progress = _progress.asStateFlow()
    private var budgetOwner: AuthSessionManager.Scope? = null
    private var windowStart = 0L
    private var used = 0
    private val dao get() = database.metadataTransitionDao()
    fun clear() { _progress.value = null }
    private fun current(owner: AuthSessionManager.Scope) {
        if (!auth.isCurrent(owner)) throw CancellationException("History owner changed")
    }
    private fun decode(value: String?) = value?.let {
        runCatching { json.decodeFromString<IsrcReviewChoice>(it) }.getOrNull()
    }
    private fun checkSnapshot(value: String?) = value?.let {
        runCatching { json.decodeFromString<MetadataIsrcCheck>(it) }.getOrNull()
    }
    private suspend fun publish(owner: AuthSessionManager.Scope, phase: String) {
        val rows = dao.states(owner.userId, VERSION)
        current(owner)
        _progress.value = IsrcHistoryProgress(owner, rows.size, rows.count { it.status != "pending" },
            rows.count { it.status == "different_title" }, rows.count { it.status in setOf("unavailable", "unidentified", "needs_review") }, phase)
    }
    suspend fun pass(owner: AuthSessionManager.Scope) = withContext(Dispatchers.IO) { mutex.withLock {
        current(owner)
        val now = elapsed()
        if (budgetOwner != owner || now - windowStart >= 60_000) {
            budgetOwner = owner; windowStart = now; used = 0
        }
        dao.seedIsrcChecks(owner.userId)
        val completed = dao.states(owner.userId, VERSION).mapNotNull { state ->
            // Conflicts can concern this target's cloud state, rather than the code itself.
            checkSnapshot(state.choiceJson)?.takeIf { state.status in setOf("same_title", "different_title", "unidentified") }
                ?.let { it.isrc to (state.status to it.result) }
        }.toMap().toMutableMap()
        // A maximum of five rows per pass also bounds Room work when many tracks share one code.
        for (state in dao.pendingBatch(owner.userId, VERSION, BATCH_SIZE)) {
            current(owner)
            val expected = database.trackDao().getRawTrackById(state.trackId) ?: continue
            val code = normalizeIsrc(expected.isrc)
            var status = "unidentified"
            var found: IsrcReviewChoice? = null
            try {
                if (code != null) {
                    val original = decode(dao.state(owner.userId, LocalIsrcReviewCoordinator.VERSION, state.trackId)?.choiceJson)
                        ?.takeIf { it.isrc == code }
                    val cached = completed[code]
                    found = original ?: cached?.second
                    if (found == null && cached != null) status = cached.first
                    if (found == null && cached == null) {
                        if (used >= BATCH_SIZE) { publish(owner, "throttled"); return@withLock }
                        if (!networkAllowed()) { publish(owner, "waiting_network"); return@withLock }
                        used++
                        val response = api.resolveMissingMetadata(auth.validSession(scope = owner).bearer,
                            MetadataResolveRequestDto(expected.id, expected.title, expected.displayArtistName,
                                isrc = code, isrcOnly = true, lookupIsrc = true))
                        current(owner)
                        check(response.error == null && response.meta?.partialFailure != true)
                        val result = response.data ?: error("Missing catalogue response")
                        val catalogueId = result.catalogueTrackId
                        val catalogueTitle = result.title
                        status = when {
                            result.reason == "isrc_conflict" || (normalizeIsrc(result.isrc) != null && normalizeIsrc(result.isrc) != code) -> "needs_review"
                            result.status == "unidentified" -> "unidentified"
                            result.status == "needs_review" -> "needs_review"
                            result.status == "resolved" && normalizeIsrc(result.isrc) == code &&
                                !catalogueTitle.isNullOrBlank() && result.artists.isNotEmpty() && !catalogueId.isNullOrBlank() -> {
                                found = IsrcReviewChoice(catalogueId, catalogueTitle, result.artists.joinToString(", ") { it.name },
                                    result.albumTitle, result.durationMs?.takeIf { it in 0..Int.MAX_VALUE }?.toInt(), code)
                                "resolved"
                            }
                            // An old server can return a known ISRC without performing this new lookup.
                            else -> "unavailable"
                        }
                    }
                    if (found != null) status = if (hasDifferentTitle(expected.title, found.title)) "different_title" else "same_title"
                }
                save(owner, state, expected, status, found)
                if (code != null) completed[code] = status to found
            } catch (c: CancellationException) { throw c }
            catch (_: Exception) {
                save(owner, state, expected, if (state.attempts + 1 >= 3) "unavailable" else "pending", null)
                publish(owner, "waiting_provider"); return@withLock
            }
        }
        publish(owner, if (dao.pendingBatch(owner.userId, VERSION, 1).isEmpty()) "completed" else "throttled")
    } }
    private suspend fun save(owner: AuthSessionManager.Scope, state: MetadataTransitionStateEntity,
        expected: TrackEntity, status: String, choice: IsrcReviewChoice?) {
        database.useWriterConnection { writer -> writer.immediateTransaction {
            current(owner)
            if (database.trackDao().getRawTrackById(expected.id) != expected || dao.state(owner.userId, VERSION, expected.id) != state) return@immediateTransaction
            dao.save(state.copy(status = status, attempts = state.attempts + 1,
                choiceJson = normalizeIsrc(expected.isrc)?.let { json.encodeToString(MetadataIsrcCheck(it, choice)) }, decidedAt = System.currentTimeMillis()))
        } }
    }
}
