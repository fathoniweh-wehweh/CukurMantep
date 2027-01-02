package dev.cukurmantep

import android.content.Context
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.view.Gravity
import android.view.TextureView
import android.widget.FrameLayout
import dev.cukurmantep.plan.CameraMotion
import dev.cukurmantep.plan.EditParts
import dev.cukurmantep.plan.FramePlace
import dev.cukurmantep.plan.SplitLayout

/**
 * Cetakan gambar satu trek video di pratinjau: permukaan pemutar, petak layar bagi, dan semua
 * pengaturan tampilnya. Tiap trek memakai salinannya sendiri.
 */
class VideoLayer(context: Context) : FrameLayout(context) {
    val texture = TextureView(context)
    val cells = SplitPreview(context)
    /** Membatasi video ke kotaknya saat layar bagi. */
    private val host = FrameLayout(context)

    /** Dipanggil bila ukuran atau letak harus dihitung ulang. */
    var onChanged: () -> Unit = {}

    init {
        host.addView(texture, LayoutParams(-1, -1, Gravity.CENTER))
        addView(host, LayoutParams(-1, -1))
        addView(cells, LayoutParams(-1, -1))
    }

    /** Lebar/tinggi video asli; 0 sebelum diketahui. */
    var videoRatio = 0f
        set(value) {
            field = value
            onChanged()
        }

    var rotationStep = 0
        private set
    var flipped = false
        private set
    private var form = EditParts.Look()
    private var styleKind = 0

    /** Trek dinyalakan di editor. */
    var shown = true
        set(value) {
            field = value
            showAlpha()
        }

    /** Posisi putar ada di celah: gambar trek ini disembunyikan. */
    var blank = false
        set(value) {
            if (field == value) return
            field = value
            showAlpha()
        }

    private fun showAlpha() {
        texture.alpha = if (shown && !blank) 1f else 0f
        cells.alpha = texture.alpha
    }

    /** Terisi bila bagian yang tampil memakai layar bagi: kotak potongan 1. */
    var split: SplitLayout.Box? = null
        set(value) {
            if (field != value) {
                field = value
                onChanged()
            }
        }

    /** Ukuran, sudut, posisi, dan potong tepi bagian yang sedang tampil. */
    fun shape(next: EditParts.Look) {
        form = next
        onChanged()
    }

    fun look(rotation: Int, flip: Boolean, colors: ColorMatrix?, style: Int = 0) {
        styleKind = style
        val turned = rotation != rotationStep || flip != flipped
        rotationStep = rotation
        flipped = flip
        texture.setLayerPaint(colors?.let { Paint().apply { colorFilter = ColorMatrixColorFilter(it) } })
        if (turned) onChanged()
        StyleFx.preview(texture, styleKind)
    }

    /** Ukuran tampilan berubah: shader nuansa disesuaikan. */
    fun refreshStyle() = StyleFx.preview(texture, styleKind)

    /** Pratinjau animasi kamera; hanya video yang bergerak. */
    fun motion(pose: CameraMotion.Pose, stageWidth: Int, stageHeight: Int) {
        if (split != null) return
        host.scaleX = pose.scale
        host.scaleY = pose.scale
        host.translationX = pose.x * stageWidth
        host.translationY = pose.y * stageHeight
    }

    /** Transisi klip di trek ini saja; dipakai bila trek di bawahnya ikut tampil. 0/0f = normal. */
    fun transition(type: Int, amount: Float) {
        alpha = if (type == 1) 1f - amount else 1f
        foreground = if (type == 2 && amount > 0f) {
            android.graphics.drawable.ColorDrawable(((amount * 255).toInt() shl 24) or 0xFFFFFF)
        } else null
        val zoom = if (type == 3) 1f + amount else 1f
        scaleX = zoom
        scaleY = zoom
        translationX = if (type == 4) width * amount else 0f
    }

    /**
     * Letakkan video di bingkai [w] x [h]. [crop] = video menutup bingkai, [position] 0..1 letak
     * potongannya. Hasilnya ukuran video yang tampil.
     */
    fun place(w: Int, h: Int, crop: Boolean, position: Float): Pair<Int, Int> {
        val turned = rotationStep % 180 != 0
        // Rasio video setelah diputar, sama dengan urutan saat render.
        val shownRatio = if (turned) 1f / videoRatio else videoRatio
        val box = split
        if (box != null) {
            val left = (box.x * w).toInt()
            val top = (box.y * h).toInt()
            val bw = (((box.x + box.w) * w).toInt() - left).coerceAtLeast(1)
            val bh = (((box.y + box.h) * h).toInt() - top).coerceAtLeast(1)
            host.layoutParams = LayoutParams(bw, bh, Gravity.TOP or Gravity.LEFT)
            host.scaleX = 1f
            host.scaleY = 1f
            host.translationX = left.toFloat()
            host.translationY = top.toFloat()
            val look = form.copy(rotation = rotationStep, flip = flipped)
            placeInCell(texture, bw, bh, videoRatio, look)
            val (cw, ch) = cover(shownRatio, bw.toFloat(), bh.toFloat())
            return cw.toInt() to ch.toInt()
        }
        host.layoutParams = LayoutParams(-1, -1, Gravity.TOP or Gravity.LEFT)
        host.translationX = 0f
        host.translationY = 0f

        // Mode potong: video menutup bingkai; mode lain: video utuh di dalam bingkai.
        val size = FramePlace.size(w, h, videoRatio, rotationStep, crop, position)
        val vw = size.width
        val vh = size.height
        // Tampilan yang diputar 90 derajat diberi ukuran terbalik supaya hasilnya vw x vh.
        texture.layoutParams = LayoutParams(if (turned) vh else vw, if (turned) vw else vh, Gravity.CENTER)
        texture.translationX = size.shift
        texture.scaleX = (if (flipped) -1f else 1f) * (if (turned) form.scaleY else form.scaleX) / 100f
        texture.scaleY = (if (turned) form.scaleX else form.scaleY) / 100f
        texture.rotation = (rotationStep + form.angle).toFloat()
        texture.translationX += form.moveX / 100f * w
        texture.translationY = form.moveY / 100f * h
        // Sisi layar (kiri, atas, kanan, bawah) dipetakan ke sisi tekstur sebelum diputar.
        val sides = intArrayOf(form.cropLeft, form.cropTop, form.cropRight, form.cropBottom)
        val own = IntArray(4) { sides[(it + rotationStep / 90) % 4] }
        if (flipped) own[0] = own[2].also { own[2] = own[0] }
        val tw = if (turned) vh else vw
        val th = if (turned) vw else vh
        texture.clipBounds = android.graphics.Rect(
            tw * own[0] / 100, th * own[1] / 100, tw - tw * own[2] / 100, th - th * own[3] / 100,
        )
        return vw to vh
    }
}
