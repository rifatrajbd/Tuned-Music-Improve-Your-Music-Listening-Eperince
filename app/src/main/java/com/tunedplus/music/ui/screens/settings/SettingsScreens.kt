package com.tunedplus.music.ui.screens.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tunedplus.music.core.model.AudioQuality
import com.tunedplus.music.core.model.SourceType
import com.tunedplus.music.data.settings.ContentLocales
import com.tunedplus.music.data.settings.DefaultTab
import com.tunedplus.music.data.settings.JioSaavnMode
import com.tunedplus.music.data.settings.LyricsPosition
import com.tunedplus.music.data.settings.LyricsProvider
import com.tunedplus.music.data.settings.ThemeMode
import com.tunedplus.music.ui.components.Icon
import com.tunedplus.music.ui.components.SettingsGroup
import com.tunedplus.music.ui.components.Symbols
import com.tunedplus.music.ui.components.TunedSwitch
import kotlin.math.roundToInt

@Composable
internal fun SettingsScaffold(title: String, onBack: () -> Unit, content: @Composable (Modifier) -> Unit) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                scrollBehavior = scrollBehavior,
                title = { Text(title) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Symbols.ArrowBack, contentDescription = "Back") }
                },
            )
        },
    ) { padding ->
        content(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
        )
    }
}

// ---------------- Appearance ----------------

@Composable
fun AppearanceScreen(onBack: () -> Unit, vm: SettingsViewModel = hiltViewModel()) {
    val s by vm.settings.collectAsStateWithLifecycle()
    SettingsScaffold("Appearance", onBack) { mod ->
        Column(mod) {
            SettingsGroup("Colors") {
                item { SwitchRow("Dynamic color", "Use colors from your wallpaper (Android 12+)", s.dynamicColor, vm::setDynamicColor) }
                item { SwitchRow("Pure black", "True-black background in dark mode", s.pureBlack, vm::setPureBlack) }
            }
            SettingsGroup("Dark theme") {
                item { RadioRow("Follow system", selected = s.themeMode == ThemeMode.SYSTEM) { vm.setThemeMode(ThemeMode.SYSTEM) } }
                item { RadioRow("On", selected = s.themeMode == ThemeMode.DARK) { vm.setThemeMode(ThemeMode.DARK) } }
                item { RadioRow("Off", selected = s.themeMode == ThemeMode.LIGHT) { vm.setThemeMode(ThemeMode.LIGHT) } }
            }
            SettingsGroup("Default open tab") {
                DefaultTab.entries.forEach { t ->
                    item { RadioRow(t.name.lowercase().replaceFirstChar { it.uppercase() }, selected = s.defaultTab == t) { vm.setDefaultTab(t) } }
                }
            }
            SettingsGroup("Grid cell size") {
                item { RadioRow("Small", selected = !s.gridBig) { vm.setGridBig(false) } }
                item { RadioRow("Big", selected = s.gridBig) { vm.setGridBig(true) } }
            }
            SettingsGroup("Lyrics text position") {
                LyricsPosition.entries.forEach { p ->
                    item { RadioRow(p.name.lowercase().replaceFirstChar { it.uppercase() }, selected = s.lyricsPosition == p) { vm.setLyricsPosition(p) } }
                }
            }
        }
    }
}

// ---------------- Content ----------------

@Composable
fun ContentScreen(onBack: () -> Unit, vm: SettingsViewModel = hiltViewModel()) {
    val s by vm.settings.collectAsStateWithLifecycle()
    var pickLanguage by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    var pickCountry by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }

    SettingsScaffold("Content", onBack) { mod ->
        Column(mod) {
            SettingsGroup("Content preferences") {
                item {
                    PickerRow(
                        title = "Default content language",
                        value = ContentLocales.languageName(s.contentLanguage) ?: "System default",
                    ) { pickLanguage = true }
                }
                item {
                    PickerRow(
                        title = "Default content country",
                        value = ContentLocales.countryName(s.contentCountry) ?: "System default",
                    ) { pickCountry = true }
                }
            }
            Footnote("Used for trending music and search results. Changes apply on the next refresh.")
            SettingsGroup {
                item { SwitchRow("Hide explicit", "Hide content marked as explicit", s.hideExplicit, vm::setHideExplicit) }
            }
        }
    }

    if (pickLanguage) {
        LocalePickerDialog(
            title = "Content language",
            options = ContentLocales.LANGUAGES,
            selected = s.contentLanguage,
            onPick = { vm.setContentLanguage(it); pickLanguage = false },
            onDismiss = { pickLanguage = false },
        )
    }
    if (pickCountry) {
        LocalePickerDialog(
            title = "Content country",
            options = ContentLocales.COUNTRIES,
            selected = s.contentCountry,
            onPick = { vm.setContentCountry(it); pickCountry = false },
            onDismiss = { pickCountry = false },
        )
    }
}

@Composable
private fun LocalePickerDialog(
    title: String,
    options: List<Pair<String, String>>,
    selected: String,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth()) {
                item {
                    RadioRow(
                        "System default",
                        selected = options.none { it.first == selected },
                    ) { onPick(ContentLocales.SYSTEM_DEFAULT) }
                }
                items(options.size) { i ->
                    val (code, name) = options[i]
                    RadioRow(name, selected = code == selected) { onPick(code) }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

// ---------------- Player and audio ----------------

@Composable
fun PlayerSettingsScreen(
    onBack: () -> Unit,
    onOpenHeadphoneEq: () -> Unit,
    vm: SettingsViewModel = hiltViewModel(),
) {
    val s by vm.settings.collectAsStateWithLifecycle()
    SettingsScaffold("Player and audio", onBack) { mod ->
        Column(mod) {
            SettingsGroup("Audio quality") {
                listOf(AudioQuality.HI_RES to "Auto / highest available", AudioQuality.HIGH to "High", AudioQuality.NORMAL to "Low")
                    .forEach { (q, d) -> item { RadioRow(q.chipLabel, d, s.audioQuality == q) { vm.setAudioQuality(q) } } }
                item { SwitchRow("Best quality on Wi-Fi", "Always stream the highest quality available on Wi-Fi", s.bestOnWifi, vm::setBestOnWifi) }
                item { SwitchRow("Data saver on mobile data", "Use a lighter stream when not on Wi-Fi", s.dataSaverOnMobile, vm::setDataSaverOnMobile) }
            }
            SettingsGroup("Sound") {
                item { SwitchRow("Audio normalization", "Play every song at the same loudness (−14 LUFS), without clipping", s.audioNormalization, vm::setAudioNormalization) }
                item { PickerRow("Headphone EQ", s.eqProfileName.ifEmpty { "Off" }, onOpenHeadphoneEq) }
            }
            SettingsGroup("Transitions") {
                item { SwitchRow("Fade on pause", "Ease the music out and in when you pause or play", s.fadeOnPause, vm::setFadeOnPause) }
                item { CrossfadeRow(s.crossfadeSec, vm::setCrossfadeSec) }
            }
            SettingsGroup("Queue") {
                item { SwitchRow("Persistent queue", "Restore your last queue when the app starts", s.persistentQueue, vm::setPersistentQueue) }
                item { SwitchRow("Auto load more", "Automatically add more songs when the queue ends", s.autoLoadMore, vm::setAutoLoadMore) }
                item { SwitchRow("Skip silence", "Skip silent parts of tracks", s.skipSilence, vm::setSkipSilence) }
                item { SwitchRow("Auto skip on error", "Ensure your continuous playback experience", s.autoSkipOnError, vm::setAutoSkipOnError) }
                item { SwitchRow("Stop music on task clear", "Stop playback when the app is swiped away", s.stopOnTaskClear, vm::setStopOnTaskClear) }
                item {
                    val context = androidx.compose.ui.platform.LocalContext.current
                    val allowed = com.tunedplus.music.ui.components.rememberBackgroundAllowed()
                    SwitchRow(
                        "Background playback",
                        if (allowed) "Music keeps playing when you clear recent apps"
                        else "Allow Tuned to run in the background so your phone doesn't stop the music",
                        allowed,
                    ) { com.tunedplus.music.ui.components.BackgroundPlayback.request(context) }
                }
            }
        }
    }
}

/** Crossfade length, 0 (gapless) to 12 s. */
@Composable
private fun CrossfadeRow(seconds: Int, onChange: (Int) -> Unit) {
    var value by remember(seconds) { mutableFloatStateOf(seconds.toFloat()) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Crossfade", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Text(
                if (value.roundToInt() == 0) "Off" else "${value.roundToInt()} s",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Text(
            "Fade out the end of a song and fade in the next. Albums played in order stay gapless.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Slider(
            value = value,
            onValueChange = { value = it },
            onValueChangeFinished = { onChange(value.roundToInt()) },
            valueRange = 0f..12f,
            steps = 11,
        )
    }
}

// ---------------- Storage ----------------

@Composable
fun StorageScreen(onBack: () -> Unit, vm: SettingsViewModel = hiltViewModel()) {
    val s by vm.settings.collectAsStateWithLifecycle()
    SettingsScaffold("Storage", onBack) { mod ->
        Column(mod) {
            SettingsGroup("Smart offline") {
                item { SwitchRow("Keep music ready offline", "On Wi-Fi, cache your latest liked and played songs so they play without a connection", s.autoOffline, vm::setAutoOffline) }
            }
            SettingsGroup("Max cache size") {
                listOf(0 to "Unlimited", 512 to "512 MB", 1024 to "1 GB", 4096 to "4 GB", 8192 to "8 GB")
                    .forEach { (mb, label) -> item { RadioRow(label, selected = s.maxCacheMb == mb) { vm.setMaxCacheMb(mb) } } }
            }
            Footnote("Song cache and image cache are managed automatically within the limit above.")
        }
    }
}

// ---------------- Privacy ----------------

@Composable
fun PrivacyScreen(onBack: () -> Unit, vm: SettingsViewModel = hiltViewModel()) {
    val s by vm.settings.collectAsStateWithLifecycle()
    SettingsScaffold("Privacy", onBack) { mod ->
        Column(mod) {
            SettingsGroup("History") {
                item { SwitchRow("Pause listen history", "Stop recording what you play", s.pauseListenHistory, vm::setPauseListenHistory) }
                item { ActionRow("Clear listen history", "Remove every song from your history", vm::clearListenHistory) }
                item { SwitchRow("Pause search history", "Stop saving your searches", s.pauseSearchHistory, vm::setPauseSearchHistory) }
            }
            SettingsGroup("Screen") {
                item { SwitchRow("Disable screenshot", "Block screenshots and screen recording", s.disableScreenshot, vm::setDisableScreenshot) }
            }
            SettingsGroup("Lyrics providers") {
                item { RadioRow("LrcLib", selected = s.lyricsProvider == LyricsProvider.LRCLIB) { vm.setLyricsProvider(LyricsProvider.LRCLIB) } }
                item { RadioRow("KuGou", selected = s.lyricsProvider == LyricsProvider.KUGOU) { vm.setLyricsProvider(LyricsProvider.KUGOU) } }
            }
        }
    }
}

// ---------------- Backup and restore ----------------

@Composable
fun BackupScreen(onBack: () -> Unit, vm: BackupViewModel = hiltViewModel()) {
    val busy by vm.busy.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val create = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> uri?.let(vm::backup) }
    val open = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let(vm::restore) }

    SettingsScaffold("Backup and restore", onBack) { mod ->
        Column(mod) {
            SettingsGroup {
                item {
                    ActionRowNeutral(
                        com.tunedplus.music.ui.components.Symbols.Upload,
                        "Back up",
                        "Save liked songs, playlists, history and settings to a file",
                        enabled = !busy,
                    ) { create.launch(com.tunedplus.music.data.backup.BackupManager.fileName()) }
                }
                item {
                    ActionRowNeutral(
                        com.tunedplus.music.ui.components.Symbols.Restore,
                        "Restore",
                        "Add a backup file's songs, playlists, history and settings to this phone",
                        enabled = !busy,
                    ) { open.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }
                }
            }
            if (busy) {
                Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.Center) {
                    androidx.compose.material3.LoadingIndicator()
                }
            }
            message?.let { Footnote(it) }
            Footnote("Restoring adds to what's already here; nothing is deleted. Downloaded files aren't in the backup, so restored songs stream until you download them again.")
        }
    }
}

@Composable
private fun ActionRowNeutral(
    icon: com.tunedplus.music.ui.components.Symbol,
    title: String,
    subtitle: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.padding(start = 16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ---------------- Music sources (Tuned-specific) ----------------

@Composable
fun SourcesScreen(onBack: () -> Unit, vm: SettingsViewModel = hiltViewModel()) {
    val s by vm.settings.collectAsStateWithLifecycle()
    SettingsScaffold("Music sources", onBack) { mod ->
        Column(mod) {
            SettingsGroup("On-device") {
                item { SwitchRow("Sync local music", "Include audio files stored on this device", s.localSyncEnabled, vm::setLocalSyncEnabled) }
            }
            SettingsGroup("Providers") {
                vm.configurableSources.forEach { type ->
                    item {
                        val enabled = s.sourceEnabled[type] ?: (type == SourceType.YOUTUBE_MUSIC || type == SourceType.JIOSAAVN)
                        val url = s.sourceBaseUrl[type] ?: ""
                        Column {
                            SwitchRow(
                                type.displayName,
                                qualityHint(type) + (if (needsBackend(type)) " · needs backend" else " · ready"),
                                enabled,
                            ) { vm.setSourceEnabled(type, it) }
                            // Only backend-dependent providers expose a URL; the defaults just work.
                            if (enabled && needsBackend(type)) {
                                OutlinedTextField(
                                    url, { vm.setSourceBaseUrl(type, it) }, singleLine = true,
                                    label = { Text("Backend URL") },
                                    shape = MaterialTheme.shapes.large,
                                    modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
                                )
                            }
                        }
                    }
                }
            }
            Footnote("The default providers work automatically. The lossless providers need their own backend URL before they can be turned on.")

            // JioSaavn can be reached directly or through the API server.
            val saavnOn = s.sourceEnabled[SourceType.JIOSAAVN] ?: true
            if (saavnOn) {
                SettingsGroup("JioSaavn connection") {
                    JioSaavnMode.entries.forEach { m ->
                        item { RadioRow(m.label, m.description, s.jioSaavnMode == m) { vm.setJioSaavnMode(m) } }
                    }
                }
            }
        }
    }
}

private fun qualityHint(type: SourceType) = when (type) {
    SourceType.QOBUZ, SourceType.TIDAL -> "Hi-Res"
    SourceType.AMAZON_MUSIC -> "Lossless"
    SourceType.APPLE_MUSIC, SourceType.JIOSAAVN -> "HD"
    else -> "Standard"
}

/** These providers ride on a self-hosted backend and need a URL; the rest work out of the box. */
private fun needsBackend(type: SourceType) = type == SourceType.QOBUZ || type == SourceType.TIDAL ||
    type == SourceType.AMAZON_MUSIC || type == SourceType.APPLE_MUSIC

// ---------------- shared rows (sit inside a SettingsGroup tile) ----------------

@Composable
internal fun Footnote(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 32.dp, end = 32.dp, top = 8.dp),
    )
}

@Composable
internal fun PickerRow(title: String, value: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 16.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun ActionRow(title: String, subtitle: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 16.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun RadioRow(label: String, subtitle: String? = null, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 8.dp, end = 20.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column(Modifier.padding(start = 4.dp, top = 6.dp, bottom = 6.dp)) {
            Text(label, style = MaterialTheme.typography.titleMedium)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TunedSwitch(checked = checked, onCheckedChange = onChange)
    }
}
