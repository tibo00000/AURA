package com.aura.music.data.download

import android.content.Context
import androidx.work.*
import com.aura.music.AuraApplication
import com.aura.music.core.SessionUnavailableException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/** Only account and canonical album IDs are persisted; refreshed credentials are obtained at execution. */
class AlbumCloudWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val owner = inputData.getString(OWNER) ?: return@withContext Result.failure()
        val album = inputData.getString(ALBUM) ?: return@withContext Result.failure()
        val container = (applicationContext as AuraApplication).container
        val auth = container.authSessionManager
        val scope = try { auth.captureScope() } catch (_: SessionUnavailableException) { return@withContext Result.failure() }
        if (scope.userId != owner) return@withContext Result.failure()
        try {
            val failures = AlbumCloudAcquisition(
                loadAlbum = { val response = container.auraApiService.getAlbum(album)
                    if (response.error != null || response.meta?.partialFailure == true) throw IncompleteAlbumException()
                    response.data ?: throw IncompleteAlbumException() },
                ownedCloudIds = {
                    val files = container.cloudFileRepository.getOrFetchCloudFiles(forceRefresh = true).getOrThrow()
                    files.filter { it.synced && it.libraryVisible == true }.map { it.trackId }.toSet()
                },
                requireOwner = { auth.requireCurrent(scope) },
                submit = { track ->
                    val lease = auth.validSession(scope = scope)
                    container.downloadRepository.triggerDownload(track.id, track.title, track.displayArtistName,
                        track.displayAlbumTitle, track.coverUri, lease.bearer, track.isrc, expectedScope = scope)
                        .first().getOrThrow()
                },
            ).run()
            auth.requireCurrent(scope)
            container.cloudFileRepository.getOrFetchCloudFiles(forceRefresh = true)
            if (failures == 0) Result.success() else retryOrFail()
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: SessionUnavailableException) { if (auth.isCurrent(scope)) retryOrFail() else Result.failure() }
        catch (_: IncompleteAlbumException) { Result.failure() }
        catch (_: Exception) { retryOrFail() }
    }

    private fun retryOrFail() = if (runAttemptCount < 3) Result.retry() else Result.failure()

    companion object {
        private const val OWNER = "owner_id"
        private const val ALBUM = "album_id"
        fun name(owner: String, album: String) = "album-cloud:$owner:$album"

        suspend fun enqueue(context: Context, owner: String, album: String) = withContext(Dispatchers.IO) {
            require(owner.isNotBlank() && album.isNotBlank())
            val request = OneTimeWorkRequestBuilder<AlbumCloudWorker>()
                .setInputData(workDataOf(OWNER to owner, ALBUM to album))
                .addTag("album-request:${System.currentTimeMillis()}")
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(name(owner, album), ExistingWorkPolicy.KEEP, request).result.get()
        }
    }
}
