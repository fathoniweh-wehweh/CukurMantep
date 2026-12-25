package dev.cukurmantep

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import dev.cukurmantep.foto.Box
import dev.cukurmantep.foto.CropMath
import dev.cukurmantep.foto.Grip

/** Satu coretan spidol; titik dan tebal dalam piksel gambar. */
data class Stroke(val path: Path, val color: Int, val width: Float)

/** Satu sumber cahaya; posisi dan jari-jari dalam piksel gambar, kekuatan 0..255. */
data class Light(val x: Float, val y: Float, val radius: Float, val color: Int, val strength: Int)

/** Semua hasil editan. Gambar asli tidak pernah diubah, jadi urungkan cukup ganti keadaan. */
data class PhotoState(val crop: Box, val strokes: List<Stroke> = emptyList(), val lights: List<Light> = emptyList())

/** Menampilkan gambar dan menangani sentuhan sesuai alat yang dipilih. */
class PhotoCanvas(context: Context) : View(context) {

    enum class Tool { CROP, MARKER, LIGHT }

    var onChange: () -> Unit = {}

    var markerColor = Color.parseColor("#E53935")
    /** Tebal spidol, persen dari sisi pendek gambar. */
    var markerSize = 1.5f
    var lightColor = Color.WHITE
    /** Jari-jari cahaya, persen dari sisi panjang gambar. */
    var lightSize = 30
    var lightStrength = 70

    private var image: Bitmap? = null
    private val history = ArrayList<PhotoState>()
    private var pendingCrop: Box? = null
    private var ratio: Float? = null

    private var scale = 1f
    private var offsetX = 0f
    private var offsetY = 0f

    private var drawing: Stroke? = null
    private var placing: Light? = null
    private var grip: Grip? = null
    private var startBox: Box? = null
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f

    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG)

    var tool = Tool.CROP
        set(value) {
            field = value
            pendingCrop = null
            invalidate()
        }

    val hasImage get() = image != null
    val canUndo get() = history.size > 1
    val cropPending get() = pendingCrop != null && pendingCrop != state?.crop
    private val state get() = history.lastOrNull()

    fun setImage(bitmap: Bitmap) {
        image = bitmap
        history.clear()
        history.add(PhotoState(Box(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat())))
        pendingCrop = null
        ratio = null
        invalidate()
        onChange()
    }

    /** Pilih perbandingan potong (lebar/tinggi); null = bebas. */
    fun setRatio(value: Float?) {
        ratio = value
        val bitmap = image ?: return
        pendingCrop = CropMath.centered(bitmap.width.toFloat(), bitmap.height.toFloat(), value)
        invalidate()
        onChange()
    }

    fun applyCrop() {
        val crop = pendingCrop ?: return
        val now = state ?: return
        pendingCrop = null
        if (crop != now.crop) push(now.copy(crop = crop)) else invalidate()
    }

    fun undo() {
        if (!canUndo) return
        history.removeAt(history.lastIndex)
        pendingCrop = null
        invalidate()
        onChange()
    }

    /** Hasil akhir seukuran potongan, untuk disimpan. */
    fun render(): Bitmap? {
        applyCrop()
        val bitmap = image ?: return null
        val now = state ?: return null
        val out = Bitmap.createBitmap(
            maxOf(1, Math.round(now.crop.width)), maxOf(1, Math.round(now.crop.height)), Bitmap.Config.ARGB_8888,
        )
        out.setHasAlpha(bitmap.hasAlpha())
        val canvas = Canvas(out)
        canvas.translate(-now.crop.left, -now.crop.top)
        drawContent(canvas, bitmap, now)
        return out
    }

    private fun push(next: PhotoState) {
        history.add(next)
        if (history.size > MAX_HISTORY) history.removeAt(0)
        invalidate()
        onChange()
    }

    private fun drawContent(canvas: Canvas, bitmap: Bitmap, now: PhotoState) {
        canvas.drawBitmap(bitmap, 0f, 0f, bitmapPaint)
        for (light in now.lights) drawLight(canvas, bitmap, light)
        placing?.let { drawLight(canvas, bitmap, it) }
        for (stroke in now.strokes) drawStroke(canvas, stroke)
        drawing?.let { drawStroke(canvas, it) }
    }

    /** Mode Screen: hanya menerangkan, seperti lampu yang disorotkan ke foto. */
    private fun drawLight(canvas: Canvas, bitmap: Bitmap, light: Light) {
        val rgb = light.color and 0x00FFFFFF
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                light.x, light.y, light.radius,
                intArrayOf((light.strength shl 24) or rgb, ((light.strength / 2) shl 24) or rgb, rgb),
                floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP,
            )
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
        }
        canvas.drawRect(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat(), paint)
    }

    private fun drawStroke(canvas: Canvas, stroke: Stroke) {
        line.style = Paint.Style.STROKE
        line.strokeCap = Paint.Cap.ROUND
        line.strokeJoin = Paint.Join.ROUND
        line.color = stroke.color
        line.strokeWidth = stroke.width
        canvas.drawPath(stroke.path, line)
    }

    override fun onDraw(canvas: Canvas) {
        val bitmap = image ?: return
        val now = state ?: return
        val cropping = tool == Tool.CROP
        // Saat memotong seluruh gambar terlihat; alat lain hanya menampilkan hasil potongan.
        val shown = if (cropping) Box(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat()) else now.crop
        val margin = Ui.dp(context, 16).toFloat()
        scale = maxOf(0.001f, minOf((width - margin * 2) / shown.width, (height - margin * 2) / shown.height))
        offsetX = (width - shown.width * scale) / 2 - shown.left * scale
        offsetY = (height - shown.height * scale) / 2 - shown.top * scale

        canvas.save()
        canvas.translate(offsetX, offsetY)
        canvas.scale(scale, scale)
        canvas.clipRect(shown.left, shown.top, shown.right, shown.bottom)
        drawContent(canvas, bitmap, now)
        canvas.restore()

        if (cropping) drawCrop(canvas, shown, pendingCrop ?: now.crop)
    }

    private fun drawCrop(canvas: Canvas, all: Box, crop: Box) {
        fun sx(x: Float) = x * scale + offsetX
        fun sy(y: Float) = y * scale + offsetY
        val l = sx(crop.left)
        val t = sy(crop.top)
        val r = sx(crop.right)
        val b = sy(crop.bottom)

        line.style = Paint.Style.FILL
        line.color = 0xA0000000.toInt()
        canvas.drawRect(sx(all.left), sy(all.top), sx(all.right), t, line)
        canvas.drawRect(sx(all.left), b, sx(all.right), sy(all.bottom), line)
        canvas.drawRect(sx(all.left), t, l, b, line)
        canvas.drawRect(r, t, sx(all.right), b, line)

        line.style = Paint.Style.STROKE
        line.color = Color.WHITE
        line.strokeWidth = Ui.dp(context, 2).toFloat()
        canvas.drawRect(l, t, r, b, line)

        line.style = Paint.Style.FILL
        val radius = Ui.dp(context, 7).toFloat()
        for (x in listOf(l, (l + r) / 2, r)) {
            for (y in listOf(t, (t + b) / 2, b)) {
                val middleX = x == (l + r) / 2
                val middleY = y == (t + b) / 2
                if (middleX && middleY) continue
                if (ratio != null && (middleX || middleY)) continue
                canvas.drawCircle(x, y, radius, line)
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        val bitmap = image ?: return false
        val now = state ?: return false
        val x = (event.x - offsetX) / scale
        val y = (event.y - offsetY) / scale
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = x
                downY = y
                lastX = x
                lastY = y
                when (tool) {
                    Tool.CROP -> {
                        val box = pendingCrop ?: now.crop
                        startBox = box
                        grip = CropMath.grip(box, x, y, Ui.dp(context, 28) / scale, ratio != null)
                    }
                    Tool.MARKER -> {
                        val c = now.crop
                        if (x !in c.left..c.right || y !in c.top..c.bottom) return false
                        val width = minOf(bitmap.width, bitmap.height) * markerSize / 100f
                        // Garis sangat pendek supaya satu ketukan tetap jadi titik.
                        val path = Path().apply { moveTo(x, y); lineTo(x + 0.1f, y) }
                        drawing = Stroke(path, markerColor, maxOf(1f, width))
                    }
                    Tool.LIGHT -> placing = lightAt(bitmap, x, y)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                when (tool) {
                    Tool.CROP -> {
                        val held = grip ?: return true
                        val start = startBox ?: return true
                        pendingCrop = CropMath.drag(
                            start, held, x - downX, y - downY,
                            bitmap.width.toFloat(), bitmap.height.toFloat(), ratio,
                            minOf(bitmap.width, bitmap.height) * 0.05f,
                        )
                    }
                    Tool.MARKER -> drawing?.let {
                        it.path.quadTo(lastX, lastY, (lastX + x) / 2, (lastY + y) / 2)
                        lastX = x
                        lastY = y
                    }
                    Tool.LIGHT -> placing = lightAt(bitmap, x, y)
                }
            }
            MotionEvent.ACTION_UP -> {
                val stroke = drawing
                val light = placing
                drawing = null
                placing = null
                grip = null
                if (stroke != null) {
                    stroke.path.lineTo(x, y)
                    push(now.copy(strokes = now.strokes + stroke))
                } else if (light != null) {
                    push(now.copy(lights = now.lights + light))
                } else {
                    onChange()
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                drawing = null
                placing = null
                grip = null
            }
        }
        invalidate()
        return true
    }

    private fun lightAt(bitmap: Bitmap, x: Float, y: Float) = Light(
        x, y, maxOf(1f, maxOf(bitmap.width, bitmap.height) * lightSize / 100f),
        lightColor, lightStrength * 255 / 100,
    )

    private companion object {
        const val MAX_HISTORY = 100
    }
}
