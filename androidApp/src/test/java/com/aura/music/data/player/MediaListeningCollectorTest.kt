package com.aura.music.data.player

import android.app.Application
import androidx.media3.common.*
import com.aura.music.domain.player.*
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import java.lang.reflect.Proxy
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34], application=Application::class)
class MediaListeningCollectorTest {
    private var nativeItem: MediaItem? = null
    private var nativeIndex = 0
    private var nativePosition = 0L
    private var nativePlaying = true
    private val player = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { proxy, method, args ->
        when (method.name) {
            "getCurrentMediaItem" -> nativeItem
            "getCurrentMediaItemIndex" -> nativeIndex
            "getCurrentPosition" -> nativePosition
            "isPlaying" -> nativePlaying
            "getDuration" -> 100_000L
            "getPlaybackState" -> Player.STATE_READY
            "getPlaybackParameters" -> PlaybackParameters.DEFAULT
            "addListener", "removeListener" -> null
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> proxy === args?.get(0)
            "toString" -> "Synthetic native player"
            else -> error("Unexpected Player method: ${method.name}")
        }
    } as Player
    private val queue = QueueManager()
    private val signals = ListeningControlSignals()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val saved = mutableListOf<ListeningMeasurement>()
    private var time=0L
    private var owner="A"
    private lateinit var collector: MediaListeningCollector
    private val first=QueuedTrack("target-A","Song","Artist",isrc="FR9W12600001",isDiscovery=true)
    private val second=QueuedTrack("target-B","Other","Artist")
    private fun item(track:QueuedTrack)=MediaItem.Builder().setMediaId(track.trackId)
        .setUri("https://example.invalid/audio-resource").setMediaMetadata(MediaMetadata.Builder().withOccurrence(track.internalId).build()).build()
    private fun state(track:QueuedTrack=first, position:Long=0, playing:Boolean=true, index:Int=0) {
        nativeItem = item(track)
        nativeIndex = index
        nativePosition = position
        nativePlaying = playing
    }
    @Before fun setup() {
        queue.setContext("weekly_mix_favorites","mix",listOf(first,second),0)
        state()
        collector=MediaListeningCollector(player,scope,queue,{owner},signals,{saved.add(it);CompletableDeferred(Unit)}, {time},{time})
    }
    @After fun cleanup() {collector.release();scope.cancel()}

    @Test fun skipUsesTargetIdentityAndFinishesExactlyOnceAcrossNativeCallbacks() {
        time=40_000;state(position=40_000);collector.checkpoint()
        signals.mark(first.internalId,"next")
        state(second,0,true,1)
        collector.discontinuity(item(first),0,40_000,item(second),1,0,Player.DISCONTINUITY_REASON_SEEK)
        collector.onMediaItemTransition(item(second),Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)
        collector.checkpoint()
        val end=saved.filter {it.outcome!="active"}.single()
        assertEquals("target-A",end.trackId);assertEquals("A",end.ownerId)
        assertEquals("skipped",end.outcome);assertEquals("next",end.skipReason)
        assertEquals(40_000L,end.listenedMs);assertEquals(40.0,end.completionPercent!!,0.0)
        assertTrue(end.qualified);assertTrue(end.discovery)
        assertEquals("FR9W12600001",end.targetIsrc)
        assertEquals("target-B",saved.last().trackId)
    }

    @Test fun seeksAndSourceTimelineRebuildKeepTheAttemptAndNeverCountAJumpAsHeard() {
        time=10_000;state(position=10_000);collector.checkpoint()
        val id=saved.last().id
        state(position=90_000)
        collector.discontinuity(item(first),0,10_000,item(first),0,90_000,Player.DISCONTINUITY_REASON_SEEK)
        time=15_000;state(position=95_000);collector.checkpoint()
        collector.discontinuity(item(first),0,95_000,null,0,0,Player.DISCONTINUITY_REASON_REMOVE)
        nativeItem = null
        collector.onMediaItemTransition(null,Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
        collector.checkpoint()
        state(position=95_000);collector.onMediaItemTransition(item(first),Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED);collector.checkpoint()
        val end=collector.close("stopped")!!
        assertTrue(end.isCompleted)
        assertEquals(id,saved.last().id);assertEquals(15_000L,saved.last().listenedMs)
        assertEquals(15.0,saved.last().completionPercent!!,0.0)
        assertEquals(1,saved.last().seekCount)
        assertEquals(1,saved.count {it.outcome!="active"})
    }

    @Test fun repeatCreatesANewAttemptButAccountSwitchCannotTransferThePreviousAttempt() {
        time=100_000;state(position=100_000);collector.checkpoint()
        state(position=0)
        collector.discontinuity(item(first),0,100_000,item(first),0,0,Player.DISCONTINUITY_REASON_AUTO_TRANSITION)
        collector.onMediaItemTransition(item(first),Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)
        collector.checkpoint()
        assertTrue(saved.single {it.outcome=="completed"}.complete)
        val old=saved.last().id
        time+=10_000;state(position=10_000);owner="B";collector.checkpoint()
        assertEquals("A",saved.last().ownerId);assertEquals("account_changed",saved.last().outcome)
        collector.checkpoint()
        assertEquals(old,saved.last().id)
        state(second,0,true,1);collector.checkpoint()
        assertEquals("B",saved.last().ownerId);assertEquals("target-B",saved.last().trackId)
    }

    @Test fun errorAndServiceStopDoNotBecomeSkipsAndPausedTimeDoesNotAccumulate() {
        time=10_000;state(position=10_000,playing=false);collector.checkpoint()
        time=90_000;collector.checkpoint()
        collector.onPlayerError(PlaybackException("synthetic",null,PlaybackException.ERROR_CODE_UNSPECIFIED))
        assertEquals(10_000L,saved.last().listenedMs);assertEquals("error",saved.last().outcome)
        assertNull(saved.last().skipReason)
        assertEquals(1,saved.count {it.outcome!="active"})
    }

    @Test fun serviceDestructionStillWaitsForATerminalWriteAlreadyQueuedByStop() {
        collector.release()
        val terminal = CompletableDeferred<Unit>()
        collector=MediaListeningCollector(player,scope,queue,{owner},signals,{ value ->
            saved.add(value)
            if (value.outcome=="active") CompletableDeferred(Unit) else terminal
        }, {time},{time})
        time=10_000;state(position=10_000,playing=false)
        collector.onPlaybackStateChanged(Player.STATE_IDLE)
        assertEquals("stopped",saved.last().outcome)
        assertNull(saved.last().skipReason)
        assertFalse(terminal.isCompleted)
        assertSame(terminal,collector.release())
        terminal.complete(Unit)
    }
}
