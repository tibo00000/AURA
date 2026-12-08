package com.aura.music

import com.aura.music.data.local.*
import com.aura.music.domain.player.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import java.io.File
import java.sql.DriverManager
import kotlin.test.*

class ListeningJournalTest {
    private fun value(owner: String = "A", outcome: String = "completed") = ListeningMeasurement("listen-v1:$owner", owner,
        "target", "entry", 1, 100_001, 100_000, 100_000, 100_000, listOf(HeardRange(0,100_000)), outcome = outcome,
        targetIsrc = "FR9W12600001", contextType = "weekly_mix_favorites", discovery = true)

    @Test fun finalizationIsIdempotentScopedAndOrderedWithAnIndependentDeferredQueue() = runBlocking {
        val file = File.createTempFile("listening-", ".db");val db = createAuraDatabase(file)
        try {
            val journal = ListeningJournal(db) { java.time.Instant.ofEpochMilli(it).toString() }
            journal.save(value(outcome = "active"))
            assertEquals(0L, db.listeningAttemptDao().statistics("A").playCount)
            journal.save(value());journal.save(value())
            assertTrue(db.syncOutboxDao().getPendingOperations().isEmpty())
            db.syncOutboxDao().insert(SyncOutboxEntity("other", "track_like", "target", "set", "{}", "pending", createdAt=2,updatedAt=2,userId="A"))
            assertEquals(listOf("other"),db.syncOutboxDao().getPendingOperations().map { it.id })
            db.syncOutboxDao().setListeningSyncStatus("B","pending")
            assertEquals(1,db.syncOutboxDao().getPendingOperations().size)
            db.syncOutboxDao().setListeningSyncStatus("A","pending")
            val operations = db.syncOutboxDao().getPendingOperations()
            assertEquals(6,operations.size)
            assertEquals("listening_session",operations.first().entityType)
            assertEquals("other",operations.last().id)
            val contract=Json.parseToJsonElement(javaClass.getResource("/listening-v1.json")!!.readText(Charsets.UTF_8)).jsonArray
            val produced=JsonArray(operations.dropLast(1).map { operation -> buildJsonObject {
                put("entity_type",operation.entityType);put("entity_id",operation.entityId)
                put("payload",Json.parseToJsonElement(operation.payloadJson))
            } })
            assertEquals(contract,produced)
            val end = Json.parseToJsonElement(operations[1].payloadJson).jsonObject
            assertEquals("target",end.getValue("track_id").jsonPrimitive.content)
            assertEquals(100.0,end.getValue("completion_percent").jsonPrimitive.double)
            val stats=db.listeningAttemptDao().statistics("A")
            assertEquals(1L,stats.playCount);assertEquals(1L,stats.completePlayCount);assertEquals(100_000L,stats.totalListeningMs)
            assertEquals(0L,db.listeningAttemptDao().statistics("B").attempts)
            assertFailsWith<IllegalArgumentException> { journal.save(value().copy(ownerId="B")) }
            operations.forEach { db.syncOutboxDao().deleteOperation(it.id) }
            journal.save(value())
            assertTrue(db.syncOutboxDao().getPendingOperations().isEmpty())
        } finally {db.close();file.delete()}
    }

    @Test fun transactionRollbackAndCrashRecoveryNeverInventTimeOrDuplicateFinalization() = runBlocking {
        val file=File.createTempFile("listening-rollback-", ".db");val db=createAuraDatabase(file)
        try {
            val journal=ListeningJournal(db){java.time.Instant.ofEpochMilli(it).toString()}
            journal.save(value(outcome="active"))
            DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}").use { c -> c.createStatement().use {
                it.execute("CREATE TRIGGER reject_metric BEFORE INSERT ON sync_outbox WHEN NEW.entity_type='playback_event' BEGIN SELECT RAISE(ABORT,'synthetic'); END")
            } }
            assertFails { journal.save(value()) }
            assertNull(db.listeningAttemptDao().get(value().id)!!.endedAt)
            db.syncOutboxDao().setListeningSyncStatus("A","pending")
            assertTrue(db.syncOutboxDao().getPendingOperations().isEmpty())
            DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}").use { c -> c.createStatement().use { it.execute("DROP TRIGGER reject_metric") } }
            journal.recoverInterrupted();journal.recoverInterrupted()
            val recovered=db.listeningAttemptDao().get(value().id)!!
            assertEquals("interrupted",recovered.outcome);assertEquals(100_000L,recovered.listenedMs)
            assertEquals(0L,db.listeningAttemptDao().statistics("A").completePlayCount)
            journal.save(value(ListeningJournal.LOCAL_OWNER))
            db.syncOutboxDao().setListeningSyncStatus(ListeningJournal.LOCAL_OWNER,"pending")
            assertTrue(db.syncOutboxDao().getPendingOperations().isEmpty())
        } finally {db.close();file.delete()}
    }

    @Test fun physicalV13UpgradeIsAdditiveAndPreservesTargetIsrcAndLibraryMembership() = runBlocking {
        val file=File.createTempFile("listening-migration-", ".db")
        var db=createAuraDatabase(file)
        db.trackDao().upsertTrack(TrackEntity("target",null,null,"Song","song","Artist",canonicalAudioSourceType="cloud",
            isLiked=true,isDownloadedByAura=false,createdAt=1,updatedAt=1,isrc="FR9W12600001",libraryVisible=false))
        db.close()
        DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}").use { c -> c.createStatement().use {
            it.execute("DROP TABLE listening_attempts");it.execute("PRAGMA user_version=13")
        } }
        db=createAuraDatabase(file)
        try {
            val row=db.trackDao().getRawTrackById("target")!!
            assertEquals("FR9W12600001",row.isrc);assertTrue(row.isLiked);assertFalse(row.libraryVisible)
            assertEquals(0L,db.listeningAttemptDao().statistics("A").attempts)
        } finally {db.close();file.delete()}
    }
}
