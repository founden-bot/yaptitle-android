package cc.yapcam.yapmask

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES20
import android.opengl.GLUtils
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
 * Single OpenGL ES 2.0 person-segmentation compositor shared by live ExoPlayer preview and Media3 Transformer export.
 * Uploads each frame's compact on-device alpha matte to TEXTURE1 and blends foreground over Studio Blur,
 * Solid/Gradient Color (including Chroma Green), Custom Photo (TEXTURE2), or Transparency Checkerboard.
 */
@UnstableApi
class MaskGlEffect(
    private val stateRef: AtomicReference<MaskRenderState>,
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
        MaskShaderProgram(stateRef, useHdr)

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean = false
}

@UnstableApi
private class MaskShaderProgram(
    private val stateRef: AtomicReference<MaskRenderState>,
    useHdr: Boolean,
) : BaseGlShaderProgram(useHdr, 1) {

    private var width = 1
    private var height = 1
    private val programId: Int
    private val aPosLoc: Int
    private val uSrcLoc: Int
    private val uMaskLoc: Int
    private val uBgLoc: Int
    private val uModeLoc: Int
    private val uHasMaskLoc: Int
    private val uHasBgLoc: Int
    private val uBlurLoc: Int
    private val uFeatherLoc: Int
    private val uAspectLoc: Int
    private val uColor0Loc: Int
    private val uColor1Loc: Int
    private val uGradientLoc: Int
    private val quadBuffer: FloatBuffer

    private val maskTexId: Int
    private val bgTexId: Int
    private var maskTexW = 0
    private var maskTexH = 0
    private var maskBuf: ByteBuffer? = null
    private var lastBgRef: Bitmap? = null

    init {
        try {
            programId = linkProgram(VERTEX_SHADER, FRAGMENT_SHADER)
            aPosLoc = GLES20.glGetAttribLocation(programId, "aFramePosition")
            uSrcLoc = GLES20.glGetUniformLocation(programId, "uSrcTex")
            uMaskLoc = GLES20.glGetUniformLocation(programId, "uMaskTex")
            uBgLoc = GLES20.glGetUniformLocation(programId, "uBgTex")
            uModeLoc = GLES20.glGetUniformLocation(programId, "uMode")
            uHasMaskLoc = GLES20.glGetUniformLocation(programId, "uHasMask")
            uHasBgLoc = GLES20.glGetUniformLocation(programId, "uHasBg")
            uBlurLoc = GLES20.glGetUniformLocation(programId, "uBlur")
            uFeatherLoc = GLES20.glGetUniformLocation(programId, "uFeather")
            uAspectLoc = GLES20.glGetUniformLocation(programId, "uAspect")
            uColor0Loc = GLES20.glGetUniformLocation(programId, "uColor0")
            uColor1Loc = GLES20.glGetUniformLocation(programId, "uColor1")
            uGradientLoc = GLES20.glGetUniformLocation(programId, "uGradient")

            val coords = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
            quadBuffer = ByteBuffer.allocateDirect(coords.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .apply { put(coords); position(0) }

            val tex = IntArray(2)
            GLES20.glGenTextures(2, tex, 0)
            maskTexId = tex[0]
            bgTexId = tex[1]
            for (t in tex) {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            }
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
        val timeSec = presentationTimeUs / 1_000_000.0
        val sample = if (state.before) null else state.timeline.nearestAt(timeSec)

        try {
            GLES20.glUseProgram(programId)

            // TEXTURE0: source video frame
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, inputTexId)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glUniform1i(uSrcLoc, 0)

            // TEXTURE1: person segmentation alpha matte
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, maskTexId)
            if (sample != null) {
                val needed = sample.width * sample.height
                val buf = maskBuf?.takeIf { it.capacity() == needed }
                    ?: ByteBuffer.allocateDirect(needed).also { maskBuf = it }
                buf.clear()
                buf.put(sample.alpha, 0, needed)
                buf.position(0)
                GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1)
                if (maskTexW != sample.width || maskTexH != sample.height) {
                    maskTexW = sample.width
                    maskTexH = sample.height
                    GLES20.glTexImage2D(
                        GLES20.GL_TEXTURE_2D, 0, GLES20.GL_LUMINANCE,
                        maskTexW, maskTexH, 0, GLES20.GL_LUMINANCE, GLES20.GL_UNSIGNED_BYTE, buf,
                    )
                } else {
                    GLES20.glTexSubImage2D(
                        GLES20.GL_TEXTURE_2D, 0, 0, 0,
                        maskTexW, maskTexH, GLES20.GL_LUMINANCE, GLES20.GL_UNSIGNED_BYTE, buf,
                    )
                }
            }
            GLES20.glUniform1i(uMaskLoc, 1)

            // TEXTURE2: custom photo background if present
            GLES20.glActiveTexture(GLES20.GL_TEXTURE2)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, bgTexId)
            val bgBmp = state.bgBitmap
            if (bgBmp != null && bgBmp !== lastBgRef && !bgBmp.isRecycled) {
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bgBmp, 0)
                lastBgRef = bgBmp
            }
            GLES20.glUniform1i(uBgLoc, 2)

            val effectiveMode = if (state.settings.mode == BackgroundMode.TRANSPARENT && state.forExport) {
                // MP4 does not carry alpha; export Chroma Green for Cutout mode on video.
                BackgroundMode.COLOR
            } else {
                state.settings.mode
            }
            val effectiveBackdrop = if (state.settings.mode == BackgroundMode.TRANSPARENT && state.forExport) {
                StudioBackdrop.CHROMA_GREEN
            } else {
                state.settings.backdrop
            }

            val modeInt = when (effectiveMode) {
                BackgroundMode.BLUR -> 0
                BackgroundMode.COLOR -> 1
                BackgroundMode.PHOTO -> 2
                BackgroundMode.TRANSPARENT -> 3
            }
            GLES20.glUniform1i(uModeLoc, modeInt)
            GLES20.glUniform1i(uHasMaskLoc, if (sample != null) 1 else 0)
            GLES20.glUniform1i(uHasBgLoc, if (bgBmp != null && !bgBmp.isRecycled) 1 else 0)
            GLES20.glUniform1f(uBlurLoc, state.settings.blurStrength.coerceIn(0.05f, 1.0f))
            GLES20.glUniform1f(uFeatherLoc, state.settings.edgeSoftness.coerceIn(0.0f, 1.0f))
            GLES20.glUniform1f(uAspectLoc, width.toFloat() / height.toFloat())

            val c0 = effectiveBackdrop.primaryArgb
            val c1 = effectiveBackdrop.secondaryArgb ?: c0
            GLES20.glUniform3f(uColor0Loc, ((c0 shr 16) and 0xFF) / 255f, ((c0 shr 8) and 0xFF) / 255f, (c0 and 0xFF) / 255f)
            GLES20.glUniform3f(uColor1Loc, ((c1 shr 16) and 0xFF) / 255f, ((c1 shr 8) and 0xFF) / 255f, (c1 and 0xFF) / 255f)
            GLES20.glUniform1i(uGradientLoc, if (effectiveBackdrop.secondaryArgb != null) 1 else 0)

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
        GLES20.glDeleteTextures(2, intArrayOf(maskTexId, bgTexId), 0)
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
            uniform sampler2D uMaskTex;
            uniform sampler2D uBgTex;
            uniform int uMode;
            uniform int uHasMask;
            uniform int uHasBg;
            uniform float uBlur;
            uniform float uFeather;
            uniform float uAspect;
            uniform vec3 uColor0;
            uniform vec3 uColor1;
            uniform int uGradient;
            varying vec2 vTexCoord;

            void main() {
                vec2 uv = vTexCoord;
                vec4 fg = texture2D(uSrcTex, uv);
                if (uHasMask == 0) {
                    gl_FragColor = fg;
                    return;
                }
                // ML Kit mask is top-down; OpenGL UV is bottom-up.
                vec2 muv = vec2(uv.x, 1.0 - uv.y);
                float raw = texture2D(uMaskTex, muv).r;
                float halfBand = mix(0.06, 0.30, uFeather);
                float alpha = smoothstep(0.5 - halfBand, 0.5 + halfBand, raw);

                vec4 bg;
                if (uMode == 0) {
                    float rad = mix(0.010, 0.048, uBlur);
                    vec2 scale = vec2(rad / max(1.0, uAspect), rad * min(1.0, uAspect));
                    vec4 acc = fg * 0.12;
                    float wSum = 0.12;
                    for (int ix = -2; ix <= 2; ix++) {
                        for (int iy = -2; iy <= 2; iy++) {
                            if (ix == 0 && iy == 0) continue;
                            vec2 off = vec2(float(ix), float(iy)) * 0.5;
                            float w = exp(-dot(off, off) * 0.85);
                            vec2 suv = clamp(uv + off * scale, 0.001, 0.999);
                            acc += texture2D(uSrcTex, suv) * w;
                            wSum += w;
                        }
                    }
                    bg = acc / wSum;
                } else if (uMode == 1) {
                    vec3 col = (uGradient == 1) ? mix(uColor1, uColor0, uv.y) : uColor0;
                    bg = vec4(col, 1.0);
                } else if (uMode == 2) {
                    if (uHasBg == 1) {
                        bg = texture2D(uBgTex, vec2(uv.x, 1.0 - uv.y));
                    } else {
                        bg = vec4(mix(vec3(0.12, 0.44, 0.34), vec3(0.06, 0.22, 0.18), uv.y), 1.0);
                    }
                } else {
                    vec2 cell = floor(uv * vec2(18.0 * max(1.0, uAspect), 18.0 * max(1.0, 1.0 / uAspect)));
                    float parity = mod(cell.x + cell.y, 2.0);
                    vec3 c = mix(vec3(0.14, 0.16, 0.16), vec3(0.22, 0.25, 0.24), parity);
                    bg = vec4(c, 1.0);
                }
                gl_FragColor = mix(bg, fg, alpha);
            }
        """
    }
}
