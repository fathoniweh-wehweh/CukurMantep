package dev.cukurmantep

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import dev.cukurmantep.plan.CutList
import dev.cukurmantep.plan.Ruler

/**
 * Baris bawah trek Bingkai, sama dengan editor video: tong sampah, urungkan, ulangi, lalu trek video
 * yang isinya hanya garis waktu. Video tidak diedit di sini.
 */
class DeckStrip(context: Context) : View(context) {
    var canUndo = false
        set(value) {
            field = value
            invalidate()
        }
    var canRedo = false
        set(value) {
            field = value
            invalidate()
        }
    var onTrash: () -> Unit = {}
    var onUndo: () -> Unit = {}
    var onRedo: () -> Unit = {}
    /** Posisi di video sumber. */
    var onSeek: (Long) -> Unit = {}

    private var position = 0L
    /** Rentang waktu yang ditampilkan mistar. */
    private var from = 0L
    private var to = 0L

    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val slot get() = 40 * density
    private val label get() = (if (width >= 500 * density) 128 else 120) * density
    private val barLeft get() = label + 8 * density
    private val barRight get() = width - 12 * density

    private fun picture(res: Int) = context.getDrawable(res)!!.mutate()
    private val trash = picture(R.drawable.ed_delete)
    private val undo = picture(R.drawable.ed_undo)
    private val redo = picture(R.drawable.ed_redo)

    private var hot = false

    /** Sorot tong sampah saat sesuatu diseret ke atasnya. */
    fun overTrash(rawX: Float, rawY: Float): Boolean {
        val at = IntArray(2)
        getLocationOnScreen(at)
        val now = rawX >= at[0] && rawX < at[0] + slot * 1.5f && rawY >= at[1] - 8 * density && rawY < at[1] + height + 8 * density
        if (now != hot) {
            hot = now
            invalidate()
        }
        return now
    }

    fun show(start: Long, end: Long, at: Long) {
        from = start
        to = end
        position = at
        invalidate()
    }

    private fun xOf(ms: Long) = barLeft + (ms - from).toFloat() / (to - from).coerceAtLeast(1) * (barRight - barLeft)
    private fun timeAt(x: Float) =
        (from + ((x - barLeft) / (barRight - barLeft).coerceAtLeast(1f) * (to - from)).toLong()).coerceIn(from, to)

    private fun icon(canvas: Canvas, index: Int, picture: android.graphics.drawable.Drawable, tint: String) {
        val x = slot * (index + 0.5f)
        val y = height / 2f
        val half = 11 * density
        picture.setTint(Color.parseColor(tint))
        picture.setBounds((x - half).toInt(), (y - half).toInt(), (x + half).toInt(), (y + half).toInt())
        picture.draw(canvas)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Color.parseColor("#16202A"))
        paint.color = Color.parseColor("#3A4B5C")
        canvas.drawRect(0f, 0f, width.toFloat(), density, paint)
        if (hot) {
            paint.color = Color.parseColor("#C0392B")
            canvas.drawRect(0f, 0f, slot, height.toFloat(), paint)
        }
        icon(canvas, 0, trash, if (hot) "#FFFFFF" else "#FF6B8A")
        icon(canvas, 1, undo, if (canUndo) "#DCE7F2" else "#4A5866")
        icon(canvas, 2, redo, if (canRedo) "#DCE7F2" else "#4A5866")
        if (to <= from) return
        ruler(canvas, 40 * density, height - 3 * density)
        if (position in from..to) {
            paint.color = Color.RED
            val x = xOf(position)
            canvas.drawRect(x - density, 6 * density, x + density, height - 3 * density, paint)
        }
    }

    private fun ruler(canvas: Canvas, top: Float, bottom: Float) {
        val span = (to - from).coerceAtLeast(1)
        val step = Ruler.step(span, barRight - barLeft, 64 * density)
        val small = (step / 5).coerceAtLeast(1)
        paint.color = Color.parseColor("#8A9AAB")
        paint.textSize = 10 * density
        var ms = (from + small - 1) / small * small
        while (ms <= to) {
            val at = xOf(ms)
            val major = ms % step == 0L
            canvas.drawRect(at, top, at + density, top + (if (major) 5 else 3) * density, paint)
            if (major) {
                val text = CutList.time(ms)
                val half = paint.measureText(text) / 2
                canvas.drawText(text, at.coerceIn(barLeft + half, maxOf(barLeft + half, barRight - half)), bottom, paint)
            }
            ms += small
        }
    }

    private var downX = 0f

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val seekable = to > from
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent.requestDisallowInterceptTouchEvent(true)
                downX = event.x
                if (seekable && event.x >= barLeft) onSeek(timeAt(event.x))
            }
            MotionEvent.ACTION_MOVE -> if (seekable && downX >= barLeft) onSeek(timeAt(event.x))
            MotionEvent.ACTION_UP -> if (downX < label) {
                when ((downX / slot).toInt()) {
                    0 -> onTrash()
                    1 -> if (canUndo) onUndo()
                    2 -> if (canRedo) onRedo()
                }
            }
        }
        return true
    }
}
