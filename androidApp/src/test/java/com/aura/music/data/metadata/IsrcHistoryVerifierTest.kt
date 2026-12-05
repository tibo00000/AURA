package com.aura.music.data.metadata

import android.app.Application
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import com.aura.music.core.*
import com.aura.music.data.local.*
import com.aura.music.data.network.*
import kotlinx.coroutines.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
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
class IsrcHistoryVerifierTest {
    @get:Rule val temp = TemporaryFolder()
    private lateinit var db: AuraDatabase
    private lateinit var auth: AuthSessionManager
    private lateinit var api: AuraApiService
    private val code = "GBDUW0000059"
    private var calls = 0
    private var allowed = true
    private var failed = false
    private var now = 0L
    private var hook: suspend () -> Unit = {}
    private var result = MetadataResolveResultDto("resolved", title = "Catalogue title", isrc = code,
        artists = listOf(ArtistCreditDto("artist", "Artist")), catalogueTrackId = "deezer:42", albumTitle = "Album")
    private fun owner() = auth.sessionScope.value!!
    private fun verifier() = IsrcHistoryVerifier(db, auth, api, { allowed }, { now })
    private fun track(id: String = "local-A", isrc: String = code) = TrackEntity(id, null, null, "My title", "my title", "Artist",
        canonicalAudioSourceType = "local", isLiked = true, isDownloadedByAura = false, createdAt = 1, updatedAt = 2, isrc = isrc)
    @Before fun setup() {
        db = Room.databaseBuilder<AuraDatabase>(RuntimeEnvironment.getApplication(), File(temp.root, "history.db").absolutePath,
            factory = { AuraDatabaseConstructor.initialize() }).setDriver(AndroidSQLiteDriver()).build()
        val payload = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("""{"sub":"A","exp":9999999999}""".toByteArray())
        auth = AuthSessionManager(MemorySessionStore(StoredSession("header.$payload.signature", "refresh", "A", null)),
            { _, _ -> error("No sign-in") }, { error("No refresh") }, { 1000 })
        api = java.lang.reflect.Proxy.newProxyInstance(AuraApiService::class.java.classLoader, arrayOf(AuraApiService::class.java)) { _, method, args ->
            check(method.name == "resolveMissingMetadata") { "Unexpected network: ${method.name}" }
            calls++
            val request = args!![1] as MetadataResolveRequestDto
            assertTrue(request.lookupIsrc); assertTrue(request.isrcOnly); assertNotNull(request.isrc)
            runBlocking { hook() }
            if (failed) throw java.io.IOException("offline")
            AuraResponse(data = result.copy(isrc = if (result.isrc == code) request.isrc else result.isrc))
        } as AuraApiService
    }
    @After fun close() { db.close() }
    private suspend fun seed(vararg rows: TrackEntity) {
        rows.forEach { db.trackDao().upsertTrack(it) }
        db.metadataTransitionDao().seed(rows.map { MetadataTransitionStateEntity("A", it.id, 3, "resolved") })
    }
    @Test fun oldDecisionGetsSeparateLookupAndTargetAndOriginalDecisionNeverChange() = runBlocking {
        val original = track(); seed(original)
        val before = db.metadataTransitionDao().state("A", 3, original.id)
        val job = verifier(); job.pass(owner())
        assertEquals(original, db.trackDao().getRawTrackById(original.id))
        assertEquals(before, db.metadataTransitionDao().state("A", 3, original.id))
        val state = db.metadataTransitionDao().state("A", 4, original.id)!!
        assertEquals("different_title", state.status)
        assertEquals("Catalogue title", Json.decodeFromString<MetadataIsrcCheck>(state.choiceJson!!).result!!.title)
        assertEquals(1, job.progress.value!!.different)
        verifier().pass(owner()); assertEquals(1, calls) // persisted across coordinator recreation
        val rows = db.metadataTransitionDao().processedTracks("A", 3, "Catalogue", 100, true)
        assertEquals(original.id, rows.single().track.id)
        assertNull(rows.single().choiceJson); assertNotNull(rows.single().lookupJson)
    }
    @Test fun duplicateCodesReuseOneCatalogueReadAndMissingResultIsAlsoMemoized() = runBlocking {
        seed(track("1"), track("2")); verifier().pass(owner()); assertEquals(1, calls)
        seed(track("3")); verifier().pass(owner()); assertEquals(1, calls)
        result = MetadataResolveResultDto("unidentified")
        seed(track("4", "FR9W12600001"), track("5", "FR9W12600001"))
        verifier().pass(owner()); assertEquals(2, calls)
        assertEquals("unidentified", db.metadataTransitionDao().state("A", 4, "5")!!.status)
    }
    @Test fun newActualChoiceRequiresNoCatalogueAndWhitespaceDoesNotFlagDifference() = runBlocking {
        val target = track(); seed(target)
        val choice = MetadataReviewChoice("deezer:42", " my  TITLE ", "Artist", isrc = code)
        db.metadataTransitionDao().save(MetadataTransitionStateEntity("A", target.id, 3, "resolved", choiceJson = Json.encodeToString(choice)))
        verifier().pass(owner()); assertEquals(0, calls)
        assertEquals("same_title", db.metadataTransitionDao().state("A", 4, target.id)!!.status)
        assertTrue(db.metadataTransitionDao().processedTracks("A", 3, "", 100, true).isEmpty())
    }
    @Test fun networkBudgetCannotBeBypassedByRepeatedScreenOpenings() = runBlocking {
        seed(*(1..12).map { track("$it", "FR9W126${it.toString().padStart(5, '0')}") }.toTypedArray())
        val job = verifier(); job.pass(owner()); job.pass(owner()); assertEquals(5, calls)
        assertEquals(5, job.progress.value!!.checked)
        now = 60_000; job.pass(owner()); assertEquals(10, calls)
    }
    @Test fun networkPolicyPausesAndTransientFailuresStopAfterThreeAttempts() = runBlocking {
        seed(track()); allowed = false
        val job = verifier(); job.pass(owner()); assertEquals(0, calls)
        allowed = true; failed = true
        repeat(5) { now += 60_000; job.pass(owner()) }
        assertEquals(3, calls)
        assertEquals("unavailable", db.metadataTransitionDao().state("A", 4, "local-A")!!.status)
    }
    @Test fun oldServerAndContradictoryCodeNeverInventAFoundTitle() = runBlocking {
        seed(track()); result = MetadataResolveResultDto("resolved", isrc = code)
        verifier().pass(owner()); assertEquals("unavailable", db.metadataTransitionDao().state("A", 4, "local-A")!!.status)
        seed(track("B")); result = result.copy(isrc = "FR9W12600001")
        verifier().pass(owner()); assertEquals("needs_review", db.metadataTransitionDao().state("A", 4, "B")!!.status)
        assertNull(Json.decodeFromString<MetadataIsrcCheck>(db.metadataTransitionDao().state("A", 4, "B")!!.choiceJson!!).result)
    }
    @Test fun concurrentTrackEditCannotPublishAStaleCheck() = runBlocking {
        val original = track(); seed(original)
        hook = { db.trackDao().replaceConfirmedIsrc(original.id, code, "FR9W12600001", 3) }
        verifier().pass(owner())
        assertEquals("pending", db.metadataTransitionDao().state("A", 4, original.id)!!.status)
        assertEquals("FR9W12600001", db.trackDao().getRawTrackById(original.id)!!.isrc)
    }
    @Test fun sessionChangeCannotPublishOrWriteAnotherOwnersResult() = runBlocking {
        seed(track()); val expectedOwner = owner(); hook = { auth.logout() }
        try { verifier().pass(expectedOwner); fail("Expected cancellation") } catch (_: CancellationException) { }
        assertEquals("pending", db.metadataTransitionDao().state("A", 4, "local-A")!!.status)
        assertNull(db.metadataTransitionDao().state("B", 4, "local-A"))
    }
}
