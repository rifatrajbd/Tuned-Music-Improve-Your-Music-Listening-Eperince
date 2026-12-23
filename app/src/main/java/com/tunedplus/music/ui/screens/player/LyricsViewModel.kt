package com.tunedplus.music.ui.screens.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tunedplus.music.core.model.LyricLine
import com.tunedplus.music.core.model.Lyrics
import com.tunedplus.music.core.model.Track
import com.tunedplus.music.core.model.UiState
import com.tunedplus.music.data.db.LyricsDao
import com.tunedplus.music.data.db.LyricsEntity
import com.tunedplus.music.data.lyrics.LrcLibService
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Lyrics with an InnerTune-style disk cache: first look in Room (instant, works offline), only
 * then hit the network — and persist the result (including confirmed misses) so each song is
 * fetched at most once.
 */
@HiltViewModel
class LyricsViewModel @Inject constructor(
    private val lrcLib: LrcLibService,
    private val lyricsDao: LyricsDao,
    settings: com.tunedplus.music.data.settings.SettingsStore,
    @dagger.hilt.android.qualifiers.ApplicationContext context: android.content.Context,
) : ViewModel() {

    /**
     * Per-song timing fix, in ms: how far the song runs ahead of its lyrics. Music videos often
     * start with an intro the album version doesn't have, so their lyrics would run early.
     */
    private val offsets = context.getSharedPreferences("lyrics_offsets", android.content.Context.MODE_PRIVATE)
    private val _offsetMs = MutableStateFlow(0L)
    val offsetMs: StateFlow<Long> = _offsetMs.asStateFlow()

    /** The listener long-pressed [line] while it is being sung at [positionMs]: line it up. */
    fun syncTo(track: Track, line: LyricLine, positionMs: Long) {
        if (line.startMs < 0) return
        val offset = positionMs - line.startMs
        _offsetMs.value = offset
        offsets.edit().apply { if (offset == 0L) remove(track.id) else putLong(track.id, offset) }.apply()
    }

    fun resetOffset(track: Track) {
        _offsetMs.value = 0L
        offsets.edit().remove(track.id).apply()
    }

    val lyricsPosition = settings.settings.value.lyricsPosition

    private val _state = MutableStateFlow<UiState<Lyrics>>(UiState.Loading)
    val state: StateFlow<UiState<Lyrics>> = _state.asStateFlow()

    private var loadedFor: String? = null

    /** [lengthMs] is the playing audio's real length: a video's own length can belong to another cut. */
    fun load(track: Track, lengthMs: Long) {
        if (loadedFor == track.id) return
        loadedFor = track.id
        _state.value = UiState.Loading
        _offsetMs.value = offsets.getLong(track.id, 0L)
        viewModelScope.launch {
            // 1) Disk cache — instant and offline-friendly.
            val cached = runCatching { lyricsDao.byId(track.id) }.getOrNull()
            if (cached != null) {
                // Re-fetch cached misses after a day; a song may gain lyrics on LrcLib later.
                val missExpired = cached.content.isEmpty() &&
                    (System.currentTimeMillis() - cached.fetchedAt > MISS_TTL_MS || cached.fetchedAt < BETTER_MATCHING_SINCE)
                // Plain text saved before timed lyrics were preferred: look once more.
                val maybeTimedNow = !cached.synced && cached.fetchedAt < TIMED_PREFERRED_SINCE
                if (!missExpired && !maybeTimedNow) {
                    _state.value = cached.toUiState()
                    return@launch
                }
            }

            // 2) Network, then persist whatever we learned (hit or miss).
            val result = runCatching {
                lrcLib.fetch(if (lengthMs > 0) track.copy(durationMs = lengthMs) else track)
            }
            if (loadedFor != track.id) return@launch // user already skipped to another song
            val lyrics = result.getOrNull()
            if (lyrics == null && cached != null && cached.content.isNotEmpty()) {
                _state.value = cached.toUiState() // nothing better: keep what we have
                return@launch
            }
            if (result.isFailure) {
                // Offline, say. That's not "no lyrics": don't save it, and try again next time.
                loadedFor = null
                _state.value = UiState.Error("Couldn't load lyrics")
                return@launch
            }
            _state.value = if (lyrics == null) UiState.Empty else UiState.Success(lyrics)
            runCatching {
                lyricsDao.upsert(
                    LyricsEntity(
                        songId = track.id,
                        content = lyrics?.raw.orEmpty(),
                        synced = lyrics?.synced ?: false,
                        sourceName = lyrics?.sourceName ?: "",
                    )
                )
            }
        }
    }

    private fun LyricsEntity.toUiState(): UiState<Lyrics> = when {
        content.isEmpty() -> UiState.Empty
        synced -> UiState.Success(
            Lyrics(LrcLibService.parseLrc(content), synced = true, sourceName = sourceName, raw = content)
        )
        else -> UiState.Success(
            Lyrics(content.lines().map { LyricLine(-1, it) }, synced = false, sourceName = sourceName, raw = content)
        )
    }

    companion object {
        private const val MISS_TTL_MS = 24 * 60 * 60 * 1000L
        /** Misses saved before YouTube titles were cleaned up (0.8.3) get one more try. */
        private const val BETTER_MATCHING_SINCE = 1_797_552_000_000L // 2026-12-18
        private const val TIMED_PREFERRED_SINCE = 1_798_329_600_000L // 2026-12-27
    }
}
