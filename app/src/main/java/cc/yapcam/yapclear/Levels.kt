package cc.yapcam.yapclear

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/** How much of the noise is taken out (0..1) and whether the voice is brought to one steady loudness. */
data class Mix(val removed: Double = 1.0, val even: Boolean = true) {
    fun json(): JSONObject = JSONObject().put("removed", removed).put("even", even)

    companion object {
        fun of(o: JSONObject?): Mix = if (o == null) Mix() else Mix(
            removed = o.optDouble("removed", 1.0).coerceIn(0.0, 1.0),
            even = o.optBoolean("even", true),
        )
    }
}

/** How loud the voice and the rest are, twenty times a second: for the waveform and for evening out the voice. */
data class Levels(val voice: FloatArray = FloatArray(0), val rest: FloatArray = FloatArray(0), val peak: FloatArray = FloatArray(0)) {
    val isSilent: Boolean get() = voice.none { it > 0.004f }

    class Meter(private val channels: Int) {
        private val vList = ArrayList<Float>(512)
        private val rList = ArrayList<Float>(512)
        private val pList = ArrayList<Float>(512)
        private var v = 0.0
        private var r = 0.0
        private var top = 0f
        private var held = 0

        /** Feeds interleaved float samples (frameCount frames * channels). */
        fun hear(voiceBuf: FloatArray, restBuf: FloatArray, frameCount: Int) {
            var i = 0
            while (i < frameCount) {
                val end = min(frameCount, i + WINDOW - held)
                var idx = i * channels
                val stop = end * channels
                while (idx < stop) {
                    val x = voiceBuf[idx]
                    val y = restBuf[idx]
                    v += x * x
                    r += y * y
                    val ax = abs(x)
                    val s = abs(x + y)
                    if (ax > top) top = ax
                    if (s > top) top = s
                    idx++
                }
                held += end - i
                i = end
                if (held == WINDOW) {
                    val size = (WINDOW * channels).toDouble()
                    vList.add(sqrt(v / size).toFloat())
                    rList.add(sqrt(r / size).toFloat())
                    pList.add(top)
                    v = 0.0; r = 0.0; top = 0f; held = 0
                }
            }
        }

        fun finish(): Levels {
            if (held > 0 && vList.isEmpty()) {
                val size = (held * channels).toDouble()
                vList.add(sqrt(v / size).toFloat())
                rList.add(sqrt(r / size).toFloat())
                pList.add(top)
            }
            return Levels(vList.toFloatArray(), rList.toFloatArray(), pList.toFloatArray())
        }
    }

    /** Gain at each 50 ms step to bring speech to steady loudness (-16 LUFS target) without lifting pauses or clipping peaks. */
    fun evening(target: Float = 0.126f, most: Float = 8f, least: Float = 0.5f): FloatArray {
        val n = voice.size
        if (n == 0) return FloatArray(0)
        val floor = 0.0035f
        val reach = (PER_SECOND * 2).toInt()
        val sum = DoubleArray(n + 1)
        val number = IntArray(n + 1)
        for (i in 0 until n) {
            val v = voice[i]
            val said = v > floor
            sum[i + 1] = sum[i] + if (said) (v * v).toDouble() else 0.0
            number[i + 1] = number[i] + if (said) 1 else 0
        }
        if (number[n] == 0) return FloatArray(n) { 1f }
        val whole = (target / sqrt(sum[n] / number[n])).toFloat()
        val raw = FloatArray(n) { i ->
            val from = max(0, i - reach)
            val to = min(n, i + reach + 1)
            val said = number[to] - number[from]
            val g = if (said < 6) whole else (target / sqrt((sum[to] - sum[from]) / said)).toFloat()
            g.coerceIn(least, most)
        }
        val near = 3
        val allowed = FloatArray(n) { 0.89f / max(peak[it], 0.0001f) }
        val capped = FloatArray(n) { i ->
            var lo = raw[i]
            for (k in max(0, i - near)..min(n - 1, i + near)) if (allowed[k] < lo) lo = allowed[k]
            lo
        }
        return FloatArray(n) { i ->
            val from = max(0, i - near)
            val to = min(n - 1, i + near)
            var acc = 0f
            for (k in from..to) acc += capped[k]
            acc / (to - from + 1)
        }
    }

    /** Smooth linearly interpolated evening gain at a given 48 kHz sample frame index. */
    fun gainAt(gains: FloatArray, frameIndex: Long): Float {
        if (gains.isEmpty()) return 1f
        val pos = frameIndex.toDouble() / WINDOW
        val i = pos.toInt().coerceIn(0, gains.size - 1)
        val next = min(gains.size - 1, i + 1)
        val frac = (pos - i).toFloat().coerceIn(0f, 1f)
        return gains[i] + (gains[next] - gains[i]) * frac
    }

    data class Bar(val before: Float, val after: Float)

    /** Waveform bars: before (recording) and after (voice alone). */
    fun bars(count: Int): List<Bar> {
        if (voice.isEmpty() || count <= 0) return emptyList()
        var highest = 0.02f
        for (i in voice.indices) {
            val h = sqrt(voice[i] * voice[i] + rest[i] * rest[i])
            if (h > highest) highest = h
        }
        return List(count) { n ->
            val from = n * voice.size / count
            val to = max(from + 1, (n + 1) * voice.size / count)
            var v = 0f
            var r = 0f
            for (i in from until min(to, voice.size)) {
                if (voice[i] > v) v = voice[i]
                if (rest[i] > r) r = rest[i]
            }
            fun shown(x: Float) = min(1f, (x / highest).toDouble().pow(0.6).toFloat())
            Bar(shown(sqrt(v * v + r * r)), shown(v))
        }
    }

    fun json(): JSONObject {
        fun arr(a: FloatArray) = JSONArray().apply { for (x in a) put(x.toDouble()) }
        return JSONObject().put("voice", arr(voice)).put("rest", arr(rest)).put("peak", arr(peak))
    }

    override fun equals(other: Any?): Boolean = other is Levels && voice.contentEquals(other.voice) && rest.contentEquals(other.rest) && peak.contentEquals(other.peak)
    override fun hashCode(): Int = 31 * (31 * voice.contentHashCode() + rest.contentHashCode()) + peak.contentHashCode()

    companion object {
        const val PER_SECOND = 20.0
        const val WINDOW = Engine.RATE / 20 // 2400 samples = 50 ms

        fun of(o: JSONObject): Levels {
            fun arr(name: String): FloatArray {
                val a = o.optJSONArray(name) ?: return FloatArray(0)
                return FloatArray(a.length()) { a.getDouble(it).toFloat() }
            }
            return Levels(arr("voice"), arr("rest"), arr("peak"))
        }
    }
}
