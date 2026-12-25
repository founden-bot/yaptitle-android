package cc.yapcam.yaptwin

import android.graphics.Bitmap
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.ceil
import kotlin.math.min

/** One thread's connection to the graphics chip, and the one way two pictures are laid into a frame: the camera screen, the editor, photos and
 *  the saved video are all drawn by `lay`. Made, used and closed on the same thread. */
class Glass {
    private val display: EGLDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private val config: EGLConfig
    private val context: EGLContext
    private val idle: EGLSurface
    private val programs = HashMap<Int, Program>()
    private val square: ByteBuffer = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).apply { for (v in floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)) putFloat(v); position(0) }

    init {
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1)) { "no graphics" }
        val found = arrayOfNulls<EGLConfig>(1); val count = IntArray(1)
        fun ask(recordable: Boolean) = EGL14.eglChooseConfig(display, intArrayOf(EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT, if (recordable) EGLExt.EGL_RECORDABLE_ANDROID else EGL14.EGL_NONE, 1, EGL14.EGL_NONE), 0, found, 0, 1, count, 0) && count[0] > 0
        check(ask(true) || ask(false)) { "no graphics setup" }
        config = found[0]!!
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        check(context != EGL14.EGL_NO_CONTEXT) { "no graphics context" }
        idle = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        use(idle)
    }

    private fun use(surface: EGLSurface) { check(EGL14.eglMakeCurrent(display, surface, surface, context)) { "surface lost: ${EGL14.eglGetError()}" } }

    fun close() {
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(display, idle); EGL14.eglDestroyContext(display, context); EGL14.eglReleaseThread()
    }

    /** A surface to draw on: the screen's, or a video encoder's, whose frames carry their moment. */
    inner class Pane(surface: Any, var width: Int, var height: Int, private val screen: Boolean) {
        private val egl: EGLSurface = EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0).also { check(it != null && it != EGL14.EGL_NO_SURFACE) { "no surface: ${EGL14.eglGetError()}" } }
        fun draw(nanos: Long = 0, paint: () -> Unit) {
            use(egl)
            // The screen shows the newest picture; an encoder gets every one.
            if (screen) EGL14.eglSwapInterval(display, 0)
            GLES20.glViewport(0, 0, width, height)
            paint()
            if (!screen) EGLExt.eglPresentationTimeANDROID(display, egl, nanos)
            EGL14.eglSwapBuffers(display, egl)
        }
        fun close() { use(idle); EGL14.eglDestroySurface(display, egl) }
    }

    /** What one camera saw, as a texture. `width` and `height` are those of the picture standing upright; `matrix` leads from it (measured from the bottom left) to the texture. */
    inner class Picture(val moving: Boolean) {
        val texture: Int = IntArray(1).also { GLES20.glGenTextures(1, it, 0) }[0]
        val kind = if (moving) GLES11Ext.GL_TEXTURE_EXTERNAL_OES else GLES20.GL_TEXTURE_2D
        var width = 3
        var height = 4
        val matrix = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
        init {
            GLES20.glBindTexture(kind, texture)
            for ((name, value) in listOf(GLES20.GL_TEXTURE_MIN_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_MAG_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_WRAP_S to GLES20.GL_CLAMP_TO_EDGE, GLES20.GL_TEXTURE_WRAP_T to GLES20.GL_CLAMP_TO_EDGE)) GLES20.glTexParameteri(kind, name, value)
        }
        fun set(bitmap: Bitmap): Picture {
            GLES20.glBindTexture(kind, texture); GLUtils.texImage2D(kind, 0, bitmap, 0)
            width = bitmap.width; height = bitmap.height
            // A bitmap's first row is its top.
            Matrix.setIdentityM(matrix, 0); matrix[5] = -1f; matrix[13] = 1f
            return this
        }
        fun close() = GLES20.glDeleteTextures(1, intArrayOf(texture), 0)
    }

    /** A picture the way it is to be seen: turned clockwise by `turn` degrees, then left and right exchanged when `flip`. */
    class Seen(val picture: Picture, val turn: Int = 0, val flip: Boolean = false) { val wide get() = if (turn % 180 == 0) picture.width else picture.height; val high get() = if (turn % 180 == 0) picture.height else picture.width }

    private class Program(kind: Int) {
        val id: Int
        init {
            fun part(type: Int, text: String) = GLES20.glCreateShader(type).also { s -> GLES20.glShaderSource(s, text); GLES20.glCompileShader(s); val ok = IntArray(1); GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0); check(ok[0] == 1) { GLES20.glGetShaderInfoLog(s) } }
            val moving = kind == GLES11Ext.GL_TEXTURE_EXTERNAL_OES
            id = GLES20.glCreateProgram()
            GLES20.glAttachShader(id, part(GLES20.GL_VERTEX_SHADER, PLACE)); GLES20.glAttachShader(id, part(GLES20.GL_FRAGMENT_SHADER, (if (moving) "#extension GL_OES_EGL_image_external : require\n" else "") + PAINT.replace("PICTURE", if (moving) "samplerExternalOES" else "sampler2D")))
            GLES20.glLinkProgram(id); val ok = IntArray(1); GLES20.glGetProgramiv(id, GLES20.GL_LINK_STATUS, ok, 0); check(ok[0] == 1) { GLES20.glGetProgramInfoLog(id) }
        }
        private val places = HashMap<String, Int>()
        fun at(name: String) = places.getOrPut(name) { GLES20.glGetUniformLocation(id, name) }
        val corner = GLES20.glGetAttribLocation(id, "a_at")
    }

    /** Lays the two pictures into the frame at hand. @param down true where the rows are read from the top (photos). */
    fun lay(width: Int, height: Int, lead: Seen, other: Seen, layout: Layout, down: Boolean = false) {
        GLES20.glClearColor(0f, 0f, 0f, 1f); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        val pieces = layout.pieces(width.toFloat(), height.toFloat(), other.wide.toFloat() / other.high)
        put(lead, pieces.lead, 0f, 0f, width, height, down)
        pieces.other?.let { put(other, it, pieces.corner, if (pieces.corner > 0) ceil(min(width, height) * 0.0055f) else 0f, width, height, down) }
    }

    /** The middle of the picture, as large as fills the box. */
    private fun put(seen: Seen, box: Place, corner: Float, line: Float, width: Int, height: Int, down: Boolean) {
        val program = programs.getOrPut(seen.picture.kind) { Program(seen.picture.kind) }
        GLES20.glUseProgram(program.id)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(seen.picture.kind, seen.picture.texture); GLES20.glUniform1i(program.at("u_picture"), 0)
        val a = seen.wide.toFloat() / seen.high; val b = box.width / box.height
        val w = if (a > b) b / a else 1f; val h = if (a > b) 1f else a / b
        GLES20.glUniform4f(program.at("u_cut"), (1 - w) / 2, (1 - h) / 2, w, h)
        GLES20.glUniform4f(program.at("u_box"), box.x, box.y, box.width, box.height)
        GLES20.glUniform4f(program.at("u_frame"), width.toFloat(), height.toFloat(), if (down) -1f else 1f, line)
        GLES20.glUniform1f(program.at("u_corner"), corner)
        GLES20.glUniformMatrix4fv(program.at("u_turn"), 1, false, turned(seen), 0)
        if (corner > 0) { GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFuncSeparate(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA, GLES20.GL_ONE, GLES20.GL_ONE) } else GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glEnableVertexAttribArray(program.corner); GLES20.glVertexAttribPointer(program.corner, 2, GLES20.GL_FLOAT, false, 8, square)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisable(GLES20.GL_BLEND)
    }

    /** From a place in the picture as it is seen, measured from its top left, to the texture. */
    private fun turned(seen: Seen): FloatArray {
        // Each is written as x' = a x + b y + c, y' = d x + e y + f.
        fun step(a: Float, b: Float, c: Float, d: Float, e: Float, f: Float) = floatArrayOf(a, d, 0f, 0f, b, e, 0f, 0f, 0f, 0f, 1f, 0f, c, f, 0f, 1f)
        val flip = if (seen.flip) step(-1f, 0f, 1f, 0f, 1f, 0f) else step(1f, 0f, 0f, 0f, 1f, 0f)
        val turn = when (((seen.turn % 360) + 360) % 360) { 90 -> step(0f, 1f, 0f, -1f, 0f, 1f); 180 -> step(-1f, 0f, 1f, 0f, -1f, 1f); 270 -> step(0f, -1f, 1f, 1f, 0f, 0f); else -> step(1f, 0f, 0f, 0f, 1f, 0f) }
        val up = step(1f, 0f, 0f, 0f, -1f, 1f)
        val one = FloatArray(16); val two = FloatArray(16)
        Matrix.multiplyMM(one, 0, turn, 0, flip, 0); Matrix.multiplyMM(two, 0, up, 0, one, 0); Matrix.multiplyMM(one, 0, seen.picture.matrix, 0, two, 0)
        return one
    }

    /** The same drawing as a photo. */
    fun photo(width: Int, height: Int, lead: Seen, other: Seen, layout: Layout): Bitmap {
        val texture = IntArray(1); val frame = IntArray(1)
        GLES20.glGenTextures(1, texture, 0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture[0])
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, width, height, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR); GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE); GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glGenFramebuffers(1, frame, 0); GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, frame[0])
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, texture[0], 0)
        try {
            GLES20.glViewport(0, 0, width, height); lay(width, height, lead, other, layout, down = true)
            val pixels = ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.nativeOrder())
            GLES20.glPixelStorei(GLES20.GL_PACK_ALIGNMENT, 1); GLES20.glReadPixels(0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels)
            return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { pixels.position(0); copyPixelsFromBuffer(pixels) }
        } finally { GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0); GLES20.glDeleteFramebuffers(1, frame, 0); GLES20.glDeleteTextures(1, texture, 0) }
    }

    private companion object {
        /** The box grows by the line around it, so that the white edge lies outside the picture. */
        const val PLACE = """
uniform vec4 u_box; uniform vec4 u_frame; uniform vec4 u_cut; uniform mat4 u_turn;
attribute vec2 a_at;
varying vec2 v_at; varying vec2 v_picture;
void main() {
  vec2 p = u_box.xy - u_frame.w + a_at * (u_box.zw + 2.0 * u_frame.w);
  gl_Position = vec4(p.x / u_frame.x * 2.0 - 1.0, (1.0 - p.y / u_frame.y * 2.0) * u_frame.z, 0.0, 1.0);
  v_at = p - u_box.xy - u_box.zw * 0.5;
  v_picture = (u_turn * vec4(u_cut.xy + (p - u_box.xy) / u_box.zw * u_cut.zw, 0.0, 1.0)).xy;
}"""
        const val PAINT = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
uniform vec4 u_box; uniform vec4 u_frame; uniform float u_corner; uniform PICTURE u_picture;
varying vec2 v_at; varying vec2 v_picture;
void main() {
  vec3 seen = texture2D(u_picture, v_picture).rgb;
  if (u_corner <= 0.0) { gl_FragColor = vec4(seen, 1.0); return; }
  vec2 d = abs(v_at) - u_box.zw * 0.5 + u_corner;
  float away = length(max(d, 0.0)) + min(max(d.x, d.y), 0.0) - u_corner;
  gl_FragColor = vec4(mix(vec3(1.0), seen, clamp(0.5 - away, 0.0, 1.0)), clamp(0.5 + u_frame.w - away, 0.0, 1.0));
}"""
    }
}
