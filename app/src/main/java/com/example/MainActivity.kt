package com.example

import android.Manifest
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import com.example.data.media.MediaStorePresentationScanner
import com.example.ui.ChapterPlayerApp
import com.example.ui.ChapterPlayerViewModel
import com.example.ui.theme.ChapterPlayerTheme

class MainActivity : ComponentActivity() {

    private lateinit var appContainer: AppContainer
    private val viewModel: ChapterPlayerViewModel by viewModels {
        ChapterPlayerViewModel.Factory(applicationContext, appContainer)
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    private var launchedWithVideoUri = false
    private var launchedWithPresentationUri = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        appContainer = AppContainer.getInstance(applicationContext)

        when (handleIncomingIntent(intent)) {
            IncomingMediaKind.VIDEO -> launchedWithVideoUri = true
            IncomingMediaKind.PRESENTATION -> launchedWithPresentationUri = true
            IncomingMediaKind.NONE -> Unit
        }
        requestNotificationPermissionIfNeeded()

        setContent {
            ChapterPlayerTheme {
                ChapterPlayerApp(
                    viewModel = viewModel,
                    openPlayerImmediately = launchedWithVideoUri,
                    openPresentationImmediately = launchedWithPresentationUri,
                    onEnterPip = ::enterPictureInPictureIfSupported
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        appContainer.playbackManager.onActivityStart()
        appContainer.externalDisplayManager.startMonitoring(this)
        viewModel.onForegroundStart()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) {
            appContainer.externalDisplayManager.stopMonitoring()
            viewModel.onForegroundStop()
        }
    }

    override fun onDestroy() {
        if (isFinishing) {
            appContainer.presentationPlayerManager.closePresentation()
            appContainer.playbackManager.disconnect()
            appContainer.castManager.release()
        }
        super.onDestroy()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val state = viewModel.playbackState.value
        val isPresenting = viewModel.presentationReaderState.value.currentPresentation != null
        if (!isPresenting &&
            state.isPlaying &&
            state.currentVideo != null &&
            !state.isCasting &&
            !state.isExternalDisplayActive
        ) {
            enterPictureInPictureIfSupported()
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        appContainer.playbackManager.setInPictureInPicture(isInPictureInPictureMode)
    }

    private fun enterPictureInPictureIfSupported() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
        ) {
            val info = viewModel.playbackState.value.videoInfo
            val ratio = if (info.width > 0 && info.height > 0) {
                val safeRatio = (info.width.toFloat() / info.height.toFloat()).coerceIn(0.45f, 2.35f)
                Rational((safeRatio * 1000).toInt(), 1000)
            } else {
                Rational(16, 9)
            }
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(ratio)
                .build()
            runCatching { enterPictureInPictureMode(params) }
        }
    }

    private enum class IncomingMediaKind { NONE, VIDEO, PRESENTATION }

    private fun handleIncomingIntent(intent: Intent?): IncomingMediaKind {
        if (intent?.action != Intent.ACTION_VIEW) return IncomingMediaKind.NONE
        val uri: Uri = intent.data ?: return IncomingMediaKind.NONE
        val mime = intent.type ?: runCatching { contentResolver.getType(uri) }.getOrNull()
        val nameHint = queryDisplayName(uri) ?: uri.lastPathSegment
        return if (MediaStorePresentationScanner.isSupportedPresentationEntry(nameHint, mime)) {
            viewModel.importAndOpenPresentation(uri)
            IncomingMediaKind.PRESENTATION
        } else {
            viewModel.importAndPlayVideo(uri)
            IncomingMediaKind.VIDEO
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        if (uri.scheme == "file") return uri.lastPathSegment
        return runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) c.getString(idx) else null
                } else null
            }
        }.getOrNull()
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
