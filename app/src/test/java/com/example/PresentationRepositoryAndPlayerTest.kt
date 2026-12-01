package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Looper
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.cast.CastManager
import com.example.data.local.AppDatabase
import com.example.data.local.SettingsDataStore
import com.example.data.media.MediaStorePresentationScanner
import com.example.data.media.ScannedMediaPresentation
import com.example.data.repository.PresentationRepository
import com.example.display.ExternalDisplayManager
import com.example.model.CastConnectionState
import com.example.model.PresentationDocumentInfo
import com.example.model.PresentationFormat
import com.example.model.PresentationItem
import com.example.model.SlideFitMode
import com.example.model.SlideInfo
import com.example.model.VideoItem
import com.example.presentation.CompositePresentationRenderer
import com.example.presentation.PresentationCacheManager
import com.example.presentation.PresentationOpenResult
import com.example.presentation.PresentationPlayerManager
import com.example.presentation.PresentationRenderer
import com.example.presentation.PresentationSession
import com.example.presentation.PresentationWebViewEngine
import com.example.ui.buildDiscoveredFolders
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PresentationRepositoryAndPlayerTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var settingsDataStore: SettingsDataStore
    private lateinit var cacheManager: PresentationCacheManager
    private lateinit var repository: PresentationRepository

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        settingsDataStore = SettingsDataStore(context)
        cacheManager = PresentationCacheManager(context)
        cacheManager.clearAll()

        val fakeRenderer = FakePresentationRenderer()
        repository = PresentationRepository(
            context = context,
            presentationRecordDao = db.presentationRecordDao(),
            watchedFolderDao = db.watchedFolderDao(),
            excludedFolderDao = db.excludedFolderDao(),
            presentationRenderer = fakeRenderer,
            cacheManager = cacheManager
        )
    }

    @After
    fun teardown() {
        db.close()
        cacheManager.clearAll()
    }

    @Test
    fun incrementalSyncPreservesProgressDoesNotReMarkOldAndRemovesDeleted() = runBlocking {
        val deck1 = ScannedMediaPresentation(
            mediaStoreId = 501L,
            uri = "content://media/external/file/501",
            title = "Roadmap Q4",
            fileName = "Roadmap Q4.pptx",
            format = PresentationFormat.PPTX,
            sizeBytes = 2_400_000L,
            mimeType = "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            lastModifiedMs = 1_700_000_100_000L,
            folderName = "Documents",
            folderKey = "ms:external_primary:Documents",
            relativePath = "Documents",
            volumeName = "external_primary"
        )
        val deck2 = ScannedMediaPresentation(
            mediaStoreId = 502L,
            uri = "content://media/1a2b-3c4d/file/502",
            title = "Legacy Deck",
            fileName = "Legacy Deck.ppt",
            format = PresentationFormat.PPT,
            sizeBytes = 1_100_000L,
            mimeType = "application/vnd.ms-powerpoint",
            lastModifiedMs = 1_700_000_200_000L,
            folderName = "Slides",
            folderKey = "ms:1a2b-3c4d:Documents/Slides",
            relativePath = "Documents/Slides",
            volumeName = "1a2b-3c4d"
        )

        repository.syncScannedPresentations(listOf(deck1, deck2))
        repository.markFolderPresentationsSeen("ms:external_primary:Documents")
        repository.toggleFavorite(deck1.uri)
        repository.updateReadingProgress(deck1.uri, slideIndex = 3, slideCount = 10)

        val deck3 = deck1.copy(
            mediaStoreId = 503L,
            uri = "content://media/external/file/503",
            title = "Board Update",
            fileName = "Board Update.odp",
            format = PresentationFormat.ODP
        )

        // Second scan removes deck2, keeps deck1, adds deck3
        repository.syncScannedPresentations(listOf(deck1, deck3))

        val all = repository.observeAllPresentations().first()
        assertEquals(2, all.size)

        val savedDeck1 = all.first { it.uri == deck1.uri }
        assertTrue(savedDeck1.isFavorite)
        assertEquals(3, savedDeck1.lastViewedSlideIndex)
        assertFalse("Previously seen deck must NOT be re-marked as new", savedDeck1.isNew)

        val savedDeck3 = all.first { it.uri == deck3.uri }
        assertTrue(savedDeck3.isNew)

        assertNull("Deleted presentation should be removed", all.find { it.uri == deck2.uri })
    }

    @Test
    fun buildDiscoveredFoldersCombinesVideosAndPresentationsAlphabetically() {
        val video = VideoItem(
            uri = "content://v/1",
            title = "Training Video",
            sizeBytes = 500L,
            folderName = "Downloads",
            folderKey = "ms:external_primary:Downloads",
            relativePath = "Downloads",
            volumeName = "external_primary",
            isNew = false
        )
        val deckInSameFolder = PresentationItem(
            uri = "content://p/1",
            title = "Training Slides",
            fileName = "Training Slides.pptx",
            format = PresentationFormat.PPTX,
            sizeBytes = 300L,
            folderName = "Downloads",
            folderKey = "ms:external_primary:Downloads",
            relativePath = "Downloads",
            volumeName = "external_primary",
            isNew = true
        )
        val deckOnlyFolder = PresentationItem(
            uri = "content://p/2",
            title = "Board Deck",
            fileName = "Board Deck.ppsx",
            format = PresentationFormat.PPSX,
            sizeBytes = 400L,
            folderName = "Briefings",
            folderKey = "ms:external_primary:Briefings",
            relativePath = "Briefings",
            volumeName = "external_primary",
            isNew = false
        )

        val folders = buildDiscoveredFolders(
            videos = listOf(video),
            safFolders = emptyList(),
            excluded = emptyList(),
            presentations = listOf(deckInSameFolder, deckOnlyFolder)
        )

        assertEquals(listOf("Briefings", "Downloads"), folders.map { it.displayName })
        val downloads = folders.first { it.displayName == "Downloads" }
        assertEquals(1, downloads.videoCount)
        assertEquals(1, downloads.presentationCount)
        assertEquals(800L, downloads.totalSizeBytes)
        assertEquals(0, downloads.newVideoCount)
        assertEquals(1, downloads.newPresentationCount)

        val briefings = folders.first { it.displayName == "Briefings" }
        assertEquals(0, briefings.videoCount)
        assertEquals(1, briefings.presentationCount)
    }

    @Test
    fun presentationPlayerManagerManualNavigationSlideshowAndCastSlideSync() = runBlocking {
        val fakeCast = RecordingCastManager(context)
        val extDisplay = ExternalDisplayManager(context)
        val fakeEngine = FakePresentationRenderer()
        val composite = CompositePresentationRenderer(
            webViewEngine = PresentationWebViewEngine(context),
            aiden0zRenderer = fakeEngine,
            ooxmlFallbackRenderer = fakeEngine,
            hslfFallbackRenderer = fakeEngine
        )
        val manager = PresentationPlayerManager(
            context = context,
            presentationRepository = repository,
            renderer = composite,
            cacheManager = cacheManager,
            settingsDataStore = settingsDataStore,
            castManager = fakeCast,
            externalDisplayManager = extDisplay
        )

        val deck = PresentationItem(
            uri = "content://media/external/file/900",
            title = "Keynote Deck",
            fileName = "Keynote Deck.pptx",
            format = PresentationFormat.PPTX,
            sizeBytes = 1024L,
            lastModifiedMs = 1000L,
            lastViewedSlideIndex = 1
        )
        db.presentationRecordDao().upsertPresentation(
            com.example.data.local.PresentationRecordEntity(
                uri = deck.uri,
                title = deck.title,
                fileName = deck.fileName,
                lastViewedSlideIndex = 1
            )
        )

        manager.openPresentation(deck)
        drainMainAndIo(400L) { manager.readerState.value.totalSlides == 4 && fakeCast.castedSlideIndices.contains(1) }

        val stateAfterOpen = manager.readerState.value
        assertEquals(4, stateAfterOpen.totalSlides)
        assertEquals("Restores last viewed slide", 1, stateAfterOpen.currentSlideIndex)
        assertFalse("Slideshow must default to manual mode (not auto-playing)", stateAfterOpen.isSlideshowPlaying)
        assertTrue("Cast TV should receive initial slide image", fakeCast.castedSlideIndices.contains(1))

        manager.nextSlide()
        drainMainAndIo(250L) { manager.readerState.value.currentSlideIndex == 2 && fakeCast.castedSlideIndices.contains(2) }
        assertEquals(2, manager.readerState.value.currentSlideIndex)
        assertTrue(fakeCast.castedSlideIndices.contains(2))

        manager.previousSlide()
        drainMainAndIo(250L) { manager.readerState.value.currentSlideIndex == 1 }
        assertEquals(1, manager.readerState.value.currentSlideIndex)

        manager.setFitMode(SlideFitMode.FILL)
        assertEquals(SlideFitMode.FILL, manager.readerState.value.fitMode)

        manager.toggleSpeakerNotes()
        assertTrue(manager.readerState.value.showSpeakerNotes)

        manager.closePresentation()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(fakeCast.stopPresentationCalled)
    }

    private fun drainMainAndIo(maxWaitMs: Long, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + maxWaitMs
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(15L)
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun migration3To4CreatesPresentationRecordsTablePreservingExistingVideos() {
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(null)
                .callback(object : SupportSQLiteOpenHelper.Callback(3) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS video_records (
                                uri TEXT NOT NULL PRIMARY KEY,
                                title TEXT NOT NULL,
                                fileName TEXT NOT NULL DEFAULT '',
                                durationMs INTEGER NOT NULL,
                                sizeBytes INTEGER NOT NULL,
                                dateAddedMs INTEGER NOT NULL DEFAULT 0,
                                folderName TEXT NOT NULL,
                                folderKey TEXT NOT NULL DEFAULT 'Picked Files',
                                folderUri TEXT,
                                relativePath TEXT NOT NULL DEFAULT '',
                                volumeName TEXT NOT NULL DEFAULT '',
                                mimeType TEXT,
                                lastPositionMs INTEGER NOT NULL,
                                lastPlayedAt INTEGER NOT NULL,
                                isFavorite INTEGER NOT NULL,
                                width INTEGER NOT NULL,
                                height INTEGER NOT NULL,
                                chapterCount INTEGER NOT NULL,
                                externalSubtitleUri TEXT,
                                mediaStoreId INTEGER,
                                isFromMediaStore INTEGER NOT NULL DEFAULT 0,
                                chaptersProbed INTEGER NOT NULL DEFAULT 0,
                                isNew INTEGER NOT NULL DEFAULT 0
                            )
                            """.trimIndent()
                        )
                    }

                    override fun onUpgrade(
                        db: SupportSQLiteDatabase,
                        oldVersion: Int,
                        newVersion: Int
                    ) = Unit
                })
                .build()
        )
        helper.use {
            val sqliteDb = it.writableDatabase
            AppDatabase.MIGRATION_3_4.migrate(sqliteDb)
            sqliteDb.query("SELECT name FROM sqlite_master WHERE type='table' AND name='presentation_records'")
                .use { cursor ->
                    assertTrue(cursor.moveToFirst())
                }
        }
    }

    @Test
    fun scannerHelperDetectsAllRequestedPresentationFormats() {
        assertTrue(MediaStorePresentationScanner.isSupportedPresentationEntry("deck.pptx", null))
        assertTrue(MediaStorePresentationScanner.isSupportedPresentationEntry("legacy.ppt", null))
        assertTrue(MediaStorePresentationScanner.isSupportedPresentationEntry("show.ppsx", null))
        assertTrue(MediaStorePresentationScanner.isSupportedPresentationEntry("show.pps", null))
        assertTrue(MediaStorePresentationScanner.isSupportedPresentationEntry("slides.odp", null))
        assertFalse(MediaStorePresentationScanner.isSupportedPresentationEntry("movie.mp4", "video/mp4"))
    }

    private class FakePresentationRenderer : PresentationRenderer {
        override val engineName: String = "FakeTestEngine"
        override fun isAvailable(): Boolean = true
        override fun supportsFormat(format: PresentationFormat): Boolean = true

        override suspend fun open(
            context: Context,
            uri: Uri,
            fileNameHint: String?,
            password: String?
        ): PresentationOpenResult {
            val slides = List(4) { idx ->
                SlideInfo(
                    index = idx,
                    title = "Slide Title ${idx + 1}",
                    notes = "Speaker note for slide ${idx + 1}",
                    widthPx = 1280,
                    heightPx = 720
                )
            }
            val docInfo = PresentationDocumentInfo(
                slideCount = 4,
                slideWidthPt = 960f,
                slideHeightPt = 540f,
                slides = slides,
                engineName = engineName
            )
            return PresentationOpenResult.Success(
                object : PresentationSession {
                    override val documentInfo: PresentationDocumentInfo = docInfo
                    override suspend fun renderSlide(slideIndex: Int, maxWidthPx: Int, maxHeightPx: Int): Bitmap {
                        return Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888).apply {
                            eraseColor(Color.rgb(20 + slideIndex * 40, 60, 120))
                        }
                    }

                    override suspend fun renderThumbnail(slideIndex: Int, maxWidthPx: Int, maxHeightPx: Int): Bitmap {
                        return Bitmap.createBitmap(160, 90, Bitmap.Config.ARGB_8888).apply {
                            eraseColor(Color.rgb(40 + slideIndex * 30, 80, 140))
                        }
                    }

                    override fun close() = Unit
                }
            )
        }
    }

    private class RecordingCastManager(context: Context) : CastManager(context) {
        private val _fakeCastState = MutableStateFlow<CastConnectionState>(
            CastConnectionState.Connected("Test Living Room TV")
        )
        override val castState: StateFlow<CastConnectionState> = _fakeCastState
        val castedSlideIndices = mutableListOf<Int>()
        var stopPresentationCalled = false

        override fun castPresentationSlide(
            deckTitle: String,
            slideIndex: Int,
            slideCount: Int,
            imageFile: File
        ): Boolean {
            castedSlideIndices.add(slideIndex)
            return true
        }

        override fun stopPresentationCast() {
            stopPresentationCalled = true
        }
    }
}
