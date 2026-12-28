package dev.cukurmantep

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.net.Uri
import android.opengl.GLES20
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.GlEffect
import dev.cukurmantep.plan.Framing
import java.io.File

/** Latar di atas dan bawah video pada mode "9:16 utuh". */
object Backdrop {
    const val BLACK = 0
    const val VIDEO = 1
    const val PHOTO = 2
    val NAMES = listOf("Hitam", "Video buram", "Foto buram")

    private fun prefs(c: Context) = ProjectFiles.prefs(c)
    fun kind(c: Context) = prefs(c).getInt("backdrop", BLACK)
    fun setKind(c: Context, kind: Int) = prefs(c).edit().putInt("backdrop", kind).apply()

    fun photo(c: Context): Bitmap? =
        prefs(c).getString("backdrop_photo", null)?.let { BitmapFactory.decodeFile(it) }

    /** Foto diburamkan sekali saja: dikecilkan jauh, lalu dibesarkan bertahap. */
    fun savePhoto(c: Context, uri: Uri): Boolean = runCatching {
        val source = c.contentResolver.openInputStream(uri)!!.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 4 })
        }!!
        // Dipotong di tengah supaya pas 9:16.
        val width = minOf(source.width, source.height * 9 / 16)
        val height = minOf(source.height, width * 16 / 9)
        var small = Bitmap.createBitmap(source, (source.width - width) / 2, (source.height - height) / 2, width, height)
        for ((w, h) in listOf(180 to 320, 45 to 80, 180 to 320, Framing.WIDTH to Framing.HEIGHT)) {
            small = Bitmap.createScaledBitmap(small, w, h, true)
        }
        val file = File(c.filesDir, "latar-${System.currentTimeMillis()}.png")
        file.outputStream().use { small.compress(Bitmap.CompressFormat.PNG, 100, it) }
        prefs(c).edit().putString("backdrop_photo", file.path).apply()
    }.isSuccess

    /** Foto latar dengan lubang di tengah seukuran video, ditempel sesudah video dipaskan ke 9:16. */
    class Photo(
        photo: Bitmap, ratio: Float, width: Int = Framing.WIDTH, height: Int = Framing.HEIGHT,
    ) : BitmapOverlay() {
        private val frame = cover(photo, width, height).also {
            val canvas = Canvas(it)
            val target = width.toFloat() / height
            val w = if (ratio > target) it.width else (it.height * ratio).toInt()
            val h = if (ratio > target) (it.width / ratio).toInt() else it.height
            val left = (it.width - w) / 2
            val top = (it.height - h) / 2
            val clear = Paint().apply {
                color = Color.TRANSPARENT
                xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
            }
            canvas.drawRect(Rect(left, top, left + w, top + h), clear)
        }

        override fun getBitmap(presentationTimeUs: Long) = frame
    }

    /** Foto dipotong di tengah supaya memenuhi kanvas; hasilnya selalu bisa digambari. */
    private fun cover(photo: Bitmap, width: Int, height: Int): Bitmap {
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val scale = maxOf(width.toFloat() / photo.width, height.toFloat() / photo.height)
        val w = photo.width * scale
        val h = photo.height * scale
        val at = android.graphics.RectF((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2)
        Canvas(out).drawBitmap(photo, null, at, Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    /** Satu video digambar dua kali dalam sekali jalan: besar dan buram, lalu jelas di tengah. */
    class BlurredVideo(private val width: Int = Framing.WIDTH, private val height: Int = Framing.HEIGHT) : GlEffect {
        override fun toGlShaderProgram(context: Context, useHdr: Boolean) = Program(useHdr, width, height)
    }

    class Program(useHdr: Boolean, private val width: Int, private val height: Int) : BaseGlShaderProgram(useHdr, 1) {
        private val program = GlProgram(VERTEX, FRAGMENT).apply {
            setBufferAttribute(
                "aPosition", GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE,
            )
        }
        private var ratio = Framing.TARGET

        override fun configure(inputWidth: Int, inputHeight: Int): Size {
            ratio = inputWidth.toFloat() / inputHeight
            return Size(width, height)
        }

        override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
            val target = width.toFloat() / height
            val wide = ratio > target
            program.use()
            program.setSamplerTexIdUniform("uTex", inputTexId, 0)
            // Bagian kanvas yang ditempati video jelas (utuh), dan bagian video yang dipakai latar (penuh).
            program.setFloatsUniform(
                "uFit", floatArrayOf(if (wide) 1f else ratio / target, if (wide) target / ratio else 1f),
            )
            program.setFloatsUniform(
                "uCover", floatArrayOf(if (wide) target / ratio else 1f, if (wide) 1f else ratio / target),
            )
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }

        override fun release() {
            super.release()
            program.delete()
        }
    }

    private const val VERTEX = """
        attribute vec4 aPosition;
        varying vec2 vUv;
        void main() {
          gl_Position = aPosition;
          vUv = aPosition.xy * 0.5 + 0.5;
        }
    """
    private const val FRAGMENT = """
        precision mediump float;
        uniform sampler2D uTex;
        uniform vec2 uFit;
        uniform vec2 uCover;
        varying vec2 vUv;
        void main() {
          vec2 sharp = (vUv - 0.5) / uFit + 0.5;
          if (sharp.x >= 0.0 && sharp.x <= 1.0 && sharp.y >= 0.0 && sharp.y <= 1.0) {
            gl_FragColor = texture2D(uTex, sharp);
            return;
          }
          vec2 base = (vUv - 0.5) * uCover + 0.5;
          vec3 sum = vec3(0.0);
          for (int x = -3; x <= 3; x++) {
            for (int y = -3; y <= 3; y++) {
              sum += texture2D(uTex, clamp(base + vec2(float(x), float(y)) * 0.009, 0.0, 1.0)).rgb;
            }
          }
          gl_FragColor = vec4(sum / 49.0 * 0.75, 1.0);
        }
    """
}
