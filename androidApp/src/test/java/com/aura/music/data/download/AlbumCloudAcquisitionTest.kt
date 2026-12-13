package com.aura.music.data.download

import com.aura.music.data.local.DownloadJobRowModel
import com.aura.music.data.network.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class AlbumCloudAcquisitionTest {
    @Test fun canonicalTracklistRetainsManualDisplayAndTargetIsrcWithoutMergingSameNameTracks() {
        val source=track("target")
        val local=com.aura.music.data.local.TrackListRow("target",null,null,"Mon titre","Mon artiste · Invité",
            "Mon album",null,120_000L,null,true,isrc="FR9W12600002")
        val shown=albumDisplayTrack(source,local)
        assertEquals("target",shown.id);assertEquals("Mon titre",shown.title)
        assertEquals("Mon artiste · Invité",shown.displayArtistName)
        assertEquals("FR9W12600002",shown.isrc);assertTrue(shown.isLiked)
        assertEquals(source,albumDisplayTrack(source,local.copy(id="other-source")))
        assertEquals("FR9W12600001",source.isrc)
    }
    private fun track(id: String) = TrackSummary(id = id, title = "Même titre", displayArtistName = "Artiste · Invité",
        displayAlbumTitle = null, coverUri = null, isrc = "FR9W12600001")
    private fun album(vararg ids: String) = AlbumDetailResponseData("alb_test", "Album", "Artiste", coverUri = "cover",
        trackCount = ids.size, tracks = ids.map(::track))

    @Test fun skipsOnlyOwnedIdsDeduplicatesReferencesAndKeepsSameNameRecordingsAndCredits() = runBlocking {
        val requests = mutableListOf<TrackSummary>()
        val full = album("owned", "a", "a", "b").copy(tracks = album("owned", "a", "a", "b").tracks.map { it.copy(isAvailableInCloud = true) })
        assertEquals(0, AlbumCloudAcquisition({full}, {setOf("owned")}, {}, {requests.add(it)}).run())
        assertEquals(listOf("a","b"),requests.map {it.id})
        assertTrue(requests.all {it.isrc=="FR9W12600001" && it.displayArtistName=="Artiste · Invité"})
        assertTrue(requests.all {it.displayAlbumTitle=="Album" && it.coverUri=="cover"})
    }

    @Test fun retriesRemainingTracksAfterPartialFailureOrProcessRestart() = runBlocking {
        val owned=mutableSetOf<String>();val requests=mutableListOf<String>()
        var fail=true
        val run = AlbumCloudAcquisition({album("a","b","c")}, {owned.toSet()}, {}, {
            requests.add(it.id)
            if (it.id=="b" && fail) error("Synthetic transport error")
            owned.add(it.id)
        })
        assertEquals(1,run.run());fail=false
        assertEquals(0,run.run())
        assertEquals(listOf("a","b","c","b"),requests)
    }

    @Test fun accountChangeStopsBeforeNextSubmissionAndCancellationIsNotSwallowed() = runBlocking {
        var valid=true;val submitted=mutableListOf<String>()
        try {
            AlbumCloudAcquisition({album("a","b")}, {emptySet()}, {check(valid)}, {
                submitted.add(it.id);valid=false
            }).run()
            fail("Expected owner fence")
        } catch (_: IllegalStateException) { }
        assertEquals(listOf("a"),submitted)
        try {
            AlbumCloudAcquisition({album("a")}, {emptySet()}, {}, {throw CancellationException()}).run()
            fail("Expected cancellation")
        } catch (_: CancellationException) { }
    }

    @Test fun refusesIncompleteOrInvalidAlbumsBeforeCreatingAnyIntention() = runBlocking {
        for (invalid in listOf(album(),album("a").copy(trackCount=101),album(""))) {
            try {
                AlbumCloudAcquisition({invalid},{emptySet()},{},{fail("Unexpected acquisition")}).run()
                fail("Expected incomplete album")
            } catch (_: IncompleteAlbumException) { }
        }
    }

    private fun job(id: String, status: String, created: Long=1) = DownloadJobRowModel("job-$id-$created", id, "Title", "Artist", null,
        status, null, null, null, created)

    @Test fun completionRequiresPrivateVisibleFilesNotCacheOrSucceededJobsAndLatestJobWins() {
        val album=album("a","b").copy(tracks=album("a","b").tracks.map {it.copy(isAvailableInCloud=true)})
        val files=listOf(SyncedFileResponseData("a"),SyncedFileResponseData("b",libraryVisible=false))
        val jobs=listOf(job("b","requires_resolution",2),job("b","succeeded",1))
        val partial=albumCloudProgress(album,files,jobs,false,false)
        assertEquals(1,partial.ready);assertFalse(partial.complete)
        assertEquals("job-b-2",partial.resolutionJobId)
        assertTrue(albumCloudProgress(album,files.map {it.copy(libraryVisible=true)},jobs,false,false).complete)
        assertFalse(albumCloudProgress(album.copy(trackCount=3),files,jobs,false,false).completeList)
        val repeated=album("a","a","b")
        val repeatedProgress=albumCloudProgress(repeated,listOf(SyncedFileResponseData("a")),emptyList(),false,false)
        assertEquals(2,repeatedProgress.ready);assertEquals(3,repeatedProgress.total)
    }
}
