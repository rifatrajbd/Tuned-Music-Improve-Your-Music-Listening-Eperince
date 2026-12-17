package com.tunedplus.music.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tunedplus.music.R

/**
 * A Material Symbols (Rounded) icon. The glyphs come from two small font subsets in res/font
 * (outlined and filled), drawn by ligature name. M3 shows the outlined style by default and the
 * filled style for the selected / active state (selected tab, liked song…).
 *
 * To add an icon: add a [Symbol] below, then re-download both font subsets with its name added
 * to `icon_names` (names comma-separated, alphabetical) and save them over the two files in res/font:
 *   https://fonts.googleapis.com/css2?family=Material+Symbols+Rounded:opsz,wght,FILL,GRAD@24,400,0,0&icon_names=…
 *   (…,FILL… @24,400,1,0 for the filled file). Fetch that CSS with a non-browser User-Agent to get
 *   a .ttf link, and download the font it points to. An icon missing from the font shows as text.
 */
@Immutable
data class Symbol(val ligature: String, val mirrorInRtl: Boolean = false)

object Symbols {
    val Add = Symbol("add")
    val ArrowBack = Symbol("arrow_back", mirrorInRtl = true)
    val ArrowForward = Symbol("arrow_forward", mirrorInRtl = true)
    val AutoFixHigh = Symbol("auto_fix_high")
    val Backup = Symbol("backup")
    val BarChart = Symbol("bar_chart")
    val Bedtime = Symbol("bedtime")
    val Check = Symbol("check")
    val CheckCircle = Symbol("check_circle")
    val Close = Symbol("close")
    val CloudOff = Symbol("cloud_off")
    val Code = Symbol("code")
    val DeleteSweep = Symbol("delete_sweep")
    val Download = Symbol("download")
    val DownloadForOffline = Symbol("download_for_offline")
    val Equalizer = Symbol("equalizer")
    val Explore = Symbol("explore")
    val Favorite = Symbol("favorite")
    val Gavel = Symbol("gavel")
    val GraphicEq = Symbol("graphic_eq")
    val History = Symbol("history")
    val Home = Symbol("home")
    val Info = Symbol("info")
    val KeyboardArrowDown = Symbol("keyboard_arrow_down")
    val Language = Symbol("language")
    val LibraryMusic = Symbol("library_music")
    val Lyrics = Symbol("lyrics")
    val MusicNote = Symbol("music_note")
    val OpenInNew = Symbol("open_in_new", mirrorInRtl = true)
    val Palette = Symbol("palette")
    val Pause = Symbol("pause")
    val Person = Symbol("person")
    val PlayArrow = Symbol("play_arrow")
    val QueueMusic = Symbol("queue_music", mirrorInRtl = true)
    val Repeat = Symbol("repeat")
    val RepeatOne = Symbol("repeat_one")
    val Search = Symbol("search")
    val Security = Symbol("security")
    val Settings = Symbol("settings")
    val Shuffle = Symbol("shuffle")
    val SkipNext = Symbol("skip_next")
    val SkipPrevious = Symbol("skip_previous")
    val Storage = Symbol("storage")
    val Sync = Symbol("sync")
    val SystemUpdate = Symbol("system_update")
    val Tune = Symbol("tune")
    val Verified = Symbol("verified")
    val Delete = Symbol("delete")
    val Edit = Symbol("edit")
    val MoreVert = Symbol("more_vert")
    val NewReleases = Symbol("new_releases")
    val OfflinePin = Symbol("offline_pin")
    val PlaylistAdd = Symbol("playlist_add", mirrorInRtl = true)
    val PlaylistPlay = Symbol("playlist_play", mirrorInRtl = true)
    val Restore = Symbol("restore")
    val Upload = Symbol("upload")
}

private val SymbolsOutlined = FontFamily(Font(R.font.material_symbols_rounded))
private val SymbolsFilled = FontFamily(Font(R.font.material_symbols_rounded_filled))

/**
 * Drop-in for material3's Icon: same defaults (24 dp, tinted with LocalContentColor, so it picks up
 * IconButton / NavigationBar / chip colors and disabled states).
 */
@Composable
fun Icon(
    symbol: Symbol,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
    filled: Boolean = false,
    size: Dp = 24.dp,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // Convert from dp so the glyph ignores the user's font scale, like a vector icon would.
    val fontSize = with(LocalDensity.current) { size.toSp() }
    Text(
        text = symbol.ligature,
        color = tint,
        maxLines = 1,
        softWrap = false,
        style = TextStyle(
            fontFamily = if (filled) SymbolsFilled else SymbolsOutlined,
            fontSize = fontSize,
            lineHeight = fontSize,
            textAlign = TextAlign.Center,
            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
        ),
        modifier = modifier
            .size(size)
            .wrapContentSize(Alignment.Center, unbounded = true)
            .then(if (symbol.mirrorInRtl && rtl) Modifier.graphicsLayer { scaleX = -1f } else Modifier)
            .clearAndSetSemantics { if (contentDescription != null) this.contentDescription = contentDescription },
    )
}
