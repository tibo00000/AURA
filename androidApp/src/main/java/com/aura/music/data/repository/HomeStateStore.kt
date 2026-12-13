package com.aura.music.data.repository

import com.aura.music.data.local.*
import com.aura.music.data.network.WeeklyMixData
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.time.*

sealed interface ResumeItem {
    data object Favorites : ResumeItem
    data class Playlist(val playlist: PlaylistListRow, val covers: List<String> = emptyList()) : ResumeItem
    data class Album(val album: AlbumBrowseRow) : ResumeItem
    data class Artist(val artist: ArtistBrowseRow) : ResumeItem
}

internal interface HomeDataSource {
    suspend fun resume(): List<ResumeItem>
    suspend fun likedCount(): Int
    suspend fun recent(): List<TrackListRow>
    suspend fun mix(exploration: Boolean, renew: Boolean = false): WeeklyMixData
    suspend fun localReady(mix: WeeklyMixData): Boolean
    suspend fun profiles()
}

internal data class HomeLocalState(
    val owner: Any? = null, val resume: List<ResumeItem>? = null,
    val likedCount: Int = 0, val recent: List<TrackListRow>? = null,
    val recentError: String? = null, val resumeError: String? = null,
)

internal data class HomeMixState(
    val owner: Any? = null, val data: WeeklyMixData? = null,
    val checking: Boolean = false, val error: String? = null,
    val localReady: Boolean = false, val confirmed: Boolean = false,
    val renewing: Boolean = false,
)

/** Session memory, owned by the repository rather than a disposable screen/cell.
 * All bookkeeping runs on Main; the source performs disk/network work on IO. */
internal class HomeStateStore(
    private val source: HomeDataSource, owners: StateFlow<Any?>,
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val _local = MutableStateFlow(HomeLocalState())
    val local = _local.asStateFlow()
    private val slots = List(2) { MutableStateFlow(HomeMixState()) }
    fun mix(exploration: Boolean): StateFlow<HomeMixState> = slots[if (exploration) 1 else 0].asStateFlow()
    private var owner: Any? = null
    private var initialized = false
    private val jobs = arrayOfNulls<Job>(2)
    private val checked = longArrayOf(Long.MIN_VALUE, Long.MIN_VALUE)
    private val revisions = longArrayOf(0, 0)
    private val pendingRefresh = booleanArrayOf(false, false)
    private val localJobs = arrayOfNulls<Job>(3)
    private val localPending = booleanArrayOf(false, false, false)
    private var profileJob: Job? = null
    private var profilesDirty = true
    private var recentChecked: Long? = null

    init {
        scope.launch {
            owners.collect { current ->
                if (initialized && owner == current) return@collect
                initialized = true
                owner = current
                jobs.forEach { it?.cancel() }; pendingRefresh.fill(false)
                localJobs.forEach { it?.cancel() }; localPending.fill(false); profileJob?.cancel()
                for (i in 0..1) {
                    revisions[i]++; checked[i] = Long.MIN_VALUE
                    slots[i].value = HomeMixState(owner = current)
                }
                recentChecked = null
                profilesDirty = true
                _local.value = HomeLocalState(owner = current)
                refreshLocal()
                if (current != null) updateProfiles()
            }
        }
    }

    fun refreshLocal(changed: Boolean = false) {
        val requestOwner = owner
        fun launchSection(index: Int, action: suspend () -> Unit) {
            if (localJobs[index]?.isActive == true) { if (changed) localPending[index] = true; return }
            localJobs[index] = scope.launch {
                try {
                    do {
                        localPending[index] = false
                        action()
                    } while (owner == requestOwner && localPending[index])
                }
                finally {
                    if (owner == requestOwner) localJobs[index] = null
                }
            }
        }
        launchSection(0) {
            try {
                val rows = source.resume()
                if (owner == requestOwner) _local.update { it.copy(resume = rows, resumeError = null) }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { if (owner == requestOwner) _local.update {
                it.copy(resumeError = "La bibliothèque n’a pas pu être relue.") } }
        }
        launchSection(1) {
            try {
                val count = source.likedCount()
                if (owner == requestOwner) _local.update { it.copy(likedCount = count) }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* Keep the last local count. */ }
        }
        if (requestOwner != null && (changed || recentChecked == null || now() - recentChecked!! >= 30_000)) launchSection(2) {
            try {
                val rows = source.recent()
                if (owner == requestOwner) {
                    recentChecked = now()
                    _local.update { it.copy(recent = rows, recentError = null) }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { if (owner == requestOwner) _local.update {
                it.copy(recentError = "Acquisitions cloud indisponibles. Réessaie avec une connexion.") } }
        }
    }

    fun updateProfiles() {
        profilesDirty = true
        profileJob?.cancel()
        val requestOwner = owner ?: return
        profileJob = scope.launch {
            delay(1_500) // Coalesce library writes, never delay the display.
            try {
                source.profiles()
                if (owner == requestOwner) {
                    profilesDirty = false
                    for (i in 0..1) refreshMix(i == 1, force = true)
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* GET state remains usable; retry on a later library change/visit. */ }
        }
    }

    fun ensureProfiles() {
        if (profilesDirty && profileJob?.isActive != true) updateProfiles()
    }

    fun refreshMix(exploration: Boolean, force: Boolean = false, renew: Boolean = false) {
        val i = if (exploration) 1 else 0
        val requestOwner = owner ?: return
        if (jobs[i]?.isActive == true && !renew) { if (force) pendingRefresh[i] = true; return }
        val old = slots[i].value
        val fresh = checked[i] != Long.MIN_VALUE && now() - checked[i] <
            if (old.data?.status in setOf("pending", "preparing")) 10_000 else 30_000
        if (!force && !renew && fresh && old.confirmed && !expired(old.data, now())) return
        if (renew) { jobs[i]?.cancel(); revisions[i]++; pendingRefresh[i] = false }
        val revision = revisions[i]
        fun current() = owner == requestOwner && revisions[i] == revision
        // A renew immediately invalidates the old generation, including local playback.
        slots[i].value = if (renew) HomeMixState(owner = requestOwner, checking = true, renewing = true)
            else old.copy(checking = true, confirmed = false, error = null, localReady = false)
        jobs[i] = scope.launch {
            try {
                val data = source.mix(exploration, renew)
                if (current()) {
                    checked[i] = now()
                    slots[i].value = HomeMixState(owner = requestOwner, data = data,
                        confirmed = !expired(data, now()))
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                val local = !renew && old.data?.let { source.localReady(it) } == true
                if (current()) slots[i].value = (if (renew) HomeMixState(owner = requestOwner) else old).copy(checking = false, confirmed = false,
                    renewing = false, localReady = local,
                    error = if (local) null else "Connexion nécessaire pour vérifier ce mix.")
            } finally {
                if (current()) {
                    jobs[i] = null
                    if (pendingRefresh[i]) {
                        pendingRefresh[i] = false
                        refreshMix(exploration, force = true)
                    }
                }
            }
        }
    }

    companion object {
        fun expired(data: WeeklyMixData?, now: Long): Boolean {
            if (data == null) return true
            val end = data.validUntil?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() }
                ?: runCatching { LocalDate.parse(data.week).plusWeeks(1).atTime(6, 0)
                    .atZone(ZoneId.of("Europe/Paris")).toInstant().toEpochMilli() }.getOrNull()
            return end == null || now >= end
        }
    }
}
