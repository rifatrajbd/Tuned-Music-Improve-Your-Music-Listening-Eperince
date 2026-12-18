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

/** Progress of downloading an update's APK. */
sealed interface UpdateDownload {
    data object Idle : UpdateDownload
    data class Running(val progress: Float?) : UpdateDownload
    data class Failed(val message: String) : UpdateDownload
}

/**
 * Checks the GitHub releases of the Tuned repo for a newer version and installs it. Tuned is
 * installed from an APK, so this is how people get updates: checked each time the app opens
 * (at most hourly), suggested with a dialog (snoozed a day by "Later") and a banner on Home that
 * stays until you update. Updating downloads the APK in the app and opens Android's installer.
 */
@Singleton
class UpdateChecker @Inject constructor(
    @ApplicationContext private val context: Context,
    private val client: OkHttpClient,
) {
    private val prefs by lazy { context.getSharedPreferences("updates", Context.MODE_PRIVATE) }

    private val _available = MutableStateFlow<UpdateInfo?>(null)
    /** A newer release, if one is out. Stays set (for the Home banner) until you update. */
    val available: StateFlow<UpdateInfo?> = _available

    private val _prompt = MutableStateFlow(false)
    /** Whether to show the update dialog now. */
    val prompt: StateFlow<Boolean> = _prompt

    private val _download = MutableStateFlow<UpdateDownload>(UpdateDownload.Idle)
    val download: StateFlow<UpdateDownload> = _download

    /** Automatic check, on app open: at most hourly; the dialog respects a "Later" snooze. */
    suspend fun checkInBackground() {
        val now = System.currentTimeMillis()
        if (_available.value == null && now - prefs.getLong(KEY_LAST, 0) < CHECK_EVERY_MS) return
        // Only a check that got an answer counts; a failed one is retried on the next app open.
        val result = runCatching { fetchLatest() }
        if (result.isFailure) return
        prefs.edit().putLong(KEY_LAST, now).apply()
        val info = result.getOrNull() ?: return
        _available.value = info
        val snoozed = prefs.getString(KEY_SNOOZED_VERSION, null) == info.version &&
            now < prefs.getLong(KEY_SNOOZED_UNTIL, 0)
        if (!snoozed) _prompt.value = true
    }

    /** Manual check. Returns the newer release, or null when this is the latest version. */
    suspend fun checkNow(): UpdateInfo? = fetchLatest().also {
        prefs.edit().putLong(KEY_LAST, System.currentTimeMillis()).apply()
        _available.value = it
        _prompt.value = it != null
    }

    /** "Later": hide the dialog for a day (the Home banner stays). */
    fun snooze() {
        _available.value?.let {
            prefs.edit()
                .putString(KEY_SNOOZED_VERSION, it.version)
                .putLong(KEY_SNOOZED_UNTIL, System.currentTimeMillis() + SNOOZE_MS)
                .apply()
        }
        _prompt.value = false
        if (_download.value is UpdateDownload.Failed) _download.value = UpdateDownload.Idle
    }

    fun showPrompt() { if (_available.value != null) _prompt.value = true }

    /**
     * Download the update's APK and hand it to Android's installer. Without an APK in the
     * release, or if the download fails, the release page opens in the browser instead.
     */
    suspend fun downloadAndInstall() {
        val info = _available.value ?: return
        if (_download.value is UpdateDownload.Running) return
        val url = info.apkUrl ?: return openInBrowser(info.pageUrl)
        // Android asks once whether Tuned may install apps; send people to that switch first.
        if (!context.packageManager.canRequestPackageInstalls()) {
            val intent = android.content.Intent(
                android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                android.net.Uri.parse("package:${context.packageName}"),
            ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(intent) }
            _download.value = UpdateDownload.Failed("Allow Tuned to install updates, then tap Update again.")
            return
        }
        _download.value = UpdateDownload.Running(null)
        val result = runCatching {
            withContext(Dispatchers.IO) {
                val dir = java.io.File(context.cacheDir, "updates").apply { mkdirs() }
                dir.listFiles()?.forEach { it.delete() }
                val file = java.io.File(dir, "Tuned-${info.version}.apk")
                client.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                    if (!resp.isSuccessful) throw java.io.IOException("HTTP ${resp.code}")
                    val body = resp.body ?: throw java.io.IOException("empty download")
                    val total = body.contentLength().takeIf { it > 0 }
                    body.byteStream().use { input ->
                        file.outputStream().use { out ->
                            val buf = ByteArray(64 * 1024)
                            var done = 0L
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                done += n
                                _download.value = UpdateDownload.Running(total?.let { done.toFloat() / it })
                            }
                        }
                    }
                }
                file
            }
        }
        result.onSuccess { file ->
            _download.value = UpdateDownload.Idle
            _prompt.value = false
            val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
            val install = android.content.Intent(android.content.Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(install) }
                .onFailure { _download.value = UpdateDownload.Failed("Couldn't open the installer.") }
        }.onFailure {
            _download.value = UpdateDownload.Failed("Download failed: ${it.message ?: "no connection"}")
        }
    }

    private fun openInBrowser(url: String) {
        runCatching {
            context.startActivity(
                android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    /**
     * The latest release. GitHub's API allows only 60 anonymous requests an hour per IP (often
     * shared on mobile networks), so when it refuses, read the version from the redirect of the
     * plain "latest release" page instead; release APKs are always named Tuned-<version>.apk.
     */
    private suspend fun fetchLatest(): UpdateInfo? {
        // The release page's redirect has no request limit, so it decides whether there is an
        // update; the API (limited) is only asked for the release notes when there is one.
        val tag = try {
            latestTag()
        } catch (e: java.io.IOException) {
            return fetchFromApi() // page unreachable: the API alone (throws if that fails too)
        }
        val version = tag.removePrefix("v")
        if (!isNewer(version, BuildConfig.VERSION_NAME)) return null // up to date
        return runCatching { fetchFromApi() }.getOrNull()?.takeIf { it.version == version }
            ?: UpdateInfo(
                version = version,
                notes = "",
                apkUrl = "https://github.com/$REPO/releases/download/$tag/Tuned-$version.apk",
                pageUrl = "https://github.com/$REPO/releases/tag/$tag",
            )
    }

    /** The latest release's tag, e.g. "v0.8.4", from where /releases/latest redirects. */
    private suspend fun latestTag(): String = withContext(Dispatchers.IO) {
        val noRedirects = client.newBuilder().followRedirects(false).followSslRedirects(false).build()
        val request = Request.Builder().url("https://github.com/$REPO/releases/latest").head().build()
        val location = noRedirects.newCall(request).execute().use { it.header("Location") }
            ?: throw java.io.IOException("GitHub sent no release")
        location.substringAfterLast("/tag/", "").takeIf { it.isNotBlank() }
            ?: throw java.io.IOException("GitHub sent no release")
    }

    private suspend fun fetchFromApi(): UpdateInfo? = withContext(Dispatchers.IO) {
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
        private const val KEY_SNOOZED_VERSION = "snoozed_version"
        private const val KEY_SNOOZED_UNTIL = "snoozed_until"
        private const val CHECK_EVERY_MS = 60 * 60 * 1000L
        private const val SNOOZE_MS = 24 * 60 * 60 * 1000L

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
