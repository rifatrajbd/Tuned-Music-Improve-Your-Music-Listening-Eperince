package com.tunedplus.music.data.eq

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton

/** One headphone measurement in the AutoEq database. */
data class AutoEqEntry(val name: String, val path: String, val source: String)

/**
 * Headphone correction profiles from AutoEq (github.com/jaakkopasanen/AutoEq, MIT licensed):
 * equalizer settings measured for thousands of headphone models that bring each one closer to
 * a neutral target. The index (~850 KB) is downloaded on first search and kept for a week; a
 * chosen profile is a few hundred bytes and is stored in settings, so it works offline.
 */
@Singleton
class AutoEqRepository @Inject constructor(
    @ApplicationContext context: Context,
    private val http: OkHttpClient,
) {
    private val indexFile = File(context.filesDir, "autoeq_index.md")
    private val mutex = Mutex()
    private var entries: List<AutoEqEntry>? = null

    suspend fun search(query: String, limit: Int = 60): List<AutoEqEntry> {
        val all = index()
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        val words = q.split(Regex("\\s+"))
        return all.asSequence()
            .filter { e -> val n = e.name.lowercase(); words.all { it in n } }
            .sortedWith(compareBy<AutoEqEntry>({ !it.name.lowercase().startsWith(q) }, { it.name.length }))
            .take(limit)
            .toList()
    }

    /** The profile text ("Preamp: … / Filter 1: ON PK …") for [entry]. */
    suspend fun profile(entry: AutoEqEntry): String = withContext(Dispatchers.IO) {
        val folder = entry.path.substringAfterLast('/')
        val fileName = URLDecoder.decode(folder.replace("+", "%2B"), "UTF-8") + " ParametricEQ.txt"
        val url = BASE + entry.path + "/" + URLEncoder.encode(fileName, "UTF-8").replace("+", "%20")
        get(url)
    }

    private suspend fun index(): List<AutoEqEntry> = mutex.withLock {
        entries?.let { return@withLock it }
        val text = withContext(Dispatchers.IO) {
            val fresh = indexFile.exists() && System.currentTimeMillis() - indexFile.lastModified() < WEEK_MS
            if (fresh) indexFile.readText()
            else runCatching { get(BASE + "INDEX.md").also { indexFile.writeText(it) } }
                .getOrElse { e -> if (indexFile.exists()) indexFile.readText() else throw e }
        }
        LINE.findAll(text).map { m ->
            AutoEqEntry(name = m.groupValues[1], path = m.groupValues[2], source = m.groupValues[3].trim())
        }.toList().also { entries = it }
    }

    private fun get(url: String): String {
        http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) throw java.io.IOException("AutoEq: HTTP ${r.code}")
            return r.body?.string() ?: throw java.io.IOException("AutoEq: empty response")
        }
    }

    private companion object {
        const val BASE = "https://raw.githubusercontent.com/jaakkopasanen/AutoEq/master/results/"
        const val WEEK_MS = 7L * 24 * 60 * 60 * 1000
        // "- [Samsung Galaxy Buds2 Pro](./oratory1990/in-ear/Samsung%20Galaxy%20Buds2%20Pro) by oratory1990"
        val LINE = Regex("""(?m)^- \[(.+?)]\(\./(.+?)\) by (.+)$""")
    }
}
