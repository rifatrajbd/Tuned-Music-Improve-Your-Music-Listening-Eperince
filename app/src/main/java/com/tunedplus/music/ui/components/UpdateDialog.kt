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
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tunedplus.music.BuildConfig
import com.tunedplus.music.data.update.UpdateChecker
import com.tunedplus.music.data.update.UpdateInfo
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

    fun dismiss() = checker.dismiss()
}

/** "Tuned x.y.z is available" with its release notes and a download button. */
@Composable
fun UpdateDialog(info: UpdateInfo, onDismiss: () -> Unit) {
    val uri = LocalUriHandler.current
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Symbols.NewReleases, contentDescription = null) },
        title = { Text("Tuned ${info.version} is available") },
        text = {
            Text(
                // Release notes are Markdown; strip the heaviest syntax for a plain dialog.
                info.notes
                    .replace(Regex("""(?m)^#{1,6}\s*"""), "")
                    .replace("**", "")
                    .replace(Regex("""(?m)^>\s*"""), "")
                    .trim()
                    .ifBlank { "A new version of Tuned is ready to download." },
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
            )
        },
        confirmButton = {
            TextButton(onClick = { uri.openUri(info.apkUrl ?: info.pageUrl); onDismiss() }) { Text("Download") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Later") } },
    )
}
