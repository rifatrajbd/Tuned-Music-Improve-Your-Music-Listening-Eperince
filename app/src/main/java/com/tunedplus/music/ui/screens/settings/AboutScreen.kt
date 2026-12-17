package com.tunedplus.music.ui.screens.settings

import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.material3.TopAppBarDefaults
import com.tunedplus.music.ui.components.Icon
import com.tunedplus.music.ui.components.Symbols
import com.tunedplus.music.ui.components.Symbol
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.tunedplus.music.BuildConfig
import com.tunedplus.music.R

private const val REPO_URL = "https://github.com/rifatrajbd/Tuned-Music-Improve-Your-Music-Listening-Eperince"
private const val RELEASES_URL = "$REPO_URL/releases"
private const val AUTHOR_URL = "https://github.com/rifatrajbd"
private const val INNERTUNE_URL = "https://github.com/z-huang/InnerTune"

/** About page: app identity, project links, the libraries Tuned is built on, and a disclaimer. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AboutScreen(
    onBack: () -> Unit,
    updates: com.tunedplus.music.ui.components.UpdateViewModel = androidx.hilt.navigation.compose.hiltViewModel(),
) {
    val updateStatus by updates.status.collectAsStateWithLifecycle()
    val uri = LocalUriHandler.current
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                scrollBehavior = scrollBehavior,
                title = { Text("About") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Symbols.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Identity
            Card(
                shape = MaterialTheme.shapes.extraLarge,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.size(88.dp).clip(MaterialTheme.shapes.extraLarge)) {
                        Image(painterResource(R.drawable.ic_launcher_bg), contentDescription = null, modifier = Modifier.fillMaxSize())
                        Image(painterResource(R.drawable.ic_launcher_foreground), contentDescription = null, modifier = Modifier.fillMaxSize())
                    }
                    Spacer(Modifier.height(12.dp))
                    Text("Tuned", style = MaterialTheme.typography.headlineMedium)
                    Spacer(Modifier.height(8.dp))
                    AssistChip(
                        onClick = { uri.openUri(RELEASES_URL) },
                        label = { Text("Version ${BuildConfig.VERSION_NAME}") },
                        leadingIcon = { Icon(Symbols.Verified, contentDescription = null, size = AssistChipDefaults.IconSize) },
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "A multi-source Material 3 music player with a pluggable provider core.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(20.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = updates::checkNow) {
                            Icon(Symbols.SystemUpdate, contentDescription = null, size = 18.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("Check for updates")
                        }
                        OutlinedButton(onClick = { uri.openUri(RELEASES_URL) }) { Text("Changelog") }
                    }
                    updateStatus?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 12.dp),
                        )
                    }
                }
            }

            // Project
            Section("Project") {
                LinkItem(Symbols.Person, "Author", "rifatrajbd") { uri.openUri(AUTHOR_URL) }
                LinkItem(Symbols.Code, "Source code", "github.com/rifatrajbd/Tuned-Music") { uri.openUri(REPO_URL) }
                LinkItem(Symbols.Gavel, "License", "For personal & educational use", null)
                LinkItem(Symbols.Favorite, "Inspired by InnerTune", "z-huang") { uri.openUri(INNERTUNE_URL) }
            }

            // Built with
            Section("Built with") {
                FlowRow(
                    Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        "Media3 / ExoPlayer", "Jetpack Compose", "Material 3",
                        "Room", "Hilt", "Coil", "NewPipe Extractor",
                    ).forEach { SuggestionChip(onClick = {}, label = { Text(it) }) }
                }
            }

            Text(
                "Tuned is a player shell for personal, educational use. It bundles no content " +
                    "or credentials. Respect the terms of any service you connect it to.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
        )
        content()
    }
}

@Composable
private fun LinkItem(icon: Symbol, title: String, detail: String, onClick: (() -> Unit)?) {
    ListItem(
        modifier = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { Icon(icon, contentDescription = null) },
        headlineContent = { Text(title) },
        supportingContent = { Text(detail) },
        trailingContent = if (onClick != null) {
            { Icon(Symbols.OpenInNew, contentDescription = null) }
        } else null,
    )
}
