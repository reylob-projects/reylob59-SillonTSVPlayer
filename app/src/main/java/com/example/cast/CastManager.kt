package com.example.cast

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.cast.CastPlayer
import androidx.media3.cast.MediaRouteButton
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.example.model.CastConnectionState
import com.example.model.VideoItem
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaTrack
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.File

data class RemotePlaybackSnapshot(
    val positionMs: Long,
    val durationMs: Long,
    val isPlaying: Boolean,
    val isBuffering: Boolean,
    val isEnded: Boolean,
    val playbackSpeed: Float
)

/**
 * Coordinates Google Cast discovery, session lifecycle, Media3 CastPlayer / RemoteMediaClient,
 * and local HTTP range media serving. Never fabricates Cast devices or fake connection state.
 */
@OptIn(UnstableApi::class)
open class CastManager(private val context: Context) {

    private val localServer = LocalCastMediaServer(context)
    private var castContext: CastContext? = null
    private var castPlayer: CastPlayer? = null

    private val _castState = MutableStateFlow<CastConnectionState>(CastConnectionState.Disconnected)
    open val castState: StateFlow<CastConnectionState> = _castState.asStateFlow()

    private val _isCastSdkAvailable = MutableStateFlow(false)
    open val isCastSdkAvailable: StateFlow<Boolean> = _isCastSdkAvailable.asStateFlow()

    private val _castPresentationError = MutableStateFlow<String?>(null)
    open val castPresentationError: StateFlow<String?> = _castPresentationError.asStateFlow()

    var onSessionConnected: ((deviceName: String) -> Unit)? = null
    var onSessionDisconnected: ((lastRemotePositionMs: Long, wasRemotePlaying: Boolean) -> Unit)? = null

    private var lastKnownRemotePositionMs: Long = 0L
    private var lastKnownRemotePlaying: Boolean = false
    private var isCustomReceiverSlideActive: Boolean = false

    private val sessionListener = object : SessionManagerListener<CastSession> {
        override fun onSessionStarting(session: CastSession) {
            val name = session.castDevice?.friendlyName ?: "Cast TV"
            _castState.value = CastConnectionState.Connecting(name)
        }

        override fun onSessionStarted(session: CastSession, sessionId: String) {
            val name = session.castDevice?.friendlyName ?: "Cast TV"
            _castState.value = CastConnectionState.Connected(name)
            onSessionConnected?.invoke(name)
        }

        override fun onSessionStartFailed(session: CastSession, error: Int) {
            _castState.value = CastConnectionState.Disconnected
        }

        override fun onSessionEnding(session: CastSession) {
            val remoteClient = session.remoteMediaClient
            if (remoteClient != null) {
                lastKnownRemotePositionMs = remoteClient.approximateStreamPosition.coerceAtLeast(0L)
                lastKnownRemotePlaying = remoteClient.isPlaying
            }
        }

        override fun onSessionEnded(session: CastSession, error: Int) {
            val pos = lastKnownRemotePositionMs
            val wasPlaying = lastKnownRemotePlaying
            lastKnownRemotePositionMs = 0L
            lastKnownRemotePlaying = false
            localServer.stop()
            _castState.value = CastConnectionState.Disconnected
            onSessionDisconnected?.invoke(pos, wasPlaying)
        }

        override fun onSessionResuming(session: CastSession, sessionId: String) {
            val name = session.castDevice?.friendlyName ?: "Cast TV"
            _castState.value = CastConnectionState.Connecting(name)
        }

        override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) {
            val name = session.castDevice?.friendlyName ?: "Cast TV"
            _castState.value = CastConnectionState.Connected(name)
            onSessionConnected?.invoke(name)
        }

        override fun onSessionResumeFailed(session: CastSession, error: Int) {
            _castState.value = CastConnectionState.Disconnected
        }

        override fun onSessionSuspended(session: CastSession, reason: Int) {
            _castState.value = CastConnectionState.Disconnected
        }
    }

    open fun initialize() {
        if (castContext != null) return
        try {
            val shared = CastContext.getSharedInstance(context.applicationContext)
            castContext = shared
            castPlayer = CastPlayer.Builder(context.applicationContext).build()
            shared.sessionManager.addSessionManagerListener(sessionListener, CastSession::class.java)
            _isCastSdkAvailable.value = true

            val currentSession = shared.sessionManager.currentCastSession
            if (currentSession != null && currentSession.isConnected) {
                val name = currentSession.castDevice?.friendlyName ?: "Cast TV"
                _castState.value = CastConnectionState.Connected(name)
            }
        } catch (e: Exception) {
            _isCastSdkAvailable.value = false
            _castState.value = CastConnectionState.Unavailable(
                "Google Play Services Cast framework unavailable on this device."
            )
        } catch (_: LinkageError) {
            _isCastSdkAvailable.value = false
            _castState.value = CastConnectionState.Unavailable(
                "Cast framework unavailable."
            )
        }
    }

    open fun getCastPlayer(): Player? = castPlayer

    open fun loadMediaToCast(
        video: VideoItem,
        startPositionMs: Long,
        autoPlay: Boolean
    ): Boolean {
        val session = castContext?.sessionManager?.currentCastSession ?: return false
        if (!session.isConnected) return false

        if (isCustomReceiverSlideActive) {
            sendPresentationClearMessage(session)
            isCustomReceiverSlideActive = false
        }

        val parsedUri = Uri.parse(video.uri)
        val castableUrl = when (parsedUri.scheme?.lowercase()) {
            "http", "https" -> video.uri
            else -> localServer.hostMedia(parsedUri, video.mimeType)
        } ?: return false

        val subtitleTrack = video.externalSubtitleUri?.let { subUriStr ->
            val subUrl = localServer.hostMedia(Uri.parse(subUriStr))
            if (subUrl != null) {
                MediaTrack.Builder(1L, MediaTrack.TYPE_TEXT)
                    .setName("External Subtitles")
                    .setSubtype(MediaTrack.SUBTYPE_SUBTITLES)
                    .setContentId(subUrl)
                    .setContentType("text/vtt")
                    .setLanguage("en")
                    .build()
            } else null
        }

        val mime = video.mimeType?.takeIf { it.isNotBlank() } ?: MimeTypes.VIDEO_MP4
        val metadata = com.google.android.gms.cast.MediaMetadata(
            com.google.android.gms.cast.MediaMetadata.MEDIA_TYPE_MOVIE
        ).apply {
            putString(com.google.android.gms.cast.MediaMetadata.KEY_TITLE, video.title)
        }

        val mediaInfoBuilder = MediaInfo.Builder(castableUrl)
            .setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
            .setContentType(mime)
            .setMetadata(metadata)

        if (subtitleTrack != null) {
            mediaInfoBuilder.setMediaTracks(listOf(subtitleTrack))
        }

        val mediaInfo = mediaInfoBuilder.build()
        val remoteClient = session.remoteMediaClient
        if (remoteClient != null) {
            val request = MediaLoadRequestData.Builder()
                .setMediaInfo(mediaInfo)
                .setAutoplay(autoPlay)
                .setCurrentTime(startPositionMs.coerceAtLeast(0L))
                .apply {
                    if (subtitleTrack != null) {
                        setActiveTrackIds(longArrayOf(1L))
                    }
                }
                .build()
            remoteClient.load(request)
        } else {
            // Fallback via Media3 CastPlayer
            val mediaItem = MediaItem.Builder()
                .setUri(castableUrl)
                .setMimeType(mime)
                .setMediaMetadata(MediaMetadata.Builder().setTitle(video.title).build())
                .build()
            castPlayer?.setMediaItem(mediaItem, startPositionMs.coerceAtLeast(0L))
            castPlayer?.prepare()
            castPlayer?.playWhenReady = autoPlay
        }

        val deviceName = session.castDevice?.friendlyName ?: "Cast TV"
        _castState.value = CastConnectionState.Connected(deviceName, castableUrl)
        return true
    }

    open fun play() {
        val remoteClient = castContext?.sessionManager?.currentCastSession?.remoteMediaClient
        if (remoteClient != null) {
            remoteClient.play()
        } else {
            castPlayer?.play()
        }
    }

    open fun pause() {
        val remoteClient = castContext?.sessionManager?.currentCastSession?.remoteMediaClient
        if (remoteClient != null) {
            remoteClient.pause()
        } else {
            castPlayer?.pause()
        }
    }

    open fun seekTo(positionMs: Long) {
        val safePos = positionMs.coerceAtLeast(0L)
        val remoteClient = castContext?.sessionManager?.currentCastSession?.remoteMediaClient
        if (remoteClient != null) {
            remoteClient.seek(
                com.google.android.gms.cast.MediaSeekOptions.Builder()
                    .setPosition(safePos)
                    .build()
            )
        } else {
            castPlayer?.seekTo(safePos)
        }
    }

    open fun setPlaybackSpeed(speed: Float) {
        val safeRate = speed.toDouble().coerceIn(0.5, 2.0)
        val remoteClient = castContext?.sessionManager?.currentCastSession?.remoteMediaClient
        if (remoteClient != null) {
            remoteClient.setPlaybackRate(safeRate)
        } else {
            castPlayer?.setPlaybackSpeed(safeRate.toFloat())
        }
    }

    open fun setActiveTrackIds(trackIds: LongArray) {
        val remoteClient = castContext?.sessionManager?.currentCastSession?.remoteMediaClient
        remoteClient?.setActiveMediaTracks(trackIds)
    }

    open fun getRemotePositionMs(): Long? {
        val remoteClient = castContext?.sessionManager?.currentCastSession?.remoteMediaClient
        return remoteClient?.approximateStreamPosition ?: castPlayer?.currentPosition
    }

    open fun isRemotePlaying(): Boolean? {
        val remoteClient = castContext?.sessionManager?.currentCastSession?.remoteMediaClient
        return remoteClient?.isPlaying ?: castPlayer?.isPlaying
    }

    open fun getRemotePlaybackSnapshot(): RemotePlaybackSnapshot? {
        val remoteClient = castContext?.sessionManager?.currentCastSession?.remoteMediaClient
        if (remoteClient != null) {
            val status = remoteClient.mediaStatus
            val playerState = remoteClient.playerState
            val isEnded = playerState == com.google.android.gms.cast.MediaStatus.PLAYER_STATE_IDLE &&
                remoteClient.idleReason == com.google.android.gms.cast.MediaStatus.IDLE_REASON_FINISHED
            val isBuffering = playerState == com.google.android.gms.cast.MediaStatus.PLAYER_STATE_BUFFERING ||
                playerState == com.google.android.gms.cast.MediaStatus.PLAYER_STATE_LOADING
            val duration = remoteClient.streamDuration.takeIf { it > 0L } ?: 0L
            return RemotePlaybackSnapshot(
                positionMs = remoteClient.approximateStreamPosition.coerceAtLeast(0L),
                durationMs = duration,
                isPlaying = remoteClient.isPlaying,
                isBuffering = isBuffering,
                isEnded = isEnded,
                playbackSpeed = (status?.playbackRate?.toFloat() ?: 1.0f).coerceIn(0.5f, 2.0f)
            )
        }
        val cp = castPlayer ?: return null
        if (cp.mediaItemCount == 0) return null
        return RemotePlaybackSnapshot(
            positionMs = cp.currentPosition.coerceAtLeast(0L),
            durationMs = cp.duration.takeIf { it > 0L } ?: 0L,
            isPlaying = cp.isPlaying,
            isBuffering = cp.playbackState == Player.STATE_BUFFERING,
            isEnded = cp.playbackState == Player.STATE_ENDED,
            playbackSpeed = cp.playbackParameters.speed
        )
    }

    open fun disconnectSession() {
        val remoteClient = castContext?.sessionManager?.currentCastSession?.remoteMediaClient
        if (remoteClient != null) {
            lastKnownRemotePositionMs = remoteClient.approximateStreamPosition.coerceAtLeast(0L)
            lastKnownRemotePlaying = remoteClient.isPlaying
        }
        castContext?.sessionManager?.endCurrentSession(true)
        localServer.stop()
        isCustomReceiverSlideActive = false
        _castPresentationError.value = null
        _castState.value = CastConnectionState.Disconnected
    }

    /**
     * Sends the current rendered slide image to the connected Google Cast TV.
     * Uses the custom receiver namespace (`urn:x-cast:com.example.sillontsv.presentation`) for
     * instant seamless slide transitions, AND loads an image `MediaInfo` fallback when using
     * Google's Default Media Receiver. TV renders ONLY the slide; phone keeps all controls.
     */
    open fun castPresentationSlide(
        deckTitle: String,
        slideIndex: Int,
        slideCount: Int,
        imageFile: File
    ): Boolean {
        val session = castContext?.sessionManager?.currentCastSession ?: return false
        if (!session.isConnected) return false

        val slideUrl = localServer.hostSlideImage(imageFile)
        if (slideUrl == null) {
            _castPresentationError.value = "Connect both phone and Cast TV to the same Wi-Fi network to stream slides."
            return false
        }
        _castPresentationError.value = null

        val payload = JSONObject().apply {
            put("type", "SLIDE_UPDATE")
            put("imageUrl", slideUrl)
            put("slideIndex", slideIndex)
            put("slideCount", slideCount)
            put("title", deckTitle)
        }.toString()

        var sentViaCustomChannel = false
        runCatching {
            session.sendMessage(PRESENTATION_CAST_NAMESPACE, payload)
                .setResultCallback { status ->
                    if (status.isSuccess) {
                        isCustomReceiverSlideActive = true
                    }
                }
            sentViaCustomChannel = true
        }

        // Standard image MediaInfo fallback for Default Media Receiver (when custom receiver ID isn't configured)
        val hasCustomReceiverId = ChapterCastOptionsProvider.resolveReceiverAppId(context) !=
            com.google.android.gms.cast.CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID
        val remoteClient = session.remoteMediaClient
        if (!hasCustomReceiverId && remoteClient != null) {
            val metadata = com.google.android.gms.cast.MediaMetadata(
                com.google.android.gms.cast.MediaMetadata.MEDIA_TYPE_PHOTO
            ).apply {
                putString(
                    com.google.android.gms.cast.MediaMetadata.KEY_TITLE,
                    "$deckTitle • Slide ${slideIndex + 1}/$slideCount"
                )
            }
            val mediaInfo = MediaInfo.Builder(slideUrl)
                .setStreamType(MediaInfo.STREAM_TYPE_NONE)
                .setContentType("image/png")
                .setMetadata(metadata)
                .build()
            val loadReq = MediaLoadRequestData.Builder()
                .setMediaInfo(mediaInfo)
                .setAutoplay(true)
                .build()
            remoteClient.load(loadReq)
        } else if (!sentViaCustomChannel && remoteClient != null) {
            val mediaInfo = MediaInfo.Builder(slideUrl)
                .setStreamType(MediaInfo.STREAM_TYPE_NONE)
                .setContentType("image/png")
                .build()
            remoteClient.load(MediaLoadRequestData.Builder().setMediaInfo(mediaInfo).build())
        }

        val deviceName = session.castDevice?.friendlyName ?: "Cast TV"
        _castState.value = CastConnectionState.Connected(deviceName, slideUrl)
        return true
    }

    open fun stopPresentationCast() {
        val session = castContext?.sessionManager?.currentCastSession ?: return
        if (!session.isConnected) return
        sendPresentationClearMessage(session)
        isCustomReceiverSlideActive = false
        _castPresentationError.value = null
    }

    private fun sendPresentationClearMessage(session: CastSession) {
        val payload = JSONObject().apply { put("type", "SLIDE_CLEAR") }.toString()
        runCatching { session.sendMessage(PRESENTATION_CAST_NAMESPACE, payload) }
    }

    open fun release() {
        runCatching {
            castContext?.sessionManager?.removeSessionManagerListener(
                sessionListener,
                CastSession::class.java
            )
        }
        castPlayer?.release()
        castPlayer = null
        localServer.stop()
    }

    companion object {
        const val PRESENTATION_CAST_NAMESPACE = "urn:x-cast:com.example.sillontsv.presentation"
    }
}
