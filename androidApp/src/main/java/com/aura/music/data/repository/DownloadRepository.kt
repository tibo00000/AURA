package com.aura.music.data.repository

import com.aura.music.domain.identity.mergeIsrc
import com.aura.music.domain.identity.normalizeIsrc
import android.content.Context
import android.net.Uri
import android.util.Log
import com.aura.music.core.AuthSessionManager
import com.aura.music.data.local.AuraDatabase
import com.aura.music.data.local.ArtistEntity
import com.aura.music.data.local.AlbumEntity
import com.aura.music.data.local.TrackEntity
import com.aura.music.data.local.DownloadJobEntity
import com.aura.music.data.local.DownloadJobRowModel
import com.aura.music.data.local.TrackMediaLinkEntity
import com.aura.music.data.media.MediaLinkResolver
import com.aura.music.data.media.TrackMediaCoordinator
import com.aura.music.data.local.TrackListRow
import com.aura.music.data.network.AuraApiService
import com.aura.music.data.network.DownloadRequestDto
import com.aura.music.data.network.SourceHintDto
import com.aura.music.data.network.CookieUploadRequestDto
import com.aura.music.data.network.DownloadJobListResponseData
import com.aura.music.data.network.ResolveDownloadRequestDto
import com.aura.music.data.network.ReassignAudioRequestDto
import com.aura.music.data.network.YtmCandidateDto
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.call.body
import io.ktor.client.statement.bodyAsChannel
import io.ktor.utils.io.jvm.javaio.toInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.room3.useWriterConnection
import androidx.room3.immediateTransaction
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.UUID

data class DownloadResolutionAlert(
    val count: Int,
    val singleJobId: String? = null,
    val singleTitle: String? = null
)

data class ScopedAudioReplacement(val trackId: String, val owner: AuthSessionManager.Scope?)
data class OwnedDownloadJobs(val owner: AuthSessionManager.Scope, val ids: Set<String>)

internal enum class AudioVersionRefresh { APPLIED, ALREADY_APPLIED, FAILED }

/**
 * Repository to orchestrate background downloads of tracks from the AURA backend.
 *
 * Implements Phase 3 repository & sync rules:
 * - Creates local entities dynamically when requesting a download of an online track.
 * - Submits download job requests to the backend.
 * - Polls progress of active download jobs at regular intervals.
 * - Streams succeeded audio files to local private storage (context.filesDir/downloads/).
 * - Updates Room persistent layers for offline play.
 */
class DownloadRepository(
    private val database: AuraDatabase,
    private val apiService: AuraApiService,
    private val context: Context,
    private val authSessionManagerProvider: () -> AuthSessionManager = { AuthSessionManager.getInstance(context) }
) {
    private val repositoryScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var isPolling = false
    private val consecutiveFailures = java.util.concurrent.ConcurrentHashMap<String, Int>()

    private val _downloadSuccessFlow = MutableSharedFlow<String>(extraBufferCapacity = 64)
    val downloadSuccessFlow = _downloadSuccessFlow.asSharedFlow()

    private val _ownedDownloadJobs = kotlinx.coroutines.flow.MutableStateFlow<OwnedDownloadJobs?>(null)
    val ownedDownloadJobs = _ownedDownloadJobs.asStateFlow()

    private fun rememberOwnedJobs(owner: AuthSessionManager.Scope, ids: Set<String>) {
        if (!authSessionManagerProvider().isCurrent(owner)) return
        _ownedDownloadJobs.update { previous ->
            val before = previous?.takeIf { it.owner == owner }?.ids.orEmpty()
            OwnedDownloadJobs(owner, before + ids)
        }
    }

    private val _audioVersionReassignedFlow = MutableSharedFlow<String>(extraBufferCapacity = 64)
    val audioVersionReassignedFlow = _audioVersionReassignedFlow.asSharedFlow()
    private val _scopedAudioVersionReassignedFlow = MutableSharedFlow<ScopedAudioReplacement>(extraBufferCapacity = 64)
    val scopedAudioVersionReassignedFlow = _scopedAudioVersionReassignedFlow.asSharedFlow()

    private val _audioVersionRefreshFailedFlow = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val audioVersionRefreshFailedFlow = _audioVersionRefreshFailedFlow.asSharedFlow()

    private val _resolutionAlertFlow = MutableSharedFlow<DownloadResolutionAlert>(extraBufferCapacity = 64)
    val resolutionAlertFlow = _resolutionAlertFlow.asSharedFlow()

    private val notifiedResolutionJobIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val manualReassignmentJobIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private var isFirstPollingSnapshot = true
    private val jobTrackTitles = java.util.concurrent.ConcurrentHashMap<String, String>()

    companion object {
        private const val TAG = "DownloadRepository"
    }

    /**
     * Translates technical and backend error codes into user-friendly explanations.
     */
    fun mapFriendlyErrorMessage(errorCode: String?, rawMessage: String?): String {
        val lowerMsg = rawMessage?.lowercase() ?: ""
        val lowerCode = errorCode?.lowercase() ?: ""
        return when {
            lowerCode == "soundcloud_preview_only" ->
                "Extrait de 30 s uniquement sur SoundCloud. Choisissez une autre version."
            lowerCode == "provider_rate_limited" ->
                "Trop de requêtes vers la source audio (HTTP 429). Réessayez dans un instant."
            lowerCode == "provider_forbidden" ->
                "Flux audio refusé par la source (HTTP 403). Réessayez ou changez de version."
            lowerCode == "provider_network_error" ->
                "Erreur réseau lors de la récupération audio. Réessayez."
            lowerCode == "provider_upstream_5xx" ->
                "La source audio est temporairement indisponible. Réessayez plus tard."
            lowerCode == "video_geo_restricted" ->
                "Ce titre est bloqué géographiquement sur la source sélectionnée."
            lowerCode == "video_age_or_private" ->
                "Cette vidéo est privée ou restreinte. Essayez une autre version ou SoundCloud."
            lowerCode == "video_unavailable" ->
                "Cette vidéo n'est plus disponible. Essayez une autre version ou SoundCloud."
            lowerCode == "format_unavailable" ->
                "Aucun format audio exploitable sur cette source. Essayez une autre version."
            lowerCode == "js_solver_failed" ->
                "Échec du déchiffrement lecteur YouTube côté serveur."
            lowerCode == "ffmpeg_postprocess_failed" ->
                "Erreur de conversion audio (FFmpeg) sur le serveur."
            lowerCode == "deezer_metadata_failed" ->
                "Impossible de récupérer les métadonnées Deezer du titre."
            lowerCode == "empty_audio_output" ->
                "Le fichier audio généré est vide. Réessayez."
            lowerCode.contains("bot") || lowerMsg.contains("bot") || lowerMsg.contains("sign in") || lowerMsg.contains("cookie") ->
                "YouTube a bloqué la requête anti-robot. Vos cookies YouTube sont peut-être expirés ou manquants."
            lowerCode.contains("po_token") || lowerMsg.contains("po_token") ->
                "Le jeton PO-Token YouTube a expiré. Une mise à jour du serveur est nécessaire."
            lowerCode.contains("timeout") || lowerCode.contains("504") || lowerMsg.contains("timed out") || lowerMsg.contains("timeout") || lowerMsg.contains("504") ->
                "Délai d'attente dépassé lors du téléchargement audio. Réessayez."
            lowerCode == "polling_failed" ->
                "Le serveur ne répond pas après plusieurs tentatives. Vérifiez la connexion."
            lowerCode == "fetch_error" || lowerMsg.contains("récupérer le fichier") ->
                "Impossible de télécharger le fichier audio final depuis le serveur VPS."
            lowerCode.contains("no_match") || lowerMsg.contains("not found") ->
                "Aucune version audio correspondante n'a été trouvée sur YouTube Music."
            !rawMessage.isNullOrBlank() ->
                rawMessage
            else ->
                "Une erreur inattendue est survenue pendant le téléchargement."
        }
    }

    private fun parseIsoDateToEpoch(isoString: String?, fallback: Long = System.currentTimeMillis()): Long {
        if (isoString.isNullOrBlank()) return fallback
        return try {
            java.time.Instant.parse(isoString).toEpochMilli()
        } catch (e: Exception) {
            fallback
        }
    }

    /**
     * Ensures the background polling loop is active as long as there are pending jobs.
     */
    fun ensurePollingStarted(userToken: String) {
        if (isPolling) return
        repositoryScope.launch {
            startPolling(userToken)
        }
    }


    /**
     * Trigger a new download for an online track.
     * Inserts temporary entities in the local Room DB to preserve referential integrity,
     * calls the AURA backend API to enqueue a download job, and saves the job state in Room.
     */
    fun triggerDownload(
        trackId: String,
        title: String,
        artistName: String,
        albumTitle: String?,
        coverUri: String?,
        userToken: String,
        isrc: String? = null,
        expectedScope: AuthSessionManager.Scope? = null,
    ): Flow<Result<Unit>> = flow {
        try {
            fun requireOwner() { expectedScope?.let { authSessionManagerProvider().requireCurrent(it) } }
            requireOwner()
            var targetIsrc = normalizeIsrc(isrc)
            val now = System.currentTimeMillis()
            val slugArtist = normalize(artistName)
            val artistId = "artist:$slugArtist"
            val albumId = albumTitle?.let { "album:$slugArtist:${normalize(it)}" }

            // 1. Ensure local relational structure is satisfied (Room constraints)
            database.useWriterConnection { transactor ->
                transactor.immediateTransaction {
                    requireOwner()
                    // Ensure Artist exists
                    if (database.artistDao().getArtistDetail(artistId) == null) {
                        database.artistDao().upsertArtists(
                            listOf(
                                ArtistEntity(
                                    id = artistId,
                                    name = artistName,
                                    normalizedName = slugArtist,
                                    pictureUri = null,
                                    artworkOrigin = "unknown",
                                    artworkLastResolvedAt = null,
                                    summary = null,
                                    createdAt = now,
                                    updatedAt = now
                                )
                            )
                        )
                    }

                    // Ensure Album exists if specified
                    if (albumId != null && albumTitle != null) {
                        if (database.albumDao().getAlbumDetail(albumId) == null) {
                            database.albumDao().upsertAlbums(
                                listOf(
                                    AlbumEntity(
                                        id = albumId,
                                        primaryArtistId = artistId,
                                        title = albumTitle,
                                        normalizedTitle = normalize(albumTitle),
                                        coverUri = coverUri,
                                        artworkOrigin = "unknown",
                                        artworkLastResolvedAt = null,
                                        releaseDate = null,
                                        trackCount = null,
                                        createdAt = now,
                                        updatedAt = now
                                    )
                                )
                            )
                        }
                    }

                    // Ensure Track exists
                    val existingTarget = database.trackDao().getRawTrackById(trackId)
                    targetIsrc = mergeIsrc(existingTarget?.isrc, isrc).value
                    if (existingTarget != null && targetIsrc != existingTarget.isrc) {
                        database.trackDao().upsertTrack(existingTarget.copy(isrc = targetIsrc, updatedAt = now))
                    }
                    if (existingTarget == null) {
                        database.trackDao().upsertTrack(
                            TrackEntity(
                                id = trackId,
                                isrc = targetIsrc,
                                primaryArtistId = artistId,
                                albumId = albumId,
                                title = title,
                                normalizedTitle = normalize(title),
                                displayArtistName = artistName,
                                displayAlbumTitle = albumTitle,
                                durationMs = null,
                                coverUri = coverUri,
                                canonicalAudioSourceType = "cloud_only",
                                isLiked = false,
                                isDownloadedByAura = false,
                                isExplicit = null,
                                popularity = null,
                                genresJson = null,
                                createdAt = now,
                                updatedAt = now
                            )
                        )
                    }
                    requireOwner()
                }
            }

            // 2. Submit download request to backend
            requireOwner()
            val response = apiService.createDownload(
                token = userToken,
                request = DownloadRequestDto(
                    trackId = trackId,
                    sourceHint = SourceHintDto(
                        isrc = targetIsrc,
                        providerName = "youtube",
                        providerTrackId = trackId,
                        title = title,
                        artistName = artistName,
                        albumTitle = albumTitle,
                        coverUri = coverUri
                    )
                )
            )

            val createData = response.data
            requireOwner()
            if (createData == null) {
                val errorMsg = response.error?.message ?: "Erreur de soumission du téléchargement"
                emit(Result.failure(Exception(errorMsg)))
                return@flow
            }

            jobTrackTitles[createData.jobId] = title

            // 3. Persist the download job in local Room database
            val jobEntity = DownloadJobEntity(
                id = createData.jobId,
                trackId = trackId,
                providerName = "aura_backend",
                status = createData.status,
                progressPercent = 0f,
                createdAt = now,
                updatedAt = now
            )
            database.useWriterConnection { writer -> writer.immediateTransaction {
                requireOwner()
                database.downloadJobDao().upsert(jobEntity)
            } }
            expectedScope?.let { rememberOwnedJobs(it, setOf(createData.jobId)) }

            // Auto-start polling in repository background scope
            ensurePollingStarted(userToken)

            emit(Result.success(Unit))
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (e: Exception) {
            Log.e(TAG, "Error triggering download for track $trackId", e)
            emit(Result.failure(e))
        }
    }.flowOn(Dispatchers.IO)

    /**
     * Start the background polling loop for any queued or running jobs.
     * Uses batch listDownloads polling (1 network request for all jobs) every 2s to avoid server connection exhaustion.
     * Automatically exits when there are no active jobs left.
     */
    suspend fun startPolling(userToken: String) = withContext(Dispatchers.IO) {
        val auth = authSessionManagerProvider()
        val pollingAnchor = auth.authorize(userToken)
        if (isPolling) return@withContext
        isPolling = true
        Log.d(TAG, "Starting active download jobs polling loop (batch-optimized)")
        try {
            while (isPolling) {
                val activeJobs = database.downloadJobDao().getActiveJobs()
                if (activeJobs.isEmpty()) {
                    Log.d(TAG, "No active download jobs remaining, stopping polling loop automatically.")
                    break
                }

                val lease = auth.validSession()
                if (!auth.isCurrent(pollingAnchor)) break
                val currentToken = lease.bearer
                try {
                    val response = apiService.listDownloads(token = currentToken, limit = 50)
                    val items = response.data?.items
                    if (items != null && response.error == null && response.meta?.partialFailure != true) {
                        if (!auth.isCurrent(pollingAnchor)) break
                        rememberOwnedJobs(AuthSessionManager.Scope(pollingAnchor.userId, pollingAnchor.epoch), items.map { it.id }.toSet())
                        reconcileJobTracks(items, System.currentTimeMillis()) { auth.isCurrent(pollingAnchor) }
                        if (!auth.isCurrent(pollingAnchor)) break
                        val now = System.currentTimeMillis()
                        val activeJobMap = activeJobs.associateBy { it.id }
                        val latestJobIds = latestJobIdsByTrack(items)
                        val updatedEntities = mutableListOf<DownloadJobEntity>()

                        for (item in items) {
                            val existing = activeJobMap[item.id]
                            val friendlyError = if (item.errorMessage != null || item.errorCode != null) {
                                mapFriendlyErrorMessage(item.errorCode, item.errorMessage)
                            } else null

                            val entity = DownloadJobEntity(
                                id = item.id,
                                trackId = item.trackId,
                                providerName = item.providerName,
                                status = item.status,
                                progressPercent = item.progressPercent,
                                errorCode = item.errorCode,
                                errorMessage = friendlyError ?: item.errorMessage,
                                attemptCount = item.attemptCount,
                                createdAt = existing?.createdAt ?: parseIsoDateToEpoch(item.createdAt, now),
                                updatedAt = now
                            )
                            if (existing == null || entity.copy(updatedAt = existing.updatedAt) != existing) {
                                updatedEntities.add(entity)
                            }

                            if (item.operationType == "manual_reassign" && item.id !in latestJobIds) continue
                            val wasManual = manualReassignmentJobIds.contains(item.id)
                            val isReassign = item.id in latestJobIds && (item.operationType == "manual_reassign" || wasManual)
                            if (item.status == "succeeded" && item.audioAvailable != false && (existing == null || existing.status != "succeeded" || isReassign)) {
                                markJobAsCloudReady(
                                    trackId = item.trackId,
                                    invalidateStreamingCache = isReassign,
                                    replacementJobId = item.id,
                                    replacementRevision = item.updatedAt,
                                    userToken = currentToken,
                                    isScopeValid = { auth.isCurrent(pollingAnchor) }
                                )
                            }
                        }

                        if (updatedEntities.isNotEmpty()) {
                            database.useWriterConnection { transactor ->
                                transactor.immediateTransaction {
                                    if (auth.isCurrent(pollingAnchor)) database.downloadJobDao().upsert(updatedEntities)
                                }
                            }
                        }

                        // Handle requires_resolution alert logic
                        val newlyRequiresResolution = mutableListOf<com.aura.music.data.network.DownloadJobResponseData>()
                        for (item in items) {
                            if (item.status == "requires_resolution") {
                                if (notifiedResolutionJobIds.add(item.id)) {
                                    newlyRequiresResolution.add(item)
                                }
                            } else {
                                notifiedResolutionJobIds.remove(item.id)
                                jobTrackTitles.remove(item.id)
                            }
                        }

                        if (newlyRequiresResolution.isNotEmpty()) {
                            val allCurrentUnresolved = items.filter { it.status == "requires_resolution" }
                            if (allCurrentUnresolved.size == 1) {
                                val single = allCurrentUnresolved.first()
                                val resolvedTitle = jobTrackTitles[single.id]
                                    ?: database.trackDao().getRawTrackById(single.trackId)?.title
                                    ?: "Morceau"
                                _resolutionAlertFlow.tryEmit(
                                    DownloadResolutionAlert(
                                        count = 1,
                                        singleJobId = single.id,
                                        singleTitle = resolvedTitle
                                    )
                                )
                            } else if (allCurrentUnresolved.size > 1) {
                                _resolutionAlertFlow.tryEmit(
                                    DownloadResolutionAlert(
                                        count = allCurrentUnresolved.size
                                    )
                                )
                            }
                        }
                        // The recent-jobs window can omit older jobs in a large album.
                        val returnedIds = items.map { it.id }.toSet()
                        for (job in activeJobs.filter { it.id !in returnedIds }.take(3)) {
                            if (!auth.isCurrent(pollingAnchor)) break
                            pollSingleJob(currentToken, job)
                        }
                        isFirstPollingSnapshot = false
                    } else {
                        // Fallback: poll top 3 active jobs with slight delay between requests
                        for (job in activeJobs.take(3)) {
                            pollSingleJob(currentToken, job)
                            delay(100)
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error during batch download polling, attempting fallback poll", e)
                    for (job in activeJobs.take(2)) {
                        pollSingleJob(currentToken, job)
                        delay(100)
                    }
                }
                delay(2000) // Poll interval of 2 seconds
            }
        } finally {
            isPolling = false
            Log.d(TAG, "Stopped download jobs polling loop")
        }
    }

    private suspend fun pollSingleJob(userToken: String, job: DownloadJobEntity) {
        val auth = authSessionManagerProvider()
        val owner = runCatching { auth.captureScope() }.getOrNull() ?: return
        try {
            val lease = auth.authorize(userToken)
            val response = apiService.getJobStatus(lease.bearer, job.id)
            if (!auth.isCurrent(lease)) return
            val jobData = response.data
            if (jobData != null && response.error == null) {
                rememberOwnedJobs(AuthSessionManager.Scope(lease.userId, lease.epoch), setOf(job.id))
                consecutiveFailures.remove(job.id)
                val friendlyError = if (jobData.error != null) {
                    mapFriendlyErrorMessage(jobData.error?.code, jobData.error?.message)
                } else null

                val wasSucceeded = job.status == "succeeded"
                val normalizedErrorMessage = friendlyError ?: jobData.error?.message
                val hasChanged = jobData.status != job.status ||
                    jobData.progressPercent != job.progressPercent ||
                    jobData.error?.code != job.errorCode ||
                    normalizedErrorMessage != job.errorMessage
                if (hasChanged) {
                    val updatedJob = job.copy(
                        status = jobData.status,
                        progressPercent = jobData.progressPercent,
                        errorCode = jobData.error?.code,
                        errorMessage = normalizedErrorMessage,
                        updatedAt = System.currentTimeMillis()
                    )
                    database.useWriterConnection { writer -> writer.immediateTransaction {
                        if (auth.isCurrent(lease)) database.downloadJobDao().upsert(updatedJob)
                    } }
                }
                val isReassign = manualReassignmentJobIds.contains(job.id)
                if (jobData.status == "succeeded" && (!wasSucceeded || isReassign)) {
                    markJobAsCloudReady(
                        trackId = job.trackId,
                        invalidateStreamingCache = isReassign,
                        replacementJobId = job.id,
                        replacementRevision = jobData.updatedAt,
                        userToken = lease.bearer,
                        isScopeValid = { auth.isCurrent(lease) }
                    )
                } else if (jobData.status == "requires_resolution") {
                    if (notifiedResolutionJobIds.add(job.id)) {
                        val resolvedTitle = jobTrackTitles[job.id]
                            ?: database.trackDao().getRawTrackById(job.trackId)?.title
                            ?: "Morceau"
                        if (!auth.isCurrent(lease)) return
                        _resolutionAlertFlow.tryEmit(
                            DownloadResolutionAlert(
                                count = 1,
                                singleJobId = job.id,
                                singleTitle = resolvedTitle
                            )
                        )
                    }
                } else {
                    notifiedResolutionJobIds.remove(job.id)
                    jobTrackTitles.remove(job.id)
                }
            } else {
                if (auth.isCurrent(owner)) handlePollingFailure(job)
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (_: com.aura.music.core.SessionUnavailableException) { return
        } catch (e: Exception) {
            Log.e(TAG, "Failed to poll status for job ${job.id}", e)
            if (auth.isCurrent(owner)) handlePollingFailure(job)
        }
    }

    private suspend fun markJobAsCloudReady(
        trackId: String,
        invalidateStreamingCache: Boolean = false,
        emitSuccessEvent: Boolean = true,
        isScopeValid: () -> Boolean = { true },
        replacementJobId: String? = null,
        replacementRevision: String? = null,
        userToken: String? = null
    ) = withContext(Dispatchers.IO) {
        try {
            val eventOwner = if (invalidateStreamingCache) authSessionManagerProvider().sessionScope.value else null
            if (!isScopeValid()) return@withContext
            if (invalidateStreamingCache && replacementJobId != null && userToken != null) {
                when (refreshReassignedAudio(replacementJobId, trackId, userToken, replacementRevision.orEmpty(), isScopeValid)) {
                    AudioVersionRefresh.FAILED -> {
                        if (isScopeValid()) _audioVersionRefreshFailedFlow.tryEmit(trackId)
                        return@withContext
                    }
                    AudioVersionRefresh.ALREADY_APPLIED -> return@withContext
                    AudioVersionRefresh.APPLIED -> Unit
                }
                manualReassignmentJobIds.remove(replacementJobId)
            }
            TrackMediaCoordinator.shared.withTrack(trackId) {
                if (!isScopeValid()) return@withTrack
                val currentTrack = database.trackDao().getRawTrackById(trackId)
                val needsTrackUpdate = currentTrack != null &&
                    currentTrack.canonicalAudioSourceType != "downloaded" &&
                    (currentTrack.canonicalAudioSourceType != "cloud" || currentTrack.isDownloadedByAura)
                if (needsTrackUpdate) {
                    val now = System.currentTimeMillis()
                    withContext(NonCancellable) {
                        database.useWriterConnection { transactor ->
                            transactor.immediateTransaction<Unit> {
                                if (!isScopeValid()) return@immediateTransaction
                                val rawTrack = database.trackDao().getRawTrackById(trackId)
                                if (rawTrack != null &&
                                    rawTrack.canonicalAudioSourceType != "downloaded" &&
                                    (rawTrack.canonicalAudioSourceType != "cloud" || rawTrack.isDownloadedByAura)
                                ) {
                                    val updatedTrack = rawTrack.copy(
                                        canonicalAudioSourceType = "cloud",
                                        isDownloadedByAura = false,
                                        updatedAt = now
                                    )
                                    database.trackDao().upsertTrack(updatedTrack)
                                    Log.d(TAG, "Registered track $trackId as cloud-ready")
                                }
                            }
                        }
                    }
                }
            }
            if (!isScopeValid()) return@withContext
            if (emitSuccessEvent) {
                _downloadSuccessFlow.tryEmit(trackId)
            }
            if (invalidateStreamingCache) {
                if (authSessionManagerProvider().sessionScope.value != eventOwner) return@withContext
                _scopedAudioVersionReassignedFlow.tryEmit(ScopedAudioReplacement(trackId, eventOwner))
                _audioVersionReassignedFlow.tryEmit(trackId)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to mark track $trackId as cloud-ready", e)
        }
    }

    private fun latestJobIdsByTrack(items: List<com.aura.music.data.network.DownloadJobResponseData>): Set<String> =
        items.groupBy { it.trackId }.values.mapNotNull { jobs ->
            jobs.maxByOrNull { parseIsoDateToEpoch(it.createdAt, 0) }?.id
        }.toSet()

    /** A manual choice may replace the private copy, never the original MediaStore file. */
    internal suspend fun refreshReassignedAudio(
        jobId: String, trackId: String, userToken: String, revision: String,
        isScopeValid: () -> Boolean = { true }
    ): AudioVersionRefresh = withContext(Dispatchers.IO) {
        var tempFile: File? = null
        try {
            val auth = authSessionManagerProvider()
            val lease = auth.authorize(userToken)
            val valid = { isScopeValid() && auth.isCurrent(lease) }
            if (!valid()) return@withContext AudioVersionRefresh.FAILED
            val preferences = context.getSharedPreferences("aura_audio_versions", Context.MODE_PRIVATE)
            val appliedKey = "${lease.userId}:$jobId"
            if (preferences.getString(appliedKey, null) == revision) return@withContext AudioVersionRefresh.ALREADY_APPLIED
            val observed = database.trackDao().getMediaLinkByTrackId(trackId)
            val response = apiService.downloadFile(lease.bearer, jobId)
            if (!valid() || response.status.value !in 200..299) return@withContext AudioVersionRefresh.FAILED
            val downloadsDir = File(context.filesDir, "downloads").apply { mkdirs() }
            val target = File(downloadsDir, "${trackId.replace(':', ';')}.mp3")
            check(target.canonicalFile.parentFile == downloadsDir.canonicalFile)
            val staging = File.createTempFile("aura-reassign-", ".tmp", downloadsDir).also { tempFile = it }
            response.bodyAsChannel().toInputStream().use { input -> staging.outputStream().use { output -> input.copyTo(output) } }
            if (!valid()) return@withContext AudioVersionRefresh.FAILED
            val applied = TrackMediaCoordinator.shared.withTrack(trackId) {
                if (!valid() || database.trackDao().getMediaLinkByTrackId(trackId) != observed) return@withTrack false
                withContext(NonCancellable) {
                    database.useWriterConnection { writer -> writer.immediateTransaction {
                        if (!valid()) return@immediateTransaction false
                        val track = database.trackDao().getRawTrackById(trackId) ?: return@immediateTransaction false
                        TrackMediaCoordinator.shared.publish(staging, target)
                        database.trackDao().upsertTrackMediaLinks(listOf(MediaLinkResolver.resolveOrCreateMediaLink(
                            database, trackId, target.toURI().toString(), target.length(), "audio/mpeg", System.currentTimeMillis())))
                        database.trackDao().upsertTrack(track.copy(canonicalAudioSourceType = "downloaded", isDownloadedByAura = true))
                        true
                    } }
                }.also { applied -> if (applied && valid()) preferences.edit().putString(appliedKey, revision).apply() }
            }
            if (applied) AudioVersionRefresh.APPLIED else AudioVersionRefresh.FAILED
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            Log.w(TAG, "Could not refresh manually selected audio", e)
            AudioVersionRefresh.FAILED
        } finally {
            tempFile?.delete()
        }
    }

    private fun handlePollingFailure(job: DownloadJobEntity) {
        val currentFailures = (consecutiveFailures[job.id] ?: 0) + 1
        consecutiveFailures[job.id] = currentFailures
        if (currentFailures >= 5) {
            consecutiveFailures.remove(job.id)
            Log.w(TAG, "Job ${job.id} status unconfirmed after 5 consecutive polling failures.")
        }
    }

    /**
     * Stop active polling manually.
     */
    fun stopPolling() {
        isPolling = false
    }

    /**
     * Fetches active jobs from the backend server to sync the local database state.
     */
    suspend fun syncActiveJobs(userToken: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val authManager = authSessionManagerProvider()
            val initialSessionScope = authManager.sessionScope.value
            if (initialSessionScope == null && userToken.isBlank()) {
                return@withContext false
            }

            val response = apiService.listDownloads(token = userToken)
            val items = response.data?.items?.takeIf { response.error == null && response.meta?.partialFailure != true } ?: return@withContext false
            if (authManager.sessionScope.value != initialSessionScope) {
                Log.i(TAG, "Aborting syncActiveJobs writes: auth session changed during network fetch")
                return@withContext false
            }
            initialSessionScope?.let { rememberOwnedJobs(it, items.map { item -> item.id }.toSet()) }

            val now = System.currentTimeMillis()
            val existingJobsById = database.downloadJobDao().getAllJobsFlow().first().associateBy { it.id }
            val jobs = items.map { item ->
                val existingJob = existingJobsById[item.id]
                val createdAtEpoch = existingJob?.createdAt ?: parseIsoDateToEpoch(item.createdAt, now)
                val updatedAtEpoch = parseIsoDateToEpoch(item.updatedAt, existingJob?.updatedAt ?: now)
                val friendlyError = if (item.errorMessage != null || item.errorCode != null) {
                    mapFriendlyErrorMessage(item.errorCode, item.errorMessage)
                } else null

                DownloadJobEntity(
                    id = item.id,
                    trackId = item.trackId,
                    providerName = item.providerName,
                    status = item.status,
                    progressPercent = item.progressPercent,
                    errorCode = item.errorCode,
                    errorMessage = friendlyError ?: item.errorMessage,
                    attemptCount = item.attemptCount,
                    createdAt = createdAtEpoch,
                    updatedAt = updatedAtEpoch
                )
            }

            reconcileJobTracks(items, now) { authManager.sessionScope.value == initialSessionScope }
            if (authManager.sessionScope.value != initialSessionScope) return@withContext false

            // 2. Safely upsert only modified/new jobs now that parent tracks are guaranteed to exist
            val changedJobs = jobs.filter { job ->
                val existing = existingJobsById[job.id]
                existing == null || existing != job
            }
            val isScopeValid = { authManager.sessionScope.value == initialSessionScope }
            if (changedJobs.isNotEmpty()) {
                database.useWriterConnection { transactor ->
                    transactor.immediateTransaction<Unit> {
                        if (!isScopeValid()) return@immediateTransaction
                        database.downloadJobDao().upsert(changedJobs)
                        Log.i(TAG, "Synchronized ${changedJobs.size}/${jobs.size} changed download jobs from server")
                    }
                }
            } else {
                Log.d(TAG, "Download jobs sync: 0/${jobs.size} jobs changed, skipping write")
            }

            if (!isScopeValid()) return@withContext false

            // Auto-start polling if there are pending/running jobs
            if (jobs.any { it.status == "queued" || it.status == "running" }) {
                ensurePollingStarted(userToken)
            }

            val latestJobIds = latestJobIdsByTrack(items)
            for (item in items) {
                if (!isScopeValid()) return@withContext false
                if (item.status == "succeeded" && item.audioAvailable != false) {
                    if (item.operationType == "manual_reassign" && item.id !in latestJobIds) continue
                    val existingJob = existingJobsById[item.id]
                    val isReassign = item.id in latestJobIds && (item.operationType == "manual_reassign" ||
                        manualReassignmentJobIds.contains(item.id))
                    val isRealTransition = existingJob == null || existingJob.status != "succeeded"
                    if (isRealTransition || isReassign) {
                        markJobAsCloudReady(
                            trackId = item.trackId,
                            invalidateStreamingCache = isReassign,
                            emitSuccessEvent = true,
                            replacementJobId = item.id,
                            replacementRevision = item.updatedAt,
                            userToken = userToken,
                            isScopeValid = isScopeValid
                        )
                    } else {
                        markJobAsCloudReady(
                            trackId = item.trackId,
                            invalidateStreamingCache = false,
                            emitSuccessEvent = false,
                            isScopeValid = isScopeValid
                        )
                    }
                }
            }
            isScopeValid()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            Log.e(TAG, "Failed to sync active jobs with backend", e)
            false
        }
    }

    /**
     * Downloads the physical audio MP3 from the backend server and stores it in the private internal app storage.
     * Registers the content URI in the database so ExoPlayer can access it offline.
     */
    suspend fun fetchDownloadedFile(jobId: String, trackId: String, userToken: String) = withContext(Dispatchers.IO) {
        try {
            Log.i(TAG, "Fetching physical MP3 file for succeeded job $jobId...")
            val response = apiService.downloadFile(userToken, jobId)
            if (response.status.value !in 200..299) {
                Log.e(TAG, "Failed to download physical file for job $jobId: HTTP ${response.status.value}")
                return@withContext
            }

            // Write target file in private directory context.filesDir/downloads/
            val downloadsDir = File(context.filesDir, "downloads")
            if (!downloadsDir.exists()) {
                downloadsDir.mkdirs()
            }

            val targetFile = File(downloadsDir, "${trackId.replace(':', ';')}.mp3")
            val tempFile = File.createTempFile("aura-job-transfer-", ".tmp", downloadsDir)
            if (tempFile.exists()) {
                tempFile.delete()
            }

            var publishedGeneration: Long? = null
            try {
                // Stream download to prevent OOM
                val channel = response.bodyAsChannel()
                channel.toInputStream().use { inputStream ->
                    FileOutputStream(tempFile).use { outputStream ->
                        val buffer = ByteArray(32768)
                        var bytesRead: Int
                        while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                            outputStream.write(buffer, 0, bytesRead)
                        }
                    }
                }
                val coordinator = com.aura.music.data.media.TrackMediaCoordinator.shared
                coordinator.withTrack(trackId) {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                        coordinator.publish(tempFile, targetFile)
                        coordinator.repairLocked(database, downloadsDir, trackId)
                        publishedGeneration = database.trackDao().getMediaLinkByTrackId(trackId)?.lastScannedAt
                    }
                }
            } catch (streamEx: Exception) {
                if (tempFile.exists()) {
                    tempFile.delete()
                }
                throw streamEx
            }

            Log.i(TAG, "Downloaded file saved successfully to ${targetFile.absolutePath} (size: ${targetFile.length()} bytes)")

            // 1. Try to download official remote cover first (from DB)
            var localCoverUri: String? = null
            val rawTrack = database.trackDao().getRawTrackById(trackId)
            val imageUrl = rawTrack?.coverUri
            if (imageUrl != null && imageUrl.startsWith("http")) {
                val client = HttpClient()
                try {
                    val imageResponse = client.get(imageUrl)
                    if (imageResponse.status.value in 200..299) {
                        val imageBytes = imageResponse.body<ByteArray>()
                        val coversDir = File(context.filesDir, "covers")
                        if (!coversDir.exists()) {
                            coversDir.mkdirs()
                        }
                        val coverFile = File(coversDir, "${trackId.replace(':', ';')}.jpg")
                        FileOutputStream(coverFile).use { fos ->
                            fos.write(imageBytes)
                        }
                        localCoverUri = Uri.fromFile(coverFile).toString()
                        Log.i(TAG, "Downloaded remote cover from $imageUrl for $trackId to $localCoverUri")
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to download remote cover fallback for $trackId", e)
                } finally {
                    client.close()
                }
            }

            // 2. Fallback: Extract embedded cover artwork from MP3 (usually the YouTube thumbnail)
            if (localCoverUri == null) {
                val retriever = android.media.MediaMetadataRetriever()
                try {
                    retriever.setDataSource(targetFile.absolutePath)
                    val embeddedPicture = retriever.embeddedPicture
                    if (embeddedPicture != null) {
                        val coversDir = File(context.filesDir, "covers")
                        if (!coversDir.exists()) {
                            coversDir.mkdirs()
                        }
                        val coverFile = File(coversDir, "${trackId.replace(':', ';')}.jpg")
                        FileOutputStream(coverFile).use { fos ->
                            fos.write(embeddedPicture)
                        }
                        localCoverUri = Uri.fromFile(coverFile).toString()
                        Log.i(TAG, "Extracted embedded cover for $trackId to $localCoverUri")
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to extract embedded cover for $trackId", e)
                } finally {
                    try {
                        retriever.release()
                    } catch (ignored: Exception) {}
                }
            }

            // Update DB values
            val now = System.currentTimeMillis()
            val fileUri = Uri.fromFile(targetFile).toString()

            com.aura.music.data.media.TrackMediaCoordinator.shared.withTrack(trackId) {
            val currentLink = database.trackDao().getMediaLinkByTrackId(trackId)
            if (currentLink?.lastScannedAt != publishedGeneration || !com.aura.music.data.media.AudioIntegrityValidator.isValidAudioFile(targetFile, checkMetadata = false)) return@withTrack
            database.useWriterConnection { transactor ->
                transactor.immediateTransaction {
                    // 1. Create or reuse media link deterministically
                    val mediaLink = MediaLinkResolver.resolveOrCreateMediaLink(
                        database = database,
                        trackId = trackId,
                        contentUri = fileUri,
                        fileSizeBytes = targetFile.length(),
                        mimeType = "audio/mpeg",
                        now = now
                    )
                    database.trackDao().upsertTrackMediaLinks(listOf(mediaLink))
                    Log.d(TAG, "Persisted media link for track $trackId (id=${mediaLink.id}, mediaStoreId=${mediaLink.mediaStoreId})")

                    // 2. Update TrackEntity source type to "downloaded" and denormalized flag
                    val rawTrack = database.trackDao().getRawTrackById(trackId)
                    if (rawTrack != null) {
                        val updatedTrack = rawTrack.copy(
                            canonicalAudioSourceType = "downloaded",
                            isDownloadedByAura = true,
                            coverUri = localCoverUri ?: rawTrack.coverUri,
                            updatedAt = now
                        )
                        database.trackDao().upsertTrack(updatedTrack)
                        Log.d(TAG, "Updated local TrackEntity $trackId to downloaded state")
                        _downloadSuccessFlow.tryEmit(trackId)
                    }
                }
            }

            }
            // Trigger background upload if auto-sync is enabled
            val settings = database.userSettingsDao().getSettings()
            if (settings != null && settings.syncEnabled) {
                Log.i(TAG, "Auto-sync is enabled, uploading downloaded track $trackId to cloud...")
                try {
                    val fileBytes = targetFile.readBytes()
                    val mimeType = "audio/mpeg"
                    val finalTrack = database.trackDao().getRawTrackById(trackId)
                    if (finalTrack != null) {
                        val uploadResponse = apiService.uploadSyncFile(
                            token = com.aura.music.core.AuthSessionManager.getInstance(context).getBearerHeader(),
                            trackId = trackId,
                            fileBytes = fileBytes,
                            mimeType = mimeType,
                            title = finalTrack.title,
                            artistName = finalTrack.displayArtistName,
                            albumTitle = finalTrack.displayAlbumTitle,
                            durationMs = finalTrack.durationMs,
                            artistId = finalTrack.primaryArtistId,
                            albumId = finalTrack.albumId,
                            coverUri = finalTrack.coverUri,
                            isrc = finalTrack.isrc
                        )
                        val uploadError = uploadResponse.error
                        if (uploadError != null) {
                            Log.e(TAG, "Auto-sync upload failed for $trackId: ${uploadError.message}")
                        } else {
                            Log.i(TAG, "Auto-sync upload succeeded for $trackId")
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to auto-sync upload track $trackId to cloud", e)
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Failed to retrieve physical file for job $jobId", e)
        }
    }

    /**
     * Retry a failed or cancelled job.
     * Calls the backend retry route, updates Room to "queued", and restarts polling.
     */
    suspend fun retryJob(jobId: String, userToken: String) = withContext(Dispatchers.IO) {
        try {
            notifiedResolutionJobIds.remove(jobId)
            jobTrackTitles.remove(jobId)
            Log.i(TAG, "Requesting retry for job $jobId...")
            val response = apiService.retryDownload(userToken, jobId)
            val createData = response.data
            if (createData != null) {
                // Update local Room entity
                val job = database.downloadJobDao().getJobById(jobId)
                if (job != null) {
                    val updatedJob = job.copy(
                        status = createData.status,
                        progressPercent = 0f,
                        errorCode = null,
                        errorMessage = null,
                        updatedAt = System.currentTimeMillis()
                    )
                    database.downloadJobDao().upsert(updatedJob)
                    Log.d(TAG, "Local job $jobId reset to ${createData.status}")
                    ensurePollingStarted(userToken)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error retrying job $jobId", e)
        }
    }

    /**
     * Resolve a pending download job by choosing one of the YouTube Music candidates.
     * Calls the backend resolve route, updates Room to "queued", and restarts polling.
     */
    suspend fun resolveJob(
        jobId: String,
        videoId: String,
        userToken: String,
        provider: String = "youtube"
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val auth = authSessionManagerProvider()
            val lease = auth.authorize(userToken)
            if (!auth.isCurrent(lease)) return@withContext false
            notifiedResolutionJobIds.remove(jobId)
            jobTrackTitles.remove(jobId)
            Log.i(TAG, "Resolving job $jobId with $provider id $videoId...")
            val response = apiService.resolveDownload(
                token = lease.bearer,
                jobId = jobId,
                request = ResolveDownloadRequestDto(videoId = videoId, provider = provider)
            )
            val createData = response.data
            if (response.error == null && createData != null && auth.isCurrent(lease)) {
                // Update local Room entity
                val job = database.downloadJobDao().getJobById(jobId)
                if (job != null && auth.isCurrent(lease)) {
                    val updatedJob = job.copy(
                        status = createData.status,
                        progressPercent = 0f,
                        errorCode = null,
                        errorMessage = null,
                        updatedAt = System.currentTimeMillis()
                    )
                    database.downloadJobDao().upsert(updatedJob)
                    Log.d(TAG, "Local job $jobId reset to ${createData.status} after resolution")
                    if (auth.isCurrent(lease)) ensurePollingStarted(lease.bearer)
                }
                true
            } else {
                false
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            Log.e(TAG, "Error resolving job $jobId", e)
            false
        }
    }

    /**
     * Expose jobs reactive Flow from Room by status
     */
    fun getJobsByStatus(status: String): Flow<List<DownloadJobEntity>> {
        return database.downloadJobDao().getJobsByStatusFlow(status)
    }

    /**
     * Expose all jobs reactive Flow from Room
     */
    fun getAllJobs(): Flow<List<DownloadJobEntity>> {
        return database.downloadJobDao().getAllJobsFlow()
    }

    /**
     * Expose all jobs with track metadata reactive Flow from Room
     */
    fun getAllJobsWithTrack(): Flow<List<DownloadJobRowModel>> {
        return database.downloadJobDao().getAllJobsWithTrackFlow()
    }

    /**
     * Compute total size of all downloaded audio files in bytes asynchronously on Dispatchers.IO.
     */
    suspend fun getDownloadedStorageSizeBytes(): Long = withContext(Dispatchers.IO) {
        val downloadsDir = File(context.filesDir, "downloads")
        if (!downloadsDir.exists() || !downloadsDir.isDirectory) return@withContext 0L
        val validAudioExtensions = setOf("mp3", "m4a", "flac", "wav", "opus", "ogg")
        var totalBytes = 0L
        downloadsDir.listFiles { file ->
            file.isFile &&
            file.length() > 0L &&
            !file.name.endsWith(".part", ignoreCase = true) &&
            !file.name.endsWith(".ytdl", ignoreCase = true) &&
            !file.name.endsWith(".tmp", ignoreCase = true) &&
            file.extension.lowercase() in validAudioExtensions
        }?.forEach { file ->
            totalBytes += file.length()
        }
        totalBytes
    }

    /**
     * Fetch all downloaded tracks with their media link contentUri from Room.
     */
    suspend fun getDownloadedTracks(): List<TrackListRow> = withContext(Dispatchers.IO) {
        database.trackDao().getDownloadedTracks()
    }

    /**
     * Upload Netscape format cookies to bypass YouTube blocks.
     */
    fun uploadCookies(cookiesText: String, userToken: String): Flow<Result<Boolean>> = flow {
        try {
            val response = apiService.uploadCookies(
                token = userToken,
                request = CookieUploadRequestDto(cookiesText = cookiesText)
            )
            val data = response.data
            if (data?.success == true) {
                emit(Result.success(true))
            } else {
                val errorMsg = response.error?.message ?: "Erreur de téléversement des cookies"
                emit(Result.failure(Exception(errorMsg)))
            }
        } catch (e: java.lang.Exception) {
            Log.e(TAG, "Error uploading cookies", e)
            emit(Result.failure(e))
        }
    }.flowOn(Dispatchers.IO)

    /**
     * Clear all download jobs from local database.
     */
    suspend fun clearAllJobs(): Unit = withContext(Dispatchers.IO) {
        notifiedResolutionJobIds.clear()
        jobTrackTitles.clear()
        database.downloadJobDao().clearAllJobs()
    }

    /**
     * Delete a single download job by ID, and optionally cancels it on the backend server.
     */
    suspend fun deleteJob(jobId: String, userToken: String? = null): Unit = withContext(Dispatchers.IO) {
        notifiedResolutionJobIds.remove(jobId)
        jobTrackTitles.remove(jobId)
        database.downloadJobDao().deleteJob(jobId)
        if (!userToken.isNullOrBlank()) {
            try {
                apiService.deleteDownloadJob(userToken, jobId)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to delete/cancel job on backend: $jobId", e)
            }
        }
    }

    /**
     * Fetch a job by ID from local database.
     */
    suspend fun getJobById(jobId: String): DownloadJobEntity? = withContext(Dispatchers.IO) {
        database.downloadJobDao().getJobById(jobId)
    }

    suspend fun getTrackDurationMs(trackId: String): Long? = withContext(Dispatchers.IO) {
        database.trackDao().getRawTrackById(trackId)?.durationMs
    }

    /**
     * Fetch candidates for a specific job from the backend.
     */
    suspend fun getCandidatesForJob(jobId: String, userToken: String): List<com.aura.music.data.network.YtmCandidateDto>? = withContext(Dispatchers.IO) {
        try {
            val response = apiService.getJobStatus(userToken, jobId)
            return@withContext response.data?.candidates
        } catch (e: Exception) {
            Log.e(TAG, "Error fetching candidates for job $jobId", e)
            return@withContext null
        }
    }

    /**
     * Search alternative YouTube Music candidates for a track.
     */
    suspend fun searchCandidates(
        userToken: String,
        artist: String? = null,
        title: String? = null,
        query: String? = null,
        limit: Int = 10
    ): Result<List<YtmCandidateDto>> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.searchCandidates(
                token = userToken,
                artist = artist,
                title = title,
                query = query,
                limit = limit
            )
            val data = response.data
            if (response.error != null || data == null) {
                return@withContext Result.failure(Exception(response.error?.message
                    ?: "Impossible de rechercher les versions audio."))
            }
            return@withContext Result.success(data.items)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Error searching YTM candidates", e)
            return@withContext Result.failure(e)
        }
    }

    suspend fun searchSoundCloudCandidates(
        userToken: String,
        artist: String? = null,
        title: String? = null,
        query: String? = null,
        durationMs: Long? = null,
        limit: Int = 10
    ): Result<List<YtmCandidateDto>> = withContext(Dispatchers.IO) {
        try {
            val response = apiService.searchSoundCloudCandidates(
                token = userToken,
                artist = artist,
                title = title,
                query = query,
                durationMs = durationMs,
                limit = limit
            )
            val data = response.data
            if (response.error != null || data == null) {
                return@withContext Result.failure(Exception(response.error?.message
                    ?: "Impossible de rechercher sur SoundCloud."))
            }
            return@withContext Result.success(data.items)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Error searching SoundCloud candidates", e)
            return@withContext Result.failure(e)
        }
    }

    /**
     * Manually reassign the audio stream of a track to a chosen videoId/trackId.
     * Ensures TrackEntity exists in Room, submits reassign request to backend,
     * updates Room download jobs, and starts polling.
     */
    suspend fun reassignAudio(
        userToken: String,
        trackId: String,
        videoId: String,
        title: String? = null,
        artistName: String? = null,
        albumTitle: String? = null,
        coverUri: String? = null,
        provider: String = "youtube"
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            var targetIsrc: String? = null
            val now = System.currentTimeMillis()
            // 1. Ensure TrackEntity exists BEFORE any job insertion (FK constraint)
            database.useWriterConnection { transactor ->
                transactor.immediateTransaction {
                    val existingTarget = database.trackDao().getRawTrackById(trackId)
                    targetIsrc = existingTarget?.isrc
                    if (existingTarget == null) {
                        val placeholder = TrackEntity(
                            id = trackId,
                            primaryArtistId = null,
                            albumId = null,
                            title = title ?: "Piste ${trackId.takeLast(6)}",
                            normalizedTitle = normalize(title ?: "piste"),
                            displayArtistName = artistName ?: "Artiste",
                            displayAlbumTitle = albumTitle,
                            durationMs = null,
                            coverUri = coverUri,
                            canonicalAudioSourceType = "cloud_only",
                            isLiked = false,
                            isDownloadedByAura = false,
                            isExplicit = null,
                            popularity = null,
                            genresJson = null,
                            createdAt = now,
                            updatedAt = now
                        )
                        database.trackDao().upsertTrack(placeholder)
                    }
                }
            }

            // 2. Call backend POST /downloads/reassign
            val response = apiService.reassignAudio(
                token = userToken,
                request = ReassignAudioRequestDto(
                    trackId = trackId,
                    videoId = videoId,
                    provider = provider,
                    sourceHint = SourceHintDto(
                        isrc = targetIsrc,
                        providerName = provider,
                        providerTrackId = trackId,
                        title = title,
                        artistName = artistName,
                        albumTitle = albumTitle,
                        coverUri = coverUri
                    )
                )
            )

            val createData = response.data
            if (createData == null) {
                val errorMsg = response.error?.message ?: "Erreur lors de la réassignation audio"
                return@withContext Result.failure(Exception(errorMsg))
            }

            if (title != null) {
                jobTrackTitles[createData.jobId] = title
            }
            manualReassignmentJobIds.add(createData.jobId)

            // 3. Mark any existing local jobs for this track as superseded, and insert new job
            val jobEntity = DownloadJobEntity(
                id = createData.jobId,
                trackId = trackId,
                providerName = "aura_backend",
                status = createData.status,
                progressPercent = 0f,
                createdAt = now,
                updatedAt = now
            )
            database.downloadJobDao().upsert(jobEntity)

            // Auto-start polling in background
            ensurePollingStarted(userToken)

            return@withContext Result.success(createData.jobId)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Error reassigning audio for track $trackId", e)
            return@withContext Result.failure(e)
        }
    }

    private suspend fun reconcileJobTracks(
        items: List<com.aura.music.data.network.DownloadJobResponseData>, now: Long,
        isScopeValid: () -> Boolean,
    ) {
        if (!isScopeValid()) return
        // Re-read in the transaction: a manual edit made during HTTP must survive.
        val trackItems = items.distinctBy { it.trackId }
        val needsMetadata = trackItems.any { item ->
            val existing = database.trackDao().getRawTrackById(item.trackId)
            existing == null || reconcileDownloadTrack(existing, item, now) != existing
        }
        if (needsMetadata) {
            database.useWriterConnection { transactor ->
                transactor.immediateTransaction {
                    if (!isScopeValid()) return@immediateTransaction
                    for (item in trackItems) {
                        val existing = database.trackDao().getRawTrackById(item.trackId)
                        val repaired = reconcileDownloadTrack(existing, item, now)
                        if (repaired != existing) database.trackDao().upsertTrack(repaired)
                    }
                }
            }
        }
    }

    private fun normalize(value: String): String {
        val slug = value
            .trim()
            .lowercase()
            .replace(Regex("[^\\p{L}\\p{N}]+"), "-")
            .trim('-')
        if (slug.isNotBlank()) return slug
        
        val bytes = value.trim().lowercase().toByteArray(Charsets.UTF_8)
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
        val hex = digest.joinToString("") { "%02x".format(it) }
        return hex.take(16).ifBlank { "unknown" }
    }
}
