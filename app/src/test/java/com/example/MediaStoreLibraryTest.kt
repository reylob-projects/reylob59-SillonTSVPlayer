package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.chapter.ChapterExtractor
import com.example.data.local.AppDatabase
import com.example.data.media.MediaStoreVideoScanner
import com.example.data.media.ScannedMediaVideo
import com.example.data.repository.VideoRepository
import com.example.model.SortDirection
import com.example.model.VideoItem
import com.example.model.VideoSortOption
import com.example.ui.screens.sortVideos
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
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MediaStoreLibraryTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repository: VideoRepository

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = VideoRepository(
            context = context,
            videoRecordDao = db.videoRecordDao(),
            watchedFolderDao = db.watchedFolderDao(),
            excludedFolderDao = db.excludedFolderDao(),
            chapterExtractor = ChapterExtractor(context)
        )
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun syncScannedVideosDiscoversMultiFolderAndSdCardWithoutDuplicatesAndRemovesDeleted() = runBlocking {
        val initialScan = listOf(
            ScannedMediaVideo(
                mediaStoreId = 101L,
                uri = "content://media/external/video/media/101",
                title = "Documentary",
                fileName = "Documentary.mkv",
                durationMs = 3_600_000L,
                sizeBytes = 900_000_000L,
                width = 1920,
                height = 1080,
                mimeType = "video/x-matroska",
                dateAddedMs = 1_700_000_100_000L,
                folderName = "Movies",
                folderKey = "ms:external_primary:Movies",
                relativePath = "Movies",
                volumeName = "external_primary"
            ),
            ScannedMediaVideo(
                mediaStoreId = 202L,
                uri = "content://media/1a2b-3c4d/video/media/202",
                title = "Travel Vlog",
                fileName = "Travel Vlog.mp4",
                durationMs = 420_000L,
                sizeBytes = 120_000_000L,
                width = 3840,
                height = 2160,
                mimeType = "video/mp4",
                dateAddedMs = 1_700_000_200_000L,
                folderName = "SD_Trips",
                folderKey = "ms:1a2b-3c4d:DCIM/SD_Trips",
                relativePath = "DCIM/SD_Trips",
                volumeName = "1a2b-3c4d"
            )
        )

        repository.syncScannedVideos(initialScan)
        repository.toggleFavorite("content://media/external/video/media/101")
        repository.updatePlaybackProgress("content://media/external/video/media/101", 95_000L, 3_600_000L)

        // Rescan with duplicate entry removed (202 deleted) + 303 added
        val secondScan = listOf(
            initialScan[0],
            ScannedMediaVideo(
                mediaStoreId = 303L,
                uri = "content://media/external/video/media/303",
                title = "Lecture 01",
                fileName = "Lecture 01.mp4",
                durationMs = 1_800_000L,
                sizeBytes = 300_000_000L,
                width = 1280,
                height = 720,
                mimeType = "video/mp4",
                dateAddedMs = 1_700_000_300_000L,
                folderName = "Download",
                folderKey = "ms:external_primary:Download",
                relativePath = "Download",
                volumeName = "external_primary"
            )
        )
        repository.syncScannedVideos(secondScan)

        val all = repository.observeAllVideos().first()
        assertEquals(2, all.size)
        val doc = all.first { it.uri.endsWith("101") }
        // Preserves favorite & resume progress across rescans
        assertTrue(doc.isFavorite)
        assertEquals(95_000L, doc.lastPositionMs)
        // Deleted video 202 is gone
        assertNull(all.find { it.uri.endsWith("202") })
        // New video 303 is present
        assertTrue(all.any { it.uri.endsWith("303") })
    }

    @Test
    fun folderExclusionHidesAndRestoresFolderVideos() = runBlocking {
        val scan = listOf(
            ScannedMediaVideo(
                mediaStoreId = 1L,
                uri = "content://media/external/video/media/1",
                title = "Movie",
                fileName = "Movie.mp4",
                durationMs = 100_000L,
                sizeBytes = 50_000_000L,
                width = 1920,
                height = 1080,
                mimeType = "video/mp4",
                dateAddedMs = 1000L,
                folderName = "Movies",
                folderKey = "ms:external_primary:Movies",
                relativePath = "Movies",
                volumeName = "external_primary"
            ),
            ScannedMediaVideo(
                mediaStoreId = 2L,
                uri = "content://media/external/video/media/2",
                title = "WhatsApp Clip",
                fileName = "Clip.mp4",
                durationMs = 20_000L,
                sizeBytes = 5_000_000L,
                width = 720,
                height = 1280,
                mimeType = "video/mp4",
                dateAddedMs = 2000L,
                folderName = "WhatsApp Video",
                folderKey = "ms:external_primary:WhatsApp/Media/WhatsApp Video",
                relativePath = "WhatsApp/Media/WhatsApp Video",
                volumeName = "external_primary"
            )
        )
        repository.syncScannedVideos(scan)
        assertEquals(2, repository.observeAllVideos().first().size)

        repository.excludeFolder("ms:external_primary:WhatsApp/Media/WhatsApp Video", "WhatsApp Video")
        val afterExclude = repository.observeAllVideos().first()
        assertEquals(1, afterExclude.size)
        assertEquals("Movie", afterExclude.first().title)

        repository.restoreExcludedFolder("ms:external_primary:WhatsApp/Media/WhatsApp Video")
        val afterRestore = repository.observeAllVideos().first()
        assertEquals(2, afterRestore.size)
    }

    @Test
    fun scannerHelpersFilterHiddenFoldersAndNonVideosAndParseMetadata() {
        assertTrue(MediaStoreVideoScanner.isHiddenStoragePath("Movies/.thumbnails/"))
        assertTrue(MediaStoreVideoScanner.isHiddenStoragePath("/storage/emulated/0/.hidden/video.mp4"))
        assertFalse(MediaStoreVideoScanner.isHiddenStoragePath("Movies/Series/"))

        assertFalse(MediaStoreVideoScanner.isValidVideoEntry("image/jpeg", "photo.jpg"))
        assertFalse(MediaStoreVideoScanner.isValidVideoEntry("audio/mpeg", "song.mp3"))
        assertTrue(MediaStoreVideoScanner.isValidVideoEntry("video/x-matroska", "film.mkv"))
        assertTrue(MediaStoreVideoScanner.isValidVideoEntry(null, "clip.mp4"))

        assertEquals(1920 to 1080, MediaStoreVideoScanner.parseResolution("1920x1080"))
        assertEquals(3840 to 2160, MediaStoreVideoScanner.parseResolution("3840×2160"))
        assertEquals(1_700_000_000_000L, MediaStoreVideoScanner.normalizeEpochMillis(1_700_000_000L))
    }

    @Test
    fun sortVideosSupportsNameDateAddedDurationAndSize() {
        val items = listOf(
            VideoItem(uri = "u1", title = "Zeta", durationMs = 10_000L, sizeBytes = 500L, dateAddedMs = 300L),
            VideoItem(uri = "u2", title = "Alpha", durationMs = 50_000L, sizeBytes = 200L, dateAddedMs = 100L),
            VideoItem(uri = "u3", title = "Mid", durationMs = 30_000L, sizeBytes = 900L, dateAddedMs = 200L)
        )

        assertEquals(
            listOf("Alpha", "Mid", "Zeta"),
            sortVideos(items, VideoSortOption.NAME, SortDirection.ASCENDING).map { it.title }
        )
        assertEquals(
            listOf("Zeta", "Mid", "Alpha"),
            sortVideos(items, VideoSortOption.DATE_ADDED, SortDirection.DESCENDING).map { it.title }
        )
        assertEquals(
            listOf("Alpha", "Mid", "Zeta"),
            sortVideos(items, VideoSortOption.DURATION, SortDirection.DESCENDING).map { it.title }
        )
        assertEquals(
            listOf("Mid", "Zeta", "Alpha"),
            sortVideos(items, VideoSortOption.SIZE, SortDirection.DESCENDING).map { it.title }
        )
    }

    @Test
    fun newVideoIndicatorPersistsUntilFolderOpenedAndSurvivesRescansWithoutDuplicates() = runBlocking {
        val movie1 = ScannedMediaVideo(
            mediaStoreId = 11L,
            uri = "content://media/external/video/media/11",
            title = "Movie One",
            fileName = "Movie One.mp4",
            durationMs = 120_000L,
            sizeBytes = 100_000_000L,
            width = 1920,
            height = 1080,
            mimeType = "video/mp4",
            dateAddedMs = 1_700_000_100_000L,
            folderName = "Movies",
            folderKey = "ms:external_primary:Movies",
            relativePath = "Movies",
            volumeName = "external_primary"
        )
        val download1 = ScannedMediaVideo(
            mediaStoreId = 22L,
            uri = "content://media/external/video/media/22",
            title = "Clip One",
            fileName = "Clip One.mp4",
            durationMs = 60_000L,
            sizeBytes = 20_000_000L,
            width = 1280,
            height = 720,
            mimeType = "video/mp4",
            dateAddedMs = 1_700_000_200_000L,
            folderName = "Download",
            folderKey = "ms:external_primary:Download",
            relativePath = "Download",
            volumeName = "external_primary"
        )

        // Initial discovery marks new videos as isNew = true
        repository.syncScannedVideos(listOf(movie1, download1))
        val afterFirstScan = repository.observeAllVideos().first()
        assertTrue(afterFirstScan.first { it.uri == movie1.uri }.isNew)
        assertTrue(afterFirstScan.first { it.uri == download1.uri }.isNew)

        // Opening Movies clears isNew only for Movies, leaving Download untouched
        repository.markFolderSeen("ms:external_primary:Movies")
        val afterSeeingMovies = repository.observeAllVideos().first()
        assertFalse(afterSeeingMovies.first { it.uri == movie1.uri }.isNew)
        assertTrue(afterSeeingMovies.first { it.uri == download1.uri }.isNew)

        // Rescanning / restarting with the exact same videos must NOT re-mark Movie One as new
        repository.syncScannedVideos(listOf(movie1, download1))
        val afterRescan = repository.observeAllVideos().first()
        assertEquals(2, afterRescan.size)
        assertFalse(afterRescan.first { it.uri == movie1.uri }.isNew)
        assertTrue(afterRescan.first { it.uri == download1.uri }.isNew)

        // Adding a new video to Movies marks ONLY the new video as isNew = true
        val movie2 = movie1.copy(
            mediaStoreId = 33L,
            uri = "content://media/external/video/media/33",
            title = "Movie Two",
            fileName = "Movie Two.mp4",
            dateAddedMs = 1_700_000_300_000L
        )
        repository.syncScannedVideos(listOf(movie1, movie2, download1))
        val afterNewAdded = repository.observeAllVideos().first()
        assertEquals(3, afterNewAdded.size)
        assertFalse(afterNewAdded.first { it.uri == movie1.uri }.isNew)
        assertTrue(afterNewAdded.first { it.uri == movie2.uri }.isNew)
        assertTrue(afterNewAdded.first { it.uri == download1.uri }.isNew)
    }

    @Test
    fun buildDiscoveredFoldersFlattensNestedFoldersAlphabeticallyWithNoFolderThumbnailsAndExcludesEmpty() {
        val rootVideo = VideoItem(
            uri = "content://v/1",
            title = "Root Film",
            sizeBytes = 300L,
            dateAddedMs = 100L,
            folderName = "Movies",
            folderKey = "ms:external_primary:Movies",
            relativePath = "Movies",
            volumeName = "external_primary",
            mediaStoreId = 1L,
            isNew = false
        )
        val childVideo = VideoItem(
            uri = "content://v/2",
            title = "Action Film",
            sizeBytes = 500L,
            dateAddedMs = 200L,
            folderName = "Action",
            folderKey = "ms:external_primary:Movies/Action",
            relativePath = "Movies/Action",
            volumeName = "external_primary",
            mediaStoreId = 2L,
            isNew = true
        )
        val downloadVideo = VideoItem(
            uri = "content://v/3",
            title = "Download Clip",
            sizeBytes = 250L,
            dateAddedMs = 300L,
            folderName = "Downloads",
            folderKey = "ms:external_primary:Downloads",
            relativePath = "Downloads",
            volumeName = "external_primary",
            mediaStoreId = 3L,
            isNew = false
        )
        val sdVideo = VideoItem(
            uri = "content://v/4",
            title = "SD Trip",
            sizeBytes = 700L,
            dateAddedMs = 400L,
            folderName = "SD_Trips",
            folderKey = "ms:1a2b-3c4d:DCIM/SD_Trips",
            relativePath = "DCIM/SD_Trips",
            volumeName = "1a2b-3c4d",
            mediaStoreId = 4L,
            isNew = true
        )
        val excludedVideo = VideoItem(
            uri = "content://v/5",
            title = "Hidden Clip",
            sizeBytes = 100L,
            dateAddedMs = 500L,
            folderName = "WhatsApp Video",
            folderKey = "ms:external_primary:WhatsApp/WhatsApp Video",
            relativePath = "WhatsApp/WhatsApp Video",
            volumeName = "external_primary",
            mediaStoreId = 5L,
            isNew = true
        )
        val emptySafFolder = com.example.model.WatchedFolder(
            uri = "content://tree/empty",
            displayName = "EmptyUSB",
            addedAt = 1000L
        )
        val excludedFolder = com.example.model.ExcludedFolder(
            folderKey = "ms:external_primary:WhatsApp/WhatsApp Video",
            displayName = "WhatsApp Video",
            excludedAt = 1000L
        )

        val folders = com.example.ui.buildDiscoveredFolders(
            videos = listOf(rootVideo, childVideo, downloadVideo, sdVideo, excludedVideo),
            safFolders = listOf(emptySafFolder),
            excluded = listOf(excludedFolder)
        )

        // Independent flat folder list sorted alphabetically; excludes empty SAF and excluded folders
        assertEquals(listOf("Action", "Downloads", "Movies", "SD_Trips"), folders.map { it.displayName })

        folders.forEach { folder ->
            assertNull(folder.parentFolderKey)
            assertEquals(0, folder.depth)
            assertEquals(0, folder.subfolderCount)
            assertNull(folder.thumbnailUri)
            assertNull(folder.thumbnailMediaStoreId)
        }

        val movies = folders.first { it.folderKey == "ms:external_primary:Movies" }
        assertEquals(1, movies.videoCount)
        assertEquals(300L, movies.totalSizeBytes)
        assertEquals(0, movies.newVideoCount)

        val action = folders.first { it.folderKey == "ms:external_primary:Movies/Action" }
        assertEquals(1, action.videoCount)
        assertEquals(500L, action.totalSizeBytes)
        assertEquals(1, action.newVideoCount)
        assertEquals("Movies/Action", action.pathLabel)

        val sdTrips = folders.first { it.folderKey == "ms:1a2b-3c4d:DCIM/SD_Trips" }
        assertTrue(sdTrips.isSdCard)
        assertEquals(1, sdTrips.videoCount)
        assertEquals(1, sdTrips.newVideoCount)
    }

    @Test
    fun migration2To3AddsIsNewColumnDefaultingToZeroForExistingVideos() {
        val helper = androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory().create(
            androidx.sqlite.db.SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(null)
                .callback(object : androidx.sqlite.db.SupportSQLiteOpenHelper.Callback(2) {
                    override fun onCreate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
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
                                chaptersProbed INTEGER NOT NULL DEFAULT 0
                            )
                            """.trimIndent()
                        )
                        db.execSQL(
                            """
                            INSERT INTO video_records (
                                uri, title, fileName, durationMs, sizeBytes, dateAddedMs,
                                folderName, folderKey, lastPositionMs, lastPlayedAt, isFavorite,
                                width, height, chapterCount
                            ) VALUES (
                                'content://v/old', 'Old Movie', 'Old Movie.mp4', 1000, 2000, 3000,
                                'Movies', 'ms:external_primary:Movies', 0, 0, 0, 1920, 1080, 0
                            )
                            """.trimIndent()
                        )
                    }

                    override fun onUpgrade(
                        db: androidx.sqlite.db.SupportSQLiteDatabase,
                        oldVersion: Int,
                        newVersion: Int
                    ) = Unit
                })
                .build()
        )
        helper.use {
            val sqliteDb = it.writableDatabase
            AppDatabase.MIGRATION_2_3.migrate(sqliteDb)
            sqliteDb.query("SELECT isNew FROM video_records WHERE uri = 'content://v/old'").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(0, cursor.getInt(0))
            }
        }
    }
}
