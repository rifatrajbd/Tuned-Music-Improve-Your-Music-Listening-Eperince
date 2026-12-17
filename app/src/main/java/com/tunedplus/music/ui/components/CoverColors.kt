package com.tunedplus.music.ui.components

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The cover's most characteristic color (vibrant first), or null until it's known. */
@Composable
fun rememberCoverColor(url: String?): Color? {
    val context = LocalContext.current
    var color by remember(url) { mutableStateOf(url?.let { coverColorCache[it] }) }
    LaunchedEffect(url) {
        if (url == null || color != null) return@LaunchedEffect
        val result = context.imageLoader.execute(
            ImageRequest.Builder(context).data(url).size(128).allowHardware(false).build()
        )
        val bitmap = ((result as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap ?: return@LaunchedEffect
        color = withContext(Dispatchers.Default) { pick(bitmap) }?.also { coverColorCache[url] = it }
    }
    return color
}

private val coverColorCache = object : LinkedHashMap<String, Color>(64, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Color>?) = size > 200
}

private fun pick(bitmap: Bitmap): Color? {
    val p = Palette.from(bitmap).maximumColorCount(16).generate()
    val swatch = p.vibrantSwatch ?: p.darkVibrantSwatch ?: p.dominantSwatch ?: p.mutedSwatch ?: return null
    return Color(swatch.rgb)
}

/**
 * A dark Material color scheme tinted with [cover], like YouTube Music's player: the background
 * takes the cover's hue, and accents are a light tint of it. Always dark, so text stays readable
 * whatever the app theme is.
 */
fun playerColorScheme(cover: Color): ColorScheme {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(cover.toArgb(), hsl)
    val hue = hsl[0]
    val sat = hsl[1]
    fun tone(lightness: Float, saturation: Float = sat) =
        Color(ColorUtils.HSLToColor(floatArrayOf(hue, saturation.coerceIn(0f, 1f), lightness)))
    val bgSat = (sat * 0.75f).coerceAtMost(0.55f)
    return darkColorScheme(
        primary = tone(0.82f, (sat + 0.1f).coerceAtMost(0.85f)),
        onPrimary = tone(0.14f),
        primaryContainer = tone(0.32f),
        onPrimaryContainer = tone(0.92f),
        secondary = tone(0.80f, sat * 0.4f),
        onSecondary = tone(0.15f, sat * 0.4f),
        secondaryContainer = tone(0.28f, bgSat),
        onSecondaryContainer = tone(0.92f, sat * 0.4f),
        tertiary = tone(0.80f, sat * 0.6f),
        background = tone(0.12f, bgSat),
        onBackground = Color(0xFFF3F3F3),
        surface = tone(0.12f, bgSat),
        onSurface = Color(0xFFF3F3F3),
        surfaceVariant = tone(0.24f, bgSat),
        onSurfaceVariant = tone(0.80f, sat * 0.25f),
        surfaceContainerLowest = tone(0.08f, bgSat),
        surfaceContainerLow = tone(0.14f, bgSat),
        surfaceContainer = tone(0.17f, bgSat),
        surfaceContainerHigh = tone(0.21f, bgSat),
        surfaceContainerHighest = tone(0.25f, bgSat),
        outline = tone(0.55f, sat * 0.3f),
        outlineVariant = tone(0.30f, sat * 0.3f),
        inverseSurface = Color(0xFFF3F3F3),
        inverseOnSurface = tone(0.15f, bgSat),
    )
}
