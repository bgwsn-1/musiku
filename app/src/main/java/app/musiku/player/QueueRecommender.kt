package app.musiku.player

import app.musiku.data.Library
import app.musiku.data.YtMusic
import app.musiku.model.Track
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import java.util.Locale
import kotlin.math.abs

/**
 * Ranks autoplay & radio candidates for mood cohesion and relevance:
 * - Multi-seed co-occurrence (intersection between current seed and recent session anchor)
 * - Junk/remix/sped-up/live mismatch filtering unless the seed itself has those tags
 * - User taste affinity (liked/frequently played artists) & recent-repeat avoidance
 * - Real-time session skip penalties
 * - Artist diversity spacing (no back-to-back same artist, capped per batch)
 */
object QueueRecommender {

    data class SessionSignals(
        val skippedTrackIds: Set<String> = emptySet(),
        val skippedArtists: Set<String> = emptySet(),
        val anchorTrackId: String? = null,
    )

    suspend fun recommend(
        yt: YtMusic,
        library: Library,
        seedTrack: Track,
        excludeIds: Set<String>,
        signals: SessionSignals = SessionSignals(),
        limit: Int = 20,
    ): List<Track> = coroutineScope {
        val primaryDef = async { runCatching { yt.related(seedTrack.videoId) }.getOrDefault(emptyList()) }
        val anchorId = signals.anchorTrackId?.takeIf { it != seedTrack.videoId }
        val anchorDef = anchorId?.let { id ->
            async { runCatching { yt.related(id) }.getOrDefault(emptyList()) }
        }

        val primary = primaryDef.await()
        if (primary.isEmpty()) return@coroutineScope emptyList()
        val anchor = anchorDef?.await().orEmpty()

        val anchorRank = HashMap<String, Int>(anchor.size).apply {
            anchor.forEachIndexed { i, t -> putIfAbsent(t.videoId, i) }
        }

        val likedIds = library.liked.value.map { it.videoId }.toSet()
        val likedArtists = library.liked.value.mapNotNull { normalizeArtist(it.artist) }.toSet()
        val historyArtists = library.playHistory.value
            .take(40)
            .mapNotNull { normalizeArtist(it.artist) }
            .toSet()
        val recentIds = library.recent.value.take(12).map { it.videoId }.toSet()

        val seedTitleLower = seedTrack.title.lowercase(Locale.ROOT)
        val seedArtistNorm = normalizeArtist(seedTrack.artist)
        val seedDurSec = parseDurationSec(seedTrack.duration)

        val candidates = (primary + anchor)
            .distinctBy { it.videoId }
            .filter { it.videoId !in excludeIds && it.videoId != seedTrack.videoId }

        if (candidates.isEmpty()) return@coroutineScope emptyList()

        val primaryRank = HashMap<String, Int>(primary.size).apply {
            primary.forEachIndexed { i, t -> putIfAbsent(t.videoId, i) }
        }

        val scored = candidates.map { track ->
            var score = 0.0

            // Base collaborative rank from YouTube Music
            val pRank = primaryRank[track.videoId]
            if (pRank != null) score += (30.0 - pRank).coerceAtLeast(4.0)
            val aRank = anchorRank[track.videoId]
            if (aRank != null) {
                score += (20.0 - aRank).coerceAtLeast(2.0)
                if (pRank != null) score += 45.0 // Strong mood/vibe intersection
            }

            // Taste familiarity vs recent repeat avoidance
            val normArtist = normalizeArtist(track.artist)
            if (track.videoId in likedIds) score += 6.0
            if (normArtist != null) {
                if (normArtist in likedArtists) score += 12.0
                if (normArtist in historyArtists) score += 8.0
                if (normArtist in signals.skippedArtists) score -= 35.0
                if (normArtist == seedArtistNorm) score -= 6.0 // Prefer variety over immediate same-artist flood
            }
            if (track.videoId in recentIds) score -= 30.0
            if (track.videoId in signals.skippedTrackIds) score -= 120.0

            // Mood & version hygiene
            val titleLower = track.title.lowercase(Locale.ROOT)
            for (tag in JUNK_TAGS) {
                if (tag in titleLower && tag !in seedTitleLower) {
                    score -= 90.0
                    break
                }
            }
            for (variant in VARIANT_TAGS) {
                if (variant in titleLower && variant !in seedTitleLower) {
                    score -= 35.0
                    break
                }
            }

            // Duration sanity
            val durSec = parseDurationSec(track.duration)
            if (durSec != null) {
                val seedIsNormal = seedDurSec == null || seedDurSec in 90..450
                if (seedIsNormal && (durSec < 65 || durSec > 600)) {
                    score -= 60.0
                } else if (seedDurSec != null && abs(durSec - seedDurSec) <= 90) {
                    score += 4.0
                }
            }

            track to score
        }.sortedByDescending { it.second }

        // Greedy diversity selection: avoid back-to-back same artist and cap per artist
        val pool = scored.toMutableList()
        val result = ArrayList<Track>(minOf(limit, pool.size))
        val artistCounts = HashMap<String, Int>()
        val distinctArtists = pool.mapNotNull { normalizeArtist(it.first.artist) }.distinct().size
        val maxPerArtist = if (distinctArtists >= 8) 2 else 3
        var lastArtist = seedArtistNorm

        while (result.size < limit && pool.isNotEmpty()) {
            val pickIdx = pool.indexOfFirst { (t, _) ->
                val a = normalizeArtist(t.artist) ?: return@indexOfFirst true
                a != lastArtist && (artistCounts[a] ?: 0) < maxPerArtist
            }.let { idx ->
                if (idx >= 0) idx
                else pool.indexOfFirst { (t, _) ->
                    val a = normalizeArtist(t.artist) ?: return@indexOfFirst true
                    a != lastArtist
                }.let { if (it >= 0) it else 0 }
            }

            val picked = pool.removeAt(pickIdx).first
            result.add(picked)
            val a = normalizeArtist(picked.artist)
            if (a != null) {
                artistCounts[a] = (artistCounts[a] ?: 0) + 1
                lastArtist = a
            } else {
                lastArtist = null
            }
        }

        result
    }

    internal fun normalizeArtist(raw: String?): String? {
        val clean = raw?.split(",", "&", "feat.", "ft.", "·", " x ")
            ?.firstOrNull()
            ?.trim()
            ?.lowercase(Locale.ROOT)
            ?.takeIf { it.isNotEmpty() }
        return clean
    }

    private fun parseDurationSec(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        val parts = raw.trim().split(":").mapNotNull { it.toIntOrNull() }
        return when (parts.size) {
            2 -> parts[0] * 60 + parts[1]
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            else -> null
        }
    }

    private val JUNK_TAGS = listOf(
        "sped up",
        "slowed",
        "reverb",
        "nightcore",
        "8d audio",
        "karaoke",
        "instrumental",
        "tutorial",
        "reaction",
        "teaser",
        "trailer",
        "1 hour",
        "loop",
    )

    private val VARIANT_TAGS = listOf(
        "live at",
        "live from",
        "(live",
        "[live",
        "unplugged",
        "remix",
        "acoustic",
        "cover",
    )
}
