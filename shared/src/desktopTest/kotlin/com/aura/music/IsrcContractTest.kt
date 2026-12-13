package com.aura.music

import com.aura.music.data.network.*
import com.aura.music.domain.identity.mergeIsrc
import com.aura.music.domain.identity.normalizeIsrc
import kotlinx.serialization.json.*
import kotlin.test.*
import kotlinx.serialization.Serializable

@Serializable
private data class LegacyTrackSummary(val id: String)

class IsrcContractTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val fixtures = json.parseToJsonElement(javaClass.getResource("/isrc.json")!!.readText()).jsonObject
    private fun JsonElement.textOrNull() = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

    @Test fun normalizationFixtures() {
        fixtures.getValue("normalization").jsonArray.forEach { element ->
            val c = element.jsonObject
            assertEquals(c.getValue("expected").textOrNull(), normalizeIsrc(c.getValue("input").textOrNull()), c.toString())
            val dto = json.decodeFromString<SourceHintDto>(buildJsonObject { put("isrc", c.getValue("input")) }.toString())
            assertEquals(c.getValue("expected").textOrNull(), dto.isrc)
        }
    }

    @Test fun conservationFixtures() {
        fixtures.getValue("conservation").jsonArray.forEach { element ->
            val c = element.jsonObject
            val result = mergeIsrc(c.getValue("existing").textOrNull(), c.getValue("incoming").textOrNull())
            assertEquals(c.getValue("expected").textOrNull(), result.value)
            assertEquals(c.getValue("conflict").jsonPrimitive.boolean, result.conflict)
        }
    }

    @Test fun legacyAndNewPayloads() {
        val oldSummary = fixtures.getValue("legacy_track_summary").jsonObject
        assertNull(json.decodeFromString<TrackSummary>(oldSummary.toString()).isrc)
        assertNull(json.decodeFromString<SyncedFileResponseData>(fixtures.getValue("legacy_synced_file").toString()).isrc)
        assertNull(json.decodeFromString<PlaylistTrackMetadata>(fixtures.getValue("playlist_metadata").toString()).isrc)
        val summary = json.decodeFromString<TrackSummary>(JsonObject(oldSummary + mapOf("isrc" to JsonPrimitive("gb-duw-00-00059"), "future" to JsonPrimitive(true))).toString())
        assertEquals("GBDUW0000059", summary.isrc)
        assertEquals("trk_fixture", summary.id)
        assertEquals("trk_fixture", json.decodeFromString<LegacyTrackSummary>(json.encodeToString(TrackSummary.serializer(), summary)).id)
        assertEquals("GBDUW0000059", json.decodeFromString<TrackSummary>(json.encodeToString(TrackSummary.serializer(), summary)).isrc)
        val nested = json.decodeFromString<SyncedFileResponseData>("""{"track_id":"trk_fixture","recording_metadata":{"isrc":"gbduw0000059","release_date":"2000-01-01"}}""")
        assertEquals("GBDUW0000059", nested.recordingMetadata?.isrc)
        assertNull(nested.isrc) // L2 will project; the stored nested value remains independent.
    }

    @Test fun allAdditiveDtoFieldsAcceptTheSameWireValue() {
        val code = "\"isrc\":\"gb-duw-00-00059\""
        assertEquals("GBDUW0000059", json.decodeFromString<DownloadTrackMetadataDto>("{$code}").isrc)
        assertEquals("GBDUW0000059", json.decodeFromString<MetadataResolveResultDto>("{\"status\":\"resolved\",$code}").isrc)
        assertEquals("GBDUW0000059", json.decodeFromString<WeeklyMixTrack>("{\"id\":\"track\",$code}").isrc)
        assertEquals("GBDUW0000059", json.decodeFromString<SyncedFileMetadataUpdateRequest>("{\"track_id\":\"track\",$code}").isrc)
        val playlist = fixtures.getValue("playlist_metadata").jsonObject
        assertEquals("GBDUW0000059", json.decodeFromString<PlaylistTrackMetadata>(JsonObject(playlist + ("isrc" to JsonPrimitive("gb-duw-00-00059"))).toString()).isrc)
    }
}
