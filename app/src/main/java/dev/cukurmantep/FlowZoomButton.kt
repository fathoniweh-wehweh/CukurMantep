package dev.cukurmantep

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint

/** Tombol zoom di kepala penanda alur; bentuknya senada dengan kotak transisi video. */
object FlowZoomButton {
    /** Setengah lebar kotak, dalam dp. */
    const val HALF = 11f

    /**
     * Titik tengah tombol: sesudah judul. Bila penandanya sempit, tombol menempel di tepi kanan
     * atau tepi kiri penanda supaya tetap bisa diketuk.
     */
    fun center(left: Float, right: Float, title: Float, density: Float): Float {
        val half = HALF * density
        val after = left + 9 * density + title + half
        return maxOf(minOf(after, right - half - 3 * density), left + half + density)
    }

    /** [zoomed] = sedang diperbesar ke penanda ini, jadi ketukan berikutnya mengembalikan. */
    fun draw(canvas: Canvas, paint: Paint, x: Float, y: Float, zoomed: Boolean, density: Float) {
        val half = HALF * density
        val tall = 9 * density
        paint.style = Paint.Style.FILL
        paint.color = Color.parseColor(if (zoomed) "#D910CBB8" else "#C0FFFFFF")
        canvas.drawRoundRect(x - half, y - tall, x + half, y + tall, 6 * density, 6 * density, paint)
        // Kaca pembesar: + untuk memperbesar, - untuk kembali.
        paint.color = Color.parseColor("#0B1218")
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.6f * density
        val cx = x - 1.5f * density
        val cy = y - 1.5f * density
        val r = 4.5f * density
        canvas.drawCircle(cx, cy, r, paint)
        canvas.drawLine(cx + 3.2f * density, cy + 3.2f * density, cx + 7 * density, cy + 7 * density, paint)
        canvas.drawLine(cx - 2.3f * density, cy, cx + 2.3f * density, cy, paint)
        if (!zoomed) canvas.drawLine(cx, cy - 2.3f * density, cx, cy + 2.3f * density, paint)
        paint.style = Paint.Style.FILL
    }
}
