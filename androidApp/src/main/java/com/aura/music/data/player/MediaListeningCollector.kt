package com.aura.music.data.player

import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import com.aura.music.data.local.ListeningJournal
import com.aura.music.domain.player.*
import kotlinx.coroutines.*
import java.util.UUID

/** Observes the native player, including background/notification/Auto playback. No IO on its looper. */
internal class MediaListeningCollector(
    private val player: Player, scope: CoroutineScope, private val queue: QueueManager,
    private val owner: () -> String?, private val signals: ListeningControlSignals,
    private val persist: (ListeningMeasurement) -> Deferred<Unit>,
    private val elapsed: () -> Long = SystemClock::elapsedRealtime,
    private val wall: () -> Long = System::currentTimeMillis,
) : Player.Listener {
    private var accumulator: ListeningAccumulator? = null
    private var latest: ListeningMeasurement? = null
    private var lastCheckpoint = 0L
    private var blockedOccurrence: String? = null
    private var rebuilding = false
    private var lastSaved: ListeningMeasurement? = null
    private var lastWrite: Deferred<Unit>? = null
    private val ticker: Job

    init {
        player.addListener(this)
        checkpoint()
        ticker = scope.launch { while (isActive) { delay(1_000); checkpoint(false) } }
    }

    private fun key(item: MediaItem?, index: Int): String? = item?.let { it.occurrenceId() ?: "${it.mediaId}#$index" }
    private fun currentKey() = key(player.currentMediaItem, player.currentMediaItemIndex)
    private fun duration() = player.duration.takeIf { it > 0 }

    fun checkpoint(force: Boolean = true): Deferred<Unit>? {
        val item = player.currentMediaItem
        val current = currentKey()
        if (latest != null && latest!!.ownerId != (owner() ?: ListeningJournal.LOCAL_OWNER)) { ownerChanged(); return null }
        if (current != null && current == blockedOccurrence) return null
        if (current != null && current != blockedOccurrence) blockedOccurrence = null
        if (latest != null && current != null && current != latest!!.occurrenceId) {
            finishLatest("replaced")
        }
        if (accumulator == null && item != null && current != null && player.isPlaying && item.mediaId.isNotBlank()) {
            val state = queue.state.value
            val target = (listOfNotNull(state.currentTrack) + state.priorityQueue + state.context?.tracks.orEmpty())
                .firstOrNull { it.internalId == current } ?: state.currentTrack?.takeIf { it.trackId == item.mediaId }
            val value = ListeningMeasurement("listen-v1:${UUID.randomUUID()}", owner() ?: ListeningJournal.LOCAL_OWNER,
                item.mediaId, current, wall(), wall(), duration(), contextType = state.context?.type,
                contextId = state.context?.id, discovery = target?.isDiscovery == true, targetIsrc = target?.isrc)
            latest = value
            accumulator = ListeningAccumulator(value, elapsed(), player.currentPosition, player.playbackParameters.speed)
            lastCheckpoint = elapsed() - 5_000
        }
        val active = accumulator ?: return null
        val same = current == latest?.occurrenceId
        latest = active.sample(elapsed(), wall(), if (same) player.currentPosition else latest!!.positionMs,
            if (same) duration() else latest!!.durationMs, same && player.isPlaying, player.playbackParameters.speed)
        if (force || elapsed() - lastCheckpoint >= 5_000) {
            return saveChanged(latest!!)
        }
        return null
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (player.playbackState == Player.STATE_READY && currentKey() == latest?.occurrenceId) rebuilding = false
        checkpoint()
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST && player.playbackState != Player.STATE_ENDED) {
            accumulator?.pause()
        }
    }

    override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
        discontinuity(old.mediaItem, old.mediaItemIndex, old.positionMs, new.mediaItem, new.mediaItemIndex, new.positionMs, reason)
    }

    internal fun discontinuity(oldItem: MediaItem?, oldIndex: Int, oldPosition: Long,
        newItem: MediaItem?, newIndex: Int, newPosition: Long, reason: Int) {
        val active = accumulator ?: return
        val before = latest ?: return
        if (key(oldItem, oldIndex) != before.occurrenceId) return
        val nextKey = key(newItem, newIndex)
        if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
            latest = active.sample(elapsed(), wall(), oldPosition, before.durationMs, false, player.playbackParameters.speed)
            finishLatest("completed")
        } else if (nextKey == before.occurrenceId || nextKey == null && queue.state.value.currentTrack?.internalId == before.occurrenceId) {
            if (nextKey == null) rebuilding = true
            signals.consume(before.occurrenceId) // a restart/seek is not a skip
            latest = if (newPosition != oldPosition && (reason == Player.DISCONTINUITY_REASON_SEEK || reason == Player.DISCONTINUITY_REASON_SEEK_ADJUSTMENT)) {
                active.seek(elapsed(), wall(), oldPosition, newPosition, before.durationMs, player.isPlaying, player.playbackParameters.speed)
            } else {
                active.sample(elapsed(), wall(), oldPosition, before.durationMs, false, player.playbackParameters.speed)
                active.sample(elapsed(), wall(), newPosition, before.durationMs, false, player.playbackParameters.speed)
            }
            saveChanged(latest!!)
        } else {
            latest = active.sample(elapsed(), wall(), oldPosition, before.durationMs, false, player.playbackParameters.speed)
            val intent = signals.consume(before.occurrenceId)
            if (intent != null || reason == Player.DISCONTINUITY_REASON_SEEK) {
                finishLatest("skipped", intent ?: if (newIndex > oldIndex) "next" else "previous")
            } else finishLatest("replaced")
        }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        val before = latest ?: return
        if (mediaItem == null && queue.state.value.currentTrack?.internalId == before.occurrenceId) rebuilding = true
        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT || reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
            // Some players report a repeat without a position-discontinuity callback.
            finishLatest("completed")
        } else if (mediaItem != null && currentKey() != before.occurrenceId) {
            val intent = signals.consume(before.occurrenceId)
            finishLatest(if (intent != null || reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK) "skipped" else "replaced", intent ?: "selection")
        }
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_ENDED && player.currentMediaItem != null) close("completed")
        else if (playbackState == Player.STATE_IDLE && latest != null) {
            val intent = signals.consume(latest!!.occurrenceId)
            if (intent != null) close("skipped", intent)
            else if (!rebuilding && player.currentMediaItem != null) close("stopped")
        }
    }
    override fun onPlayerError(error: PlaybackException) { close("error") }

    fun ownerChanged() { blockedOccurrence = currentKey(); close("account_changed"); signals.clear() }

    fun close(outcome: String, reason: String? = null): Deferred<Unit>? {
        val active = accumulator ?: return null
        val before = latest ?: return null
        if (currentKey() == before.occurrenceId) {
            latest = active.sample(elapsed(), wall(), player.currentPosition, duration(), false, player.playbackParameters.speed)
        }
        return finishLatest(outcome, reason)
    }

    private fun finishLatest(outcome: String, reason: String? = null): Deferred<Unit>? {
        val active = accumulator ?: return null
        val finished = active.finish(outcome, reason.takeIf { outcome == "skipped" })
        accumulator = null; latest = null
        rebuilding = false
        lastSaved = null
        return persist(finished).also { lastWrite = it }
    }

    private fun saveChanged(value: ListeningMeasurement): Deferred<Unit>? {
        val before = lastSaved
        if (before != null && before.id == value.id && before.listenedMs == value.listenedMs &&
            before.positionMs == value.positionMs && before.durationMs == value.durationMs &&
            before.pauseCount == value.pauseCount && before.seekCount == value.seekCount) return null
        lastSaved = value; lastCheckpoint = elapsed()
        return persist(value).also { lastWrite = it }
    }

    fun release(): Deferred<Unit>? {
        player.removeListener(this); ticker.cancel()
        return close("interrupted") ?: lastWrite
    }
}
