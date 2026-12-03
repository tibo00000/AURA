package com.aura.music.data.repository

import android.app.Application
import com.aura.music.data.network.*
import com.aura.music.data.playlist.PlaylistSourceReader
import com.aura.music.data.playlist.PlaylistSourceReference
import com.aura.music.data.playlist.toRawImportTrack
import com.aura.music.data.network.PlaylistTrackMetadata
import com.aura.music.data.network.DownloadTrackMetadataDto
import com.aura.music.data.network.DownloadJobResponseData
import com.aura.music.data.local.TrackEntity
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, manifest = Config.NONE)
@ConscryptMode(ConscryptMode.Mode.OFF)
class IsrcSourceCaptureTest {
    private val fixtures get() = JSONObject(javaClass.getResource("/isrc.json")!!.readText())

    @Test fun spotifyPageCapturesAllSharedCasesWithoutDetailRequests() = runBlocking {
        val cases = fixtures.getJSONArray("normalization")
        val items = JSONArray()
        for (i in 0 until cases.length()) {
            val track = JSONObject().put("id", i.toString().padStart(22, '0')).put("name", "Song")
                .put("artists", JSONArray().put(JSONObject().put("name", "Artist")))
                .put("external_ids", JSONObject().put("isrc", cases.getJSONObject(i).get("input")))
            items.put(JSONObject().put("item", track))
        }
        var requests = 0
        val reader = PlaylistSourceReader({ "synthetic-token" }) { uri, _ ->
            requests++
            if (uri.query == "fields=snapshot_id") JSONObject().put("snapshot_id", "unchanged")
            else {
                assertTrue(uri.path.endsWith("/items"))
                JSONObject().put("total", items.length()).put("offset", 0).put("items", items).put("next", JSONObject.NULL)
            }
        }
        val rows = reader.read(PlaylistSourceReference("spotify", "0123456789ABCDEFGHIJKL"))
        assertEquals(3, requests)
        assertEquals(cases.length(), rows.size)
        rows.forEachIndexed { index, row ->
            assertEquals(cases.getJSONObject(index).opt("expected") as? String, row.isrc)
            assertEquals(row.isrc, row.toRawImportTrack().isrc)
            assertEquals(row.providerId, row.toRawImportTrack().providerId)
        }
    }

    @Test fun deezerUsesTheTwoExistingInventoryReadsAndNoTrackLookup() = runBlocking {
        var requests = 0
        val reader = PlaylistSourceReader({ null }) { uri, _ ->
            requests++
            assertTrue(uri.path.endsWith("/tracks"))
            JSONObject("""{"total":1,"data":[{"id":19,"title":"Song","artist":{"id":1,"name":"Artist"},"isrc":" gb-duw-00-00059 "}]}""")
        }
        assertEquals("GBDUW0000059", reader.read(PlaylistSourceReference("deezer", "123")).single().isrc)
        assertEquals(2, requests)
    }

    @Test fun importBridgeKeepsTargetFieldsAndProviderIdentity() {
        val source = PlaylistTrackMetadata("spotify", "0123456789ABCDEFGHIJKL", "Title", "Artist",
            album = "Album", durationMs = 180000, isrc = "gb-duw-00-00059")
        val raw = source.toRawImportTrack()
        assertEquals("GBDUW0000059", raw.isrc)
        assertEquals("spotify", raw.provider)
        assertEquals(source.providerId, raw.providerId)
        assertEquals(180, raw.durationS)
    }

    @Test fun jobsConserveKnownCodeAndFillAnUnknownTargetWithoutChangingLikeOrAudio() {
        val cases = fixtures.getJSONArray("conservation")
        for (i in 0 until cases.length()) {
            val case = cases.getJSONObject(i)
            val old = TrackEntity("target", null, null, "Manual title", "manual title", "Artist",
                canonicalAudioSourceType = "downloaded", isLiked = true, isDownloadedByAura = true,
                createdAt = 1, updatedAt = 1, isrc = case.opt("existing") as? String)
            val job = DownloadJobResponseData("job", "target", "youtube", "succeeded", createdAt = "stamp", updatedAt = "stamp",
                metadata = DownloadTrackMetadataDto(isrc = case.opt("incoming") as? String))
            val updated = reconcileDownloadTrack(old, job, 2)
            assertEquals(case.opt("expected") as? String, updated.isrc)
            assertEquals("Manual title", updated.title)
            assertTrue(updated.isLiked)
            assertEquals("downloaded", updated.canonicalAudioSourceType)
        }
    }
    @Test fun replacementRequestKeepsTheKnownOrUnknownMusicalTarget() = runBlocking {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        for (code in listOf("GBDUW0000059", null)) {
            val db = androidx.room3.Room.inMemoryDatabaseBuilder<com.aura.music.data.local.AuraDatabase>(
                context, factory = { com.aura.music.data.local.AuraDatabaseConstructor.initialize() })
                .setDriver(androidx.sqlite.driver.AndroidSQLiteDriver()).build()
            try {
                val target = TrackEntity("target", null, null, "Manual title", "manual title", "Artist",
                    canonicalAudioSourceType = "downloaded", isLiked = true, isDownloadedByAura = true,
                    createdAt = 1, updatedAt = 1, isrc = code)
                db.trackDao().upsertTrack(target)
                var requests = 0
                val api = java.lang.reflect.Proxy.newProxyInstance(AuraApiService::class.java.classLoader,
                    arrayOf<Class<*>>(AuraApiService::class.java)) { _, method, args ->
                    check(method.name == "reassignAudio") { "Unexpected request ${method.name}" }
                    requests++
                    val request = args!![1] as ReassignAudioRequestDto
                    assertEquals("selected-audio", request.videoId)
                    assertEquals(code, request.sourceHint?.isrc)
                    // A rejected choice must also leave the target intact; no polling is started.
                    AuraResponse<DownloadCreateResponseData>(data = null)
                } as AuraApiService
                val repository = DownloadRepository(db, api, context) { error("No session lookup expected") }
                assertTrue(repository.reassignAudio(userToken = "Bearer fixture", trackId = "target", videoId = "selected-audio").isFailure)
                assertEquals(1, requests)
                assertEquals(target, db.trackDao().getRawTrackById("target"))
            } finally { db.close() }
        }
    }

}
