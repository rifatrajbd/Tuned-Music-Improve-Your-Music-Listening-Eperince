package com.tunedplus.music.playback

import android.content.Context
import android.net.ConnectivityManager
import com.tunedplus.music.core.model.AudioQuality
import com.tunedplus.music.data.settings.SettingsStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Shared, same-process state between the app ([PlayerConnection]) and [PlaybackService]:
 * the sleep-timer fade level and the stream quality to request right now.
 */
@Singleton
class PlaybackEffects @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsStore,
) {
    /** 1 = normal; ramped toward 0 by the sleep timer's fade-out. Applied by the service. */
    @Volatile var sleepGain: Float = 1f

    /**
     * Quality to request for a stream: the best available on Wi-Fi (when "best on Wi-Fi" is on),
     * a light stream on mobile data when data saver is on, otherwise the user's choice. Read from settings each time, so it's right from the first song after
     * a restart (not only after the setting is changed).
     */
    fun streamQuality(): AudioQuality {
        val s = settings.settings.value
        val metered = isMetered()
        // Wi-Fi: the highest quality any source offers (the per-source picker falls back to
        // the best it actually has). Mobile data: data saver, else the user's choice.
        if (!metered && s.bestOnWifi) return AudioQuality.HI_RES
        if (metered && s.dataSaverOnMobile) return AudioQuality.NORMAL
        return s.audioQuality
    }

    private fun isMetered(): Boolean = runCatching {
        (context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).isActiveNetworkMetered
    }.getOrDefault(false)
}
