package dev.cukurmantep.audio

import java.io.File

/** Info sederhana dari WAV buatan [WavWriter] (PCM 16-bit mono 16 kHz, header 44 byte). */
object WavInfo {
    fun durationMs(file: File): Long {
        val dataBytes = (file.length() - WavWriter.HEADER_SIZE).coerceAtLeast(0)
        return dataBytes / 2 * 1000 / PcmConverter.TARGET_RATE
    }
}
