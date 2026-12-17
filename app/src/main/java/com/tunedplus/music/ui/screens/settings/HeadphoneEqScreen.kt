package com.tunedplus.music.ui.screens.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.tunedplus.music.data.eq.AutoEqEntry
import com.tunedplus.music.data.eq.AutoEqRepository
import com.tunedplus.music.data.settings.SettingsStore
import com.tunedplus.music.data.settings.TunedSettings
import com.tunedplus.music.playback.audio.EqProfile
import com.tunedplus.music.ui.components.Icon
import com.tunedplus.music.ui.components.Symbols
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class HeadphoneEqViewModel @Inject constructor(
    private val autoEq: AutoEqRepository,
    private val store: SettingsStore,
) : ViewModel() {
    val settings: StateFlow<TunedSettings> = store.settings

    private val _results = MutableStateFlow<List<AutoEqEntry>>(emptyList())
    val results: StateFlow<List<AutoEqEntry>> = _results.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private var searchJob: Job? = null

    fun search(query: String) {
        searchJob?.cancel()
        if (query.isBlank()) { _results.value = emptyList(); return }
        searchJob = viewModelScope.launch {
            delay(250)
            _busy.value = true
            runCatching { autoEq.search(query) }
                .onSuccess { _results.value = it; _error.value = null }
                .onFailure { _error.value = "Couldn't load the headphone list. Check your connection." }
            _busy.value = false
        }
    }

    fun choose(entry: AutoEqEntry) {
        viewModelScope.launch {
            _busy.value = true
            runCatching { autoEq.profile(entry) }
                .onSuccess { text ->
                    if (EqProfile.parse(text) == null) _error.value = "That profile couldn't be read."
                    else { store.setEqProfile(entry.name, text); _error.value = null }
                }
                .onFailure { _error.value = "Couldn't download that profile." }
            _busy.value = false
        }
    }

    fun turnOff() = store.setEqProfile("", "")
}

/** Pick your headphones; Tuned applies their AutoEq correction to everything you play. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HeadphoneEqScreen(onBack: () -> Unit, vm: HeadphoneEqViewModel = hiltViewModel()) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val results by vm.results.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    val keyboard = LocalSoftwareKeyboardController.current
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("Headphone EQ") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Symbols.ArrowBack, contentDescription = "Back") } },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    shape = MaterialTheme.shapes.extraLarge,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Symbols.GraphicEq, contentDescription = null, size = 32.dp, filled = s.eqProfileName.isNotEmpty())
                        Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                            Text(
                                if (s.eqProfileName.isEmpty()) "Off" else s.eqProfileName,
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                if (s.eqProfileName.isEmpty()) "Search for your headphones to make them sound more neutral."
                                else "Correction is applied to everything you play.",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        if (s.eqProfileName.isNotEmpty()) OutlinedButton(onClick = vm::turnOff) { Text("Turn off") }
                    }
                }
            }
            item {
                Surface(
                    shape = SearchBarDefaults.inputFieldShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    SearchBarDefaults.InputField(
                        query = query,
                        onQueryChange = { query = it; vm.search(it) },
                        onSearch = { keyboard?.hide() },
                        expanded = false,
                        onExpandedChange = {},
                        placeholder = { Text("Headphone model, e.g. Galaxy Buds2 Pro") },
                        leadingIcon = { Icon(Symbols.Search, contentDescription = null) },
                        trailingIcon = if (busy) {
                            { LoadingIndicator(Modifier.size(20.dp)) }
                        } else null,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            error?.let { msg ->
                item {
                    Text(
                        msg,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                    )
                }
            }
            items(results, key = { it.path }) { entry ->
                val selected = entry.name == s.eqProfileName
                ListItem(
                    modifier = Modifier.clickable(enabled = !busy) { keyboard?.hide(); vm.choose(entry) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    leadingContent = { Icon(Symbols.Equalizer, contentDescription = null, filled = selected) },
                    headlineContent = { Text(entry.name) },
                    supportingContent = { Text("Measured by ${entry.source}") },
                    trailingContent = if (selected) {
                        { Icon(Symbols.CheckCircle, contentDescription = "Selected", tint = MaterialTheme.colorScheme.primary, filled = true) }
                    } else null,
                )
            }
            item {
                Box(Modifier.fillMaxWidth().padding(24.dp)) {
                    Text(
                        "Profiles from the AutoEq project (MIT license). Several measurements may exist " +
                            "for one model; any of them is a good start.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
