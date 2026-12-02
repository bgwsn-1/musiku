package app.musiku.playback.audio

import android.media.AudioFormat
import android.media.AudioTrack
import androidx.media3.common.AudioAttributes
import androidx.media3.common.AuxEffectInfo
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import app.musiku.constants.AudioOutputBackend
import timber.log.Timber
import java.nio.ByteBuffer

/**
 * Routes normal (non-exclusive) playback to the user-selected [AudioOutputBackend]:
 * [AudioOutputBackend.AUDIOTRACK] via [DefaultAudioSink], or [AudioOutputBackend.AAUDIO] /
 * [AudioOutputBackend.OPENSL_ES] via [NativeOutputSink] with automatic fallback to AudioTrack.
 */
@UnstableApi
class BackendRouterSink(
    private val audioTrackSink: DefaultAudioSink,
    private val nativeSink: NativeOutputSink,
    private val outputs: AudioOutputs,
) : AudioSink {

    private var active: AudioSink = audioTrackSink
    private var activeBackend = AudioOutputBackend.AUDIOTRACK
    private var lastFormat: Format? = null
    private var lastBufferSize = 0
    private var lastChannels: IntArray? = null
    private var playing = false

    private fun desiredSink(): Pair<AudioSink, AudioOutputBackend> {
        val want = outputs.outputBackend
        return when (want) {
            AudioOutputBackend.AUDIOTRACK -> audioTrackSink to AudioOutputBackend.AUDIOTRACK
            AudioOutputBackend.AAUDIO ->
                if (OutputNative.aaudioSupported()) nativeSink to AudioOutputBackend.AAUDIO
                else audioTrackSink to AudioOutputBackend.AUDIOTRACK
            AudioOutputBackend.OPENSL_ES ->
                if (OutputNative.openslSupported()) nativeSink to AudioOutputBackend.OPENSL_ES
                else audioTrackSink to AudioOutputBackend.AUDIOTRACK
        }
    }

    override fun getFormatSupport(format: Format): Int = audioTrackSink.getFormatSupport(format)

    override fun supportsFormat(format: Format): Boolean = audioTrackSink.supportsFormat(format)

    override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        lastFormat = inputFormat
        lastBufferSize = specifiedBufferSize
        lastChannels = outputChannels
        val (target, backend) = desiredSink()
        if (target !== active) {
            active.reset()
            active = target
        }
        activeBackend = backend
        try {
            active.configure(inputFormat, specifiedBufferSize, outputChannels)
            reportOutput(inputFormat)
        } catch (t: Throwable) {
            if (active !== audioTrackSink) {
                Timber.w(t, "Native output %s failed, falling back to AudioTrack", backend)
                active.reset()
                active = audioTrackSink
                activeBackend = AudioOutputBackend.AUDIOTRACK
                active.configure(inputFormat, specifiedBufferSize, outputChannels)
                reportOutput(inputFormat)
            } else {
                throw t
            }
        }
    }

    private fun reportOutput(inputFormat: Format) {
        if (active === nativeSink) {
            outputs.reportActiveOutput(nativeSink.currentOutputInfo())
            return
        }
        val rate = inputFormat.sampleRate
        val enc = inputFormat.pcmEncoding
        val isFloat = enc == C.ENCODING_PCM_FLOAT
        val bits = when (enc) {
            C.ENCODING_PCM_FLOAT, C.ENCODING_PCM_32BIT -> 32
            C.ENCODING_PCM_24BIT -> 24
            else -> 16
        }
        val chMask = if (inputFormat.channelCount == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
        val aEnc = when (enc) {
            C.ENCODING_PCM_FLOAT -> AudioFormat.ENCODING_PCM_FLOAT
            C.ENCODING_PCM_24BIT -> AudioFormat.ENCODING_PCM_24BIT_PACKED
            C.ENCODING_PCM_32BIT -> AudioFormat.ENCODING_PCM_32BIT
            else -> AudioFormat.ENCODING_PCM_16BIT
        }
        val bytesPerFrame = inputFormat.channelCount.coerceAtLeast(1) * (bits / 8)
        val minBytes = if (rate > 0) AudioTrack.getMinBufferSize(rate, chMask, aEnc) else 0
        val latencyMs = if (rate > 0 && minBytes > 0 && bytesPerFrame > 0) {
            ((minBytes / bytesPerFrame) * 1000) / rate
        } else null
        outputs.reportActiveOutput(
            AudioOutputs.ActiveOutputInfo(
                backend = AudioOutputBackend.AUDIOTRACK,
                sampleRate = rate,
                bits = bits,
                isFloat = isFloat,
                latencyMs = latencyMs,
            ),
        )
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        val (_, wantedBackend) = desiredSink()
        if (wantedBackend != activeBackend && lastFormat != null) {
            val wasPlaying = playing
            active.pause()
            active.reset()
            configure(lastFormat!!, lastBufferSize, lastChannels)
            if (wasPlaying) active.play()
        }
        return try {
            active.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        } catch (t: Throwable) {
            if (active !== audioTrackSink && lastFormat != null) {
                Timber.w(t, "Native output write failed, falling back to AudioTrack")
                active.reset()
                active = audioTrackSink
                activeBackend = AudioOutputBackend.AUDIOTRACK
                active.configure(lastFormat!!, lastBufferSize, lastChannels)
                reportOutput(lastFormat!!)
                if (playing) active.play()
                active.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
            } else {
                throw t
            }
        }
    }

    override fun play() {
        playing = true
        active.play()
    }

    override fun pause() {
        playing = false
        active.pause()
    }

    override fun flush() = active.flush()

    override fun reset() {
        playing = false
        active.reset()
        lastFormat = null
    }

    override fun release() {
        playing = false
        audioTrackSink.release()
        nativeSink.release()
    }

    override fun playToEndOfStream() = active.playToEndOfStream()
    override fun isEnded(): Boolean = active.isEnded()
    override fun hasPendingData(): Boolean = active.hasPendingData()
    override fun getCurrentPositionUs(sourceEnded: Boolean): Long = active.getCurrentPositionUs(sourceEnded)
    override fun handleDiscontinuity() = active.handleDiscontinuity()

    override fun setListener(listener: AudioSink.Listener) {
        audioTrackSink.setListener(listener)
        nativeSink.setListener(listener)
    }

    override fun setPlayerId(playerId: PlayerId?) {
        audioTrackSink.setPlayerId(playerId)
        nativeSink.setPlayerId(playerId)
    }

    override fun setClock(clock: Clock) {
        audioTrackSink.setClock(clock)
        nativeSink.setClock(clock)
    }

    override fun setVolume(volume: Float) {
        audioTrackSink.setVolume(volume)
        nativeSink.setVolume(volume)
    }

    override fun setPlaybackParameters(playbackParameters: PlaybackParameters) {
        audioTrackSink.setPlaybackParameters(playbackParameters)
        nativeSink.setPlaybackParameters(playbackParameters)
    }

    override fun getPlaybackParameters(): PlaybackParameters = active.playbackParameters

    override fun setSkipSilenceEnabled(skipSilenceEnabled: Boolean) {
        audioTrackSink.setSkipSilenceEnabled(skipSilenceEnabled)
        nativeSink.setSkipSilenceEnabled(skipSilenceEnabled)
    }

    override fun getSkipSilenceEnabled(): Boolean = active.skipSilenceEnabled

    override fun setAudioAttributes(audioAttributes: AudioAttributes) {
        audioTrackSink.setAudioAttributes(audioAttributes)
        nativeSink.setAudioAttributes(audioAttributes)
    }

    override fun getAudioAttributes(): AudioAttributes = active.audioAttributes ?: AudioAttributes.DEFAULT

    override fun setAudioSessionId(audioSessionId: Int) {
        audioTrackSink.setAudioSessionId(audioSessionId)
        nativeSink.setAudioSessionId(audioSessionId)
    }

    override fun setAuxEffectInfo(auxEffectInfo: AuxEffectInfo) {
        audioTrackSink.setAuxEffectInfo(auxEffectInfo)
        nativeSink.setAuxEffectInfo(auxEffectInfo)
    }

    override fun enableTunnelingV21() {
        audioTrackSink.enableTunnelingV21()
    }

    override fun disableTunneling() {
        audioTrackSink.disableTunneling()
    }
}
