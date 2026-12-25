package cc.yapcam.yapclear

import android.content.Context
import java.nio.ByteBuffer

/** Native DeepFilterNet3 voice-isolation engine (Rust, 48 kHz, 480-sample steps). */
object Engine {
    const val RATE = 48_000
    const val STEP = 480
    private const val MODEL_ASSET = "deepfilternet3.bin"

    @Volatile private var loaded = false

    fun load() {
        if (loaded) return
        synchronized(this) {
            if (!loaded) {
                System.loadLibrary("yapclear")
                loaded = true
            }
        }
    }

    /** Loads the bundled DeepFilterNet3 weights into a direct ByteBuffer for JNI. */
    fun modelBytes(context: Context): ByteBuffer {
        val bytes = context.assets.open(MODEL_ASSET).use { it.readBytes() }
        return ByteBuffer.allocateDirect(bytes.size).apply { put(bytes); rewind() }
    }

    @JvmStatic external fun open(model: ByteBuffer, size: Int): Long
    @JvmStatic external fun twin(voice: Long): Long
    @JvmStatic external fun late(voice: Long): Int
    @JvmStatic external fun clean(voice: Long, sound: ByteBuffer, steps: Int): Int
    @JvmStatic external fun close(voice: Long)
}
