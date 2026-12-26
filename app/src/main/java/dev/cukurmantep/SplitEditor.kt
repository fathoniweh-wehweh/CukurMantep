package dev.cukurmantep

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import dev.cukurmantep.plan.EditParts
import dev.cukurmantep.plan.SplitLayout
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Atur potongan layar bagi di pratinjau: ketuk = pilih, geser = posisi, cubit atau tarik sudut = skala. */
class SplitEditor(
    context: Context,
    private val screen: VideoPreview,
    private val picked: (Int) -> Unit,
    private val moving: (Int, EditParts.Look) -> Unit,
    private val done: (Int, EditParts.Look) -> Unit,
) : View(context) {
    private var part: EditParts.Part? = null
    private var cell = 0
    private var look = EditParts.Look()
    private var touching = false
    private var sizing = false
    private var changed = false
    private var lastX = 0f
    private var lastY = 0f
    private var startSpread = 0f
    private var startScale = 100
    private var moveX = 0f
    private var moveY = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density

    fun show(next: EditParts.Part, selected: Int) {
        part = next
        cell = selected.coerceIn(0, next.cells.size)
        if (!touching) look = if (cell == 0) next.look else next.cells[cell - 1].look
        invalidate()
    }

    private fun rects(): List<android.graphics.RectF> {
        val p = part ?: return emptyList()
        val left = screen.centerX - screen.frameWidth / 2f
        val top = screen.centerY - screen.frameHeight / 2f
        return SplitLayout.boxes(p.cells.size + 1, p.layout).map {
            android.graphics.RectF(
                left + it.x * screen.frameWidth, top + it.y * screen.frameHeight,
                left + (it.x + it.w) * screen.frameWidth, top + (it.y + it.h) * screen.frameHeight,
            )
        }
    }

    override fun onDraw(canvas: Canvas) {
        val box = rects().getOrNull(cell) ?: return
        paint.color = 0xFF10CBB8.toInt()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3 * d
        canvas.drawRect(box, paint)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(box.right - 10 * d, box.bottom - 10 * d, 9 * d, paint)
    }

    private fun spread(e: MotionEvent) = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)).coerceAtLeast(1f)

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val hit = rects().indexOfFirst { it.contains(event.x, event.y) }
                val p = part
                if (hit < 0 || p == null) return false
                parent.requestDisallowInterceptTouchEvent(true)
                cell = hit
                look = if (hit == 0) p.look else p.cells[hit - 1].look
                val box = rects()[hit]
                sizing = hypot(event.x - (box.right - 10 * d), event.y - (box.bottom - 10 * d)) < 28 * d
                touching = true
                changed = false
                moveX = look.moveX.toFloat()
                moveY = look.moveY.toFloat()
                startScale = look.scaleX
                startSpread = hypot(event.x - box.centerX(), event.y - box.centerY()).coerceAtLeast(1f)
                picked(hit)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                sizing = false
                startSpread = spread(event)
                startScale = look.scaleX
            }
            MotionEvent.ACTION_MOVE -> {
                val box = rects().getOrNull(cell) ?: return true
                fun scaled(ratio: Float) = (startScale * ratio).roundToInt().coerceIn(100, 400)
                val next = if (event.pointerCount > 1) {
                    val s = scaled(spread(event) / startSpread)
                    look.copy(scaleX = s, scaleY = s)
                } else if (sizing) {
                    val s = scaled(hypot(event.x - box.centerX(), event.y - box.centerY()) / startSpread)
                    look.copy(scaleX = s, scaleY = s)
                } else {
                    moveX = (moveX + (event.x - lastX) * 200 / box.width().coerceAtLeast(1f)).coerceIn(-100f, 100f)
                    moveY = (moveY + (event.y - lastY) * 200 / box.height().coerceAtLeast(1f)).coerceIn(-100f, 100f)
                    look.copy(moveX = moveX.roundToInt(), moveY = moveY.roundToInt())
                }
                if (next != look) {
                    look = next
                    changed = true
                    moving(cell, next)
                }
            }
            // Satu jari diangkat: sisa jari tidak boleh membuat posisi melompat.
            MotionEvent.ACTION_POINTER_UP -> {
                val rest = if (event.actionIndex == 0) 1 else 0
                lastX = event.getX(rest)
                lastY = event.getY(rest)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                touching = false
                if (changed) done(cell, look)
            }
        }
        lastX = event.x
        lastY = event.y
        return true
    }
}
