package com.music.spotui.data.preferences

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * How long a song waits for an extension source (source matching) before the account player
 * takes over: seconds, [MIN] to [MAX], [DEFAULT] when unset. The pick itself is unchanged —
 * this only widens or narrows the window [com.music.spotui.extensions.Extensions.PICK_AUDIO_MS]
 * gives the extension to answer.
 */
object AudioSearchPref {
    private const val KEY = "audio_search_seconds"
    const val MIN = 5
    const val MAX = 15
    const val DEFAULT = 15

    var seconds by mutableStateOf(load())
        private set

    private fun load(): Int = try {
        com.music.spotui.di.Graph.app
            .getSharedPreferences("settings_prefs", Context.MODE_PRIVATE)
            .getInt(KEY, DEFAULT).coerceIn(MIN, MAX)
    } catch (e: Throwable) {
        DEFAULT
    }

    /** The wait for a just-picked song, milliseconds. */
    val ms: Long get() = seconds.coerceIn(MIN, MAX).toLong() * 1_000L

    fun set(context: Context, value: Int) {
        seconds = value.coerceIn(MIN, MAX)
        context.getSharedPreferences("settings_prefs", Context.MODE_PRIVATE)
            .edit().putInt(KEY, seconds).apply()
    }
}
