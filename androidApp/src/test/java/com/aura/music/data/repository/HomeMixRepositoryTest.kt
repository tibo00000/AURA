package com.aura.music.data.repository

import android.app.Application
import android.net.Uri
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import com.aura.music.core.*
import com.aura.music.data.local.*
import com.aura.music.data.media.MediaStoreAudioDataSource
import com.aura.music.data.network.*
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.*
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, manifest = Config.NONE)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
class HomeMixRepositoryTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private lateinit var db: AuraDatabase
    private lateinit var client: HttpClient
    private lateinit var repo: LocalLibraryRepository
    private lateinit var auth: AuthSessionManager
    private lateinit var audio: File
    private var gets = 0
    private val ready = WeeklyMixData(status = "ready", week = "2026-12-07", generationId = "one",
        tracks = (1..30).map { WeeklyMixTrack("track:$it") })

    @Before fun setup() = runBlocking {
        db = Room.inMemoryDatabaseBuilder<AuraDatabase>(context, factory = { AuraDatabaseConstructor.initialize() })
            .setDriver(AndroidSQLiteDriver()).build()
        auth = AuthSessionManager(MemorySessionStore(StoredSession(token("A"), null, "A", null)),
            { _, _ -> error("Unexpected sign-in") }, { error("Unexpected refresh") }, { 1_000 })
        client = HttpClient(MockEngine { error("Unexpected inventory/profile request") })
        val api = object : AuraApiService by KtorAuraApiService(client, "https://example.invalid") {
            override suspend fun weeklyMix(token: String): AuraResponse<WeeklyMixData> { gets++; return AuraResponse(data = ready) }
        }
        repo = LocalLibraryRepository(db, MediaStoreAudioDataSource(context), { error("No sync needed") },
            apiService = api, context = context, authSessionManagerProvider = { auth })
        audio = File.createTempFile("aura-home-audio", ".audio", context.cacheDir).apply { writeBytes(byteArrayOf(1,2,3)) }
        for ((index, track) in ready.tracks.withIndex()) {
            db.trackDao().upsertTrack(TrackEntity(id = track.id, primaryArtistId = null, albumId = null,
                title = track.id, normalizedTitle = track.id, displayArtistName = "Artist",
                canonicalAudioSourceType = "cloud", isLiked = false, isDownloadedByAura = false, createdAt = 1, updatedAt = 1))
            db.trackDao().upsertTrackMediaLinks(listOf(TrackMediaLinkEntity(id = "media:${track.id}",
                trackId = track.id, mediaStoreId = -(index + 1L), contentUri = Uri.fromFile(audio).toString(),
                fileSizeBytes = 3L, mimeType = "audio/mpeg", dateModifiedEpochMs = 1L,
                availabilityStatus = "present", lastScannedAt = 1L)))
        }
    }
    @After fun close() { audio.delete(); client.close(); db.close() }

    @Test fun offlineReadinessRequiresThirtyReadableFilesAndCurrentAccount() = runBlocking {
        assertTrue(repo.localMixAvailable(ready))
        assertFalse(repo.localMixAvailable(ready.copy(tracks = ready.tracks.take(29))))
        assertFalse(repo.localMixAvailable(ready.copy(tracks = List(30) { ready.tracks.first() })))
        audio.writeBytes(byteArrayOf()); assertFalse(repo.localMixAvailable(ready))
        audio.writeBytes(byteArrayOf(1)); assertTrue(repo.localMixAvailable(ready))
        audio.delete(); assertFalse(repo.localMixAvailable(ready))
        auth.logout(); assertFalse(repo.localMixAvailable(ready))
    }

    @Test fun statusReadsNeverFetchInventoryOrPostProfiles() = runBlocking {
        assertEquals("one", repo.loadWeeklyMix().generationId)
        assertEquals("one", repo.loadWeeklyMix().generationId)
        assertEquals(2, gets)
    }
}
