package com.tunedplus.music.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.tunedplus.music.R

/**
 * Google Sans Flex, the typeface of Pixel's Material 3 Expressive UI (SIL Open Font License),
 * bundled as static instances in res/font so it works offline. Text uses the standard cut;
 * display and headline roles use the rounded cut (ROND 100) like Pixel's expressive headers.
 */
val GoogleSans = FontFamily(
    Font(R.font.google_sans_400, FontWeight.Normal),
    Font(R.font.google_sans_500, FontWeight.Medium),
    Font(R.font.google_sans_600, FontWeight.SemiBold),
    Font(R.font.google_sans_700, FontWeight.Bold),
)

val GoogleSansRounded = FontFamily(
    Font(R.font.google_sans_rounded_600, FontWeight.Normal),
    Font(R.font.google_sans_rounded_600, FontWeight.Medium),
    Font(R.font.google_sans_rounded_600, FontWeight.SemiBold),
    Font(R.font.google_sans_rounded_700, FontWeight.Bold),
)

private val base = Typography()

private fun TextStyle.sans() = copy(fontFamily = GoogleSans)
private fun TextStyle.rounded() = copy(fontFamily = GoogleSansRounded)
private fun TextStyle.headline() = rounded()

/** The M3 type scale (plus its Expressive "emphasized" roles) set in Google Sans Flex. */
val TunedTypography = Typography(
    displayLarge = base.displayLarge.headline(),
    displayMedium = base.displayMedium.headline(),
    displaySmall = base.displaySmall.headline(),
    headlineLarge = base.headlineLarge.headline(),
    headlineMedium = base.headlineMedium.headline(),
    headlineSmall = base.headlineSmall.headline(),
    titleLarge = base.titleLarge.sans().copy(fontWeight = FontWeight.Medium),
    titleMedium = base.titleMedium.sans(),
    titleSmall = base.titleSmall.sans(),
    bodyLarge = base.bodyLarge.sans(),
    bodyMedium = base.bodyMedium.sans(),
    bodySmall = base.bodySmall.sans(),
    labelLarge = base.labelLarge.sans(),
    labelMedium = base.labelMedium.sans(),
    labelSmall = base.labelSmall.sans(),
    displayLargeEmphasized = base.displayLargeEmphasized.headline(),
    displayMediumEmphasized = base.displayMediumEmphasized.headline(),
    displaySmallEmphasized = base.displaySmallEmphasized.headline(),
    headlineLargeEmphasized = base.headlineLargeEmphasized.headline(),
    headlineMediumEmphasized = base.headlineMediumEmphasized.headline(),
    headlineSmallEmphasized = base.headlineSmallEmphasized.headline(),
    titleLargeEmphasized = base.titleLargeEmphasized.sans(),
    titleMediumEmphasized = base.titleMediumEmphasized.sans(),
    titleSmallEmphasized = base.titleSmallEmphasized.sans(),
    bodyLargeEmphasized = base.bodyLargeEmphasized.sans(),
    bodyMediumEmphasized = base.bodyMediumEmphasized.sans(),
    bodySmallEmphasized = base.bodySmallEmphasized.sans(),
    labelLargeEmphasized = base.labelLargeEmphasized.sans(),
    labelMediumEmphasized = base.labelMediumEmphasized.sans(),
    labelSmallEmphasized = base.labelSmallEmphasized.sans(),
)
