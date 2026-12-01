package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.cast.CastManager
import com.example.chapter.ChapterExtractor
import com.example.chapter.ChapterRepository
import com.example.data.local.AppDatabase
import com.example.data.local.ManualChapterEntity
import com.example.data.local.SettingsDataStore
import com.example.data.repository.VideoRepository
import com.example.display.ExternalDisplayManager
import com.example.model.Chapter
import com.example.model.VideoItem
import com.example.playback.PlaybackManager
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ChapterRepositoryTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repository: ChapterRepository

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = ChapterRepository(
            chapterExtractor = ChapterExtractor(context),
            manualChapterDao = db.manualChapterDao(),
            videoRecordDao = db.videoRecordDao()
        )
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun addManualChapterDeduplicatesConcurrentAndSameTimestampSaves() = runBlocking {
        val videoUri = "content://media/external/video/media/99"

        // Simulate rapid/concurrent duplicate submissions at the same timestamp
        val results = (1..5).map { attempt ->
            async {
                repository.addManualChapter(
                    videoUri = videoUri,
                    title = "Bookmark $attempt",
                    startTimeMs = 15_000L + (attempt * 20L),
                    durationMs = 120_000L
                )
            }
        }.awaitAll()

        // All concurrent calls collapse into a single persisted manual bookmark
        val storedRows = db.manualChapterDao().getChaptersForVideo(videoUri)
        assertEquals(1, storedRows.size)
        assertEquals(results.map { it.id }.toSet().size, 1)

        // Adding another bookmark sufficiently later creates a second distinct bookmark
        repository.addManualChapter(
            videoUri = videoUri,
            title = "Second Scene",
            startTimeMs = 45_000L,
            durationMs = 120_000L
        )
        val afterSecond = db.manualChapterDao().getChaptersForVideo(videoUri)
        assertEquals(2, afterSecond.size)
        assertEquals(listOf(45_000L).first(), afterSecond.last().startTimeMs)
    }

    @Test
    fun observeChaptersDeduplicatesLegacyDuplicateRowsAndCleansUpOnSave() = runBlocking {
        val videoUri = "content://media/external/video/media/77"
        val dao = db.manualChapterDao()

        dao.upsertChapter(
            ManualChapterEntity(
                id = "manual_old_1",
                videoUri = videoUri,
                title = "Bookmark 1",
                startTimeMs = 20_000L,
                createdAt = 1_000L
            )
        )
        dao.upsertChapter(
            ManualChapterEntity(
                id = "manual_old_2",
                videoUri = videoUri,
                title = "Bookmark 1",
                startTimeMs = 20_000L,
                createdAt = 2_000L
            )
        )

        val (observedChapters, _) = repository.observeChapters(videoUri, 100_000L).first()
        assertEquals(1, observedChapters.size)
        assertEquals("manual_old_2", observedChapters.first().id)

        // Re-saving at that timestamp cleans up stale duplicate rows in Room
        repository.addManualChapter(videoUri, "Renamed Scene", 20_100L, 100_000L)
        val remainingRows = dao.getChaptersForVideo(videoUri)
        assertEquals(1, remainingRows.size)
        assertEquals("Renamed Scene", remainingRows.first().title)
    }

    @Test
    fun selectChapterStartsPlaybackImmediatelyWhenPausedOrEnded() {
        val videoRepository = VideoRepository(
            context = context,
            videoRecordDao = db.videoRecordDao(),
            watchedFolderDao = db.watchedFolderDao(),
            excludedFolderDao = db.excludedFolderDao(),
            chapterExtractor = ChapterExtractor(context)
        )
        val playbackManager = PlaybackManager(
            context = context,
            videoRepository = videoRepository,
            chapterRepository = repository,
            settingsDataStore = SettingsDataStore(context),
            castManager = CastManager(context),
            externalDisplayManager = ExternalDisplayManager(context)
        )

        val embedded = Chapter("c1", "content://v1", "Chapter 1", 30_000L, 60_000L, isManual = false, orderIndex = 0)
        val bookmark = Chapter("manual_1", "content://v1", "Bookmark 1", 75_000L, 120_000L, isManual = true, orderIndex = 1)
        playbackManager.stateManager.setVideoAndPlaylist(
            VideoItem(uri = "content://v1", title = "Film.mp4", durationMs = 120_000L),
            emptyList()
        )
        playbackManager.stateManager.updateChapters(listOf(embedded, bookmark), hasEmbeddedChapters = true)
        playbackManager.stateManager.updatePlaybackStatus(isPlaying = false, isBuffering = false, isEnded = true)

        playbackManager.selectChapter(embedded)
        assertTrue(playbackManager.playbackState.value.isPlaying)
        assertFalse(playbackManager.playbackState.value.isEnded)
        assertEquals(30_000L, playbackManager.playbackState.value.currentPositionMs)
        assertEquals("c1", playbackManager.playbackState.value.activeChapterId)

        playbackManager.stateManager.updatePlaybackStatus(isPlaying = false, isBuffering = false, isEnded = false)
        playbackManager.selectChapter(bookmark)
        assertTrue(playbackManager.playbackState.value.isPlaying)
        assertEquals(75_000L, playbackManager.playbackState.value.currentPositionMs)
        assertEquals("manual_1", playbackManager.playbackState.value.activeChapterId)
    }
}
