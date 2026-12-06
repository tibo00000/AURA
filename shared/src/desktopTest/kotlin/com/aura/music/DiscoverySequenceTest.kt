package com.aura.music

import com.aura.music.domain.player.discoverySequence
import com.aura.music.domain.player.QueuedTrack
import com.aura.music.data.player.QueueManager
import kotlin.test.*

class DiscoverySequenceTest {
    @Test fun everyThirdTrackIsADiscoveryAndFavoritesCycleWithoutLoss() {
        val discoveries = (1..30).map { "mix-$it" }
        val favorites = (1..11).map { "favorite-$it" }
        val result = discoverySequence(discoveries, favorites)
        assertEquals(90, result.size)
        assertEquals(discoveries.toSet(), result.filterIndexed { index, _ -> index % 3 == 2 }.toSet())
        assertTrue(result.filterIndexed { index, _ -> index % 3 != 2 }.all { it in favorites })
        assertEquals(11, result.filter { it in favorites }.take(11).toSet().size)
        assertEquals(discoveries.toSet(), discoverySequence(discoveries, emptyList()).toSet())
        assertTrue(discoverySequence(emptyList<String>(), favorites).isEmpty())
    }

    @Test fun provenanceFollowsStableQueueEntriesThroughShuffleAndReordering() {
        val queue = QueueManager()
        val tracks = (1..9).map { QueuedTrack("id-$it", "Song", "Artist", isDiscovery = it % 3 == 0) }
        queue.setContext("weekly_mix_favorites", "mix", tracks, 0)
        val current = queue.state.value.currentTrack!!.internalId
        queue.toggleShuffle()
        assertEquals(current, queue.state.value.currentTrack!!.internalId)
        assertTrue(queue.getUpcomingContextTracks().filter { it.isDiscovery }.all { it.trackId in setOf("id-3", "id-6", "id-9") })
    }
}
