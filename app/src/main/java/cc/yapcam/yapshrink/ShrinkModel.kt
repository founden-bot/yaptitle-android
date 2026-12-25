package cc.yapcam.yapshrink

import org.json.JSONObject
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class ShrinkPreset(val id: String, val defaultQuality: Float, val defaultResolution: ResolutionCap) {
    TINY("tiny", 0.25f, ResolutionCap.P720),
    BALANCED("balanced", 0.55f, ResolutionCap.P1080),
    SHARP("sharp", 0.82f, ResolutionCap.ORIGINAL),
    TARGET("target", 0.50f, ResolutionCap.P720);

    companion object {
        fun of(id: String?): ShrinkPreset = entries.firstOrNull { it.id == id } ?: BALANCED
    }
}

enum class ResolutionCap(val id: String, val maxShortSide: Int?) {
    ORIGINAL("original", null),
    P1080("p1080", 1080),
    P720("p720", 720),
    P480("p480", 480);

    companion object {
        fun of(id: String?): ResolutionCap = entries.firstOrNull { it.id == id } ?: P1080
    }
}

enum class VideoCodecChoice(val id: String, val label: String) {
    HEVC("hevc", "HEVC"),
    H264("h264", "H.264");

    companion object {
        fun of(id: String?): VideoCodecChoice = entries.firstOrNull { it.id == id } ?: HEVC
    }
}

data class ShrinkSettings(
    val preset: ShrinkPreset = ShrinkPreset.BALANCED,
    val resolution: ResolutionCap = ResolutionCap.P1080,
    val codec: VideoCodecChoice = VideoCodecChoice.HEVC,
    val quality: Float = 0.55f,
    val targetMB: Float = 15.0f,
    val keepAudio: Boolean = true,
) {
    fun withPreset(p: ShrinkPreset, sourceMB: Double): ShrinkSettings {
        val nextTarget = if (p == ShrinkPreset.TARGET) {
            max(0.3, min(25.0, ((sourceMB * 0.35) * 10.0).roundToInt() / 10.0)).toFloat()
        } else targetMB
        return copy(
            preset = p,
            resolution = p.defaultResolution,
            quality = p.defaultQuality,
            targetMB = nextTarget,
        )
    }

    fun json(): JSONObject = JSONObject()
        .put("preset", preset.id)
        .put("resolution", resolution.id)
        .put("codec", codec.id)
        .put("quality", quality.toDouble())
        .put("targetMB", targetMB.toDouble())
        .put("keepAudio", keepAudio)

    companion object {
        fun of(o: JSONObject?): ShrinkSettings {
            if (o == null) return ShrinkSettings()
            return ShrinkSettings(
                preset = ShrinkPreset.of(o.optString("preset")),
                resolution = ResolutionCap.of(o.optString("resolution")),
                codec = VideoCodecChoice.of(o.optString("codec")),
                quality = o.optDouble("quality", 0.55).toFloat().coerceIn(0.15f, 0.95f),
                targetMB = o.optDouble("targetMB", 15.0).toFloat().coerceIn(0.2f, 500f),
                keepAudio = o.optBoolean("keepAudio", true),
            )
        }
    }
}

data class CompressionPlan(
    val outputWidth: Int,
    val outputHeight: Int,
    val videoBitrate: Int,
    val audioBitrate: Int,
    val estimatedBytes: Long,
    val savedPercent: Int,
)

object ShrinkPlanner {
    fun plan(
        sourceBytes: Long,
        duration: Double,
        width: Int,
        height: Int,
        settings: ShrinkSettings,
    ): CompressionPlan {
        val dur = max(0.5, duration)
        val srcW = max(16, width)
        val srcH = max(16, height)
        val shortSide = min(srcW, srcH)

        val cap = settings.resolution.maxShortSide
        val scale = if (cap != null && shortSide > cap) cap.toDouble() / shortSide.toDouble() else 1.0
        val outW = max(64, ((srcW * scale).roundToInt() / 2) * 2)
        val outH = max(64, ((srcH * scale).roundToInt() / 2) * 2)

        val srcTotalBps = max(10_000L, sourceBytes).toDouble() * 8.0 / dur
        val audioBps = when {
            !settings.keepAudio -> 0
            settings.preset == ShrinkPreset.TINY -> 64_000
            settings.preset == ShrinkPreset.TARGET -> {
                val targetTotal = settings.targetMB * 1_000_000.0 * 8.0 / dur
                if (targetTotal < 450_000) 48_000 else if (targetTotal < 900_000) 64_000 else 96_000
            }
            settings.preset == ShrinkPreset.SHARP -> 128_000
            else -> 96_000
        }

        val codecEfficiency = if (settings.codec == VideoCodecChoice.HEVC) 0.78 else 1.0
        val pixelRatio = (outW.toDouble() * outH.toDouble()) / max(1.0, srcW.toDouble() * srcH.toDouble())

        val videoBps = if (settings.preset == ShrinkPreset.TARGET) {
            val targetBytes = max(120_000.0, settings.targetMB * 1_000_000.0 * 0.96)
            val totalBps = (targetBytes * 8.0) / dur
            val rawVideo = totalBps - audioBps.toDouble()
            rawVideo.roundToInt().coerceIn(140_000, max(140_000, (srcTotalBps * 0.92).roundToInt()))
        } else {
            val q = settings.quality.toDouble().coerceIn(0.10, 0.95)
            val bppTarget = (0.025 + q * 0.145) * codecEfficiency
            val byPixels = outW.toDouble() * outH.toDouble() * 30.0 * bppTarget
            val bySource = srcTotalBps * (0.14 + q * 0.56) * sqrt(pixelRatio) * codecEfficiency
            min(byPixels, bySource).roundToInt().coerceIn(160_000, 14_000_000)
        }

        val totalBps = (videoBps + audioBps).toDouble()
        val estBytes = ((totalBps / 8.0) * dur * 1.03).toLong().coerceIn(40_000L, max(40_000L, sourceBytes))
        val pct = if (sourceBytes > 0L) {
            (((1.0 - estBytes.toDouble() / sourceBytes.toDouble()) * 100.0).roundToInt()).coerceIn(0, 96)
        } else 0

        return CompressionPlan(
            outputWidth = outW,
            outputHeight = outH,
            videoBitrate = videoBps,
            audioBitrate = audioBps,
            estimatedBytes = estBytes,
            savedPercent = pct,
        )
    }

    fun formatBytes(count: Long): String = when {
        count >= 1_000_000_000L -> String.format(Locale.US, "%.2f GB", count / 1_000_000_000.0)
        count >= 1_000_000L -> {
            val mb = count / 1_000_000.0
            if (mb >= 100.0) String.format(Locale.US, "%.0f MB", mb) else String.format(Locale.US, "%.1f MB", mb)
        }
        else -> String.format(Locale.US, "%.0f KB", max(1.0, count / 1_000.0))
    }

    fun formatMB(mb: Float): String =
        if (mb < 10f) String.format(Locale.US, "%.1f MB", mb) else String.format(Locale.US, "%.0f MB", mb)
}
