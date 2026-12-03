package app.musiku.data

import android.util.Log
import app.musiku.lyrics.LyricsEntry
import app.musiku.lyrics.WordTimestamp
import app.musiku.model.LyricLine
import app.musiku.model.Lyrics
import app.musiku.model.Track
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Resolves Hi-Res Lossless / Lossless FLAC streams from `music.unplotted.co/atmos/`.
 * Searches Apple Music catalog via `/atmos/search`, pre-warms the stream via `/atmos/warm`,
 * and returns a direct `audio/flac` URL playable by ExoPlayer without DRM.
 */
class UnplottedSource(baseClient: OkHttpClient) {
    private val client = baseClient.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    data class Match(
        val id: String,
        val format: String,
        val streamUrl: String,
    )

    sealed interface ResolveResult {
        data class Ok(val match: Match) : ResolveResult
        data class Miss(val reason: String) : ResolveResult
    }

    fun resolveFlacWithReasonBlocking(track: Track, preferHiRes: Boolean = true): ResolveResult {
        val cleanTitle = cleanQuery(track.title)
        if (cleanTitle.isBlank()) return ResolveResult.Miss("Judul kosong")
        val cleanArtist = track.artist?.let(::cleanArtist).orEmpty()
        val durationSec = parseDurationSec(track.duration)

        val candidate = findBestMatch(cleanTitle, cleanArtist, durationSec)
            ?: return ResolveResult.Miss("Tidak ditemukan di Apple Music ($cleanTitle${if (cleanArtist.isNotBlank()) " - $cleanArtist" else ""})")
        var format = when {
            preferHiRes && candidate.hasHiRes -> "hires"
            candidate.hasLossless || candidate.hasHiRes -> "lossless"
            else -> return ResolveResult.Miss("Tidak ada stream lossless untuk id=${candidate.id}")
        }

        if (!warmTrack(candidate.id, format)) {
            if (format == "hires" && candidate.hasLossless && warmTrack(candidate.id, "lossless")) {
                Log.w(TAG, "warm failed for ${candidate.id} (hires), fell back to lossless")
                format = "lossless"
            } else {
                Log.w(TAG, "warm failed for ${candidate.id} ($format), falling back")
                return ResolveResult.Miss("Warm timeout untuk id=${candidate.id} ($format)")
            }
        }

        val streamUrl = "$BASE_URL/stream/${candidate.id}?storefront=$STOREFRONT&format=$format"
        Log.i(TAG, "resolved '${track.title}' -> Unplotted $format FLAC (id=${candidate.id})")
        return ResolveResult.Ok(Match(candidate.id, format, streamUrl))
    }

    fun resolveFlacBlocking(track: Track, preferHiRes: Boolean = true): Match? =
        (resolveFlacWithReasonBlocking(track, preferHiRes) as? ResolveResult.Ok)?.match

    fun resolveMotionArtworkBlocking(track: Track, tall: Boolean = false): String? {
        val cleanTitle = cleanQuery(track.title)
        if (cleanTitle.isBlank()) return null
        val cleanArtist = track.artist?.let(::cleanArtist).orEmpty()
        val durationSec = parseDurationSec(track.duration)

        val candidates = findMatches(cleanTitle, cleanArtist, durationSec, requireLossless = false)
        if (candidates.isEmpty()) return null

        val albumIds = candidates.mapNotNull { it.albumId }.distinct().take(5)
        for (albumId in albumIds) {
            val motion = albumMotionCache[albumId] ?: fetchAlbumMotion(albumId)?.also {
                albumMotionCache[albumId] = it
            } ?: continue

            val rawPath = if (tall) {
                motion.tallUrl ?: motion.squareUrl
            } else {
                motion.squareUrl ?: motion.tallUrl
            } ?: continue

            return when {
                rawPath.startsWith("http://") || rawPath.startsWith("https://") -> rawPath
                rawPath.startsWith("/") -> "$HOST_URL$rawPath"
                else -> "$BASE_URL/$rawPath"
            }
        }
        return null
    }

    fun resolveLyricsBlocking(track: Track, durationSec: Int? = null): Lyrics? {
        val cleanTitle = cleanQuery(track.title)
        if (cleanTitle.isBlank()) return null
        val cleanArtist = track.artist?.let(::cleanArtist).orEmpty()
        val durSec = durationSec?.takeIf { it > 0 } ?: parseDurationSec(track.duration)

        val candidates = findMatches(cleanTitle, cleanArtist, durSec, requireLossless = false)
        if (candidates.isEmpty()) return null

        for (candidate in candidates.take(3)) {
            val lyrics = fetchLyrics(candidate.id) ?: continue
            if (lyrics.hasText) return lyrics
        }
        return null
    }

    private fun fetchLyrics(trackId: String): Lyrics? {
        val url = "$BASE_URL/lyrics".toHttpUrl().newBuilder()
            .addQueryParameter("id", trackId)
            .build()
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Referer", "$BASE_URL/")
            .build()
        val body = runCatching {
            client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@use null
                r.body?.string()
            }
        }.getOrNull() ?: return null

        val root = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val linesJson = root.optJSONArray("lines") ?: return null
        if (linesJson.length() == 0) return null

        val isSynced = root.optBoolean("synced", false)
        val entries = ArrayList<LyricsEntry>(linesJson.length())
        val plainLines = ArrayList<String>(linesJson.length())
        var anyWords = false

        for (i in 0 until linesJson.length()) {
            val obj = linesJson.optJSONObject(i) ?: continue
            val text = obj.optString("text", "").trim()
            if (text.isEmpty()) continue
            plainLines.add(text)
            if (!isSynced) continue

            val timeMs = obj.optLong("timeMs", -1L)
            if (timeMs < 0L) continue
            val agent = obj.optString("agent", "").trim().takeIf { it.isNotEmpty() }

            val sylArr = obj.optJSONArray("syllables")
            val words = parseWordTimestamps(sylArr, timeMs)
            val pronText = obj.optString("pronunciation", "").trim().takeIf { it.isNotEmpty() }
            val pronWords = parseWordTimestamps(obj.optJSONArray("pronunciationSyllables"), timeMs)
            val transText = obj.optString("translation", "").trim().takeIf { it.isNotEmpty() }

            if (words != null) anyWords = true
            entries.add(
                LyricsEntry(
                    time = timeMs,
                    text = text,
                    words = words,
                    romanizedTextFlow = MutableStateFlow(pronText),
                    translatedTextFlow = MutableStateFlow(transText),
                    romanizedWordsFlow = MutableStateFlow(pronWords),
                    syllables = words,
                    agent = agent,
                ),
            )
        }

        if (isSynced && entries.isNotEmpty()) {
            entries.sort()
            return Lyrics(
                lines = entries.map { LyricLine(it.time / 1000f, it.text) },
                entries = entries,
                synced = true,
                wordSynced = anyWords,
                source = "apple-music",
            )
        }

        val plain = plainLines.joinToString("\n").takeIf { it.isNotBlank() } ?: return null
        return Lyrics(plain = plain, source = "apple-music")
    }

    private fun parseWordTimestamps(arr: org.json.JSONArray?, fallbackTimeMs: Long): List<WordTimestamp>? {
        if (arr == null || arr.length() == 0) return null
        val list = ArrayList<WordTimestamp>(arr.length())
        for (j in 0 until arr.length()) {
            val s = arr.optJSONObject(j) ?: continue
            val sText = s.optString("text", "")
            if (sText.isEmpty()) continue
            val beginMs = s.optLong("beginMs", fallbackTimeMs)
            val endMs = s.optLong("endMs", beginMs)
            val spaceAfter = s.optBoolean("spaceAfter", false)
            val tokenText = if (spaceAfter && j < arr.length() - 1) "$sText " else sText
            list.add(WordTimestamp(tokenText, beginMs / 1000.0, endMs / 1000.0))
        }
        return list.takeIf { it.isNotEmpty() }
    }

    private data class AlbumMotion(
        val squareUrl: String?,
        val tallUrl: String?,
    )

    private val albumMotionCache = ConcurrentHashMap<String, AlbumMotion>()

    private fun fetchAlbumMotion(albumId: String): AlbumMotion? {
        val req = Request.Builder()
            .url("$BASE_URL/album/$albumId")
            .header("User-Agent", USER_AGENT)
            .header("Referer", "$BASE_URL/")
            .build()
        val body = runCatching {
            client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@use null
                r.body?.string()
            }
        }.getOrNull() ?: return null

        val album = runCatching { JSONObject(body).optJSONObject("album") }.getOrNull() ?: return null
        val square = album.optString("squareVideoUrl", "").trim().takeIf { it.isNotEmpty() }
        val tall = album.optString("tallVideoUrl", "").trim().takeIf { it.isNotEmpty() }
        return AlbumMotion(square, tall)
    }

    private data class Candidate(
        val id: String,
        val hasHiRes: Boolean,
        val hasLossless: Boolean,
        val albumId: String? = null,
    )

    private fun findBestMatch(
        title: String,
        artist: String,
        durationSec: Int?,
        requireLossless: Boolean = true,
    ): Candidate? = findMatches(title, artist, durationSec, requireLossless).firstOrNull()

    private fun findMatches(
        title: String,
        artist: String,
        durationSec: Int?,
        requireLossless: Boolean = true,
    ): List<Candidate> {
        val primaryQuery = if (artist.isNotBlank()) "$title $artist" else title
        val primary = searchRanked(primaryQuery, title, artist, durationSec, requireLossless)
        if (primary.isNotEmpty() || artist.isBlank()) return primary
        return searchRanked(title, title, artist, durationSec, requireLossless)
    }

    private fun searchRanked(
        query: String,
        targetTitle: String,
        targetArtist: String,
        durationSec: Int?,
        requireLossless: Boolean = true,
    ): List<Candidate> {
        val url = "$BASE_URL/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("format", "lossless")
            .addQueryParameter("limit", "8")
            .build()
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Referer", "$BASE_URL/")
            .build()

        val body = runCatching {
            client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@use null
                r.body?.string()
            }
        }.getOrNull() ?: return emptyList()

        val tracks = runCatching { JSONObject(body).optJSONArray("tracks") }.getOrNull() ?: return emptyList()
        val normTargetTitle = normalize(targetTitle)
        val normTargetArtist = normalize(targetArtist)

        val scored = mutableListOf<Pair<Double, Candidate>>()

        for (i in 0 until tracks.length()) {
            val item = tracks.optJSONObject(i) ?: continue
            val id = item.optString("id", "").takeIf { it.isNotBlank() } ?: continue
            val itemTitle = item.optString("title", "")
            val itemArtist = item.optString("artist", "")
            val durMs = item.optLong("durationMs", 0L)

            val traitsArr = item.optJSONArray("audioTraits")
            val traits = buildSet {
                if (traitsArr != null) {
                    for (j in 0 until traitsArr.length()) add(traitsArr.optString(j))
                }
            }
            val hasHiRes = "hi-res-lossless" in traits
            val hasLossless = "lossless" in traits
            if (requireLossless && !hasHiRes && !hasLossless) continue
            val albumId = item.optString("albumId", "").trim().takeIf { it.isNotEmpty() }

            // Duration guard: avoid live/remix/wrong-version mismatches.
            if (durationSec != null && durMs > 0L) {
                val diff = abs(durMs / 1000.0 - durationSec)
                if (diff > 15.0) continue
            }

            val normTitle = normalize(cleanQuery(itemTitle))
            val normArtist = normalize(itemArtist)

            var score = 0.0
            when {
                normTitle == normTargetTitle -> score += 120.0
                normTitle.contains(normTargetTitle) || normTargetTitle.contains(normTitle) -> score += 65.0
                else -> continue
            }

            if (normTargetArtist.isNotBlank()) {
                when {
                    normArtist == normTargetArtist -> score += 90.0
                    normArtist.contains(normTargetArtist) || normTargetArtist.contains(normArtist) -> score += 55.0
                    else -> score -= 40.0
                }
            }

            if (durationSec != null && durMs > 0L) {
                score -= abs(durMs / 1000.0 - durationSec) * 5.0
            }
            if (hasHiRes) score += 5.0

            if (score >= 60.0) {
                scored.add(score to Candidate(id, hasHiRes, hasLossless, albumId))
            }
        }
        return scored.sortedByDescending { it.first }.map { it.second }
    }

    private fun warmTrack(id: String, format: String): Boolean {
        val url = "$BASE_URL/warm".toHttpUrl().newBuilder()
            .addQueryParameter("ids", id)
            .addQueryParameter("format", format)
            .addQueryParameter("storefront", STOREFRONT)
            .addQueryParameter("priority", "1")
            .build()
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Referer", "$BASE_URL/")
            .build()

        val maxAttempts = if (format == "hires") 24 else 14
        repeat(maxAttempts) { attempt ->
            val ready = runCatching {
                client.newCall(req).execute().use { r ->
                    if (!r.isSuccessful) return@use false
                    val json = JSONObject(r.body?.string() ?: return@use false)
                    val readyIds = json.optJSONArray("readyIds") ?: return@use false
                    (0 until readyIds.length()).any { readyIds.optString(it) == id }
                }
            }.getOrDefault(false)
            if (ready) return true
            if (attempt < maxAttempts - 1) Thread.sleep(1_500L)
        }
        return false
    }

    private fun cleanQuery(raw: String): String =
        raw.replace(NOISE_REGEX, " ").replace(Regex("\\s+"), " ").trim()

    private fun cleanArtist(raw: String): String =
        raw.split(",", "&", "feat.", "ft.", "·").firstOrNull().orEmpty().trim()

    private fun normalize(s: String): String =
        s.lowercase().replace(Regex("[^a-z0-9\\u00c0-\\u024f\\s]"), " ").replace(Regex("\\s+"), " ").trim()

    private fun parseDurationSec(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        val parts = raw.trim().split(":").mapNotNull { it.toIntOrNull() }
        return when (parts.size) {
            2 -> parts[0] * 60 + parts[1]
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            else -> null
        }
    }

    companion object {
        private const val TAG = "UnplottedSource"
        private const val HOST_URL = "https://music.unplotted.co"
        private const val BASE_URL = "$HOST_URL/atmos"
        private const val STOREFRONT = "id"
        private val NOISE_REGEX = Regex(
            "\\s*([(\\[]\\s*(official\\s*(music\\s*)?(video|audio|lyric\\s*video|visualizer)|lyrics?|audio|hd|4k|hq|mv|remastered(\\s*\\d{4})?|feat\\.?[^)\\]]*|ft\\.?[^)\\]]*)\\s*[)\\]])",
            RegexOption.IGNORE_CASE,
        )
    }
}
