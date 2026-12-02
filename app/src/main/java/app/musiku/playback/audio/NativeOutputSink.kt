package app.musiku.playback.audio

import androidx.media3.common.AudioAttributes
import androidx.media3.common.AuxEffectInfo
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.audio.AudioProcessingPipeline
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.SilenceSkippingAudioProcessor
import com.google.common.collect.ImmutableList
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * [AudioSink] backed by native AAudio (shared mode) or OpenSL ES in `libmochypass.so`,
 * running the full Audio Lab [AudioProcessor] chain before writing PCM to native.
 */
@UnstableApi
class NativeOutputSink(
    private val outputs: AudioOutputs,
    processors: Array<AudioProcessor>,
) : AudioSink {

    private val silenceProcessor = SilenceSkippingAudioProcessor()
    private val sonicProcessor = SonicAudioProcessor()
    private val pipeline = AudioProcessingPipeline(
        ImmutableList.builder<AudioProcessor>()
            .addAll(processors.asList())
            .add(silenceProcessor)
            .add(sonicProcessor)
            .build(),
    )

    private var listener: AudioSink.Listener? = null
    private var attributes = AudioAttributes.DEFAULT
    private var playbackParameters = PlaybackParameters.DEFAULT
    private var skipSilence = false
    private var volume = 1.0f
    private var playing = false

    private var inputFormat: Format? = null
    private var outFormat: AudioFormat = AudioFormat.NOT_SET
    private var openedBackend = app.musiku.constants.AudioOutputBackend.AUDIOTRACK
    private var handle: Long = 0L
    private var isFloatOutput = false

    fun currentOutputInfo(): AudioOutputs.ActiveOutputInfo {
        val rate = outFormat.sampleRate
        val latency = when {
            handle == 0L || rate <= 0 -> null
            openedBackend == app.musiku.constants.AudioOutputBackend.AAUDIO ->
                OutputNative.aaudioLatencyMs(handle).takeIf { it > 0 }
            openedBackend == app.musiku.constants.AudioOutputBackend.OPENSL_ES ->
                (4096 * 1000) / rate
            else -> null
        }
        return AudioOutputs.ActiveOutputInfo(
            backend = openedBackend,
            sampleRate = rate,
            bits = if (isFloatOutput) 32 else 16,
            isFloat = isFloatOutput,
            latencyMs = latency,
        )
    }

    private var startUs = C.TIME_UNSET
    private var writtenFrames = 0L
    private var queuedInputFrames = 0L
    private var draining = false

    private var directScratch: ByteBuffer? = null
    private var pendingOut: ByteBuffer? = null

    override fun getFormatSupport(format: Format): Int {
        if (format.sampleMimeType != MimeTypes.AUDIO_RAW) return AudioSink.SINK_FORMAT_UNSUPPORTED
        return when (format.pcmEncoding) {
            C.ENCODING_PCM_16BIT, C.ENCODING_PCM_FLOAT -> AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY
            C.ENCODING_PCM_24BIT, C.ENCODING_PCM_32BIT -> AudioSink.SINK_FORMAT_SUPPORTED_WITH_TRANSCODING
            else -> AudioSink.SINK_FORMAT_UNSUPPORTED
        }
    }

    override fun supportsFormat(format: Format): Boolean =
        getFormatSupport(format) != AudioSink.SINK_FORMAT_UNSUPPORTED

    override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        closeNative()
        this.inputFormat = inputFormat
        val reqFormat = AudioFormat(inputFormat.sampleRate, inputFormat.channelCount, inputFormat.pcmEncoding)
        outFormat = pipeline.configure(reqFormat)
        pipeline.flush()
        pendingOut = null
        startUs = C.TIME_UNSET
        writtenFrames = 0L
        queuedInputFrames = 0L
        draining = false

        val backend = outputs.outputBackend
        openedBackend = backend
        openNative(backend, outFormat)
    }

    private fun openNative(backend: app.musiku.constants.AudioOutputBackend, fmt: AudioFormat) {
        val rate = fmt.sampleRate
        val channels = fmt.channelCount
        when (backend) {
            app.musiku.constants.AudioOutputBackend.AAUDIO -> {
                val wantFloat = fmt.encoding == C.ENCODING_PCM_FLOAT
                handle = try {
                    isFloatOutput = wantFloat
                    OutputNative.aaudioOpen(rate, channels, wantFloat)
                } catch (e: Throwable) {
                    if (wantFloat) {
                        isFloatOutput = false
                        OutputNative.aaudioOpen(rate, channels, false)
                    } else throw AudioSink.ConfigurationException(e, inputFormat!!)
                }
            }
            app.musiku.constants.AudioOutputBackend.OPENSL_ES -> {
                isFloatOutput = false
                handle = try {
                    OutputNative.openslOpen(rate, channels)
                } catch (e: Throwable) {
                    throw AudioSink.ConfigurationException(e, inputFormat!!)
                }
            }
            app.musiku.constants.AudioOutputBackend.AUDIOTRACK -> {
                throw IllegalStateException("NativeOutputSink called with AUDIOTRACK")
            }
        }
        if (playing && handle != 0L) nativePlay()
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        val fmt = inputFormat ?: return true
        if (handle == 0L) return false
        draining = false

        if (startUs == C.TIME_UNSET) {
            startUs = presentationTimeUs
        } else if (!buffer.hasRemaining()) {
            // no-op
        } else {
            val expected = startUs + framesToUs(queuedInputFrames, fmt.sampleRate)
            if (abs(presentationTimeUs - expected) > 200_000) {
                startUs += presentationTimeUs - expected
                listener?.onPositionDiscontinuity()
            }
        }

        if (pipeline.isOperational) {
            if (!flushPendingOut()) return false
            if (buffer.hasRemaining()) {
                val before = buffer.remaining()
                pipeline.queueInput(buffer)
                val consumed = before - buffer.remaining()
                val inFrameBytes = bytesPerSample(fmt.pcmEncoding) * fmt.channelCount
                if (inFrameBytes > 0) queuedInputFrames += consumed / inFrameBytes
            }
            drainPipeline()
            return !buffer.hasRemaining() && pendingOut == null
        } else {
            val inFrameBytes = bytesPerSample(fmt.pcmEncoding) * fmt.channelCount
            val before = buffer.remaining()
            val ok = writeDirectBuffer(buffer, outFormat)
            val consumed = before - buffer.remaining()
            if (inFrameBytes > 0) queuedInputFrames += consumed / inFrameBytes
            return ok
        }
    }

    private fun drainPipeline() {
        while (true) {
            if (!flushPendingOut()) return
            val output = pipeline.output
            if (!output.hasRemaining()) return
            if (!writeDirectBuffer(output, outFormat)) {
                pendingOut = output
                return
            }
        }
    }

    private fun flushPendingOut(): Boolean {
        val pending = pendingOut ?: return true
        if (!pending.hasRemaining()) {
            pendingOut = null
            return true
        }
        val ok = writeDirectBuffer(pending, outFormat)
        if (ok) pendingOut = null
        return ok
    }

    private fun writeDirectBuffer(src: ByteBuffer, fmt: AudioFormat): Boolean {
        if (!src.hasRemaining()) return true
        val h = handle
        if (h == 0L) return false
        val prepared = preparePcm(src, fmt.encoding, isFloatOutput)
        val outFrameBytes = fmt.channelCount * (if (isFloatOutput) 4 else 2)
        val wrote = try {
            when (openedBackend) {
                app.musiku.constants.AudioOutputBackend.AAUDIO ->
                    OutputNative.aaudioWrite(h, prepared, prepared.position(), prepared.remaining(), volume)
                app.musiku.constants.AudioOutputBackend.OPENSL_ES ->
                    OutputNative.openslWrite(h, prepared, prepared.position(), prepared.remaining(), volume)
                else -> 0
            }
        } catch (e: Throwable) {
            throw AudioSink.WriteException(0, inputFormat!!, false).initCause(e) as AudioSink.WriteException
        }
        if (wrote > 0) {
            val frames = wrote / outFrameBytes
            writtenFrames += frames
            if (prepared === src) {
                src.position(src.position() + wrote)
            } else {
                val srcBytesPerFrame = bytesPerSample(fmt.encoding) * fmt.channelCount
                src.position((src.position() + frames * srcBytesPerFrame).coerceAtMost(src.limit()))
            }
        }
        return !src.hasRemaining()
    }

    private fun preparePcm(src: ByteBuffer, srcEncoding: Int, targetFloat: Boolean): ByteBuffer {
        if (src.isDirect && ((targetFloat && srcEncoding == C.ENCODING_PCM_FLOAT) || (!targetFloat && srcEncoding == C.ENCODING_PCM_16BIT))) {
            return src
        }
        val srcBps = bytesPerSample(srcEncoding)
        val samples = src.remaining() / srcBps
        val dstBps = if (targetFloat) 4 else 2
        val needed = samples * dstBps
        val dst = directScratch?.takeIf { it.capacity() >= needed }
            ?: ByteBuffer.allocateDirect(maxOf(needed, 16_384)).order(ByteOrder.LITTLE_ENDIAN).also { directScratch = it }
        dst.clear()
        val dup = src.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        if (targetFloat) {
            when (srcEncoding) {
                C.ENCODING_PCM_FLOAT -> dst.put(dup)
                C.ENCODING_PCM_16BIT -> while (dup.remaining() >= 2) dst.putFloat(dup.short / 32768f)
                C.ENCODING_PCM_24BIT -> while (dup.remaining() >= 3) {
                    val v = (dup.get().toInt() and 0xFF) or ((dup.get().toInt() and 0xFF) shl 8) or (dup.get().toInt() shl 16)
                    dst.putFloat(v / 8388608f)
                }
                C.ENCODING_PCM_32BIT -> while (dup.remaining() >= 4) dst.putFloat(dup.int / 2147483648f)
            }
        } else {
            when (srcEncoding) {
                C.ENCODING_PCM_16BIT -> dst.put(dup)
                C.ENCODING_PCM_FLOAT -> while (dup.remaining() >= 4) {
                    val s = (dup.float.coerceIn(-1f, 1f) * 32767f).roundToInt().toShort()
                    dst.putShort(s)
                }
                C.ENCODING_PCM_24BIT -> while (dup.remaining() >= 3) {
                    dup.get()
                    val lo = dup.get().toInt() and 0xFF
                    val hi = dup.get().toInt()
                    dst.putShort(((hi shl 8) or lo).toShort())
                }
                C.ENCODING_PCM_32BIT -> while (dup.remaining() >= 4) {
                    dst.putShort((dup.int shr 16).toShort())
                }
            }
        }
        dst.flip()
        return dst
    }

    override fun playToEndOfStream() {
        draining = true
        if (pipeline.isOperational) {
            pipeline.queueEndOfStream()
            drainPipeline()
        }
    }

    override fun isEnded(): Boolean {
        if (!draining || pendingOut != null) return false
        if (pipeline.isOperational && !pipeline.isEnded) return false
        return playedFrames() >= writtenFrames
    }

    override fun hasPendingData(): Boolean =
        pendingOut != null || playedFrames() < writtenFrames

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        if (handle == 0L || startUs == C.TIME_UNSET || outFormat.sampleRate <= 0) {
            return AudioSink.CURRENT_POSITION_NOT_SET
        }
        val played = minOf(playedFrames(), writtenFrames)
        return startUs + framesToUs(played, outFormat.sampleRate)
    }

    private fun playedFrames(): Long {
        val h = handle
        if (h == 0L) return 0L
        return when (openedBackend) {
            app.musiku.constants.AudioOutputBackend.AAUDIO -> OutputNative.aaudioPlayedFrames(h)
            app.musiku.constants.AudioOutputBackend.OPENSL_ES -> OutputNative.openslPlayedFrames(h)
            else -> 0L
        }
    }

    private fun nativePlay() {
        val h = handle
        if (h == 0L) return
        when (openedBackend) {
            app.musiku.constants.AudioOutputBackend.AAUDIO -> OutputNative.aaudioPlay(h)
            app.musiku.constants.AudioOutputBackend.OPENSL_ES -> OutputNative.openslPlay(h)
            else -> Unit
        }
    }

    private fun nativePause() {
        val h = handle
        if (h == 0L) return
        when (openedBackend) {
            app.musiku.constants.AudioOutputBackend.AAUDIO -> OutputNative.aaudioPause(h)
            app.musiku.constants.AudioOutputBackend.OPENSL_ES -> OutputNative.openslPause(h)
            else -> Unit
        }
    }

    private fun nativeFlush() {
        val h = handle
        if (h == 0L) return
        when (openedBackend) {
            app.musiku.constants.AudioOutputBackend.AAUDIO -> OutputNative.aaudioFlush(h)
            app.musiku.constants.AudioOutputBackend.OPENSL_ES -> OutputNative.openslFlush(h)
            else -> Unit
        }
    }

    private fun closeNative() {
        val h = handle
        if (h == 0L) return
        handle = 0L
        when (openedBackend) {
            app.musiku.constants.AudioOutputBackend.AAUDIO -> OutputNative.aaudioClose(h)
            app.musiku.constants.AudioOutputBackend.OPENSL_ES -> OutputNative.openslClose(h)
            else -> Unit
        }
    }

    override fun play() {
        playing = true
        nativePlay()
    }

    override fun pause() {
        playing = false
        nativePause()
    }

    override fun flush() {
        pipeline.flush()
        nativeFlush()
        pendingOut = null
        startUs = C.TIME_UNSET
        writtenFrames = 0L
        queuedInputFrames = 0L
        draining = false
    }

    override fun reset() {
        flush()
        closeNative()
        pipeline.reset()
        inputFormat = null
        outFormat = AudioFormat.NOT_SET
    }

    override fun release() = reset()

    override fun setVolume(volume: Float) {
        this.volume = volume.coerceIn(0f, 1f)
    }

    override fun setListener(listener: AudioSink.Listener) {
        this.listener = listener
    }

    override fun handleDiscontinuity() = Unit

    override fun setPlaybackParameters(playbackParameters: PlaybackParameters) {
        this.playbackParameters = playbackParameters
        sonicProcessor.setSpeed(playbackParameters.speed)
        sonicProcessor.setPitch(playbackParameters.pitch)
    }

    override fun getPlaybackParameters(): PlaybackParameters = playbackParameters

    override fun setSkipSilenceEnabled(skipSilenceEnabled: Boolean) {
        skipSilence = skipSilenceEnabled
        silenceProcessor.setEnabled(skipSilenceEnabled)
    }

    override fun getSkipSilenceEnabled(): Boolean = skipSilence

    override fun setAudioAttributes(audioAttributes: AudioAttributes) {
        attributes = audioAttributes
    }

    override fun getAudioAttributes(): AudioAttributes = attributes

    override fun setAudioSessionId(audioSessionId: Int) = Unit
    override fun setAuxEffectInfo(auxEffectInfo: AuxEffectInfo) = Unit
    override fun enableTunnelingV21() = Unit
    override fun disableTunneling() = Unit

    private fun framesToUs(frames: Long, rate: Int): Long = frames * 1_000_000L / rate

    private fun bytesPerSample(encoding: Int): Int = when (encoding) {
        C.ENCODING_PCM_16BIT -> 2
        C.ENCODING_PCM_24BIT -> 3
        C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 4
        else -> 2
    }
}
