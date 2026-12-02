package app.musiku.playback.audio

import java.nio.ByteBuffer

/** JNI bridge to shared AAudio and OpenSL ES output backends in `libmochypass.so`. */
object OutputNative {
    init {
        System.loadLibrary("mochypass")
    }

    external fun aaudioSupported(): Boolean
    external fun aaudioOpen(rate: Int, channels: Int, isFloat: Boolean): Long
    external fun aaudioWrite(handle: Long, data: ByteBuffer, offset: Int, size: Int, volume: Float): Int
    external fun aaudioPlay(handle: Long)
    external fun aaudioPause(handle: Long)
    external fun aaudioFlush(handle: Long)
    external fun aaudioPlayedFrames(handle: Long): Long
    external fun aaudioLatencyMs(handle: Long): Int
    external fun aaudioClose(handle: Long)

    external fun openslSupported(): Boolean
    external fun openslOpen(rate: Int, channels: Int): Long
    external fun openslWrite(handle: Long, data: ByteBuffer, offset: Int, size: Int, volume: Float): Int
    external fun openslPlay(handle: Long)
    external fun openslPause(handle: Long)
    external fun openslFlush(handle: Long)
    external fun openslPlayedFrames(handle: Long): Long
    external fun openslClose(handle: Long)
}
