package com.example.cast

import android.content.Context
import com.example.R
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.LaunchOptions
import com.google.android.gms.cast.framework.CastOptions
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionProvider
import com.google.android.gms.cast.framework.media.CastMediaOptions

/**
 * Configures Google Cast SDK options.
 * Uses a custom Receiver Application ID if configured in Settings or strings.xml,
 * otherwise falls back to Google's Default Media Receiver so Cast works out-of-the-box.
 */
class ChapterCastOptionsProvider : OptionsProvider {

    override fun getCastOptions(context: Context): CastOptions {
        val receiverAppId = resolveReceiverAppId(context)

        val launchOptions = LaunchOptions.Builder()
            .setAndroidReceiverCompatible(true)
            .build()

        val mediaOptions = CastMediaOptions.Builder()
            .build()

        return CastOptions.Builder()
            .setReceiverApplicationId(receiverAppId)
            .setLaunchOptions(launchOptions)
            .setCastMediaOptions(mediaOptions)
            .setStopReceiverApplicationWhenEndingSession(true)
            .build()
    }

    override fun getAdditionalSessionProviders(context: Context): List<SessionProvider>? = null

    companion object {
        const val PREFS_NAME = "cast_options_prefs"
        const val KEY_RECEIVER_APP_ID = "receiver_app_id"

        fun resolveReceiverAppId(context: Context): String {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val savedId = prefs.getString(KEY_RECEIVER_APP_ID, null)?.trim().orEmpty()
            val xmlId = context.getString(R.string.cast_receiver_app_id).trim()

            return when {
                savedId.isNotEmpty() -> savedId
                xmlId.isNotEmpty() -> xmlId
                else -> CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID
            }
        }

        fun persistReceiverAppId(context: Context, appId: String) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_RECEIVER_APP_ID, appId.trim())
                .apply()
        }
    }
}
