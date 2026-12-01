package com.example

import android.content.Context
import android.content.pm.ActivityInfo
import android.view.WindowInsetsController
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.test.core.app.ApplicationProvider
import com.example.model.CastConnectionState
import com.example.model.Chapter
import com.example.model.MediaPermissionStatus
import com.example.model.PlaybackState
import com.example.model.PlayerSettings
import com.example.model.SortDirection
import com.example.model.VideoFolder
import com.example.model.VideoItem
import com.example.model.VideoMetadataInfo
import com.example.model.VideoSortOption
import com.example.ui.components.ChapterSidebar
import com.example.ui.screens.VideoLibraryScreen
import com.example.ui.screens.VideoPlayerScreen
import com.example.ui.theme.ChapterPlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun readAppNameFromContext() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("SillonTSVPlayer", appName)
    }

    @Test
    fun chapterSidebarShowsNoEmbeddedChaptersMessageWhenEmpty() {
        composeTestRule.setContent {
            ChapterPlayerTheme {
                ChapterSidebar(
                    chapters = emptyList(),
                    activeChapterIndex = -1,
                    hasEmbeddedChapters = false,
                    currentPositionMs = 15_000L,
                    isPlaying = false,
                    isCasting = false,
                    castDeviceName = null,
                    isLandscapeLayout = false,
                    onSelectChapter = {},
                    onAddManualChapter = { _, _ -> },
                    onDeleteManualChapter = {},
                    onHideSidebar = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("No embedded chapters found.").assertIsDisplayed()
        composeTestRule.onNodeWithTag("empty_add_chapter_button").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [36], qualifiers = "w412dp-h915dp")
    fun chapterSidebarOneTapSelectsChapterAndKeepsVisibleWhileCasting() {
        var selectedChapter: Chapter? = null
        val chapters = listOf(
            Chapter("c1", "content://v1", "Opening Credits", 0L, 60_000L, false, 0),
            Chapter("c2", "content://v1", "Main Keynote", 60_000L, 300_000L, false, 1),
            Chapter("c3", "content://v1", "Q&A Session", 300_000L, 600_000L, false, 2)
        )

        composeTestRule.setContent {
            ChapterPlayerTheme {
                VideoPlayerScreen(
                    player = null,
                    state = PlaybackState(
                        currentVideo = VideoItem(uri = "content://v1", title = "Keynote.mkv", durationMs = 600_000L),
                        chapters = chapters,
                        hasEmbeddedChapters = true,
                        activeChapterIndex = 0,
                        activeChapterId = "c1",
                        currentPositionMs = 12_000L,
                        durationMs = 600_000L,
                        isPlaying = true,
                        castState = CastConnectionState.Connected("Living Room TV")
                    ),
                    subtitleCues = emptyList(),
                    settings = PlayerSettings(showChapterSidebar = true),
                    isCastSdkAvailable = false,
                    onBack = {},
                    onEnterPip = {},
                    onTogglePlayPause = {},
                    onSeekTo = {},
                    onSeekBy = {},
                    onSelectChapter = { selectedChapter = it },
                    onAddManualChapter = { _, _ -> },
                    onDeleteManualChapter = {},
                    onPreviousVideo = {},
                    onNextVideo = {},
                    onPreviousChapter = {},
                    onNextChapter = {},
                    onSelectSpeed = {},
                    onSelectAspect = {},
                    onZoomChange = {},
                    onSelectTrack = {},
                    onDisableSubtitles = {},
                    onLoadExternalSubtitle = {},
                    onToggleFavorite = {},
                    onToggleLock = {},
                    onToggleFullscreen = {},
                    onToggleSidebarPreference = {},
                    onDisconnectCast = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("video_preview_surface").assertIsDisplayed()
        composeTestRule.onNodeWithTag("cast_status_badge").assertIsDisplayed()
        composeTestRule.onNodeWithTag("chapter_sidebar").assertIsDisplayed()
        composeTestRule.onNodeWithText("TV • Living Room TV").assertIsDisplayed()
        composeTestRule.onNodeWithTag("chapter_item_2").performClick()
        assertEquals("c3", selectedChapter?.id)
        assertEquals(300_000L, selectedChapter?.startTimeMs)
    }

    @Test
    @Config(sdk = [36], qualifiers = "w915dp-h412dp-land")
    fun landscapeImmersiveModeHidesSystemBarsWithTransientSwipeAndKeepsSidebarVisible() {
        val chapters = listOf(
            Chapter("c1", "content://v1", "Prologue", 0L, 60_000L, false, 0),
            Chapter("c2", "content://v1", "Chapter Two", 60_000L, 180_000L, false, 1)
        )
        composeTestRule.setContent {
            ChapterPlayerTheme {
                VideoPlayerScreen(
                    player = null,
                    state = PlaybackState(
                        currentVideo = VideoItem(uri = "content://v1", title = "Doc.mp4", durationMs = 180_000L),
                        chapters = chapters,
                        hasEmbeddedChapters = true,
                        activeChapterIndex = 1,
                        activeChapterId = "c2",
                        currentPositionMs = 75_000L,
                        durationMs = 180_000L,
                        isPlaying = true,
                        isFullscreen = false
                    ),
                    subtitleCues = emptyList(),
                    settings = PlayerSettings(showChapterSidebar = true),
                    isCastSdkAvailable = false,
                    onBack = {},
                    onEnterPip = {},
                    onTogglePlayPause = {},
                    onSeekTo = {},
                    onSeekBy = {},
                    onSelectChapter = {},
                    onAddManualChapter = { _, _ -> },
                    onDeleteManualChapter = {},
                    onPreviousVideo = {},
                    onNextVideo = {},
                    onPreviousChapter = {},
                    onNextChapter = {},
                    onSelectSpeed = {},
                    onSelectAspect = {},
                    onZoomChange = {},
                    onSelectTrack = {},
                    onDisableSubtitles = {},
                    onLoadExternalSubtitle = {},
                    onToggleFavorite = {},
                    onToggleLock = {},
                    onToggleFullscreen = {},
                    onToggleSidebarPreference = {},
                    onDisconnectCast = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("landscape_player_row").assertIsDisplayed()
        composeTestRule.onNodeWithTag("chapter_sidebar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("play_pause_button").assertIsDisplayed()

        // Verify WindowInsetsControllerCompat was configured for immersive transient system bars
        // and landscape player row uses full root bounds without system bar padding.
        val rootBounds = composeTestRule.onNodeWithTag("video_player_root").fetchSemanticsNode().boundsInRoot
        val rowBounds = composeTestRule.onNodeWithTag("landscape_player_row").fetchSemanticsNode().boundsInRoot
        assertEquals(rootBounds, rowBounds)

        composeTestRule.runOnIdle {
            val activity = composeTestRule.activity
            val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
            assertEquals(
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE,
                controller.systemBarsBehavior
            )
            assertEquals(
                WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE,
                activity.window.insetsController?.systemBarsBehavior
            )
        }
    }

    @Test
    @Config(sdk = [36], qualifiers = "w915dp-h412dp-land")
    fun landscapeLayoutDisplaysSidebarAndExternalDisplayRemote() {
        val chapters = listOf(
            Chapter("c1", "content://v1", "Prologue", 0L, 60_000L, false, 0),
            Chapter("c2", "content://v1", "Chapter Two", 60_000L, 180_000L, false, 1)
        )
        composeTestRule.setContent {
            ChapterPlayerTheme {
                VideoPlayerScreen(
                    player = null,
                    state = PlaybackState(
                        currentVideo = VideoItem(uri = "content://v1", title = "Doc.mp4", durationMs = 180_000L),
                        chapters = chapters,
                        hasEmbeddedChapters = true,
                        activeChapterIndex = 1,
                        activeChapterId = "c2",
                        currentPositionMs = 75_000L,
                        durationMs = 180_000L,
                        externalDisplayState = com.example.model.ExternalDisplayState(
                            isConnected = true,
                            displayId = 2,
                            displayName = "HDMI TV",
                            widthPx = 1920,
                            heightPx = 1080
                        )
                    ),
                    subtitleCues = emptyList(),
                    settings = PlayerSettings(showChapterSidebar = true),
                    isCastSdkAvailable = false,
                    onBack = {},
                    onEnterPip = {},
                    onTogglePlayPause = {},
                    onSeekTo = {},
                    onSeekBy = {},
                    onSelectChapter = {},
                    onAddManualChapter = { _, _ -> },
                    onDeleteManualChapter = {},
                    onPreviousVideo = {},
                    onNextVideo = {},
                    onPreviousChapter = {},
                    onNextChapter = {},
                    onSelectSpeed = {},
                    onSelectAspect = {},
                    onZoomChange = {},
                    onSelectTrack = {},
                    onDisableSubtitles = {},
                    onLoadExternalSubtitle = {},
                    onToggleFavorite = {},
                    onToggleLock = {},
                    onToggleFullscreen = {},
                    onToggleSidebarPreference = {},
                    onDisconnectCast = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("external_display_remote_viewport").assertIsDisplayed()
        composeTestRule.onNodeWithTag("chapter_sidebar").assertIsDisplayed()
        composeTestRule.onNodeWithText("Playing on HDMI TV").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [36], qualifiers = "w412dp-h915dp")
    fun portraitLayoutKeepsSystemBarsVisibleByDefault() {
        composeTestRule.setContent {
            ChapterPlayerTheme {
                VideoPlayerScreen(
                    player = null,
                    state = PlaybackState(
                        currentVideo = VideoItem(uri = "content://v1", title = "Doc.mp4", durationMs = 180_000L),
                        chapters = listOf(Chapter("c1", "content://v1", "Intro", 0L)),
                        hasEmbeddedChapters = true,
                        isFullscreen = false
                    ),
                    subtitleCues = emptyList(),
                    settings = PlayerSettings(showChapterSidebar = true),
                    isCastSdkAvailable = false,
                    onBack = {},
                    onEnterPip = {},
                    onTogglePlayPause = {},
                    onSeekTo = {},
                    onSeekBy = {},
                    onSelectChapter = {},
                    onAddManualChapter = { _, _ -> },
                    onDeleteManualChapter = {},
                    onPreviousVideo = {},
                    onNextVideo = {},
                    onPreviousChapter = {},
                    onNextChapter = {},
                    onSelectSpeed = {},
                    onSelectAspect = {},
                    onZoomChange = {},
                    onSelectTrack = {},
                    onDisableSubtitles = {},
                    onLoadExternalSubtitle = {},
                    onToggleFavorite = {},
                    onToggleLock = {},
                    onToggleFullscreen = {},
                    onToggleSidebarPreference = {},
                    onDisconnectCast = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("portrait_player_column").assertIsDisplayed()
        composeTestRule.onNodeWithTag("chapter_sidebar").assertIsDisplayed()
        val rootBounds = composeTestRule.onNodeWithTag("video_player_root").fetchSemanticsNode().boundsInRoot
        val colBounds = composeTestRule.onNodeWithTag("portrait_player_column").fetchSemanticsNode().boundsInRoot
        assertEquals(rootBounds.width, colBounds.width, 0.5f)
    }

    @Test
    @Config(sdk = [36], qualifiers = "w412dp-h915dp")
    fun libraryDisplaysAutoScannedVideosAndPermissionDenialRetry() {
        var permissionRequested = false
        val sampleVideos = listOf(
            VideoItem(
                uri = "content://media/external/video/media/1",
                title = "Sample Documentary",
                fileName = "Sample Documentary.mkv",
                durationMs = 1_200_000L,
                sizeBytes = 420_000_000L,
                folderName = "Movies",
                folderKey = "ms:external_primary:Movies",
                height = 1080,
                chapterCount = 8
            )
        )

        composeTestRule.setContent {
            ChapterPlayerTheme {
                VideoLibraryScreen(
                    allVideos = sampleVideos,
                    recentVideos = emptyList(),
                    favoriteVideos = emptyList(),
                    discoveredFolders = listOf(
                        VideoFolder(
                            folderKey = "ms:external_primary:Movies",
                            displayName = "Movies",
                            pathLabel = "Movies",
                            videoCount = 1,
                            totalSizeBytes = 420_000_000L
                        )
                    ),
                    excludedFolders = emptyList(),
                    sortOption = VideoSortOption.DATE_ADDED,
                    sortDirection = SortDirection.DESCENDING,
                    isScanning = false,
                    permissionStatus = MediaPermissionStatus.DENIED,
                    libraryNotice = null,
                    isCastSdkAvailable = false,
                    isCasting = false,
                    onDismissNotice = {},
                    onRequestMediaPermission = { permissionRequested = true },
                    onOpenAppSettings = {},
                    onPickVideoUri = {},
                    onPickFolderUri = {},
                    onRefreshLibrary = {},
                    onExcludeFolder = { _, _ -> },
                    onRestoreExcludedFolder = {},
                    onRemoveSafFolder = {},
                    onSelectSortOption = {},
                    onToggleSortDirection = {},
                    onPlayVideo = { _, _ -> },
                    onToggleFavorite = {},
                    onOpenSettings = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("media_permission_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("filter_tab_folders").assertIsSelected()
        composeTestRule.onNodeWithTag("folder_row_Movies").assertIsDisplayed()
        composeTestRule.onNodeWithTag("video_card_Sample Documentary").assertDoesNotExist()

        // Tapping folder opens its videos
        composeTestRule.onNodeWithTag("folder_row_Movies").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("opened_folder_header").assertIsDisplayed()
        composeTestRule.onNodeWithTag("video_card_Sample Documentary").assertIsDisplayed()

        composeTestRule.onNodeWithTag("grant_permission_button").performClick()
        assertTrue(permissionRequested)
    }

    @Test
    fun playerHidesSidebarWhenSettingIsOffAndShowsRestorePill() {
        composeTestRule.setContent {
            ChapterPlayerTheme {
                VideoPlayerScreen(
                    player = null,
                    state = PlaybackState(
                        currentVideo = VideoItem(uri = "content://v1", title = "Movie.mp4", durationMs = 120_000L),
                        chapters = listOf(Chapter("c1", "content://v1", "Intro", 0L)),
                        hasEmbeddedChapters = true
                    ),
                    subtitleCues = emptyList(),
                    settings = PlayerSettings(showChapterSidebar = false),
                    isCastSdkAvailable = false,
                    onBack = {},
                    onEnterPip = {},
                    onTogglePlayPause = {},
                    onSeekTo = {},
                    onSeekBy = {},
                    onSelectChapter = {},
                    onAddManualChapter = { _, _ -> },
                    onDeleteManualChapter = {},
                    onPreviousVideo = {},
                    onNextVideo = {},
                    onPreviousChapter = {},
                    onNextChapter = {},
                    onSelectSpeed = {},
                    onSelectAspect = {},
                    onZoomChange = {},
                    onSelectTrack = {},
                    onDisableSubtitles = {},
                    onLoadExternalSubtitle = {},
                    onToggleFavorite = {},
                    onToggleLock = {},
                    onToggleFullscreen = {},
                    onToggleSidebarPreference = {},
                    onDisconnectCast = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("chapter_sidebar").assertDoesNotExist()
        composeTestRule.onNodeWithTag("restore_sidebar_pill").assertIsDisplayed()
    }

    @Test
    fun addManualChapterDialogSnapshotsTimestampAndPreventsDoubleSubmission() {
        val recordedSubmissions = mutableListOf<Pair<String, Long>>()
        val currentPos = androidx.compose.runtime.mutableLongStateOf(15_000L)

        composeTestRule.setContent {
            ChapterPlayerTheme {
                ChapterSidebar(
                    chapters = emptyList(),
                    activeChapterIndex = -1,
                    hasEmbeddedChapters = false,
                    currentPositionMs = currentPos.longValue,
                    isPlaying = true,
                    isCasting = false,
                    castDeviceName = null,
                    isLandscapeLayout = false,
                    onSelectChapter = {},
                    onAddManualChapter = { title, ts -> recordedSubmissions.add(title to ts) },
                    onDeleteManualChapter = {},
                    onHideSidebar = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("add_manual_chapter_button").performClick()
        composeTestRule.waitForIdle()

        // Playback ticks forward while dialog is open; timestamp must remain locked at 15_000L
        currentPos.longValue = 22_000L
        composeTestRule.waitForIdle()

        // Rapid double-tap Save before recomposition dismisses the dialog
        composeTestRule.onNodeWithTag("confirm_add_chapter_button").performTouchInput {
            click()
            click()
        }
        composeTestRule.waitForIdle()

        assertEquals(1, recordedSubmissions.size)
        assertEquals("Bookmark 1", recordedSubmissions.first().first)
        assertEquals(15_000L, recordedSubmissions.first().second)
    }

    @Test
    @Config(sdk = [36], qualifiers = "w412dp-h915dp")
    fun playerRotateButtonLocksLandscapeOrientationAndDoesNotSnapBackToPortrait() {
        var fullscreenState = false
        composeTestRule.setContent {
            ChapterPlayerTheme {
                VideoPlayerScreen(
                    player = null,
                    state = PlaybackState(
                        currentVideo = VideoItem(uri = "content://v1", title = "Doc.mp4", durationMs = 180_000L),
                        chapters = listOf(Chapter("c1", "content://v1", "Intro", 0L)),
                        hasEmbeddedChapters = true,
                        isFullscreen = fullscreenState
                    ),
                    subtitleCues = emptyList(),
                    settings = PlayerSettings(showChapterSidebar = true),
                    isCastSdkAvailable = false,
                    onBack = {},
                    onEnterPip = {},
                    onTogglePlayPause = {},
                    onSeekTo = {},
                    onSeekBy = {},
                    onSelectChapter = {},
                    onAddManualChapter = { _, _ -> },
                    onDeleteManualChapter = {},
                    onPreviousVideo = {},
                    onNextVideo = {},
                    onPreviousChapter = {},
                    onNextChapter = {},
                    onSelectSpeed = {},
                    onSelectAspect = {},
                    onZoomChange = {},
                    onSelectTrack = {},
                    onDisableSubtitles = {},
                    onLoadExternalSubtitle = {},
                    onToggleFavorite = {},
                    onToggleLock = {},
                    onToggleFullscreen = { fullscreenState = it },
                    onToggleSidebarPreference = {},
                    onDisconnectCast = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_FULL_USER,
            composeTestRule.activity.requestedOrientation
        )

        composeTestRule.onNodeWithTag("rotate_screen_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
            composeTestRule.activity.requestedOrientation
        )
    }

    @Test
    @Config(sdk = [36], qualifiers = "w412dp-h915dp")
    fun tapTogglesControlsManuallyWithoutAutoHideAndKeepsSidebarVisibleDuringCast() {
        var playPauseClicks = 0
        var chapterClicks = 0
        val chapters = listOf(
            Chapter("c1", "content://v1", "Opening", 0L, 60_000L, false, 0),
            Chapter("c2", "content://v1", "Act 1", 60_000L, 180_000L, false, 1)
        )

        composeTestRule.setContent {
            ChapterPlayerTheme {
                VideoPlayerScreen(
                    player = null,
                    state = PlaybackState(
                        currentVideo = VideoItem(uri = "content://v1", title = "CastMovie.mkv", durationMs = 180_000L),
                        chapters = chapters,
                        hasEmbeddedChapters = true,
                        activeChapterIndex = 0,
                        activeChapterId = "c1",
                        currentPositionMs = 20_000L,
                        durationMs = 180_000L,
                        isPlaying = true,
                        castState = CastConnectionState.Connected("Living Room TV")
                    ),
                    subtitleCues = emptyList(),
                    settings = PlayerSettings(showChapterSidebar = true),
                    isCastSdkAvailable = false,
                    onBack = {},
                    onEnterPip = {},
                    onTogglePlayPause = { playPauseClicks++ },
                    onSeekTo = {},
                    onSeekBy = {},
                    onSelectChapter = { chapterClicks++ },
                    onAddManualChapter = { _, _ -> },
                    onDeleteManualChapter = {},
                    onPreviousVideo = {},
                    onNextVideo = {},
                    onPreviousChapter = {},
                    onNextChapter = {},
                    onSelectSpeed = {},
                    onSelectAspect = {},
                    onZoomChange = {},
                    onSelectTrack = {},
                    onDisableSubtitles = {},
                    onLoadExternalSubtitle = {},
                    onToggleFavorite = {},
                    onToggleLock = {},
                    onToggleFullscreen = {},
                    onToggleSidebarPreference = {},
                    onDisconnectCast = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        // Controls must NOT auto-hide after 5 seconds
        composeTestRule.mainClock.advanceTimeBy(5_000L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("video_preview_surface").assertIsDisplayed()
        composeTestRule.onNodeWithTag("play_pause_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("chapter_seek_bar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("cast_status_badge").assertIsDisplayed()
        composeTestRule.onNodeWithTag("chapter_sidebar").assertIsDisplayed()

        // Tapping Play/Pause button must NOT toggle overlay visibility
        composeTestRule.onNodeWithTag("play_pause_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, playPauseClicks)
        composeTestRule.onNodeWithTag("play_pause_button").assertIsDisplayed()

        // Tapping Chapter Sidebar must NOT toggle overlay visibility
        composeTestRule.onNodeWithTag("chapter_item_1").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, chapterClicks)
        composeTestRule.onNodeWithTag("play_pause_button").assertIsDisplayed()

        // Tap off-center on the video preview -> hides playback controls while keeping video & sidebar
        composeTestRule.onNodeWithTag("video_gesture_layer").performTouchInput {
            click(Offset(width * 0.15f, height * 0.33f))
        }
        composeTestRule.mainClock.advanceTimeBy(600L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("play_pause_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("chapter_seek_bar").assertDoesNotExist()
        composeTestRule.onNodeWithTag("video_preview_surface").assertIsDisplayed()
        composeTestRule.onNodeWithTag("chapter_sidebar").assertIsDisplayed()

        // Second tap on video preview -> shows controls again
        composeTestRule.onNodeWithTag("video_gesture_layer").performTouchInput {
            click(Offset(width * 0.15f, height * 0.33f))
        }
        composeTestRule.mainClock.advanceTimeBy(600L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("play_pause_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("chapter_seek_bar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("cast_status_badge").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [36], qualifiers = "w915dp-h412dp-land")
    fun landscapeLocalPlaybackTapTogglesControlsWithoutAutoHideAndKeepsSidebar() {
        val chapters = listOf(
            Chapter("c1", "content://v1", "Intro", 0L, 60_000L, false, 0)
        )
        composeTestRule.setContent {
            ChapterPlayerTheme {
                VideoPlayerScreen(
                    player = null,
                    state = PlaybackState(
                        currentVideo = VideoItem(uri = "content://v1", title = "Local.mp4", durationMs = 120_000L),
                        chapters = chapters,
                        hasEmbeddedChapters = true,
                        isPlaying = true
                    ),
                    subtitleCues = emptyList(),
                    settings = PlayerSettings(showChapterSidebar = true),
                    isCastSdkAvailable = false,
                    onBack = {},
                    onEnterPip = {},
                    onTogglePlayPause = {},
                    onSeekTo = {},
                    onSeekBy = {},
                    onSelectChapter = {},
                    onAddManualChapter = { _, _ -> },
                    onDeleteManualChapter = {},
                    onPreviousVideo = {},
                    onNextVideo = {},
                    onPreviousChapter = {},
                    onNextChapter = {},
                    onSelectSpeed = {},
                    onSelectAspect = {},
                    onZoomChange = {},
                    onSelectTrack = {},
                    onDisableSubtitles = {},
                    onLoadExternalSubtitle = {},
                    onToggleFavorite = {},
                    onToggleLock = {},
                    onToggleFullscreen = {},
                    onToggleSidebarPreference = {},
                    onDisconnectCast = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(5_000L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("play_pause_button").assertIsDisplayed()

        // First tap hides controls, keeps video and sidebar
        composeTestRule.onNodeWithTag("video_gesture_layer").performTouchInput {
            click(Offset(width * 0.15f, height * 0.33f))
        }
        composeTestRule.mainClock.advanceTimeBy(600L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("play_pause_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("video_preview_surface").assertIsDisplayed()
        composeTestRule.onNodeWithTag("chapter_sidebar").assertIsDisplayed()

        // Second tap shows controls again
        composeTestRule.onNodeWithTag("video_gesture_layer").performTouchInput {
            click(Offset(width * 0.15f, height * 0.33f))
        }
        composeTestRule.mainClock.advanceTimeBy(600L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("play_pause_button").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [36], qualifiers = "w915dp-h412dp-land")
    fun doubleTapSeekAndCastPreviewErrorBannerKeepSidebarAndControlsIntact() {
        var seekByTotal = 0L
        composeTestRule.setContent {
            ChapterPlayerTheme {
                VideoPlayerScreen(
                    player = null,
                    state = PlaybackState(
                        currentVideo = VideoItem(uri = "content://v1", title = "Cast.mkv", durationMs = 180_000L),
                        chapters = listOf(Chapter("c1", "content://v1", "Intro", 0L, 60_000L, false, 0)),
                        hasEmbeddedChapters = true,
                        isPlaying = true,
                        castState = CastConnectionState.Connected("Bedroom TV"),
                        previewErrorMessage = "Phone preview unavailable while casting to TV"
                    ),
                    subtitleCues = emptyList(),
                    settings = PlayerSettings(showChapterSidebar = true, gestureControlsEnabled = true, doubleTapSeekSeconds = 10),
                    isCastSdkAvailable = false,
                    onBack = {},
                    onEnterPip = {},
                    onTogglePlayPause = {},
                    onSeekTo = {},
                    onSeekBy = { seekByTotal += it },
                    onSelectChapter = {},
                    onAddManualChapter = { _, _ -> },
                    onDeleteManualChapter = {},
                    onPreviousVideo = {},
                    onNextVideo = {},
                    onPreviousChapter = {},
                    onNextChapter = {},
                    onSelectSpeed = {},
                    onSelectAspect = {},
                    onZoomChange = {},
                    onSelectTrack = {},
                    onDisableSubtitles = {},
                    onLoadExternalSubtitle = {},
                    onToggleFavorite = {},
                    onToggleLock = {},
                    onToggleFullscreen = {},
                    onToggleSidebarPreference = {},
                    onDisconnectCast = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("preview_error_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("video_preview_surface").assertIsDisplayed()
        composeTestRule.onNodeWithTag("chapter_sidebar").assertIsDisplayed()

        // Double tap on right side seeks forward without hiding controls
        composeTestRule.onNodeWithTag("video_gesture_layer").performTouchInput {
            doubleClick(Offset(width * 0.85f, height * 0.35f))
        }
        composeTestRule.mainClock.advanceTimeBy(400L)
        composeTestRule.waitForIdle()
        assertEquals(10_000L, seekByTotal)
        composeTestRule.onNodeWithTag("play_pause_button").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [36], qualifiers = "w412dp-h915dp")
    fun buttonNavigationTabsSwitchOnSingleTapAndPreserveSelectionAcrossUpdates() {
        val v1 = VideoItem(
            uri = "content://v/1",
            title = "All Film",
            folderName = "Movies",
            folderKey = "ms:external_primary:Movies",
            relativePath = "Movies",
            volumeName = "external_primary"
        )
        val v2 = VideoItem(
            uri = "content://v/2",
            title = "Recent Film",
            folderName = "Downloads",
            folderKey = "ms:external_primary:Downloads",
            relativePath = "Downloads",
            volumeName = "external_primary",
            lastPlayedAt = 5000L
        )
        val v3 = VideoItem(
            uri = "content://v/3",
            title = "Favorite Film",
            folderName = "Camera",
            folderKey = "ms:external_primary:DCIM/Camera",
            relativePath = "DCIM/Camera",
            volumeName = "external_primary",
            isFavorite = true
        )
        var allState by mutableStateOf(listOf(v1, v2, v3))

        composeTestRule.setContent {
            ChapterPlayerTheme {
                VideoLibraryScreen(
                    allVideos = allState,
                    recentVideos = listOf(v2),
                    favoriteVideos = listOf(v3),
                    discoveredFolders = com.example.ui.buildDiscoveredFolders(allState, emptyList(), emptyList()),
                    excludedFolders = emptyList(),
                    sortOption = VideoSortOption.NAME,
                    sortDirection = SortDirection.ASCENDING,
                    isScanning = false,
                    permissionStatus = MediaPermissionStatus.GRANTED,
                    libraryNotice = null,
                    isCastSdkAvailable = false,
                    isCasting = false,
                    onDismissNotice = {},
                    onRequestMediaPermission = {},
                    onOpenAppSettings = {},
                    onPickVideoUri = {},
                    onPickFolderUri = {},
                    onRefreshLibrary = {},
                    onExcludeFolder = { _, _ -> },
                    onRestoreExcludedFolder = {},
                    onRemoveSafFolder = {},
                    onSelectSortOption = {},
                    onToggleSortDirection = {},
                    onPlayVideo = { _, _ -> },
                    onToggleFavorite = {},
                    onOpenSettings = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        // Bottom NavigationBar is anchored at the bottom and Folders tab is default
        composeTestRule.onNodeWithTag("bottom_navigation_bar").assertIsDisplayed()
        val navBounds = composeTestRule.onNodeWithTag("bottom_navigation_bar").fetchSemanticsNode().boundsInRoot
        val listBounds = composeTestRule.onNodeWithTag("video_library_list").fetchSemanticsNode().boundsInRoot
        assertTrue(navBounds.top >= listBounds.bottom - 1f)
        composeTestRule.onNodeWithTag("filter_tab_folders").assertIsSelected()
        composeTestRule.onNodeWithTag("filter_tab_all").assertIsNotSelected()
        composeTestRule.onNodeWithTag("folder_row_Movies").assertIsDisplayed()

        // Single tap -> All Videos
        composeTestRule.onNodeWithTag("filter_tab_all").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("filter_tab_all").assertIsSelected()
        composeTestRule.onNodeWithTag("video_card_All Film").assertIsDisplayed()
        composeTestRule.onNodeWithTag("folder_row_Movies").assertDoesNotExist()

        // Single tap -> Recent
        composeTestRule.onNodeWithTag("filter_tab_recent").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("filter_tab_recent").assertIsSelected()
        composeTestRule.onNodeWithTag("video_card_Recent Film").assertIsDisplayed()
        composeTestRule.onNodeWithTag("video_card_All Film").assertDoesNotExist()

        // Single tap -> Favorites
        composeTestRule.onNodeWithTag("filter_tab_favorites").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("filter_tab_favorites").assertIsSelected()
        composeTestRule.onNodeWithTag("video_card_Favorite Film").assertIsDisplayed()

        // Library update during UI refresh must preserve selected tab
        allState = allState + VideoItem(
            uri = "content://v/4",
            title = "Extra Film",
            folderName = "Movies",
            folderKey = "ms:external_primary:Movies",
            relativePath = "Movies",
            volumeName = "external_primary"
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("filter_tab_favorites").assertIsSelected()
        composeTestRule.onNodeWithTag("video_card_Favorite Film").assertIsDisplayed()

        // Single tap -> back to Folders
        composeTestRule.onNodeWithTag("filter_tab_folders").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("filter_tab_folders").assertIsSelected()
        composeTestRule.onNodeWithTag("folder_row_Movies").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [36], qualifiers = "w412dp-h915dp")
    fun flatFolderNavShowsAllFoldersAndSubfoldersAndOpensVideosOnTap() {
        var playedTitle: String? = null
        var playedPlaylistTitles: List<String> = emptyList()
        val rootMovie = VideoItem(
            uri = "content://v/root",
            title = "Root Film",
            fileName = "Root Film.mp4",
            durationMs = 120_000L,
            folderName = "Movies",
            folderKey = "ms:external_primary:Movies",
            relativePath = "Movies",
            volumeName = "external_primary"
        )
        val actionMovie = VideoItem(
            uri = "content://v/action",
            title = "Action Film",
            fileName = "Action Film.mkv",
            durationMs = 240_000L,
            folderName = "Action",
            folderKey = "ms:external_primary:Movies/Action",
            relativePath = "Movies/Action",
            volumeName = "external_primary"
        )
        val downloadClip = VideoItem(
            uri = "content://v/dl",
            title = "Downloaded Clip",
            fileName = "Downloaded Clip.mp4",
            durationMs = 90_000L,
            lastPositionMs = 30_000L,
            folderName = "Downloads",
            folderKey = "ms:external_primary:Downloads",
            relativePath = "Downloads",
            volumeName = "external_primary"
        )
        val videos = listOf(rootMovie, actionMovie, downloadClip)
        val folders = com.example.ui.buildDiscoveredFolders(videos, emptyList(), emptyList())

        composeTestRule.setContent {
            ChapterPlayerTheme {
                VideoLibraryScreen(
                    allVideos = videos,
                    recentVideos = emptyList(),
                    favoriteVideos = emptyList(),
                    discoveredFolders = folders,
                    excludedFolders = emptyList(),
                    sortOption = VideoSortOption.NAME,
                    sortDirection = SortDirection.ASCENDING,
                    isScanning = false,
                    permissionStatus = MediaPermissionStatus.GRANTED,
                    libraryNotice = null,
                    isCastSdkAvailable = false,
                    isCasting = false,
                    onDismissNotice = {},
                    onRequestMediaPermission = {},
                    onOpenAppSettings = {},
                    onPickVideoUri = {},
                    onPickFolderUri = {},
                    onRefreshLibrary = {},
                    onExcludeFolder = { _, _ -> },
                    onRestoreExcludedFolder = {},
                    onRemoveSafFolder = {},
                    onSelectSortOption = {},
                    onToggleSortDirection = {},
                    onPlayVideo = { video, playlist ->
                        playedTitle = video.title
                        playedPlaylistTitles = playlist.map { it.title }
                    },
                    onToggleFavorite = {},
                    onOpenSettings = {},
                    onMarkFolderSeen = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("bottom_navigation_bar").assertIsDisplayed()

        // All folders AND nested subfolders appear in one flat alphabetical list; videos are not shown yet
        composeTestRule.onNodeWithTag("folder_row_Action").assertIsDisplayed()
        composeTestRule.onNodeWithTag("folder_row_Downloads").assertIsDisplayed()
        composeTestRule.onNodeWithTag("folder_row_Movies").assertIsDisplayed()
        composeTestRule.onNodeWithTag("video_card_Action Film").assertDoesNotExist()
        composeTestRule.onNodeWithTag("video_card_Downloaded Clip").assertDoesNotExist()
        composeTestRule.onNodeWithTag("video_card_Root Film").assertDoesNotExist()

        val actionTop = composeTestRule.onNodeWithTag("folder_row_Action").fetchSemanticsNode().boundsInRoot.top
        val downloadsTop = composeTestRule.onNodeWithTag("folder_row_Downloads").fetchSemanticsNode().boundsInRoot.top
        val moviesTop = composeTestRule.onNodeWithTag("folder_row_Movies").fetchSemanticsNode().boundsInRoot.top
        assertTrue(actionTop < downloadsTop)
        assertTrue(downloadsTop < moviesTop)

        // Folder rows show simple consistent Material folder icons with NO video thumbnails
        composeTestRule.onNodeWithContentDescription("Action folder", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Downloads folder", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Movies folder", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onAllNodesWithContentDescription("Movies folder preview", useUnmergedTree = true).assertCountEquals(0)
        composeTestRule.onAllNodesWithContentDescription("Action folder preview", useUnmergedTree = true).assertCountEquals(0)

        // Tap nested subfolder Action -> displays Action Film while bottom bar remains visible
        composeTestRule.onNodeWithTag("folder_row_Action").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("bottom_navigation_bar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("opened_folder_header").assertIsDisplayed()
        composeTestRule.onNodeWithTag("video_card_Action Film").assertIsDisplayed()
        composeTestRule.onNodeWithTag("video_card_Root Film").assertDoesNotExist()
        composeTestRule.onNodeWithTag("folder_row_Action").assertDoesNotExist()

        // Tap video inside opened folder -> starts playback immediately
        composeTestRule.onNodeWithTag("video_card_Action Film").performClick()
        assertEquals("Action Film", playedTitle)
        assertEquals(listOf("Action Film"), playedPlaylistTitles)

        // Tap back button in header -> returns to flat folder list
        composeTestRule.onNodeWithTag("folder_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("opened_folder_header").assertDoesNotExist()
        composeTestRule.onNodeWithTag("folder_row_Action").assertIsDisplayed()
        composeTestRule.onNodeWithTag("folder_row_Downloads").assertIsDisplayed()
        composeTestRule.onNodeWithTag("folder_row_Movies").assertIsDisplayed()

        // Tap Movies -> opens Movies showing Root Film; system Back returns to flat folder list
        composeTestRule.onNodeWithTag("folder_row_Movies").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("video_card_Root Film").assertIsDisplayed()
        composeTestRule.runOnUiThread {
            composeTestRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("opened_folder_header").assertDoesNotExist()
        composeTestRule.onNodeWithTag("folder_row_Action").assertIsDisplayed()
        composeTestRule.onNodeWithTag("folder_row_Movies").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [36], qualifiers = "w412dp-h915dp")
    fun folderNewIndicatorShowsOnlyForNewVideosAndClearsWhenFolderOpened() {
        var videosState by mutableStateOf(
            listOf(
                VideoItem(
                    uri = "content://v/1",
                    title = "Fresh Release",
                    folderName = "Movies",
                    folderKey = "ms:external_primary:Movies",
                    relativePath = "Movies",
                    volumeName = "external_primary",
                    isNew = true
                ),
                VideoItem(
                    uri = "content://v/2",
                    title = "Old Clip",
                    folderName = "Downloads",
                    folderKey = "ms:external_primary:Downloads",
                    relativePath = "Downloads",
                    volumeName = "external_primary",
                    isNew = false
                )
            )
        )

        composeTestRule.setContent {
            ChapterPlayerTheme {
                VideoLibraryScreen(
                    allVideos = videosState,
                    recentVideos = emptyList(),
                    favoriteVideos = emptyList(),
                    discoveredFolders = com.example.ui.buildDiscoveredFolders(videosState, emptyList(), emptyList()),
                    excludedFolders = emptyList(),
                    sortOption = VideoSortOption.NAME,
                    sortDirection = SortDirection.ASCENDING,
                    isScanning = false,
                    permissionStatus = MediaPermissionStatus.GRANTED,
                    libraryNotice = null,
                    isCastSdkAvailable = false,
                    isCasting = false,
                    onDismissNotice = {},
                    onRequestMediaPermission = {},
                    onOpenAppSettings = {},
                    onPickVideoUri = {},
                    onPickFolderUri = {},
                    onRefreshLibrary = {},
                    onExcludeFolder = { _, _ -> },
                    onRestoreExcludedFolder = {},
                    onRemoveSafFolder = {},
                    onSelectSortOption = {},
                    onToggleSortDirection = {},
                    onPlayVideo = { _, _ -> },
                    onToggleFavorite = {},
                    onOpenSettings = {},
                    onMarkFolderSeen = { seenKey ->
                        videosState = videosState.map {
                            if (it.folderKey == seenKey) it.copy(isNew = false) else it
                        }
                    }
                )
            }
        }

        composeTestRule.waitForIdle()
        // Only Movies has a new video dot
        composeTestRule.onNodeWithTag("folder_new_indicator_Movies", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("folder_new_indicator_Downloads", useUnmergedTree = true).assertDoesNotExist()

        // Tapping Movies opens its videos and clears its NEW dot; navigating back keeps it cleared
        composeTestRule.onNodeWithTag("folder_row_Movies").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("video_card_Fresh Release").assertIsDisplayed()
        composeTestRule.onNodeWithTag("folder_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("folder_new_indicator_Movies", useUnmergedTree = true).assertDoesNotExist()
        composeTestRule.onNodeWithTag("folder_new_indicator_Downloads", useUnmergedTree = true).assertDoesNotExist()

        // Newly added video to Downloads lights up ONLY Downloads' indicator
        videosState = videosState + VideoItem(
            uri = "content://v/3",
            title = "New Download",
            folderName = "Downloads",
            folderKey = "ms:external_primary:Downloads",
            relativePath = "Downloads",
            volumeName = "external_primary",
            isNew = true
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("folder_new_indicator_Downloads", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("folder_new_indicator_Movies", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    @Config(sdk = [36], qualifiers = "w411dp-h891dp-port")
    fun playerToolbarMoreMenuExposesRemovedOptionsAndDetails() {
        composeTestRule.setContent {
            ChapterPlayerTheme {
                VideoPlayerScreen(
                    player = null,
                    state = PlaybackState(
                        currentVideo = VideoItem(uri = "content://v1", title = "Demo.mp4", durationMs = 120_000L),
                        videoInfo = VideoMetadataInfo(title = "Demo.mp4", durationMs = 120_000L, width = 1920, height = 1080),
                        isPlaying = true
                    ),
                    subtitleCues = emptyList(),
                    settings = PlayerSettings(showChapterSidebar = true),
                    isCastSdkAvailable = false,
                    onBack = {},
                    onEnterPip = {},
                    onTogglePlayPause = {},
                    onSeekTo = {},
                    onSeekBy = {},
                    onSelectChapter = {},
                    onAddManualChapter = { _, _ -> },
                    onDeleteManualChapter = {},
                    onPreviousVideo = {},
                    onNextVideo = {},
                    onPreviousChapter = {},
                    onNextChapter = {},
                    onSelectSpeed = {},
                    onSelectAspect = {},
                    onZoomChange = {},
                    onSelectTrack = {},
                    onDisableSubtitles = {},
                    onLoadExternalSubtitle = {},
                    onToggleFavorite = {},
                    onToggleLock = {},
                    onToggleFullscreen = {},
                    onToggleSidebarPreference = {},
                    onDisconnectCast = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("player_favorite_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_pip_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_more_menu_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_info_button").assertDoesNotExist()

        composeTestRule.onNodeWithTag("player_more_menu_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("menu_speed_item").assertIsDisplayed()
        composeTestRule.onNodeWithTag("menu_audio_item").assertIsDisplayed()
        composeTestRule.onNodeWithTag("menu_subtitles_item").assertIsDisplayed()
        composeTestRule.onNodeWithTag("menu_aspect_item").assertIsDisplayed()
        composeTestRule.onNodeWithTag("menu_details_item").assertIsDisplayed()

        composeTestRule.onNodeWithTag("menu_details_item").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Video Information").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [36], qualifiers = "w411dp-h891dp-port")
    fun portraitPanelDividerDragsSmoothlyInCorrectDirection() {
        var persistedRatio = 0.50f
        composeTestRule.setContent {
            ChapterPlayerTheme {
                VideoPlayerScreen(
                    player = null,
                    state = PlaybackState(
                        currentVideo = VideoItem(uri = "content://v1", title = "Demo.mp4", durationMs = 120_000L),
                        chapters = listOf(Chapter("c1", "content://v1", "Chapter 1", 0L, 60_000L, false, 0)),
                        hasEmbeddedChapters = true,
                        isPlaying = true
                    ),
                    subtitleCues = emptyList(),
                    settings = PlayerSettings(showChapterSidebar = true, chapterPanelHeightRatio = 0.50f),
                    isCastSdkAvailable = false,
                    onBack = {},
                    onEnterPip = {},
                    onTogglePlayPause = {},
                    onSeekTo = {},
                    onSeekBy = {},
                    onSelectChapter = {},
                    onAddManualChapter = { _, _ -> },
                    onDeleteManualChapter = {},
                    onPreviousVideo = {},
                    onNextVideo = {},
                    onPreviousChapter = {},
                    onNextChapter = {},
                    onSelectSpeed = {},
                    onSelectAspect = {},
                    onZoomChange = {},
                    onSelectTrack = {},
                    onDisableSubtitles = {},
                    onLoadExternalSubtitle = {},
                    onToggleFavorite = {},
                    onToggleLock = {},
                    onToggleFullscreen = {},
                    onToggleSidebarPreference = {},
                    onDisconnectCast = {},
                    onUpdatePanelHeightRatio = { persistedRatio = it }
                )
            }
        }

        composeTestRule.waitForIdle()
        val initialSidebarHeight = composeTestRule.onNodeWithTag("chapter_sidebar").fetchSemanticsNode().size.height

        // Dragging UP should enlarge the bottom chapter panel
        composeTestRule.onNodeWithTag("panel_resize_divider").performTouchInput {
            down(center)
            repeat(5) { moveBy(Offset(0f, -25f)) }
            up()
        }
        composeTestRule.waitForIdle()
        val enlargedSidebarHeight = composeTestRule.onNodeWithTag("chapter_sidebar").fetchSemanticsNode().size.height
        assertTrue("Expected persisted ratio > 0.50f, was $persistedRatio", persistedRatio > 0.50f)
        assertTrue("Expected enlarged sidebar height ($enlargedSidebarHeight) > initial ($initialSidebarHeight)", enlargedSidebarHeight > initialSidebarHeight)

        // Dragging DOWN should shrink the bottom chapter panel
        composeTestRule.onNodeWithTag("panel_resize_divider").performTouchInput {
            down(center)
            repeat(8) { moveBy(Offset(0f, 30f)) }
            up()
        }
        composeTestRule.waitForIdle()
        val shrunkSidebarHeight = composeTestRule.onNodeWithTag("chapter_sidebar").fetchSemanticsNode().size.height
        assertTrue("Expected shrunk sidebar height ($shrunkSidebarHeight) < enlarged ($enlargedSidebarHeight)", shrunkSidebarHeight < enlargedSidebarHeight)
        assertTrue("Expected persisted ratio < 0.50f, was $persistedRatio", persistedRatio < 0.50f)
        composeTestRule.onNodeWithTag("play_pause_button").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [36], qualifiers = "w915dp-h412dp-land")
    fun landscapeSidebarDividerDragsSmoothlyInCorrectDirection() {
        var persistedRatio = 0.34f
        composeTestRule.setContent {
            ChapterPlayerTheme {
                VideoPlayerScreen(
                    player = null,
                    state = PlaybackState(
                        currentVideo = VideoItem(uri = "content://v1", title = "Demo.mp4", durationMs = 120_000L),
                        chapters = listOf(Chapter("c1", "content://v1", "Chapter 1", 0L, 60_000L, false, 0)),
                        hasEmbeddedChapters = true,
                        isPlaying = true
                    ),
                    subtitleCues = emptyList(),
                    settings = PlayerSettings(showChapterSidebar = true, chapterSidebarWidthRatio = 0.34f),
                    isCastSdkAvailable = false,
                    onBack = {},
                    onEnterPip = {},
                    onTogglePlayPause = {},
                    onSeekTo = {},
                    onSeekBy = {},
                    onSelectChapter = {},
                    onAddManualChapter = { _, _ -> },
                    onDeleteManualChapter = {},
                    onPreviousVideo = {},
                    onNextVideo = {},
                    onPreviousChapter = {},
                    onNextChapter = {},
                    onSelectSpeed = {},
                    onSelectAspect = {},
                    onZoomChange = {},
                    onSelectTrack = {},
                    onDisableSubtitles = {},
                    onLoadExternalSubtitle = {},
                    onToggleFavorite = {},
                    onToggleLock = {},
                    onToggleFullscreen = {},
                    onToggleSidebarPreference = {},
                    onDisconnectCast = {},
                    onUpdateSidebarWidthRatio = { persistedRatio = it }
                )
            }
        }

        composeTestRule.waitForIdle()
        val initialSidebarWidth = composeTestRule.onNodeWithTag("chapter_sidebar").fetchSemanticsNode().size.width

        // Dragging LEFT should enlarge the right chapter sidebar
        composeTestRule.onNodeWithTag("sidebar_resize_divider").performTouchInput {
            down(center)
            repeat(5) { moveBy(Offset(-25f, 0f)) }
            up()
        }
        composeTestRule.waitForIdle()
        val enlargedSidebarWidth = composeTestRule.onNodeWithTag("chapter_sidebar").fetchSemanticsNode().size.width
        assertTrue("Expected persisted ratio > 0.34f, was $persistedRatio", persistedRatio > 0.34f)
        assertTrue("Expected enlarged sidebar width ($enlargedSidebarWidth) > initial ($initialSidebarWidth)", enlargedSidebarWidth > initialSidebarWidth)
    }
}
