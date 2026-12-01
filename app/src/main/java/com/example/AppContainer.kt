package com.example

import android.content.Context
import com.example.cast.CastManager
import com.example.chapter.ChapterExtractor
import com.example.chapter.ChapterRepository
import com.example.data.local.AppDatabase
import com.example.data.local.SettingsDataStore
import com.example.data.repository.PresentationRepository
import com.example.data.repository.VideoRepository
import com.example.display.ExternalDisplayManager
import com.example.model.PresentationEnginePreference
import com.example.playback.PlaybackManager
import com.example.presentation.CompositePresentationRenderer
import com.example.presentation.PresentationCacheManager
import com.example.presentation.PresentationPlayerManager
import com.example.presentation.PresentationWebViewEngine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: AppDatabase by lazy { AppDatabase.getInstance(appContext) }
    val settingsDataStore: SettingsDataStore by lazy { SettingsDataStore(appContext) }
    val chapterExtractor: ChapterExtractor by lazy { ChapterExtractor(appContext) }
    val chapterRepository: ChapterRepository by lazy {
        ChapterRepository(
            chapterExtractor = chapterExtractor,
            manualChapterDao = database.manualChapterDao(),
            videoRecordDao = database.videoRecordDao()
        )
    }
    val videoRepository: VideoRepository by lazy {
        VideoRepository(
            context = appContext,
            videoRecordDao = database.videoRecordDao(),
            watchedFolderDao = database.watchedFolderDao(),
            excludedFolderDao = database.excludedFolderDao(),
            chapterExtractor = chapterExtractor
        )
    }
    val castManager: CastManager by lazy { CastManager(appContext) }
    val externalDisplayManager: ExternalDisplayManager by lazy { ExternalDisplayManager(appContext) }
    val playbackManager: PlaybackManager by lazy {
        PlaybackManager(
            context = appContext,
            videoRepository = videoRepository,
            chapterRepository = chapterRepository,
            settingsDataStore = settingsDataStore,
            castManager = castManager,
            externalDisplayManager = externalDisplayManager
        )
    }

    val presentationCacheManager: PresentationCacheManager by lazy {
        PresentationCacheManager(appContext)
    }

    val presentationWebViewEngine: PresentationWebViewEngine by lazy {
        PresentationWebViewEngine(appContext)
    }

    val presentationRenderer: CompositePresentationRenderer by lazy {
        CompositePresentationRenderer(
            webViewEngine = presentationWebViewEngine,
            preferenceProvider = {
                runCatching {
                    runBlocking { settingsDataStore.settingsFlow.first().presentationEnginePreference }
                }.getOrDefault(PresentationEnginePreference.AUTO)
            }
        )
    }

    val presentationRepository: PresentationRepository by lazy {
        PresentationRepository(
            context = appContext,
            presentationRecordDao = database.presentationRecordDao(),
            watchedFolderDao = database.watchedFolderDao(),
            excludedFolderDao = database.excludedFolderDao(),
            presentationRenderer = presentationRenderer,
            cacheManager = presentationCacheManager
        )
    }

    val presentationPlayerManager: PresentationPlayerManager by lazy {
        PresentationPlayerManager(
            context = appContext,
            presentationRepository = presentationRepository,
            renderer = presentationRenderer,
            cacheManager = presentationCacheManager,
            settingsDataStore = settingsDataStore,
            castManager = castManager,
            externalDisplayManager = externalDisplayManager
        ).apply {
            onPauseVideoPlaybackIfActive = {
                if (playbackManager.playbackState.value.isPlaying) {
                    playbackManager.togglePlayPause()
                }
                externalDisplayManager.attachPlayer(null)
            }
        }
    }

    companion object {
        @Volatile
        private var instance: AppContainer? = null

        fun getInstance(context: Context): AppContainer {
            return instance ?: synchronized(this) {
                instance ?: AppContainer(context.applicationContext).also { instance = it }
            }
        }
    }
}
