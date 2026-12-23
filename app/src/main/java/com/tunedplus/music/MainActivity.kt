package com.tunedplus.music

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.activity.SystemBarStyle
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import com.tunedplus.music.ui.components.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import kotlinx.coroutines.launch
import com.tunedplus.music.ui.PlayerViewModel
import com.tunedplus.music.ui.components.MiniPlayer
import com.tunedplus.music.ui.navigation.Routes
import com.tunedplus.music.ui.navigation.TopLevelDestination
import com.tunedplus.music.ui.screens.explore.ExploreScreen
import com.tunedplus.music.ui.screens.home.HomeScreen
import com.tunedplus.music.ui.screens.library.LibraryScreen
import com.tunedplus.music.ui.screens.offline.OfflineScreen
import com.tunedplus.music.ui.screens.player.NowPlayingScreen
import androidx.compose.runtime.LaunchedEffect
import com.tunedplus.music.ui.screens.search.SearchScreen
import androidx.compose.foundation.isSystemInDarkTheme
import com.tunedplus.music.data.settings.ThemeMode
import com.tunedplus.music.ui.screens.settings.AboutScreen
import com.tunedplus.music.ui.screens.settings.AppearanceScreen
import com.tunedplus.music.ui.screens.settings.BackupScreen
import com.tunedplus.music.ui.screens.settings.ContentScreen
import com.tunedplus.music.ui.screens.settings.PlayerSettingsScreen
import com.tunedplus.music.ui.screens.settings.PrivacyScreen
import com.tunedplus.music.ui.screens.settings.SettingsScreen
import com.tunedplus.music.ui.screens.settings.SettingsViewModel
import com.tunedplus.music.ui.screens.settings.SourcesScreen
import com.tunedplus.music.ui.screens.settings.StorageScreen
import com.tunedplus.music.ui.theme.TunedTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            val settingsVm: SettingsViewModel = hiltViewModel()
            val settings by settingsVm.settings.collectAsStateWithLifecycle()
            val darkTheme = when (settings.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
            }
            // Status/nav bar icons must follow the *app* theme, not the system one — otherwise
            // choosing Light while the phone is in dark mode leaves white icons on a white bar.
            DisposableEffect(darkTheme) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(
                        android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT,
                    ) { darkTheme },
                    navigationBarStyle = SystemBarStyle.auto(
                        android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT,
                    ) { darkTheme },
                )
                onDispose {}
            }
            // Privacy: block screenshots / screen recording when enabled.
            LaunchedEffect(settings.disableScreenshot) {
                if (settings.disableScreenshot) {
                    window.setFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE, android.view.WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                }
            }
            TunedTheme(
                darkTheme = darkTheme,
                dynamicColor = settings.dynamicColor,
                amoled = settings.pureBlack,
            ) {
                if (!settings.onboardingDone) {
                    com.tunedplus.music.ui.screens.onboarding.OnboardingScreen(onDone = {})
                } else {
                    TunedRoot(startRoute = defaultRoute(settings.defaultTab))
                }
            }
        }
    }
}

private fun defaultRoute(tab: com.tunedplus.music.data.settings.DefaultTab) = when (tab) {
    com.tunedplus.music.data.settings.DefaultTab.HOME -> TopLevelDestination.HOME.route
    com.tunedplus.music.data.settings.DefaultTab.SEARCH -> TopLevelDestination.SEARCH.route
    com.tunedplus.music.data.settings.DefaultTab.LIBRARY -> TopLevelDestination.LIBRARY.route
    com.tunedplus.music.data.settings.DefaultTab.OFFLINE -> TopLevelDestination.OFFLINE.route
}

@Composable
private fun TunedRoot(startRoute: String, player: PlayerViewModel = hiltViewModel()) {
    val navController = rememberNavController()
    val currentTrack by player.currentTrack.collectAsStateWithLifecycle()
    val isPlaying by player.isPlaying.collectAsStateWithLifecycle()
    val isLiked by player.currentIsLiked.collectAsStateWithLifecycle()
    val isDownloaded by player.currentIsDownloaded.collectAsStateWithLifecycle()
    val isDownloading by player.currentIsDownloading.collectAsStateWithLifecycle()
    val hasNext by player.hasNext.collectAsStateWithLifecycle()
    val hasPrevious by player.hasPrevious.collectAsStateWithLifecycle()
    val repeatMode by player.repeatMode.collectAsStateWithLifecycle()
    val sleepEndMs by player.sleepTimerEndMs.collectAsStateWithLifecycle()
    val isOnline by player.isOnline.collectAsStateWithLifecycle()
    val queue by player.queue.collectAsStateWithLifecycle()
    val currentIndex by player.currentIndex.collectAsStateWithLifecycle()
    val loadingMore by player.loadingMore.collectAsStateWithLifecycle()
    var showNowPlaying by rememberSaveable { mutableStateOf(false) }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val isTopLevel = TopLevelDestination.entries.any { it.route == currentRoute }

    // Auto-switch to the Offline tab when the connection drops.
    LaunchedEffect(isOnline) {
        if (!isOnline && currentRoute != TopLevelDestination.OFFLINE.route) {
            navController.navigate(TopLevelDestination.OFFLINE.route) {
                popUpTo(TopLevelDestination.HOME.route)
                launchSingleTop = true
            }
        }
    }

    // Long-pressing a song anywhere opens its menu.
    var menuTarget by remember { mutableStateOf<com.tunedplus.music.core.model.Track?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val uiScope = rememberCoroutineScope()
    fun notify(message: String) {
        uiScope.launch {
            snackbar.currentSnackbarData?.dismiss() // show the newest at once instead of queueing
            snackbar.showSnackbar(message)
        }
    }
    LaunchedEffect(Unit) { player.playbackErrors.collect { notify(it) } }

    var playlistTarget by remember { mutableStateOf<com.tunedplus.music.core.model.Track?>(null) }
    androidx.compose.runtime.CompositionLocalProvider(
        com.tunedplus.music.ui.screens.playlist.LocalTrackLongPress provides { t -> menuTarget = t },
    ) {
    Box(Modifier.fillMaxSize()) {
    Scaffold(
        // Insets are handled per-screen (status bar) and by the bottom bar (nav bar). Leaving
        // Scaffold's defaults on made every sub-screen's TopAppBar pad the status bar twice.
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            Column(Modifier.fillMaxWidth()) {
                // Mini-player lives in the bottom bar so lists get padded for it instead of
                // having their last rows hidden underneath.
                currentTrack?.let { track ->
                    MiniPlayer(
                        track = track,
                        isPlaying = isPlaying,
                        positionFlow = player.positionMs,
                        onPlayPause = player::togglePlayPause,
                        onNext = player::next,
                        hasNext = hasNext,
                        onExpand = { showNowPlaying = true },
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                }
                if (isTopLevel) {
                    // M3 Expressive short navigation bar (Pixel's current bottom bar).
                    ShortNavigationBar {
                        TopLevelDestination.entries.forEach { dest ->
                            ShortNavigationBarItem(
                                selected = currentRoute == dest.route,
                                onClick = {
                                    navController.navigate(dest.route) {
                                        popUpTo(TopLevelDestination.HOME.route) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = { Icon(dest.icon, contentDescription = null, filled = currentRoute == dest.route) },
                                label = { Text(dest.label) },
                            )
                        }
                    }
                } else if (currentTrack != null) {
                    Spacer(Modifier.navigationBarsPadding())
                }
            }
        },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
                // Tell nested Scaffolds the bottom bar already covers the nav-bar inset.
                .consumeWindowInsets(padding),
        ) {
            NavHost(navController = navController, startDestination = startRoute) {
                composable(TopLevelDestination.HOME.route) { TopLevelScreen {
                    HomeScreen(
                        onPlay = { track, _ -> player.startRadio(track) },
                        onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                    )
                } }
                composable(TopLevelDestination.SEARCH.route) { TopLevelScreen {
                    SearchScreen(
                        onPlay = { track, _ -> player.startRadio(track) },
                        onOpenArtist = { navController.navigate(Routes.artist(it.name)) },
                        onOpenAlbum = { navController.navigate(Routes.album(it.title, it.artistName, it.id)) },
                        onOpenMood = { navController.navigate(Routes.explore(it)) },
                    )
                } }
                composable(TopLevelDestination.LIBRARY.route) { TopLevelScreen {
                    LibraryScreen(
                        onPlay = { track, q -> player.play(track, q) },
                        onOpenHistory = { navController.navigate(Routes.HISTORY) },
                        onOpenStats = { navController.navigate(Routes.STATS) },
                        onOpenPlaylist = { id -> navController.navigate(Routes.playlist(id)) },
                    )
                } }
                composable(TopLevelDestination.OFFLINE.route) { TopLevelScreen {
                    OfflineScreen(onPlay = { track, queue -> player.play(track, queue) }, isOnline = isOnline)
                } }
                composable(Routes.EXPLORE, arguments = listOf(optionalArg("mood"))) {
                    ExploreScreen(
                        onPlay = { track, _ -> player.startRadio(track) },
                        onBack = { navController.popBackStack() },
                    )
                }
                composable(Routes.SETTINGS) {
                    SettingsScreen(
                        onBack = { navController.popBackStack() },
                        onOpenAppearance = { navController.navigate(Routes.APPEARANCE) },
                        onOpenContent = { navController.navigate(Routes.CONTENT) },
                        onOpenPlayer = { navController.navigate(Routes.PLAYER_SETTINGS) },
                        onOpenStorage = { navController.navigate(Routes.STORAGE) },
                        onOpenPrivacy = { navController.navigate(Routes.PRIVACY) },
                        onOpenSources = { navController.navigate(Routes.SOURCES) },
                        onOpenBackup = { navController.navigate(Routes.BACKUP) },
                        onOpenAbout = { navController.navigate(Routes.ABOUT) },
                    )
                }
                composable(Routes.ABOUT) { AboutScreen(onBack = { navController.popBackStack() }) }
                composable(Routes.SOURCES) { SourcesScreen(onBack = { navController.popBackStack() }) }
                composable(Routes.APPEARANCE) { AppearanceScreen(onBack = { navController.popBackStack() }) }
                composable(Routes.CONTENT) { ContentScreen(onBack = { navController.popBackStack() }) }
                composable(Routes.PLAYER_SETTINGS) {
                    PlayerSettingsScreen(
                        onBack = { navController.popBackStack() },
                        onOpenHeadphoneEq = { navController.navigate(Routes.HEADPHONE_EQ) },
                    )
                }
                composable(Routes.HEADPHONE_EQ) {
                    com.tunedplus.music.ui.screens.settings.HeadphoneEqScreen(onBack = { navController.popBackStack() })
                }
                composable(Routes.STORAGE) { StorageScreen(onBack = { navController.popBackStack() }) }
                composable(Routes.PRIVACY) { PrivacyScreen(onBack = { navController.popBackStack() }) }
                composable(Routes.BACKUP) { BackupScreen(onBack = { navController.popBackStack() }) }
                composable(Routes.HISTORY) {
                    com.tunedplus.music.ui.screens.stats.HistoryScreen(
                        onPlay = { track, q -> player.play(track, q) },
                        onBack = { navController.popBackStack() },
                    )
                }
                composable(Routes.STATS) {
                    com.tunedplus.music.ui.screens.stats.StatsScreen(
                        onPlay = { track, q -> player.play(track, q) },
                        onBack = { navController.popBackStack() },
                    )
                }
                composable(Routes.ARTIST) {
                    com.tunedplus.music.ui.screens.detail.DetailScreen(
                        isArtist = true,
                        onPlay = { track, q -> player.play(track, q) },
                        onBack = { navController.popBackStack() },
                    )
                }
                composable(Routes.PLAYLIST) {
                    com.tunedplus.music.ui.screens.playlist.PlaylistScreen(
                        onBack = { navController.popBackStack() },
                        onPlay = { track, q -> player.play(track, q) },
                    )
                }
                composable(Routes.ALBUM, arguments = listOf(optionalArg("artist"), optionalArg("id"))) {
                    com.tunedplus.music.ui.screens.detail.DetailScreen(
                        isArtist = false,
                        onPlay = { track, q -> player.play(track, q) },
                        onBack = { navController.popBackStack() },
                    )
                }
            }

        }
    }

    // Full-screen Now Playing overlay (expands from mini-player)
    AnimatedVisibility(
        visible = showNowPlaying && currentTrack != null,
        enter = slideInVertically { it },
        exit = slideOutVertically { it },
    ) {
        // Back minimizes the player. Registered here, when the player opens, so it's the newest
        // back callback and always beats the NavHost's — a handler registered once at startup
        // could end up below it and Back would pop the screen hidden behind the player instead.
        androidx.activity.compose.BackHandler(enabled = showNowPlaying) { showNowPlaying = false }
        currentTrack?.let { track ->
            NowPlayingScreen(
                track = track,
                isPlaying = isPlaying,
                isLiked = isLiked,
                isDownloaded = isDownloaded,
                isDownloading = isDownloading,
                hasNext = hasNext,
                hasPrevious = hasPrevious,
                positionFlow = player.positionMs,
                clock = player.clock,
                repeatMode = repeatMode,
                sleepActive = sleepEndMs != null,
                queue = queue,
                loadingMore = loadingMore,
                currentIndex = currentIndex,
                onJumpTo = player::jumpTo,
                onPlayPause = player::togglePlayPause,
                onNext = player::next,
                onPrevious = player::previous,
                onToggleLike = player::toggleLikeCurrent,
                onToggleDownload = player::toggleDownloadCurrent,
                onCycleRepeat = player::cycleRepeatMode,
                onSetSleepTimer = player::setSleepTimer,
                onSeek = player::seekTo,
                onOpenArtist = { name -> navController.navigate(Routes.artist(name)) },
                onCollapse = { showNowPlaying = false },
                streamDetails = player::streamDetails,
                onAddToPlaylist = { playlistTarget = track },
            )
        }
    }

    // Last in the box, so messages also show over the full-screen player.
    SnackbarHost(
        snackbar,
        Modifier
            .align(Alignment.BottomCenter)
            .navigationBarsPadding()
            // Clear of the mini player and tab bar while they're on screen.
            .padding(bottom = if (showNowPlaying) 8.dp else 152.dp),
    )
    }

    // Update check: a dialog (and a Home banner) when a newer release is out.
    val updates: com.tunedplus.music.ui.components.UpdateViewModel = hiltViewModel()
    // Check whenever the app comes to the foreground (the checker limits itself to hourly).
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_START) updates.checkInBackground()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    com.tunedplus.music.ui.components.UpdatePrompt(updates)
    // Once, when music first plays: ask to be allowed to keep playing after a recents clear.
    com.tunedplus.music.ui.components.BackgroundPlaybackPrompt(isPlaying)

    menuTarget?.let { t ->
        val liked by remember(t.id) { player.isLiked(t) }.collectAsStateWithLifecycle(false)
        val downloaded by remember(t.id) { player.isDownloaded(t) }.collectAsStateWithLifecycle(false)
        val downloading by player.downloadsInProgress.collectAsStateWithLifecycle(emptySet())
        com.tunedplus.music.ui.components.TrackMenuSheet(
            track = t,
            isLiked = liked,
            isDownloaded = downloaded,
            isDownloading = t.id in downloading,
            onPlayNext = { player.playNext(t); notify("Playing next: ${t.title}") },
            onAddToQueue = { player.addToQueue(t); notify("Added to queue: ${t.title}") },
            onToggleLike = { player.toggleLike(t) },
            onToggleDownload = { player.toggleDownload(t) },
            onAddToPlaylist = { playlistTarget = t },
            onOpenArtist = { navController.navigate(Routes.artist(t.artistName)) },
            onOpenAlbum = { navController.navigate(Routes.album(t.albumTitle.orEmpty(), t.artistName)) },
            onDismiss = { menuTarget = null },
        )
    }

    playlistTarget?.let { t ->
        com.tunedplus.music.ui.screens.playlist.AddToPlaylistSheet(track = t, onDismiss = { playlistTarget = null })
    }
    }
}

/** A route argument that may be left out. */
private fun optionalArg(name: String) = navArgument(name) {
    type = NavType.StringType
    nullable = true
    defaultValue = null
}

/** Top-level tabs sit outside a Scaffold, so pad the status bar here; their TopAppBars use zero insets. */
@Composable
private fun TopLevelScreen(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().statusBarsPadding()) { content() }
}
