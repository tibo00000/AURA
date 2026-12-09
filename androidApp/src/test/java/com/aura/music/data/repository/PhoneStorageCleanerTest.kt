package com.aura.music.data.repository

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import com.aura.music.core.AuthSessionManager
import com.aura.music.data.local.*
import com.aura.music.data.media.MediaLinkResolver
import com.aura.music.data.network.SyncedFileResponseData
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.SQLiteMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, manifest = Config.NONE)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
class PhoneStorageCleanerTest {
    @get:Rule val temp = TemporaryFolder()
    private lateinit var db: AuraDatabase
    private lateinit var context: Context
    private lateinit var downloads: File
    private var scope: AuthSessionManager.Scope? = null
    private var cloud = emptyList<SyncedFileResponseData>()
    private var networkFailure = false
    private val isrc = "GBDUW0000059"
    private val prefs get() = context.getSharedPreferences("aura_prefs", Context.MODE_PRIVATE)

    @Before fun setup() {
        val directory = temp.newFolder("files")
        context = object : ContextWrapper(RuntimeEnvironment.getApplication()) { override fun getFilesDir() = directory }
        downloads = File(directory, "downloads").apply { mkdirs() }
        prefs.edit().clear().commit()
        scope = AuthSessionManager.Scope("A", 1)
        db = Room.inMemoryDatabaseBuilder<AuraDatabase>(context, factory = { AuraDatabaseConstructor.initialize() })
            .setDriver(AndroidSQLiteDriver()).build()
    }
    @After fun close() { db.close() }
    private fun cleaner(delete: ((TrackMediaLinkEntity) -> Boolean)? = null): PhoneStorageCleaner {
        val load: suspend () -> List<SyncedFileResponseData> = { if (networkFailure) error("Offline"); cloud }
        return if (delete == null) PhoneStorageCleaner(db, context, { scope }, load)
        else PhoneStorageCleaner(db, context, { scope }, load, delete)
    }
    private suspend fun seed(id: String, liked: Boolean = false, file: File? = null): File {
        db.trackDao().upsertTrack(TrackEntity(id, null, null, "Même nom", "meme nom", "Même artiste",
            canonicalAudioSourceType = "downloaded", isLiked = liked, isDownloadedByAura = true,
            createdAt = 1, updatedAt = 2, isrc = isrc))
        if (liked) db.trackLikeDao().insertLike(TrackLikeEntity(id, 1))
        val audio = file ?: File(downloads, "$id.mp3").apply { writeBytes(ByteArray(4096)) }
        db.trackDao().upsertTrackMediaLinks(listOf(MediaLinkResolver.resolveOrCreateMediaLink(db, id,
            audio.toURI().toString(), audio.length(), "audio/mpeg", 1)))
        cloud += SyncedFileResponseData(id, sizeBytes = 4096, isrc = isrc, updatedAt = "version-1")
        return audio
    }
    private suspend fun playlist(id: String, trackId: String, auto: Boolean) {
        db.playlistDao().upsertPlaylist(PlaylistEntity(id, id, isPinned = false, createdAt = 1, updatedAt = 1))
        db.playlistDao().upsertPlaylistItem(PlaylistItemEntity("$id:$trackId", id, trackId, 0, 1, sourceIsrc = isrc))
        prefs.edit().putBoolean("auto_download_playlist_$id", auto).commit()
    }

    @Test fun previewProtectsFavoritesAndUnionOfAutomaticPlaylistsWithoutDeletingAnything() = runBlocking {
        val favorite = seed("favorite", liked = true)
        val member = seed("member")
        seed("ordinary")
        prefs.edit().putBoolean("auto_download_favorites", true).commit()
        playlist("manual", "member", false); playlist("auto", "member", true)
        val plan = cleaner().prepare()
        assertEquals(listOf("ordinary"), plan.copies.map { it.file.track.id })
        assertEquals(2, plan.protectedCount)
        assertTrue(favorite.exists()); assertTrue(member.exists())
        assertEquals(3, db.trackDao().getAllMediaLinks().size)
    }

    @Test fun removalPreservesWholeLibraryRecordIsrcLikesPlaylistAndDoesNotCreateCloudOperation() = runBlocking {
        val file = seed("a", liked = true)
        playlist("manual", "a", false)
        val before = db.trackDao().getRawTrackById("a")!!
        val cleaner = cleaner()
        val plan = cleaner.prepare()
        assertEquals(4096L, plan.bytes)
        assertEquals(PhoneCleanupResult(1, 0, 0), cleaner.execute(plan))
        assertFalse(file.exists()); assertNull(db.trackDao().getMediaLinkByTrackId("a"))
        assertEquals(before.copy(canonicalAudioSourceType = "cloud", isDownloadedByAura = false), db.trackDao().getRawTrackById("a"))
        assertTrue(db.trackLikeDao().isTrackLiked("a"))
        assertEquals("a", db.playlistDao().getPlaylistTracks("manual").single().trackId)
        assertEquals(isrc, db.playlistDao().getPlaylistTracks("manual").single().sourceIsrc)
        assertTrue(db.syncOutboxDao().getPendingOperations().isEmpty())
    }

    @Test fun favoriteProtectionEnabledAfterPreviewIsCheckedAgain() = runBlocking {
        val file = seed("a", liked = true); val cleaner = cleaner(); val plan = cleaner.prepare()
        prefs.edit().putBoolean("auto_download_favorites", true).commit()
        assertEquals(PhoneCleanupResult(0, 1, 0), cleaner.execute(plan)); assertTrue(file.exists())
    }

    @Test fun playlistMembershipAddedAfterPreviewIsCheckedAgain() = runBlocking {
        val file = seed("a"); val cleaner = cleaner(); val plan = cleaner.prepare()
        playlist("auto", "a", true)
        assertEquals(PhoneCleanupResult(0, 1, 0), cleaner.execute(plan)); assertTrue(file.exists())
    }

    @Test fun disablingAutomaticDownloadsMakesAnOrdinaryFavoriteEligible() = runBlocking {
        seed("a", liked = true)
        prefs.edit().putBoolean("auto_download_favorites", true).commit()
        assertTrue(cleaner().prepare().copies.isEmpty())
        prefs.edit().putBoolean("auto_download_favorites", false).commit()
        assertEquals(1, cleaner().prepare().copies.size)
    }

    @Test fun sameNameAndSameIsrcNeverReplaceResourceIdentityProof() = runBlocking {
        val file = seed("local")
        cloud = listOf(SyncedFileResponseData("different", sizeBytes = 4096, title = "Même nom", artistName = "Même artiste", isrc = isrc))
        assertTrue(cleaner().prepare().copies.isEmpty()); assertTrue(file.exists())
    }

    @Test fun missingZeroUnsyncedAndConflictingBackupsAreExcluded() = runBlocking {
        seed("a")
        for (backup in listOf<SyncedFileResponseData?>(null, cloud.single().copy(sizeBytes = 0), cloud.single().copy(synced = false),
            cloud.single().copy(isrcConflict = true), cloud.single().copy(isrc = "USUM71703861"))) {
            cloud = listOfNotNull(backup)
            assertTrue(cleaner().prepare().copies.isEmpty())
        }
    }

    @Test fun refreshedCloudEvidenceCanCancelDeletion() = runBlocking {
        val file = seed("a"); val cleaner = cleaner(); val plan = cleaner.prepare()
        cloud = emptyList()
        assertEquals(PhoneCleanupResult(0, 1, 0), cleaner.execute(plan)); assertTrue(file.exists())
    }

    @Test fun fileGenerationChangedAfterPreviewIsPreserved() = runBlocking {
        val file = seed("a"); val cleaner = cleaner(); val plan = cleaner.prepare()
        val observed = db.trackDao().getMediaLinkByTrackId("a")!!
        db.trackDao().upsertTrackMediaLinks(listOf(observed.copy(lastScannedAt = 2)))
        assertEquals(PhoneCleanupResult(0, 1, 0), cleaner.execute(plan)); assertTrue(file.exists())
    }

    @Test fun sharedPhysicalResourceIsNeverCleanedThroughAnUnprotectedAlias() = runBlocking {
        val file = seed("a"); seed("alias", liked = true, file = file)
        prefs.edit().putBoolean("auto_download_favorites", true).commit()
        assertTrue(cleaner().prepare().copies.isEmpty()); assertTrue(file.exists())
    }

    @Test fun failedOrDeniedPhysicalDeletionKeepsTheRoomLinkAndReportsFailure() = runBlocking {
        val file = seed("a"); val link = db.trackDao().getMediaLinkByTrackId("a")
        val cleaner = cleaner { throw SecurityException("Android permission denied") }
        assertEquals(PhoneCleanupResult(0, 0, 1), cleaner.execute(cleaner.prepare()))
        assertTrue(file.exists()); assertEquals(link, db.trackDao().getMediaLinkByTrackId("a"))
        assertTrue(db.trackDao().getRawTrackById("a")!!.isDownloadedByAura)
    }

    @Test fun accountChangeAndNetworkFailureAbortBeforeAnyDeletion() = runBlocking {
        val file = seed("a"); val cleaner = cleaner(); val plan = cleaner.prepare()
        scope = AuthSessionManager.Scope("B", 2)
        var rejected = false
        try { cleaner.execute(plan) } catch (_: IllegalStateException) { rejected = true }
        assertTrue(rejected); assertTrue(file.exists())
        scope = plan.owner; networkFailure = true; rejected = false
        try { cleaner.execute(plan) } catch (_: IllegalStateException) { rejected = true }
        assertTrue(rejected); assertTrue(file.exists()); assertNotNull(db.trackDao().getMediaLinkByTrackId("a"))
    }

    @Test fun fileOutsideManagedDownloadsIsNotAnAutomaticCleanupCandidate() = runBlocking {
        val external = temp.newFile("external.mp3").apply { writeBytes(ByteArray(4096)) }
        seed("external", file = external)
        assertTrue(cleaner().prepare().copies.isEmpty()); assertTrue(external.exists())
    }
}
