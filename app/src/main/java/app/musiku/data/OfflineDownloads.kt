package app.musiku.data

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheKeyFactory
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import app.musiku.model.Track
import app.musiku.player.MusikuDownloadService
import app.musiku.player.STREAM_SCHEME
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

data class DownloadEntry(
    val state: Int,
    val progress: Float,
) {
    val isCompleted: Boolean get() = state == Download.STATE_COMPLETED
    val isActive: Boolean get() = state == Download.STATE_DOWNLOADING || state == Download.STATE_QUEUED
}

/**
 * Manages both the automatic LRU playback cache (512 MB in cacheDir) and explicit offline
 * downloads (NoOp evictor in filesDir) via Media3 [SimpleCache] and [DownloadManager].
 */
@UnstableApi
class OfflineDownloads(
    private val ctx: Context,
    private val scope: CoroutineScope,
    private val streams: StreamResolver,
    private val library: Library,
) {
    private val dbProvider = StandaloneDatabaseProvider(ctx)

    val playerCache: SimpleCache = SimpleCache(
        File(ctx.cacheDir, "audio_cache"),
        LeastRecentlyUsedCacheEvictor(PLAYER_CACHE_BYTES),
        dbProvider,
    )

    val downloadCache: SimpleCache = SimpleCache(
        File(ctx.filesDir, "offline_audio"),
        NoOpCacheEvictor(),
        dbProvider,
    )

    val keyFactory: CacheKeyFactory = CacheKeyFactory { spec ->
        spec.key ?: if (spec.uri.scheme == STREAM_SCHEME) {
            spec.uri.lastPathSegment ?: spec.uri.toString()
        } else {
            spec.uri.toString()
        }
    }

    private fun playerCacheKey(id: String, quality: StreamResolver.StreamQuality): String = when (quality) {
        StreamResolver.StreamQuality.HI_RES_LOSSLESS -> "hires:$id"
        StreamResolver.StreamQuality.LOSSLESS -> "flac_v2:$id"
        else -> "yt:$id"
    }

    private val httpFactory: DefaultHttpDataSource.Factory = DefaultHttpDataSource.Factory()
        .setUserAgent(USER_AGENT)
        .setAllowCrossProtocolRedirects(true)
        .setConnectTimeoutMs(15_000)
        .setReadTimeoutMs(30_000)

    private val resolvingFactory: DataSource.Factory =
        ResolvingDataSource.Factory(DefaultDataSource.Factory(ctx, httpFactory)) { spec: DataSpec ->
            if (spec.uri.scheme == STREAM_SCHEME) {
                val id = spec.uri.lastPathSegment ?: throw IOException("bad track uri")
                val resolved = try {
                    streams.resolveStreamBlocking(id)
                } catch (e: Exception) {
                    throw IOException("resolve failed: ${e.message}", e)
                }
                spec.buildUpon()
                    .setUri(Uri.parse(resolved.url))
                    .setHttpRequestHeaders(spec.httpRequestHeaders + ("User-Agent" to resolved.userAgent))
                    .build()
            } else {
                spec
            }
        }

    /**
     * Read-only lookup on [downloadCache] falling through to [ResolvingDataSource] -> [playerCache].
     * Resolving before [playerCache] ensures cache keys reflect the actual resolved source
     * (`hires:` / `flac_v2:` vs `yt:`) so a YouTube fallback is never cached under a lossless key.
     */
    fun playbackDataSourceFactory(): DataSource.Factory {
        val playerCacheFactory = CacheDataSource.Factory()
            .setCache(playerCache)
            .setCacheKeyFactory(keyFactory)
            .setUpstreamDataSourceFactory(DefaultDataSource.Factory(ctx, httpFactory))
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

        val playbackResolvingFactory = ResolvingDataSource.Factory(playerCacheFactory) { spec: DataSpec ->
            if (spec.uri.scheme == STREAM_SCHEME) {
                val id = spec.uri.lastPathSegment ?: throw IOException("bad track uri")
                val resolved = try {
                    streams.resolveStreamBlocking(id)
                } catch (e: Exception) {
                    val cachedKey = listOf("hires:$id", "flac_v2:$id", "yt:$id")
                        .firstOrNull { playerCache.getCachedBytes(it, 0, 1) > 0L }
                    if (cachedKey != null) {
                        return@Factory spec.buildUpon().setKey(cachedKey).build()
                    }
                    throw IOException("resolve failed: ${e.message}", e)
                }
                spec.buildUpon()
                    .setUri(Uri.parse(resolved.url))
                    .setKey(playerCacheKey(id, resolved.quality))
                    .setHttpRequestHeaders(spec.httpRequestHeaders + ("User-Agent" to resolved.userAgent))
                    .build()
            } else {
                spec
            }
        }

        return CacheDataSource.Factory()
            .setCache(downloadCache)
            .setCacheKeyFactory(keyFactory)
            .setCacheWriteDataSinkFactory(null)
            .setUpstreamDataSourceFactory(playbackResolvingFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    val notificationHelper: DownloadNotificationHelper by lazy {
        DownloadNotificationHelper(ctx, MusikuDownloadService.CHANNEL_ID)
    }

    val downloadManager: DownloadManager = DownloadManager(
        ctx,
        dbProvider,
        downloadCache,
        resolvingFactory,
        Executors.newFixedThreadPool(3),
    ).apply {
        maxParallelDownloads = 2
    }

    private val _states = MutableStateFlow<Map<String, DownloadEntry>>(emptyMap())
    val states: StateFlow<Map<String, DownloadEntry>> = _states

    private val trackMeta = ConcurrentHashMap<String, Track>()
    private var progressJob: Job? = null

    init {
        downloadManager.addListener(object : DownloadManager.Listener {
            override fun onInitialized(downloadManager: DownloadManager) = syncFromManager()

            override fun onDownloadChanged(
                downloadManager: DownloadManager,
                download: Download,
                finalException: Exception?,
            ) {
                if (finalException != null) {
                    Log.w("MusikuDownload", "download failed ${download.request.id}", finalException)
                }
                if (download.state == Download.STATE_COMPLETED) {
                    val id = download.request.id
                    val fallbackTitle = download.request.data.toString(Charsets.UTF_8)
                    scope.launch(Dispatchers.IO) {
                        runCatching { exportToPublicFolder(id, fallbackTitle) }
                            .onFailure { Log.w("MusikuDownload", "export failed $id", it) }
                    }
                }
                syncFromManager()
            }

            override fun onDownloadRemoved(downloadManager: DownloadManager, download: Download) {
                syncFromManager()
            }
        })
        syncFromManager()
    }

    private fun syncFromManager() {
        val map = LinkedHashMap<String, DownloadEntry>()
        val cursor = downloadManager.downloadIndex.getDownloads()
        cursor.use {
            while (it.moveToNext()) {
                val d = it.download
                map[d.request.id] = DownloadEntry(d.state, d.percentDownloaded.coerceIn(0f, 100f))
            }
        }
        // Overlay live in-memory progress for active downloads
        var hasActive = false
        for (d in downloadManager.currentDownloads) {
            val active = d.state == Download.STATE_DOWNLOADING || d.state == Download.STATE_QUEUED
            if (active) hasActive = true
            map[d.request.id] = DownloadEntry(d.state, d.percentDownloaded.coerceIn(0f, 100f))
        }
        _states.value = map
        if (hasActive) startProgressTicker() else stopProgressTicker()
    }

    private fun startProgressTicker() {
        if (progressJob?.isActive == true) return
        progressJob = scope.launch {
            while (isActive) {
                delay(450)
                val current = downloadManager.currentDownloads
                if (current.isEmpty()) break
                val next = _states.value.toMutableMap()
                var anyActive = false
                for (d in current) {
                    if (d.state == Download.STATE_DOWNLOADING || d.state == Download.STATE_QUEUED) {
                        anyActive = true
                    }
                    next[d.request.id] = DownloadEntry(d.state, d.percentDownloaded.coerceIn(0f, 100f))
                }
                _states.value = next
                if (!anyActive) break
            }
            progressJob = null
        }
    }

    private fun stopProgressTicker() {
        progressJob?.cancel()
        progressJob = null
    }

    fun isDownloaded(videoId: String): Boolean = _states.value[videoId]?.isCompleted == true

    fun download(track: Track) {
        if (track.videoId.isBlank()) return
        trackMeta[track.videoId] = track
        streams.registerTrack(track)
        library.saveDownloadedTrack(track)
        sendAdd(track)
    }

    fun downloadAll(tracks: List<Track>) {
        val valid = tracks.filter { it.videoId.isNotBlank() }
        if (valid.isEmpty()) return
        valid.forEach { trackMeta[it.videoId] = it }
        streams.registerTracks(valid)
        library.saveDownloadedTracks(valid)
        valid.forEach { sendAdd(it) }
    }

    private fun sendAdd(track: Track) {
        val uri = Uri.parse("$STREAM_SCHEME://track/${track.videoId}")
        val req = DownloadRequest.Builder(track.videoId, uri)
            .setCustomCacheKey(track.videoId)
            .setData(track.title.toByteArray(Charsets.UTF_8))
            .build()
        runCatching {
            DownloadService.sendAddDownload(ctx, MusikuDownloadService::class.java, req, true)
        }.onFailure {
            runCatching {
                DownloadService.sendAddDownload(ctx, MusikuDownloadService::class.java, req, false)
            }
        }
    }

    fun remove(videoId: String) {
        library.removeDownloadedTrack(videoId)
        runCatching {
            DownloadService.sendRemoveDownload(ctx, MusikuDownloadService::class.java, videoId, false)
        }
    }

    fun removeAll() {
        library.clearDownloadedTracks()
        runCatching {
            DownloadService.sendRemoveAllDownloads(ctx, MusikuDownloadService::class.java, false)
        }
    }

    private fun exportToPublicFolder(videoId: String, fallbackTitle: String) {
        val track = trackMeta[videoId]
            ?: library.downloadedTracks.value.firstOrNull { it.videoId == videoId }
        val title = sanitizeFileName(track?.title?.ifBlank { fallbackTitle } ?: fallbackTitle.ifBlank { videoId })
        val artist = track?.artist?.let(::sanitizeFileName)?.takeIf { it.isNotBlank() }
        val baseName = if (artist != null) "$artist - $title" else title

        val ds = CacheDataSource.Factory()
            .setCache(downloadCache)
            .setCacheKeyFactory(keyFactory)
            .setCacheWriteDataSinkFactory(null)
            .createDataSource()
        val spec = DataSpec(Uri.parse("$STREAM_SCHEME://track/$videoId"))
        try {
            ds.open(spec)
            val header = ByteArray(16)
            var headerLen = 0
            while (headerLen < header.size) {
                val n = ds.read(header, headerLen, header.size - headerLen)
                if (n <= 0) break
                headerLen += n
            }
            if (headerLen <= 0) return
            val (ext, mime) = detectAudioFormat(header, headerLen)
            val fileName = "$baseName.$ext"

            val buf = ByteArray(64 * 1024)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = ctx.contentResolver
                val existing = resolver.query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    arrayOf(MediaStore.Audio.Media._ID),
                    "${MediaStore.Audio.Media.DISPLAY_NAME}=? AND ${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ?",
                    arrayOf(fileName, "%$PUBLIC_SUBDIR%"),
                    null,
                )?.use { it.moveToFirst() } ?: false
                if (existing) return

                val values = ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Audio.Media.MIME_TYPE, mime)
                    put(MediaStore.Audio.Media.TITLE, track?.title ?: fallbackTitle)
                    if (!track?.artist.isNullOrBlank()) put(MediaStore.Audio.Media.ARTIST, track?.artist)
                    if (!track?.album.isNullOrBlank()) put(MediaStore.Audio.Media.ALBUM, track?.album)
                    put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/$PUBLIC_SUBDIR")
                    put(MediaStore.Audio.Media.IS_PENDING, 1)
                }
                val itemUri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values) ?: return
                try {
                    resolver.openOutputStream(itemUri)?.use { out ->
                        out.write(header, 0, headerLen)
                        while (true) {
                            val n = ds.read(buf, 0, buf.size)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                        }
                    }
                    values.clear()
                    values.put(MediaStore.Audio.Media.IS_PENDING, 0)
                    resolver.update(itemUri, values, null, null)
                } catch (e: Throwable) {
                    resolver.delete(itemUri, null, null)
                    throw e
                }
            } else {
                @Suppress("DEPRECATION")
                val publicDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), PUBLIC_SUBDIR)
                val targetDir = if (publicDir.exists() || publicDir.mkdirs()) {
                    publicDir
                } else {
                    File(ctx.getExternalFilesDir(Environment.DIRECTORY_MUSIC), PUBLIC_SUBDIR).apply { mkdirs() }
                }
                val outFile = File(targetDir, fileName)
                if (outFile.exists() && outFile.length() > 0L) return
                outFile.outputStream().use { out ->
                    out.write(header, 0, headerLen)
                    while (true) {
                        val n = ds.read(buf, 0, buf.size)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                }
                MediaScannerConnection.scanFile(ctx, arrayOf(outFile.absolutePath), arrayOf(mime), null)
            }
            Log.i("MusikuDownload", "Exported offline track to Music/$PUBLIC_SUBDIR/$fileName")
        } finally {
            runCatching { ds.close() }
        }
    }

    private fun detectAudioFormat(header: ByteArray, len: Int): Pair<String, String> {
        if (len >= 4 && header[0] == 0x66.toByte() && header[1] == 0x4C.toByte() &&
            header[2] == 0x61.toByte() && header[3] == 0x43.toByte()
        ) {
            return "flac" to "audio/flac"
        }
        if (len >= 8 && header[4] == 0x66.toByte() && header[5] == 0x74.toByte() &&
            header[6] == 0x79.toByte() && header[7] == 0x70.toByte()
        ) {
            return "m4a" to "audio/mp4"
        }
        if (len >= 4 && header[0] == 0x1A.toByte() && header[1] == 0x45.toByte() &&
            header[2] == 0xDF.toByte() && header[3] == 0xA3.toByte()
        ) {
            return "webm" to "audio/webm"
        }
        return "m4a" to "audio/mp4"
    }

    private fun sanitizeFileName(raw: String): String =
        raw.replace(Regex("[\\\\/:*?\"<>|]"), "_").replace(Regex("\\s+"), " ").trim().take(80)

    companion object {
        private const val PLAYER_CACHE_BYTES = 512L * 1024L * 1024L
        private const val PUBLIC_SUBDIR = "Musiku"
    }
}
