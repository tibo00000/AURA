package com.aura.music.domain.player

import android.content.Context
import com.aura.music.core.AuthSessionManager
import com.aura.music.data.local.TrackListRow
import com.aura.music.data.network.SyncedFileResponseData
import com.aura.music.ui.utils.TrackLookupIndex
import com.aura.music.ui.utils.withMusicalCloudResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** One index snapshot per playback owner, built on demand; never starts an indexation at application launch. */
class MusicalPlaybackResources(
    private val context: Context,
    private val owner: () -> AuthSessionManager.Scope?,
    private val revision: () -> Long,
    private val files: () -> List<SyncedFileResponseData>,
    private val localRows: suspend () -> List<TrackListRow>,
    private val rememberTargets: suspend (List<QueuedTrack>, () -> Boolean) -> Unit,
    val changes: Flow<Any>,
    private val localResourceRevision: suspend (String) -> String? = { null },
) {
    private val mutex = Mutex()
    private var cachedOwner: AuthSessionManager.Scope? = null
    private var cachedRevision = Long.MIN_VALUE
    private var cachedFiles: List<SyncedFileResponseData>? = null
    private var cachedIndex = TrackLookupIndex.EMPTY

    private fun preferenceKey(scope: AuthSessionManager.Scope?) = "explicit:" + (scope?.userId ?: "local")
    private fun preferences() = context.getSharedPreferences("playback_audio_choices", Context.MODE_PRIVATE)

    suspend fun explicitReplacement(trackId: String, expectedOwner: AuthSessionManager.Scope? = owner()) = withContext(Dispatchers.IO) {
        val scope = expectedOwner
        mutex.withLock {
            checkOwner(scope)
            val key = preferenceKey(scope)
            val values = preferences().getStringSet(key, emptySet()).orEmpty() + trackId
            checkOwner(scope)
            check(preferences().edit().putStringSet(key, values).commit())
            cachedRevision = Long.MIN_VALUE
        }
    }

    suspend fun prepare(targets: List<QueuedTrack>, remember: Boolean = true): List<QueuedTrack> {
        if (targets.isEmpty()) return emptyList()
        val scope = owner()
        val explicit = withContext(Dispatchers.IO) {
            preferences().getStringSet(preferenceKey(scope), emptySet()).orEmpty().toSet()
        }
        val index = mutex.withLock {
            while (true) {
                currentCoroutineContext().ensureActive()
                checkOwner(scope)
                val version = revision()
                val snapshot = files()
                if (cachedOwner == scope && cachedRevision == version && cachedFiles === snapshot) break
                val rows = localRows()
                val built = TrackLookupIndex.buildAsync(rows, snapshot)
                currentCoroutineContext().ensureActive()
                checkOwner(scope)
                if (revision() != version || files() !== snapshot) continue
                cachedOwner = scope; cachedRevision = version; cachedFiles = snapshot; cachedIndex = built
                break
            }
            Triple(cachedIndex, cachedRevision, cachedFiles)
        }
        val result = withContext(Dispatchers.Default) {
            targets.map {
                currentCoroutineContext().ensureActive()
                it.withMusicalCloudResource(index.first, allowEquivalence = it.trackId !in explicit)
            }
        }
        val stamps = withContext(Dispatchers.IO) {
            result.filter { it.isAutomaticAudioSource && it.contentUri != null }
                .mapNotNull { it.playlistCloudTrackId }.distinct().associateWith { localResourceRevision(it) }
        }
        val versioned = withContext(Dispatchers.Default) { result.map {
            val stamp = stamps[it.playlistCloudTrackId]
            if (stamp != null) it.copy(automaticAudioSourceRevision = "local:$stamp") else it
        } }
        checkOwner(scope)
        if (revision() != index.second || files() !== index.third)
            throw kotlinx.coroutines.CancellationException("L’inventaire audio a changé")
        if (remember) rememberTargets(versioned.filter { it.isAutomaticAudioSource && it.playlistCloudAvailable == true }) { owner() == scope }
        checkOwner(scope)
        return versioned
    }

    private fun checkOwner(scope: AuthSessionManager.Scope?) {
        if (owner() != scope) throw kotlinx.coroutines.CancellationException("La session audio a changé")
    }
}
