package com.aura.music

import androidx.compose.runtime.*
import com.aura.music.domain.identity.*
import kotlinx.coroutines.*
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.*

class AsyncIndexStateTest {
    @Test fun obsoleteOrCancelledBuildCannotPublishForAnotherAccount() = runBlocking {
        val state = AsyncIndexState<String>()
        val first = Any(); val second = Any()
        val entered = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val stale = launch(start = CoroutineStart.UNDISPATCHED) {
            state.rebuild(first) { withContext(NonCancellable) { entered.complete(Unit); release.await() }; "account-A" }
        }
        entered.await()
        stale.cancel()
        state.rebuild(second) { "account-B" }
        release.complete(Unit); stale.join()
        assertNull(state.valueFor(first))
        assertEquals("account-B", state.valueFor(second))
    }

    private class UnitApplier : AbstractApplier<Unit>(Unit) {
        override fun insertBottomUp(index: Int, instance: Unit) {}
        override fun insertTopDown(index: Int, instance: Unit) {}
        override fun move(from: Int, to: Int, count: Int) {}
        override fun remove(index: Int, count: Int) {}
        override fun onClear() {}
    }

    @Test fun oneScreenIndexServesThousandRowsWithoutRebuildingOnRecomposition() = runBlocking {
        val uiThread = Thread.currentThread().id
        val clock = BroadcastFrameClock()
        val recomposer = Recomposer(coroutineContext + clock)
        val runner = launch(clock) { recomposer.runRecomposeAndApplyChanges() }
        val composition = Composition(UnitApplier(), recomposer)
        val builds = AtomicInteger()
        var rows by mutableStateOf(listOf(1, 2))
        var owner by mutableStateOf<Any>(Any())
        var unrelated by mutableStateOf(0)
        var published: List<Int> = emptyList()
        var observedRecomposition = -1
        composition.setContent {
            val snapshot = rows
            val index = rememberAsyncIndex(emptyList<Int>(), snapshot, owner) {
                assertNotEquals(uiThread, Thread.currentThread().id)
                builds.incrementAndGet()
                snapshot
            }
            repeat(1000) { published = index }
            observedRecomposition = unrelated
        }
        suspend fun awaitRendered(predicate: () -> Boolean) = withTimeout(5000) {
            while (!predicate()) {
                androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
                clock.sendFrame(System.nanoTime())
                delay(5)
            }
        }
        try {
            awaitRendered { published == listOf(1, 2) }; assertEquals(1, builds.get())
            repeat(20) { unrelated++ }; awaitRendered { observedRecomposition == 20 }; assertEquals(1, builds.get())
            rows = listOf(3, 4); awaitRendered { published == listOf(3, 4) }; assertEquals(2, builds.get())
            owner = Any(); awaitRendered { builds.get() == 3 }
        } finally { composition.dispose(); recomposer.cancel(); runner.cancelAndJoin() }
    }
}
