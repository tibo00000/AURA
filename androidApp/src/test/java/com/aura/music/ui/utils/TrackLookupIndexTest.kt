package com.aura.music.ui.utils

import com.aura.music.data.local.TrackListRow
import com.aura.music.data.network.SyncedFileResponseData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackLookupIndexTest {

    @Test
    fun testFastTimeFormatter() {
        assertEquals("0:00", FastTimeFormatter.formatDuration(0))
        assertEquals("3:45", FastTimeFormatter.formatDuration(225000))
        assertEquals("4:05", FastTimeFormatter.formatDuration(245000))
        assertEquals("10:00", FastTimeFormatter.formatDuration(600000))

        assertEquals("0.0 MB", FastTimeFormatter.formatFileSize(0))
        assertEquals("12.4 MB", FastTimeFormatter.formatFileSize(13002342))
    }

    @Test
    fun testNormalizedTrackKey() {
        val key1 = NormalizedTrackKey.from("  Hello World  ", " Adele ", " 25 ")
        assertEquals("hello world", key1.titleNorm)
        assertEquals("adele", key1.artistNorm)
        assertEquals("25", key1.albumNorm)

        val key2 = NormalizedTrackKey.from(null, null, null)
        assertEquals("", key2.titleNorm)
        assertEquals("", key2.artistNorm)
        assertEquals("", key2.albumNorm)
    }

    @Test
    fun testExactAndDeezerMatchPriority() {
        val downloadedTrack = TrackListRow(
            id = "local_1",
            artistId = "art_1",
            albumId = "alb_1",
            title = "Bohemian Rhapsody",
            artistName = "Queen",
            albumTitle = "A Night at the Opera",
            contentUri = "content://media/audio/1",
            durationMs = 354000L,
            coverUri = "content://cover/1",
            isLiked = true,
            createdAt = 1000L,
            updatedAt = 2000L
        )

        val nonDownloadedDuplicate = TrackListRow(
            id = "local_2",
            artistId = "art_1",
            albumId = "alb_1",
            title = "Bohemian Rhapsody",
            artistName = "Queen",
            albumTitle = "A Night at the Opera",
            contentUri = null,
            durationMs = 354000L,
            coverUri = null,
            isLiked = false,
            createdAt = 500L,
            updatedAt = 500L
        )

        val index = TrackLookupIndex.build(
            allLibraryTracks = listOf(nonDownloadedDuplicate, downloadedTrack),
            cloudFiles = emptyList(),
            syncedCloudTrackIds = emptySet()
        )

        val match = index.findLocalMatch(
            trackId = "any_online_id",
            title = "bohemian rhapsody",
            artistName = "queen",
            albumTitle = "a night at the opera"
        )

        assertNotNull(match)
        assertEquals("local_1", match?.id)
        assertEquals("content://media/audio/1", match?.contentUri)
    }

    @Test
    fun testCloudSyncMatching() {
        val cloudFile = SyncedFileResponseData(
            trackId = "cloud_track_123",
            title = "Starboy",
            artistName = "The Weeknd",
            albumTitle = "Starboy",
            sizeBytes = 8500000L,
            updatedAt = "2026-08-23T00:00:00Z"
        )

        val index = TrackLookupIndex.build(
            allLibraryTracks = emptyList(),
            cloudFiles = listOf(cloudFile),
            syncedCloudTrackIds = setOf("cloud_track_123")
        )

        assertTrue(index.isCloudSynced("cloud_track_123", "Starboy", "The Weeknd", "Starboy"))
        assertFalse(index.isCloudSynced("other_id", "starboy ", "the weeknd", "starboy"))
        // Doublet match when album is missing
        assertFalse(index.isCloudSynced("other_id_2", "starboy", "the weeknd", null))
        assertFalse(index.isCloudSynced("unknown_id", "Blinding Lights", "The Weeknd", "After Hours"))
    }

    private fun row(id: String, code: String?, uri: String? = null) = TrackListRow(id, null, null,
        "Song", "Artist", "Album", uri, 180000, null, false, isrc = code)

    @Test fun musicalCandidatesKeepEditionsAndNeverClaimAnExactSavedCopy() {
        val a = row("local-a", "GBDUW0000059", "content://audio/a")
        val b = a.copy(id = "edition", albumTitle = "Compilation")
        val cloud = SyncedFileResponseData(trackId = "actual-cloud", title = "Other labels", artistName = "Someone",
            albumTitle = "Compilation", sizeBytes = 10, updatedAt = "2026-12-03T00:00:00Z", isrc = a.isrc)
        val index = TrackLookupIndex.build(listOf(a, b), listOf(cloud))
        val result = index.resolveLocalMatch("target", "Different", "Labels", null, a.isrc)
        assertEquals(com.aura.music.domain.identity.MusicalComparison.STRONG, result.comparison)
        assertEquals(listOf(a, b), result.candidates)
        assertEquals(a, result.selected)
        assertEquals(null, index.findLocalResourceMatch("target"))
        assertFalse(index.isCloudSynced("target", a.title, a.artistName, a.albumTitle))
        val target = com.aura.music.domain.player.QueuedTrack("target", "Song", "Artist", isrc = a.isrc)
        val queued = target.withMusicalCloudResource(index)
        assertEquals(target.trackId, queued.trackId)
        assertEquals(target.internalId, queued.internalId)
        assertEquals(target.isrc, queued.isrc)
        assertEquals("local-a", queued.playlistCloudTrackId)
        assertEquals(a.contentUri, queued.contentUri)
        assertTrue(queued.isAutomaticAudioSource)
        val cloudOnly = target.withMusicalCloudResource(TrackLookupIndex.build(emptyList(), cloudFiles = listOf(cloud)))
        assertEquals("actual-cloud", cloudOnly.playlistCloudTrackId)
        assertEquals(null, cloudOnly.contentUri)
        assertEquals(target.trackId, cloudOnly.trackId)
        assertEquals(target.isrc, cloudOnly.isrc)
        assertEquals(target.copy(playlistCloudAvailable = false), target.copy(playlistCloudAvailable = false).withMusicalCloudResource(index))
        val linked = target.copy(playlistCloudTrackId = "user-choice")
        assertEquals(linked, linked.withMusicalCloudResource(index))
    }

    @Test fun contradictoryCodesAreNotHiddenByReferencesOrWeakLabels() {
        val a = row("deezer:42", "GBDUW0000059", "content://audio/a")
        val index = TrackLookupIndex.build(listOf(a))
        assertEquals(com.aura.music.domain.identity.MusicalComparison.CONFLICT,
            index.resolveLocalMatch("42", a.title, a.artistName, a.albumTitle, "FR9W12600001").comparison)
        assertEquals(null, index.findLocalMatch("other", a.title, a.artistName, a.albumTitle, "FR9W12600001"))
        val ambiguous = TrackLookupIndex.build(listOf(a, a.copy(id = "live", isrc = "FR9W12600001")))
        assertEquals(null, ambiguous.findLocalMatch("unknown", a.title, a.artistName, a.albumTitle, null))
        assertNotNull(ambiguous.findLocalMatch("target", a.title, a.artistName, a.albumTitle, a.isrc))
    }
}
