package com.tunedplus.music.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.tunedplus.music.core.model.AudioQuality

/**
 * Fidelity badge ("HiFi", "Hi-Res", "HD"…). Lossless tiers use the primary container, lossy tiers
 * an outlined badge, both on the M3 extra-small shape.
 */
@Composable
fun QualityChip(quality: AudioQuality, modifier: Modifier = Modifier) {
    val lossless = quality.lossless
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.extraSmall,
        color = if (lossless) scheme.primaryContainer else Color.Transparent,
        contentColor = if (lossless) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
        border = if (lossless) null else BorderStroke(1.dp, scheme.outline),
    ) {
        Text(
            text = quality.chipLabel,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}
