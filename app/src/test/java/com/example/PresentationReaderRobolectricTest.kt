package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ApplicationProvider
import com.example.cast.LocalCastMediaServer
import com.example.model.CastConnectionState
import com.example.model.ExternalDisplayState
import com.example.model.MediaPermissionStatus
import com.example.model.PlayerSettings
import com.example.model.PresentationDocumentInfo
import com.example.model.PresentationFormat
import com.example.model.PresentationItem
import com.example.model.PresentationReaderState
import com.example.model.SlideFitMode
import com.example.model.SlideInfo
import com.example.model.SortDirection
import com.example.model.VideoItem
import com.example.model.VideoSortOption
import com.example.ui.buildDiscoveredFolders
import com.example.ui.screens.PresentationReaderScreen
import com.example.ui.screens.VideoLibraryScreen
import com.example.ui.theme.ChapterPlayerTheme
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PresentationReaderRobolectricTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    @Config(sdk = [36], qualifiers = "w412dp-h915dp")
    fun fiveTabNavigationDisplaysPresentationsSearchSortAndContinueReading() {
        var openedPresentation: PresentationItem? = null
        var selectedSortOption: VideoSortOption? = null

        val deck1 = PresentationItem(
            uri = "content://media/external/file/101",
            title = "Quarterly Roadmap",
            fileName = "Quarterly Roadmap.pptx",
            format = PresentationFormat.PPTX,
            slideCount = 12,
            lastViewedSlideIndex = 3,
            lastOpenedAt = 1_700_000_900_000L,
            sizeBytes = 2_400_000L,
            lastModifiedMs = 1_700_000_000_000L,
            folderName = "Presentations",
            folderKey = "ms:external_primary:Documents/Presentations",
            isFavorite = true
        )
        val deck2 = PresentationItem(
            uri = "content://media/external/file/102",
            title = "Legacy Budget Deck",
            fileName = "Legacy Budget Deck.ppt",
            format = PresentationFormat.PPT,
            slideCount = 6,
            lastViewedSlideIndex = 0,
            lastOpenedAt = 0L,
            sizeBytes = 900_000L,
            lastModifiedMs = 1_699_000_000_000L,
            folderName = "Finance",
            folderKey = "ms:external_primary:Documents/Finance"
        )

        composeTestRule.setContent {
            ChapterPlayerTheme {
                VideoLibraryScreen(
                    allVideos = emptyList(),
                    recentVideos = emptyList(),
                    favoriteVideos = emptyList(),
                    discoveredFolders = buildDiscoveredFolders(
                        videos = emptyList(),
                        safFolders = emptyList(),
                        excluded = emptyList(),
                        presentations = listOf(deck1, deck2)
                    ),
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
                    allPresentations = listOf(deck1, deck2),
                    recentPresentations = listOf(deck1),
                    favoritePresentations = listOf(deck1),
                    presentationSortOption = VideoSortOption.NAME,
                    presentationSortDirection = SortDirection.ASCENDING,
                    onSelectPresentationSortOption = { selectedSortOption = it },
                    onOpenPresentation = { item, _ -> openedPresentation = item }
                )
            }
        }

        composeTestRule.waitForIdle()
        // All 5 bottom nav destinations exist and Folders is selected by default
        composeTestRule.onNodeWithTag("filter_tab_folders").assertIsSelected()
        composeTestRule.onNodeWithTag("filter_tab_all").assertIsNotSelected()
        composeTestRule.onNodeWithTag("filter_tab_presentations").assertIsDisplayed()
        composeTestRule.onNodeWithTag("filter_tab_recent").assertIsDisplayed()
        composeTestRule.onNodeWithTag("filter_tab_favorites").assertIsDisplayed()

        // Navigate to Presentations tab
        composeTestRule.onNodeWithTag("filter_tab_presentations").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("filter_tab_presentations").assertIsSelected()
        composeTestRule.onNodeWithTag("continue_reading_card").assertIsDisplayed()
        composeTestRule.onNodeWithText("Resume at Slide 4 of 12").assertIsDisplayed()
        composeTestRule.onNodeWithTag("presentation_card_Quarterly Roadmap").assertIsDisplayed()
        composeTestRule.onNodeWithTag("presentation_card_Legacy Budget Deck").assertIsDisplayed()
        composeTestRule.onNodeWithText("PPTX").assertIsDisplayed()
        composeTestRule.onNodeWithText("12 slides").assertIsDisplayed()
        composeTestRule.onNodeWithText("Slide 4/12").assertIsDisplayed()

        // Sort menu triggers presentation sort option callback
        composeTestRule.onNodeWithTag("sort_selector_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("sort_option_size").performClick()
        composeTestRule.waitForIdle()
        assertEquals(VideoSortOption.SIZE, selectedSortOption)

        // Search filters presentation rows
        composeTestRule.onNodeWithTag("library_search_input").performTextInput("Legacy")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("presentation_card_Legacy Budget Deck").assertIsDisplayed()
        composeTestRule.onNodeWithTag("presentation_card_Quarterly Roadmap").assertDoesNotExist()

        // Tapping deck row opens presentation reader
        composeTestRule.onNodeWithTag("presentation_card_Legacy Budget Deck").performClick()
        composeTestRule.waitForIdle()
        assertEquals("content://media/external/file/102", openedPresentation?.uri)
    }

    @Test
    @Config(sdk = [36], qualifiers = "w412dp-h915dp")
    fun mixedFolderDisplaysMaterialFolderIconAndSeparatesVideosFromDecksOnOpen() {
        var playedVideoUri: String? = null
        var openedDeckUri: String? = null

        val folderKey = "ms:external_primary:Documents/Work"
        val video = VideoItem(
            uri = "content://media/external/video/media/11",
            title = "Workshop Recording",
            fileName = "Workshop Recording.mp4",
            durationMs = 300_000L,
            sizeBytes = 50_000_000L,
            folderName = "Work",
            folderKey = folderKey,
            relativePath = "Documents/Work",
            volumeName = "external_primary"
        )
        val deck = PresentationItem(
            uri = "content://media/external/file/12",
            title = "Workshop Slides",
            fileName = "Workshop Slides.pptx",
            format = PresentationFormat.PPTX,
            slideCount = 8,
            sizeBytes = 3_200_000L,
            folderName = "Work",
            folderKey = folderKey,
            relativePath = "Documents/Work",
            volumeName = "external_primary"
        )

        val folders = buildDiscoveredFolders(
            videos = listOf(video),
            safFolders = emptyList(),
            excluded = emptyList(),
            presentations = listOf(deck)
        )

        composeTestRule.setContent {
            ChapterPlayerTheme {
                VideoLibraryScreen(
                    allVideos = listOf(video),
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
                    onPlayVideo = { item, _ -> playedVideoUri = item.uri },
                    onToggleFavorite = {},
                    onOpenSettings = {},
                    allPresentations = listOf(deck),
                    onOpenPresentation = { item, _ -> openedDeckUri = item.uri }
                )
            }
        }

        composeTestRule.waitForIdle()
        // Folder retains simple Material folder icon (contentDescription = "Work folder") and combined counts
        composeTestRule.onNodeWithTag("folder_row_Work").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Work folder").assertIsDisplayed()
        composeTestRule.onNodeWithText("1 video • 1 deck", substring = true).assertIsDisplayed()

        // Tap folder -> reveals distinct VIDEOS (1) and PRESENTATIONS (1) sections
        composeTestRule.onNodeWithTag("folder_row_Work").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("opened_folder_header").assertIsDisplayed()
        composeTestRule.onNodeWithText("VIDEOS (1)").assertIsDisplayed()
        composeTestRule.onNodeWithText("PRESENTATIONS (1)").assertIsDisplayed()

        composeTestRule.onNodeWithTag("video_card_Workshop Recording").performClick()
        assertEquals(video.uri, playedVideoUri)

        composeTestRule.onNodeWithTag("presentation_card_Workshop Slides").performClick()
        assertEquals(deck.uri, openedDeckUri)
    }

    @Test
    @Config(sdk = [36], qualifiers = "w412dp-h915dp")
    fun portraitPresentationReaderDisplaysPersistentThumbnailsNotesControlsAndResizesSmoothly() {
        var selectedSlide: Int? = null
        var updatedPanelHeightRatio: Float? = null
        var notesToggledCount = 0
        val slides = listOf(
            SlideInfo(index = 0, title = "Cover", notes = "Opening remarks"),
            SlideInfo(index = 1, title = "Agenda", notes = "Walk through milestones"),
            SlideInfo(index = 2, title = "Q4 Goals", notes = "Highlight retention target")
        )
        val deck = PresentationItem(
            uri = "content://media/external/file/200",
            title = "Keynote Deck",
            fileName = "Keynote Deck.pptx",
            format = PresentationFormat.PPTX,
            slideCount = slides.size
        )
        val sampleBitmap = createTestSlideBitmap()

        composeTestRule.setContent {
            ChapterPlayerTheme {
                PresentationReaderScreen(
                    state = PresentationReaderState(
                        currentPresentation = deck,
                        documentInfo = PresentationDocumentInfo(
                            slideCount = slides.size,
                            slideWidthPt = 960f,
                            slideHeightPt = 540f,
                            slides = slides,
                            engineName = "Sillon Presentation Engine (@aiden0z + Canvas)"
                        ),
                        slides = slides,
                        currentSlideIndex = 0,
                        showSpeakerNotes = notesToggledCount % 2 == 1
                    ),
                    activeSlideBitmap = sampleBitmap,
                    settings = PlayerSettings(
                        showPresentationSidebar = true,
                        presentationPanelHeightRatio = 0.34f
                    ),
                    isCastSdkAvailable = false,
                    loadThumbnail = { sampleBitmap },
                    onBack = {},
                    onSelectSlide = { selectedSlide = it },
                    onPreviousSlide = {},
                    onNextSlide = {},
                    onToggleSlideshow = {},
                    onToggleSpeakerNotes = { notesToggledCount++ },
                    onToggleFavorite = {},
                    onToggleLock = {},
                    onToggleFullscreen = {},
                    onToggleSidebarPreference = {},
                    onSelectFitMode = {},
                    onZoomChange = {},
                    onSubmitPassword = {},
                    onDisconnectCast = {},
                    onUpdatePanelHeightRatio = { updatedPanelHeightRatio = it }
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("portrait_presentation_column").assertIsDisplayed()
        composeTestRule.onNodeWithTag("active_slide_image").assertIsDisplayed()
        composeTestRule.onNodeWithTag("panel_resize_divider").assertIsDisplayed()
        composeTestRule.onNodeWithTag("slide_thumbnail_sidebar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("slide_number_indicator").assertIsDisplayed()

        val initialSidebarBounds = composeTestRule.onNodeWithTag("slide_thumbnail_sidebar")
            .fetchSemanticsNode().boundsInRoot

        // Drag portrait horizontal divider upwards to enlarge the bottom thumbnail panel
        composeTestRule.onNodeWithTag("panel_resize_divider").performTouchInput {
            swipeUp(startY = centerY, endY = centerY - 180f)
        }
        composeTestRule.waitForIdle()
        assertTrue("Expected updated panel height ratio callback", updatedPanelHeightRatio != null)
        assertTrue("Expected dragging divider not to accidentally select a slide", selectedSlide == null)
        val resizedSidebarBounds = composeTestRule.onNodeWithTag("slide_thumbnail_sidebar")
            .fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Portrait thumbnail panel height should grow after upward drag (before=${initialSidebarBounds.height}, after=${resizedSidebarBounds.height})",
            resizedSidebarBounds.height > initialSidebarBounds.height
        )

        // Tap thumbnail 3 -> jumps immediately without closing sidebar
        composeTestRule.onNodeWithTag("slide_thumb_item_2").performClick()
        assertEquals(2, selectedSlide)

        // Toggle speaker notes button triggers callback
        composeTestRule.onNodeWithTag("presentation_notes_button").performClick()
        assertEquals(1, notesToggledCount)

        // Controls do NOT auto-hide; tap hides controls, second tap restores them
        composeTestRule.mainClock.advanceTimeBy(5_000L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("next_slide_button").assertIsDisplayed()

        composeTestRule.onNodeWithTag("presentation_gesture_layer").performTouchInput {
            click(Offset(width * 0.2f, height * 0.25f))
        }
        composeTestRule.mainClock.advanceTimeBy(500L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("next_slide_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("slide_thumbnail_sidebar").assertIsDisplayed()

        composeTestRule.onNodeWithTag("presentation_gesture_layer").performTouchInput {
            click(Offset(width * 0.2f, height * 0.25f))
        }
        composeTestRule.mainClock.advanceTimeBy(500L)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("next_slide_button").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [36], qualifiers = "w915dp-h412dp-land")
    fun landscapePresentationReaderSupportsHorizontalSidebarDragAndCastProjectionStatus() {
        var updatedWidthRatio: Float? = null
        val slides = listOf(
            SlideInfo(index = 0, title = "Intro"),
            SlideInfo(index = 1, title = "Demo", notes = "Phone-only speaker cue")
        )
        val deck = PresentationItem(
            uri = "content://media/external/file/201",
            title = "Board Update",
            fileName = "Board Update.pptx",
            format = PresentationFormat.PPTX,
            slideCount = slides.size
        )
        val sampleBitmap = createTestSlideBitmap()

        composeTestRule.setContent {
            ChapterPlayerTheme {
                PresentationReaderScreen(
                    state = PresentationReaderState(
                        currentPresentation = deck,
                        documentInfo = PresentationDocumentInfo(
                            slideCount = slides.size,
                            slideWidthPt = 960f,
                            slideHeightPt = 540f,
                            slides = slides,
                            engineName = "Sillon Presentation Engine (@aiden0z + Canvas)"
                        ),
                        slides = slides,
                        currentSlideIndex = 1,
                        showSpeakerNotes = true,
                        castState = CastConnectionState.Connected("Conference TV"),
                        externalDisplayState = ExternalDisplayState(isConnected = false)
                    ),
                    activeSlideBitmap = sampleBitmap,
                    settings = PlayerSettings(
                        showPresentationSidebar = true,
                        presentationSidebarWidthRatio = 0.30f
                    ),
                    isCastSdkAvailable = false,
                    loadThumbnail = { sampleBitmap },
                    onBack = {},
                    onSelectSlide = {},
                    onPreviousSlide = {},
                    onNextSlide = {},
                    onToggleSlideshow = {},
                    onToggleSpeakerNotes = {},
                    onToggleFavorite = {},
                    onToggleLock = {},
                    onToggleFullscreen = {},
                    onToggleSidebarPreference = {},
                    onSelectFitMode = {},
                    onZoomChange = {},
                    onSubmitPassword = {},
                    onDisconnectCast = {},
                    onUpdateSidebarWidthRatio = { updatedWidthRatio = it }
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("landscape_presentation_row").assertIsDisplayed()
        composeTestRule.onNodeWithTag("sidebar_resize_divider").assertIsDisplayed()
        composeTestRule.onNodeWithTag("slide_thumbnail_sidebar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("speaker_notes_panel").assertIsDisplayed()
        composeTestRule.onNodeWithText("Phone-only speaker cue").assertIsDisplayed()
        composeTestRule.onNodeWithTag("presentation_tv_status_badge").assertIsDisplayed()
        composeTestRule.onNodeWithText("Casting slide to Conference TV (TV shows slide only)")
            .assertIsDisplayed()

        val beforeBounds = composeTestRule.onNodeWithTag("slide_thumbnail_sidebar")
            .fetchSemanticsNode().boundsInRoot

        // Drag vertical divider leftwards to widen the right-hand slide sidebar
        composeTestRule.onNodeWithTag("sidebar_resize_divider").performTouchInput {
            swipeLeft(startX = centerX, endX = centerX - 180f)
        }
        composeTestRule.waitForIdle()
        assertTrue("Expected landscape width ratio callback", updatedWidthRatio != null)
        val afterWidenBounds = composeTestRule.onNodeWithTag("slide_thumbnail_sidebar")
            .fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Landscape sidebar width should expand after dragging left",
            afterWidenBounds.width > beforeBounds.width
        )

        // Drag back rightwards shrinks it again
        composeTestRule.onNodeWithTag("sidebar_resize_divider").performTouchInput {
            swipeRight(startX = centerX, endX = centerX + 120f)
        }
        composeTestRule.waitForIdle()
        val afterShrinkBounds = composeTestRule.onNodeWithTag("slide_thumbnail_sidebar")
            .fetchSemanticsNode().boundsInRoot
        assertTrue(afterShrinkBounds.width < afterWidenBounds.width)
    }

    @Test
    fun localCastMediaServerConfinesSlideHostingAndServesPngHeaders() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val server = LocalCastMediaServer(context)
        try {
            // Outside cacheDir/cast_slides must ALWAYS be rejected to prevent arbitrary file exposure
            val outsideFile = File(context.cacheDir, "secret_outside.png").apply {
                writeBytes(byteArrayOf(1, 2, 3, 4))
            }
            assertNull(server.hostSlideImage(outsideFile))
            outsideFile.delete()

            val slideDir = File(context.cacheDir, "cast_slides").apply { mkdirs() }
            val slideFile = File(slideDir, "test_slide.png")
            val pngBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3)
            slideFile.writeBytes(pngBytes)

            val port = server.start()
            assertTrue(port > 0)

            // Unknown slide token returns HTTP 404 cleanly
            val missingConn = (URL("http://127.0.0.1:$port/slides/missing-token.png")
                .openConnection() as HttpURLConnection).apply {
                connectTimeout = 2000
                readTimeout = 2000
            }
            assertEquals(404, missingConn.responseCode)
            missingConn.disconnect()

            // When a site-local LAN IPv4 is present on the test environment, verify full /slides PNG delivery
            val hostedUrl = server.hostSlideImage(slideFile)
            if (hostedUrl != null) {
                assertTrue(hostedUrl.contains("/slides/"))
                val tokenPath = hostedUrl.substringAfter(":$port")
                val okConn = (URL("http://127.0.0.1:$port$tokenPath")
                    .openConnection() as HttpURLConnection).apply {
                    connectTimeout = 2000
                    readTimeout = 2000
                }
                assertEquals(200, okConn.responseCode)
                assertEquals("image/png", okConn.getHeaderField("Content-Type"))
                val cacheHeader = okConn.getHeaderField("Cache-Control").orEmpty()
                assertTrue("Expected no-store header, got $cacheHeader", cacheHeader.contains("no-store"))
                val body = okConn.inputStream.use { it.readBytes() }
                assertArrayEquals(pngBytes, body)
                okConn.disconnect()
            }

            slideFile.delete()
        } finally {
            server.stop()
        }
    }

    private fun createTestSlideBitmap(): Bitmap {
        return Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888).apply {
            val canvas = Canvas(this)
            canvas.drawColor(Color.rgb(16, 24, 40))
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.CYAN }
            canvas.drawRect(40f, 40f, 600f, 120f, paint)
        }
    }
}
