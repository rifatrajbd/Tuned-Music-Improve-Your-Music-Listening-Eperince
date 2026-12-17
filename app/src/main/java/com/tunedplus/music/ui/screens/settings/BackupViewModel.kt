package com.tunedplus.music.ui.screens.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.tunedplus.music.data.backup.BackupManager
import com.tunedplus.music.data.backup.BackupSummary
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class BackupViewModel @Inject constructor(
    private val manager: BackupManager,
) : ViewModel() {
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    fun backup(uri: Uri) = run("Backed up") { manager.backup(uri) }
    fun restore(uri: Uri) = run("Restored") { manager.restore(uri) }

    private fun run(done: String, block: suspend () -> BackupSummary) {
        viewModelScope.launch {
            _busy.value = true
            _message.value = runCatching { block() }.fold(
                onSuccess = { s ->
                    "$done ${s.songs} songs (${s.liked} liked), ${s.playlists} playlists and ${s.plays} plays, plus your settings."
                },
                onFailure = { "Didn't work: ${it.message ?: "unknown error"}" },
            )
            _busy.value = false
        }
    }
}
