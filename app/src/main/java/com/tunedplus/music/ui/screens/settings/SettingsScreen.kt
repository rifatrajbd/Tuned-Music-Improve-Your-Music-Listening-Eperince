package com.tunedplus.music.ui.screens.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.tunedplus.music.ui.components.IconBadge
import com.tunedplus.music.ui.components.SettingsGroup
import com.tunedplus.music.ui.components.Symbol
import com.tunedplus.music.ui.components.Symbols

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenAppearance: () -> Unit,
    onOpenContent: () -> Unit,
    onOpenPlayer: () -> Unit,
    onOpenStorage: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onOpenSources: () -> Unit,
    onOpenBackup: () -> Unit,
    onOpenAbout: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    SettingsScaffold("Settings", onBack) { mod ->
        Column(mod) {
            SettingsGroup {
                item { SettingRow(Symbols.Palette, c.primaryContainer, c.onPrimaryContainer, "Appearance", "Theme, dark mode, tabs, lyrics", onOpenAppearance) }
                item { SettingRow(Symbols.Language, c.secondaryContainer, c.onSecondaryContainer, "Content", "Language, country, explicit content", onOpenContent) }
            }
            Spacer(Modifier.height(16.dp))
            SettingsGroup {
                item { SettingRow(Symbols.GraphicEq, c.tertiaryContainer, c.onTertiaryContainer, "Player and audio", "Quality, queue, normalization, equalizer", onOpenPlayer) }
                item { SettingRow(Symbols.Tune, c.primaryContainer, c.onPrimaryContainer, "Music sources", "Enable and configure your providers", onOpenSources) }
            }
            Spacer(Modifier.height(16.dp))
            SettingsGroup {
                item { SettingRow(Symbols.Storage, c.secondaryContainer, c.onSecondaryContainer, "Storage", "Cache and downloads", onOpenStorage) }
                item { SettingRow(Symbols.Security, c.tertiaryContainer, c.onTertiaryContainer, "Privacy", "History, screenshots, lyrics providers", onOpenPrivacy) }
                item { SettingRow(Symbols.Backup, c.primaryContainer, c.onPrimaryContainer, "Backup and restore", "Export or import your library", onOpenBackup) }
            }
            Spacer(Modifier.height(16.dp))
            SettingsGroup {
                item { SettingRow(Symbols.Info, c.surfaceContainerHighest, c.onSurfaceVariant, "About Tuned", "Version, credits and acknowledgements", onOpenAbout) }
            }
        }
    }
}

@Composable
private fun SettingRow(
    icon: Symbol,
    container: Color,
    content: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBadge(icon, container, content)
        Column(Modifier.padding(start = 16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
