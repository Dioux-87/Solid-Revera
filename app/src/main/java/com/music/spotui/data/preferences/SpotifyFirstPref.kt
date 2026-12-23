package com.music.spotui.data.preferences

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * The automatic switch from Spotify's stream to the lossless one: the pick starts on Spotify
 * and hands over as soon as an extension source answers. Off (the default): the classic order,
 * the sources are asked first and Spotify only fills in what they have not.
 */
object SpotifyFirstPref {
    private const val KEY = "spotify_first_lossless"

    var on by mutableStateOf(load())
        private set

    private fun load(): Boolean = try {
        com.music.spotui.di.Graph.app
            .getSharedPreferences("settings_prefs", Context.MODE_PRIVATE)
            .getBoolean(KEY, false)
    } catch (e: Throwable) {
        false
    }

    fun set(context: Context, value: Boolean) {
        on = value
        context.getSharedPreferences("settings_prefs", Context.MODE_PRIVATE)
            .edit().putBoolean(KEY, value).apply()
    }
}
