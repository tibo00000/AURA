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
class LocalIsrcReviewTest {
    @get:Rule val temp = TemporaryFolder()
    private lateinit var db: AuraDatabase
    private lateinit var auth: AuthSessionManager
    private lateinit var api: AuraApiService
    private val code = "GBDUW0000059"
    private var allowed = true
    private var searches = 0
    private var details = 0
    private var updates = 0
    private var inventories = 0
    private var changes = 0
    private var failed = false
    private var partial = false
    private var hook: () -> Unit = {}
    private var clouds = emptyList<SyncedFileResponseData>()
    private fun track(id: String = "local-A") = TrackEntity(id, null, null, "Song (Live)", "song live", "Artist",
        displayAlbumTitle = "Album", durationMs = 180_000, coverUri = "content://art/A", canonicalAudioSourceType = "local",
        isLiked = true, isDownloadedByAura = false, createdAt = 1, updatedAt = 2)
    private fun candidate(id: String = "deezer:42") = TrackSummary(id, "Song (Live)", "Artist", "Album", 180_000, null)
    private var rows = listOf(candidate())
    private fun detail() = MetadataResolveResultDto("resolved", title = "Song (Live)",
        artists = listOf(ArtistCreditDto("art", "Artist")), albumTitle = "Album", durationMs = 180_000, isrc = code)
    private var resolved = detail()
    private fun owner() = auth.sessionScope.value!!
    private fun coordinator() = LocalIsrcReviewCoordinator(db, auth, api,
        { inventories++; clouds }, { allowed }, { changes++ })

    @Before fun setup() {
        db = Room.databaseBuilder<AuraDatabase>(RuntimeEnvironment.getApplication(), File(temp.root, "review.db").absolutePath,
            factory = { AuraDatabaseConstructor.initialize() }).setDriver(AndroidSQLiteDriver()).build()
        auth = AuthSessionManager(MemorySessionStore(StoredSession(token("A"), "refresh", "A", null)),
            { _, _ -> error("No sign-in") }, { error("No refresh") }, { 1000 })
        api = java.lang.reflect.Proxy.newProxyInstance(AuraApiService::class.java.classLoader, arrayOf(AuraApiService::class.java)) { _, method, args ->
            when (method.name) {
                "search" -> {
                    searches++; hook()
                    if (failed) throw java.io.IOException("offline")
                    AuraResponse(data = SearchResponseData(args!![0] as String, null, tracks = rows), meta = ResponseMeta(partialFailure = partial))
                }
                "resolveMissingMetadata" -> {
                    details++
                    val request = args!![1] as MetadataResolveRequestDto
                    assertTrue(request.isrcOnly)
                    assertEquals(com.aura.music.data.playlist.PlaylistRecordingIdentity.parse("42")!!.canonicalId, request.trackId)
                    AuraResponse(data = resolved)
                }
                "updateSyncFileMetadata" -> {
                    updates++
                    val request = args!![2] as SyncedFileMetadataUpdateRequest
                    assertEquals(code, request.isrc)
                    val live = runBlocking { db.trackDao().getRawTrackById(args[1] as String)!!.isrc }
                    if (request.replaceIsrc) {
                        assertFalse(request.fillMissingOnly); assertEquals(live, request.expectedIsrc)
                    } else { assertTrue(request.fillMissingOnly); assertNull(live) }
                    AuraResponse(data = clouds.single { it.trackId == args[1] }.copy(isrc = request.isrc))
                }
                else -> error("Unexpected network: ${method.name}")
            }
        } as AuraApiService
    }
    @After fun close() { db.close() }
    private suspend fun add(vararg tracks: TrackEntity) {
        tracks.forEach { db.trackDao().upsertTrack(it) }
        db.metadataTransitionDao().beginRun(MetadataTransitionRunEntity("A", 2))
        db.metadataTransitionDao().seed(tracks.map { MetadataTransitionStateEntity("A", it.id, 2, "unidentified") })
    }
    private suspend fun status(id: String = "local-A") = db.metadataTransitionDao().state("A", 3, id)!!.status

    @Test fun uniqueStrictMatchAddsOnlyTargetCodeAndPersistsCloudBeforeRoom() = runBlocking {
        val original = track(); add(original)
        clouds = listOf(SyncedFileResponseData(original.id, updatedAt = "revision-1"), SyncedFileResponseData("audio-B", isrc = "FR9W12600001"))
        coordinator().pass(owner())
        val stored = db.trackDao().getRawTrackById(original.id)!!
        assertEquals(code, stored.isrc)
        assertEquals(original, stored.copy(isrc = null, updatedAt = original.updatedAt))
        assertEquals(1, updates); assertEquals(1, searches); assertEquals(1, details); assertEquals(1, changes)
        assertEquals("resolved", status())
        coordinator().pass(owner())
        assertEquals(1, searches); assertEquals(1, updates)
    }

    @Test fun ambiguousSearchDoesNotFetchDetailsAndManualChoiceCanResolveIt() = runBlocking {
        add(track()); rows = listOf(candidate(), candidate("deezer:43"))
        val job = coordinator(); job.pass(owner())
        assertEquals("needs_review", status()); assertEquals(0, details + updates)
        job.confirm(owner(), job.reviewTracks(owner()).single(), rows.first())
        assertEquals(code, db.trackDao().getRawTrackById("local-A")!!.isrc)
        assertTrue(job.reviewTracks(owner()).isEmpty())
        assertEquals(1, details); assertEquals(0, updates)
    }

    @Test fun negativeChoiceSurvivesRestartAndDoesNotStartANewInventory() = runBlocking {
        add(track()); rows = emptyList()
        coordinator().pass(owner())
        coordinator().leaveWithoutIsrc(owner(), track())
        add(track("later-file"))
        val restarted = coordinator(); restarted.pass(owner())
        assertEquals("left_without_isrc", status()); assertTrue(restarted.reviewTracks(owner()).isEmpty())
        assertEquals(1, searches); assertNull(db.trackDao().getRawTrackById("local-A")!!.isrc)
        assertNull(db.metadataTransitionDao().state("A", 3, "later-file"))
    }

    @Test fun versionsMissingAlbumAndDifferentDurationsNeverAutoAssign() = runBlocking {
        val original = track()
        for (different in listOf(original.copy(title = "Song"), original.copy(displayAlbumTitle = null),
            original.copy(displayAlbumTitle = "Unknown album"), original.copy(durationMs = null),
            original.copy(durationMs = 185_000), original.copy(displayArtistName = "Other"))) {
            assertNull(LocalIsrcMatching.uniqueCandidate(different, listOf(candidate())))
        }
        assertTrue(LocalIsrcMatching.confirmed(original, detail()))
        assertFalse(LocalIsrcMatching.confirmed(original, detail().copy(title = "Song (Remastered)")))
        assertFalse(LocalIsrcMatching.confirmed(original, detail().copy(isrc = "bad")))
        assertFalse(LocalIsrcMatching.confirmed(original, MetadataResolveResultDto("resolved", isrc = code)))
        add(original); resolved = detail().copy(title = "Song (Studio)")
        coordinator().pass(owner())
        assertEquals("needs_review", status()); assertNull(db.trackDao().getRawTrackById(original.id)!!.isrc)
    }

    @Test fun cappedAndPartialResponsesNeverEstablishUniqueness() = runBlocking {
        add(track()); rows = listOf(candidate()) + (1..24).map { candidate("deezer:${it + 100}").copy(title = "Unrelated") }
        coordinator().pass(owner())
        assertEquals("needs_review", status()); assertEquals(0, details)
        assertNull(LocalIsrcMatching.uniqueCandidate(track(), rows))
        add(track("local-B")) // New snapshot is deliberately not automatic; test partial on a fresh owner ledger instead.
        partial = true
        assertTrue(runCatching { coordinator().search(owner(), "different query") }.isFailure)
    }

    @Test fun offlineAndIncompleteBasePassDoNotPerformNetworkWork() = runBlocking {
        db.trackDao().upsertTrack(track())
        coordinator().pass(owner()); assertEquals(0, searches)
        assertEquals(0, db.metadataTransitionDao().hasRun("A", 3))
        add(track()); allowed = false
        val job = coordinator(); job.pass(owner())
        assertEquals("waiting_network", job.progress.value!!.phase); assertEquals(0, searches + details + inventories)
        allowed = true; job.pass(owner())
        assertEquals(code, db.trackDao().getRawTrackById("local-A")!!.isrc)
    }

    @Test fun retriesStopAfterThreeAndEnterManualReview() = runBlocking {
        add(track()); failed = true
        repeat(5) { coordinator().pass(owner()) }
        assertEquals(3, searches); assertEquals("needs_review", status())
        assertEquals(1, coordinator().reviewTracks(owner()).size)
    }

    @Test fun exactProviderFailureAndConflictingCloudRequireReview() = runBlocking {
        add(track("42"), track())
        clouds = listOf(SyncedFileResponseData("local-A", isrc = "FR9W12600001"))
        repeat(3) { coordinator().pass(owner()) }
        assertEquals("needs_review", status("42")); assertEquals("needs_review", status())
        assertEquals(0, updates)
        assertNull(db.trackDao().getRawTrackById("local-A")!!.isrc)
    }

    @Test fun catalogueCodeContradictionAndUnavailableCodeStayForManualResolution() = runBlocking {
        add(track()); rows = listOf(candidate().copy(isrc = "FR9W12600001"))
        val job = coordinator(); job.pass(owner())
        assertEquals("needs_review", status()); assertEquals(1, details)
        assertEquals(0, inventories + updates)
        assertTrue(runCatching { job.confirm(owner(), track(), rows.first()) }.isFailure)
        assertNull(db.trackDao().getRawTrackById("local-A")!!.isrc)
        rows = listOf(candidate()); resolved = detail().copy(status = "unidentified", isrc = null)
        assertTrue(runCatching { job.confirm(owner(), track(), rows.first()) }.isFailure)
        assertEquals("needs_review", status())
    }

    @Test fun changedTrackIsNotOverwrittenAndCanBeReviewedWithFreshMetadata() = runBlocking {
        add(track())
        hook = { runBlocking { db.trackDao().upsertTrack(track().copy(title = "Corrected")) } }
        val job = coordinator(); job.pass(owner())
        assertNull(db.trackDao().getRawTrackById("local-A")!!.isrc)
        assertEquals("skipped_changed", status())
        assertEquals("Corrected", job.reviewTracks(owner()).single().title)
        assertEquals(1, job.progress.value!!.review)
        assertTrue(runCatching { job.confirm(owner(), track(), candidate()) }.isFailure)
    }

    @Test fun newKnownCodeAndChangedAccountArePreserved() = runBlocking {
        add(track())
        hook = { runBlocking { db.trackDao().upsertTrack(track().copy(isrc = "FR9W12600001")) } }
        coordinator().pass(owner())
        assertEquals("FR9W12600001", db.trackDao().getRawTrackById("local-A")!!.isrc)
        assertTrue(coordinator().reviewTracks(owner()).isEmpty())
        add(track("local-B"))
        val stale = owner()
        hook = { runBlocking { auth.logout() } }
        assertTrue(runCatching { coordinator().search(stale, "fresh query") }.exceptionOrNull() is CancellationException)
        assertNull(db.trackDao().getRawTrackById("local-B")!!.isrc)
    }

    @Test fun cachedDetailDoesNotHideAContradictoryCodeInAnotherSearchResponse() = runBlocking {
        add(track(), track("local-B").copy(title = "SONG (LIVE)"))
        hook = { if (searches == 2) rows = listOf(candidate().copy(isrc = "FR9W12600001")) }
        coordinator().pass(owner())
        assertEquals("resolved", status()); assertEquals("needs_review", status("local-B"))
        assertEquals(code, db.trackDao().getRawTrackById("local-A")!!.isrc)
        assertNull(db.trackDao().getRawTrackById("local-B")!!.isrc)
        assertEquals(2, searches); assertEquals(1, details)
    }

    @Test fun choiceSnapshotSurvivesRecreationAndRecordsWhatWasActuallySelected() = runBlocking {
        add(track()); rows = listOf(candidate().copy(title = "Another title", displayArtistName = "Another artist"))
        val job = coordinator(); job.pass(owner())
        assertEquals("needs_review", status())
        job.confirm(owner(), track(), rows.single())
        val entry = coordinator().processedTracks(owner()).single()
        assertEquals("Another title", entry.choice!!.title)
        assertEquals("Another artist", entry.choice!!.artist)
        assertEquals(code, entry.choice!!.isrc); assertFalse(entry.choice!!.automatic)
        assertTrue(entry.decidedAt != null); assertEquals("Song (Live)", entry.track.title)
        assertTrue(hasDifferentTitle(entry.track.title, entry.choice!!.title))
        assertFalse(hasDifferentTitle(" Song   (Live) ", "song (live)"))
        assertTrue(hasDifferentTitle("Song", "Song (Live)"))
    }

    @Test fun explicitCorrectionUsesExpectedCodeAndCloudAckAndKeepsAllOtherTargetFields() = runBlocking {
        val original = track().copy(isrc = "FR9W12600001")
        add(original)
        db.metadataTransitionDao().save(MetadataTransitionStateEntity("A", original.id, 3, "resolved"))
        clouds = listOf(SyncedFileResponseData(original.id, isrc = original.isrc, updatedAt = "r1"))
        val job = coordinator()
        assertNull(job.processedTracks(owner()).single().choice) // Legacy choices cannot be invented.
        job.confirm(owner(), original, candidate())
        val stored = db.trackDao().getRawTrackById(original.id)!!
        assertEquals(code, stored.isrc)
        assertEquals(original, stored.copy(isrc = original.isrc, updatedAt = original.updatedAt))
        assertEquals(1, updates); assertEquals(1, changes)
        assertEquals("resolved", status()); assertEquals(code, job.processedTracks(owner()).single().choice!!.isrc)
        // A stale local row cannot replace the decision again.
        assertTrue(runCatching { job.confirm(owner(), original, candidate()) }.isFailure)
        assertEquals(code, db.trackDao().getRawTrackById(original.id)!!.isrc)
    }

    @Test fun corruptSnapshotsAndNegativeDecisionsDoNotBlockHistoryOrARevisedChoice() = runBlocking {
        add(track()); rows = emptyList()
        val job = coordinator(); job.pass(owner()); job.leaveWithoutIsrc(owner(), track())
        val state = db.metadataTransitionDao().state("A",3,"local-A")!!
        db.metadataTransitionDao().save(state.copy(choiceJson = "broken-json"))
        assertNull(job.processedTracks(owner()).single().choice)
        job.confirm(owner(), track(), candidate())
        assertEquals(code, job.processedTracks(owner()).single().track.isrc)
    }

    @Test fun missingCatalogueDurationNeverPermitsAnAutomaticMatch() = runBlocking {
        add(track()); rows = listOf(candidate().copy(durationMs = null))
        val job = coordinator(); job.pass(owner())
        assertEquals("needs_review", status()); assertEquals(0, details)
        assertNull(db.trackDao().getRawTrackById("local-A")!!.isrc)
        job.confirm(owner(), track(), rows.single())
        assertEquals(code, db.trackDao().getRawTrackById("local-A")!!.isrc)
    }

    @Test fun workIsBoundedAndSearchDetailCachesAreReusedWithinTheSession() = runBlocking {
        add(*(1..12).map { track("local-$it") }.toTypedArray())
        val job = coordinator(); job.pass(owner())
        assertEquals(5, job.progress.value!!.analysed); assertEquals("throttled", job.progress.value!!.phase)
        assertEquals(1, searches); assertEquals(1, details); assertEquals(1, inventories)
        job.pass(owner()); job.pass(owner())
        assertEquals(12, job.progress.value!!.added); assertEquals("completed", job.progress.value!!.phase)
        assertEquals(1, searches); assertEquals(1, details)
    }

    private fun token(user: String): String {
        val payload = """{"sub":"$user","exp":9999999999}"""
        return "header.${java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(payload.toByteArray())}.signature"
    }
}
