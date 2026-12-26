package cc.yapcam.yapgif

import java.io.OutputStream
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

enum class GifLoopMode(val key: String) {
    Forward("forward"),
    Bounce("bounce"),
    Reverse("reverse");

    companion object {
        fun of(key: String?): GifLoopMode = entries.firstOrNull { it.key == key } ?: Forward
    }
}

data class GifSettings(
    val startSeconds: Double = 0.0,
    val endSeconds: Double = 0.0,
    val fps: Int = 15,
    val maxDimension: Int = 480,
    val speed: Double = 1.0,
    val loopMode: GifLoopMode = GifLoopMode.Forward,
)

object GifModel {
    const val MIN_SPAN: Double = 0.4
    const val MAX_SPAN: Double = 15.0
    val fpsChoices = listOf(10, 12, 15, 20)
    val speedChoices = listOf(0.5, 1.0, 1.5, 2.0)
    val sizeChoices = listOf(360, 480, 720)

    fun normalizedRange(duration: Double, start: Double, end: Double): Pair<Double, Double> {
        val total = duration.coerceAtLeast(0.0)
        if (total <= 0.0) return 0.0 to 0.0
        val minSpan = minOf(MIN_SPAN, total)
        val rawEnd = if (end <= 0.0) minOf(total, 5.0) else end
        val clampedStart = start.coerceIn(0.0, (total - minSpan).coerceAtLeast(0.0))
        val maxAllowed = minOf(total, clampedStart + MAX_SPAN)
        val clampedEnd = rawEnd.coerceIn((clampedStart + minSpan).coerceAtMost(maxAllowed), maxAllowed)
        return clampedStart to clampedEnd
    }

    fun clipDuration(duration: Double, settings: GifSettings): Double {
        val (s, e) = normalizedRange(duration, settings.startSeconds, settings.endSeconds)
        return (e - s).coerceAtLeast(0.0)
    }

    fun sampleTimes(duration: Double, settings: GifSettings): List<Double> {
        val (s, e) = normalizedRange(duration, settings.startSeconds, settings.endSeconds)
        val span = (e - s).coerceAtLeast(0.1)
        val speed = settings.speed.coerceAtLeast(0.25)
        val playbackSeconds = span / speed
        val fps = settings.fps.coerceIn(5, 24)
        val count = (playbackSeconds * fps).roundToInt().coerceIn(2, 160)
        val forward = List(count) { i -> s + span * (i.toDouble() / (count - 1).coerceAtLeast(1)) }
        return when (settings.loopMode) {
            GifLoopMode.Forward -> forward
            GifLoopMode.Reverse -> forward.reversed()
            GifLoopMode.Bounce -> if (forward.size <= 2) forward else forward + forward.subList(1, forward.size - 1).reversed()
        }
    }

    fun outputDimensions(sourceWidth: Int, sourceHeight: Int, maxDimension: Int): Pair<Int, Int> {
        val sw = sourceWidth.coerceAtLeast(2)
        val sh = sourceHeight.coerceAtLeast(2)
        val cap = maxDimension.coerceAtLeast(120)
        val longest = maxOf(sw, sh)
        if (longest <= cap) return (sw and 1.inv()) to (sh and 1.inv())
        val scale = cap.toDouble() / longest.toDouble()
        val w = ((sw * scale).roundToInt().coerceAtLeast(2)) and 1.inv()
        val h = ((sh * scale).roundToInt().coerceAtLeast(2)) and 1.inv()
        return w to h
    }

    fun formatTime(seconds: Double): String {
        val clamped = if (seconds.isFinite() && seconds > 0.0) seconds else 0.0
        val mins = (clamped / 60.0).toInt()
        val secs = clamped - mins * 60.0
        return String.format(Locale.US, "%d:%04.1f", mins, secs)
    }

    fun formatSpeed(speed: Double): String {
        val r = speed.roundToInt()
        return if (abs(speed - r) < 0.01) "${r}x" else String.format(Locale.US, "%.1fx", speed)
    }
}

/** Fast, zero-dependency pure-Kotlin GIF89a animated encoder with 256-color global palette & NETSCAPE2.0 loop. */
class GifEncoder(private val out: OutputStream, private val width: Int, private val height: Int) {
    private val palette: ByteArray = ByteArray(256 * 3)

    init {
        // 6x8x5 RGB cube (240 entries) + 16 grayscale entries = 256 crisp colors
        var idx = 0
        for (r in 0 until 6) {
            for (g in 0 until 8) {
                for (b in 0 until 5) {
                    palette[idx++] = (r * 255 / 5).toByte()
                    palette[idx++] = (g * 255 / 7).toByte()
                    palette[idx++] = (b * 255 / 4).toByte()
                }
            }
        }
        for (k in 0 until 16) {
            val v = (k * 255 / 15).toByte()
            palette[idx++] = v; palette[idx++] = v; palette[idx++] = v
        }
        writeHeader()
    }

    private fun writeShort(v: Int) {
        out.write(v and 0xFF)
        out.write((v ushr 8) and 0xFF)
    }

    private fun writeHeader() {
        out.write("GIF89a".toByteArray(Charsets.US_ASCII))
        writeShort(width)
        writeShort(height)
        out.write(0xF7) // Global Color Table flag (1), color res (7), sort (0), size (7 => 256 colors)
        out.write(0)    // Background color index
        out.write(0)    // Pixel aspect ratio
        out.write(palette)
        // NETSCAPE2.0 infinite loop application extension
        out.write(byteArrayOf(0x21, 0xFF.toByte(), 0x0B))
        out.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
        out.write(byteArrayOf(0x03, 0x01, 0x00, 0x00, 0x00))
    }

    fun addFrame(argbPixels: IntArray, delayCentiseconds: Int) {
        val delay = delayCentiseconds.coerceIn(2, 500)
        // Graphic Control Extension
        out.write(byteArrayOf(0x21, 0xF9.toByte(), 0x04, 0x04))
        writeShort(delay)
        out.write(0) // transparent index (unused)
        out.write(0) // block terminator

        // Image Descriptor
        out.write(0x2C)
        writeShort(0); writeShort(0)
        writeShort(width); writeShort(height)
        out.write(0) // no local color table, not interlaced

        // Map ARGB pixels to 6x8x5 palette indices in O(1)
        val indexed = ByteArray(width * height)
        for (i in indexed.indices) {
            val c = argbPixels[i]
            val r = (c ushr 16) and 0xFF
            val g = (c ushr 8) and 0xFF
            val b = c and 0xFF
            val ri = (r * 5 + 127) / 255
            val gi = (g * 7 + 127) / 255
            val bi = (b * 4 + 127) / 255
            indexed[i] = (ri * 40 + gi * 5 + bi).toByte()
        }
        writeLzw(indexed)
    }

    fun finish() {
        out.write(0x3B) // GIF Trailer
        out.flush()
    }

    private fun writeLzw(indices: ByteArray) {
        val minCodeSize = 8
        out.write(minCodeSize)
        val clearCode = 1 shl minCodeSize
        val eoiCode = clearCode + 1
        var codeSize = minCodeSize + 1
        var nextCode = eoiCode + 1

        val block = ByteArray(256)
        var blockLen = 0
        var bitBuf = 0
        var bitCount = 0

        fun flushBlock() {
            if (blockLen > 0) {
                out.write(blockLen)
                out.write(block, 0, blockLen)
                blockLen = 0
            }
        }

        fun emit(code: Int) {
            bitBuf = bitBuf or (code shl bitCount)
            bitCount += codeSize
            while (bitCount >= 8) {
                block[blockLen++] = (bitBuf and 0xFF).toByte()
                if (blockLen == 255) flushBlock()
                bitBuf = bitBuf ushr 8
                bitCount -= 8
            }
        }

        val tableSize = 5003
        val keys = IntArray(tableSize) { -1 }
        val vals = IntArray(tableSize)

        fun clearTable() {
            keys.fill(-1)
            nextCode = eoiCode + 1
            codeSize = minCodeSize + 1
        }

        emit(clearCode)
        if (indices.isNotEmpty()) {
            var prefix = indices[0].toInt() and 0xFF
            for (i in 1 until indices.size) {
                val k = indices[i].toInt() and 0xFF
                val combined = (prefix shl 8) or k
                var slot = (combined * 31) % tableSize
                if (slot < 0) slot += tableSize
                var found = -1
                while (keys[slot] != -1) {
                    if (keys[slot] == combined) {
                        found = vals[slot]
                        break
                    }
                    slot = (slot + 1) % tableSize
                }
                if (found != -1) {
                    prefix = found
                } else {
                    emit(prefix)
                    if (nextCode < 4096) {
                        keys[slot] = combined
                        vals[slot] = nextCode
                        if (nextCode == (1 shl codeSize) && codeSize < 12) codeSize++
                        nextCode++
                    } else {
                        emit(clearCode)
                        clearTable()
                    }
                    prefix = k
                }
            }
            emit(prefix)
        }
        emit(eoiCode)
        if (bitCount > 0) {
            block[blockLen++] = (bitBuf and 0xFF).toByte()
            if (blockLen == 255) flushBlock()
        }
        flushBlock()
        out.write(0) // sub-block terminator
    }
}
