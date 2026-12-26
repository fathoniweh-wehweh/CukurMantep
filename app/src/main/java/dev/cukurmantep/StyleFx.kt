package dev.cukurmantep

import android.content.Context
import android.graphics.ColorMatrix
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.opengl.GLES20
import android.os.Build
import android.view.View
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect

/** Nuansa video yang ringan: satu kali gambar di GPU, paling banyak beberapa sampel per piksel. */
object StyleFx {
    val NAMES = listOf("Tanpa nuansa", "Jadul", "Film hitam putih", "Hangat", "Dingin", "Kartun", "Sketsa", "Negatif", "Kaset VHS")

    /** Isi perhitungan warna; dipakai pratinjau dan render supaya sama. g(x, y) = terang piksel tetangga. */
    private const val BODY = """
        float l = dot(c, LUMA);
        if (style == 1) {
            vec2 d = uv - 0.5;
            float noise = fract(sin(dot(uv + fract(time), vec2(12.9898, 78.233))) * 43758.5453);
            c = vec3(l) * vec3(1.12, 0.95, 0.72) + 0.04;
            c = c * (1.0 - 0.9 * dot(d, d)) + (noise - 0.5) * 0.12;
        } else if (style == 2) {
            c = vec3((l - 0.5) * 1.35 + 0.5);
        } else if (style == 3) {
            c = mix(vec3(l), c, 0.9) * vec3(1.12, 1.0, 0.82) + 0.02;
        } else if (style == 4) {
            c = (c - 0.5) * 1.08 + 0.5;
            c = c * vec3(0.86, 1.0, 1.16);
        } else if (style == 5) {
            c = floor(c * 5.0 + 0.5) / 5.0;
            c = mix(vec3(dot(c, LUMA)), c, 1.35);
            c = c * (1.0 - 0.85 * step(0.2, edge));
        } else if (style == 6) {
            c = vec3(1.0 - clamp(edge * 3.5, 0.0, 1.0)) * vec3(0.98, 0.97, 0.93);
        } else if (style == 7) {
            c = 1.0 - c;
        } else if (style == 8) {
            c = mix(vec3(l), c, 0.75) * (0.9 + 0.1 * sin(uv.y * 900.0)) + 0.03;
        }
        c = clamp(c, 0.0, 1.0);
    """

    private const val VERTEX = """
        attribute vec4 aFramePosition;
        varying vec2 vUv;
        void main() {
            gl_Position = aFramePosition;
            vUv = aFramePosition.xy * 0.5 + 0.5;
        }
    """

    private val FRAGMENT = """
        precision mediump float;
        uniform sampler2D uTexSampler;
        uniform vec2 uStep;
        uniform int style;
        uniform float time;
        varying vec2 vUv;
        const vec3 LUMA = vec3(0.299, 0.587, 0.114);
        float g(float x, float y) { return dot(texture2D(uTexSampler, vUv + vec2(x, y) * uStep).rgb, LUMA); }
        void main() {
            vec2 uv = vUv;
            vec3 c = texture2D(uTexSampler, uv).rgb;
            if (style == 8) {
                c.r = texture2D(uTexSampler, uv + vec2(3.0, 0.0) * uStep).r;
                c.b = texture2D(uTexSampler, uv - vec2(3.0, 0.0) * uStep).b;
            }
            float edge = abs(g(-1.0, 0.0) - g(1.0, 0.0)) + abs(g(0.0, -1.0) - g(0.0, 1.0));
            $BODY
            gl_FragColor = vec4(c, 1.0);
        }
    """

    /** Bahasa shader tampilan Android (13 ke atas). */
    private val PREVIEW = """
        uniform shader content;
        uniform float2 size;
        uniform float px;
        uniform int style;
        const float3 LUMA = float3(0.299, 0.587, 0.114);
        const float time = 0.0;
        float g(float2 at, float x, float y) { return dot(content.eval(at + float2(x, y) * px).rgb, half3(0.299, 0.587, 0.114)); }
        half4 main(float2 at) {
            float2 uv = at / size;
            float3 c = float3(content.eval(at).rgb);
            if (style == 8) {
                c.r = content.eval(at + float2(3.0, 0.0) * px).r;
                c.b = content.eval(at - float2(3.0, 0.0) * px).b;
            }
            float edge = abs(g(at, -1.0, 0.0) - g(at, 1.0, 0.0)) + abs(g(at, 0.0, -1.0) - g(at, 0.0, 1.0));
            ${BODY.replace("vec2", "float2").replace("vec3", "float3")}
            return half4(half3(c), 1.0);
        }
    """

    private fun step(width: Int, height: Int) = maxOf(1f, minOf(width, height) / 720f)

    /** Pasang di tampilan pratinjau; di bawah Android 13 hanya warna dari [fallback] yang terlihat. */
    fun preview(view: View, style: Int) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val key = "$style,${view.width},${view.height}"
        if (view.getTag(R.id.style_fx) == key) return
        view.setTag(R.id.style_fx, key)
        view.setRenderEffect(
            if (style == 0 || view.width == 0 || view.height == 0) null
            else runCatching {
                val shader = RuntimeShader(PREVIEW)
                shader.setFloatUniform("size", view.width.toFloat(), view.height.toFloat())
                shader.setFloatUniform("px", step(view.width, view.height))
                shader.setIntUniform("style", style)
                RenderEffect.createRuntimeShaderEffect(shader, "content")
            }.getOrNull(),
        )
    }

    /** Perkiraan warna untuk Android lama; Kartun dan Sketsa hanya terlihat di hasil render. */
    fun fallback(style: Int, base: ColorMatrix?): ColorMatrix? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return base
        val extra = when (style) {
            1 -> ColorMatrix().apply { setSaturation(0f); postConcat(ColorMatrix().apply { setScale(1.12f, 0.95f, 0.72f, 1f) }) }
            2 -> ColorMatrix().apply { setSaturation(0f) }
            3 -> ColorMatrix().apply { setScale(1.12f, 1f, 0.82f, 1f) }
            4 -> ColorMatrix().apply { setScale(0.86f, 1f, 1.16f, 1f) }
            7 -> ColorMatrix(floatArrayOf(-1f, 0f, 0f, 0f, 255f, 0f, -1f, 0f, 0f, 255f, 0f, 0f, -1f, 0f, 255f, 0f, 0f, 0f, 1f, 0f))
            else -> return base
        }
        return ColorMatrix().apply {
            base?.let { postConcat(it) }
            postConcat(extra)
        }
    }

    /** Efek untuk render. */
    fun effect(style: Int): GlEffect = object : GlEffect {
        override fun toGlShaderProgram(context: Context, useHdr: Boolean) = Program(useHdr, style)
    }

    private class Program(useHdr: Boolean, private val style: Int) : BaseGlShaderProgram(useHdr, 1) {
        private val program = GlProgram(VERTEX, FRAGMENT)
        private val step = FloatArray(2)

        init {
            program.setBufferAttribute(
                "aFramePosition", GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE,
            )
        }

        override fun configure(inputWidth: Int, inputHeight: Int): Size {
            val px = step(inputWidth, inputHeight)
            step[0] = px / inputWidth
            step[1] = px / inputHeight
            return Size(inputWidth, inputHeight)
        }

        override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
            program.use()
            program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            program.setFloatsUniform("uStep", step)
            program.setIntUniform("style", style)
            program.setFloatUniform("time", (presentationTimeUs % 1_000_000) / 1_000_000f)
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }

        override fun release() {
            super.release()
            program.delete()
        }
    }
}
