package com.aura.music.data.metadata

import android.app.Application
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import com.aura.music.core.*
import com.aura.music.data.local.*
import com.aura.music.data.network.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, manifest = Config.NONE)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
class IsrcEnrichmentTest {
    @get:Rule val temp = TemporaryFolder()
    private lateinit var db: AuraDatabase
    private lateinit var auth: AuthSessionManager
    private lateinit var api: AuraApiService
    private var allowed = true
    private var clouds = emptyList<SyncedFileResponseData>()
    private var calls = 0
    private var inventoryCalls = 0
    private var updates = 0
    private var hook: () -> Unit = {}
    private var failure = false
    private val code = "GBDUW0000059"
    private fun track(id: String, isrc: String? = null) = TrackEntity(id, null, null,
        "Manual title", "manual title", "Manual artist", displayAlbumTitle = "My album", coverUri = "content://art/A",
        canonicalAudioSourceType = "local", isLiked = true, isDownloadedByAura = false, createdAt = 1, updatedAt = 2, isrc = isrc)

    @Before fun setup() {
        db = Room.databaseBuilder<AuraDatabase>(RuntimeEnvironment.getApplication(), File(temp.root,"isrc.db").absolutePath,
            factory = { AuraDatabaseConstructor.initialize() }).setDriver(AndroidSQLiteDriver()).build()
        auth = AuthSessionManager(MemorySessionStore(StoredSession(token("A"),"refresh","A",null)),
            { _, _ -> error("No sign-in") }, { error("No refresh") }, { 1000 })
        api = java.lang.reflect.Proxy.newProxyInstance(AuraApiService::class.java.classLoader, arrayOf(AuraApiService::class.java)) { _,method,args ->
            when (method.name) {
                "resolveMissingMetadata" -> {
                    calls++; hook()
                    assertTrue((args!![1] as MetadataResolveRequestDto).isrcOnly)
                    if (failure) throw java.io.IOException("offline")
                    AuraResponse(data = MetadataResolveResultDto("resolved", isrc = code))
                }
                "updateSyncFileMetadata" -> {
                    updates++
                    val request = args!![2] as SyncedFileMetadataUpdateRequest
                    assertEquals(code, request.isrc)
                    assertTrue(request.fillMissingOnly)
                    AuraResponse(data = clouds.single { it.trackId == args[1] }.copy(isrc = request.isrc))
                }
                else -> error("Unexpected network: ${method.name}")
            }
        } as AuraApiService
    }
    @After fun close() { db.close() }
    private fun coordinator() = IsrcEnrichmentCoordinator(db,auth,api,
        { inventoryCalls++; clouds }, { error("No Spotify request expected") }, { allowed }, {}, { clouds })

    @Test fun cachedCodeWorksOfflineAndDoesNotChangeTargetFieldsOrAudio() = runBlocking {
        val original = track("target-A")
        db.trackDao().upsertTrack(original)
        clouds = listOf(SyncedFileResponseData("target-A", isrc = code), SyncedFileResponseData("audio-B", isrc = "FR9W12600001"))
        allowed = false
        val job = coordinator(); job.pass(auth.sessionScope.value!!)
        val stored = db.trackDao().getRawTrackById(original.id)!!
        assertEquals(code, stored.isrc)
        assertEquals(original, stored.copy(isrc = null, updatedAt = original.updatedAt))
        assertEquals(0, calls + updates + inventoryCalls)
        assertEquals(1, job.progress.value!!.added)
        assertEquals("completed", job.progress.value!!.phase)
    }

    @Test fun linkedAudioDoesNotSupplyAnIsrcToAnUnknownTarget() = runBlocking {
        db.trackDao().upsertTrack(track("local-target"))
        clouds = listOf(SyncedFileResponseData("audio-B", isrc = code))
        coordinator().pass(auth.sessionScope.value!!)
        assertNull(db.trackDao().getRawTrackById("local-target")!!.isrc)
        assertEquals(0, calls + updates)
    }

    @Test fun cachedProviderAliasesAvoidNetworkAndContradictoryAliasesRequireReview() = runBlocking {
        db.trackDao().upsertTrack(track("42")); db.trackDao().upsertTrack(track("43"))
        val canonical = com.aura.music.data.playlist.PlaylistRecordingIdentity.parse("42")!!.canonicalId
        clouds = listOf(SyncedFileResponseData(canonical,isrc=code),
            SyncedFileResponseData("43",isrc=code), SyncedFileResponseData("deezer:43",isrc="FR9W12600001"))
        allowed = false
        coordinator().pass(auth.sessionScope.value!!)
        assertEquals(code,db.trackDao().getRawTrackById("42")!!.isrc)
        assertNull(db.trackDao().getRawTrackById("43")!!.isrc)
        assertEquals("needs_review",db.metadataTransitionDao().states("A",2).single { it.trackId=="43" }.status)
        assertEquals(0,calls+updates+inventoryCalls)
    }

    @Test fun exactLookupPersistsCloudBeforeLocalAndResumesWithoutRepeating() = runBlocking {
        db.trackDao().upsertTrack(track("42"))
        clouds = listOf(SyncedFileResponseData("42", updatedAt = "revision-1"))
        val owner = auth.sessionScope.value!!
        coordinator().pass(owner)
        assertEquals(code, db.trackDao().getRawTrackById("42")!!.isrc)
        assertEquals(1, calls); assertEquals(1, updates)
        coordinator().pass(owner)
        assertEquals(1, calls); assertEquals(1, updates)
        assertEquals(1, db.metadataTransitionDao().progress("A",2).added)
    }

    @Test fun alreadyKnownTracksNeverRequestMetadata() = runBlocking {
        db.trackDao().upsertTrack(track("42",code))
        val job = coordinator(); job.pass(auth.sessionScope.value!!)
        assertEquals(0, calls + inventoryCalls + updates)
        assertEquals(0, job.progress.value!!.total)
    }

    @Test fun networkPolicyPausesAndResumesPendingWork() = runBlocking {
        db.trackDao().upsertTrack(track("42")); allowed = false
        val job = coordinator(); val owner = auth.sessionScope.value!!
        job.pass(owner)
        assertEquals("waiting_network", job.progress.value!!.phase)
        assertEquals(0, calls + inventoryCalls)
        allowed = true; job.pass(owner)
        assertEquals(code, db.trackDao().getRawTrackById("42")!!.isrc)
    }

    @Test fun retryBudgetSurvivesFreshCoordinatorInstances() = runBlocking {
        db.trackDao().upsertTrack(track("42")); failure = true
        repeat(5) { coordinator().pass(auth.sessionScope.value!!) }
        assertEquals(3, calls)
        assertEquals("unavailable", db.metadataTransitionDao().states("A",2).single().status)
    }

    @Test fun catalogueBudgetAndDurableResumeCoverMoreThanOneBatch() = runBlocking {
        (1..25).forEach { db.trackDao().upsertTrack(track(it.toString())) }
        val owner = auth.sessionScope.value!!
        coordinator().pass(owner); assertEquals(10, calls)
        assertEquals(10, db.metadataTransitionDao().progress("A",2).analysed)
        coordinator().pass(owner); assertEquals(20, calls)
        val final = coordinator(); final.pass(owner)
        assertEquals(25, calls); assertEquals(25, final.progress.value!!.added)
    }

    @Test fun changedAccountCancelsBeforeWritingOrPublishingResults() = runBlocking {
        db.trackDao().upsertTrack(track("42"))
        val owner = auth.sessionScope.value!!
        hook = { runBlocking { auth.logout() } }
        val job = coordinator()
        assertTrue(runCatching { job.pass(owner) }.exceptionOrNull() is CancellationException)
        assertNull(db.trackDao().getRawTrackById("42")!!.isrc)
        assertEquals(0, job.progress.value!!.added)
        assertEquals("pending", db.metadataTransitionDao().states("A",2).single().status)
    }

    @Test fun concurrentKnownCodeWinsAndConflictIsRecorded() = runBlocking {
        db.trackDao().upsertTrack(track("42"))
        hook = { runBlocking { db.trackDao().upsertTrack(track("42","FR9W12600001")) } }
        coordinator().pass(auth.sessionScope.value!!)
        assertEquals("FR9W12600001", db.trackDao().getRawTrackById("42")!!.isrc)
        assertEquals("needs_review", db.metadataTransitionDao().states("A",2).single().status)
    }
}
