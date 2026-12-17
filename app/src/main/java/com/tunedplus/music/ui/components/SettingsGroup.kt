package com.tunedplus.music.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Collects the rows of one [SettingsGroup]. */
class SettingsGroupScope {
    internal val items = mutableListOf<@Composable () -> Unit>()
    fun item(content: @Composable () -> Unit) { items += content }
}

/**
 * Android 16 / Pixel-style grouped list: each row is its own tile, 2 dp apart, and only the
 * group's outer corners are fully rounded, so the group reads as one connected card.
 */
@Composable
fun SettingsGroup(
    title: String? = null,
    modifier: Modifier = Modifier,
    build: SettingsGroupScope.() -> Unit,
) {
    val items = SettingsGroupScope().apply(build).items
    if (items.isEmpty()) return
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        if (title != null) {
            Text(
                title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 8.dp),
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items.forEachIndexed { i, content ->
                val outer = 24.dp
                val inner = 4.dp
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(
                        topStart = if (i == 0) outer else inner,
                        topEnd = if (i == 0) outer else inner,
                        bottomStart = if (i == items.lastIndex) outer else inner,
                        bottomEnd = if (i == items.lastIndex) outer else inner,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) { content() }
            }
        }
    }
}

/** Round tinted icon badge, as on the Pixel settings home. */
@Composable
fun IconBadge(symbol: Symbol, container: Color, content: Color, modifier: Modifier = Modifier) {
    Box(
        modifier.size(40.dp).background(container, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(symbol, contentDescription = null, tint = content, size = 22.dp, filled = true)
    }
}

/** Switch with the check / close thumb icons Pixel uses. */
@Composable
fun TunedSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        thumbContent = {
            Icon(
                if (checked) Symbols.Check else Symbols.Close,
                contentDescription = null,
                size = SwitchDefaults.IconSize,
            )
        },
    )
}
