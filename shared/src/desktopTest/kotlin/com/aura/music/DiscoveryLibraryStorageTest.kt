package com.aura.music

import com.aura.music.data.local.*
import kotlinx.coroutines.runBlocking
import java.io.File
import java.sql.DriverManager
import kotlin.test.*

class DiscoveryLibraryStorageTest {
    private fun track(id: String, visible: Boolean) = TrackEntity(id, null, null, "Song", "song", "Artist",
        canonicalAudioSourceType = "cloud", isLiked = false, isDownloadedByAura = false,
        createdAt = 1, updatedAt = 1, isrc = "FR9W12600001", libraryVisible = visible)

    @Test fun hiddenTargetsRemainPlayableByIdWithoutEnteringLibraryOrMergingIsrcPeers() = runBlocking {
        val file = File.createTempFile("discovery-library-", ".db")
        val db = createAuraDatabase(file)
        try {
            db.trackDao().upsertTracks(listOf(track("visible", true), track("mix", false)))
            assertEquals(listOf("visible"), db.trackDao().getAllTracks().map { it.id })
            assertEquals(1, db.trackDao().getTrackCount())
            assertEquals(1, db.trackDao().searchTracks("Song", 10).size)
            assertEquals(2, db.trackDao().getAllStoredTracks().size)
            // Bootstrap, history and older metadata writers must not adopt a discovery.
            db.trackDao().upsertTrack(track("mix", true).copy(title = "Updated metadata"))
            assertFalse(db.trackDao().getRawTrackById("mix")!!.libraryVisible)
            assertEquals(1, db.trackDao().getAllTracks().size)
            assertEquals("FR9W12600001", db.trackDao().getTrackById("mix")!!.isrc)
            assertEquals(2, db.trackDao().getTracksByIds(listOf("visible", "mix")).size)
            db.trackDao().addToLibrary("mix")
            db.trackDao().upsertTrack(track("mix", false).copy(title = "Late metadata response"))
            assertTrue(db.trackDao().getRawTrackById("mix")!!.libraryVisible)
            assertEquals(2, db.trackDao().getTrackCount())
            assertEquals("FR9W12600001", db.trackDao().getRawTrackById("mix")!!.isrc)
        } finally { db.close(); file.delete() }
    }

    @Test fun realV11MigrationKeepsIsrcLikesAndAudioReferencesAndDefaultsToVisible() = runBlocking {
        val file = File.createTempFile("discovery-v11-", ".db")
        Class.forName("org.sqlite.JDBC")
        DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}").use { connection ->
            connection.createStatement().use { sql ->
                javaClass.getResource("/room-v10.sql")!!.readText().split(';').filter { it.isNotBlank() }.forEach { sql.execute(it) }
                sql.execute("ALTER TABLE tracks ADD COLUMN isrc TEXT")
                sql.execute("CREATE INDEX index_tracks_isrc ON tracks(isrc)")
                sql.execute("ALTER TABLE playlist_items ADD COLUMN source_isrc TEXT")
                sql.execute("INSERT INTO tracks(id,title,normalized_title,display_artist_name,canonical_audio_source_type,is_liked,is_downloaded_by_aura,created_at,updated_at,isrc) VALUES('legacy','Song','song','Artist','cloud',1,0,1,1,'FR9W12600001')")
                sql.execute("INSERT INTO track_likes VALUES('legacy',1,NULL,NULL)")
                sql.execute("PRAGMA user_version=11")
            }
        }
        val db = createAuraDatabase(file)
        try {
            val row = db.trackDao().getRawTrackById("legacy")!!
            assertTrue(row.libraryVisible)
            assertEquals("FR9W12600001", row.isrc)
            assertTrue(row.isLiked)
            assertEquals(listOf("legacy"), db.trackDao().getLikedTracks().map { it.id })
        } finally { db.close(); file.delete() }
    }
}
