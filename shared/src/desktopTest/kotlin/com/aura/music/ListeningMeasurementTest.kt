package com.aura.music

import com.aura.music.domain.player.*
import kotlin.test.*

class ListeningMeasurementTest {
    private fun accumulator(duration: Long? = 100_000, position: Long = 0, speed: Float = 1f) =
        ListeningAccumulator(ListeningMeasurement("listen-v1:one", "A", "target", "entry", 0, 0, duration), 0, position, speed)

    @Test fun pauseBufferingWallClockChangesAndResumeCountOnlyHeardTime() {
        val a = accumulator()
        a.sample(10_000, 10_000, 10_000, 100_000, false)
        a.pause()
        a.sample(60_000, -100_000, 10_000, 100_000, false)
        a.sample(65_000, 5, 10_000, 100_000, true)
        a.sample(85_000, 10, 30_000, 100_000, false)
        val value = a.finish("stopped")
        assertEquals(30_000L, value.listenedMs)
        assertEquals(30.0, value.completionPercent)
        assertTrue(value.qualified)
        assertEquals(1, value.pauseCount)
    }

    @Test fun seekingNearEndAndRepeatingASectionDoNotFabricateCompletion() {
        val a = accumulator()
        a.seek(10_000, 10_000, 10_000, 90_000, 100_000, true, 1f)
        a.sample(15_000, 15_000, 95_000, 100_000, true)
        a.seek(15_000, 15_000, 95_000, 0, 100_000, true, 1f)
        a.sample(25_000, 25_000, 10_000, 100_000, false)
        val value = a.finish("skipped", "next")
        assertEquals(25_000L, value.listenedMs)
        assertEquals(15.0, value.completionPercent)
        assertFalse(value.qualified)
        assertFalse(value.complete)
        assertEquals(2, value.seekCount)
    }

    @Test fun speedAndShortTracksUseAudibleTimeAndUnknownDurationStaysUnknown() {
        val fast = accumulator(10_000, speed = 2f)
        fast.sample(5_000, 5_000, 10_000, 10_000, false, 2f)
        val value = fast.finish("completed")
        assertEquals(5_000L, value.listenedMs)
        assertEquals(100.0, value.completionPercent)
        assertTrue(value.qualified && value.complete)
        val unknown = accumulator(null)
        unknown.sample(40_000, 40_000, 40_000, null, false)
        assertNull(unknown.finish("completed").completionPercent)
        assertFalse(unknown.finish("completed").complete)
    }

    @Test fun startingMidTrackAndUnexpectedJumpsDoNotCountSkippedAudio() {
        val a = accumulator(position = 60_000)
        a.sample(10_000, 10_000, 70_000, 100_000, true)
        a.sample(11_000, 11_000, 99_000, 100_000, false)
        val value = a.finish("completed")
        assertEquals(10_000L, value.listenedMs)
        assertEquals(10.0, value.completionPercent)
        assertFalse(value.complete)
    }
}
