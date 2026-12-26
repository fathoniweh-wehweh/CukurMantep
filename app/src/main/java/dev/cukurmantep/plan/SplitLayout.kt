package dev.cukurmantep.plan

/** Susunan layar bagi dan cara potongan video mengisi kotaknya. Semua ukuran 0..1. Kotlin murni. */
object SplitLayout {
    data class Box(val x: Float, val y: Float, val w: Float, val h: Float)

    fun names(count: Int) =
        if (count > 3) listOf("Kotak-kotak", "Kolom", "1 besar di atas", "Baris")
        else if (count < 3) listOf("Atas - bawah", "Kiri - kanan", "Besar di atas")
        else listOf("Tiga baris", "Tiga kolom", "1 besar, 2 kecil")

    fun boxes(count: Int, layout: Int): List<Box> {
        val third = 1f / 3f
        if (count > 3) return many(count, layout)
        return if (count < 3) when (layout) {
            1 -> listOf(Box(0f, 0f, 0.5f, 1f), Box(0.5f, 0f, 0.5f, 1f))
            2 -> listOf(Box(0f, 0f, 1f, 0.65f), Box(0f, 0.65f, 1f, 0.35f))
            else -> listOf(Box(0f, 0f, 1f, 0.5f), Box(0f, 0.5f, 1f, 0.5f))
        } else when (layout) {
            1 -> List(3) { Box(it * third, 0f, third, 1f) }
            2 -> listOf(Box(0f, 0f, 1f, 0.6f), Box(0f, 0.6f, 0.5f, 0.4f), Box(0.5f, 0.6f, 0.5f, 0.4f))
            else -> List(3) { Box(0f, it * third, 1f, third) }
        }
    }

    /** Susunan untuk empat potongan ke atas. */
    private fun many(count: Int, layout: Int): List<Box> = when (layout) {
        1 -> List(count) { Box(it.toFloat() / count, 0f, 1f / count, 1f) }
        2 -> listOf(Box(0f, 0f, 1f, 0.6f)) + List(count - 1) { Box(it.toFloat() / (count - 1), 0.6f, 1f / (count - 1), 0.4f) }
        3 -> List(count) { Box(0f, it.toFloat() / count, 1f, 1f / count) }
        else -> {
            var columns = 1
            while (columns * columns < count) columns++
            val rows = (count + columns - 1) / columns
            List(count) {
                val row = it / columns
                // Baris terakhir yang tidak penuh dilebarkan supaya bingkai terisi.
                val inRow = minOf(columns, count - row * columns)
                Box((it % columns).toFloat() / inRow, row.toFloat() / rows, 1f / inRow, 1f / rows)
            }
        }
    }

    /**
     * Daerah video berasio [source] yang tampil di kotak berasio [cell]: kotak selalu terisi penuh.
     * [zoom] persen (100 ke atas); [moveX] dan [moveY] -100..100, menggeser isi.
     */
    fun visible(source: Float, cell: Float, zoom: Int, moveX: Int, moveY: Int): Box {
        val z = zoom.coerceAtLeast(100) / 100f
        val w = (if (source > cell) cell / source else 1f) / z
        val h = (if (source > cell) 1f else source / cell) / z
        // Isi digeser ke kanan berarti daerah yang diambil pindah ke kiri.
        val x = (1f - w) * (0.5f - moveX.coerceIn(-100, 100) / 200f)
        val y = (1f - h) * (0.5f - moveY.coerceIn(-100, 100) / 200f)
        return Box(x, y, w, h)
    }
}
