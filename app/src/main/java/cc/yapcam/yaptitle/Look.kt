package cc.yapcam.yaptitle

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import org.json.JSONObject

/** One way captions can look: its letters, what lies behind them, what happens to the word being said and how they come in. The same sixteen as on the iPhone. */
class Look(
    val id: String, val face: Face, val capitals: Boolean = false, val backing: Backing = Backing.OUTLINE, val spoken: Spoken = Spoken.COLOR,
    val motion: Motion = Motion.NONE, val fill: Fill = Fill.LINE, val ink: Int = WHITE, val tint: Int = YELLOW,
    /** Size of its letters against the picture's short side. */
    val scale: Double,
    /** The plate behind the whole caption, for [Backing.PLATE]. */
    val plate: Int = 0,
) {
    enum class Face(val file: String?, val weight: Int, val italic: Boolean = false, val family: String = "sans-serif") {
        BOLD("Montserrat.ttf", 700), HEAVY("Montserrat.ttf", 800), BLACK("Montserrat.ttf", 900), ROUND("Nunito.ttf", 800), ROUNDER("Nunito.ttf", 900),
        NOVEL("Lora-Italic.ttf", 600, italic = true, family = "serif"), TALL("Oswald.ttf", 700), TYPED("CourierPrime-Bold.ttf", 700, family = "serif"),
        COMIC("ComicNeue-Bold.ttf", 700), CODE("JetBrainsMono.ttf", 700, family = "monospace"), POSTER("Anton-Regular.ttf", 400);
        val variable get() = file != null && this !in listOf(TYPED, COMIC, POSTER)
    }
    /** TINTED is a plate in the chosen color. */
    enum class Backing { OUTLINE, SHADOW, GLOW, PLATE, TINTED }
    /** STILL: nothing changes. The word takes the color, lies on a plate of it, or the caption is lit up to it. ARRIVING: words come in as they are said. */
    enum class Spoken { STILL, COLOR, PLATE, LIT, ARRIVING }
    enum class Motion { NONE, POP, RISE }
    enum class Fill { ONE, FEW, LINE }

    /** Whether the chosen color shows anywhere in it. */
    val usesTint get() = backing == Backing.TINTED || backing == Backing.GLOW || spoken == Spoken.COLOR || spoken == Spoken.PLATE

    companion object {
        const val WHITE = Color.WHITE
        const val BLACK = 0xFF0A0A0D.toInt()
        const val YELLOW = 0xFFFFD60A.toInt()
        val all = listOf(
            Look("spotlight", Face.BOLD, scale = 0.062),
            Look("marker", Face.HEAVY, backing = Backing.SHADOW, spoken = Spoken.PLATE, motion = Motion.POP, fill = Fill.FEW, tint = 0xFF7C5CFF.toInt(), scale = 0.072),
            Look("hype", Face.BLACK, capitals = true, motion = Motion.POP, fill = Fill.FEW, tint = 0xFF35F06B.toInt(), scale = 0.084),
            Look("single", Face.BLACK, capitals = true, spoken = Spoken.STILL, motion = Motion.POP, fill = Fill.ONE, scale = 0.12),
            Look("box", Face.BOLD, backing = Backing.PLATE, plate = 0xCC0A0A0D.toInt(), scale = 0.056),
            Look("paper", Face.ROUND, backing = Backing.PLATE, plate = WHITE, spoken = Spoken.LIT, motion = Motion.RISE, ink = BLACK, tint = 0xFF111111.toInt(), scale = 0.062),
            Look("sunny", Face.ROUNDER, backing = Backing.TINTED, spoken = Spoken.STILL, motion = Motion.POP, fill = Fill.FEW, ink = BLACK, scale = 0.07),
            Look("neon", Face.ROUND, backing = Backing.GLOW, motion = Motion.RISE, tint = 0xFF21E6FF.toInt(), scale = 0.07),
            Look("novel", Face.NOVEL, backing = Backing.SHADOW, spoken = Spoken.LIT, motion = Motion.RISE, scale = 0.066),
            Look("tall", Face.TALL, capitals = true, motion = Motion.POP, fill = Fill.FEW, tint = 0xFFFF4D3D.toInt(), scale = 0.1),
            Look("typed", Face.TYPED, backing = Backing.SHADOW, spoken = Spoken.ARRIVING, scale = 0.06),
            Look("comic", Face.COMIC, motion = Motion.POP, fill = Fill.FEW, tint = 0xFFFF7AC6.toInt(), scale = 0.08),
            Look("terminal", Face.CODE, backing = Backing.PLATE, plate = 0xDB080D0D.toInt(), spoken = Spoken.ARRIVING, ink = 0xFF5DFF9B.toInt(), tint = 0xFF5DFF9B.toInt(), scale = 0.048),
            Look("poster", Face.POSTER, capitals = true, backing = Backing.SHADOW, spoken = Spoken.PLATE, motion = Motion.POP, fill = Fill.FEW, tint = 0xFFFF3B30.toInt(), scale = 0.092),
            Look("karaoke", Face.HEAVY, spoken = Spoken.LIT, scale = 0.062),
            Look("classic", Face.BOLD, spoken = Spoken.STILL, scale = 0.058),
        )
        fun named(id: String) = all.firstOrNull { it.id == id } ?: all[0]
        /** Black or white, whichever reads on a color. */
        fun on(color: Int) = if (0.299 * Color.red(color) + 0.587 * Color.green(color) + 0.114 * Color.blue(color) > 153) BLACK else WHITE
    }
}

/** How a video's captions are set. Kept with the video, and the last one chosen is where the next video starts.
 *  @param tint a color chosen by hand, 0 for the look's own; [ink] the same.
 *  @param height where the middle of a caption stands, from the foot of the picture (0) to its top (1). */
data class Style(val look: String = Look.all[0].id, val tint: Int = 0, val ink: Int = 0, val size: Double = 1.0, val height: Double = 0.27, val fill: Look.Fill? = null) {
    val chosen get() = Look.named(look)
    val tintColor get() = if (tint != 0) tint else chosen.tint
    val inkColor get() = if (ink != 0) ink else chosen.ink
    val filling get() = fill ?: chosen.fill

    /** Another look comes with its own colors and number of words; size and place stay as they were set. */
    fun take(look: Look) = copy(look = look.id, tint = 0, ink = 0, fill = null)

    /** How much one caption holds on a picture of this shape. */
    fun room(width: Int, height: Int): Captions.Room {
        val upright = height > width * 1.05
        // Bigger letters leave room for fewer of them.
        val grown = maxOf(0.5, size * chosen.scale / 0.058)
        return when (filling) {
            Look.Fill.ONE -> Captions.Room(1, seconds = 2.0)
            Look.Fill.FEW -> Captions.Room(maxOf(8, ((if (upright) 22 else 34) / grown).toInt()), seconds = 2.2)
            Look.Fill.LINE -> Captions.Room(maxOf(12, ((if (upright) 34 else 54) / grown).toInt()))
        }
    }

    fun json(): JSONObject = JSONObject().put("look", look).put("tint", tint).put("ink", ink).put("size", size).put("height", height).put("fill", fill?.name ?: "")
    companion object {
        fun of(o: JSONObject?): Style = if (o == null) Style() else Style(o.optString("look", Look.all[0].id), o.optInt("tint"), o.optInt("ink"), o.optDouble("size", 1.0), o.optDouble("height", 0.27), Look.Fill.entries.firstOrNull { it.name == o.optString("fill") })
    }
}

/** The letters of the looks. A script a font does not hold (Korean, Arabic) is written in the phone's own, as heavy. */
class Faces(private val context: Context) {
    private val made = HashMap<Look.Face, Typeface>()
    @Synchronized fun of(face: Look.Face): Typeface = made.getOrPut(face) {
        runCatching {
            Typeface.Builder(context.assets, "fonts/${face.file}").apply { if (face.variable) setFontVariationSettings("'wght' ${face.weight}") }
                .setWeight(face.weight).setItalic(face.italic).setFallback(face.family).build()
        }.getOrNull() ?: Typeface.create(Typeface.create(face.family, Typeface.NORMAL), face.weight, face.italic)
    }
}
