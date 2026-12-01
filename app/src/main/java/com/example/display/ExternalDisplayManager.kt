package com.example.display

import android.app.Activity
import android.app.Presentation
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Display
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.model.ExternalDisplayState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Manages wired USB-C HDMI / DisplayPort external displays via Android's [DisplayManager]
 * and [Presentation] API.
 *
 * - Video mode: renders video + subtitles cleanly without the chapter sidebar.
 * - Presentation mode: renders ONLY the active slide centered cleanly on black with zero controls
 *   or thumbnail sidebar; all presentation controls remain exclusively on the phone.
 */
@OptIn(UnstableApi::class)
class ExternalDisplayManager(context: Context) {

    private val displayManager =
        context.applicationContext.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _displayState = MutableStateFlow(ExternalDisplayState.Empty)
    val displayState: StateFlow<ExternalDisplayState> = _displayState.asStateFlow()

    private var presentation: ExternalMediaPresentation? = null
    private var attachedActivity: Activity? = null
    private var currentPlayer: Player? = null
    private var currentSlideBitmap: Bitmap? = null
    private var autoPresentationEnabled: Boolean = true

    var onExternalDisplayChanged: ((ExternalDisplayState) -> Unit)? = null

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {
            refreshConnectedDisplays()
        }

        override fun onDisplayRemoved(displayId: Int) {
            if (_displayState.value.displayId == displayId) {
                dismissPresentation()
            }
            refreshConnectedDisplays()
        }

        override fun onDisplayChanged(displayId: Int) {
            refreshConnectedDisplays()
        }
    }

    fun startMonitoring(activity: Activity) {
        attachedActivity = activity
        displayManager.registerDisplayListener(displayListener, mainHandler)
        refreshConnectedDisplays()
    }

    fun stopMonitoring() {
        runCatching { displayManager.unregisterDisplayListener(displayListener) }
        dismissPresentation()
        attachedActivity = null
    }

    fun setAutoPresentationEnabled(enabled: Boolean) {
        autoPresentationEnabled = enabled
        if (!enabled) {
            dismissPresentation()
        } else {
            refreshConnectedDisplays()
        }
    }

    fun attachPlayer(player: Player?) {
        currentPlayer = player
        if (player != null) {
            currentSlideBitmap = null
        }
        presentation?.updateContent(player = player, slideBitmap = currentSlideBitmap)
        if (player != null && autoPresentationEnabled) {
            refreshConnectedDisplays()
        }
    }

    fun showPresentationSlide(bitmap: Bitmap?) {
        currentSlideBitmap = bitmap
        if (bitmap != null) {
            currentPlayer = null
        }
        presentation?.updateContent(player = null, slideBitmap = bitmap)
        if (bitmap != null && autoPresentationEnabled) {
            refreshConnectedDisplays()
        }
    }

    fun clearPresentationSlide() {
        currentSlideBitmap = null
        presentation?.updateContent(player = currentPlayer, slideBitmap = null)
        if (currentPlayer == null) {
            dismissPresentation()
        }
    }

    fun refreshConnectedDisplays() {
        val externalDisplays = findPresentationDisplays()
        val primaryExternal = externalDisplays.firstOrNull()

        if (primaryExternal != null) {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            primaryExternal.getRealMetrics(metrics)
            val newState = ExternalDisplayState(
                isConnected = true,
                displayId = primaryExternal.displayId,
                displayName = primaryExternal.name ?: "External Display",
                widthPx = metrics.widthPixels,
                heightPx = metrics.heightPixels
            )
            _displayState.value = newState
            onExternalDisplayChanged?.invoke(newState)

            if (autoPresentationEnabled && (currentPlayer != null || currentSlideBitmap != null)) {
                showPresentationOn(primaryExternal)
            }
        } else {
            dismissPresentation()
            if (_displayState.value.isConnected) {
                _displayState.value = ExternalDisplayState.Empty
                onExternalDisplayChanged?.invoke(ExternalDisplayState.Empty)
            }
        }
    }

    fun findPresentationDisplays(): List<Display> {
        val presentationDisplays = displayManager.getDisplays(
            DisplayManager.DISPLAY_CATEGORY_PRESENTATION
        ).filter { it.displayId != Display.DEFAULT_DISPLAY }

        if (presentationDisplays.isNotEmpty()) return presentationDisplays

        return displayManager.displays.filter {
            it.displayId != Display.DEFAULT_DISPLAY &&
                (it.flags and Display.FLAG_PRESENTATION) != 0
        }
    }

    private fun showPresentationOn(display: Display) {
        val activity = attachedActivity ?: return
        if (activity.isFinishing || activity.isDestroyed) return

        val currentPres = presentation
        if (currentPres != null && currentPres.display.displayId == display.displayId && currentPres.isShowing) {
            currentPres.updateContent(player = currentPlayer, slideBitmap = currentSlideBitmap)
            return
        }

        dismissPresentation()
        try {
            val pres = ExternalMediaPresentation(
                outerContext = activity,
                display = display,
                boundPlayer = currentPlayer,
                boundSlideBitmap = currentSlideBitmap
            )
            pres.show()
            presentation = pres
        } catch (_: Exception) {
            presentation = null
        }
    }

    fun dismissPresentation() {
        presentation?.let { pres ->
            runCatching {
                pres.updateContent(player = null, slideBitmap = null)
                pres.dismiss()
            }
        }
        presentation = null
    }

    private class ExternalMediaPresentation(
        outerContext: Context,
        display: Display,
        private var boundPlayer: Player?,
        private var boundSlideBitmap: Bitmap?
    ) : Presentation(outerContext, display) {

        private var playerView: PlayerView? = null
        private var slideImageView: ImageView? = null

        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            val root = FrameLayout(context).apply {
                setBackgroundColor(Color.BLACK)
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
            val pv = PlayerView(context).apply {
                useController = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setKeepContentOnPlayerReset(false)
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
            val iv = ImageView(context).apply {
                setBackgroundColor(Color.BLACK)
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
            playerView = pv
            slideImageView = iv
            root.addView(pv)
            root.addView(iv)
            setContentView(root)
            syncViews()
        }

        fun updateContent(player: Player?, slideBitmap: Bitmap?) {
            boundPlayer = player
            boundSlideBitmap = slideBitmap
            syncViews()
        }

        private fun syncViews() {
            val iv = slideImageView
            val pv = playerView
            val slide = boundSlideBitmap
            if (slide != null && !slide.isRecycled) {
                pv?.player = null
                pv?.visibility = View.GONE
                iv?.visibility = View.VISIBLE
                iv?.setImageBitmap(slide)
            } else {
                iv?.setImageDrawable(null)
                iv?.visibility = View.GONE
                pv?.visibility = View.VISIBLE
                if (pv != null && pv.player !== boundPlayer) {
                    pv.player = boundPlayer
                }
            }
        }

        override fun dismiss() {
            playerView?.player = null
            slideImageView?.setImageDrawable(null)
            super.dismiss()
        }
    }
}
