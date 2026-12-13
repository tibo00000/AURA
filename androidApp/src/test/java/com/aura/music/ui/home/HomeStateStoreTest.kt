package com.aura.music.ui.home

import com.aura.music.data.network.*
import com.aura.music.data.local.TrackListRow
import com.aura.music.data.repository.ResumeItem
import com.aura.music.data.repository.HomeStateStore
import com.aura.music.data.repository.HomeDataSource
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeStateStoreTest {
    private val now = java.time.Instant.parse("2026-12-13T10:00:00Z").toEpochMilli()
    private fun ready(generation: String = "one") = WeeklyMixData(status = "ready", week = "2026-12-07",
        tracks = (1..30).map { WeeklyMixTrack("track:$it") }, generationId = generation,
        validUntil = "2026-12-14T06:00:00+01:00")
    private class Source : HomeDataSource {
        var calls = 0
        var result: suspend (Boolean, Boolean) -> WeeklyMixData = { _, _ -> error("No response") }
        var recentResponse: suspend () -> List<TrackListRow> = { emptyList() }
        var isLocal = false
        override suspend fun resume() = listOf(ResumeItem.Favorites)
        override suspend fun likedCount() = 12
        override suspend fun recent() = recentResponse()
        override suspend fun mix(exploration: Boolean, renew: Boolean): WeeklyMixData { calls++; return result(exploration, renew) }
        override suspend fun localReady(mix: WeeklyMixData) = isLocal
        override suspend fun profiles() { awaitCancellation() }
    }

    @Test fun pendingRequestHasNoFiveSecondDeadlineAndSurvivesNavigation() = runTest {
        val source = Source(); val reply = CompletableDeferred<WeeklyMixData>()
        source.result = { _, _ -> reply.await() }
        val store = HomeStateStore(source, MutableStateFlow("a"), backgroundScope) { now + testScheduler.currentTime }
        runCurrent(); store.refreshMix(false); runCurrent()
        // The screen can detach. Only the store owns the request. Reattaching
        // shares it, even after the rejected five-second display threshold.
        advanceTimeBy(15_000); store.refreshMix(false); runCurrent()
        assertEquals(1, source.calls)
        assertTrue(store.mix(false).value.checking); assertNull(store.mix(false).value.error)
        reply.complete(ready()); runCurrent()
        assertTrue(store.mix(false).value.confirmed)
        store.refreshMix(false); runCurrent(); assertEquals(1, source.calls)
    }

    @Test fun staleContentIsRetainedWhileRealVerificationRuns() = runTest {
        val source = Source(); source.result = { _, _ -> ready() }
        val store = HomeStateStore(source, MutableStateFlow("a"), backgroundScope) { now + testScheduler.currentTime }
        runCurrent(); store.refreshMix(false); runCurrent()
        advanceTimeBy(31_000)
        val reply = CompletableDeferred<WeeklyMixData>(); source.result = { _, _ -> reply.await() }
        store.refreshMix(false); runCurrent()
        assertEquals(30, store.mix(false).value.data!!.tracks.size)
        assertTrue(store.mix(false).value.checking); assertFalse(store.mix(false).value.confirmed)
        reply.complete(WeeklyMixData(status = "preparing", readyCount = 8, week = "2026-12-07")); runCurrent()
        assertEquals(8, store.mix(false).value.data!!.readyCount)
        assertTrue(store.mix(false).value.data!!.tracks.isEmpty())
    }

    @Test fun renewInvalidatesOldReadyBeforeResponseAndFencesPreviousRequest() = runTest {
        val source = Source(); source.result = { _, _ -> ready() }
        val store = HomeStateStore(source, MutableStateFlow("a"), backgroundScope) { now }
        runCurrent(); store.refreshMix(false); runCurrent()
        val old = CompletableDeferred<WeeklyMixData>(); val renewed = CompletableDeferred<WeeklyMixData>()
        source.result = { _, renew -> if (renew) renewed.await() else withContext(NonCancellable) { old.await() } }
        store.refreshMix(false, force = true); runCurrent()
        store.refreshMix(false, renew = true); runCurrent()
        assertNull(store.mix(false).value.data); assertFalse(store.mix(false).value.localReady)
        renewed.complete(WeeklyMixData(status = "pending", week = "2026-12-07", generationId = "two")); runCurrent()
        old.complete(ready()); runCurrent()
        assertEquals("two", store.mix(false).value.data!!.generationId)
    }

    @Test fun accountChangeClearsAllSectionsAndFencesLateResponse() = runTest {
        val owners = MutableStateFlow<Any?>("a"); val source = Source()
        val old = CompletableDeferred<WeeklyMixData>()
        source.result = { _, _ -> withContext(NonCancellable) { old.await() } }
        val store = HomeStateStore(source, owners, backgroundScope) { now }
        runCurrent(); store.refreshMix(false); runCurrent()
        owners.value = "b"; runCurrent()
        assertEquals("b", store.mix(false).value.owner); assertNull(store.mix(false).value.data)
        old.complete(ready()); runCurrent(); assertNull(store.mix(false).value.data)
        owners.value = null; runCurrent(); assertNull(store.mix(false).value.data)
    }

    @Test fun cloudRecentsNeverBlockLocalSections() = runTest {
        val source = Source(); val recent = CompletableDeferred<List<TrackListRow>>()
        source.recentResponse = { recent.await() }
        val store = HomeStateStore(source, MutableStateFlow("a"), backgroundScope) { now }
        runCurrent()
        assertEquals(listOf(ResumeItem.Favorites), store.local.value.resume)
        assertEquals(12, store.local.value.likedCount); assertNull(store.local.value.recent)
        recent.completeExceptionally(java.io.IOException()); runCurrent()
        assertNotNull(store.local.value.recentError); assertNotNull(store.local.value.resume)
    }

    @Test fun transportFailureAllowsOnlyPhysicallyVerifiedLocalMix() = runTest {
        val source = Source(); source.result = { _, _ -> ready() }
        val store = HomeStateStore(source, MutableStateFlow("a"), backgroundScope) { now }
        runCurrent(); store.refreshMix(false); runCurrent()
        source.result = { _, _ -> throw java.io.IOException() }; source.isLocal = false
        store.refreshMix(false, force = true); runCurrent()
        assertFalse(store.mix(false).value.confirmed); assertFalse(store.mix(false).value.localReady)
        source.isLocal = true; store.refreshMix(false, force = true); runCurrent()
        assertTrue(store.mix(false).value.localReady); assertFalse(store.mix(false).value.confirmed)
    }

    @Test fun serverExpiryAndParisDstBoundariesInvalidateReady() {
        assertTrue(HomeStateStore.expired(ready(), java.time.Instant.parse("2026-12-14T05:00:00Z").toEpochMilli()))
        assertFalse(HomeStateStore.expired(ready(), now))
        val legacy = ready().copy(validUntil = null, week = "2026-03-23")
        assertFalse(HomeStateStore.expired(legacy, java.time.Instant.parse("2026-03-30T03:59:59Z").toEpochMilli()))
        assertTrue(HomeStateStore.expired(legacy, java.time.Instant.parse("2026-03-30T04:00:00Z").toEpochMilli()))
    }

    @Test fun uncertainRenewNeverResurrectsOldGenerationForOfflinePlay() = runTest {
        val source = Source(); source.result = { _, _ -> ready() }; source.isLocal = true
        val store = HomeStateStore(source, MutableStateFlow("a"), backgroundScope) { now }
        runCurrent(); store.refreshMix(false); runCurrent()
        source.result = { _, _ -> throw java.io.IOException() }
        store.refreshMix(false, renew = true); runCurrent()
        assertNull(store.mix(false).value.data); assertFalse(store.mix(false).value.localReady)
        store.refreshMix(false, force = true); runCurrent()
        assertNull(store.mix(false).value.data); assertFalse(store.mix(false).value.localReady)
    }

    @Test fun mutationDuringAnInflightReadGetsAConfirmedFollowup() = runTest {
        val source = Source(); val first = CompletableDeferred<WeeklyMixData>()
        source.result = { _, _ -> if (source.calls == 1) first.await() else ready("after-feedback") }
        val store = HomeStateStore(source, MutableStateFlow("a"), backgroundScope) { now }
        runCurrent(); store.refreshMix(false); runCurrent()
        store.refreshMix(false, force = true)
        first.complete(ready("before-feedback")); runCurrent()
        assertEquals(2, source.calls)
        assertEquals("after-feedback", store.mix(false).value.data!!.generationId)
    }
}
