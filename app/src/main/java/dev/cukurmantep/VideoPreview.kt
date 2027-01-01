package dev.cukurmantep

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import android.view.Gravity
import android.view.MotionEvent
import android.view.TextureView
import android.widget.FrameLayout
import android.widget.ImageView
import dev.cukurmantep.plan.EditCanvas
import dev.cukurmantep.plan.Framing
import dev.cukurmantep.plan.AssetLayout
import dev.cukurmantep.plan.HeaderLayout
import dev.cukurmantep.plan.Placement

/** Pilihan bingkai yang tersimpan untuk proyek. */
object FrameSettings {
    private const val KEY_MODE = "frame_mode"
    private const val KEY_POSITION = "frame_position"

    fun mode(context: Context) = ProjectFiles.prefs(context).getInt(KEY_MODE, Framing.ORIGINAL)

    /** 0..100, hanya dipakai pada mode potong. */
    fun position(context: Context) = ProjectFiles.prefs(context).getInt(KEY_POSITION, 50)

    fun save(context: Context, mode: Int, position: Int) {
        ProjectFiles.prefs(context).edit().putInt(KEY_MODE, mode).putInt(KEY_POSITION, position).apply()
    }

    fun clear(context: Context) {
        ProjectFiles.prefs(context).edit().remove(KEY_MODE).remove(KEY_POSITION).apply()
    }
}

/** Video dalam bingkai hasil, dengan gambar dan teks tempelan. Dipakai layar tata letak dan potong. */
class VideoPreview(context: Context) : FrameLayout(context) {
    private companion object {
        const val MIN_VIEW = 0.3f
        const val MAX_VIEW = 4f
    }

    val texture = TextureView(context)
    val extras = LayerPreview(context)
    val cells = SplitPreview(context)
    /** Membatasi video utama ke kotaknya saat layar bagi. */
    private val host = FrameLayout(context)
    private val layer = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_XY }
    private val stage = FrameLayout(context)
    private var placed = Ornaments.load(context)
    private var title = ""
    private var sample = ""
    private var frameW = 0
    private var frameH = 0
    private var canvasBitmap: Bitmap? = null

    /** Benda yang bisa digeser, dengan cara memindahkan dan menyimpannya. */
    private class Spot(
        /** Penanda benda yang tetap sama walau gambarnya dibuat ulang. */
        val key: String,
        val box: Rect, val move: (Float, Float) -> Unit, val save: () -> Unit,
        val zoom: Float = 1f,
        /** null = ukurannya tidak bisa dicubit. */
        val resize: ((Float) -> Unit)? = null,
        val saveZoom: () -> Unit = {},
    )

    private val spots = ArrayList<Spot>()
    private var dragged: Spot? = null
    private var grabX = 0f
    private var grabY = 0f
    private var moved = false
    /** Benda yang diberi kotak pilihan; tetap terpilih setelah jari diangkat. */
    private var selected: String? = null
    private var downX = 0f
    private var downY = 0f
    /** Jarak dua jari saat cubitan mulai; 0 = tidak sedang mencubit. */
    private var pinchFrom = 0f
    private var zoomFrom = 1f
    private var resized = false
    private var pinched = false
    private var guideX = false
    private var guideY = false
    private var subtitle = SubtitleStyle.load(context)
    private var header = SubtitleStyle.load(context, SubtitleStyle.HEADER)

    /** Latar buram di belakang video "utuh": gambar kecil yang dibesarkan, ringan untuk Android 11. */
    private val back = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        visibility = GONE
    }
    private var backPhoto: Pair<String, Bitmap>? = null
    private val backTick = object : Runnable {
        override fun run() {
            drawBackdrop()
            postDelayed(this, 200)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (back.parent == null) stage.addView(back, 0, LayoutParams(-1, -1))
        post(backTick)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(backTick)
        super.onDetachedFromWindow()
    }

    private fun drawBackdrop() {
        val choice = canvasChoice
        val whole = if (choice != null) choice.ratio != 0 && !choice.crop
        else FrameSettings.mode(context) == Framing.FIT
        val kind = if (whole && split == null && texture.alpha > 0f) Backdrop.kind(context) else Backdrop.BLACK
        val picture = when (kind) {
            Backdrop.VIDEO -> if (texture.isAvailable && texture.width > 0) {
                // Sangat kecil, jadi saat dibesarkan terlihat buram.
                texture.getBitmap(32, maxOf(2, 32 * texture.height / texture.width))?.let { small ->
                    val turn = android.graphics.Matrix().apply {
                        postScale(if (flipped) -1f else 1f, 1f)
                        postRotate(rotationStep.toFloat())
                    }
                    Bitmap.createBitmap(small, 0, 0, small.width, small.height, turn, true)
                }
            } else null
            Backdrop.PHOTO -> {
                val path = ProjectFiles.prefs(context).getString("backdrop_photo", null)
                if (path != null && backPhoto?.first != path) backPhoto = Backdrop.photo(context)?.let { path to it }
                backPhoto?.takeIf { it.first == path }?.second
            }
            else -> null
        }
        back.visibility = if (picture != null) VISIBLE else GONE
        if (picture != null) {
            back.setImageBitmap(picture)
            back.setColorFilter(Color.argb(64, 0, 0, 0), android.graphics.PorterDuff.Mode.SRC_ATOP)
        }
    }

    /** Diisi editor: menggantikan pilihan bingkai layar lama. */
    var canvasChoice: EditCanvas.Choice? = null
        set(value) {
            field = value
            fit()
        }
    /** Rasio kanvas "Asli" di editor (ikut video pertama); 0 = ikut video yang tampil. */
    var baseRatio = 0f
        set(value) {
            if (field != value) {
                field = value
                fit()
            }
        }
    private var showImages = true
    private var showText = true
    private var showAnim = true
    /** Lama garis waktu editor; 0 = layar lain, semua tempelan tampil terus. */
    var total = 0L
    private var onScreen = emptyList<Any>()

    /** Trek yang dimatikan di editor tidak ditampilkan. */
    fun visible(video: Boolean, images: Boolean, text: Boolean, anim: Boolean = images) {
        showVideo = video
        texture.alpha = if (video && !blank) 1f else 0f
        cells.alpha = texture.alpha
        if (images == showImages && text == showText && anim == showAnim) return
        showAnim = anim
        showImages = images
        showText = text
        render()
    }

    private var showVideo = true
    /** Posisi putar ada di celah: video utama disembunyikan, latarnya hitam. */
    var blank = false
        set(value) {
            if (field == value) return
            field = value
            texture.alpha = if (showVideo && !value) 1f else 0f
            cells.alpha = texture.alpha
        }

    private var rotationStep = 0
    private var flipped = false

    /** Putar, balik, dan warna bagian yang sedang tampil (hanya pratinjau). */
    private var form = dev.cukurmantep.plan.EditParts.Look()
    private var videoWidthShown = 0
    private var videoHeightShown = 0
    // Ukuran dan titik tengah seperti yang terlihat, sesudah tampilan diperbesar atau dikecilkan.
    val shownWidth get() = (videoWidthShown * viewZoom).toInt()
    val shownHeight get() = (videoHeightShown * viewZoom).toInt()
    val frameWidth get() = (stage.width * viewZoom).toInt()
    val frameHeight get() = (stage.height * viewZoom).toInt()
    val stageWidth get() = stage.width
    val centerX get() = stage.left + stage.width / 2f + panX
    val centerY get() = stage.top + stage.height / 2f + panY

    /** Editor: tampilan bisa dikecilkan, diperbesar, dan digeser. Tidak mengubah hasil render. */
    var zoomable = false
    /** Dipanggil setelah tampilan berubah, supaya bingkai sentuh di atasnya ikut pindah. */
    var onViewChanged: (() -> Unit)? = null
    private var viewZoom = 1f
    private var panX = 0f
    private var panY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var lastSpread = 0f
    private var forwarding = false

    fun zoomView(factor: Float) {
        viewZoom = (viewZoom * factor).coerceIn(MIN_VIEW, MAX_VIEW)
        applyView()
        render()
    }

    fun resetView() {
        viewZoom = 1f
        panX = 0f
        panY = 0f
        applyView()
        render()
    }

    private fun applyView() {
        // Sebagian video selalu tersisa di layar supaya tidak hilang karena digeser.
        val keep = 48 * resources.displayMetrics.density
        val limitX = ((stage.width * viewZoom + width) / 2f - keep).coerceAtLeast(0f)
        val limitY = ((stage.height * viewZoom + height) / 2f - keep).coerceAtLeast(0f)
        panX = panX.coerceIn(-limitX, limitX)
        panY = panY.coerceIn(-limitY, limitY)
        stage.scaleX = viewZoom
        stage.scaleY = viewZoom
        stage.translationX = panX
        stage.translationY = panY
        onViewChanged?.invoke()
    }

    /** Ada video tambahan di titik ini? [x], [y] dalam koordinat tampilan ini. */
    fun layerAt(x: Float, y: Float): Boolean = layerIdAt(x, y) != null

    /** Nomor video tambahan di titik ini; [x], [y] dalam koordinat tampilan ini. */
    fun layerIdAt(x: Float, y: Float): Int? {
        val inverse = android.graphics.Matrix()
        stage.matrix.invert(inverse)
        val point = floatArrayOf(x - stage.left, y - stage.top)
        inverse.mapPoints(point)
        return extras.hit(point[0], point[1])?.id
    }

    /** Area di luar benda: geser dan cubit tampilan. Bila ada benda terpilih, cubitan tetap untuk benda itu. */
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!zoomable) return super.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_DOWN) forwarding = selected != null && onMoved != null
        if (forwarding) {
            // Koordinat layar diubah ke koordinat video.
            val inverse = android.graphics.Matrix()
            stage.matrix.invert(inverse)
            val copy = MotionEvent.obtain(event)
            copy.offsetLocation(-stage.left.toFloat(), -stage.top.toFloat())
            copy.transform(inverse)
            touch(copy)
            copy.recycle()
            return true
        }
        val count = event.pointerCount
        // Jari yang sedang diangkat tidak ikut dihitung.
        val lifted = if (event.actionMasked == MotionEvent.ACTION_POINTER_UP) event.actionIndex else -1
        val fingers = (0 until count).filter { it != lifted }.take(2)
        val x = fingers.map { event.getX(it) }.average().toFloat()
        val y = fingers.map { event.getY(it) }.average().toFloat()
        val apart = if (fingers.size < 2) 0f else kotlin.math.hypot(
            event.getX(fingers[1]) - event.getX(fingers[0]), event.getY(fingers[1]) - event.getY(fingers[0]),
        )
        if (event.actionMasked == MotionEvent.ACTION_MOVE) {
            panX += x - lastX
            panY += y - lastY
            if (apart > 0 && lastSpread > 0) viewZoom = (viewZoom * apart / lastSpread).coerceIn(MIN_VIEW, MAX_VIEW)
            applyView()
        }
        lastX = x
        lastY = y
        lastSpread = apart
        // Garis kotak pilihan mengikuti ukuran tampilan.
        if (event.actionMasked == MotionEvent.ACTION_UP) render()
        return true
    }

    /** Ukuran, sudut, posisi, dan potong tepi bagian yang sedang tampil. */
    fun shape(next: dev.cukurmantep.plan.EditParts.Look) {
        form = next
        fit()
    }

    /** Pratinjau animasi kamera; hanya video yang bergerak, teks dan gambar tetap. */
    fun motion(pose: dev.cukurmantep.plan.CameraMotion.Pose) {
        if (split != null) return
        host.scaleX = pose.scale
        host.scaleY = pose.scale
        host.translationX = pose.x * stage.width
        host.translationY = pose.y * stage.height
    }

    /** Terisi bila bagian yang tampil memakai layar bagi: kotak potongan 1. */
    var split: dev.cukurmantep.plan.SplitLayout.Box? = null
        set(value) {
            if (field != value) {
                field = value
                fit()
            }
        }

    fun look(rotation: Int, flip: Boolean, colors: ColorMatrix?, style: Int = 0) {
        styleKind = style
        val turned = rotation != rotationStep || flip != flipped
        rotationStep = rotation
        flipped = flip
        texture.setLayerPaint(colors?.let { Paint().apply { colorFilter = ColorMatrixColorFilter(it) } })
        if (turned) fit()
        StyleFx.preview(texture, styleKind)
    }

    private var styleKind = 0

    /** Ukuran tampilan berubah: shader nuansa disesuaikan. */
    fun refreshStyle() = StyleFx.preview(texture, styleKind)

    /** Diisi layar tata letak: benda bisa digeser dengan jari, lalu fungsi ini dipanggil. */
    var onMoved: (() -> Unit)? = null

    /** Lebar/tinggi video asli; 0 sebelum diketahui. */
    var videoRatio = 0f
        set(value) {
            field = value
            fit()
        }

    init {
        layer.setOnTouchListener { _, event -> extras.drag(event) || touch(event) }
        setBackgroundColor(Color.DKGRAY)
        stage.setBackgroundColor(Color.BLACK)
        host.addView(texture, LayoutParams(-1, -1, Gravity.CENTER))
        stage.addView(host, LayoutParams(-1, -1))
        stage.addView(cells, LayoutParams(-1, -1))
        stage.addView(extras, LayoutParams(-1, -1))
        stage.addView(layer, LayoutParams(-1, -1))
        addView(stage, LayoutParams(-1, -1, Gravity.CENTER))
        stage.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyView() }
        addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            // Tampilan yang diperbesar tidak boleh menutupi tombol di sekitarnya.
            clipBounds = Rect(0, 0, r - l, b - t)
            if (r - l != or - ol || b - t != ob - ot) post { fit() }
        }
    }

    /** Satu jari memilih dan menggeser; dua jari membesarkan atau mengecilkan benda terpilih. */
    private fun touch(event: MotionEvent): Boolean {
        if (onMoved == null || frameW <= 0) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // Yang digambar terakhir ada di paling atas.
                val spot = spots.lastOrNull { it.box.contains(event.x.toInt(), event.y.toInt()) }
                // Ketukan di luar benda tetap diambil selama ada pilihan, supaya cubitan di mana saja jalan.
                if (spot == null && selected == null) return false
                parent?.requestDisallowInterceptTouchEvent(true)
                dragged = spot
                moved = false
                resized = false
                pinched = false
                pinchFrom = 0f
                downX = event.x
                downY = event.y
                if (spot != null) {
                    selected = spot.key
                    grabX = event.x - spot.box.exactCenterX()
                    grabY = event.y - spot.box.exactCenterY()
                    render()
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount != 2) return true
                val spot = dragged ?: spots.lastOrNull { it.key == selected } ?: return true
                if (spot.resize == null) return true
                dragged = spot
                pinched = true
                pinchFrom = spread(event).coerceAtLeast(1f)
                // Ukuran terbaru, bukan yang tercatat saat jari pertama menyentuh.
                zoomFrom = spots.lastOrNull { it.key == spot.key }?.zoom ?: spot.zoom
                guideX = false
                guideY = false
            }
            MotionEvent.ACTION_POINTER_UP -> pinchFrom = 0f
            MotionEvent.ACTION_MOVE -> {
                val spot = dragged ?: return true
                if (pinched) {
                    // Sisa jari setelah cubitan tidak menggeser, supaya benda tidak melompat.
                    if (pinchFrom <= 0 || event.pointerCount < 2) return true
                    spot.resize?.invoke(AssetLayout.pinch(zoomFrom, spread(event) / pinchFrom))
                    resized = true
                } else {
                    val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
                    if (!moved && kotlin.math.hypot(event.x - downX, event.y - downY) < slop) return true
                    moved = true
                    val x = AssetLayout.snap(((event.x - grabX) / frameW).coerceIn(0f, 1f))
                    val y = AssetLayout.snap(((event.y - grabY) / frameH).coerceIn(0f, 1f))
                    guideX = x == 0.5f
                    guideY = y == 0.5f
                    spot.move(x, y)
                }
                render()
                // Kotaknya baru, tetapi benda yang dipegang tetap sama.
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val spot = dragged
                // Ketukan di tempat kosong melepas pilihan.
                if (spot == null && event.actionMasked == MotionEvent.ACTION_UP) selected = null
                dragged = null
                pinchFrom = 0f
                guideX = false
                guideY = false
                if (spot != null) {
                    if (moved) spot.save()
                    if (resized) spot.saveZoom()
                    if (moved || resized) onMoved?.invoke()
                }
                render()
            }
        }
        return true
    }

    private fun spread(event: MotionEvent) =
        kotlin.math.hypot(event.getX(1) - event.getX(0), event.getY(1) - event.getY(0))

    /** Garis bantu tengah dan kotak pilihan; hanya di pratinjau, tidak ikut dirender. */
    private fun drawSelection(canvas: Canvas, w: Int, h: Int) {
        if (onMoved == null) return
        // Tebal garis tetap terlihat sama walau tampilan diperbesar atau dikecilkan.
        val d = resources.displayMetrics.density / viewZoom
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF10CBB8.toInt() }
        paint.strokeWidth = d
        if (guideX) canvas.drawLine(w / 2f, 0f, w / 2f, h.toFloat(), paint)
        if (guideY) canvas.drawLine(0f, h / 2f, w.toFloat(), h / 2f, paint)
        val box = spots.lastOrNull { it.key == selected }?.box ?: return
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2 * d
        canvas.drawRect(box, paint)
        paint.style = Paint.Style.FILL
        for (x in intArrayOf(box.left, box.right)) for (y in intArrayOf(box.top, box.bottom)) {
            canvas.drawCircle(x.toFloat(), y.toFloat(), 5 * d, paint)
        }
    }

    private var time = 0L

    /** Gambar ulang bila ada yang mulai atau selesai tampil; juga tiap posisi berubah bila [gif]. */
    fun animate(ms: Long, gif: Boolean = true) {
        if (dragged != null) return
        val moved = ms != time
        time = ms
        // Editor: video berjalan atau dipindah, kotak pilihan disembunyikan.
        // Bingkai memutar contoh klip terus-menerus, jadi pilihannya dipertahankan.
        if (moved && total > 0 && selected != null) {
            selected = null
            render()
        }
        if (state() != onScreen || moved && typing() || gif && moved && placed.any { it.movie != null && shows(it) } || moved && fx.isNotEmpty()) render()
    }

    private var fx = Fx.all(context)

    /** Bingkai: rentang klip contoh di video sumber; gambar tampil sesuai waktunya di dalamnya. */
    var clip: LongRange? = null

    private fun inClip(item: Ornaments.Placed): Boolean {
        val clip = clip ?: return true
        val range = dev.cukurmantep.plan.TemplateSpan.resolve(item.span, clip.last - clip.first) ?: return false
        // Di luar klip contoh semua tetap tampil supaya bisa digeser.
        return time !in clip || time - clip.first in range.first..range.last
    }

    private fun shows(item: Ornaments.Placed) =
        (if (item.track == Layers.ANIM) showAnim else if (item.track == Layers.IMAGE) showImages else Layers.on(context, item.track)) &&
            (total <= 0 || item.span.visible(time, total)) && inClip(item)

    private fun fxState(key: String, span: dev.cukurmantep.plan.Span): Fx.State =
        if (total <= 0) Fx.State()
        else Fx.state(fx[key], time - span.startIn(total), span.endIn(total) - span.startIn(total))

    private var lastAnim = listOf<Int>()

    private fun textLines(id: Int) = HeaderLayout.lines(HeaderText.load(context, id), if (id == 0) title else "")

    /** Langkah animasi satu teks; -1 = tidak sedang beranimasi. */
    private fun animStep(id: Int): Int {
        if (!showsText(id)) return -1
        val (since, shown) = textTime(id) ?: return -1
        return TextAnim.step(HeaderText.anim(context, id), textLines(id), since, shown)
    }

    /** Lama sejak teks mulai tampil dan lama tampilnya; null = tidak berpatokan waktu. */
    private fun textTime(id: Int): Pair<Long, Long>? {
        if (total > 0) {
            val span = HeaderText.span(context, id)
            return (time - span.startIn(total)) to (span.endIn(total) - span.startIn(total))
        }
        val clip = clip ?: return null
        if (id == 0 || time !in clip) return null
        val range = TextTiming.range(context, id, clip.last - clip.first) ?: return null
        return (time - clip.first - range.first) to (range.last - range.first)
    }

    private fun textFx(id: Int): Fx.State {
        val (since, shown) = textTime(id) ?: return Fx.State()
        return Fx.state(fx[Fx.textKey(id)], since, shown)
    }

    private fun typing() = HeaderText.ids(context).map { animStep(it) } != lastAnim

    private fun showsText(id: Int): Boolean {
        if (!showText) return false
        if (total > 0) return HeaderText.span(context, id).visible(time, total)
        // Kutipan wajib di Bingkai mengikuti waktunya di klip contoh.
        val clip = clip ?: return true
        if (id == 0 || time !in clip) return true
        val range = TextTiming.range(context, id, clip.last - clip.first) ?: return false
        return time - clip.first in range.first..range.last
    }

    /** Apa saja yang sedang tampil dan urutannya. */
    private fun state(): List<Any> =
        placed.filter { shows(it) }.map { it.uri } + HeaderText.ids(context).map { showsText(it) } + Layers.overlayOrder(context)

    /** Pengaturan petak gambar yang sedang diseret, belum disimpan. */
    var cellDraft: Pair<String, dev.cukurmantep.plan.EditParts.Look>? = null
        set(value) {
            field = value
            render()
        }

    fun imageRatio(key: String): Float =
        placed.firstOrNull { it.uri == key }?.let { it.bitmap.width.toFloat() / it.bitmap.height } ?: 1f

    /** Baca ulang gambar dan bingkai setelah pengaturan berubah. */
    fun reload() {
        placed = Ornaments.load(context)
        fx = Fx.all(context)
        subtitle = SubtitleStyle.load(context)
        header = SubtitleStyle.load(context, SubtitleStyle.HEADER)
        fit()
    }

    /** Digambar paling atas; dipakai untuk melihat bagian alur klip. */
    var cover: ((Canvas, Int, Int) -> Unit)? = null
        set(value) {
            field = value
            render()
        }

    /** [title] teks konteks klip; [sample] contoh subtitle (kosong = tidak ditampilkan). */
    fun show(title: String, sample: String = "") {
        this.title = title
        this.sample = sample
        render()
    }

    private fun fit() {
        if (videoRatio <= 0 || width == 0 || height == 0) return
        val choice = canvasChoice
        val mode = FrameSettings.mode(context)
        val turned = rotationStep % 180 != 0
        // Rasio video setelah diputar, sama dengan urutan saat render.
        val shownRatio = if (turned) 1f / videoRatio else videoRatio
        val frameRatio = when {
            choice == null -> if (mode == Framing.ORIGINAL) videoRatio else Framing.TARGET
            else -> EditCanvas.frameRatio(choice, if (baseRatio > 0) baseRatio else videoRatio)
        }
        val crop = if (choice != null) choice.crop && choice.ratio != 0 else mode == Framing.CROP
        val w = minOf(width, (height * frameRatio).toInt()).coerceAtLeast(1)
        val h = (w / frameRatio).toInt().coerceAtLeast(1)
        stage.layoutParams = LayoutParams(w, h, Gravity.CENTER)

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
            videoWidthShown = cw.toInt()
            videoHeightShown = ch.toInt()
            layer.layoutParams = LayoutParams(w, h)
            frameW = w
            frameH = h
            render()
            return
        }
        host.layoutParams = LayoutParams(-1, -1, Gravity.TOP or Gravity.LEFT)
        host.translationX = 0f
        host.translationY = 0f

        // Mode potong: video menutup bingkai; mode lain: video utuh di dalam bingkai.
        val wider = shownRatio > frameRatio
        val byHeight = if (crop) wider else !wider
        val vw = if (byHeight) (h * shownRatio).toInt() else w
        val vh = if (byHeight) h else (w / shownRatio).toInt()
        // Tampilan yang diputar 90 derajat diberi ukuran terbalik supaya hasilnya vw x vh.
        texture.layoutParams = LayoutParams(if (turned) vh else vw, if (turned) vw else vh, Gravity.CENTER)
        texture.rotation = rotationStep.toFloat()
        texture.scaleX = if (flipped) -1f else 1f
        val position = (choice?.position ?: FrameSettings.position(context)) / 100f
        texture.translationX = if (crop && vw > w) (0.5f - position) * (vw - w) else 0f
        videoWidthShown = vw
        videoHeightShown = vh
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
        layer.layoutParams = LayoutParams(w, h)
        frameW = w
        frameH = h
        render()
    }

    private fun render() {
        val w = frameW
        val h = frameH
        if (w <= 0 || h <= 0) return
        // Satu bitmap dipakai ulang supaya menggeser tetap ringan.
        val result = canvasBitmap?.takeIf { it.width == w && it.height == h }
            ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { canvasBitmap = it }
        result.eraseColor(Color.TRANSPARENT)
        val canvas = Canvas(result)
        spots.clear()
        onScreen = state()
        fun drawImage(item: Ornaments.Placed) {
            val box = Ornaments.box(item, w, h)
            val target = Rect(box.left, box.top, box.left + box.width, box.top + box.height)
            val at = if (total > 0) maxOf(0L, time - item.span.startIn(total)) else time
            val motion = fxState(Ornaments.source(item.uri), item.span)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = (motion.alpha * 255).toInt() }
            canvas.save()
            canvas.translate(0f, motion.down * h)
            canvas.scale(motion.scale, motion.scale, target.exactCenterX(), target.exactCenterY())
            if (item.corner == Ornaments.CELL) {
                val area = android.graphics.RectF(target)
                canvas.drawRect(area, Paint().apply { color = Color.BLACK; alpha = paint.alpha })
                val look = cellDraft?.takeIf { it.first == item.uri }?.second ?: item.look
                drawInCell(canvas, item.at(at), area, look, paint)
            } else {
                canvas.drawBitmap(item.at(at), null, target, paint)
            }
            canvas.restore()
            // Bingkai penuh tidak digeser.
            if (item.corner == Ornaments.CELL || AssetLayout.CORNERS[item.corner] == "Bingkai penuh") return
            spots.add(Spot("gambar:${item.uri}", target, { x, y ->
                item.corner = AssetLayout.FREE
                item.x = x
                item.y = y
            }, { Ornaments.move(context, item.uri, item.x, item.y) },
                item.zoom, { item.zoom = it }, { Ornaments.setZoom(context, item.uri, item.zoom) }))
        }
        // Teks kosong = tidak ada yang tampil, sama seperti hasil render.
        val lines = HeaderLayout.lines(HeaderText.load(context), title)
        fun drawText(row: Int? = null) {
            lastAnim = HeaderText.ids(context).map { animStep(it) }
            for (id in HeaderText.ids(context)) {
                if (row != null && (HeaderText.row(context, id) != row || !Layers.on(context, row) && row != Layers.TEXT)) continue
                val words = textLines(id)
                if (!showsText(id) || words.isEmpty()) continue
                val preset = if (total > 0 || id != 0) HeaderText.preset(context, id) else 0
                val own = id != 0 || preset > 0
                // Gaya sendiri: semua teks di editor, dan kutipan wajib di Bingkai.
                val look = if (total > 0 || id != 0) HeaderText.look(context, id) else ""
                val style = if (!own && header.position == Placement.FREE) header else HeaderText.style(context, id)
                val zoom = HeaderText.zoom(context, id)
                val text = HeaderOverlay.render(context, words, w, h, preset, look, zoom)
                val (left, top) = HeaderOverlay.place(style, text, w, h)
                val now = TextAnim.frame(context, HeaderText.anim(context, id), words, animStep(id), text, w, h, preset, look, zoom)
                val motion = textFx(id)
                canvas.save()
                canvas.translate(0f, motion.down * h)
                canvas.scale(motion.scale, motion.scale, left + text.width / 2f, top + text.height / 2f)
                canvas.drawBitmap(now, left.toFloat(), top.toFloat(), Paint().apply { alpha = (motion.alpha * 255).toInt() })
                canvas.restore()
                spots.add(Spot("teks:$id", Rect(left, top, left + text.width, top + text.height), { x, y ->
                    if (!own) header = header.copy(position = Placement.FREE, x = x, y = y)
                    else HeaderText.setPosition(context, id, x, y)
                    // Gambar teks membaca gaya tersimpan; posisi disimpan saat jari diangkat.
                }, { if (!own) header.save(context, SubtitleStyle.HEADER) },
                    zoom, { HeaderText.setZoom(context, id, it) }))
            }
        }
        if (total > 0) {
            // Editor: ikut urutan trek, yang paling atas digambar terakhir.
            for (track in Layers.overlayOrder(context).reversed()) {
                if (Layers.kind(track) == Layers.TEXT) drawText(track)
                else placed.filter { it.track == track && shows(it) }.forEach { drawImage(it) }
            }
        } else {
            placed.filter { shows(it) }.forEach { drawImage(it) }
            if (sample.isNotEmpty()) {
                val position = HeaderLayout.subtitlePosition(
                    subtitle.position, lines.isNotEmpty() && header.position == Placement.TOP,
                )
                val text = subtitle.draw(context, sample, (w * 0.86f).toInt().coerceAtLeast(1), minOf(w, h) * 0.055f)
                val (left, top) = Placement.text(
                    position, subtitle.x, subtitle.y, text.width, text.height, w, h, topEdge = 0.125f,
                )
                canvas.drawBitmap(text, left.toFloat(), top.toFloat(), null)
                spots.add(Spot("subtitle", Rect(left, top, left + text.width, top + text.height), { x, y ->
                    subtitle = subtitle.copy(position = Placement.FREE, x = x, y = y)
                }, { subtitle.save(context) }))
            }
            drawText()
        }
        cover?.invoke(canvas, w, h)
        drawSelection(canvas, w, h)
        layer.setImageBitmap(result)
    }
}
