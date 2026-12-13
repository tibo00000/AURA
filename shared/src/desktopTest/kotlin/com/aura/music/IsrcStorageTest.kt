package com.aura.music

import com.aura.music.data.local.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import java.io.File
import java.sql.DriverManager
import kotlin.test.*
import com.aura.music.data.network.*
import com.aura.music.data.playlist.PlaylistSnapshotReconciler

class IsrcStorageTest {
    private fun track(id: String, isrc: String? = null) = TrackEntity(
        id = id, primaryArtistId = null, albumId = null, title = "Title",
        normalizedTitle = "title", displayArtistName = "Artist", canonicalAudioSourceType = "online",
        isLiked = false, isDownloadedByAura = false, createdAt = 1, updatedAt = 1, isrc = isrc,
    )

    @Test fun migrateRealV10AndKeepReferences() = runBlocking {
        val file = File.createTempFile("aura-isrc-v10-", ".db")
        Class.forName("org.sqlite.JDBC")
        DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}").use { connection ->
            connection.createStatement().use { sql ->
                javaClass.getResource("/room-v10.sql")!!.readText().split(';').filter { it.isNotBlank() }.forEach { sql.execute(it) }
                sql.execute("INSERT INTO tracks(id,title,normalized_title,display_artist_name,canonical_audio_source_type,is_liked,is_downloaded_by_aura,created_at,updated_at) VALUES('legacy','Title','title','Artist','online',1,0,1,1)")
                sql.execute("INSERT INTO track_likes VALUES('legacy',1,NULL,NULL)")
                sql.execute("INSERT INTO playlists VALUES('playlist','Playlist',NULL,0,1,1)")
                sql.execute("INSERT INTO playlist_items VALUES('occ1','playlist','legacy',0,1,NULL,NULL),('occ2','playlist','legacy',1,1,NULL,NULL)")
            }
        }
        val db = createAuraDatabase(file)
        try {
            assertNull(db.trackDao().getRawTrackById("legacy")!!.isrc) // Opens and validates migrated v11 schema.
            assertEquals(2, db.playlistDao().getPlaylistItems("playlist").size)
            assertTrue(db.trackDao().getRawTrackById("legacy")!!.isLiked)
            assertEquals(1, db.trackDao().getLikedTracksFlow().first().size)
            db.trackDao().upsertTracks(listOf(track("a", "gb-duw-00-00059"), track("b", "GBDUW0000059")))
            assertEquals(3, db.trackDao().getTrackCount()) // Non-unique index permits editions.
            assertEquals("GBDUW0000059", db.trackDao().getTrackById("a")!!.isrc)
            assertEquals("GBDUW0000059", db.trackDao().getTracksByIds(listOf("b")).single().isrc)
        } finally { db.close(); file.delete() }
    }

    @Test fun oldWritersAndConflictsPreserveKnownCodeAndAudioTarget() = runBlocking {
        val file = File.createTempFile("aura-isrc-writes-", ".db")
        val db = createAuraDatabase(file)
        try {
            db.trackDao().upsertTrack(track("audio", "FR9W12600001"))
            db.trackDao().upsertTrack(track("audio").copy(title = "Updated title"))
            assertEquals("FR9W12600001", db.trackDao().getRawTrackById("audio")!!.isrc)
            assertEquals("Updated title", db.trackDao().getRawTrackById("audio")!!.title)
            val conflicts = db.trackDao().upsertTrack(track("audio", "GBDUW0000059"))
            assertEquals(listOf(TrackIsrcConflict("audio", "FR9W12600001", "GBDUW0000059")), conflicts)
            db.playlistDao().upsertPlaylist(PlaylistEntity("playlist", "Playlist", isPinned = false, createdAt = 1, updatedAt = 1))
            val item = PlaylistItemEntity("occ", "playlist", "audio", 0, 1, sourceIsrc = "gb-duw-00-00059")
            db.playlistDao().upsertPlaylistItem(item)
            db.playlistDao().upsertPlaylistItem(item.copy(sourceIsrc = null))
            val row = db.playlistDao().getPlaylistTracks("playlist").single()
            assertEquals("GBDUW0000059", row.sourceIsrc)
            assertEquals("FR9W12600001", row.isrc)
            assertEquals("audio", row.trackId)
        } finally { db.close(); file.delete() }
    }

    @Test fun snapshotStoresOccurrenceTargetWithoutChangingLinkedAudio() = runBlocking {
        val file = File.createTempFile("aura-isrc-snapshot-", ".db")
        val db = createAuraDatabase(file)
        try {
            db.trackDao().upsertTrack(track("audio", "FR9W12600001"))
            val metadata = PlaylistTrackMetadata("spotify", "0123456789ABCDEFGHIJKL", "Title", "Artist", isrc = "GBDUW0000059")
            val entry = PlaylistSnapshotEntry(
                id = "playlist", userId = "user", name = "Playlist", isPinned = false,
                createdAt = "1", updatedAt = "1", orderToken = "one", itemCount = 1,
                items = listOf(PlaylistItemResponse("occ", "playlist", "audio", 0, "1", sourceMetadata = metadata)),
            )
            val reconciler = PlaylistSnapshotReconciler(db) { it.toLong() }
            reconciler.apply(PlaylistSnapshotResponse("user", 1, 1, listOf(entry), revision = 1, contractVersion = 1), "user", { true })
            val legacyEntry = entry.copy(updatedAt = "2", orderToken = "two", items = entry.items.map { it.copy(sourceMetadata = metadata.copy(isrc = null)) })
            reconciler.apply(PlaylistSnapshotResponse("user", 1, 1, listOf(legacyEntry), revision = 2, contractVersion = 1), "user", { true })
            assertEquals("GBDUW0000059", db.playlistDao().getPlaylistItems("playlist").single().sourceIsrc)
            assertEquals("FR9W12600001", db.trackDao().getRawTrackById("audio")!!.isrc)
        } finally { db.close(); file.delete() }
    }

    @Test fun batchedUpsertsRollbackAllWritesOnForeignKeyFailure() = runBlocking {
        val file = File.createTempFile("aura-isrc-atomic-", ".db")
        val db = createAuraDatabase(file)
        try {
            db.trackDao().upsertTrack(track("known", "GBDUW0000059"))
            val batch = (1..500).map { track("new-$it", "FR9W12600001") } + track("bad").copy(primaryArtistId = "missing")
            assertFails { db.trackDao().upsertTracks(batch) }
            assertEquals(1, db.trackDao().getTrackCount())
            assertEquals("GBDUW0000059", db.trackDao().getRawTrackById("known")!!.isrc)
            db.trackDao().upsertTracks(listOf(track("same", "GBDUW0000059"), track("same")))
            assertEquals("GBDUW0000059", db.trackDao().getRawTrackById("same")!!.isrc)
        } finally { db.close(); file.delete() }
    }
}
