package cc.yapcam.yaptwin

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.math.abs

/** One video or photo, kept as both cameras saw it. Everything about how it looks is a choice that can be changed later.
 *  @param lead the camera that leads at the start. @param switches the moments the two change places.
 *  @param sound the side whose file holds the sound, null for a silent one.
 *  @param sample the app's own: a try-out, saved whole for free. */
data class Take(
    val id: String = UUID.randomUUID().toString(), val made: Long = System.currentTimeMillis(), val photo: Boolean = false, val seconds: Double = 0.0, val lead: Side = Side.BACK, val switches: List<Double> = emptyList(),
    val layout: Layout = Layout(), val sound: Side? = null, val sample: Boolean = false, val saved: Boolean = false,
) {
    fun leadAt(time: Double): Side = if (switches.count { it <= time + 0.001 } % 2 == 0) lead else lead.other

    /** The cameras change places from `time` on. Asked again at the same moment, that change is taken back. */
    fun changedAt(time: Double): Take {
        val near = switches.indexOfFirst { abs(it - time) < 0.3 }
        return when {
            near >= 0 -> copy(switches = switches.filterIndexed { i, _ -> i != near })
            time < 0.3 -> copy(lead = lead.other)
            else -> copy(switches = (switches + time).sorted())
        }
    }

    fun json(): JSONObject = JSONObject().put("made", made).put("photo", photo).put("seconds", seconds).put("lead", lead.name).put("switches", JSONArray(switches)).put("layout", layout.json())
        .put("sound", sound?.name ?: "").put("sample", sample).put("saved", saved)

    companion object {
        fun of(id: String, o: JSONObject): Take {
            val at = o.optJSONArray("switches") ?: JSONArray()
            return Take(id, o.getLong("made"), o.optBoolean("photo"), o.optDouble("seconds", 0.0), Side.entries.firstOrNull { it.name == o.optString("lead") } ?: Side.BACK, (0 until at.length()).map { at.getDouble(it) },
                Layout.of(o.optJSONObject("layout")), Side.entries.firstOrNull { it.name == o.optString("sound") }, o.optBoolean("sample"), o.optBoolean("saved"))
        }
    }
}
