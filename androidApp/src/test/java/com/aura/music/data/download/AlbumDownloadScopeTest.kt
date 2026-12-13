package com.aura.music.data.download

import android.app.Application
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import com.aura.music.core.*
import com.aura.music.data.local.*
import com.aura.music.data.network.KtorAuraApiService
import com.aura.music.data.repository.DownloadRepository
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.*
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.*
import io.ktor.http.content.TextContent
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],application=Application::class,manifest=Config.NONE)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class AlbumDownloadScopeTest {
    @get:Rule val temp=TemporaryFolder()
    @Test fun accountSwitchDuringSubmitPreservesManualTargetAndPreventsForeignJobPublication() = runBlocking {
        val context=RuntimeEnvironment.getApplication()
        val db=Room.databaseBuilder<AuraDatabase>(context,temp.newFile("album.db").absolutePath,
            factory={AuraDatabaseConstructor.initialize()}).setDriver(AndroidSQLiteDriver()).build()
        val auth=manager(MemorySessionStore(StoredSession(token(),null,"A",null))) {error("Unexpected refresh")}
        val scope=auth.captureScope()
        var sent:JsonObject?=null
        val client=HttpClient(MockEngine {request ->
            sent=Json.parseToJsonElement((request.body as TextContent).text).jsonObject
            auth.saveSession(token("B"),null,"B",null)
            respond("""{"data":{"job_id":"job-test","track_id":"target-A","status":"queued"}}""",HttpStatusCode.OK,headersOf(HttpHeaders.ContentType,"application/json"))
        }) {install(ContentNegotiation) {json(Json {ignoreUnknownKeys=true})}}
        try {
            val original=TrackEntity("target-A",primaryArtistId=null,albumId=null,title="Titre manuel",normalizedTitle="titre manuel",displayArtistName="Artiste manuel",
                canonicalAudioSourceType="downloaded",isLiked=true,isDownloadedByAura=true,libraryVisible=false,isrc="FR9W12600001",createdAt=1,updatedAt=1)
            db.trackDao().upsertTrack(original)
            val repo=DownloadRepository(db,KtorAuraApiService(client,"https://synthetic.invalid"),context,authSessionManagerProvider={auth})
            val result=repo.triggerDownload("target-A","Import partiel","Artiste","Album",null,auth.getBearerHeader(),"FR9W12600001",scope).first()
            assertTrue(result.isFailure)
            assertEquals(original,db.trackDao().getRawTrackById("target-A"))
            assertNull(db.downloadJobDao().getJobById("job-test"))
            assertNull(repo.ownedDownloadJobs.value)
            assertEquals("target-A",sent?.get("track_id")?.jsonPrimitive?.content)
            assertEquals("FR9W12600001",sent?.get("source_hint")?.jsonObject?.get("isrc")?.jsonPrimitive?.content)
        } finally {client.close();db.close()}
    }
}
