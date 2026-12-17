package com.tunedplus.music.playback

import com.tunedplus.music.core.model.Track
import com.tunedplus.music.core.source.SourceResolver
import com.tunedplus.music.data.repository.MusicRepository
import com.tunedplus.music.data.settings.SettingsStore
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * "Up next" radio in the spirit of YouTube Music.
 *
 * 1. **Vibe** — candidates come from the provider's own mix for the current song (YouTube's
 *    RDAMVM mix is exactly what YouTube Music's radio uses), plus a second mix seeded from an
 *    earlier song in this listening session so the radio follows the session, not one track.
 *    Songs both mixes agree on get a strong boost.
 * 2. **Taste** — artists you like or play a lot are nudged up; artists you skipped within the
 *    first 30 seconds this session are pushed down hard.
 * 3. **Hygiene** — no repeats of what's queued or recently played, no duplicate uploads of the
 *    same song ("Official Video" vs "Lyrics"), no full albums / jukeboxes / reactions / shorts.
 * 4. **Flow** — never the same artist twice in a row (when there's a choice), max 3 per batch.
 */
@Singleton
class Recommender @Inject constructor(
    private val resolver: SourceResolver,
    private val repository: MusicRepository,
    private val settings: SettingsStore,
) {
    data class Session(
        val queued: List<Track>,
        /** Songs actually played this session, oldest first. */
        val played: List<Track>,
        /** [artistKey]s the listener skipped quickly this session. */
        val skippedArtists: Set<String>,
    )

    private data class Taste(
        val likedArtists: Set<String>,
        val artistPlays: Map<String, Int>,
        val likedSongs: Set<String>,
        val recentSongs: Set<String>,
    )

    suspend fun radioFor(seed: Track, session: Session, limit: Int = 25): List<Track> = coroutineScope {
        val seedArtist = artistKey(seed.artistName)
        // Second seed: the latest session song by another (non-skipped) artist.
        val anchor = session.played.asReversed().firstOrNull {
            val a = artistKey(it.artistName)
            it.id != seed.id && a != seedArtist && a !in session.skippedArtists
        }
        val primary = async { runCatching { resolver.related(seed) }.getOrDefault(emptyList()) }
        val secondary = anchor?.let { async { runCatching { resolver.related(it) }.getOrDefault(emptyList()) } }
        val taste = async { runCatching { loadTaste() }.getOrNull() }
        rank(seed, primary.await(), secondary?.await().orEmpty(), session, taste.await(), limit)
    }

    private suspend fun loadTaste(): Taste {
        val liked = repository.likedSongs.first()
        val top = repository.topArtists.first()
        val recent = repository.recentlyPlayed.first().take(40)
        return Taste(
            likedArtists = liked.mapTo(HashSet()) { artistKey(it.artistName) },
            artistPlays = top.associate { artistKey(it.artistName) to it.plays },
            likedSongs = liked.mapTo(HashSet()) { songKey(it) },
            recentSongs = recent.mapTo(HashSet()) { songKey(it) },
        )
    }

    private fun rank(
        seed: Track,
        primary: List<Track>,
        secondary: List<Track>,
        session: Session,
        taste: Taste?,
        limit: Int,
    ): List<Track> {
        val hideExplicit = settings.settings.value.hideExplicit
        val exclude = HashSet<String>().apply {
            add(songKey(seed))
            session.queued.forEach { add(songKey(it)) }
            session.played.forEach { add(songKey(it)) }
            taste?.recentSongs?.let { addAll(it) }
        }

        // key -> (track, score)
        val scored = LinkedHashMap<String, Pair<Track, Double>>()
        fun consider(list: List<Track>, weight: Double) {
            list.forEachIndexed { i, t ->
                if (!isMusic(t) || (hideExplicit && t.explicit)) return@forEachIndexed
                val key = songKey(t)
                if (key.isEmpty() || key in exclude) return@forEachIndexed
                // The mix is already ordered by similarity — earlier = closer to the vibe.
                val base = weight * (1.0 - i.toDouble() / (list.size + 1))
                val prev = scored[key]
                scored[key] = if (prev == null) t to base
                else prev.first to (prev.second + base * 0.5 + 0.25) // both seeds agree
            }
        }
        consider(primary, 1.0)
        consider(secondary, 0.7)

        val maxPlays = (taste?.artistPlays?.values?.maxOrNull() ?: 1).coerceAtLeast(1)
        val pool = scored.map { (key, pair) ->
            val (t, base) = pair
            val a = artistKey(t.artistName)
            var score = base
            if (taste != null) {
                if (a in taste.likedArtists) score += 0.25
                score += 0.15 * (taste.artistPlays[a] ?: 0) / maxPlays
                if (key in taste.likedSongs) score += 0.1
            }
            if (a in session.skippedArtists) score -= 0.6
            t to score
        }.sortedByDescending { it.second }.toMutableList()

        // Greedy pick with artist spacing for a natural flow.
        val out = ArrayList<Track>(limit)
        val perArtist = HashMap<String, Int>()
        var lastArtist = artistKey(seed.artistName)
        while (pool.isNotEmpty() && out.size < limit) {
            fun ok(t: Track, spaced: Boolean): Boolean {
                val a = artistKey(t.artistName)
                return (perArtist[a] ?: 0) < MAX_PER_ARTIST && (!spaced || a != lastArtist)
            }
            val idx = pool.indexOfFirst { ok(it.first, spaced = true) }
                .takeIf { it >= 0 } ?: pool.indexOfFirst { ok(it.first, spaced = false) }
            if (idx < 0) break
            val t = pool.removeAt(idx).first
            val a = artistKey(t.artistName)
            out += t
            perArtist[a] = (perArtist[a] ?: 0) + 1
            lastArtist = a
        }
        return out
    }

    companion object {
        private const val MAX_PER_ARTIST = 3

        private val NOISE = Regex(
            """[(\[][^)\]]*(official|video|lyric|audio|visuali[sz]er|\bhd\b|4k|\bm/?v\b|remaster|full song|explicit)[^)\]]*[)\]]""",
            RegexOption.IGNORE_CASE,
        )
        private val FEAT = Regex("""\s*[(\[]?\s*\b(feat\.?|ft\.?|featuring)\s.*$""", RegexOption.IGNORE_CASE)
        private val NON_MUSIC = Regex(
            """full album|jukebox|non-?stop|mashup|playlist|reaction|#shorts|podcast|interview|trailer|teaser|compilation|live stream|\b\d+\s*(hours?|hrs?)\b""",
            RegexOption.IGNORE_CASE,
        )
        private val NOT_ALNUM = Regex("""[^\p{L}\p{N}]""")
        private val ARTIST_SPLIT = Regex("""\s*(,|&|\bx\b|\band\b|\bfeat\.?|\bft\.?)\s*""", RegexOption.IGNORE_CASE)

        private fun alnum(s: String) = NOT_ALNUM.replace(s.lowercase(), "")

        /** Main artist, normalised: "Arijit Singh - Topic", "ArijitSinghVEVO" → "arijitsingh". */
        fun artistKey(name: String): String {
            val main = ARTIST_SPLIT.split(name.removeSuffix(" - Topic")).firstOrNull().orEmpty()
            return alnum(main).removeSuffix("vevo").removeSuffix("official")
        }

        /** Same song across uploads: strips "(Official Video)", "feat. X", "Artist - " prefixes. */
        fun songKey(t: Track): String {
            var title = NOISE.replace(t.title, "")
            title = FEAT.replace(title, "")
            if (title.contains(" - ")) {
                val before = alnum(title.substringBefore(" - "))
                val artist = artistKey(t.artistName)
                if (artist.isNotEmpty() && (before.contains(artist) || artist.contains(before))) {
                    title = title.substringAfter(" - ")
                }
            }
            return alnum(title)
        }

        /** Drops compilations, reactions, shorts, hour-long loops and similar non-songs. */
        fun isMusic(t: Track): Boolean =
            !NON_MUSIC.containsMatchIn(t.title) &&
                (t.durationMs <= 0L || t.durationMs in 60_000L..12 * 60_000L)
    }
}
