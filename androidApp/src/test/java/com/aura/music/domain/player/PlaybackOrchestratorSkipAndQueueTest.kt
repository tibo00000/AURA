package com.aura.music.domain.player

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import com.aura.music.core.AuthSessionManager
import com.aura.music.core.MemorySessionStore
import com.aura.music.core.StoredSession
import com.aura.music.data.local.AuraDatabase
import com.aura.music.data.local.AuraDatabaseConstructor
import com.aura.music.data.local.UserSettingsEntity
import com.aura.music.data.media.MediaStoreAudioDataSource
import com.aura.music.data.network.AuraApiService
import com.aura.music.data.player.PlaybackStateStore
import com.aura.music.data.player.QueueManager
import com.aura.music.data.repository.LocalLibraryRepository
import com.aura.music.data.repository.SyncRepository
import com.aura.music.service.AutoPlayOnSkipPlayer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, manifest = Config.NONE)
@org.robolectric.annotation.SQLiteMode(org.robolectric.annotation.SQLiteMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
class PlaybackOrchestratorSkipAndQueueTest {
    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var db: AuraDatabase
    private lateinit var queueManager: QueueManager
    private lateinit var orchestrator: PlaybackOrchestrator
    private lateinit var exoPlayer: ExoPlayer
    private lateinit var player: TrackingPlayer

    private fun track(index: Int, source: TrackSource = TrackSource.CONTEXT) = QueuedTrack(
        trackId = "trk_$index",
        title = "Title $index",
        artistName = "Artist $index",
        albumTitle = "Album $index",
        contentUri = "content://media/external/audio/media/$index",
        durationMs = 180_000L,
        source = source,
        internalId = "occ_$index",
    )

    private class TrackingPlayer(delegate: Player) : ForwardingPlayer(delegate) {
        var prepareCalls = 0
        var playCalls = 0
        var seekToZeroCalls = 0
        var overridePositionMs: Long? = null
        var overrideIdle: Boolean = false
        var overrideHasNext: Boolean? = null
        var overrideHasPrevious: Boolean? = null

        override fun getPlaybackState(): Int =
            if (overrideIdle) STATE_IDLE else super.getPlaybackState()

        override fun getCurrentPosition(): Long =
            overridePositionMs ?: super.getCurrentPosition()

        override fun hasNextMediaItem(): Boolean =
            overrideHasNext ?: super.hasNextMediaItem()

        override fun hasPreviousMediaItem(): Boolean =
            overrideHasPrevious ?: super.hasPreviousMediaItem()

        override fun prepare() {
            prepareCalls++
            overrideIdle = false
            super.prepare()
        }

        override fun play() {
            playCalls++
            super.play()
        }

        override fun seekTo(positionMs: Long) {
            if (positionMs == 0L) seekToZeroCalls++
            super.seekTo(positionMs)
        }
    }

    @Before
    fun setup() = runBlocking {
        context = RuntimeEnvironment.getApplication()
        db = Room.databaseBuilder<AuraDatabase>(
            context,
            File(temp.root, "player.db").absolutePath,
            factory = { AuraDatabaseConstructor.initialize() },
        ).setDriver(AndroidSQLiteDriver()).build()
        db.userSettingsDao().insertOrReplace(UserSettingsEntity("default", true, true, "always", "wifi_only"))

        val api = java.lang.reflect.Proxy.newProxyInstance(
            AuraApiService::class.java.classLoader,
            arrayOf(AuraApiService::class.java),
        ) { _, _, _ -> error("No network in unit test") } as AuraApiService
        val auth = AuthSessionManager(
            MemorySessionStore(StoredSession("token", "refresh", "user-1", null)),
            { _, _ -> error("No auth") },
            { error("No refresh") },
            { 1000L },
        )
        val sync = SyncRepository(db, api, context, auth)
        val repo = LocalLibraryRepository(db, MediaStoreAudioDataSource(context), { sync }, apiService = api, context = context)
        val stateStore = PlaybackStateStore(db.playbackSnapshotDao(), db, api, context, auth)
        queueManager = QueueManager()
        orchestrator = PlaybackOrchestrator(
            context = context,
            queueManager = queueManager,
            stateStore = stateStore,
            repository = repo,
            playbackResolver = TrackPlaybackResolver(temp.root),
        )
        exoPlayer = ExoPlayer.Builder(context).build()
        player = TrackingPlayer(exoPlayer)
        orchestrator.attachPlayerForTest(player)
    }

    @After
    fun tearDown() {
        orchestrator.disconnect()
        exoPlayer.release()
        db.close()
    }

    @Test
    fun nextWhilePausedOrIdlePreparesAndStartsPlayback() {
        val tracks = listOf(track(1), track(2), track(3))
        orchestrator.onEvent(PlayerEvent.PlayTrack("trk_1", "album", "alb_1", tracks, 0))
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        orchestrator.onEvent(PlayerEvent.Pause)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertFalse(exoPlayer.playWhenReady)

        player.overrideIdle = true
        val prepBefore = player.prepareCalls
        val playBefore = player.playCalls

        orchestrator.onEvent(PlayerEvent.Next)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals("trk_2", queueManager.state.value.currentTrack?.trackId)
        assertTrue(exoPlayer.playWhenReady)
        assertEquals(prepBefore + 1, player.prepareCalls)
        assertTrue(player.playCalls > playBefore)

        orchestrator.onEvent(PlayerEvent.CycleRepeatMode) // All
        orchestrator.onEvent(PlayerEvent.CycleRepeatMode) // One
        orchestrator.onEvent(PlayerEvent.Pause)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        player.overrideIdle = true
        val seekBefore = player.seekToZeroCalls
        orchestrator.onEvent(PlayerEvent.Next)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals("trk_2", queueManager.state.value.currentTrack?.trackId)
        assertTrue(player.seekToZeroCalls > seekBefore)
        assertTrue(exoPlayer.playWhenReady)
    }

    @Test
    fun previousWhilePausedOrIdlePreparesAndStartsPlayback() {
        val tracks = listOf(track(1), track(2), track(3))
        orchestrator.onEvent(PlayerEvent.PlayTrack("trk_2", "album", "alb_1", tracks, 1))
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        // Restart when position > 3000ms while paused
        orchestrator.onEvent(PlayerEvent.Pause)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        player.overridePositionMs = 4_500L
        player.overrideIdle = true
        orchestrator.onEvent(PlayerEvent.Previous)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals("trk_2", queueManager.state.value.currentTrack?.trackId)
        assertTrue(exoPlayer.playWhenReady)

        // Go to previous track when position <= 3000ms while paused
        orchestrator.onEvent(PlayerEvent.Pause)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        player.overridePositionMs = 500L
        player.overrideIdle = true
        orchestrator.onEvent(PlayerEvent.Previous)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals("trk_1", queueManager.state.value.currentTrack?.trackId)
        assertTrue(exoPlayer.playWhenReady)

        // Fallback branch when native timeline has no previous item yet
        orchestrator.onEvent(PlayerEvent.PlayTrack("trk_2", "album", "alb_1", tracks, 1))
        orchestrator.onEvent(PlayerEvent.Pause)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        player.overridePositionMs = 0L
        player.overrideHasPrevious = false
        orchestrator.onEvent(PlayerEvent.Previous)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals("trk_1", queueManager.state.value.currentTrack?.trackId)
        assertTrue(exoPlayer.playWhenReady)
    }

    @Test
    fun autoPlayOnSkipPlayerStartsPlaybackOnExternalNotificationSkips() {
        val tracks = listOf(track(1), track(2), track(3))
        orchestrator.onEvent(PlayerEvent.PlayTrack("trk_2", "album", "alb_1", tracks, 1))
        orchestrator.onEvent(PlayerEvent.Pause)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertFalse(exoPlayer.playWhenReady)

        val sessionPlayer = AutoPlayOnSkipPlayer(exoPlayer)
        sessionPlayer.seekToNextMediaItem()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals("trk_3", queueManager.state.value.currentTrack?.trackId)
        assertTrue(exoPlayer.playWhenReady)

        exoPlayer.pause()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertFalse(exoPlayer.playWhenReady)

        sessionPlayer.seekToPreviousMediaItem()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals("trk_2", queueManager.state.value.currentTrack?.trackId)
        assertTrue(exoPlayer.playWhenReady)
    }

    @Test
    fun tappingPriorityOrMainQueueItemJumpsToTrackAndStartsPlayback() {
        val tracks = listOf(track(1), track(2), track(3), track(4))
        val priority1 = track(10, TrackSource.PRIORITY)
        val priority2 = track(11, TrackSource.PRIORITY)

        orchestrator.onEvent(PlayerEvent.PlayTrack("trk_1", "album", "alb_1", tracks, 0))
        orchestrator.onEvent(PlayerEvent.AddToQueue(priority1))
        orchestrator.onEvent(PlayerEvent.AddToQueue(priority2))
        orchestrator.onEvent(PlayerEvent.ToggleShuffle)
        orchestrator.onEvent(PlayerEvent.Pause)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertFalse(exoPlayer.playWhenReady)

        // Tap second priority queue item
        orchestrator.onEvent(PlayerEvent.PlayPriorityQueueItem(1))
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals("trk_11", queueManager.state.value.currentTrack?.trackId)
        assertEquals(listOf("trk_10"), queueManager.state.value.priorityQueue.map { it.trackId })
        assertTrue(exoPlayer.playWhenReady)

        // Pause, then tap a main queue item while shuffle is active
        orchestrator.onEvent(PlayerEvent.Pause)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertFalse(exoPlayer.playWhenReady)

        orchestrator.onEvent(PlayerEvent.PlayMainQueueItem("occ_3"))
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals("trk_3", queueManager.state.value.currentTrack?.trackId)
        assertTrue(queueManager.state.value.shuffleEnabled)
        assertTrue(exoPlayer.playWhenReady)
    }
}
