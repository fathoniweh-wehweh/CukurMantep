package dev.cukurmantep.plan

import kotlin.math.roundToInt

/**
 * Pindah klip antara Video 1 dan trek tambahan. Kotlin murni.
 * Pengaturan yang belum dikenal trek tambahan (crop, sudut, gerak kamera, nuansa, transisi)
 * disimpan utuh di [Clip.kept] dan dipakai lagi saat klip kembali ke Video 1.
 */
object TrackMove {
    /** Perbandingan bingkai dan video (lebar/tinggi), serta mode isi penuh. */
    data class Frame(val ratio: Float, val video: Float, val crop: Boolean)

    /** Isi klip trek tambahan. x, y = sudut kiri atas (0..1); size = persen lebar bingkai. */
    data class Clip(
        val x: Float, val y: Float, val size: Int,
        val volume: Int, val rotation: Int, val flip: Boolean,
        val brightness: Int, val contrast: Int, val saturation: Int,
        val speed: Int,
        /** Lama di garis waktu dan awal file menurut waktu garis waktu. */
        val length: Long, val offset: Long,
        val kept: String,
        val angle: Int = 0,
        val cropLeft: Int = 0, val cropTop: Int = 0, val cropRight: Int = 0, val cropBottom: Int = 0,
        val style: Int = 0,
    )

    /** Alasan klip Video 1 belum boleh dipindah; null = boleh. */
    fun blocker(part: EditParts.Part): String? = when {
        part.cells.isNotEmpty() -> "Klip layar bagi belum bisa pindah trek. Pisahkan layar baginya dulu."
        part.group != 0 -> "Klip gabungan belum bisa pindah trek. Lepas gabungannya dulu."
        else -> null
    }

    /** Pengaturan yang disimpan tetapi belum tampil di trek tambahan. */
    fun hidden(part: EditParts.Part): List<String> = with(part.look) {
        listOfNotNull(
            "ukuran tidak seimbang".takeIf { scaleX != scaleY },
            "gerak kamera".takeIf { motion != 0 },
            "transisi".takeIf { part.transition != 0 },
        )
    }

    private fun turned(frame: Frame, rotation: Int): Float {
        val video = if (frame.video > 0) frame.video else frame.ratio
        return if (rotation % 180 != 0) 1f / video else video
    }

    /** Lebar video ukuran 100 di Video 1, sebagai bagian dari lebar bingkai. */
    private fun fitWidth(frame: Frame, rotation: Int): Float {
        val width = turned(frame, rotation) / frame.ratio
        return if (frame.crop) maxOf(1f, width) else minOf(1f, width)
    }

    /** Tinggi klip trek tambahan, sebagai bagian dari tinggi bingkai. */
    private fun height(frame: Frame, rotation: Int, size: Int) =
        size / 100f * frame.ratio / turned(frame, rotation)

    /** Lebar (persen bingkai) untuk ukuran [scale] dengan satuan Video 1: 100 = pas di bingkai. */
    fun sizeFor(frame: Frame, rotation: Int, scale: Int) =
        (fitWidth(frame, rotation) * scale).roundToInt().coerceAtLeast(1)

    /** Kebalikan [sizeFor]: ukuran dengan satuan Video 1. */
    fun scaleOf(frame: Frame, rotation: Int, size: Int) = (size / fitWidth(frame, rotation)).roundToInt()

    /** Tinggi klip sebagai bagian dari tinggi bingkai. */
    fun tall(frame: Frame, rotation: Int, size: Int) = height(frame, rotation, size)

    fun toClip(part: EditParts.Part, frame: Frame): Clip {
        val l = part.look
        val size = sizeFor(frame, l.rotation, l.scaleX)
        val x = 0.5f + l.moveX / 100f - size / 200f
        val y = 0.5f + l.moveY / 100f - height(frame, l.rotation, size) / 2
        val offset = part.toTimeline(part.startMs)
        val kept = "$x,$y,$size,$offset,${part.length},${l.speed}!" +
            EditParts.format(listOf(part.copy(at = -1)))
        return Clip(
            x, y, size, l.volume, l.rotation, l.flip, l.brightness, l.contrast, l.saturation,
            l.speed, part.length, offset, kept, l.angle, l.cropLeft, l.cropTop, l.cropRight, l.cropBottom, l.style,
        )
    }

    /** [fileLength] = lama file sumber; 0 = tidak diketahui. null bila klipnya kosong. */
    fun toPart(clip: Clip, frame: Frame, source: Int, fileLength: Long): EditParts.Part? {
        val old = EditParts.parse(clip.kept.substringAfter('!', "")).singleOrNull()
        val was = clip.kept.substringBefore('!').split(',')
        val base = old?.look ?: EditParts.Look()
        val samePlace = old != null && was.getOrNull(0)?.toFloatOrNull() == clip.x &&
            was.getOrNull(1)?.toFloatOrNull() == clip.y && was.getOrNull(2)?.toIntOrNull() == clip.size &&
            base.rotation == clip.rotation
        val sameTime = old != null && was.getOrNull(3)?.toLongOrNull() == clip.offset &&
            was.getOrNull(4)?.toLongOrNull() == clip.length && was.getOrNull(5)?.toIntOrNull() == clip.speed

        var look = base.copy(
            speed = clip.speed, volume = clip.volume, rotation = clip.rotation, flip = clip.flip,
            brightness = clip.brightness, contrast = clip.contrast, saturation = clip.saturation,
            angle = clip.angle, cropLeft = clip.cropLeft, cropTop = clip.cropTop,
            cropRight = clip.cropRight, cropBottom = clip.cropBottom, style = clip.style,
        )
        if (!samePlace) {
            val scale = (clip.size / fitWidth(frame, clip.rotation)).roundToInt().coerceIn(10, 400)
            val tall = height(frame, clip.rotation, clip.size)
            look = look.copy(
                scaleX = scale,
                scaleY = (scale.toLong() * base.scaleY / base.scaleX.coerceAtLeast(1)).toInt().coerceIn(10, 400),
                moveX = ((clip.x + clip.size / 200f - 0.5f) * 100).roundToInt().coerceIn(-100, 100),
                moveY = ((clip.y + tall / 2 - 0.5f) * 100).roundToInt().coerceIn(-100, 100),
            )
        }

        val start = if (sameTime) old!!.startMs else clip.offset * clip.speed / 100
        var end = if (sameTime) old!!.endMs else start + clip.length * clip.speed / 100
        if (!sameTime && fileLength > 0) end = minOf(end, fileLength)
        if (end <= start) return null
        return EditParts.Part(start, end, look, source, old?.transition ?: 0)
    }

    /** Buang klip [index] dari Video 1 dan tinggalkan celah; boleh sampai Video 1 kosong. */
    fun takeOut(parts: List<EditParts.Part>, index: Int): List<EditParts.Part>? =
        if (index !in parts.indices) null
        else if (parts.size == 1) emptyList()
        else EditParts.delete(parts, index)

    /**
     * Taruh [part] di Video 1 di tempat kosong terdekat dari [wanted], tanpa menggeser klip lain.
     * Mengembalikan susunan baru dan nomor klipnya; null bila tidak ada tempat.
     */
    fun putIn(parts: List<EditParts.Part>, part: EditParts.Part, wanted: Long, total: Long): Pair<List<EditParts.Part>, Int>? {
        val busy = parts.indices.map {
            val start = EditParts.offset(parts, it)
            ClipRoom.Range(start, start + parts[it].length)
        }
        val at = ClipRoom.slot(wanted, part.length, busy, total) ?: return null
        val index = busy.count { it.start < at }
        val before = if (index == 0) 0L else busy[index - 1].end
        val result = parts.toMutableList()
        if (index < parts.size) {
            val next = busy[index].start
            result[index] = parts[index].copy(at = if (next > at + part.length) next else -1)
        }
        result.add(index, part.copy(at = if (at > before) at else -1))
        return result to index
    }
}
