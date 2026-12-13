package com.aura.music

import com.aura.music.data.local.*
import com.aura.music.data.network.*
import com.aura.music.data.playlist.*
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.test.*

class IsrcTransportTest {
    private val code = "GBDUW0000059"
    private data class Reference(val provider: String, val id: String) {
        val canonicalId get() = "trk_" + java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString("v1:track:$provider:$id".toByteArray())
        fun aliases() = listOf(canonicalId, "$provider:$id", "track:$provider:$id", "trk_${provider}_$id") +
            if (provider == "deezer") listOf(id) else emptyList()
    }
    private val target = Reference("spotify", "0123456789ABCDEFGHIJKL")
    private val source = PlaylistTrackMetadata(target.provider, target.id, "Song", "Artist", isrc = code)

    @Test fun providerProofRecognizesExistingAliasesWithoutChangingTheCodec() {
        for (reference in listOf(target, Reference("deezer", "12345"))) {
            val metadata = source.copy(provider = reference.provider, providerId = reference.id)
            reference.aliases().forEach { assertEquals(code, metadata.isrcForTrack(it)) }
            assertNull(metadata.copy(providerId = "invalid").isrcForTrack(reference.canonicalId))
        }
    }

    @Test fun onlyExactProviderIdentityCanPopulateTheTrackBehindAnOccurrence() {
        target.aliases().forEach { assertEquals(code, source.isrcForTrack(it)) }
        assertNull(source.isrcForTrack(Reference("deezer", "12345").canonicalId))
        assertNull(source.isrcForTrack("track:local:42"))
        assertEquals(code, source.isrc)
    }

    @Test fun legacyAndCurrentCloudMetadataKeepTheSameTargetCode() {
        assertEquals(code, SyncedFileResponseData("target", recordingMetadata = RecordingMetadataDto(code)).targetIsrc())
        assertEquals(code, SyncedFileResponseData("target", isrc = "gb-duw-00-00059").targetIsrc())
        assertEquals(code, MetadataResolveResultDto("resolved", recordingMetadata = RecordingMetadataDto(code)).targetIsrc())
        assertNull(SyncedFileResponseData("target").targetIsrc())
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val kept = json.decodeFromString<SyncedFileResponseData>("""{"track_id":"target","isrc":"GBDUW0000059","isrc_conflict":true}""")
        assertEquals(true, kept.isrcConflict)
        assertEquals(code, kept.targetIsrc())
        assertNull(json.decodeFromString<SyncedFileResponseData>("""{"track_id":"target","isrc_conflict":null}""").isrcConflict)
    }

    @Test fun twoFreshClientsReceiveTheSourceCodeAndLegacySnapshotCannotEraseIt() = runBlocking {
        val files = listOf(File.createTempFile("aura-isrc-peer-a-", ".db"), File.createTempFile("aura-isrc-peer-b-", ".db"))
        val databases = files.map { createAuraDatabase(it) }
        val entry = PlaylistSnapshotEntry("playlist", "owner", "Playlist", isPinned = false,
            createdAt = "1", updatedAt = "1", orderToken = "one", itemCount = 1,
            items = listOf(PlaylistItemResponse("occ", "playlist", target.canonicalId, 0, "1", sourceMetadata = source)))
        val snapshot = PlaylistSnapshotResponse("owner", 1, 1, listOf(entry), 1, 1)
        try {
            for (db in databases) {
                val reconciler = PlaylistSnapshotReconciler(db) { it.toLong() }
                reconciler.apply(snapshot, "owner", { true })
                assertEquals(code, db.trackDao().getRawTrackById(target.canonicalId)!!.isrc)
                assertEquals(code, db.playlistDao().getPlaylistTracks("playlist").single().sourceIsrc)
                reconciler.apply(snapshot.copy(revision = 2, playlists = listOf(entry.copy(updatedAt = "2", orderToken = "two",
                    items = entry.items.map { it.copy(sourceMetadata = source.copy(isrc = null)) }))), "owner", { true })
                assertEquals(code, db.trackDao().getRawTrackById(target.canonicalId)!!.isrc)
                assertEquals(1, db.trackDao().getTrackCount())
            }
        } finally { databases.forEach { it.close() }; files.forEach { it.delete() } }
    }
}
