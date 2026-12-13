package com.aura.music.ui.utils

import android.os.Looper
import com.aura.music.data.local.TrackListRow
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class TrackLookupIndexScalabilityTest {
    @Test fun fiftyThousandRowsCoverConstructionQueriesLargeGroupsAndWeakFallback() = runBlocking {
        val rows = (0 until 50000).map { i -> TrackListRow("row-$i", null, null, "Song $i", "Artist", "Album",
            "content://audio/$i", 180000, null, false, isrc = "USAAA" + i.toString().padStart(7, '0')) }
        val caller = Thread.currentThread()
        val checkedRows = object : AbstractList<TrackListRow>() {
            override val size get() = rows.size
            override fun get(index: Int): TrackListRow {
                assertNotEquals(Looper.getMainLooper().thread, Thread.currentThread())
                assertNotEquals(caller, Thread.currentThread())
                return rows[index]
            }
        }
        val runtime = Runtime.getRuntime()
        val before = runtime.totalMemory() - runtime.freeMemory()
        var start = System.nanoTime()
        val index = TrackLookupIndex.buildAsync(checkedRows)
        val buildMs = (System.nanoTime() - start) / 1000000.0
        withContext(Dispatchers.Default) {
            assertNotEquals(Looper.getMainLooper().thread, Thread.currentThread())
            assertNotEquals(caller, Thread.currentThread())
            start = System.nanoTime()
            rows.forEach { assertEquals(it.id, index.findLocalMatch("target", "", "", null, it.isrc)?.id) }
            val queryMs = (System.nanoTime() - start) / 1000000.0
            val grouped = rows.mapIndexed { i, row -> row.copy(isrc = "GBDUW0000059", title = "Same", contentUri = row.contentUri.takeIf { i == 49999 }) }
            start = System.nanoTime()
            val large = TrackLookupIndex.buildAsync(grouped)
            val groupBuildMs = (System.nanoTime() - start) / 1000000.0
            assertEquals(50000, large.resolveLocalMatch("target", "", "", null, "GBDUW0000059").candidates.size)
            start = System.nanoTime()
            repeat(10000) { assertEquals("row-49999", large.findLocalMatch("target", "", "", null, "GBDUW0000059")?.id) }
            val groupQueriesMs = (System.nanoTime() - start) / 1000000.0
            val weak = TrackLookupIndex.buildAsync(rows.map { it.copy(title = "Same") })
            start = System.nanoTime()
            repeat(10) { assertNull(weak.findLocalMatch("target", "Same", "Artist", "Album", null)) }
            val weakQueriesMs = (System.nanoTime() - start) / 1000000.0
            val heapDelta = runtime.totalMemory() - runtime.freeMemory() - before
            println("TRACK_LOOKUP_50K build_ms=$buildMs queries_50000_ms=$queryMs group_build_ms=$groupBuildMs group_queries_10000_ms=$groupQueriesMs weak_queries_10_ms=$weakQueriesMs heap_delta_bytes=$heapDelta")
        }
    }
}
