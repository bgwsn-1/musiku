package app.musiku.eq.audio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import app.musiku.eq.AudioFxService
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class KaraokeParams(
    val enabled: Boolean = false,
    /** 0f = pure karaoke (vocal removed), 1f = full original vocal */
    val vocalLevel: Float = 0f,
)

internal object KaraokeNative {
    val loaded: Boolean by lazy { runCatching { System.loadLibrary("mochystage") }.isSuccess }

    external fun create(sampleRate: Int): Long
    external fun setParams(handle: Long, enabled: Boolean, vocalLevel: Float)
    external fun process(handle: Long, input: ByteBuffer, inputOffset: Int, output: ByteBuffer, frames: Int): Boolean
    external fun clear(handle: Long)
    external fun destroy(handle: Long)
}

/**
 * Real-time C++ STFT Karaoke vocal suppressor running on stereo 16-bit PCM.
 * Runs at the head of the DSP chain so EQ, reverb, and spatial effects stay intact over the
 * instrumental track, and consumes 0% CPU when disabled and faded back to dry.
 */
@UnstableApi
@Suppress("DEPRECATION")
class KaraokeAudioProcessor(private val service: AudioFxService) : AudioProcessor {

    private var pendingFormat = AudioProcessor.AudioFormat.NOT_SET
    private var sampleRate = 0
    private var handle = 0L

    private var buffer: ByteBuffer = EMPTY_BUFFER
    private var outputBuffer: ByteBuffer = EMPTY_BUFFER
    private var directCopy: ByteBuffer = EMPTY_BUFFER
    private var inputEnded = false

    private var pushed: KaraokeParams? = null
    private var idle = true

    override fun configure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT ||
            inputAudioFormat.channelCount != 2 ||
            !KaraokeNative.loaded
        ) {
            pendingFormat = AudioProcessor.AudioFormat.NOT_SET
            return AudioProcessor.AudioFormat.NOT_SET
        }
        pendingFormat = inputAudioFormat
        return inputAudioFormat
    }

    override fun isActive(): Boolean = pendingFormat != AudioProcessor.AudioFormat.NOT_SET

    override fun queueInput(inputBuffer: ByteBuffer) {
        val bytes = inputBuffer.remaining()
        if (bytes == 0) return
        if (sampleRate == 0) {
            inputBuffer.position(inputBuffer.limit())
            return
        }

        val params = service.karaoke
        if (idle && !params.enabled) {
            if (handle != 0L) release()
            val out = replaceOutputBuffer(bytes)
            out.put(inputBuffer)
            out.flip()
            return
        }

        if (handle == 0L) {
            handle = KaraokeNative.create(sampleRate)
            pushed = null
            if (handle == 0L) {
                val out = replaceOutputBuffer(bytes)
                out.put(inputBuffer)
                out.flip()
                return
            }
        }

        if (params !== pushed) {
            KaraokeNative.setParams(handle, params.enabled, params.vocalLevel)
            pushed = params
        }

        val frames = bytes / 4 // stereo 16-bit PCM = 4 bytes per frame
        val source = if (inputBuffer.isDirect) inputBuffer else copyToDirect(inputBuffer)
        val out = replaceOutputBuffer(frames * 4)
        idle = KaraokeNative.process(handle, source, source.position(), out, frames)
        out.position(0)
        out.limit(frames * 4)
        inputBuffer.position(inputBuffer.limit())

        if (idle && !params.enabled) release()
    }

    private fun copyToDirect(input: ByteBuffer): ByteBuffer {
        val size = input.remaining()
        if (directCopy.capacity() < size) {
            directCopy = ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder())
        }
        directCopy.clear()
        directCopy.put(input.duplicate())
        directCopy.flip()
        return directCopy
    }

    private fun replaceOutputBuffer(size: Int): ByteBuffer {
        if (buffer.capacity() < size) {
            buffer = ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder())
        } else {
            buffer.clear()
        }
        outputBuffer = buffer
        return buffer
    }

    override fun queueEndOfStream() {
        inputEnded = true
    }

    override fun getOutput(): ByteBuffer {
        val out = outputBuffer
        outputBuffer = EMPTY_BUFFER
        return out
    }

    override fun isEnded(): Boolean = inputEnded && outputBuffer === EMPTY_BUFFER

    @Deprecated("Deprecated in Java")
    override fun flush() {
        outputBuffer = EMPTY_BUFFER
        inputEnded = false
        val format = pendingFormat
        if (format == AudioProcessor.AudioFormat.NOT_SET) return
        if (format.sampleRate != sampleRate) {
            release()
            sampleRate = format.sampleRate
        }
        if (service.karaoke.enabled) {
            if (handle == 0L) handle = KaraokeNative.create(sampleRate)
            else KaraokeNative.clear(handle)
        } else if (handle != 0L) {
            release()
        }
        pushed = null
        idle = !service.karaoke.enabled
    }

    override fun reset() {
        outputBuffer = EMPTY_BUFFER
        inputEnded = false
        release()
        pendingFormat = AudioProcessor.AudioFormat.NOT_SET
        sampleRate = 0
    }

    private fun release() {
        if (handle != 0L) KaraokeNative.destroy(handle)
        handle = 0L
    }

    companion object {
        private val EMPTY_BUFFER: ByteBuffer = ByteBuffer.allocateDirect(0).order(ByteOrder.nativeOrder())
    }
}
