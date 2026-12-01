package com.example

import android.content.Context
import android.os.Looper
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.cast.CastManager
import com.example.cast.RemotePlaybackSnapshot
import com.example.chapter.ChapterExtractor
import com.example.chapter.ChapterRepository
import com.example.data.local.AppDatabase
import com.example.data.local.SettingsDataStore
import com.example.data.repository.VideoRepository
import com.example.display.ExternalDisplayManager
import com.example.model.CastConnectionState
import com.example.model.Chapter
import com.example.model.VideoItem
import com.example.playback.PlaybackManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CastPreviewSyncTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var fakeCastManager: FakeCastManager
    private lateinit var createdPreviewPlayers: MutableList<FakePreviewPlayer>
    private lateinit var playbackManager: PlaybackManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        fakeCastManager = FakeCastManager(context)
        createdPreviewPlayers = mutableListOf()

        val extractor = ChapterExtractor(context)
        val videoRepo = VideoRepository(
            context = context,
            videoRecordDao = db.videoRecordDao(),
            watchedFolderDao = db.watchedFolderDao(),
            excludedFolderDao = db.excludedFolderDao(),
            chapterExtractor = extractor
        )
        val chapterRepo = ChapterRepository(
            chapterExtractor = extractor,
            manualChapterDao = db.manualChapterDao(),
            videoRecordDao = db.videoRecordDao()
        )
        playbackManager = PlaybackManager(
            context = context,
            videoRepository = videoRepo,
            chapterRepository = chapterRepo,
            settingsDataStore = SettingsDataStore(context),
            castManager = fakeCastManager,
            externalDisplayManager = ExternalDisplayManager(context),
            previewPlayerFactory = {
                FakePreviewPlayer().also { createdPreviewPlayers.add(it) }
            }
        )
    }

    @After
    fun tearDown() {
        playbackManager.disconnect()
        db.close()
    }

    @Test
    fun castConnectionStartsMutedLocalPreviewAtCurrentPositionAndSyncsWithTv() {
        val video = VideoItem(uri = "content://movie.mkv", title = "Movie.mkv", durationMs = 300_000L)
        val chapters = listOf(
            Chapter("c1", video.uri, "Intro", 0L, 60_000L, false, 0),
            Chapter("c2", video.uri, "Act One", 60_000L, 180_000L, false, 1),
            Chapter("c3", video.uri, "Finale", 180_000L, 300_000L, false, 2)
        )
        playbackManager.stateManager.setVideoAndPlaylist(video, listOf(video))
        playbackManager.stateManager.updateChapters(chapters, hasEmbeddedChapters = true)
        playbackManager.stateManager.updatePosition(42_000L, 300_000L)
        playbackManager.stateManager.updatePlaybackStatus(isPlaying = true, isBuffering = false, isEnded = false)

        // Simulate Cast session connected
        fakeCastManager.simulateConnected("Living Room TV")

        assertTrue(playbackManager.playbackState.value.isCasting)
        assertEquals(1, createdPreviewPlayers.size)
        val preview = createdPreviewPlayers.single()

        // Preview player is exposed on playerFlow, muted, audio track disabled, and at 42s
        assertEquals(preview, playbackManager.playerFlow.value)
        assertEquals(0f, preview.volume, 0.0001f)
        assertTrue(preview.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_AUDIO))
        assertEquals(42_000L, preview.currentPosition)
        assertTrue(preview.playWhenReady)
        assertEquals(42_000L, fakeCastManager.lastLoadedPositionMs)
        assertTrue(fakeCastManager.lastLoadedAutoPlay)

        // Select chapter -> seeks both TV and muted local preview
        playbackManager.selectChapter(chapters[2])
        assertEquals(180_000L, fakeCastManager.lastSeekPositionMs)
        assertEquals(180_000L, preview.currentPosition)
        assertEquals("c3", playbackManager.playbackState.value.activeChapterId)
        assertTrue(preview.playWhenReady)
        assertEquals(0f, preview.volume, 0.0001f)

        // Pause on phone -> pauses both TV and preview
        playbackManager.togglePlayPause()
        assertFalse(fakeCastManager.remoteIsPlaying)
        assertFalse(preview.playWhenReady)
        assertFalse(playbackManager.playbackState.value.isPlaying)

        // Speed change -> updates both TV and preview
        playbackManager.setPlaybackSpeed(1.5f)
        assertEquals(1.5f, fakeCastManager.lastPlaybackSpeed, 0.01f)
        assertEquals(1.5f, preview.playbackParameters.speed, 0.01f)

        // Authoritative remote drift sync -> aligns preview position & play state after guard window
        preview.forcedPositionMs = 180_000L
        playbackManager.syncWithRemoteSnapshot(
            RemotePlaybackSnapshot(
                positionMs = 195_000L,
                durationMs = 300_000L,
                isPlaying = true,
                isBuffering = false,
                isEnded = false,
                playbackSpeed = 1.5f
            ),
            nowMs = System.currentTimeMillis() + 5_000L
        )
        assertEquals(195_000L, playbackManager.playbackState.value.currentPositionMs)
        assertEquals(195_000L, preview.currentPosition)
        assertTrue(preview.playWhenReady)
        assertEquals(0f, preview.volume, 0.0001f)

        // Local preview error does NOT break Cast or set fatal errorMessage
        preview.emitError(PlaybackException("decoder hiccup", null, PlaybackException.ERROR_CODE_DECODER_INIT_FAILED))
        assertNull(playbackManager.playbackState.value.errorMessage)
        assertNotNull(playbackManager.playbackState.value.previewErrorMessage)
        assertTrue(playbackManager.playbackState.value.isCasting)

        // Disconnect Cast -> releases preview player, clears preview error, keeps exact position
        fakeCastManager.simulateDisconnected(lastRemotePosMs = 205_000L, wasRemotePlaying = true)
        assertFalse(playbackManager.playbackState.value.isCasting)
        assertTrue(preview.released)
        assertNull(playbackManager.playbackState.value.previewErrorMessage)
    }

    private class FakeCastManager(context: Context) : CastManager(context) {
        private val _fakeCastState = MutableStateFlow<CastConnectionState>(CastConnectionState.Disconnected)
        override val castState: StateFlow<CastConnectionState> = _fakeCastState

        private val _fakeAvailable = MutableStateFlow(true)
        override val isCastSdkAvailable: StateFlow<Boolean> = _fakeAvailable

        var lastLoadedPositionMs: Long = -1L
        var lastLoadedAutoPlay: Boolean = false
        var lastSeekPositionMs: Long = -1L
        var remoteIsPlaying: Boolean = false
        var lastPlaybackSpeed: Float = 1.0f

        override fun initialize() = Unit

        override fun loadMediaToCast(video: VideoItem, startPositionMs: Long, autoPlay: Boolean): Boolean {
            lastLoadedPositionMs = startPositionMs
            lastLoadedAutoPlay = autoPlay
            remoteIsPlaying = autoPlay
            return true
        }

        override fun play() {
            remoteIsPlaying = true
        }

        override fun pause() {
            remoteIsPlaying = false
        }

        override fun seekTo(positionMs: Long) {
            lastSeekPositionMs = positionMs
        }

        override fun setPlaybackSpeed(speed: Float) {
            lastPlaybackSpeed = speed
        }

        fun simulateConnected(deviceName: String) {
            _fakeCastState.value = CastConnectionState.Connected(deviceName)
            onSessionConnected?.invoke(deviceName)
        }

        fun simulateDisconnected(lastRemotePosMs: Long, wasRemotePlaying: Boolean) {
            _fakeCastState.value = CastConnectionState.Disconnected
            onSessionDisconnected?.invoke(lastRemotePosMs, wasRemotePlaying)
        }
    }

    private class FakePreviewPlayer : Player {
        private val listeners = mutableListOf<Player.Listener>()
        private var currentItem: MediaItem? = null
        private var playWhenReadyState = false
        private var currentState = Player.STATE_IDLE
        private var volumeValue = 1.0f
        private var speedParams = PlaybackParameters.DEFAULT
        private var trackParams = TrackSelectionParameters.DEFAULT_WITHOUT_CONTEXT
        var forcedPositionMs: Long = 0L
        var released = false

        fun emitError(error: PlaybackException) {
            listeners.toList().forEach { it.onPlayerError(error) }
        }

        override fun getApplicationLooper(): Looper = Looper.getMainLooper()
        override fun addListener(listener: Player.Listener) { listeners.add(listener) }
        override fun removeListener(listener: Player.Listener) { listeners.remove(listener) }
        override fun setMediaItems(mediaItems: MutableList<MediaItem>) {}
        override fun setMediaItems(mediaItems: MutableList<MediaItem>, resetPosition: Boolean) {}
        override fun setMediaItems(mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long) {}
        override fun setMediaItem(mediaItem: MediaItem) { setMediaItem(mediaItem, 0L) }
        override fun setMediaItem(mediaItem: MediaItem, startPositionMs: Long) {
            currentItem = mediaItem
            forcedPositionMs = startPositionMs
        }
        override fun setMediaItem(mediaItem: MediaItem, resetPosition: Boolean) {
            currentItem = mediaItem
            if (resetPosition) forcedPositionMs = 0L
        }
        override fun addMediaItem(mediaItem: MediaItem) {}
        override fun addMediaItem(index: Int, mediaItem: MediaItem) {}
        override fun addMediaItems(mediaItems: MutableList<MediaItem>) {}
        override fun addMediaItems(index: Int, mediaItems: MutableList<MediaItem>) {}
        override fun moveMediaItem(currentIndex: Int, newIndex: Int) {}
        override fun moveMediaItems(fromIndex: Int, toIndex: Int, newIndex: Int) {}
        override fun replaceMediaItem(index: Int, mediaItem: MediaItem) {}
        override fun replaceMediaItems(fromIndex: Int, toIndex: Int, mediaItems: MutableList<MediaItem>) {}
        override fun removeMediaItem(index: Int) {}
        override fun removeMediaItems(fromIndex: Int, toIndex: Int) {}
        override fun clearMediaItems() { currentItem = null }
        override fun isCommandAvailable(command: Int): Boolean = true
        override fun canAdvertiseSession(): Boolean = false
        override fun getAvailableCommands(): Player.Commands = Player.Commands.EMPTY
        override fun prepare() { currentState = Player.STATE_READY }
        override fun getPlaybackState(): Int = currentState
        override fun getPlaybackSuppressionReason(): Int = Player.PLAYBACK_SUPPRESSION_REASON_NONE
        override fun isPlaying(): Boolean = playWhenReadyState && currentState == Player.STATE_READY
        override fun getPlayerError(): PlaybackException? = null
        override fun play() { playWhenReadyState = true }
        override fun pause() { playWhenReadyState = false }
        override fun setPlayWhenReady(playWhenReady: Boolean) { playWhenReadyState = playWhenReady }
        override fun getPlayWhenReady(): Boolean = playWhenReadyState
        override fun setRepeatMode(repeatMode: Int) {}
        override fun getRepeatMode(): Int = Player.REPEAT_MODE_OFF
        override fun setShuffleModeEnabled(shuffleModeEnabled: Boolean) {}
        override fun getShuffleModeEnabled(): Boolean = false
        override fun isLoading(): Boolean = false
        override fun seekToDefaultPosition() { forcedPositionMs = 0L }
        override fun seekToDefaultPosition(mediaItemIndex: Int) { forcedPositionMs = 0L }
        override fun seekTo(positionMs: Long) { forcedPositionMs = positionMs }
        override fun seekTo(mediaItemIndex: Int, positionMs: Long) { forcedPositionMs = positionMs }
        override fun getSeekBackIncrement(): Long = 5000L
        override fun seekBack() {}
        override fun getSeekForwardIncrement(): Long = 15000L
        override fun seekForward() {}
        override fun hasPreviousMediaItem(): Boolean = false
        override fun seekToPreviousMediaItem() {}
        override fun getMaxSeekToPreviousPosition(): Long = 3000L
        override fun seekToPrevious() {}
        override fun hasNextMediaItem(): Boolean = false
        override fun seekToNextMediaItem() {}
        override fun seekToNext() {}
        override fun setPlaybackParameters(playbackParameters: PlaybackParameters) { speedParams = playbackParameters }
        override fun setPlaybackSpeed(speed: Float) { speedParams = PlaybackParameters(speed) }
        override fun getPlaybackParameters(): PlaybackParameters = speedParams
        override fun stop() { currentState = Player.STATE_IDLE }
        override fun release() { released = true; currentState = Player.STATE_IDLE }
        override fun getCurrentTracks(): Tracks = Tracks.EMPTY
        override fun getTrackSelectionParameters(): TrackSelectionParameters = trackParams
        override fun setTrackSelectionParameters(parameters: TrackSelectionParameters) { trackParams = parameters }
        override fun getMediaMetadata(): MediaMetadata = MediaMetadata.EMPTY
        override fun getPlaylistMetadata(): MediaMetadata = MediaMetadata.EMPTY
        override fun setPlaylistMetadata(mediaMetadata: MediaMetadata) {}
        override fun getCurrentManifest(): Any? = null
        override fun getCurrentTimeline(): Timeline = Timeline.EMPTY
        override fun getCurrentPeriodIndex(): Int = 0
        override fun getCurrentWindowIndex(): Int = 0
        override fun getCurrentMediaItemIndex(): Int = 0
        override fun getNextWindowIndex(): Int = C.INDEX_UNSET
        override fun getNextMediaItemIndex(): Int = C.INDEX_UNSET
        override fun getPreviousWindowIndex(): Int = C.INDEX_UNSET
        override fun getPreviousMediaItemIndex(): Int = C.INDEX_UNSET
        override fun getCurrentMediaItem(): MediaItem? = currentItem
        override fun getMediaItemCount(): Int = if (currentItem != null) 1 else 0
        override fun getMediaItemAt(index: Int): MediaItem = currentItem ?: MediaItem.EMPTY
        override fun getDuration(): Long = 300_000L
        override fun getCurrentPosition(): Long = forcedPositionMs
        override fun getBufferedPosition(): Long = forcedPositionMs
        override fun getBufferedPercentage(): Int = 100
        override fun getTotalBufferedDuration(): Long = 0L
        override fun isCurrentWindowDynamic(): Boolean = false
        override fun isCurrentMediaItemDynamic(): Boolean = false
        override fun isCurrentWindowLive(): Boolean = false
        override fun isCurrentMediaItemLive(): Boolean = false
        override fun getCurrentLiveOffset(): Long = C.TIME_UNSET
        override fun isCurrentWindowSeekable(): Boolean = true
        override fun isCurrentMediaItemSeekable(): Boolean = true
        override fun isPlayingAd(): Boolean = false
        override fun getCurrentAdGroupIndex(): Int = C.INDEX_UNSET
        override fun getCurrentAdIndexInAdGroup(): Int = C.INDEX_UNSET
        override fun getContentDuration(): Long = 300_000L
        override fun getContentPosition(): Long = forcedPositionMs
        override fun getContentBufferedPosition(): Long = forcedPositionMs
        override fun getAudioAttributes(): AudioAttributes = AudioAttributes.DEFAULT
        override fun setVolume(volume: Float) { volumeValue = volume }
        override fun getVolume(): Float = volumeValue
        override fun mute() { volumeValue = 0f }
        override fun unmute() {}
        override fun clearVideoSurface() {}
        override fun clearVideoSurface(surface: Surface?) {}
        override fun setVideoSurface(surface: Surface?) {}
        override fun setVideoSurfaceHolder(surfaceHolder: SurfaceHolder?) {}
        override fun clearVideoSurfaceHolder(surfaceHolder: SurfaceHolder?) {}
        override fun setVideoSurfaceView(surfaceView: SurfaceView?) {}
        override fun clearVideoSurfaceView(surfaceView: SurfaceView?) {}
        override fun setVideoTextureView(textureView: TextureView?) {}
        override fun clearVideoTextureView(textureView: TextureView?) {}
        override fun getVideoSize(): VideoSize = VideoSize.UNKNOWN
        override fun getSurfaceSize(): Size = Size.UNKNOWN
        override fun getCurrentCues(): CueGroup = CueGroup.EMPTY_TIME_ZERO
        override fun getDeviceInfo(): DeviceInfo = DeviceInfo.UNKNOWN
        override fun getDeviceVolume(): Int = 0
        override fun isDeviceMuted(): Boolean = true
        override fun setDeviceVolume(volume: Int) {}
        override fun setDeviceVolume(volume: Int, flags: Int) {}
        override fun increaseDeviceVolume() {}
        override fun increaseDeviceVolume(flags: Int) {}
        override fun decreaseDeviceVolume() {}
        override fun decreaseDeviceVolume(flags: Int) {}
        override fun setDeviceMuted(muted: Boolean) {}
        override fun setDeviceMuted(muted: Boolean, flags: Int) {}
        override fun setAudioAttributes(audioAttributes: AudioAttributes, handleAudioFocus: Boolean) {}
    }
}
