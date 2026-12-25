package cc.yapcam.yapblur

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
 * Single OpenGL ES blur effect shared identically by live ExoPlayer playback and Media3 Transformer export.
 * Supports up to 12 simultaneous oval or rounded-rectangle blur tracks per frame in Gaussian, Mosaic, or Solid style.
 */
@UnstableApi
class BlurGlEffect(
    private val stateRef: AtomicReference<BlurRenderState>,
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram =
        BlurShaderProgram(stateRef, useHdr)

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean = false
}

@UnstableApi
private class BlurShaderProgram(
    private val stateRef: AtomicReference<BlurRenderState>,
    useHdr: Boolean,
) : BaseGlShaderProgram(useHdr, 1) {

    private var width = 1
    private var height = 1
    private val programId: Int
    private val aPosLoc: Int
    private val uSamplerLoc: Int
    private val uCountLoc: Int
    private val uStyleLoc: Int
    private val uStrengthLoc: Int
    private val uAspectLoc: Int
    private val uRectsLoc: Int
    private val uShapesLoc: Int
    private val quadBuffer: FloatBuffer

    private val rectBuffer = FloatArray(MAX_REGIONS * 4)
    private val shapeBuffer = FloatArray(MAX_REGIONS)

    init {
        try {
            programId = linkProgram(VERTEX_SHADER, FRAGMENT_SHADER)
            aPosLoc = GLES20.glGetAttribLocation(programId, "aFramePosition")
            uSamplerLoc = GLES20.glGetUniformLocation(programId, "uTexSampler")
            uCountLoc = GLES20.glGetUniformLocation(programId, "uCount")
            uStyleLoc = GLES20.glGetUniformLocation(programId, "uStyle")
            uStrengthLoc = GLES20.glGetUniformLocation(programId, "uStrength")
            uAspectLoc = GLES20.glGetUniformLocation(programId, "uAspect")
            uRectsLoc = GLES20.glGetUniformLocation(programId, "uRects")
            uShapesLoc = GLES20.glGetUniformLocation(programId, "uShapes")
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
        val timeSec = presentationTimeUs / 1_000_000.0
        var count = 0
        if (!state.before) {
            for (track in state.tracks) {
                if (!track.enabled || count >= MAX_REGIONS) continue
                val norm = track.renderRectAt(timeSec) ?: continue
                if (norm.width < 0.005 || norm.height < 0.005) continue
                val base = count * 4
                rectBuffer[base] = norm.x.toFloat()
                // Flip top-left normalized Y to OpenGL bottom-left UV Y.
                rectBuffer[base + 1] = (1.0 - norm.y - norm.height).toFloat()
                rectBuffer[base + 2] = norm.width.toFloat()
                rectBuffer[base + 3] = norm.height.toFloat()
                shapeBuffer[count] = if (track.shape == BlurShape.OVAL) 0f else 1f
                count++
            }
        }
        val styleInt = when (state.settings.style) {
            BlurStyle.GAUSSIAN -> 0
            BlurStyle.PIXELATE -> 1
            BlurStyle.SOLID -> 2
        }
        val strength = state.settings.strength.coerceIn(0.15f, 1.0f)
        val aspect = width.toFloat() / height.toFloat()

        try {
            GLES20.glUseProgram(programId)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, inputTexId)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glUniform1i(uSamplerLoc, 0)

            GLES20.glUniform1i(uCountLoc, count)
            GLES20.glUniform1i(uStyleLoc, styleInt)
            GLES20.glUniform1f(uStrengthLoc, strength)
            GLES20.glUniform1f(uAspectLoc, aspect)
            if (count > 0) {
                GLES20.glUniform4fv(uRectsLoc, count, rectBuffer, 0)
                GLES20.glUniform1fv(uShapesLoc, count, shapeBuffer, 0)
            }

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
        const val MAX_REGIONS = 12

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
            varying vec2 vTexSamplingCoord;
            void main() {
                gl_Position = vec4(aFramePosition, 0.0, 1.0);
                vTexSamplingCoord = aFramePosition * 0.5 + 0.5;
            }
        """

        const val FRAGMENT_SHADER = """
            precision mediump float;
            uniform sampler2D uTexSampler;
            uniform int uCount;
            uniform int uStyle;
            uniform float uStrength;
            uniform float uAspect;
            uniform vec4 uRects[12];
            uniform float uShapes[12];
            varying vec2 vTexSamplingCoord;

            float regionMask(vec2 uv, vec4 r, float shape, float feather) {
                vec2 center = r.xy + r.zw * 0.5;
                vec2 halfSize = max(r.zw * 0.5, vec2(0.001));
                vec2 d = (uv - center) / halfSize;
                float dist;
                if (shape < 0.5) {
                    dist = length(d) - 1.0;
                } else {
                    vec2 q = abs(d) - vec2(0.84);
                    dist = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - 0.16;
                }
                return 1.0 - smoothstep(-feather, feather, dist);
            }

            void main() {
                vec2 uv = vTexSamplingCoord;
                vec4 orig = texture2D(uTexSampler, uv);
                if (uCount <= 0) {
                    gl_FragColor = orig;
                    return;
                }
                float feather = (uStyle == 0) ? 0.12 : 0.015;
                float mask = 0.0;
                for (int i = 0; i < 12; i++) {
                    if (i >= uCount) break;
                    mask = max(mask, regionMask(uv, uRects[i], uShapes[i], feather));
                }
                if (mask <= 0.002) {
                    gl_FragColor = orig;
                    return;
                }
                vec4 covered;
                if (uStyle == 2) {
                    covered = vec4(0.05, 0.05, 0.09, 1.0);
                } else if (uStyle == 1) {
                    float cells = mix(42.0, 14.0, uStrength);
                    vec2 grid = vec2(cells * max(1.0, uAspect), cells * max(1.0, 1.0 / uAspect));
                    vec2 snapped = (floor(uv * grid) + 0.5) / grid;
                    covered = texture2D(uTexSampler, clamp(snapped, 0.001, 0.999));
                } else {
                    float rad = mix(0.012, 0.055, uStrength);
                    vec2 scale = vec2(rad / max(1.0, uAspect), rad * min(1.0, uAspect));
                    vec4 acc = orig * 0.12;
                    float wSum = 0.12;
                    for (int ix = -2; ix <= 2; ix++) {
                        for (int iy = -2; iy <= 2; iy++) {
                            if (ix == 0 && iy == 0) continue;
                            vec2 off = vec2(float(ix), float(iy)) * 0.5;
                            float w = exp(-dot(off, off) * 0.9);
                            vec2 suv = clamp(uv + off * scale, 0.001, 0.999);
                            acc += texture2D(uTexSampler, suv) * w;
                            wSum += w;
                        }
                    }
                    covered = acc / wSum;
                }
                gl_FragColor = mix(orig, covered, mask);
            }
        """
    }
}
