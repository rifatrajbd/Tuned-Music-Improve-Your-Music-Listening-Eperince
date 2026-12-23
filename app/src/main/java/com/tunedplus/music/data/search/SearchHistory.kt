package com.tunedplus.music.data.search

import android.content.Context
import com.tunedplus.music.data.settings.SettingsStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import javax.inject.Inject
import javax.inject.Singleton

/** The last few searches, newest first. Nothing is added while "Pause search history" is on. */
@Singleton
class SearchHistory @Inject constructor(
    @ApplicationContext context: Context,
    private val settings: SettingsStore,
) {
    private val prefs = context.getSharedPreferences("search_history", Context.MODE_PRIVATE)

    private val _recent = MutableStateFlow(load())
    val recent: StateFlow<List<String>> = _recent.asStateFlow()

    fun add(query: String) {
        val q = query.trim()
        if (q.isEmpty() || settings.settings.value.pauseSearchHistory) return
        save((listOf(q) + _recent.value.filterNot { it.equals(q, ignoreCase = true) }).take(MAX))
    }

    fun remove(query: String) = save(_recent.value - query)

    fun clear() = save(emptyList())

    private fun save(list: List<String>) {
        _recent.value = list
        prefs.edit().putString(KEY, JSONArray(list).toString()).apply()
    }

    private fun load(): List<String> = runCatching {
        val a = JSONArray(prefs.getString(KEY, null) ?: "[]")
        (0 until a.length()).map(a::getString)
    }.getOrDefault(emptyList())

    private companion object {
        const val KEY = "recent"
        const val MAX = 10
    }
}
