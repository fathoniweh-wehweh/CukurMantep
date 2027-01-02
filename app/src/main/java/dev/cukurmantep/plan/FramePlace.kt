package dev.cukurmantep.plan

/**
 * Ukuran satu video di dalam bingkai hasil; dipakai pratinjau dan ekspor trek atas supaya
 * hasilnya sama. Kotlin murni.
 */
object FramePlace {
    /** [width] x [height] = ukuran yang terlihat; [shift] = geser mendatar karena posisi potong. */
    data class Size(val width: Int, val height: Int, val shift: Float)

    /**
     * [videoRatio] lebar/tinggi video asli, [rotation] 0/90/180/270. [crop] = video menutup bingkai,
     * [position] 0..1 letak potongannya; selain itu video utuh di dalam bingkai.
     */
    fun size(w: Int, h: Int, videoRatio: Float, rotation: Int, crop: Boolean, position: Float): Size {
        val ratio = if (rotation % 180 != 0) 1f / videoRatio else videoRatio
        val wider = ratio > w.toFloat() / h
        val byHeight = if (crop) wider else !wider
        val vw = if (byHeight) (h * ratio).toInt() else w
        val vh = if (byHeight) h else (w / ratio).toInt()
        return Size(vw, vh, if (crop && vw > w) (0.5f - position) * (vw - w) else 0f)
    }
}
