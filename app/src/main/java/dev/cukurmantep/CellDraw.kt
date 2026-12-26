package dev.cukurmantep

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import dev.cukurmantep.plan.EditParts

/*
 * Isi satu petak layar bagi. Skala 100 = pas menutup petak, di bawah itu mengecil (sisanya hitam).
 * Geser dalam persen ukuran petak. Potong tepi mengikuti tampilan. Isi tidak pernah keluar petak.
 */

/** Lebar dan tinggi isi berasio [ratio] pada skala 100. */
fun cover(ratio: Float, cellW: Float, cellH: Float): Pair<Float, Float> =
    if (ratio > cellW / cellH) cellH * ratio to cellH else cellW to cellW / ratio

/** Pratinjau: atur [view] di dalam induk seukuran petak (induk memotong yang meluber). */
fun placeInCell(view: View, cellW: Int, cellH: Int, source: Float, look: EditParts.Look) {
    val turned = look.rotation % 180 != 0
    val (w, h) = cover(if (turned) 1f / source else source, cellW.toFloat(), cellH.toFloat())
    val vw = w.toInt()
    val vh = h.toInt()
    val tw = if (turned) vh else vw
    val th = if (turned) vw else vh
    val lp = view.layoutParams as FrameLayout.LayoutParams
    if (lp.width != tw || lp.height != th || lp.gravity != Gravity.CENTER) {
        view.layoutParams = FrameLayout.LayoutParams(tw, th, Gravity.CENTER)
    }
    view.scaleX = (if (look.flip) -1f else 1f) * (if (turned) look.scaleY else look.scaleX) / 100f
    view.scaleY = (if (turned) look.scaleX else look.scaleY) / 100f
    view.rotation = (look.rotation + look.angle).toFloat()
    view.translationX = look.moveX / 100f * cellW
    view.translationY = look.moveY / 100f * cellH
    val sides = intArrayOf(look.cropLeft, look.cropTop, look.cropRight, look.cropBottom)
    val own = IntArray(4) { sides[(it + look.rotation / 90) % 4] }
    if (look.flip) own[0] = own[2].also { own[2] = own[0] }
    view.clipBounds = android.graphics.Rect(
        tw * own[0] / 100, th * own[1] / 100, tw - tw * own[2] / 100, th - th * own[3] / 100,
    )
}

/** Render dan gambar: hasilnya sama dengan [placeInCell]. */
fun drawInCell(canvas: Canvas, bitmap: Bitmap, cell: RectF, look: EditParts.Look, paint: Paint) {
    val turned = look.rotation % 180 != 0
    val ratio = bitmap.width.toFloat() / bitmap.height
    val (w, h) = cover(if (turned) 1f / ratio else ratio, cell.width(), cell.height())
    val halfW = w * look.scaleX / 200f
    val halfH = h * look.scaleY / 200f
    canvas.save()
    canvas.clipRect(cell)
    canvas.translate(cell.centerX() + look.moveX / 100f * cell.width(), cell.centerY() + look.moveY / 100f * cell.height())
    canvas.rotate(look.angle.toFloat())
    canvas.clipRect(
        -halfW + 2 * halfW * look.cropLeft / 100f, -halfH + 2 * halfH * look.cropTop / 100f,
        halfW - 2 * halfW * look.cropRight / 100f, halfH - 2 * halfH * look.cropBottom / 100f,
    )
    canvas.rotate(look.rotation.toFloat())
    if (look.flip) canvas.scale(-1f, 1f)
    val dw = if (turned) halfH else halfW
    val dh = if (turned) halfW else halfH
    canvas.drawBitmap(bitmap, null, RectF(-dw, -dh, dw, dh), paint)
    canvas.restore()
}
