package com.tunedplus.music.ui.navigation

import android.net.Uri
import com.tunedplus.music.ui.components.Symbol
import com.tunedplus.music.ui.components.Symbols

/** Top-level tabs shown in the bottom navigation bar. */
enum class TopLevelDestination(
    val route: String,
    val label: String,
    val icon: Symbol,
) {
    HOME("home", "Home", Symbols.Home),
    SEARCH("search", "Search", Symbols.Search),
    LIBRARY("library", "Library", Symbols.LibraryMusic),
    OFFLINE("offline", "Offline", Symbols.DownloadForOffline),
}

object Routes {
    const val NOW_PLAYING = "now_playing"
    const val EXPLORE = "explore?mood={mood}"
    const val SETTINGS = "settings"
    const val ABOUT = "about"
    const val SOURCES = "sources"
    const val APPEARANCE = "appearance"
    const val CONTENT = "content"
    const val PLAYER_SETTINGS = "player_settings"
    const val HEADPHONE_EQ = "headphone_eq"
    const val STORAGE = "storage"
    const val PRIVACY = "privacy"
    const val BACKUP = "backup"
    const val HISTORY = "history"
    const val STATS = "stats"
    const val ARTIST = "artist/{name}"
    const val ALBUM = "album/{name}?artist={artist}&id={id}"
    const val PLAYLIST = "playlist/{id}"

    fun explore(mood: String) = "explore?mood=" + Uri.encode(mood)
    fun artist(name: String) = "artist/" + Uri.encode(name)

    /** [id] is the source's album id when known; without it the album is found by name. */
    fun album(name: String, artist: String, id: String? = null) =
        "album/" + Uri.encode(name) + "?artist=" + Uri.encode(artist) + (id?.let { "&id=" + Uri.encode(it) } ?: "")
    fun playlist(id: Long) = "playlist/$id"
}
