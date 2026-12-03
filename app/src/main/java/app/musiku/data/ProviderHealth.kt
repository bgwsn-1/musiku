package app.musiku.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

class ProviderHealth(baseClient: OkHttpClient) {

    enum class Category(val title: String) {
        AUDIO("Audio & Katalog"),
        LYRICS("Lirik"),
        ARTWORK("Sampul Animasi"),
    }

    enum class Status {
        PENDING,
        ONLINE,
        SLOW,
        DOWN,
    }

    data class ProviderStatus(
        val id: String,
        val name: String,
        val subtitle: String,
        val category: Category,
        val status: Status = Status.PENDING,
        val latencyMs: Long? = null,
        val detail: String = "Belum dicek",
    )

    data class State(
        val checking: Boolean = false,
        val items: List<ProviderStatus> = DEFAULT_ITEMS,
        val checkedAtMs: Long? = null,
    ) {
        val onlineCount: Int get() = items.count { it.status == Status.ONLINE || it.status == Status.SLOW }
        val totalCount: Int get() = items.size
    }

    private val client = baseClient.newBuilder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(6, TimeUnit.SECONDS)
        .build()

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    suspend fun refreshAll() {
        if (_state.value.checking) return
        _state.value = _state.value.copy(checking = true)
        val results = withContext(Dispatchers.IO) {
            coroutineScope {
                SPECS.map { spec -> async { probe(spec) } }.awaitAll()
            }
        }
        _state.value = State(
            checking = false,
            items = results,
            checkedAtMs = System.currentTimeMillis(),
        )
    }

    private fun probe(spec: ProbeSpec): ProviderStatus {
        val req = Request.Builder()
            .url(spec.url)
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36")
            .get()
            .build()
        val startNs = System.nanoTime()
        return try {
            client.newCall(req).execute().use { res ->
                val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                val code = res.code
                val (status, detail) = when {
                    code == 429 -> Status.SLOW to "Rate limit ($elapsedMs ms)"
                    code >= 500 -> Status.DOWN to "HTTP $code"
                    (code in 200..399) || (spec.acceptNotFoundAsUp && code == 404) -> {
                        val s = if (elapsedMs >= SLOW_THRESHOLD_MS) Status.SLOW else Status.ONLINE
                        s to "$elapsedMs ms"
                    }
                    else -> Status.DOWN to "HTTP $code"
                }
                ProviderStatus(
                    id = spec.id,
                    name = spec.name,
                    subtitle = spec.subtitle,
                    category = spec.category,
                    status = status,
                    latencyMs = elapsedMs,
                    detail = detail,
                )
            }
        } catch (_: SocketTimeoutException) {
            ProviderStatus(
                id = spec.id,
                name = spec.name,
                subtitle = spec.subtitle,
                category = spec.category,
                status = Status.DOWN,
                latencyMs = null,
                detail = "Timeout",
            )
        } catch (_: Exception) {
            ProviderStatus(
                id = spec.id,
                name = spec.name,
                subtitle = spec.subtitle,
                category = spec.category,
                status = Status.DOWN,
                latencyMs = null,
                detail = "Offline / Gagal",
            )
        }
    }

    private data class ProbeSpec(
        val id: String,
        val name: String,
        val subtitle: String,
        val category: Category,
        val url: String,
        val acceptNotFoundAsUp: Boolean = false,
    )

    private companion object {
        private const val SLOW_THRESHOLD_MS = 1_200L

        private val SPECS = listOf(
            ProbeSpec(
                id = "yt_music",
                name = "YouTube Music",
                subtitle = "Katalog & stream utama",
                category = Category.AUDIO,
                url = "https://music.youtube.com/generate_204",
            ),
            ProbeSpec(
                id = "apple_music",
                name = "Apple Music",
                subtitle = "Katalog, lirik & stream Lossless / Hi-Res",
                category = Category.AUDIO,
                url = "https://music.unplotted.co/atmos/search?q=weeknd&format=lossless&limit=1",
            ),
            ProbeSpec(
                id = "apple_lyrics",
                name = "Apple Music Lyrics",
                subtitle = "Lirik sinkron kata-per-kata utama",
                category = Category.LYRICS,
                url = "https://music.unplotted.co/atmos/lyrics?id=1505683988",
            ),
            ProbeSpec(
                id = "boidu_lyrics",
                name = "Boidu Lyrics",
                subtitle = "Lirik sinkron kata-per-kata cadangan",
                category = Category.LYRICS,
                url = "https://lyrics-api.boidu.dev/",
                acceptNotFoundAsUp = true,
            ),
            ProbeSpec(
                id = "lrc_red",
                name = "lrc.red",
                subtitle = "Lirik TTML & sinkron",
                category = Category.LYRICS,
                url = "https://lrc.red/search.json?q=blinding+lights",
            ),
            ProbeSpec(
                id = "lrclib",
                name = "LRCLIB",
                subtitle = "Lirik sinkron cadangan",
                category = Category.LYRICS,
                url = "https://lrclib.net/api/search?q=blinding+lights",
            ),
            ProbeSpec(
                id = "apple_motion",
                name = "Apple Music Motion",
                subtitle = "Sampul animasi layar pemutar",
                category = Category.ARTWORK,
                url = "https://music.unplotted.co/atmos/album/1505683705",
            ),
            ProbeSpec(
                id = "spotify_canvas",
                name = "Spotify Canvas",
                subtitle = "Video Canvas cadangan",
                category = Category.ARTWORK,
                url = "https://spotify-canva.vercel.app/api/canvas?trackId=0VjIjW4GlUZAMYd2vXMi3b",
            ),
            ProbeSpec(
                id = "artist_hero",
                name = "Artist Motion Hero",
                subtitle = "Video latar halaman artis",
                category = Category.ARTWORK,
                url = "https://artwork-reference.koiiverse.cloud/",
                acceptNotFoundAsUp = true,
            ),
        )

        private val DEFAULT_ITEMS = SPECS.map {
            ProviderStatus(
                id = it.id,
                name = it.name,
                subtitle = it.subtitle,
                category = it.category,
            )
        }
    }
}
