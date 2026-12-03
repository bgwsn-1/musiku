package app.musiku

import android.app.Application
import android.content.Intent
import app.musiku.constants.AudioQuality
import app.musiku.constants.AudioQualityKey
import app.musiku.constants.audioLabDataStore
import app.musiku.constants.toEnum
import app.musiku.data.AppleMotionVideo
import app.musiku.data.ArtistArtworkVideo
import app.musiku.data.Canvas
import app.musiku.data.Library
import app.musiku.data.LyricsRepo
import app.musiku.data.OfflineDownloads
import app.musiku.data.ProviderHealth
import app.musiku.data.Spotify
import app.musiku.data.SpotifyAuth
import app.musiku.data.SpotifyImporter
import app.musiku.data.StreamResolver
import app.musiku.data.UpdateWorker
import app.musiku.data.YtMusic
import app.musiku.eq.AudioFxService
import app.musiku.eq.AudioLabStore
import app.musiku.eq.EqualizerService
import app.musiku.eq.autoeq.AutoEqRepository
import app.musiku.eq.mixer.MixerStore
import app.musiku.eq.mixer.ModuleProcessors
import app.musiku.eq.stage.StageNative
import app.musiku.playback.audio.AudioOutputs
import app.musiku.playback.audio.pass.AudioPass
import app.musiku.player.PlayerController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Process-wide singletons. The playback service and the UI share the same instances. */
class MusikuApp : Application() {
    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(app.musiku.i18n.AppLanguage.wrapContext(base))
    }

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .build()
    }
    val yt: YtMusic by lazy { YtMusic(http) }
    val lyrics: LyricsRepo by lazy { LyricsRepo(http, yt) }
    val streams: StreamResolver by lazy { StreamResolver(http) }
    val library: Library by lazy { Library(this, scope) }
    val audioFx: AudioFxService by lazy { AudioFxService() }
    val equalizerService: EqualizerService by lazy { EqualizerService() }
    val eqProfiles: app.musiku.eq.data.EQProfileRepository by lazy { app.musiku.eq.data.EQProfileRepository(this) }
    val moduleProcessors: ModuleProcessors by lazy { ModuleProcessors() }
    val mixerStore: MixerStore by lazy { MixerStore(this, moduleProcessors) }
    val audioLabStore: AudioLabStore by lazy { AudioLabStore(this, equalizerService, audioFx, eqProfiles, mixerStore) }
    val autoEqRepository: AutoEqRepository by lazy { AutoEqRepository(this) }
    val audioOutputs: AudioOutputs by lazy { AudioOutputs(this) }
    val audioPass: AudioPass by lazy { AudioPass(this, audioOutputs) }
    val downloads: OfflineDownloads by lazy { OfflineDownloads(this, scope, streams, library) }
    val player: PlayerController by lazy {
        PlayerController(
            this,
            scope,
            library,
            yt,
            onTrackError = { streams.invalidate(it) },
            onTracksQueued = { streams.registerTracks(it) },
        )
    }
    val spotifyAuth: SpotifyAuth by lazy { SpotifyAuth(this, scope, http) }
    val spotify: Spotify by lazy { Spotify(http, spotifyAuth) }
    val canvas: Canvas by lazy { Canvas(this, http) }
    val providerHealth: ProviderHealth by lazy { ProviderHealth(http) }
    val artistVideo: ArtistArtworkVideo by lazy { ArtistArtworkVideo(http) }
    val appleMotionVideo: AppleMotionVideo by lazy { AppleMotionVideo(this, http) }
    val importer: SpotifyImporter by lazy { SpotifyImporter(spotify, yt, library) }

    /** A playlist link arriving from the share sheet or a VIEW intent, picked up by AppRoot. */
    val pendingSpotify = MutableStateFlow<String?>(null)

    override fun onCreate() {
        super.onCreate()
        UpdateWorker.schedule(this)
        // Touch audioLabStore so saved EQ/FX/Mixer settings are applied at startup.
        audioLabStore
        scope.launch {
            audioLabDataStore.data.collect { prefs ->
                val q = prefs[AudioQualityKey].toEnum(AudioQuality.AUTO)
                streams.preferLossless = q != AudioQuality.LOW && q != AudioQuality.MEDIUM
                streams.preferHiRes = q == AudioQuality.LOSSLESS
                audioOutputs.outputBackend = prefs[app.musiku.constants.AudioOutputBackendKey].toEnum(app.musiku.constants.AudioOutputBackend.AUDIOTRACK)
                audioOutputs.manualSampleRate = prefs[app.musiku.constants.OutputSampleRateKey].toEnum(app.musiku.constants.OutputSampleRate.AUTO)
                audioOutputs.manualBitDepth = prefs[app.musiku.constants.OutputBitDepthKey].toEnum(app.musiku.constants.OutputBitDepth.AUTO)
                audioOutputs.ditherMode = prefs[app.musiku.constants.DitherModeKey].toEnum(app.musiku.constants.DitherMode.TPDF)
            }
        }
        scope.launch(Dispatchers.IO) {
            if (StageNative.loaded) {
                runCatching {
                    assets.open("stage_hrtf.bin").use { StageNative.loadHrtf(it.readBytes()) }
                }
            }
        }
    }

    fun handleIntent(intent: Intent?) {
        if (intent == null) return
        val text = when (intent.action) {
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            Intent.ACTION_VIEW -> intent.dataString
            else -> null
        } ?: return
        if (spotify.looksLikePlaylist(text)) pendingSpotify.value = text
    }
}
