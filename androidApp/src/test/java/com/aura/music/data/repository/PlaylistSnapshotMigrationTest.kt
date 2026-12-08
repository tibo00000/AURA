package com.aura.music.data.repository

import android.app.Application
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.sqlite.execSQL
import com.aura.music.core.MemorySessionStore
import com.aura.music.core.StoredSession
import com.aura.music.core.manager
import com.aura.music.core.token
import com.aura.music.data.local.AuraDatabase
import com.aura.music.data.local.AuraDatabaseConstructor
import com.aura.music.data.local.PlaylistEntity
import com.aura.music.data.local.PlaylistItemEntity
import com.aura.music.data.local.SyncOutboxEntity
import com.aura.music.data.local.TrackEntity
import com.aura.music.data.network.PlaylistSnapshotResponse
import com.aura.music.data.network.AuraApiService
import com.aura.music.data.playlist.PlaylistSnapshotReconciler
import com.aura.music.data.player.PlaybackStateStore
import com.aura.music.domain.player.RepeatMode
import java.io.File
import java.time.Instant
import java.lang.reflect.Proxy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, manifest = Config.NONE)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
class PlaylistSnapshotMigrationTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun open(file: File): AuraDatabase = Room.databaseBuilder<AuraDatabase>(
        context = RuntimeEnvironment.getApplication(),
        name = file.absolutePath,
        factory = { AuraDatabaseConstructor.initialize() },
    ).setDriver(AndroidSQLiteDriver()).addMigrations(
        AuraDatabase.MIGRATION_5_6, AuraDatabase.MIGRATION_6_7, AuraDatabase.MIGRATION_7_8,
        AuraDatabase.MIGRATION_8_9, AuraDatabase.MIGRATION_9_10, AuraDatabase.MIGRATION_10_11, AuraDatabase.MIGRATION_11_12, AuraDatabase.MIGRATION_12_13, AuraDatabase.MIGRATION_13_14,
    ).build()

    @Test
    fun playbackOccurrenceSurvivesReopenButDoesNotRestoreAcrossAccounts(): Unit = runBlocking {
        val file = temp.newFile("playback.db")
        val auth = manager(MemorySessionStore(StoredSession(token("A"), null, "A", null))) {
            error("Unexpected refresh")
        }
        val api = Proxy.newProxyInstance(AuraApiService::class.java.classLoader, arrayOf<Class<*>>(AuraApiService::class.java)) {
            _, method, _ -> error("Unexpected network request ${method.name}")
        } as AuraApiService
        val before = open(file)
        try {
            val db = before
            val store = PlaybackStateStore(db.playbackSnapshotDao(), db, api, RuntimeEnvironment.getApplication(), auth)
            store.save("track", "playlist", "playlist:legacy", 1, 4200, false, RepeatMode.Off, "occurrence-2")
        } finally {
            before.close()
        }
        val after = open(file)
        try {
            val db = after
            val store = PlaybackStateStore(db.playbackSnapshotDao(), db, api, RuntimeEnvironment.getApplication(), auth)
            assertEquals("occurrence-2", store.restoreLocalPlaylist()?.playlistOccurrenceId)
            assertEquals(4200L, store.restore()?.positionMs)
            auth.saveSession(token("B"), null, "B", null)
            assertNull(store.restoreLocalPlaylist())
            auth.logout()
            assertNull(store.restoreLocalPlaylist())
            auth.saveSession(token("A"), null, "A", null)
            assertEquals("occurrence-2", store.restoreLocalPlaylist()?.playlistOccurrenceId)
        } finally {
            after.close()
        }
    }

    @Test
    fun migratedLegacyPlaylistAndPendingOccurrenceSurviveAnEmptyInventory() = runBlocking {
        val file = temp.newFile("legacy.db")
        val playlist = PlaylistEntity("legacy", "Répétitions", isPinned = false, createdAt = 1, updatedAt = 2)
        val occurrence = PlaylistItemEntity("occurrence", playlist.id, "recording", 0, 2)
        val operation = SyncOutboxEntity(
            id = "legacy-op",
            entityType = "playlist_item",
            entityId = occurrence.id,
            operationType = "create",
            payloadJson = """{"playlist_id":"legacy","track_id":"recording","position":0}""",
            status = "pending",
            createdAt = 2,
            updatedAt = 2,
        )
        val before = open(file)
        try {
            before.playlistDao().insertPlaylist(playlist)
            before.trackDao().upsertTrack(TrackEntity(
                id = occurrence.trackId,
                primaryArtistId = null,
                albumId = null,
                title = "Original",
                normalizedTitle = "original",
                displayArtistName = "Artist",
                canonicalAudioSourceType = "online",
                isLiked = false,
                isDownloadedByAura = false,
                createdAt = 1,
                updatedAt = 1,
            ))
            before.playlistDao().insertPlaylistItem(occurrence)
            before.syncOutboxDao().insert(operation)
        } finally {
            before.close()
        }
        AndroidSQLiteDriver().open(file.absolutePath).use { connection ->
            connection.restorePreIsrcTables()
            connection.execSQL("DROP TABLE metadata_transition_state")
            connection.execSQL("DROP TABLE metadata_transition_runs")
            connection.execSQL("DROP TABLE track_artists")
            connection.execSQL("DROP TABLE playlist_snapshot_state")
            connection.execSQL("DROP TABLE playlist_sync_state")
            connection.execSQL("DROP TABLE playback_snapshots")
            connection.execSQL("""
                CREATE TABLE playback_snapshots (
                    id TEXT NOT NULL PRIMARY KEY, current_track_id TEXT, playback_context_type TEXT,
                    playback_context_id TEXT, playback_context_index INTEGER, position_ms INTEGER NOT NULL,
                    shuffle_enabled INTEGER NOT NULL, repeat_mode TEXT NOT NULL, updated_at INTEGER NOT NULL
                )
            """.trimIndent())
            connection.execSQL("ALTER TABLE sync_outbox RENAME TO newer_sync_outbox")
            connection.execSQL("""
                CREATE TABLE sync_outbox (
                    id TEXT NOT NULL PRIMARY KEY, entity_type TEXT NOT NULL, entity_id TEXT NOT NULL,
                    operation_type TEXT NOT NULL, payload_json TEXT NOT NULL, status TEXT NOT NULL,
                    attempt_count INTEGER NOT NULL, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL
                )
            """.trimIndent())
            connection.execSQL("""
                INSERT INTO sync_outbox SELECT id, entity_type, entity_id, operation_type, payload_json,
                    status, attempt_count, created_at, updated_at FROM newer_sync_outbox
            """.trimIndent())
            connection.execSQL("DROP TABLE newer_sync_outbox")
            connection.execSQL("CREATE INDEX index_sync_outbox_status ON sync_outbox(status)")
            connection.execSQL("CREATE INDEX index_sync_outbox_created_at ON sync_outbox(created_at)")
            connection.execSQL("DROP TABLE user_settings")
            connection.execSQL("""
                CREATE TABLE user_settings (
                    id TEXT NOT NULL PRIMARY KEY, sync_enabled INTEGER NOT NULL,
                    online_search_enabled INTEGER NOT NULL, online_search_network_policy TEXT NOT NULL,
                    stats_sync_network_policy TEXT NOT NULL, last_sync_at INTEGER, sync_token TEXT
                )
            """.trimIndent())
            connection.execSQL("PRAGMA user_version = 5")
        }
        val after = open(file)
        try {
            assertNull(after.playlistDao().getPlaylistSyncState(playlist.id))
            PlaylistSnapshotReconciler(after) { Instant.parse(it).toEpochMilli() }.apply(
                PlaylistSnapshotResponse("account", 0, 0, emptyList(), 1, 1),
                "account",
                { true },
            )
            assertEquals(playlist, after.playlistDao().getPlaylistEntity(playlist.id))
            assertEquals(listOf(occurrence), after.playlistDao().getPlaylistItems(playlist.id))
            assertEquals(listOf(operation), after.syncOutboxDao().getPendingOperations())
            assertEquals("Original", after.trackDao().getRawTrackById(occurrence.trackId)?.title)
        } finally {
            after.close()
        }
    }
}
