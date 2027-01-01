package dev.cukurmantep

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import dev.cukurmantep.plan.EditParts
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Bingkai sentuh di atas pratinjau: geser isi = pindah, sudut = ukuran, batang sisi = potong tepi,
 * bulatan di atas = putar.
 */
class FrameEditor(context: Context, private val screen: VideoPreview, private val done: (EditParts.Look) -> Unit) :
    View(context) {
    var look = EditParts.Look()
        set(value) {
            if (mode == NONE) field = value
            invalidate()
        }

    /** Kotak klip trek tambahan di dalam bingkai video (tanpa putaran miring); null = Video 1. */
    var box: android.graphics.RectF? = null
        set(value) {
            if (mode == NONE) field = value?.let { android.graphics.RectF(it) }
            invalidate()
        }
    /** Skala terkecil dan terbesar (persen) untuk klip trek tambahan, lebar dan tinggi terkunci. */
    var limits = 20..400
    /** Perubahan klip trek tambahan, selama diseret dan sesudah jari diangkat. */
    var onBox: (EditParts.Look) -> Unit = {}
    /** Ketukan di video tambahan lain diteruskan supaya klip itu terpilih. */
    var other: (Float, Float) -> Boolean = { _, _ -> false }
    val dragging get() = mode != NONE

    private var mode = NONE
    private var startLook = EditParts.Look()
    private var spread = 0f
    private var spreadScale = 100
    private var lastX = 0f
    private var lastY = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density

    private val zoom get() = screen.frameWidth / screen.stageWidth.toFloat().coerceAtLeast(1f)
    private val baseWidth get() = box?.let { it.width() * zoom } ?: screen.shownWidth.toFloat()
    private val baseHeight get() = box?.let { it.height() * zoom } ?: screen.shownHeight.toFloat()
    private val cx get() = screen.centerX + (box?.let { it.centerX() * zoom - screen.frameWidth / 2f } ?: 0f) +
        look.moveX / 100f * screen.frameWidth
    private val cy get() = screen.centerY + (box?.let { it.centerY() * zoom - screen.frameHeight / 2f } ?: 0f) +
        look.moveY / 100f * screen.frameHeight
    private val halfW get() = baseWidth * look.scaleX / 200f
    private val halfH get() = baseHeight * look.scaleY / 200f

    /** Tepi yang terlihat (sesudah dipotong), relatif terhadap tengah video. */
    private fun edges() = floatArrayOf(
        -halfW + 2 * halfW * look.cropLeft / 100f, -halfH + 2 * halfH * look.cropTop / 100f,
        halfW - 2 * halfW * look.cropRight / 100f, halfH - 2 * halfH * look.cropBottom / 100f,
    )

    override fun onDraw(canvas: Canvas) {
        val (l, t, r, b) = edges()
        canvas.translate(cx, cy)
        canvas.rotate(look.angle.toFloat())
        paint.color = 0xFF10CBB8.toInt()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2 * d
        canvas.drawRect(l, t, r, b, paint)
        canvas.drawLine((l + r) / 2, t, (l + r) / 2, t - 28 * d, paint)
        paint.style = Paint.Style.FILL
        canvas.drawCircle((l + r) / 2, t - 28 * d, 9 * d, paint)
        for (x in floatArrayOf(l, r)) for (y in floatArrayOf(t, b)) canvas.drawCircle(x, y, 7 * d, paint)
        paint.color = 0xFFFFFFFF.toInt()
        for (x in floatArrayOf(l, r)) canvas.drawRect(x - 3 * d, (t + b) / 2 - 16 * d, x + 3 * d, (t + b) / 2 + 16 * d, paint)
        for (y in floatArrayOf(t, b)) canvas.drawRect((l + r) / 2 - 16 * d, y - 3 * d, (l + r) / 2 + 16 * d, y + 3 * d, paint)
    }

    /** Posisi sentuhan dalam sumbu video (putaran dibatalkan). */
    private fun local(x: Float, y: Float): Pair<Float, Float> {
        val a = -Math.toRadians(look.angle.toDouble())
        val dx = x - cx
        val dy = y - cy
        return (dx * cos(a) - dy * sin(a)).toFloat() to (dx * sin(a) + dy * cos(a)).toFloat()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val (x, y) = local(event.x, event.y)
        // Cubit dua jari mengubah ukuran klip trek tambahan.
        if (box != null && event.pointerCount >= 2) {
            val apart = hypot(event.getX(1) - event.getX(0), event.getY(1) - event.getY(0)).coerceAtLeast(1f)
            if (mode != PINCH) {
                mode = PINCH
                spread = apart
                spreadScale = look.scaleX
            } else if (event.actionMasked == MotionEvent.ACTION_MOVE) {
                val scale = (spreadScale * apart / spread).roundToInt().coerceIn(limits.first, limits.last)
                change(look.copy(scaleX = scale, scaleY = scale))
            }
            return true
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // Jari di video tambahan: biarkan lewat, video itu yang digeser.
                val outside = edges().let { (l, t, r, b) -> x < l || x > r || y < t || y > b }
                if (box == null) {
                    if (screen.layerAt(event.x, event.y)) return false
                } else if (outside && other(event.x, event.y)) return false
                startLook = look
                parent.requestDisallowInterceptTouchEvent(true)
                val (l, t, r, b) = edges()
                val near = 24 * d
                val midX = (l + r) / 2
                val midY = (t + b) / 2
                mode = when {
                    hypot(x - midX, y - (t - 28 * d)) < near -> TURN
                    (abs(x - l) < near || abs(x - r) < near) && (abs(y - t) < near || abs(y - b) < near) -> SIZE
                    abs(x - l) < near && abs(y - midY) < near -> LEFT
                    abs(x - r) < near && abs(y - midY) < near -> RIGHT
                    abs(y - t) < near && abs(x - midX) < near -> TOP
                    abs(y - b) < near && abs(x - midX) < near -> BOTTOM
                    else -> MOVE
                }
            }
            MotionEvent.ACTION_MOVE -> {
                val w = (2 * halfW).coerceAtLeast(1f)
                val h = (2 * halfH).coerceAtLeast(1f)
                fun percent(v: Float) = (v * 100).roundToInt().coerceIn(0, 45)
                val next = when (mode) {
                    MOVE -> look.copy(
                        moveX = (look.moveX + (event.x - lastX) * 100 / screen.frameWidth.coerceAtLeast(1)).roundToInt().coerceIn(-100, 100),
                        moveY = (look.moveY + (event.y - lastY) * 100 / screen.frameHeight.coerceAtLeast(1)).roundToInt().coerceIn(-100, 100),
                    )
                    SIZE -> {
                        val sx = abs(x) * 200 / baseWidth.coerceAtLeast(1f)
                        val sy = abs(y) * 200 / baseHeight.coerceAtLeast(1f)
                        if (box == null) look.copy(
                            scaleX = sx.roundToInt().coerceIn(20, 400),
                            scaleY = sy.roundToInt().coerceIn(20, 400),
                        ) else maxOf(sx, sy).roundToInt().coerceIn(limits.first, limits.last)
                            .let { look.copy(scaleX = it, scaleY = it) }
                    }
                    TURN -> {
                        val degrees = Math.toDegrees(atan2((event.y - cy).toDouble(), (event.x - cx).toDouble())) + 90
                        look.copy(angle = ((degrees.roundToInt() + 540) % 360) - 180)
                    }
                    LEFT -> look.copy(cropLeft = percent((x + halfW) / w))
                    RIGHT -> look.copy(cropRight = percent((halfW - x) / w))
                    TOP -> look.copy(cropTop = percent((y + halfH) / h))
                    BOTTOM -> look.copy(cropBottom = percent((halfH - y) / h))
                    else -> look
                }
                // Gerakan yang terlalu kecil ditumpuk dulu supaya tidak hilang saat dibulatkan.
                if (next == look) return true
                change(next)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                mode = NONE
                if (box == null) done(look) else if (look != startLook) onBox(look)
            }
        }
        lastX = event.x
        lastY = event.y
        return true
    }

    private fun change(next: EditParts.Look) {
        val keep = mode
        mode = NONE
        look = next
        mode = keep
        if (box == null) screen.shape(next) else onBox(next)
    }

    private companion object {
        const val NONE = 0
        const val MOVE = 1
        const val SIZE = 2
        const val TURN = 3
        const val LEFT = 4
        const val TOP = 5
        const val RIGHT = 6
        const val BOTTOM = 7
        const val PINCH = 8
    }
}
