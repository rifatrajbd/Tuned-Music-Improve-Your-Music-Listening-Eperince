package com.tunedplus.music.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.tunedplus.music.core.model.AudioQuality
import com.tunedplus.music.core.model.SourceType
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

enum class ThemeMode { SYSTEM, LIGHT, DARK }
enum class LyricsPosition { SIDED, LEFT, CENTER, RIGHT }
enum class DefaultTab { HOME, SEARCH, LIBRARY, OFFLINE }
enum class LyricsProvider { LRCLIB, KUGOU }

data class TunedSettings(
    // Appearance
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val pureBlack: Boolean = false,
    val defaultTab: DefaultTab = DefaultTab.HOME,
    val gridBig: Boolean = false,
    val lyricsPosition: LyricsPosition = LyricsPosition.LEFT,
    val squigglySlider: Boolean = false,
    // Content — ISO codes, or ContentLocales.SYSTEM_DEFAULT to follow the device locale.
    val contentLanguage: String = ContentLocales.SYSTEM_DEFAULT,
    val contentCountry: String = ContentLocales.SYSTEM_DEFAULT,
    val hideExplicit: Boolean = false,
    // Player & audio
    val audioQuality: AudioQuality = AudioQuality.LOSSLESS,
    val persistentQueue: Boolean = true,
    val autoLoadMore: Boolean = true,
    val skipSilence: Boolean = false,
    val audioNormalization: Boolean = false,
    val autoSkipOnError: Boolean = true,
    /** Fade out / fade in between songs, in seconds (0 = off, gapless). */
    val crossfadeSec: Int = 0,
    /** Short volume fade when pausing / resuming instead of a hard cut. */
    val fadeOnPause: Boolean = true,
    /** Use a lighter stream on metered (mobile) networks. */
    val dataSaverOnMobile: Boolean = false,
    /** On Wi-Fi (unmetered) always request the highest quality, whatever [audioQuality] says. */
    val bestOnWifi: Boolean = true,
    /** On Wi-Fi, keep recent liked and played songs cached so they play offline. */
    val autoOffline: Boolean = true,
    /** AutoEq headphone correction: model name and its ParametricEQ.txt text ("" = off). */
    val eqProfileName: String = "",
    val eqProfileText: String = "",
    val stopOnTaskClear: Boolean = false,
    // Storage
    val maxCacheMb: Int = 0, // 0 = unlimited
    // Privacy
    val pauseListenHistory: Boolean = false,
    val pauseSearchHistory: Boolean = false,
    val disableScreenshot: Boolean = false,
    val lyricsProvider: LyricsProvider = LyricsProvider.LRCLIB,
    // On-device + providers
    val localSyncEnabled: Boolean = false,
    val sourceEnabled: Map<SourceType, Boolean> = emptyMap(),
    val sourceBaseUrl: Map<SourceType, String> = emptyMap(),
    /** How JioSaavn is reached: jiosaavn.com directly, the API server, or direct with fallback. */
    val jioSaavnMode: JioSaavnMode = JioSaavnMode.AUTO,
    // Onboarding & personalization
    val onboardingDone: Boolean = false,
    val favoriteGenres: Set<String> = emptySet(),
)

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore("tuned_settings")

/** Persisted user settings, mirroring InnerTune's settings structure. */
@Singleton
class SettingsStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _settings = MutableStateFlow(TunedSettings())
    val settings: StateFlow<TunedSettings> = _settings.asStateFlow()

    init {
        scope.launch {
            runCatching { context.dataStore.data.first() }.getOrNull()?.let { _settings.value = it.toSettings() }
        }
    }

    private inline fun <reified E : Enum<E>> Preferences.enum(key: Preferences.Key<String>, default: E): E =
        this[key]?.let { runCatching { enumValueOf<E>(it) }.getOrNull() } ?: default

    private fun Preferences.toSettings(): TunedSettings {
        val enabled = SourceType.entries.mapNotNull { t -> this[booleanPreferencesKey("enabled_${t.name}")]?.let { t to it } }.toMap()
        val urls = SourceType.entries.mapNotNull { t -> this[stringPreferencesKey("url_${t.name}")]?.let { t to it } }.toMap()
        return TunedSettings(
            themeMode = enum(KEY_THEME, ThemeMode.SYSTEM),
            dynamicColor = this[KEY_DYNAMIC] ?: true,
            pureBlack = this[KEY_PURE_BLACK] ?: false,
            defaultTab = enum(KEY_DEFAULT_TAB, DefaultTab.HOME),
            gridBig = this[KEY_GRID_BIG] ?: false,
            lyricsPosition = enum(KEY_LYRICS_POS, LyricsPosition.LEFT),
            squigglySlider = this[KEY_SQUIGGLY] ?: false,
            contentLanguage = this[KEY_LANG] ?: ContentLocales.SYSTEM_DEFAULT,
            contentCountry = this[KEY_COUNTRY] ?: ContentLocales.SYSTEM_DEFAULT,
            hideExplicit = this[KEY_HIDE_EXPLICIT] ?: false,
            audioQuality = enum(KEY_QUALITY, AudioQuality.LOSSLESS),
            persistentQueue = this[KEY_PERSIST_QUEUE] ?: true,
            autoLoadMore = this[KEY_AUTO_LOAD] ?: true,
            skipSilence = this[KEY_SKIP_SILENCE] ?: false,
            audioNormalization = this[KEY_NORMALIZE] ?: false,
            autoSkipOnError = this[KEY_AUTO_SKIP] ?: true,
            crossfadeSec = this[KEY_CROSSFADE] ?: 0,
            fadeOnPause = this[KEY_FADE_PAUSE] ?: true,
            dataSaverOnMobile = this[KEY_DATA_SAVER] ?: false,
            bestOnWifi = this[KEY_BEST_ON_WIFI] ?: true,
            autoOffline = this[KEY_AUTO_OFFLINE] ?: true,
            eqProfileName = this[KEY_EQ_NAME] ?: "",
            eqProfileText = this[KEY_EQ_TEXT] ?: "",
            stopOnTaskClear = this[KEY_STOP_TASK] ?: false,
            maxCacheMb = this[KEY_MAX_CACHE] ?: 0,
            pauseListenHistory = this[KEY_PAUSE_LISTEN] ?: false,
            pauseSearchHistory = this[KEY_PAUSE_SEARCH] ?: false,
            disableScreenshot = this[KEY_DISABLE_SS] ?: false,
            lyricsProvider = enum(KEY_LYRICS_PROVIDER, LyricsProvider.LRCLIB),
            localSyncEnabled = this[KEY_LOCAL_SYNC] ?: false,
            sourceEnabled = enabled,
            sourceBaseUrl = urls,
            jioSaavnMode = enum(KEY_SAAVN_MODE, JioSaavnMode.AUTO),
            onboardingDone = this[KEY_ONBOARDING] ?: false,
            favoriteGenres = this[KEY_GENRES] ?: emptySet(),
        )
    }

    /** Every stored setting as JSON, tagged with its type, for backups. */
    suspend fun exportJson(): org.json.JSONObject {
        val out = org.json.JSONObject()
        context.dataStore.data.first().asMap().forEach { (key, value) ->
            val (type, v) = when (value) {
                is Boolean -> "b" to value
                is Int -> "i" to value
                is Long -> "l" to value
                is Float -> "f" to value.toDouble()
                is Double -> "d" to value
                is String -> "s" to value
                is Set<*> -> "ss" to org.json.JSONArray(value.map { it.toString() })
                else -> return@forEach
            }
            out.put(key.name, org.json.JSONObject().put("t", type).put("v", v))
        }
        return out
    }

    /** Restore settings saved by [exportJson]; unknown or malformed entries are skipped. */
    suspend fun importJson(json: org.json.JSONObject) {
        context.dataStore.edit { prefs ->
            json.keys().forEach { name ->
                val e = json.optJSONObject(name) ?: return@forEach
                runCatching {
                    when (e.getString("t")) {
                        "b" -> prefs[androidx.datastore.preferences.core.booleanPreferencesKey(name)] = e.getBoolean("v")
                        "i" -> prefs[androidx.datastore.preferences.core.intPreferencesKey(name)] = e.getInt("v")
                        "l" -> prefs[androidx.datastore.preferences.core.longPreferencesKey(name)] = e.getLong("v")
                        "f" -> prefs[androidx.datastore.preferences.core.floatPreferencesKey(name)] = e.getDouble("v").toFloat()
                        "d" -> prefs[androidx.datastore.preferences.core.doublePreferencesKey(name)] = e.getDouble("v")
                        "s" -> prefs[androidx.datastore.preferences.core.stringPreferencesKey(name)] = e.getString("v")
                        "ss" -> {
                            val arr = e.getJSONArray("v")
                            prefs[androidx.datastore.preferences.core.stringSetPreferencesKey(name)] =
                                (0 until arr.length()).map { arr.getString(it) }.toSet()
                        }
                    }
                }
            }
        }
        _settings.value = context.dataStore.data.first().toSettings()
    }

    private fun set(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit, update: (TunedSettings) -> TunedSettings) {
        _settings.value = update(_settings.value)
        scope.launch { context.dataStore.edit(block) }
    }

    fun setThemeMode(v: ThemeMode) = set({ it[KEY_THEME] = v.name }) { it.copy(themeMode = v) }
    fun setDynamicColor(v: Boolean) = set({ it[KEY_DYNAMIC] = v }) { it.copy(dynamicColor = v) }
    fun setPureBlack(v: Boolean) = set({ it[KEY_PURE_BLACK] = v }) { it.copy(pureBlack = v) }
    fun setDefaultTab(v: DefaultTab) = set({ it[KEY_DEFAULT_TAB] = v.name }) { it.copy(defaultTab = v) }
    fun setGridBig(v: Boolean) = set({ it[KEY_GRID_BIG] = v }) { it.copy(gridBig = v) }
    fun setLyricsPosition(v: LyricsPosition) = set({ it[KEY_LYRICS_POS] = v.name }) { it.copy(lyricsPosition = v) }
    fun setSquigglySlider(v: Boolean) = set({ it[KEY_SQUIGGLY] = v }) { it.copy(squigglySlider = v) }
    fun setContentLanguage(v: String) = set({ it[KEY_LANG] = v }) { it.copy(contentLanguage = v) }
    fun setContentCountry(v: String) = set({ it[KEY_COUNTRY] = v }) { it.copy(contentCountry = v) }
    fun setHideExplicit(v: Boolean) = set({ it[KEY_HIDE_EXPLICIT] = v }) { it.copy(hideExplicit = v) }
    fun setAudioQuality(v: AudioQuality) = set({ it[KEY_QUALITY] = v.name }) { it.copy(audioQuality = v) }
    fun setPersistentQueue(v: Boolean) = set({ it[KEY_PERSIST_QUEUE] = v }) { it.copy(persistentQueue = v) }
    fun setAutoLoadMore(v: Boolean) = set({ it[KEY_AUTO_LOAD] = v }) { it.copy(autoLoadMore = v) }
    fun setSkipSilence(v: Boolean) = set({ it[KEY_SKIP_SILENCE] = v }) { it.copy(skipSilence = v) }
    fun setAudioNormalization(v: Boolean) = set({ it[KEY_NORMALIZE] = v }) { it.copy(audioNormalization = v) }
    fun setAutoSkipOnError(v: Boolean) = set({ it[KEY_AUTO_SKIP] = v }) { it.copy(autoSkipOnError = v) }
    fun setCrossfadeSec(v: Int) = set({ it[KEY_CROSSFADE] = v }) { it.copy(crossfadeSec = v) }
    fun setFadeOnPause(v: Boolean) = set({ it[KEY_FADE_PAUSE] = v }) { it.copy(fadeOnPause = v) }
    fun setDataSaverOnMobile(v: Boolean) = set({ it[KEY_DATA_SAVER] = v }) { it.copy(dataSaverOnMobile = v) }
    fun setBestOnWifi(v: Boolean) = set({ it[KEY_BEST_ON_WIFI] = v }) { it.copy(bestOnWifi = v) }
    fun setAutoOffline(v: Boolean) = set({ it[KEY_AUTO_OFFLINE] = v }) { it.copy(autoOffline = v) }
    fun setEqProfile(name: String, text: String) = set({ it[KEY_EQ_NAME] = name; it[KEY_EQ_TEXT] = text }) {
        it.copy(eqProfileName = name, eqProfileText = text)
    }
    fun setStopOnTaskClear(v: Boolean) = set({ it[KEY_STOP_TASK] = v }) { it.copy(stopOnTaskClear = v) }
    fun setMaxCacheMb(v: Int) = set({ it[KEY_MAX_CACHE] = v }) { it.copy(maxCacheMb = v) }
    fun setPauseListenHistory(v: Boolean) = set({ it[KEY_PAUSE_LISTEN] = v }) { it.copy(pauseListenHistory = v) }
    fun setPauseSearchHistory(v: Boolean) = set({ it[KEY_PAUSE_SEARCH] = v }) { it.copy(pauseSearchHistory = v) }
    fun setDisableScreenshot(v: Boolean) = set({ it[KEY_DISABLE_SS] = v }) { it.copy(disableScreenshot = v) }
    fun setLyricsProvider(v: LyricsProvider) = set({ it[KEY_LYRICS_PROVIDER] = v.name }) { it.copy(lyricsProvider = v) }
    fun setLocalSyncEnabled(v: Boolean) = set({ it[KEY_LOCAL_SYNC] = v }) { it.copy(localSyncEnabled = v) }
    fun completeOnboarding(genres: Set<String>) = set({
        it[KEY_ONBOARDING] = true; it[KEY_GENRES] = genres
    }) { it.copy(onboardingDone = true, favoriteGenres = genres) }
    fun setFavoriteGenres(genres: Set<String>) = set({ it[KEY_GENRES] = genres }) { it.copy(favoriteGenres = genres) }
    fun setJioSaavnMode(v: JioSaavnMode) = set({ it[KEY_SAAVN_MODE] = v.name }) { it.copy(jioSaavnMode = v) }
    fun setSourceEnabled(t: SourceType, v: Boolean) = set({ it[booleanPreferencesKey("enabled_${t.name}")] = v }) {
        it.copy(sourceEnabled = it.sourceEnabled + (t to v))
    }
    fun setSourceBaseUrl(t: SourceType, v: String) = set({ it[stringPreferencesKey("url_${t.name}")] = v }) {
        it.copy(sourceBaseUrl = it.sourceBaseUrl + (t to v))
    }

    companion object {
        private val KEY_THEME = stringPreferencesKey("theme_mode")
        private val KEY_DYNAMIC = booleanPreferencesKey("dynamic_color")
        private val KEY_PURE_BLACK = booleanPreferencesKey("pure_black")
        private val KEY_DEFAULT_TAB = stringPreferencesKey("default_tab")
        private val KEY_GRID_BIG = booleanPreferencesKey("grid_big")
        private val KEY_LYRICS_POS = stringPreferencesKey("lyrics_pos")
        private val KEY_SQUIGGLY = booleanPreferencesKey("squiggly_slider")
        private val KEY_LANG = stringPreferencesKey("content_language")
        private val KEY_COUNTRY = stringPreferencesKey("content_country")
        private val KEY_HIDE_EXPLICIT = booleanPreferencesKey("hide_explicit")
        private val KEY_QUALITY = stringPreferencesKey("audio_quality")
        private val KEY_PERSIST_QUEUE = booleanPreferencesKey("persistent_queue")
        private val KEY_AUTO_LOAD = booleanPreferencesKey("auto_load_more")
        private val KEY_SKIP_SILENCE = booleanPreferencesKey("skip_silence")
        private val KEY_NORMALIZE = booleanPreferencesKey("audio_normalization")
        private val KEY_AUTO_SKIP = booleanPreferencesKey("auto_skip_on_error")
        private val KEY_STOP_TASK = booleanPreferencesKey("stop_on_task_clear")
        private val KEY_CROSSFADE = intPreferencesKey("crossfade_sec")
        private val KEY_FADE_PAUSE = booleanPreferencesKey("fade_on_pause")
        private val KEY_DATA_SAVER = booleanPreferencesKey("data_saver_mobile")
        private val KEY_BEST_ON_WIFI = booleanPreferencesKey("best_on_wifi")
        private val KEY_AUTO_OFFLINE = booleanPreferencesKey("auto_offline")
        private val KEY_EQ_NAME = stringPreferencesKey("eq_profile_name")
        private val KEY_EQ_TEXT = stringPreferencesKey("eq_profile_text")
        private val KEY_MAX_CACHE = intPreferencesKey("max_cache_mb")
        private val KEY_PAUSE_LISTEN = booleanPreferencesKey("pause_listen_history")
        private val KEY_PAUSE_SEARCH = booleanPreferencesKey("pause_search_history")
        private val KEY_DISABLE_SS = booleanPreferencesKey("disable_screenshot")
        private val KEY_LYRICS_PROVIDER = stringPreferencesKey("lyrics_provider")
        private val KEY_LOCAL_SYNC = booleanPreferencesKey("local_sync")
        private val KEY_SAAVN_MODE = stringPreferencesKey("jiosaavn_mode")
        private val KEY_ONBOARDING = booleanPreferencesKey("onboarding_done")
        private val KEY_GENRES = stringSetPreferencesKey("favorite_genres")
    }
}

/** How the JioSaavn source connects. */
enum class JioSaavnMode(val label: String, val description: String) {
    AUTO("Auto", "jiosaavn.com directly; the API server if that fails"),
    DIRECT("Direct", "Only jiosaavn.com — no third-party server"),
    SERVER("API server", "Only the JioSaavn API server (previous behaviour)"),
}
