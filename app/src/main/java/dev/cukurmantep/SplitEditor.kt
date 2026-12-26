package dev.cukurmantep

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import dev.cukurmantep.plan.EditParts
import dev.cukurmantep.plan.SplitLayout
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Bingkai sentuh per petak layar bagi: geser isi = pindah, sudut / cubit = skala, batang sisi = potong tepi,
 * bulatan atas = putar. Petaknya tetap; pegangan yang keluar layar ditahan di tepi layar.
 */
class SplitEditor(
    context: Context,
    private val screen: VideoPreview,
    private val picked: (Int) -> Unit,
    private val moving: (Int, EditParts.Look) -> Unit,
    private val done: (Int, EditParts.Look) -> Unit,
) : View(context) {
    private var boxes = emptyList<SplitLayout.Box>()
    private var looks = emptyList<EditParts.Look>()
    private var ratios = emptyList<Float>()
    private var cell = 0
    private var look = EditParts.Look()
    private var start = EditParts.Look()
    private var mode = NONE
    private var changed = false
    private var downX = 0f
    private var downY = 0f
    private var startReach = 1f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density

    fun show(boxes: List<SplitLayout.Box>, looks: List<EditParts.Look>, ratios: List<Float>, selected: Int) {
        this.boxes = boxes
        this.looks = looks
        this.ratios = ratios
        cell = selected.coerceIn(0, maxOf(0, looks.lastIndex))
        if (mode == NONE) look = looks.getOrNull(cell) ?: EditParts.Look()
        invalidate()
    }

    private fun rect(i: Int): RectF? {
        val b = boxes.getOrNull(i) ?: return null
        val left = screen.centerX - screen.frameWidth / 2f
        val top = screen.centerY - screen.frameHeight / 2f
        return RectF(
            left + b.x * screen.frameWidth, top + b.y * screen.frameHeight,
            left + (b.x + b.w) * screen.frameWidth, top + (b.y + b.h) * screen.frameHeight,
        )
    }

    /** Setengah lebar dan tinggi isi (sebelum dipotong) dan titik tengahnya. */
    private fun content(box: RectF): Pair<PointF, PointF> {
        val source = ratios.getOrElse(cell) { 16f / 9 }
        val (w, h) = cover(if (look.rotation % 180 != 0) 1f / source else source, box.width(), box.height())
        return PointF(w * look.scaleX / 200f, h * look.scaleY / 200f) to
            PointF(box.centerX() + look.moveX / 100f * box.width(), box.centerY() + look.moveY / 100f * box.height())
    }

    private fun edges(half: PointF) = floatArrayOf(
        -half.x + 2 * half.x * look.cropLeft / 100f, -half.y + 2 * half.y * look.cropTop / 100f,
        half.x - 2 * half.x * look.cropRight / 100f, half.y - 2 * half.y * look.cropBottom / 100f,
    )

    /** Titik isi (sumbu isi) ke layar, ditahan di dalam layar supaya selalu bisa disentuh. */
    private fun point(center: PointF, x: Float, y: Float): PointF {
        val a = Math.toRadians(look.angle.toDouble())
        val margin = 12 * d
        return PointF(
            (center.x + x * cos(a) - y * sin(a)).toFloat().coerceIn(margin, maxOf(margin, width - margin)),
            (center.y + x * sin(a) + y * cos(a)).toFloat().coerceIn(margin, maxOf(margin, height - margin)),
        )
    }

    /** Urutan: 4 sudut (searah jarum jam dari kiri atas), sisi kiri, atas, kanan, bawah, lalu putar. */
    private fun handles(box: RectF): List<PointF> {
        val (half, c) = content(box)
        val (l, t, r, b) = edges(half)
        val x = (l + r) / 2
        val y = (t + b) / 2
        return listOf(
            point(c, l, t), point(c, r, t), point(c, r, b), point(c, l, b),
            point(c, l, y), point(c, x, t), point(c, r, y), point(c, x, b),
            point(c, x, t - 28 * d),
        )
    }

    override fun onDraw(canvas: Canvas) {
        val box = rect(cell) ?: return
        val points = handles(box)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = d
        paint.color = 0xFFFBC02D.toInt()
        canvas.drawRect(box, paint)
        paint.strokeWidth = 2 * d
        paint.color = 0xFF10CBB8.toInt()
        for (i in 0..3) {
            val a = points[i]
            val b = points[(i + 1) % 4]
            canvas.drawLine(a.x, a.y, b.x, b.y, paint)
        }
        canvas.drawLine(points[5].x, points[5].y, points[8].x, points[8].y, paint)
        paint.style = Paint.Style.FILL
        for (i in 0..3) canvas.drawCircle(points[i].x, points[i].y, 7 * d, paint)
        canvas.drawCircle(points[8].x, points[8].y, 9 * d, paint)
        paint.color = 0xFFFFFFFF.toInt()
        for (i in 4..7) canvas.drawCircle(points[i].x, points[i].y, 6 * d, paint)
    }

    private fun spread(e: MotionEvent) = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)).coerceAtLeast(1f)

    private fun scaled(ratio: Float): EditParts.Look {
        // Perbandingan lebar dan tinggi dipertahankan.
        val x = (start.scaleX * ratio).roundToInt().coerceIn(20, 400)
        val y = (start.scaleY * x.toFloat() / start.scaleX.coerceAtLeast(1)).roundToInt().coerceIn(20, 400)
        return look.copy(scaleX = x, scaleY = y)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val box = rect(cell) ?: return false
                val points = handles(box)
                val near = points.indices.minByOrNull { hypot(event.x - points[it].x, event.y - points[it].y) }
                    ?.takeIf { hypot(event.x - points[it].x, event.y - points[it].y) < 24 * d }
                if (near == null) {
                    val hit = boxes.indices.firstOrNull { rect(it)?.contains(event.x, event.y) == true } ?: return false
                    cell = hit
                    look = looks[hit]
                }
                mode = when (near) {
                    null -> MOVE
                    in 0..3 -> SIZE
                    4 -> LEFT
                    5 -> TOP
                    6 -> RIGHT
                    7 -> BOTTOM
                    else -> TURN
                }
                parent.requestDisallowInterceptTouchEvent(true)
                changed = false
                start = look
                downX = event.x
                downY = event.y
                val center = content(rect(cell) ?: return false).second
                startReach = hypot(event.x - center.x, event.y - center.y).coerceAtLeast(1f)
                picked(cell)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                mode = PINCH
                start = look
                startReach = spread(event)
            }
            MotionEvent.ACTION_MOVE -> {
                val box = rect(cell) ?: return true
                val (half, center) = content(box)
                val a = -Math.toRadians(look.angle.toDouble())
                val dx = event.x - center.x
                val dy = event.y - center.y
                val x = (dx * cos(a) - dy * sin(a)).toFloat()
                val y = (dx * sin(a) + dy * cos(a)).toFloat()
                fun percent(v: Float) = (v * 100).roundToInt().coerceIn(0, 45)
                val next = when (mode) {
                    MOVE -> look.copy(
                        moveX = (start.moveX + (event.x - downX) * 100 / box.width()).roundToInt().coerceIn(-200, 200),
                        moveY = (start.moveY + (event.y - downY) * 100 / box.height()).roundToInt().coerceIn(-200, 200),
                    )
                    SIZE -> scaled(hypot(dx, dy) / startReach)
                    PINCH -> if (event.pointerCount > 1) scaled(spread(event) / startReach) else look
                    TURN -> {
                        var angle = ((Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).roundToInt() + 90 + 540) % 360) - 180
                        // Menempel ke tegak lurus bila sudah dekat.
                        for (snap in intArrayOf(-180, -90, 0, 90, 180)) if (abs(angle - snap) <= 3) angle = snap
                        look.copy(angle = angle)
                    }
                    LEFT -> look.copy(cropLeft = percent((x + half.x) / (2 * half.x)))
                    RIGHT -> look.copy(cropRight = percent((half.x - x) / (2 * half.x)))
                    TOP -> look.copy(cropTop = percent((y + half.y) / (2 * half.y)))
                    BOTTOM -> look.copy(cropBottom = percent((half.y - y) / (2 * half.y)))
                    else -> look
                }
                if (next != look) {
                    look = next
                    changed = true
                    moving(cell, next)
                    invalidate()
                }
            }
            // Sesudah mencubit, jari yang tersisa tidak menggeser apa pun.
            MotionEvent.ACTION_POINTER_UP -> if (mode == PINCH) mode = WAIT
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                mode = NONE
                if (changed) done(cell, look)
            }
        }
        return true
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
        const val WAIT = 9
    }
}
