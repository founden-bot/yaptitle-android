package cc.yapcam.yapsteady

import org.json.JSONArray
import org.json.JSONObject

/** Preset stabilization strength levels matching Yapsteady on iPhone. */
enum class SmoothPreset(val id: String, val defaultSmoothness: Float, val defaultMaxZoom: Float) {
    LIGHT("light", 0.35f, 1.12f),
    BALANCED("balanced", 0.68f, 1.22f),
    CINEMA("cinema", 0.92f, 1.32f);

    companion object {
        fun of(id: String?): SmoothPreset = entries.firstOrNull { it.id == id } ?: BALANCED
    }
}

/** User-configurable stabilization parameters persisted per project. */
data class SteadySettings(
    val preset: SmoothPreset = SmoothPreset.BALANCED,
    val smoothness: Float = 0.68f,
    val maxZoom: Float = 1.22f,
    val lockFrame: Boolean = false,
) {
    fun withPreset(p: SmoothPreset) = copy(
        preset = p,
        smoothness = p.defaultSmoothness,
        maxZoom = p.defaultMaxZoom,
        lockFrame = false,
    )

    fun json(): JSONObject = JSONObject()
        .put("preset", preset.id)
        .put("smoothness", smoothness.toDouble())
        .put("maxZoom", maxZoom.toDouble())
        .put("lockFrame", lockFrame)

    companion object {
        fun of(o: JSONObject?): SteadySettings {
            if (o == null) return SteadySettings()
            return SteadySettings(
                preset = SmoothPreset.of(o.optString("preset")),
                smoothness = o.optDouble("smoothness", 0.68).toFloat().coerceIn(0.10f, 1.0f),
                maxZoom = o.optDouble("maxZoom", 1.22).toFloat().coerceIn(1.06f, 1.35f),
                lockFrame = o.optBoolean("lockFrame", false),
            )
        }
    }
}

/** Frame-by-frame cumulative camera motion in normalized upright GL coordinates (X right, Y up). */
data class MotionTrack(
    val fps: Double,
    val width: Int,
    val height: Int,
    val times: DoubleArray,
    val rawX: DoubleArray,
    val rawY: DoubleArray,
) {
    fun json(): JSONObject = JSONObject()
        .put("fps", fps)
        .put("width", width)
        .put("height", height)
        .put("times", JSONArray().apply { times.forEach(::put) })
        .put("rawX", JSONArray().apply { rawX.forEach(::put) })
        .put("rawY", JSONArray().apply { rawY.forEach(::put) })

    companion object {
        fun of(o: JSONObject): MotionTrack {
            fun arr(key: String): DoubleArray {
                val a = o.getJSONArray(key)
                return DoubleArray(a.length()) { a.getDouble(it) }
            }
            return MotionTrack(
                fps = o.optDouble("fps", 30.0),
                width = o.optInt("width", 1080),
                height = o.optInt("height", 1920),
                times = arr("times"),
                rawX = arr("rawX"),
                rawY = arr("rawY"),
            )
        }
    }
}

/** Solved per-frame stabilization shifts, edge-safe zoom, and 48-sample motion waveform data. */
data class StabilizationPlan(
    val times: DoubleArray,
    val shiftX: DoubleArray,
    val shiftY: DoubleArray,
    val zoom: Float,
    val shakeReductionPercent: Int,
    val rawWave: FloatArray,
    val smoothWave: FloatArray,
) {
    fun shiftAt(seconds: Double): Pair<Float, Float> {
        val n = times.size
        if (n == 0) return 0f to 0f
        if (n == 1 || seconds <= times[0]) return shiftX[0].toFloat() to shiftY[0].toFloat()
        if (seconds >= times[n - 1]) return shiftX[n - 1].toFloat() to shiftY[n - 1].toFloat()
        var lo = 0
        var hi = n - 1
        while (lo + 1 < hi) {
            val mid = (lo + hi) ushr 1
            if (times[mid] <= seconds) lo = mid else hi = mid
        }
        val span = (times[hi] - times[lo]).coerceAtLeast(1e-6)
        val u = ((seconds - times[lo]) / span).coerceIn(0.0, 1.0)
        val sx = shiftX[lo] + (shiftX[hi] - shiftX[lo]) * u
        val sy = shiftY[lo] + (shiftY[hi] - shiftY[lo]) * u
        return sx.toFloat() to sy.toFloat()
    }

    companion object {
        val IDENTITY = StabilizationPlan(
            times = doubleArrayOf(0.0),
            shiftX = doubleArrayOf(0.0),
            shiftY = doubleArrayOf(0.0),
            zoom = 1.0f,
            shakeReductionPercent = 0,
            rawWave = FloatArray(48),
            smoothWave = FloatArray(48),
        )
    }
}

/** Immutable render snapshot shared atomically between UI thread and Media3 GL shader thread. */
data class SteadyRenderState(
    val plan: StabilizationPlan = StabilizationPlan.IDENTITY,
    val compareOriginal: Boolean = false,
    val splitCompare: Boolean = false,
)
