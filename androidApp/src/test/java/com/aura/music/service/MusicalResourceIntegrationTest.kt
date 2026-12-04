package com.aura.music.service

import android.app.Application
import android.content.Context
import android.os.Bundle
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import com.aura.music.core.*
import com.aura.music.data.local.*
import com.aura.music.data.media.MediaStoreAudioDataSource
import com.aura.music.data.network.*
import com.aura.music.data.player.*
import com.aura.music.data.repository.*
import com.aura.music.domain.player.*
import com.aura.music.ui.toQueuedTrack
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.json.*
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import java.io.File
import java.net.URI

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, manifest = Config.NONE)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
class MusicalResourceIntegrationTest {
    @get:Rule val temp = TemporaryFolder()
    private lateinit var context: Context
    private lateinit var db: AuraDatabase
    private lateinit var repository: LocalLibraryRepository
    private lateinit var api: AuraApiService
    private lateinit var auth: AuthSessionManager
    private var owner: AuthSessionManager.Scope? = null
    private var files = emptyList<SyncedFileResponseData>()
    private var revision = 0L
    private lateinit var loader: suspend () -> List<TrackListRow>
    private var loadCount = 0
    private val code = "GBDUW0000059"
    private val target get() = QueuedTrack("target-A", "My title A", "Artist A", "Album A", coverUri = "https://example.invalid/A.jpg",
        durationMs = 180000, internalId = "occurrence-A", isrc = code)

    private fun session(user: String) = AuthSessionManager(MemorySessionStore(StoredSession(token(user), "refresh", user, null)),
        { _, _ -> error("No sign-in network") }, { error("No refresh network") }, { 1000 })

    @Before fun setup() = runBlocking {
        context = RuntimeEnvironment.getApplication()
        auth = session("A"); owner = auth.sessionScope.value
        context.getSharedPreferences("playback_audio_choices", Context.MODE_PRIVATE).edit().clear().commit()
        db = Room.databaseBuilder<AuraDatabase>(context, File(temp.root, "audio.db").absolutePath,
            factory = { AuraDatabaseConstructor.initialize() }).setDriver(AndroidSQLiteDriver()).build()
        api = java.lang.reflect.Proxy.newProxyInstance(AuraApiService::class.java.classLoader, arrayOf(AuraApiService::class.java)) {
            _, _, _ -> error("No network in integration test") } as AuraApiService
        val sync = SyncRepository(db, api, context, auth)
        repository = LocalLibraryRepository(db, MediaStoreAudioDataSource(context), { sync }, apiService = api, context = context)
        db.userSettingsDao().insertOrReplace(UserSettingsEntity("default", true, true, "always", "wifi_only"))
        loader = { repository.getAllTracks() }
    }

    @After fun close() { db.close() }
    private fun resources(changes: Flow<Any> = emptyFlow()) = MusicalPlaybackResources(context, { owner }, { revision }, { files }, {
        loadCount++; loader()
    }, repository::rememberPlaybackTargets, changes)

    private suspend fun localB(uri: String = "content://media/external/audio/media/42") {
        db.trackDao().upsertTrack(TrackEntity("audio-B", null, null, "Tags B", "tags b", "Artist B", displayAlbumTitle = "Album B",
            coverUri = "https://example.invalid/B.jpg", canonicalAudioSourceType = "downloaded", isLiked = false,
            isDownloadedByAura = true, createdAt = 1, updatedAt = 1, isrc = code))
        db.trackDao().upsertTrackMediaLinks(listOf(TrackMediaLinkEntity("link-B", "audio-B", 42, uri,
            availabilityStatus = "available", lastScannedAt = 1)))
        revision++
    }
    private fun cloudB() { files = listOf(SyncedFileResponseData("audio-B", title = "Tags B", artistName = "Artist B", albumTitle = "Album B", isrc = code)) }
    private fun controller(internal: Boolean) = MediaSession.ControllerInfo.createTestOnlyControllerInfo(
        if (internal) context.packageName else "attacker.app", 42, if (internal) context.applicationInfo.uid else 43210, 1, 1, false, Bundle())
    private fun resolver() = ControllerMediaResolver(context, ControllerTrustPolicy(context),
        PrivateStreamPolicy(URI(BuildConfig.API_BASE_URL)), repository::getTrackById, { emptyList() })

    @Test fun searchArtistAndAlbumReachMedia3WithTargetMetadataFavoriteAndHistory() = runBlocking {
        for (local in listOf(true, false)) for (present in listOf(true, false)) for (kind in listOf("search_online_tracks", "artist_online", "album_online")) {
            db.trackDao().deleteTracksByIds(listOf("target-A", "audio-B")); files = emptyList(); revision++
            if (local) localB() else cloudB()
            if (present) repository.rememberPlaybackTargets(listOf(target)) { true }
            val prepared = resources().prepare(listOf(target)).single()
            assertEquals("audio-B", prepared.playlistCloudTrackId)
            assertTrue(prepared.isAutomaticAudioSource)
            assertEquals(code, prepared.isrc)
            assertNull(db.trackDao().getTrackById("target-A")!!.contentUri)
            assertEquals("Album A", db.trackDao().getTrackById("target-A")!!.albumTitle)
            db.trackLikeDao().insertLike(TrackLikeEntity("target-A", 1))
            db.trackLikeDao().setTrackIsLiked("target-A", true, 1)
            assertTrue(repository.isLikedFlow("target-A").first())
            assertFalse(repository.isLikedFlow("audio-B").first())
            val queue = QueueManager().apply { setContext(kind, kind, listOf(prepared), 0) }
            // Corrupt caller metadata and URL cannot replace the trusted occurrence's target/source.
            val request = prepared.toPlaylistMediaItem(context).buildUpon().setUri("https://attacker.invalid/ignored")
                .setMediaMetadata(MediaMetadata.Builder().setTitle("Untrusted B").withOccurrence(prepared.internalId).build()).build()
            val admitted = resolver().resolve(controller(true), listOf(request), queue.state.value) { owner == auth.sessionScope.value }
            val player = ExoPlayer.Builder(context).build()
            var recorded = false
            player.addListener(object : Player.Listener {
                override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                    if (item != null) runBlocking { recorded = repository.recordTargetTransition(item.mediaId, kind, kind) }
                }
            })
            try {
                player.setMediaItems(admitted)
                org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle()
                val item = requireNotNull(player.currentMediaItem)
                assertEquals("target-A", item.mediaId)
                assertEquals("My title A", item.mediaMetadata.title.toString())
                assertEquals("Artist A", item.mediaMetadata.artist.toString())
                assertEquals("Album A", item.mediaMetadata.albumTitle.toString())
                assertEquals(target.coverUri, item.mediaMetadata.artworkUri.toString())
                val expected = if (local) "content://media/external/audio/media/42" else
                    PrivateStreamPolicy(URI(BuildConfig.API_BASE_URL)).uriFor("audio-B").toString()
                assertEquals(expected, item.localConfiguration!!.uri.toString())
                assertTrue(recorded)
                val payload = Json.parseToJsonElement(db.syncOutboxDao().getPendingOperations().last().payloadJson).jsonObject
                assertEquals("target-A", payload.getValue("track_id").jsonPrimitive.content)
                assertEquals(1.0, payload.getValue("completion_percent").jsonPrimitive.double, 0.0)
            } finally { player.release() }
        }
    }

    @Test fun preparedOccurrenceDoesNotGrantExternalOrObsoleteOrForeignSourceAccess() = runBlocking {
        cloudB()
        val prepared = resources().prepare(listOf(target)).single()
        val queue = QueueManager().apply { setContext("search_online_tracks", "search", listOf(prepared), 0) }
        val item = prepared.toPlaylistMediaItem(context)
        assertTrue(runCatching { resolver().resolve(controller(false), listOf(item), queue.state.value) }.exceptionOrNull() is SecurityException)
        // Missing target means the legacy fallback cannot authorize B with a forged occurrence.
        db.trackDao().deleteTracksByIds(listOf("target-A"))
        val forged = item.buildUpon().setMediaMetadata(item.mediaMetadata.buildUpon().withOccurrence("wrong").build()).build()
        assertTrue(runCatching { resolver().resolve(controller(true), listOf(forged), queue.state.value) }.exceptionOrNull() is SecurityException)
        assertTrue(runCatching { resolver().resolve(controller(true), listOf(item), queue.state.value) { false } }.exceptionOrNull() is CancellationException)
        files = emptyList(); localB("https://attacker.invalid/audio")
        val unsafe = resources().prepare(listOf(target)).single()
        queue.setContext("album_online", "album", listOf(unsafe), 0)
        assertTrue(runCatching { resolver().resolve(controller(true), listOf(unsafe.toPlaylistMediaItem(context)), queue.state.value) }.exceptionOrNull() is SecurityException)
    }

    @Test fun explicitTargetReplacementBeatsEquivalenceAndSurvivesFreshResolverAndRestore() = runBlocking {
        localB()
        val policy = resources()
        val prepared = policy.prepare(listOf(target)).single()
        policy.prepare(listOf(target))
        assertEquals(1, loadCount)
        db.trackDao().upsertTrackMediaLinks(listOf(TrackMediaLinkEntity("link-A", "target-A", 43, "content://media/external/audio/media/43",
            availabilityStatus = "available", lastScannedAt = 2))); revision++
        policy.explicitReplacement("target-A")
        val selected = policy.prepare(listOf(prepared)).single()
        assertEquals("target-A", selected.playlistCloudTrackId)
        assertEquals("content://media/external/audio/media/43", selected.contentUri)
        val raw = requireNotNull(repository.getTrackById("target-A"))
        val restored = resources().prepare(listOf(target.copy(contentUri = raw.contentUri))).single()
        assertEquals("target-A", restored.playlistCloudTrackId)
        assertEquals(target.title, restored.title); assertEquals(code, restored.isrc)
        // A confirmed playlist choice is independent of the automatic resolver.
        val confirmed = prepared.copy(automaticAudioSourceRevision = null)
        assertEquals(confirmed, policy.prepare(listOf(confirmed)).single())
    }

    @Test fun removedResourceIsUnavailableWithoutDeletingTargetAndAccountChangesDiscardBindings() = runBlocking {
        cloudB()
        val policy = resources()
        val prepared = policy.prepare(listOf(target)).single()
        val queue = QueueManager().apply { setContext("artist_online", "artist", listOf(prepared), 0) }
        files = emptyList()
        val unavailable = policy.prepare(listOf(prepared)).single()
        queue.updateAudioSources(mapOf(unavailable.internalId to unavailable), mapOf(prepared.internalId to prepared))
        assertEquals("target-A", queue.state.value.currentTrack!!.trackId)
        assertEquals(false, queue.state.value.currentTrack!!.playlistCloudAvailable)
        assertNotNull(db.trackDao().getRawTrackById("target-A"))
        queue.invalidatePlaylistCloudSources()
        assertNull(queue.state.value.currentTrack)
        val newOwner = session("B").sessionScope.value
        owner = newOwner
        assertFalse(policy.prepare(listOf(target)).single().playlistCloudAvailable == true)
    }

    @Test fun sessionChangeDuringIndexConstructionDoesNotPersistOrPublishOldTargets() = runBlocking {
        cloudB()
        val entered = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        loader = { entered.complete(Unit); release.await(); emptyList() }
        val policy = resources()
        val pending = async { runCatching { policy.prepare(listOf(target)) } }
        entered.await(); owner = session("B").sessionScope.value; files = emptyList(); release.complete(Unit)
        assertTrue(pending.await().exceptionOrNull() is CancellationException)
        assertNull(db.trackDao().getRawTrackById("target-A"))
    }

    @Test fun liveReplacementOfBRefreshesItsVersionAndEvictsBWhileKeepingTargetA() = runBlocking {
        cloudB()
        val changes = MutableStateFlow<Any>(0)
        val policy = resources(changes)
        val prepared = policy.prepare(listOf(target)).single()
        val queue = QueueManager().apply { setContext("search_online_tracks", "search", listOf(prepared), 0) }
        val api = java.lang.reflect.Proxy.newProxyInstance(AuraApiService::class.java.classLoader, arrayOf(AuraApiService::class.java)) {
            _, _, _ -> error("No API in resource refresh") } as AuraApiService
        val store = PlaybackStateStore(db.playbackSnapshotDao(), db, api, context, auth)
        val evicted = mutableListOf<String>()
        val orchestrator = PlaybackOrchestrator(context, queue, store, repository,
            TrackPlaybackResolver(File(temp.root, "downloads")), musicalResourcesProvider = { policy },
            evictAudioResource = { evicted.add(it) })
        suspend fun pumpUntil(predicate: () -> Boolean) = withTimeout(5000) {
            while (!predicate()) { org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle(); delay(10) }
        }
        try {
            orchestrator.observeMusicalResources()
            org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle()
            files = files.map { it.copy(updatedAt = "2026-12-03T17:00:00Z") }
            changes.value = 1
            pumpUntil { evicted.isNotEmpty() }
            assertEquals(listOf("audio-B"), evicted)
            assertEquals("target-A", queue.state.value.currentTrack!!.trackId)
            assertEquals(target.title, queue.state.value.currentTrack!!.title)
            assertNotEquals(prepared.automaticAudioSourceRevision, queue.state.value.currentTrack!!.automaticAudioSourceRevision)
            files = emptyList(); changes.value = 2
            pumpUntil { queue.state.value.currentTrack?.playlistCloudAvailable == false }
            assertEquals("target-A", queue.state.value.currentTrack!!.trackId)
        } finally {
            orchestrator.disconnect()
            org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }

    @Test fun replacementFromAnEarlierAccountCannotChangeTheNewAccountsPreference() = runBlocking {
        val policy = resources()
        val previous = owner
        owner = session("B").sessionScope.value
        assertTrue(runCatching { policy.explicitReplacement("target-A", previous) }.exceptionOrNull() is CancellationException)
        cloudB()
        assertEquals("audio-B", policy.prepare(listOf(target)).single().playlistCloudTrackId)
    }

    @Test fun restoredSnapshotKeepsAAndResolvesBAgainWithoutPersistingItsAuthorization() = runBlocking {
        cloudB()
        val first = resources().prepare(listOf(target)).single()
        val settings = requireNotNull(db.userSettingsDao().getSettings())
        db.userSettingsDao().insertOrReplace(settings.copy(syncEnabled = false))
        val store = PlaybackStateStore(db.playbackSnapshotDao(), db, api, context, auth)
        store.save(first.trackId, "search_online_tracks", "search", 0, 1234, false, RepeatMode.Off)
        val restored = requireNotNull(store.restore())
        assertEquals("target-A", restored.currentTrackId)
        val row = requireNotNull(repository.getTrackById(restored.currentTrackId!!))
        val reselected = resources().prepare(listOf(row.toQueuedTrack())).single()
        assertEquals("audio-B", reselected.playlistCloudTrackId)
        assertEquals(target.title, reselected.title)
        assertEquals(target.coverUri, reselected.coverUri)
        assertEquals(code, reselected.isrc)
        val queue = QueueManager().apply { setContext(restored.contextType!!, restored.contextId!!, listOf(reselected), 0) }
        val admitted = resolver().resolve(controller(true), listOf(reselected.toPlaylistMediaItem(context)), queue.state.value)
        val player = ExoPlayer.Builder(context).build()
        try {
            player.setMediaItems(admitted)
            assertEquals("target-A", player.currentMediaItem!!.mediaId)
            assertTrue(player.currentMediaItem!!.localConfiguration!!.uri.toString().endsWith("audio-B"))
            auth.logout(); owner = auth.sessionScope.value
            invalidatePreparedAccountSources(queue, player)
            assertEquals(0, player.mediaItemCount)
            assertNull(queue.state.value.currentTrack)
            assertNull(store.restore())
        } finally { player.release() }
    }

    @Test fun targetDoesNotInheritTheFavoriteOfItsAudioRepresentative() = runBlocking {
        localB()
        db.trackLikeDao().insertLike(TrackLikeEntity("audio-B", 1))
        db.trackLikeDao().setTrackIsLiked("audio-B", true, 1)
        val prepared = resources().prepare(listOf(target)).single()
        assertFalse(repository.recordTargetTransition(prepared.trackId, "search_online_tracks", "search"))
        assertTrue(repository.isLikedFlow("audio-B").first())
        assertFalse(repository.isLikedFlow("target-A").first())
    }

    @Test fun explicitReplacementOfAUpdatesLiveAutomaticOccurrencesAndKeepsConfirmedChoice() = runBlocking {
        cloudB()
        val policy = resources()
        val selected = policy.prepare(listOf(target)).single()
        val second = selected.copy(internalId = "second-A")
        val confirmed = selected.copy(internalId = "confirmed-A", automaticAudioSourceRevision = null)
        val queue = QueueManager().apply { setContext("search_online_tracks", "search", listOf(selected, second, confirmed), 0) }
        db.trackDao().upsertTrackMediaLinks(listOf(TrackMediaLinkEntity("link-A", "target-A", 43,
            "content://media/external/audio/media/43", availabilityStatus = "available", lastScannedAt = 2))); revision++
        val store = PlaybackStateStore(db.playbackSnapshotDao(), db, api, context, auth)
        val evicted = mutableListOf<String>()
        val orchestrator = PlaybackOrchestrator(context, queue, store, repository,
            TrackPlaybackResolver(File(temp.root, "downloads")), musicalResourcesProvider = { policy }, evictAudioResource = { evicted.add(it) })
        try {
            orchestrator.onAudioVersionReassigned("target-A", owner)
            withTimeout(5000) { while (queue.state.value.currentTrack?.playlistCloudTrackId != "target-A") {
                org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle(); delay(10)
            } }
            assertEquals(listOf("target-A"), evicted)
            assertEquals(listOf("target-A", "target-A", "audio-B"), queue.state.value.context!!.tracks.map { it.playlistCloudTrackId })
            assertEquals(listOf(selected.internalId, second.internalId, confirmed.internalId), queue.state.value.context!!.tracks.map { it.internalId })
            assertEquals(code, queue.state.value.currentTrack!!.isrc)
        } finally { orchestrator.disconnect(); org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle() }
    }

    @Test fun unauthorizedResourceFailurePreservesAAndRejectsAnAlreadyPreparedSource() = runBlocking {
        cloudB()
        val policy = resources()
        val prepared = policy.prepare(listOf(target)).single()
        val queue = QueueManager().apply { setContext("album_online", "album", listOf(prepared), 0) }
        val store = PlaybackStateStore(db.playbackSnapshotDao(), db, api, context, auth)
        val orchestrator = PlaybackOrchestrator(context, queue, store, repository,
            TrackPlaybackResolver(File(temp.root, "downloads")), musicalResourcesProvider = { policy }, evictAudioResource = {})
        val field = PlaybackOrchestrator::class.java.getDeclaredField("playerListener").apply { isAccessible = true }
        val listener = field.get(orchestrator) as Player.Listener
        listener.onPlayerError(androidx.media3.common.PlaybackException("403", java.io.IOException("403 unauthorized"),
            androidx.media3.common.PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS))
        assertEquals("target-A", queue.state.value.currentTrack!!.trackId)
        assertEquals(code, queue.state.value.currentTrack!!.isrc)
        assertEquals(false, queue.state.value.currentTrack!!.playlistCloudAvailable)
        assertEquals(PlaybackState.Error, orchestrator.uiState.value.playbackState)
        assertTrue(runCatching { resolver().resolve(controller(true), listOf(prepared.toPlaylistMediaItem(context)), queue.state.value) }.isFailure)
    }

    @Test fun concurrentExplicitReplacementsKeepEveryUserDecision() = runBlocking {
        val policy = resources()
        coroutineScope { (0 until 32).map { i -> async(Dispatchers.Default) { policy.explicitReplacement("target-$i") } }.awaitAll() }
        val choices = context.getSharedPreferences("playback_audio_choices", Context.MODE_PRIVATE)
            .getStringSet("explicit:A", emptySet()).orEmpty()
        assertEquals((0 until 32).map { "target-$it" }.toSet(), choices)
    }

    @Test fun admittedAudioBIsActuallyReadAndBufferedWhileMedia3KeepsA() = runBlocking {
        val size = 8000 * 2 * 5
        val bytes = java.nio.ByteBuffer.allocate(44 + size).order(java.nio.ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + size); put("WAVEfmt ".toByteArray()); putInt(16)
            putShort(1); putShort(1); putInt(8000); putInt(16000); putShort(2); putShort(16)
            put("data".toByteArray()); putInt(size)
        }.array()
        val audio = File(temp.root, "audio-B.wav").apply { writeBytes(bytes) }
        for (local in listOf(true, false)) {
            db.trackDao().deleteTracksByIds(listOf("target-A", "audio-B")); files = emptyList(); revision++
            if (local) localB(android.net.Uri.fromFile(audio).toString()) else cloudB()
            val prepared = resources().prepare(listOf(target)).single()
            val queue = QueueManager().apply { setContext("search_online_tracks", "search", listOf(prepared), 0) }
            val admitted = resolver().resolve(controller(true), listOf(prepared.toPlaylistMediaItem(context)), queue.state.value)
            val opened = java.util.concurrent.CopyOnWriteArrayList<String>()
            val sources = androidx.media3.datasource.DataSource.Factory {
                // Local uses the real file. Cloud transport is deterministic; private TLS/auth is tested separately.
                val delegate: androidx.media3.datasource.DataSource = if (local)
                    androidx.media3.datasource.DefaultDataSource.Factory(context).createDataSource()
                else androidx.media3.datasource.ByteArrayDataSource(bytes)
                object : androidx.media3.datasource.DataSource by delegate {
                    override fun open(spec: androidx.media3.datasource.DataSpec): Long {
                        opened.add(spec.uri.toString())
                        return delegate.open(spec)
                    }
                }
            }
            val player = ExoPlayer.Builder(context).setMediaSourceFactory(
                androidx.media3.exoplayer.source.DefaultMediaSourceFactory(context).setDataSourceFactory(sources))
                .setLoadControl(androidx.media3.exoplayer.DefaultLoadControl.Builder()
                    .setBufferDurationsMs(100, 1000, 10, 10).build()).build()
            try {
                player.setMediaItems(admitted); player.prepare()
                withTimeout(15000) {
                    while (player.playerError == null && (player.playbackState != Player.STATE_READY || player.bufferedPosition <= 0)) {
                        org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(10))
                        delay(5)
                    }
                }
                assertNull(player.playerError)
                assertEquals(Player.STATE_READY, player.playbackState)
                assertTrue(player.bufferedPosition > 0)
                val expected = if (local) android.net.Uri.fromFile(audio).toString()
                    else PrivateStreamPolicy(URI(BuildConfig.API_BASE_URL)).uriFor("audio-B").toString()
                assertEquals(listOf(expected), opened.distinct())
                assertEquals("target-A", player.currentMediaItem!!.mediaId)
                assertEquals(target.title, player.currentMediaItem!!.mediaMetadata.title.toString())
                assertEquals(target.coverUri, player.currentMediaItem!!.mediaMetadata.artworkUri.toString())
            } finally { player.release() }
        }
    }
}
