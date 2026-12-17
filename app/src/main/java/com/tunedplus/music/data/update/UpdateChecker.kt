package com.tunedplus.music.data.update

import android.content.Context
import com.tunedplus.music.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/** A newer release on GitHub. */
data class UpdateInfo(
    val version: String,
    val notes: String,
    /** Direct link to the release's APK, or null if it has none. */
    val apkUrl: String?,
    val pageUrl: String,
)

/**
 * Checks the GitHub releases of the Tuned repo for a newer version. Tuned is installed from an
 * APK, so this is how people hear about updates. Checks at most every 12 hours on its own; the
 * About screen can check any time.
 */
@Singleton
class UpdateChecker @Inject constructor(
    @ApplicationContext private val context: Context,
    private val client: OkHttpClient,
) {
    private val prefs by lazy { context.getSharedPreferences("updates", Context.MODE_PRIVATE) }

    private val _available = MutableStateFlow<UpdateInfo?>(null)
    /** A newer release found by the last check, until the user dismisses it. */
    val available: StateFlow<UpdateInfo?> = _available

    /** Automatic check: skipped if one ran recently or the found version was dismissed. */
    suspend fun checkInBackground() {
        val now = System.currentTimeMillis()
        if (now - prefs.getLong(KEY_LAST, 0) < 12 * 60 * 60 * 1000L) return
        prefs.edit().putLong(KEY_LAST, now).apply()
        val info = runCatching { fetchLatest() }.getOrNull() ?: return
        if (info.version != prefs.getString(KEY_DISMISSED, null)) _available.value = info
    }

    /** Manual check. Returns the newer release, or null when this is the latest version. */
    suspend fun checkNow(): UpdateInfo? = fetchLatest().also { _available.value = it }

    fun dismiss() {
        _available.value?.let { prefs.edit().putString(KEY_DISMISSED, it.version).apply() }
        _available.value = null
    }

    private suspend fun fetchLatest(): UpdateInfo? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("https://api.github.com/repos/$REPO/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .build()
        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) throw java.io.IOException("GitHub answered ${resp.code}")
            val json = JSONObject(resp.body?.string().orEmpty())
            val tag = json.optString("tag_name").removePrefix("v")
            if (!isNewer(tag, BuildConfig.VERSION_NAME)) return@use null
            val assets = json.optJSONArray("assets")
            val apk = (0 until (assets?.length() ?: 0))
                .map { assets!!.getJSONObject(it) }
                .firstOrNull { it.optString("name").endsWith(".apk", ignoreCase = true) }
                ?.optString("browser_download_url")
            UpdateInfo(
                version = tag,
                notes = json.optString("body"),
                apkUrl = apk,
                pageUrl = json.optString("html_url", "https://github.com/$REPO/releases/latest"),
            )
        }
    }

    companion object {
        const val REPO = "rifatrajbd/Tuned-Music-Improve-Your-Music-Listening-Eperince"
        private const val KEY_LAST = "last_check"
        private const val KEY_DISMISSED = "dismissed_version"

        /** Compares dotted versions numerically: 0.10.0 is newer than 0.9.2. */
        internal fun isNewer(candidate: String, current: String): Boolean {
            val a = candidate.split('.', '-').map { it.toIntOrNull() ?: 0 }
            val b = current.split('.', '-').map { it.toIntOrNull() ?: 0 }
            for (i in 0 until maxOf(a.size, b.size)) {
                val x = a.getOrElse(i) { 0 }
                val y = b.getOrElse(i) { 0 }
                if (x != y) return x > y
            }
            return false
        }
    }
}
