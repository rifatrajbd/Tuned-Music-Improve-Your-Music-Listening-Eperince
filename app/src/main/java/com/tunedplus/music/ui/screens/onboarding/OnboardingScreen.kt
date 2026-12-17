package com.tunedplus.music.ui.screens.onboarding

import coil.compose.AsyncImage
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.tunedplus.music.R
import com.tunedplus.music.data.settings.SettingsStore
import com.tunedplus.music.data.settings.TunedSettings
import com.tunedplus.music.data.source.JioSaavnSource
import com.tunedplus.music.data.source.LocalMusicSource
import com.tunedplus.music.ui.components.Icon
import com.tunedplus.music.ui.components.Symbol
import com.tunedplus.music.ui.components.Symbols
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val store: SettingsStore,
    private val jioSaavn: JioSaavnSource,
    private val local: LocalMusicSource,
) : ViewModel() {

    val settings: StateFlow<TunedSettings> = store.settings

    /** Instant, network-free seed list — the picker opens with zero loading time. */
    val seedArtists: List<String> = listOf(
        "Arijit Singh", "The Weeknd", "Taylor Swift", "Atif Aslam", "Ed Sheeran", "Dua Lipa",
        "Shreya Ghoshal", "Coldplay", "Billie Eilish", "Eminem", "Drake", "Ariana Grande",
        "Diljit Dosanjh", "AP Dhillon", "Sidhu Moose Wala", "Badshah", "Neha Kakkar",
        "Honey Singh", "Karan Aujla", "Pritam", "A.R. Rahman", "Tanveer Evan", "Habib Wahid",
        "Imagine Dragons", "Adele", "Bruno Mars", "Post Malone", "Justin Bieber", "BTS", "Rihanna",
    )

    private val _searchResults = MutableStateFlow<List<String>>(emptyList())
    val searchResults: StateFlow<List<String>> = _searchResults.asStateFlow()

    /** Artist name → portrait URL. Seed portraits load in the background; names show at once. */
    private val _images = MutableStateFlow<Map<String, String?>>(emptyMap())
    val images: StateFlow<Map<String, String?>> = _images.asStateFlow()

    init {
        viewModelScope.launch {
            // A few at a time so the first rows fill quickly without flooding the provider.
            seedArtists.chunked(6).forEach { batch ->
                val found = batch.map { name ->
                    async { name to runCatching { jioSaavn.searchArtistPick(name)?.second }.getOrNull() }
                }.awaitAll()
                _images.value = _images.value + found
            }
        }
    }

    /** Songs found on the device; null = not scanned yet. */
    private val _deviceSongs = MutableStateFlow<Int?>(null)
    val deviceSongs: StateFlow<Int?> = _deviceSongs.asStateFlow()

    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()

    private var searchJob: Job? = null

    fun search(query: String) {
        searchJob?.cancel()
        if (query.isBlank()) { _searchResults.value = emptyList(); return }
        searchJob = viewModelScope.launch {
            delay(350) // debounce typing
            val found = runCatching { jioSaavn.searchArtists(query) }.getOrDefault(emptyList())
            _images.value = _images.value + found.filter { _images.value[it.first] == null }
            _searchResults.value = found.map { it.first }.distinct()
        }
    }

    /** Turn device music on (after the permission was granted) and count what's there. */
    fun enableDeviceMusic() {
        store.setLocalSyncEnabled(true)
        viewModelScope.launch {
            _scanning.value = true
            _deviceSongs.value = runCatching { local.scan().size }.getOrDefault(0)
            _scanning.value = false
        }
    }

    fun disableDeviceMusic() {
        store.setLocalSyncEnabled(false)
        _deviceSongs.value = null
    }

    fun setHideExplicit(v: Boolean) = store.setHideExplicit(v)
    fun setDynamicColor(v: Boolean) = store.setDynamicColor(v)

    fun finish(selected: Set<String>) = store.completeOnboarding(selected)
}

private const val STEPS = 4

/**
 * First-run setup, Material 3: Welcome → pick artists → your music (device files, explicit
 * filter, wallpaper colors) → ready. A progress bar tracks the steps; Back goes to the previous
 * step. Every choice can be changed later in Settings.
 */
@Composable
fun OnboardingScreen(onDone: () -> Unit, vm: OnboardingViewModel = hiltViewModel()) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    // Picks survive going back and forth between steps.
    val chosen = remember { mutableStateListOf<String>() }
    val extras = remember { mutableStateListOf<String>() }

    BackHandler(enabled = step > 0) { step-- }

    fun finish() { vm.finish(chosen.toSet()); onDone() }

    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        if (step > 0) {
            val progress by androidx.compose.animation.core.animateFloatAsState(
                step / (STEPS - 1).toFloat(), label = "setupProgress",
            )
            androidx.compose.material3.LinearWavyProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
            )
        }

        AnimatedContent(
            targetState = step,
            transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                (slideInHorizontally { w -> dir * w / 4 } + fadeIn())
                    .togetherWith(slideOutHorizontally { w -> -dir * w / 4 } + fadeOut())
            },
            modifier = Modifier.weight(1f).fillMaxWidth(),
            label = "onboardingStep",
        ) { s ->
            when (s) {
                0 -> WelcomeStep()
                1 -> ArtistsStep(vm, chosen, extras)
                2 -> YourMusicStep(vm)
                else -> ReadyStep(chosen.size)
            }
        }

        // Bottom actions
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when (step) {
                0 -> Button(
                    onClick = { step = 1 },
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                ) { Text("Get started") }
                else -> {
                    TextButton(onClick = {
                        if (step == 1) step = 2 else step--
                    }) { Text(if (step == 1) "Skip" else "Back") }
                    Spacer(Modifier.weight(1f))
                    Button(
                        onClick = { if (step < STEPS - 1) step++ else finish() },
                        contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
                    ) {
                        Text(
                            when {
                                step == STEPS - 1 -> "Start listening"
                                step == 1 && chosen.isNotEmpty() -> "Next (${chosen.size})"
                                else -> "Next"
                            }
                        )
                        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                        Icon(
                            if (step == STEPS - 1) Symbols.PlayArrow else Symbols.ArrowForward,
                            contentDescription = null,
                            size = ButtonDefaults.IconSize,
                            filled = true,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AppMark(size: androidx.compose.ui.unit.Dp) {
    Box(Modifier.size(size).clip(MaterialTheme.shapes.extraLarge)) {
        Image(painterResource(R.drawable.ic_launcher_bg), contentDescription = null, modifier = Modifier.fillMaxSize())
        Image(painterResource(R.drawable.ic_launcher_foreground), contentDescription = null, modifier = Modifier.fillMaxSize())
    }
}

@Composable
private fun WelcomeStep() {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        AppMark(112.dp)
        Spacer(Modifier.height(24.dp))
        Text("Welcome to Tuned", style = MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        Text(
            "Music from many sources in one player, with radio that learns your taste.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(32.dp))
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            shape = MaterialTheme.shapes.extraLarge,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Feature(Symbols.Explore, "Radio that gets the vibe", "Up next keeps playing songs like the one you love.")
            Feature(Symbols.Lyrics, "Synced lyrics", "Flip the cover to sing along, line by line.")
            Feature(Symbols.DownloadForOffline, "Offline & device music", "Downloads and your own files, in one library.")
        }
    }
}

@Composable
private fun Feature(icon: Symbol, title: String, body: String) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.size(40.dp),
            ) {
                Box(contentAlignment = Alignment.Center) { Icon(icon, contentDescription = null, filled = true) }
            }
        },
        headlineContent = { Text(title) },
        supportingContent = { Text(body) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ArtistsStep(
    vm: OnboardingViewModel,
    chosen: MutableList<String>,
    extras: MutableList<String>,
) {
    val searchResults by vm.searchResults.collectAsStateWithLifecycle()
    val images by vm.images.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    val keyboard = LocalSoftwareKeyboardController.current

    fun toggle(name: String) {
        if (name in chosen) chosen.remove(name) else {
            chosen.add(name)
            if (name !in vm.seedArtists && name !in extras) extras.add(0, name)
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
        StepHeader("Who do you listen to?", "Pick a few artists. Home and radio start from them.")
        Surface(
            shape = SearchBarDefaults.inputFieldShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
        ) {
            SearchBarDefaults.InputField(
                query = query,
                onQueryChange = { query = it; vm.search(it) },
                onSearch = { keyboard?.hide() },
                expanded = false,
                onExpandedChange = {},
                placeholder = { Text("Search any artist") },
                leadingIcon = { Icon(Symbols.Search, contentDescription = null) },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 96.dp),
            modifier = Modifier.weight(1f).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(top = 4.dp, bottom = 16.dp),
        ) {
            if (searchResults.isNotEmpty()) {
                item(key = "h_results", span = { GridItemSpan(maxLineSpan) }) { ChipGroupLabel("Results") }
                items(searchResults, key = { "r_$it" }) { name ->
                    ArtistTile(name, images[name], name in chosen) { toggle(name) }
                }
            }
            item(key = "h_popular", span = { GridItemSpan(maxLineSpan) }) {
                ChipGroupLabel(if (extras.isEmpty()) "Popular" else "Your picks & popular")
            }
            items((extras + vm.seedArtists).distinct(), key = { "p_$it" }) { name ->
                ArtistTile(name, images[name], name in chosen) { toggle(name) }
            }
        }
    }
}

/** Round artist portrait with name; selected = primary ring + check badge. */
@Composable
private fun ArtistTile(name: String, imageUrl: String?, selected: Boolean, onToggle: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val scale by animateFloatAsState(if (selected) 0.92f else 1f, label = "artistScale")
    Column(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .toggleable(value = selected, role = Role.Checkbox, onValueChange = { onToggle() })
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { scaleX = scale; scaleY = scale }
                    .then(if (selected) Modifier.border(3.dp, scheme.primary, CircleShape).padding(5.dp) else Modifier)
                    .clip(CircleShape)
                    .background(scheme.secondaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                // Initials while the portrait loads, or if there isn't one.
                Text(initials(name), style = MaterialTheme.typography.titleLarge, color = scheme.onSecondaryContainer)
                if (imageUrl != null) {
                    AsyncImage(
                        model = imageUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            if (selected) {
                Surface(
                    color = scheme.primary,
                    contentColor = scheme.onPrimary,
                    shape = CircleShape,
                    border = BorderStroke(2.dp, scheme.surface),
                    modifier = Modifier.align(Alignment.BottomEnd).size(28.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) { Icon(Symbols.Check, contentDescription = null, size = 18.dp) }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            name,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) scheme.primary else scheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

private fun initials(name: String): String =
    name.split(' ', '.', '-').filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }

@Composable
private fun YourMusicStep(vm: OnboardingViewModel) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val deviceSongs by vm.deviceSongs.collectAsStateWithLifecycle()
    val scanning by vm.scanning.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var denied by remember { mutableStateOf(false) }

    val permission = if (Build.VERSION.SDK_INT >= 33) android.Manifest.permission.READ_MEDIA_AUDIO
    else android.Manifest.permission.READ_EXTERNAL_STORAGE
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        denied = !granted
        if (granted) vm.enableDeviceMusic()
    }

    fun setDeviceMusic(on: Boolean) {
        if (!on) { vm.disableDeviceMusic(); return }
        val has = ContextCompat.checkSelfPermission(context, permission) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        if (has) vm.enableDeviceMusic() else launcher.launch(permission)
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
        StepHeader("Your music", "Choose what Tuned plays and how it looks. You can change these in Settings.")
        Spacer(Modifier.height(16.dp))

        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            shape = MaterialTheme.shapes.extraLarge,
            modifier = Modifier.fillMaxWidth(),
        ) {
            SwitchItem(
                icon = Symbols.LibraryMusic,
                title = "Music on this device",
                body = when {
                    scanning -> "Looking for songs…"
                    denied -> "Permission needed to read your audio files"
                    s.localSyncEnabled && deviceSongs != null -> "Found $deviceSongs songs"
                    s.localSyncEnabled -> "Your audio files appear in Library and Offline"
                    else -> "Add the audio files stored on your phone"
                },
                checked = s.localSyncEnabled,
                onChange = ::setDeviceMusic,
            )
            if (scanning) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
            SwitchItem(
                icon = Symbols.Security,
                title = "Hide explicit songs",
                body = "Skip songs marked explicit in search, Home and radio",
                checked = s.hideExplicit,
                onChange = vm::setHideExplicit,
            )
            if (Build.VERSION.SDK_INT >= 31) {
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                SwitchItem(
                    icon = Symbols.Palette,
                    title = "Wallpaper colors",
                    body = "Match the app's colors to your wallpaper",
                    checked = s.dynamicColor,
                    onChange = vm::setDynamicColor,
                )
            }
        }
    }
}

@Composable
private fun SwitchItem(icon: Symbol, title: String, body: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        modifier = Modifier.toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { Icon(icon, contentDescription = null) },
        headlineContent = { Text(title) },
        supportingContent = { Text(body) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
    )
}

@Composable
private fun ReadyStep(artistCount: Int) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            shape = MaterialTheme.shapes.extraLarge,
            modifier = Modifier.size(112.dp),
        ) {
            Box(contentAlignment = Alignment.Center) { Icon(Symbols.CheckCircle, contentDescription = null, size = 56.dp, filled = true) }
        }
        Spacer(Modifier.height(24.dp))
        Text("You're all set", style = MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        Text(
            if (artistCount > 0) "Home is being built around your $artistCount artists. It gets better the more you listen."
            else "Home starts with what's popular and learns from what you play.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun StepHeader(title: String, body: String) {
    Text(title, style = MaterialTheme.typography.headlineMedium)
    Spacer(Modifier.height(8.dp))
    Text(body, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun ChipGroupLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(bottom = 8.dp),
    )
}
