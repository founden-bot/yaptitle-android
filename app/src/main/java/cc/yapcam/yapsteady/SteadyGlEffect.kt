package cc.yapcam.yapsteady

import android.content.Context
import android.opengl.GLES20
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicReference

/**
 * Single-pass OpenGL ES 2.0 stabilization warp shader shared by live ExoPlayer preview
 * and Media3 Transformer export. Applies per-frame translation and exact zero-black-border
 * center zoom, plus live Before/After split-screen and hold-to-compare original preview.
 */
@UnstableApi
class SteadyGlEffect(
    private val stateRef: AtomicReference<SteadyRenderState>,
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
        SteadyShaderProgram(stateRef, useHdr)

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean = false
}

@UnstableApi
private class SteadyShaderProgram(
    private val stateRef: AtomicReference<SteadyRenderState>,
    useHdr: Boolean,
) : BaseGlShaderProgram(useHdr, 1) {

    private var width = 1
    private var height = 1
    private val programId: Int
    private val aPosLoc: Int
    private val uSrcLoc: Int
    private val uShiftLoc: Int
    private val uZoomLoc: Int
    private val uCompareOriginalLoc: Int
    private val uSplitCompareLoc: Int
    private val quadBuffer: FloatBuffer

    init {
        try {
            programId = linkProgram(VERTEX_SHADER, FRAGMENT_SHADER)
            aPosLoc = GLES20.glGetAttribLocation(programId, "aFramePosition")
            uSrcLoc = GLES20.glGetUniformLocation(programId, "uSrcTex")
            uShiftLoc = GLES20.glGetUniformLocation(programId, "uShift")
            uZoomLoc = GLES20.glGetUniformLocation(programId, "uZoom")
            uCompareOriginalLoc = GLES20.glGetUniformLocation(programId, "uCompareOriginal")
            uSplitCompareLoc = GLES20.glGetUniformLocation(programId, "uSplitCompare")

            val coords = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
            quadBuffer = ByteBuffer.allocateDirect(coords.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .apply { put(coords); position(0) }
        } catch (e: Exception) {
            throw VideoFrameProcessingException(e)
        }
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        width = inputWidth.coerceAtLeast(1)
        height = inputHeight.coerceAtLeast(1)
        return Size(width, height)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        val state = stateRef.get()
        val sec = presentationTimeUs / 1_000_000.0
        val (tx, ty) = state.plan.shiftAt(sec)

        try {
            GLES20.glUseProgram(programId)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, inputTexId)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glUniform1i(uSrcLoc, 0)

            GLES20.glUniform2f(uShiftLoc, tx, ty)
            GLES20.glUniform1f(uZoomLoc, state.plan.zoom.coerceAtLeast(1.0f))
            GLES20.glUniform1i(uCompareOriginalLoc, if (state.compareOriginal) 1 else 0)
            GLES20.glUniform1i(uSplitCompareLoc, if (state.splitCompare) 1 else 0)

            quadBuffer.position(0)
            GLES20.glEnableVertexAttribArray(aPosLoc)
            GLES20.glVertexAttribPointer(aPosLoc, 2, GLES20.GL_FLOAT, false, 0, quadBuffer)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glDisableVertexAttribArray(aPosLoc)
            GlUtil.checkGlError()
        } catch (e: Exception) {
            throw VideoFrameProcessingException(e, presentationTimeUs)
        }
    }

    override fun release() {
        super.release()
        GLES20.glDeleteProgram(programId)
    }

    private companion object {
        fun compileShader(type: Int, src: String): Int {
            val id = GLES20.glCreateShader(type)
            GLES20.glShaderSource(id, src)
            GLES20.glCompileShader(id)
            val status = IntArray(1)
            GLES20.glGetShaderiv(id, GLES20.GL_COMPILE_STATUS, status, 0)
            if (status[0] == 0) {
                val log = GLES20.glGetShaderInfoLog(id)
                GLES20.glDeleteShader(id)
                throw IllegalStateException("Shader compile error: $log")
            }
            return id
        }

        fun linkProgram(vSrc: String, fSrc: String): Int {
            val vs = compileShader(GLES20.GL_VERTEX_SHADER, vSrc)
            val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fSrc)
            val prog = GLES20.glCreateProgram()
            GLES20.glAttachShader(prog, vs)
            GLES20.glAttachShader(prog, fs)
            GLES20.glLinkProgram(prog)
            val status = IntArray(1)
            GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, status, 0)
            GLES20.glDeleteShader(vs)
            GLES20.glDeleteShader(fs)
            if (status[0] == 0) {
                val log = GLES20.glGetProgramInfoLog(prog)
                GLES20.glDeleteProgram(prog)
                throw IllegalStateException("Program link error: $log")
            }
            return prog
        }

        const val VERTEX_SHADER = """
            attribute vec2 aFramePosition;
            varying vec2 vTexCoord;
            void main() {
                gl_Position = vec4(aFramePosition, 0.0, 1.0);
                vTexCoord = aFramePosition * 0.5 + 0.5;
            }
        """

        const val FRAGMENT_SHADER = """
            precision mediump float;
            uniform sampler2D uSrcTex;
            uniform vec2 uShift;
            uniform float uZoom;
            uniform int uCompareOriginal;
            uniform int uSplitCompare;
            varying vec2 vTexCoord;

            void main() {
                vec2 uv = vTexCoord;
                if (uCompareOriginal == 1 || (uSplitCompare == 1 && uv.x < 0.5)) {
                    gl_FragColor = texture2D(uSrcTex, uv);
                    return;
                }
                vec2 srcUV = (uv - 0.5 - uShift) / max(1.0, uZoom) + 0.5;
                srcUV = clamp(srcUV, 0.0005, 0.9995);
                gl_FragColor = texture2D(uSrcTex, srcUV);
            }
        """
    }
}
