package dev.cukurmantep

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RectF
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.media3.common.util.Size
import androidx.media3.effect.BitmapOverlay
import dev.cukurmantep.plan.CameraMotion
import dev.cukurmantep.plan.EditCanvas
import dev.cukurmantep.plan.EditParts
import dev.cukurmantep.plan.FramePlace
import dev.cukurmantep.plan.SplitLayout
import dev.cukurmantep.plan.StylePixels
import dev.cukurmantep.plan.Tracks

/**
 * Ekspor: satu klip trek video depan ditempel di atas gambar dasar, dengan letak yang sama dengan
 * [VideoLayer] di pratinjau. Gambarnya seukuran bingkai hasil, sisanya tembus pandang.
 *
 * [part] mulai di [start] garis waktu; [offset] = awal gambar dasar yang ditempeli, [speed] kecepatannya.
 */
class TrackOverlay(
    private val context: Context,
    private val part: EditParts.Part,
    private val start: Long,
    private val origin: Tracks.Origin,
    private val uri: Uri,
    private val cellUris: List<Uri>,
    private val choice: EditCanvas.Choice,
    private val offset: Long,
    private val speed: Int,
) : BitmapOverlay() {
    /** Pembaca dan bingkai terakhir satu video; dibuka hanya bila benar-benar dipakai. */
    private inner class Source(uri: Uri) {
        val reader = MediaMetadataRetriever().apply { setDataSource(context, uri) }
        var step = -1L
        var frame: Bitmap? = null

        /** Bingkai di waktu [ms]; 15 per detik supaya ekspor tidak terlalu lama. */
        fun at(ms: Long, limit: Int): Bitmap? {
            if (ms / 66 != step) {
                step = ms / 66
                reader.getScaledFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST, limit, limit)
                    ?.let { frame = it }
            }
            return frame
        }
    }

    private val sources = HashMap<Int, Source>()
    private val empty = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
    private var picture: Bitmap? = null
    private var frameWidth = 1
    private var frameHeight = 1
    private var first = -1L
    /** Apa yang terakhir digambar; bila sama, gambar lama dipakai lagi. */
    private var drawn = ""

    override fun configure(videoSize: Size) {
        frameWidth = videoSize.width
        frameHeight = videoSize.height
        drawn = ""
    }

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        if (first < 0) first = presentationTimeUs
        val at = offset + (presentationTimeUs - first) / 1000 * 100 / speed
        val inside = at - start
        if (inside < 0 || inside >= part.length) return empty
        val look = part.look
        val since = at - origin.start
        val moving = look.motion != 0 && part.cells.isEmpty()
        val pose = if (moving) {
            CameraMotion.at(look.motion, since * look.speed / 100, origin.part.endMs - origin.part.startMs)
        } else null
        val type = if (since < origin.part.length / 2) origin.enter else origin.leave
        val amount = if (type == 0) 0f
        else Transitions.amount(since, origin.part.length, type == origin.enter, type == origin.leave)
        val time = part.startMs + part.toSource(inside)
        val key = "${time / 66},$amount,${pose?.let { "${it.scale},${it.x},${it.y}" }}"
        val target = picture ?: Bitmap.createBitmap(frameWidth, frameHeight, Bitmap.Config.ARGB_8888)
            .also { picture = it }
        if (key == drawn) return target
        drawn = key
        target.eraseColor(Color.TRANSPARENT)
        val canvas = Canvas(target)
        canvas.save()
        if (type == 3) canvas.scale(1f + amount, 1f + amount, frameWidth / 2f, frameHeight / 2f)
        if (type == 4) canvas.translate(frameWidth * amount, 0f)
        val alpha = if (type == 1) ((1f - amount) * 255).toInt() else 255
        if (part.cells.isEmpty()) {
            if (pose != null) {
                canvas.translate(pose.x * frameWidth, pose.y * frameHeight)
                canvas.scale(pose.scale, pose.scale, frameWidth / 2f, frameHeight / 2f)
            }
            drawWhole(canvas, time, alpha)
        } else {
            drawSplit(canvas, inside, time, alpha)
        }
        canvas.restore()
        if (type == 2 && amount > 0f) canvas.drawColor(Color.argb((amount * 255).toInt(), 255, 255, 255))
        return target
    }

    private fun source(index: Int, uri: Uri) = sources.getOrPut(index) { Source(uri) }

    private fun paint(look: EditParts.Look, alpha: Int) = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        lookColors(look)?.let { colorFilter = ColorMatrixColorFilter(it) }
        this.alpha = alpha
    }

    /** Satu video memenuhi bingkai; urutan geser, putar, skala sama dengan tampilan pratinjau. */
    private fun drawWhole(canvas: Canvas, time: Long, alpha: Int) {
        val look = part.look
        val limit = maxOf(frameWidth, frameHeight)
        var frame = source(0, uri).at(time, limit) ?: return
        if (look.style != 0) frame = styled(frame, look.style, time)
        val turned = look.rotation % 180 != 0
        val crop = choice.crop && choice.ratio != 0
        val size = FramePlace.size(
            frameWidth, frameHeight, frame.width.toFloat() / frame.height, look.rotation, crop, choice.position / 100f,
        )
        val tw = (if (turned) size.height else size.width).toFloat()
        val th = (if (turned) size.width else size.height).toFloat()
        canvas.translate(
            frameWidth / 2f + size.shift + look.moveX / 100f * frameWidth,
            frameHeight / 2f + look.moveY / 100f * frameHeight,
        )
        canvas.rotate((look.rotation + look.angle).toFloat())
        canvas.scale(
            (if (look.flip) -1f else 1f) * (if (turned) look.scaleY else look.scaleX) / 100f,
            (if (turned) look.scaleX else look.scaleY) / 100f,
        )
        // Sisi layar dipetakan ke sisi video sebelum diputar, sama dengan pratinjau.
        val sides = intArrayOf(look.cropLeft, look.cropTop, look.cropRight, look.cropBottom)
        val own = IntArray(4) { sides[(it + look.rotation / 90) % 4] }
        if (look.flip) own[0] = own[2].also { own[2] = own[0] }
        canvas.clipRect(
            -tw / 2 + tw * own[0] / 100, -th / 2 + th * own[1] / 100,
            tw / 2 - tw * own[2] / 100, th / 2 - th * own[3] / 100,
        )
        canvas.drawBitmap(frame, null, RectF(-tw / 2, -th / 2, tw / 2, th / 2), paint(look, alpha))
    }

    /** Layar bagi: semua petak disusun dulu, baru nuansa dan pudarnya dipasang. */
    private fun drawSplit(canvas: Canvas, inside: Long, time: Long, alpha: Int) {
        val limit = maxOf(frameWidth, frameHeight)
        var whole = Bitmap.createBitmap(frameWidth, frameHeight, Bitmap.Config.ARGB_8888)
        whole.eraseColor(Color.BLACK)
        val sheet = Canvas(whole)
        val boxes = SplitLayout.boxes(part.cells.size + 1, part.layout)
        fun rect(box: SplitLayout.Box) = RectF(
            box.x * frameWidth, box.y * frameHeight, (box.x + box.w) * frameWidth, (box.y + box.h) * frameHeight,
        )
        source(0, uri).at(time, limit)?.let { drawInCell(sheet, it, rect(boxes[0]), part.look, paint(part.look, 255)) }
        part.cells.forEachIndexed { i, cell ->
            val at = (cell.startMs + inside * cell.look.speed / 100).coerceAtMost(cell.endMs - 1)
            source(i + 1, cellUris[i]).at(at, limit)
                ?.let { drawInCell(sheet, it, rect(boxes[i + 1]), cell.look, paint(cell.look, 255)) }
        }
        if (part.look.style != 0) whole = styled(whole, part.look.style, time)
        canvas.drawBitmap(whole, 0f, 0f, Paint().apply { this.alpha = alpha })
    }

    private fun styled(frame: Bitmap, style: Int, time: Long): Bitmap {
        val w = frame.width
        val h = frame.height
        val pixels = IntArray(w * h)
        frame.getPixels(pixels, 0, w, 0, 0, w, h)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(StylePixels.apply(pixels, w, h, style, (time % 1000) / 1000f), 0, w, 0, 0, w, h)
        return out
    }

    override fun release() {
        super.release()
        sources.values.forEach { it.reader.release() }
        sources.clear()
        picture = null
    }
}
