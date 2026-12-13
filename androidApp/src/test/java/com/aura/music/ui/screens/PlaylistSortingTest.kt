package com.aura.music.ui.screens

import com.aura.music.data.local.PlaylistTrackRow
import org.junit.Assert.*
import org.junit.Test

class PlaylistSortingTest {
    private fun row(id: String, position: Int, date: Long, artist: String = "Artist", title: String = id, primary: String? = null) =
        PlaylistTrackRow(id,"playlist","same-track",position,date,title,artist,null,null,null,null, primaryArtistName = primary)

    @Test fun newestUsesSourceDatesThenAuraDateAndPreservesOccurrencesAndOriginalOrder() {
        val rows = listOf(row("old-source",0,9000), row("recent-source",1,9000), row("aura",2,5000), row("tie",3,5000))
        val dates = mapOf("old-source" to "1970-01-01T00:00:01Z", "recent-source" to "1970-01-01T00:00:08Z", "aura" to "bad-date")
        assertEquals(listOf("recent-source","aura","tie","old-source"), sortedPlaylistTracks(rows,PlaylistSort.Newest,dates).map { it.playlistItemId })
        assertEquals(listOf("old-source","recent-source","aura","tie"), rows.map { it.playlistItemId })
        assertEquals(4, sortedPlaylistTracks(rows,PlaylistSort.Newest,dates).size)
    }
    @Test fun artistUsesThePrincipalThenTitleAndStableOccurrenceOrder() {
        val rows = listOf(row("z",0,1,"SDM, Guests","Z", "SDM"), row("a",1,1,"SDM, Other","A", "SDM"),
            row("accent",2,1,"Étienne"), row("same",3,1,"sdm","A", "sdm"))
        assertEquals(listOf("accent","a","same","z"), sortedPlaylistTracks(rows,PlaylistSort.Artist,emptyMap()).map { it.playlistItemId })
    }
}
