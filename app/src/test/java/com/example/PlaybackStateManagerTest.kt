package com.example

import com.example.model.Chapter
import com.example.model.VideoItem
import com.example.playback.PlaybackStateManager
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackStateManagerTest {

    @Test
    fun activeChapterUpdatesAutomaticallyWithPosition() {
        val manager = PlaybackStateManager()
        val chapters = listOf(
            Chapter("c0", "uri", "Opening", 0L, 10_000L, false, 0),
            Chapter("c1", "uri", "Act 1", 10_000L, 45_000L, false, 1),
            Chapter("c2", "uri", "Climax", 45_000L, 90_000L, false, 2)
        )
        manager.setVideoAndPlaylist(VideoItem("uri", "Movie.mkv", durationMs = 90_000L), emptyList())
        manager.updateChapters(chapters, hasEmbeddedChapters = true)

        manager.updatePosition(0L, 90_000L)
        assertEquals(0, manager.state.value.activeChapterIndex)
        assertEquals("c0", manager.state.value.activeChapterId)

        manager.updatePosition(25_000L, 90_000L)
        assertEquals(1, manager.state.value.activeChapterIndex)
        assertEquals("c1", manager.state.value.activeChapterId)

        manager.updatePosition(45_000L, 90_000L)
        assertEquals(2, manager.state.value.activeChapterIndex)
        assertEquals("c2", manager.state.value.activeChapterId)
    }
}
