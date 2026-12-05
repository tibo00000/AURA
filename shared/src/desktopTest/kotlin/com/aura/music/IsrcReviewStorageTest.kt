package com.aura.music

import com.aura.music.data.local.*
import kotlinx.coroutines.runBlocking
import java.io.File
import java.sql.DriverManager
import kotlin.test.*

class IsrcReviewStorageTest {
    @Test fun realV12MigrationPreservesPreviousDecisionsAndNullableChoiceSnapshot() = runBlocking {
        val file = File.createTempFile("isrc-review-v12-", ".db")
        Class.forName("org.sqlite.JDBC")
        DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}").use { connection ->
            connection.createStatement().use { sql ->
                javaClass.getResource("/room-v10.sql")!!.readText().split(';').filter { it.isNotBlank() }.forEach { sql.execute(it) }
                sql.execute("ALTER TABLE tracks ADD COLUMN isrc TEXT")
                sql.execute("CREATE INDEX index_tracks_isrc ON tracks(isrc)")
                sql.execute("ALTER TABLE playlist_items ADD COLUMN source_isrc TEXT")
                sql.execute("ALTER TABLE tracks ADD COLUMN library_visible INTEGER NOT NULL DEFAULT 1")
                sql.execute("INSERT INTO tracks(id,title,normalized_title,display_artist_name,canonical_audio_source_type,is_liked,is_downloaded_by_aura,created_at,updated_at,isrc) VALUES('legacy','Bang','bang','PNL','local',1,0,1,1,'FR9W12600001')")
                sql.execute("INSERT INTO metadata_transition_state VALUES('owner','legacy',3,'resolved',1)")
                sql.execute("PRAGMA user_version=12")
            }
        }
        val db = createAuraDatabase(file)
        try {
            val before = db.trackDao().getRawTrackById("legacy")!!
            val previous = db.metadataTransitionDao().state("owner", 3, "legacy")!!
            assertEquals("resolved", previous.status); assertNull(previous.choiceJson); assertNull(previous.decidedAt)
            assertEquals("FR9W12600001", before.isrc); assertTrue(before.isLiked); assertTrue(before.libraryVisible)
            db.metadataTransitionDao().save(previous.copy(choiceJson = "{\"title\":\"Autre titre\"}", decidedAt = 123))
            assertEquals(123L, db.metadataTransitionDao().processedTracks("owner", 3, "Autre", 100).single().decidedAt)
            assertEquals(0, db.trackDao().replaceConfirmedIsrc("legacy", "GBDUW0000059", "GBDUW0000059", 2))
            assertEquals(before, db.trackDao().getRawTrackById("legacy"))
            assertEquals(1, db.trackDao().replaceConfirmedIsrc("legacy", before.isrc, "GBDUW0000059", 2))
            assertEquals(before.copy(isrc = "GBDUW0000059", updatedAt = 2), db.trackDao().getRawTrackById("legacy"))
        } finally { db.close(); file.delete() }
    }
}
