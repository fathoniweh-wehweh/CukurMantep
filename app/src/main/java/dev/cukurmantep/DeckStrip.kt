package dev.cukurmantep

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import dev.cukurmantep.plan.CutList
import dev.cukurmantep.plan.Ruler
import kotlin.math.abs

/**
 * Baris bawah trek Tata letak, ukurannya sama dengan editor video: tong sampah, urungkan, ulangi,
 * lalu bilah klip dengan mistar waktu. Bilahnya untuk pindah waktu; memotong tetap di langkah Potong.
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
    /** Ujung klip digeser: di sini tidak bisa memotong. */
    var onCutAttempt: () -> Unit = {}

    private var clipStart = 0L
    private var clipEnd = 0L
    private var position = 0L
    private var name = ""
    /** Sisi kiri dan kanan yang ditampilkan di bilah. */
    private var from = 0L
    private var to = 1L

    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val slot get() = 40 * density
    private val label get() = (if (width >= 500 * density) 128 else 120) * density
    private val barLeft get() = label + 8 * density
    private val barRight get() = width - 12 * density

    private fun picture(res: Int) = context.getDrawable(res)!!.mutate()
    private val trash = picture(R.drawable.ik_trash)
    private val undo = picture(R.drawable.ik_undo)
    private val redo = picture(R.drawable.ik_redo)

    /** [whole] = belum ada klip, jadi seluruh video ditampilkan. */
    fun show(name: String, start: Long, end: Long, at: Long, whole: Boolean) {
        this.name = name
        clipStart = start
        clipEnd = end
        position = at
        val pad = if (whole) 0L else maxOf((end - start) / 4, 2000L)
        from = maxOf(0L, start - pad)
        to = maxOf(from + 1, end + pad)
        invalidate()
    }

    private fun xOf(ms: Long) = barLeft + (ms - from).toFloat() / (to - from) * (barRight - barLeft)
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
        icon(canvas, 0, trash, "#FF6B8A")
        icon(canvas, 1, undo, if (canUndo) "#DCE7F2" else "#4A5866")
        icon(canvas, 2, redo, if (canRedo) "#DCE7F2" else "#4A5866")
        if (clipEnd <= clipStart) return
        val bar = 6 * density
        val base = 38 * density
        paint.color = Color.parseColor("#2A3947")
        canvas.drawRect(barLeft, bar + 4 * density, barRight, base - 4 * density, paint)
        val a = xOf(clipStart)
        val b = xOf(clipEnd)
        paint.color = Color.parseColor("#0F6E66")
        canvas.drawRect(a, bar + 4 * density, b, base - 4 * density, paint)
        paint.color = Color.parseColor("#10CBB8")
        canvas.drawRect(a - 4 * density, bar, a + 4 * density, base, paint)
        canvas.drawRect(b - 4 * density, bar, b + 4 * density, base, paint)
        paint.color = Color.WHITE
        paint.textSize = 10 * density
        canvas.drawText("$name \u00b7 ${CutList.time(clipEnd - clipStart)}", a + 10 * density, 26 * density, paint)
        if (position in from..to) {
            paint.color = Color.RED
            val x = xOf(position)
            canvas.drawRect(x - density, bar, x + density, base, paint)
        }
        ruler(canvas, base + 2 * density, height - 3 * density)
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
    private var onHandle = false

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent.requestDisallowInterceptTouchEvent(true)
                downX = event.x
                onHandle = minOf(abs(event.x - xOf(clipStart)), abs(event.x - xOf(clipEnd))) < 12 * density
                if (event.x >= barLeft) onSeek(timeAt(event.x))
            }
            MotionEvent.ACTION_MOVE -> if (downX >= barLeft) onSeek(timeAt(event.x))
            MotionEvent.ACTION_UP -> if (downX < label) {
                when ((downX / slot).toInt()) {
                    0 -> onTrash()
                    1 -> if (canUndo) onUndo()
                    2 -> if (canRedo) onRedo()
                }
            } else if (onHandle && abs(event.x - downX) > 24 * density) onCutAttempt()
        }
        return true
    }
}
