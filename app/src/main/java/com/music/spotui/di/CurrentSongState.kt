package com.music.spotui.di

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import com.music.spotui.data.entity.SongsModel

class CurrentSongState constructor() {
    private val _title: MutableState<String> = mutableStateOf("")
    val title: State<String> get() = _title

    private val _album: MutableState<String> = mutableStateOf("")
    val album : State<String> get() = _album

    private val _singer: MutableState<String> = mutableStateOf("")
    val singer: State<String> get() = _singer

    private val _coverUri: MutableState<String> = mutableStateOf("")
    val coverUri: State<String> get() = _coverUri

    private val _playingState: MutableState<Boolean> = mutableStateOf(false)
    val playingState: State<Boolean> get() = _playingState

    private val _songIndex: MutableState<Int> = mutableStateOf(0)
    val songIndex : State<Int> get() = _songIndex

    private val _songId: MutableState<Int> = mutableStateOf(0)
    val songId : State<Int> get() = _songId

    // The actual list the user is playing (album tracks, search results, liked
    // songs…). Next/previous operate on THIS, not on a re-derived global feed.
    private val _queue: MutableState<List<SongsModel>> = mutableStateOf(emptyList())
    val queue: State<List<SongsModel>> get() = _queue

    fun updateQueue(queue: List<SongsModel>) {
        // Playback finds the current track by id, and the queue screen keys rows by
        // id, so a track listed twice (e.g. in a playlist) is queued once.
        val songs = queue.distinctBy { it.id }
        _queue.value = songs
    }

    val shuffle = mutableStateOf(false)
    val repeat = mutableStateOf(false)
    val likeState = mutableStateOf(false)

    /**
     * Starts shuffled playback of a full list (the shuffle button on playlist/album/liked
     * screens): the queue becomes that list and shuffle turns on. Spotify shuffles its own
     * context and picks the first track itself; the now-playing state follows the engine
     * (no guessed track shown meanwhile).
     */
    fun startShuffled(songs: List<SongsModel>) {
        if (songs.isEmpty()) return
        shuffle.value = true
        updateQueue(songs)
        SongPlayer.shufflePlay(songs)
    }

    fun updateRepeatState(newRepeatState : Boolean){
        repeat.value = newRepeatState
    }

    /** Sync the play/pause state without touching the rest of the now-playing
     *  metadata — used to reflect the web player's real state (e.g. after the
     *  system notification's pause button) back into the in-app UI. */
    fun updatePlayingState(playing: Boolean) {
        // Dismissed from the mini player: the engine's paused echo must not resurrect it.
        if (dismissedSongId >= 0 && _title.value.isBlank() && !playing) return
        if (playing) dismissedSongId = -1
        _playingState.value = playing
    }

    /** The song the user dismissed (the Expressive mini player's close): its paused echoes are ignored. */
    private var dismissedSongId = -1

    /** Stops showing the current song in the mini player (the playback pause is the caller's job). */
    fun dismissCurrent() {
        dismissedSongId = _songId.value
        _coverUri.value = ""
        _title.value = ""
        _album.value = ""
        _singer.value = ""
        _playingState.value = false
        _songIndex.value = 0
        _songId.value = 0
        likeState.value = false
    }

    fun updateLikeState(newLikeState : Boolean){
        likeState.value = newLikeState
    }

    fun updateSongState(coverUri: String, title: String, singer: String, playingState: Boolean, songId : Int, songIndex : Int, album : String) {
        // A dismissed song stays dismissed while the engine only echoes it paused; playing it
        // again (or any other song) clears the dismissal.
        if (dismissedSongId >= 0 && songId == dismissedSongId && !playingState && title.isNotBlank()) return
        if (playingState || songId != dismissedSongId) dismissedSongId = -1
        _coverUri.value = coverUri
        _title.value = title
        _album.value = album
        _singer.value = singer
        _playingState.value = playingState
        _songIndex.value = songIndex
        _songId.value = songId
    }
}
