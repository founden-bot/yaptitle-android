package cc.yapcam.yapmask

import org.json.JSONObject

enum class BackgroundMode(val wire: String) {
    BLUR("blur"),
    COLOR("color"),
    PHOTO("photo"),
    TRANSPARENT("transparent");

    companion object {
        fun of(wire: String?): BackgroundMode = entries.firstOrNull { it.wire == wire } ?: BLUR
    }
}

enum class StudioBackdrop(val wire: String, val primaryArgb: Int, val secondaryArgb: Int? = null) {
    STUDIO_WHITE("studioWhite", 0xFFF8F9FA.toInt()),
    MATTE_DARK("matteDark", 0xFF12151C.toInt()),
    WARM_SAND("warmSand", 0xFFEFE7DB.toInt()),
    STUDIO_NAVY("studioNavy", 0xFF162A56.toInt()),
    CHROMA_GREEN("chromaGreen", 0xFF00B140.toInt()),
    EMERALD_STUDIO("emeraldStudio", 0xFF0F3D31.toInt(), 0xFF229B72.toInt()),
    DUSK_STUDIO("duskStudio", 0xFF1E1B3A.toInt(), 0xFF3F2B63.toInt());

    companion object {
        fun of(wire: String?): StudioBackdrop = entries.firstOrNull { it.wire == wire } ?: CHROMA_GREEN
    }
}

data class MaskSettings(
    val mode: BackgroundMode = BackgroundMode.BLUR,
    val blurStrength: Float = 0.58f,
    val edgeSoftness: Float = 0.35f,
    val backdrop: StudioBackdrop = StudioBackdrop.CHROMA_GREEN,
    val photoFile: String? = null,
) {
    fun json(): JSONObject = JSONObject()
        .put("mode", mode.wire)
        .put("blurStrength", blurStrength.toDouble())
        .put("edgeSoftness", edgeSoftness.toDouble())
        .put("backdrop", backdrop.wire)
        .put("photoFile", photoFile ?: JSONObject.NULL)

    companion object {
        fun of(o: JSONObject?): MaskSettings {
            if (o == null) return MaskSettings()
            val pf = if (o.isNull("photoFile")) null else o.optString("photoFile").ifEmpty { null }
            return MaskSettings(
                mode = BackgroundMode.of(o.optString("mode")),
                blurStrength = o.optDouble("blurStrength", 0.58).toFloat().coerceIn(0.05f, 1.0f),
                edgeSoftness = o.optDouble("edgeSoftness", 0.35).toFloat().coerceIn(0.0f, 1.0f),
                backdrop = StudioBackdrop.of(o.optString("backdrop")),
                photoFile = pf,
            )
        }
    }
}

/** One segmented person alpha matte at a timestamp, stored as 1 byte per pixel (0..255). */
class MaskSample(
    val timeSec: Double,
    val width: Int,
    val height: Int,
    val alpha: ByteArray,
)

/** Compact timeline of on-device person segmentation masks for a clip. */
class MaskTimeline(val samples: List<MaskSample>) {
    fun nearestAt(timeSec: Double): MaskSample? {
        if (samples.isEmpty()) return null
        if (samples.size == 1) return samples[0]
        var lo = 0
        var hi = samples.lastIndex
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (samples[mid].timeSec < timeSec) lo = mid + 1 else hi = mid
        }
        if (lo == 0) return samples[0]
        val prev = samples[lo - 1]
        val next = samples[lo]
        return if (timeSec - prev.timeSec <= next.timeSec - timeSec) prev else next
    }
}

data class MaskRenderState(
    val settings: MaskSettings,
    val timeline: MaskTimeline,
    val bgBitmap: android.graphics.Bitmap? = null,
    val before: Boolean = false,
    val forExport: Boolean = false,
)
