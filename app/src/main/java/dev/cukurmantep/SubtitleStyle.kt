package dev.cukurmantep

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint

/** Gaya subtitle. Font tambahan ada di assets/fonts (lisensinya di folder yang sama). */
data class SubtitleStyle(
    val font: Int = 0,
    val color: Int = 0,
    val effect: Int = 0,
    val size: Int = DEFAULT_SIZE,
    val position: Int = 0,
    /** Titik tengah (0..1) untuk posisi "Bebas". */
    val x: Float = 0.5f,
    val y: Float = 0.5f,
) {

    fun save(context: Context, prefix: String = SUBTITLE) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt("${prefix}_font", font).putInt("${prefix}_color", color).putInt("${prefix}_effect", effect)
            .putInt("${prefix}_size", size).putInt("${prefix}_position", position)
            .putFloat("${prefix}_x", x).putFloat("${prefix}_y", y).apply()
    }

    /** Font, warna, gaya, dan ukuran sebagai satu tulisan, untuk teks yang punya pilihan sendiri. */
    fun code() = "$font,$color,$effect,$size"

    /** Gaya ini dengan pilihan dari [code]; tulisan kosong = tetap. */
    fun with(code: String): SubtitleStyle {
        val n = code.split(',').mapNotNull { it.toIntOrNull() }
        if (n.size != 4) return this
        return copy(
            font = n[0].coerceIn(FONTS.indices), color = n[1].coerceIn(COLORS.indices),
            effect = n[2].coerceIn(EFFECTS.indices), size = n[3].coerceIn(SIZES.indices),
        )
    }

    /** Dipakai untuk video dan contoh di layar, supaya hasilnya sama. */
    fun draw(context: Context, text: String, width: Int, baseSize: Float): Bitmap {
        val textSize = baseSize * SIZES[size].second
        val accent = COLORS[color].second
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.textSize = textSize
            typeface = typeface(context)
        }
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .build()
        val pad = (textSize * 0.6f).toInt() + 1
        var used = 1f
        for (i in 0 until layout.lineCount) used = maxOf(used, layout.getLineWidth(i))
        val tight = minOf(width, used.toInt() + 2)
        val result = Bitmap.createBitmap(tight + pad * 2, layout.height + pad * 2, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        canvas.translate(pad - (width - tight) / 2f, pad.toFloat())

        // Pada garis tepi berwarna dan cahaya, hurufnya putih. Warna putih dipasangkan dengan hitam.
        val glowOrEdge = if (accent == Color.WHITE) Color.BLACK else accent
        var fill = accent
        when (effect) {
            EFFECT_BOX -> drawBox(canvas, layout, textSize, Color.argb(190, 0, 0, 0))
            EFFECT_COLOR_BOX -> {
                drawBox(canvas, layout, textSize, accent)
                fill = if (Color.luminance(accent) > 0.3f) Color.BLACK else Color.WHITE
            }
            EFFECT_GLOW -> {
                fill = Color.WHITE
                paint.color = glowOrEdge
                paint.setShadowLayer(textSize * 0.35f, 0f, 0f, glowOrEdge)
                // Dua kali supaya cahayanya cukup tebal.
                layout.draw(canvas)
                layout.draw(canvas)
                paint.clearShadowLayer()
            }
            else -> {
                if (effect == EFFECT_COLOR_EDGE) fill = Color.WHITE
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = textSize * 0.18f
                paint.strokeJoin = Paint.Join.ROUND
                paint.color = if (effect == EFFECT_COLOR_EDGE) glowOrEdge else Color.BLACK
                if (effect == EFFECT_SHADOW) {
                    paint.setShadowLayer(textSize * 0.12f, textSize * 0.08f, textSize * 0.1f, Color.BLACK)
                }
                layout.draw(canvas)
                paint.clearShadowLayer()
            }
        }
        paint.style = Paint.Style.FILL
        paint.color = fill
        layout.draw(canvas)
        return result
    }

    private fun drawBox(canvas: Canvas, layout: StaticLayout, textSize: Float, boxColor: Int) {
        val box = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = boxColor }
        val side = textSize * 0.25f
        for (i in 0 until layout.lineCount) {
            canvas.drawRect(
                layout.getLineLeft(i) - side, layout.getLineTop(i).toFloat(),
                layout.getLineRight(i) + side, layout.getLineBottom(i).toFloat(), box,
            )
        }
    }

    fun typeface(context: Context): Typeface = loaded.getOrPut(font) {
        val choice = FONTS[font]
        if (choice.asset) {
            Typeface.createFromAsset(context.assets, "fonts/${choice.source}.ttf")
        } else {
            Typeface.create(choice.source, choice.style)
        }
    }

    /** Nama di layar; [source] adalah keluarga font sistem atau nama berkas di assets/fonts. */
    data class Font(val label: String, val source: String, val style: Int = Typeface.NORMAL, val asset: Boolean = false)

    companion object {
        private const val PREFS = "cukurmantep"
        private const val EFFECT_SHADOW = 0
        const val EFFECT_BOX = 2
        private const val EFFECT_COLOR_BOX = 3
        private const val EFFECT_COLOR_EDGE = 4
        private const val EFFECT_GLOW = 5
        const val DEFAULT_SIZE = 1

        private val loaded = java.util.concurrent.ConcurrentHashMap<Int, Typeface>()

        // Urutan daftar disimpan sebagai angka: tambahan baru selalu di akhir.
        val FONTS = listOf(
            Font("Tebal", "sans-serif", Typeface.BOLD),
            Font("Ekstra tebal", "sans-serif-black"),
            Font("Ramping", "sans-serif-condensed", Typeface.BOLD),
            Font("Santai", "casual", Typeface.BOLD),
            Font("Serif", "serif", Typeface.BOLD),
            Font("Anton", "anton", asset = true),
            Font("Bebas Neue", "bebas", asset = true),
            Font("Poppins", "poppins", asset = true),
            Font("Bangers", "bangers", asset = true),
            Font("Luckiest Guy", "luckiest", asset = true),
            Font("Archivo Black", "archivo", asset = true),
        )
        val COLORS = listOf(
            "Putih" to Color.WHITE,
            "Kuning" to Color.rgb(255, 221, 0),
            "Hijau" to Color.rgb(57, 255, 20),
            "Biru muda" to Color.rgb(0, 229, 255),
            "Merah" to Color.rgb(255, 59, 48),
            "Oranye" to Color.rgb(255, 149, 0),
            "Merah muda" to Color.rgb(255, 55, 160),
            "Ungu" to Color.rgb(150, 80, 255),
            "Biru" to Color.rgb(30, 110, 255),
        )
        val EFFECTS = listOf(
            "Garis tepi + bayangan", "Garis tepi", "Kotak hitam",
            "Kotak berwarna", "Garis tepi berwarna", "Cahaya (glow)",
        )
        val SIZES = listOf("Kecil" to 0.8f, "Sedang" to 1f, "Besar" to 1.25f, "Sangat besar" to 1.5f)
        val POSITIONS = listOf("Bawah", "Tengah", "Atas", "Bebas")
        const val SUBTITLE = "sub"
        /** Gaya teks wajib (dan teks konteks). */
        const val HEADER = "head"

        fun load(context: Context, prefix: String = SUBTITLE): SubtitleStyle {
            val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val header = prefix == HEADER
            return SubtitleStyle(
                p.getInt("${prefix}_font", 0).coerceIn(FONTS.indices),
                p.getInt("${prefix}_color", 0).coerceIn(COLORS.indices),
                p.getInt("${prefix}_effect", if (header) EFFECT_BOX else 0).coerceIn(EFFECTS.indices),
                p.getInt("${prefix}_size", DEFAULT_SIZE).coerceIn(SIZES.indices),
                p.getInt("${prefix}_position", if (header) 2 else 0).coerceIn(POSITIONS.indices),
                p.getFloat("${prefix}_x", 0.5f),
                p.getFloat("${prefix}_y", if (header) 0.15f else 0.8f),
            )
        }
    }
}
