package app.musiku.player

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.MediaFormat
import android.os.Handler
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import app.musiku.MainActivity
import app.musiku.MusikuApp
import app.musiku.eq.audio.CustomEqualizerAudioProcessor
import app.musiku.eq.audio.EightDAudioProcessor
import app.musiku.eq.audio.KaraokeAudioProcessor
import app.musiku.eq.audio.LoudnessAudioProcessor
import app.musiku.eq.audio.ReverbAudioProcessor
import app.musiku.eq.audio.SpatialAudioProcessor
import app.musiku.eq.audio.StageAudioProcessor
import app.musiku.eq.mixer.MixerAudioProcessor
import androidx.media3.common.audio.AudioProcessor
import app.musiku.playback.audio.AudioDecoderPolicy
import app.musiku.playback.audio.BackendRouterSink
import app.musiku.playback.audio.NativeOutputSink
import app.musiku.playback.audio.PrecisionSink
import app.musiku.playback.audio.pass.PassRouterSink
import app.musiku.playback.audio.pass.PassSink
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * Owns the real ExoPlayer(s) and dual-player ping-pong [CrossfadeEngine]. Because it is a
 * MediaSessionService the music keeps playing with the screen off and shows up on the lock screen
 * / notification shade / Bluetooth controls.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlaybackService : MediaSessionService() {

    private var session: MediaSession? = null
    private lateinit var activePlayer: ExoPlayer
    private var standbyPlayer: ExoPlayer? = null
    private var crossfade: CrossfadeEngine? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private fun createExoPlayer(handleBecomingNoisy: Boolean): ExoPlayer {
        val app = application as MusikuApp
        val eqProcessor = CustomEqualizerAudioProcessor()
        app.equalizerService.addAudioProcessor(eqProcessor)
        val mixerProcessor = MixerAudioProcessor(app.audioLabStore.mixer)
        var precisionSinkRef: PrecisionSink? = null
        var passRouterRef: PassRouterSink? = null
        fun updateSourceFormat(format: Format?) {
            precisionSinkRef?.sourceFormat = format
            passRouterRef?.sourceFormat = format
        }
        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink {
                val processors: Array<AudioProcessor> = arrayOf(
                    KaraokeAudioProcessor(app.audioFx),
                    eqProcessor,
                    mixerProcessor,
                    StageAudioProcessor(app.audioFx),
                    SpatialAudioProcessor(app.audioFx),
                    ReverbAudioProcessor(app.audioFx),
                    LoudnessAudioProcessor(app.audioFx),
                    EightDAudioProcessor(app.audioFx),
                )
                val defaultAudioSink = DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(true)
                    .setEnableAudioTrackPlaybackParams(true)
                    .setAudioProcessors(processors)
                    .build()
                val nativeOutputSink = NativeOutputSink(app.audioOutputs, processors)
                val backendRouter = BackendRouterSink(defaultAudioSink, nativeOutputSink, app.audioOutputs)
                val precisionSink = PrecisionSink(backendRouter, app.audioOutputs).also {
                    precisionSinkRef = it
                }
                return PassRouterSink(precisionSink, PassSink(app.audioPass), app.audioPass).also {
                    passRouterRef = it
                }
            }

            override fun buildAudioRenderers(
                context: Context,
                extensionRendererMode: Int,
                mediaCodecSelector: MediaCodecSelector,
                enableDecoderFallback: Boolean,
                audioSink: AudioSink,
                eventHandler: Handler,
                eventListener: AudioRendererEventListener,
                out: ArrayList<Renderer>,
            ) {
                out.add(
                    object : MediaCodecAudioRenderer(
                        context,
                        mediaCodecSelector,
                        enableDecoderFallback,
                        eventHandler,
                        eventListener,
                        audioSink,
                    ) {
                        override fun supportsFormat(
                            mediaCodecSelector: MediaCodecSelector,
                            format: Format,
                        ): Int {
                            updateSourceFormat(format)
                            return super.supportsFormat(mediaCodecSelector, format)
                        }

                        override fun onInputFormatChanged(formatHolder: FormatHolder): DecoderReuseEvaluation? {
                            formatHolder.format?.let(::updateSourceFormat)
                            return super.onInputFormatChanged(formatHolder)
                        }

                        override fun getMediaFormat(
                            format: Format,
                            codecMimeType: String,
                            codecMaxInputSize: Int,
                            codecOperatingRate: Float,
                        ): MediaFormat {
                            updateSourceFormat(format)
                            return super.getMediaFormat(format, codecMimeType, codecMaxInputSize, codecOperatingRate)
                        }
                    },
                )
            }
        }.setMediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
            val base = MediaCodecSelector.DEFAULT.getDecoderInfos(
                mimeType,
                requiresSecureDecoder,
                requiresTunnelingDecoder,
            )
            AudioDecoderPolicy.selectDecoders(mimeType, base, hasFfmpegFallback = false)
        }
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 20_000,
                /* maxBufferMs = */ 60_000,
                /* bufferForPlaybackMs = */ 1_500,
                /* bufferForPlaybackAfterRebufferMs = */ 3_000,
            )
            .build()
        return ExoPlayer.Builder(this, renderersFactory)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(DefaultMediaSourceFactory(app.downloads.playbackDataSourceFactory()))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ false,
            )
            .setHandleAudioBecomingNoisy(handleBecomingNoisy)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
    }

    override fun onCreate() {
        super.onCreate()
        val app = application as MusikuApp
        activePlayer = createExoPlayer(handleBecomingNoisy = true)

        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        session = MediaSession.Builder(this, activePlayer)
            .setSessionActivity(open)
            .setCallback(object : MediaSession.Callback {
                // Controllers only know the mediaId; the service decides what to actually stream.
                override fun onAddMediaItems(
                    mediaSession: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    mediaItems: MutableList<MediaItem>,
                ): ListenableFuture<MutableList<MediaItem>> {
                    val fixed = mediaItems.map {
                        it.buildUpon().setUri("$STREAM_SCHEME://track/${it.mediaId}").build()
                    }.toMutableList()
                    return Futures.immediateFuture(fixed)
                }
            })
            .build()

        crossfade = CrossfadeEngine(
            scope = serviceScope,
            active = { activePlayer },
            standby = { standbyPlayer ?: createExoPlayer(handleBecomingNoisy = false).also { standbyPlayer = it } },
            onHandoff = ::adoptPlayer,
            isEnabled = { app.library.crossfade.value },
            fadeDurationMs = { app.library.cfSec.value * 1000L },
        ).also { it.start() }
    }

    private fun adoptPlayer(outgoing: ExoPlayer, incoming: ExoPlayer) {
        activePlayer = incoming
        standbyPlayer = outgoing
        session?.player = incoming
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        crossfade?.stop()
        crossfade = null
        serviceScope.cancel()
        session?.run {
            player.release()
            release()
        }
        standbyPlayer?.release()
        standbyPlayer = null
        session = null
        super.onDestroy()
    }
}
