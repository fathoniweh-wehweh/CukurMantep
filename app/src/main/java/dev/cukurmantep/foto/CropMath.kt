package dev.cukurmantep.foto

/** Kotak potong dalam piksel gambar. */
data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
}

/** Bagian kotak potong yang sedang ditarik. */
enum class Grip(val dx: Int, val dy: Int) {
    TOP_LEFT(-1, -1), TOP(0, -1), TOP_RIGHT(1, -1), RIGHT(1, 0),
    BOTTOM_RIGHT(1, 1), BOTTOM(0, 1), BOTTOM_LEFT(-1, 1), LEFT(-1, 0), MOVE(0, 0),
}

object CropMath {

    /** Kotak terbesar di tengah gambar dengan perbandingan lebar/tinggi [ratio]. */
    fun centered(imageW: Float, imageH: Float, ratio: Float?): Box {
        if (ratio == null) return Box(0f, 0f, imageW, imageH)
        val w = minOf(imageW, imageH * ratio)
        val h = w / ratio
        val x = (imageW - w) / 2
        val y = (imageH - h) / 2
        return Box(x, y, x + w, y + h)
    }

    /** Pegangan di posisi sentuh; null bila sentuhan di luar kotak. Sudut didahulukan. */
    fun grip(box: Box, x: Float, y: Float, reach: Float, locked: Boolean): Grip? {
        val xs = mapOf(-1 to box.left, 0 to (box.left + box.right) / 2, 1 to box.right)
        val ys = mapOf(-1 to box.top, 0 to (box.top + box.bottom) / 2, 1 to box.bottom)
        val hit = Grip.values()
            .filter { it != Grip.MOVE && (!locked || (it.dx != 0 && it.dy != 0)) }
            .map { it to maxOf(Math.abs(x - xs.getValue(it.dx)), Math.abs(y - ys.getValue(it.dy))) }
            .filter { it.second <= reach }
            .minByOrNull { it.second }
        if (hit != null) return hit.first
        return if (x in box.left..box.right && y in box.top..box.bottom) Grip.MOVE else null
    }

    /**
     * Geser [start] sejauh ([moveX], [moveY]). Hasilnya selalu di dalam gambar dan
     * sisinya paling kecil [min]. Dengan [ratio], hanya sudut dan geser yang berlaku.
     */
    fun drag(
        start: Box, grip: Grip, moveX: Float, moveY: Float,
        imageW: Float, imageH: Float, ratio: Float?, min: Float,
    ): Box {
        if (grip == Grip.MOVE) {
            val x = (start.left + moveX).coerceIn(0f, maxOf(0f, imageW - start.width))
            val y = (start.top + moveY).coerceIn(0f, maxOf(0f, imageH - start.height))
            return Box(x, y, x + start.width, y + start.height)
        }
        if (ratio != null) {
            if (grip.dx == 0 || grip.dy == 0) return start
            // Sudut di seberang diam di tempat.
            val anchorX = if (grip.dx > 0) start.left else start.right
            val anchorY = if (grip.dy > 0) start.top else start.bottom
            val roomX = if (grip.dx > 0) imageW - anchorX else anchorX
            val roomY = if (grip.dy > 0) imageH - anchorY else anchorY
            val wanted = maxOf(start.width + moveX * grip.dx, (start.height + moveY * grip.dy) * ratio)
            val largest = minOf(roomX, roomY * ratio)
            val smallest = minOf(maxOf(min, min * ratio), largest)
            val w = wanted.coerceIn(smallest, largest)
            val h = w / ratio
            val x = if (grip.dx > 0) anchorX else anchorX - w
            val y = if (grip.dy > 0) anchorY else anchorY - h
            return Box(x, y, x + w, y + h)
        }
        var (left, top, right, bottom) = start
        if (grip.dx < 0) left = (left + moveX).coerceIn(0f, maxOf(0f, right - min))
        if (grip.dx > 0) right = (right + moveX).coerceIn(minOf(imageW, left + min), imageW)
        if (grip.dy < 0) top = (top + moveY).coerceIn(0f, maxOf(0f, bottom - min))
        if (grip.dy > 0) bottom = (bottom + moveY).coerceIn(minOf(imageH, top + min), imageH)
        return Box(left, top, right, bottom)
    }
}
