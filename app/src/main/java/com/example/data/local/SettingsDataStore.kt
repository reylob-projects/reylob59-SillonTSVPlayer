package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.PlayerSettings
import com.example.model.PresentationEnginePreference
import com.example.model.SortDirection
import com.example.model.VideoSortOption
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.playerSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "chapter_player_settings"
)

class SettingsDataStore(private val context: Context) {

    private object Keys {
        val SHOW_CHAPTER_SIDEBAR = booleanPreferencesKey("show_chapter_sidebar")
        val REMEMBER_PLAYBACK_POSITION = booleanPreferencesKey("remember_playback_position")
        val DEFAULT_PLAYBACK_SPEED = floatPreferencesKey("default_playback_speed")
        val AUTO_PLAY_NEXT = booleanPreferencesKey("auto_play_next")
        val DOUBLE_TAP_SEEK_SECONDS = intPreferencesKey("double_tap_seek_seconds")
        val GESTURE_CONTROLS_ENABLED = booleanPreferencesKey("gesture_controls_enabled")
        val CAST_RECEIVER_APP_ID = stringPreferencesKey("cast_receiver_app_id")
        val AUTO_USE_EXTERNAL_DISPLAY = booleanPreferencesKey("auto_use_external_display")
        val SORT_OPTION = stringPreferencesKey("video_sort_option")
        val SORT_DIRECTION = stringPreferencesKey("video_sort_direction")
        val CHAPTER_SIDEBAR_WIDTH_RATIO = floatPreferencesKey("chapter_sidebar_width_ratio")
        val CHAPTER_PANEL_HEIGHT_RATIO = floatPreferencesKey("chapter_panel_height_ratio")
        val SHOW_PRESENTATION_SIDEBAR = booleanPreferencesKey("show_presentation_sidebar")
        val PRESENTATION_SIDEBAR_WIDTH_RATIO = floatPreferencesKey("presentation_sidebar_width_ratio")
        val PRESENTATION_PANEL_HEIGHT_RATIO = floatPreferencesKey("presentation_panel_height_ratio")
        val SLIDESHOW_INTERVAL_SECONDS = intPreferencesKey("slideshow_interval_seconds")
        val PRESENTATION_ENGINE_PREF = stringPreferencesKey("presentation_engine_pref")
        val PRESENTATION_SORT_OPTION = stringPreferencesKey("presentation_sort_option")
        val PRESENTATION_SORT_DIRECTION = stringPreferencesKey("presentation_sort_direction")
    }

    val settingsFlow: Flow<PlayerSettings> = context.playerSettingsDataStore.data.map { prefs ->
        val sortOption = prefs[Keys.SORT_OPTION]?.let { raw ->
            VideoSortOption.entries.firstOrNull { it.name == raw }
        } ?: VideoSortOption.DATE_ADDED

        val sortDirection = prefs[Keys.SORT_DIRECTION]?.let { raw ->
            SortDirection.entries.firstOrNull { it.name == raw }
        } ?: SortDirection.DESCENDING

        val presSortOption = prefs[Keys.PRESENTATION_SORT_OPTION]?.let { raw ->
            VideoSortOption.entries.firstOrNull { it.name == raw }
        } ?: VideoSortOption.DATE_ADDED

        val presSortDirection = prefs[Keys.PRESENTATION_SORT_DIRECTION]?.let { raw ->
            SortDirection.entries.firstOrNull { it.name == raw }
        } ?: SortDirection.DESCENDING

        val enginePref = when (prefs[Keys.PRESENTATION_ENGINE_PREF]) {
            PresentationEnginePreference.CANVAS_FALLBACK.name, "FALLBACK_ONLY" ->
                PresentationEnginePreference.CANVAS_FALLBACK
            else -> PresentationEnginePreference.AUTO
        }

        PlayerSettings(
            showChapterSidebar = prefs[Keys.SHOW_CHAPTER_SIDEBAR] ?: true,
            rememberPlaybackPosition = prefs[Keys.REMEMBER_PLAYBACK_POSITION] ?: true,
            defaultPlaybackSpeed = prefs[Keys.DEFAULT_PLAYBACK_SPEED] ?: 1.0f,
            autoPlayNext = prefs[Keys.AUTO_PLAY_NEXT] ?: true,
            doubleTapSeekSeconds = prefs[Keys.DOUBLE_TAP_SEEK_SECONDS] ?: 10,
            gestureControlsEnabled = prefs[Keys.GESTURE_CONTROLS_ENABLED] ?: true,
            castReceiverAppId = prefs[Keys.CAST_RECEIVER_APP_ID] ?: "",
            autoUseExternalDisplay = prefs[Keys.AUTO_USE_EXTERNAL_DISPLAY] ?: true,
            sortOption = sortOption,
            sortDirection = sortDirection,
            chapterSidebarWidthRatio = prefs[Keys.CHAPTER_SIDEBAR_WIDTH_RATIO] ?: 0.34f,
            chapterPanelHeightRatio = prefs[Keys.CHAPTER_PANEL_HEIGHT_RATIO] ?: 0.50f,
            showPresentationSidebar = prefs[Keys.SHOW_PRESENTATION_SIDEBAR] ?: true,
            presentationSidebarWidthRatio = prefs[Keys.PRESENTATION_SIDEBAR_WIDTH_RATIO] ?: 0.30f,
            presentationPanelHeightRatio = prefs[Keys.PRESENTATION_PANEL_HEIGHT_RATIO] ?: 0.34f,
            slideshowIntervalSeconds = (prefs[Keys.SLIDESHOW_INTERVAL_SECONDS] ?: 5).coerceIn(2, 60),
            presentationEnginePreference = enginePref,
            presentationSortOption = presSortOption,
            presentationSortDirection = presSortDirection
        )
    }

    suspend fun setShowChapterSidebar(show: Boolean) {
        context.playerSettingsDataStore.edit { it[Keys.SHOW_CHAPTER_SIDEBAR] = show }
    }

    suspend fun setRememberPlaybackPosition(remember: Boolean) {
        context.playerSettingsDataStore.edit { it[Keys.REMEMBER_PLAYBACK_POSITION] = remember }
    }

    suspend fun setDefaultPlaybackSpeed(speed: Float) {
        context.playerSettingsDataStore.edit { it[Keys.DEFAULT_PLAYBACK_SPEED] = speed }
    }

    suspend fun setAutoPlayNext(autoPlay: Boolean) {
        context.playerSettingsDataStore.edit { it[Keys.AUTO_PLAY_NEXT] = autoPlay }
    }

    suspend fun setDoubleTapSeekSeconds(seconds: Int) {
        context.playerSettingsDataStore.edit { it[Keys.DOUBLE_TAP_SEEK_SECONDS] = seconds }
    }

    suspend fun setGestureControlsEnabled(enabled: Boolean) {
        context.playerSettingsDataStore.edit { it[Keys.GESTURE_CONTROLS_ENABLED] = enabled }
    }

    suspend fun setCastReceiverAppId(appId: String) {
        context.playerSettingsDataStore.edit { it[Keys.CAST_RECEIVER_APP_ID] = appId.trim() }
    }

    suspend fun setAutoUseExternalDisplay(autoUse: Boolean) {
        context.playerSettingsDataStore.edit { it[Keys.AUTO_USE_EXTERNAL_DISPLAY] = autoUse }
    }

    suspend fun setSortPreference(option: VideoSortOption, direction: SortDirection) {
        context.playerSettingsDataStore.edit {
            it[Keys.SORT_OPTION] = option.name
            it[Keys.SORT_DIRECTION] = direction.name
        }
    }

    suspend fun setChapterSidebarWidthRatio(ratio: Float) {
        context.playerSettingsDataStore.edit { it[Keys.CHAPTER_SIDEBAR_WIDTH_RATIO] = ratio }
    }

    suspend fun setChapterPanelHeightRatio(ratio: Float) {
        context.playerSettingsDataStore.edit { it[Keys.CHAPTER_PANEL_HEIGHT_RATIO] = ratio }
    }

    suspend fun setShowPresentationSidebar(show: Boolean) {
        context.playerSettingsDataStore.edit { it[Keys.SHOW_PRESENTATION_SIDEBAR] = show }
    }

    suspend fun setPresentationSidebarWidthRatio(ratio: Float) {
        context.playerSettingsDataStore.edit { it[Keys.PRESENTATION_SIDEBAR_WIDTH_RATIO] = ratio }
    }

    suspend fun setPresentationPanelHeightRatio(ratio: Float) {
        context.playerSettingsDataStore.edit { it[Keys.PRESENTATION_PANEL_HEIGHT_RATIO] = ratio }
    }

    suspend fun setSlideshowIntervalSeconds(seconds: Int) {
        context.playerSettingsDataStore.edit {
            it[Keys.SLIDESHOW_INTERVAL_SECONDS] = seconds.coerceIn(2, 60)
        }
    }

    suspend fun setPresentationEnginePreference(pref: PresentationEnginePreference) {
        context.playerSettingsDataStore.edit { it[Keys.PRESENTATION_ENGINE_PREF] = pref.name }
    }

    suspend fun setPresentationSortPreference(option: VideoSortOption, direction: SortDirection) {
        context.playerSettingsDataStore.edit {
            it[Keys.PRESENTATION_SORT_OPTION] = option.name
            it[Keys.PRESENTATION_SORT_DIRECTION] = direction.name
        }
    }
}
