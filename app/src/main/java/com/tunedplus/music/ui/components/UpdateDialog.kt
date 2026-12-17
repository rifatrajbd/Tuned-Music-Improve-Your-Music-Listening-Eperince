package com.tunedplus.music.ui.components

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tunedplus.music.BuildConfig
import com.tunedplus.music.data.update.UpdateChecker
import com.tunedplus.music.data.update.UpdateInfo
import com.tunedplus.music.data.update.UpdateDownload
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class UpdateViewModel @Inject constructor(
    private val checker: UpdateChecker,
) : ViewModel() {
    val available: StateFlow<UpdateInfo?> = checker.available
    val prompt: StateFlow<Boolean> = checker.prompt
    val download: StateFlow<UpdateDownload> = checker.download

    private val _status = MutableStateFlow<String?>(null)
    /** Result of a manual check, for the About screen. */
    val status: StateFlow<String?> = _status

    fun checkInBackground() { viewModelScope.launch { checker.checkInBackground() } }

    fun checkNow() {
        viewModelScope.launch {
            _status.value = "Checking…"
            _status.value = runCatching { checker.checkNow() }.fold(
                onSuccess = { if (it == null) "You have the latest version (${BuildConfig.VERSION_NAME})." else null },
                onFailure = { "Couldn't check for updates: ${it.message ?: "no connection"}" },
            )
        }
    }

    // The download outlives the screen: run it in the checker's own work, not viewModelScope.
    fun update() { appScope.launch { checker.downloadAndInstall() } }
    fun later() = checker.snooze()
    fun showDialog() = checker.showPrompt()

    private companion object {
        val appScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main)
    }
}

/** Shows the update dialog when the checker asks for it; place once near the app's root. */
@Composable
fun UpdatePrompt(viewModel: UpdateViewModel) {
    val info by viewModel.available.collectAsStateWithLifecycle()
    val prompt by viewModel.prompt.collectAsStateWithLifecycle()
    val download by viewModel.download.collectAsStateWithLifecycle()
    val current = info
    if (prompt && current != null) {
        UpdateDialog(current, download, onUpdate = viewModel::update, onLater = viewModel::later)
    }
}

/** "Tuned x.y.z is available" with its release notes, an Update button and download progress. */
@Composable
fun UpdateDialog(info: UpdateInfo, download: UpdateDownload, onUpdate: () -> Unit, onLater: () -> Unit) {
    val running = download is UpdateDownload.Running
    AlertDialog(
        onDismissRequest = { if (!running) onLater() },
        icon = { Icon(Symbols.NewReleases, contentDescription = null) },
        title = { Text("Tuned ${info.version} is available") },
        text = {
            Column {
                Text(
                    if (info.notes.isBlank()) "You have ${BuildConfig.VERSION_NAME}." else "You have ${BuildConfig.VERSION_NAME}. What's new:",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    // Release notes are Markdown; strip the heaviest syntax for a plain dialog.
                    info.notes
                        .replace(Regex("""(?m)^#{1,6}\s*"""), "")
                        .replace("**", "")
                        .replace(Regex("""(?m)^>\s*"""), "")
                        .trim()
                        .ifBlank { "A new version of Tuned is ready, with fixes and improvements." },
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f, fill = false).heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                )
                when (download) {
                    is UpdateDownload.Running -> {
                        Spacer(Modifier.height(16.dp))
                        val p = download.progress
                        if (p != null) LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                        else LinearProgressIndicator(Modifier.fillMaxWidth())
                        Spacer(Modifier.height(6.dp))
                        Text(
                            if (p != null) "Downloading… ${(p * 100).toInt()}%" else "Downloading…",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                    is UpdateDownload.Failed -> {
                        Spacer(Modifier.height(12.dp))
                        Text(download.message, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.error)
                    }
                    UpdateDownload.Idle -> Unit
                }
            }
        },
        confirmButton = {
            Button(onClick = onUpdate, enabled = !running) { Text(if (download is UpdateDownload.Failed) "Try again" else "Update") }
        },
        dismissButton = { TextButton(onClick = onLater, enabled = !running) { Text("Later") } },
    )
}

/** A slim card suggesting the update; stays on Home until you update. */
@Composable
fun UpdateBanner(viewModel: UpdateViewModel, modifier: Modifier = Modifier) {
    val info by viewModel.available.collectAsStateWithLifecycle()
    val download by viewModel.download.collectAsStateWithLifecycle()
    val current = info ?: return
    Surface(
        onClick = viewModel::showDialog,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shape = MaterialTheme.shapes.large,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Symbols.NewReleases, contentDescription = null)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Update available", style = MaterialTheme.typography.titleSmall)
                Text(
                    if (download is UpdateDownload.Running) "Downloading Tuned ${current.version}…"
                    else "Tuned ${current.version} is ready to install",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            FilledTonalButton(
                onClick = viewModel::update,
                enabled = download !is UpdateDownload.Running,
            ) { Text("Update") }
        }
    }
}
