package cc.yapcam.yapblur

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.math.max
import kotlin.math.min

enum class BlurStyle { GAUSSIAN, PIXELATE, SOLID }
enum class BlurShape { OVAL, RECTANGLE }

/** Upright normalized coordinates: (0, 0) top-left, (1, 1) bottom-right. */
data class NormalizedRect(
    val x: Double,
    val y: Double,
    val width: Double,
    val height: Double,
) {
    val centerX: Double get() = x + width / 2.0
    val centerY: Double get() = y + height / 2.0
    val maxX: Double get() = x + width
    val maxY: Double get() = y + height
    val area: Double get() = max(0.0, width) * max(0.0, height)

    fun expandedForFace(): NormalizedRect {
        val padX = width * 0.24
        val padTop = height * 0.36
        val padBottom = height * 0.18
        return NormalizedRect(
            x = x - padX,
            y = y - padTop,
            width = width + padX * 2.0,
            height = height + padTop + padBottom,
        ).clamped()
    }

    fun clamped(): NormalizedRect {
        val w = min(1.0, max(0.04, width))
        val h = min(1.0, max(0.04, height))
        val cx = min(1.0 - w, max(0.0, x))
        val cy = min(1.0 - h, max(0.0, y))
        return NormalizedRect(cx, cy, w, h)
    }

    fun contains(nx: Double, ny: Double): Boolean = nx in x..maxX && ny in y..maxY

    fun iou(other: NormalizedRect): Double {
        val ix1 = max(x, other.x)
        val iy1 = max(y, other.y)
        val ix2 = min(maxX, other.maxX)
        val iy2 = min(maxY, other.maxY)
        val inter = max(0.0, ix2 - ix1) * max(0.0, iy2 - iy1)
        val union = area + other.area - inter
        return if (union > 0.0) inter / union else 0.0
    }

    fun interpolated(other: NormalizedRect, t: Double): NormalizedRect {
        val f = min(1.0, max(0.0, t))
        return NormalizedRect(
            x = x + (other.x - x) * f,
            y = y + (other.y - y) * f,
            width = width + (other.width - width) * f,
            height = height + (other.height - height) * f,
        )
    }

    fun json(): JSONObject = JSONObject().put("x", x).put("y", y).put("w", width).put("h", height)

    companion object {
        fun of(o: JSONObject): NormalizedRect = NormalizedRect(
            o.getDouble("x"), o.getDouble("y"), o.getDouble("w"), o.getDouble("h"),
        )
    }
}

data class KeyRect(val time: Double, val rect: NormalizedRect) {
    fun json(): JSONObject = JSONObject().put("t", time).put("r", rect.json())
    companion object {
        fun of(o: JSONObject): KeyRect = KeyRect(o.getDouble("t"), NormalizedRect.of(o.getJSONObject("r")))
    }
}

data class BlurTrack(
    val id: String = UUID.randomUUID().toString(),
    val kind: Kind,
    val number: Int,
    val enabled: Boolean = true,
    val shape: BlurShape,
    val fixed: Boolean = false,
    val samples: List<KeyRect>,
    val thumbnail: String? = null,
) {
    enum class Kind { FACE, AREA }

    fun rectAt(time: Double): NormalizedRect? {
        if (samples.isEmpty()) return null
        val first = samples.first()
        if (fixed || samples.size == 1) return first.rect
        if (time <= first.time) return if (first.time - time <= 0.25) first.rect else null
        val last = samples.last()
        if (time >= last.time) return if (time - last.time <= 0.25) last.rect else null
        var low = 0
        var high = samples.size - 1
        while (low + 1 < high) {
            val mid = (low + high) / 2
            if (samples[mid].time <= time) low = mid else high = mid
        }
        val a = samples[low]
        val b = samples[high]
        val gap = b.time - a.time
        if (gap <= 0.0) return a.rect
        if (gap <= 0.75) return a.rect.interpolated(b.rect, (time - a.time) / gap)
        if (time - a.time <= 0.16) return a.rect
        if (b.time - time <= 0.16) return b.rect
        return null
    }

    fun renderRectAt(time: Double): NormalizedRect? {
        val raw = rectAt(time) ?: return null
        return if (kind == Kind.FACE) raw.expandedForFace() else raw
    }

    val bestTime: Double get() = samples.maxByOrNull { it.rect.area }?.time ?: samples.firstOrNull()?.time ?: 0.0

    fun json(): JSONObject = JSONObject()
        .put("id", id)
        .put("kind", kind.name)
        .put("number", number)
        .put("enabled", enabled)
        .put("shape", shape.name)
        .put("fixed", fixed)
        .put("thumbnail", thumbnail ?: JSONObject.NULL)
        .put("samples", JSONArray().apply { samples.forEach { put(it.json()) } })

    companion object {
        fun of(o: JSONObject): BlurTrack {
            val arr = o.getJSONArray("samples")
            val list = (0 until arr.length()).map { KeyRect.of(arr.getJSONObject(it)) }
            return BlurTrack(
                id = o.getString("id"),
                kind = Kind.valueOf(o.getString("kind")),
                number = o.getInt("number"),
                enabled = o.optBoolean("enabled", true),
                shape = BlurShape.valueOf(o.optString("shape", "OVAL")),
                fixed = o.optBoolean("fixed", false),
                samples = list,
                thumbnail = if (o.isNull("thumbnail")) null else o.optString("thumbnail").ifEmpty { null },
            )
        }
    }
}

data class BlurSettings(
    val style: BlurStyle = BlurStyle.GAUSSIAN,
    val strength: Float = 0.7f,
    val shape: BlurShape = BlurShape.OVAL,
) {
    fun json(): JSONObject = JSONObject()
        .put("style", style.name)
        .put("strength", strength.toDouble())
        .put("shape", shape.name)

    companion object {
        fun of(o: JSONObject?): BlurSettings = if (o == null) BlurSettings() else BlurSettings(
            style = runCatching { BlurStyle.valueOf(o.optString("style", "GAUSSIAN")) }.getOrDefault(BlurStyle.GAUSSIAN),
            strength = o.optDouble("strength", 0.7).toFloat().coerceIn(0.15f, 1.0f),
            shape = runCatching { BlurShape.valueOf(o.optString("shape", "OVAL")) }.getOrDefault(BlurShape.OVAL),
        )
    }
}

data class BlurRenderState(
    val tracks: List<BlurTrack> = emptyList(),
    val settings: BlurSettings = BlurSettings(),
    val before: Boolean = false,
)
