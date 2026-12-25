package it.mc2notte.radio

import android.content.Context
import android.content.SharedPreferences

object Prefs {
    const val DEFAULT_STREAM_URL = "https://stream.rcs.revma.com/edg86zmp81uvv"
    private const val PREF_NAME = "mc2_notte_prefs"

    private const val KEY_URL = "stream_url"
    private const val KEY_BASE_VOLUME = "base_volume"
    private const val KEY_WHISPER_MODE = "whisper_mode"
    private const val KEY_FADE_MINUTES = "fade_minutes"
    private const val KEY_AUTO_RECONNECT = "auto_reconnect"

    private fun sp(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun getStreamUrl(ctx: Context): String =
        sp(ctx).getString(KEY_URL, DEFAULT_STREAM_URL)?.takeIf { it.isNotBlank() }
            ?: DEFAULT_STREAM_URL

    fun setStreamUrl(ctx: Context, url: String) {
        sp(ctx).edit().putString(KEY_URL, url.trim()).apply()
    }

    fun getBaseVolume(ctx: Context): Float =
        sp(ctx).getFloat(KEY_BASE_VOLUME, 0.015f).coerceIn(0f, 1f)

    fun setBaseVolume(ctx: Context, vol: Float) {
        sp(ctx).edit().putFloat(KEY_BASE_VOLUME, vol.coerceIn(0f, 1f)).apply()
    }

    fun isWhisperMode(ctx: Context): Boolean =
        sp(ctx).getBoolean(KEY_WHISPER_MODE, true)

    fun setWhisperMode(ctx: Context, whisper: Boolean) {
        sp(ctx).edit().putBoolean(KEY_WHISPER_MODE, whisper).apply()
    }

    fun getFadeMinutes(ctx: Context): Int =
        sp(ctx).getInt(KEY_FADE_MINUTES, 5)

    fun setFadeMinutes(ctx: Context, minutes: Int) {
        sp(ctx).edit().putInt(KEY_FADE_MINUTES, minutes.coerceIn(0, 15)).apply()
    }

    fun isAutoReconnect(ctx: Context): Boolean =
        sp(ctx).getBoolean(KEY_AUTO_RECONNECT, true)

    fun setAutoReconnect(ctx: Context, enabled: Boolean) {
        sp(ctx).edit().putBoolean(KEY_AUTO_RECONNECT, enabled).apply()
    }
}
