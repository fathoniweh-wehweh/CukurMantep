package dev.cukurmantep.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.File
import java.nio.ByteOrder

/**
 * Mengambil trek audio dari video, mendekode dengan MediaCodec (hardware/bawaan Android),
 * lalu menulis WAV 16 kHz mono 16-bit. Semuanya streaming, tanpa FFmpeg.
 * Bila diberi rentang, hanya bagian itu yang dibaca dan disambung rapat (lihat [RangeMap]).
 */
class AudioExtractor {

    sealed interface Result {
        data class Success(val file: File, val durationMs: Long) : Result
        data class Failure(val reason: String) : Result
        object Cancelled : Result
    }

    fun extract(
        context: Context,
        source: Uri,
        output: File,
        ranges: List<LongRange> = emptyList(),
        onProgress: (Int) -> Unit = {},
        isCancelled: () -> Boolean = { false },
    ): Result {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        var writer: WavWriter? = null
        var finished = false

        try {
            extractor.setDataSource(context, source, null)

            val track = findAudioTrack(extractor)
                ?: return Result.Failure("Video tidak punya trek audio")
            extractor.selectTrack(track)

            val format = extractor.getTrackFormat(track)
            val mime = format.getString(MediaFormat.KEY_MIME)
                ?: return Result.Failure("Format audio tidak dikenali")
            val totalUs =
                if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L

            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)

            val decoder = MediaCodec.createDecoderByType(mime)
            codec = decoder
            decoder.configure(format, null, null, 0)
            decoder.start()

            val w = WavWriter(output)
            writer = w

            val info = MediaCodec.BufferInfo()
            var inBuf = ShortArray(8192)
            var outBuf = ShortArray(8192)
            var lastPercent = -1
            val whole = ranges.isEmpty()
            val windows = if (whole) listOf(0L..Long.MAX_VALUE / 1000) else ranges
            val selectedUs = if (whole) totalUs else ranges.sumOf { it.last - it.first } * 1000
            var doneMs = 0L

            for ((index, window) in windows.withIndex()) {
                val startUs = window.first * 1000
                val endUs = window.last * 1000
                // Panjang tiap potongan di WAV harus tepat, supaya waktunya bisa dikembalikan.
                val target = if (whole) Long.MAX_VALUE
                else (doneMs + window.last - window.first) * PcmConverter.TARGET_RATE / 1000
                if (index > 0) decoder.flush()
                if (!whole) extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                var converter = PcmConverter(rate, channels)
                var inputDone = false
                var windowDone = false

                while (!windowDone) {
                    if (isCancelled()) return Result.Cancelled

                    if (!inputDone) {
                        val inIndex = decoder.dequeueInputBuffer(TIMEOUT_US)
                        if (inIndex >= 0) {
                            val inputBuffer = decoder.getInputBuffer(inIndex)!!
                            val size = extractor.readSampleData(inputBuffer, 0)
                            if (size < 0) {
                                decoder.queueInputBuffer(
                                    inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                                )
                                inputDone = true
                            } else {
                                decoder.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }

                    val outIndex = decoder.dequeueOutputBuffer(info, TIMEOUT_US)
                    when {
                        outIndex >= 0 -> {
                            val buf = decoder.getOutputBuffer(outIndex)
                            if (buf != null && info.size > 0) {
                                buf.position(info.offset)
                                buf.limit(info.offset + info.size)
                                val shorts = buf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                                val frames = shorts.remaining() / channels
                                // Buang bagian di luar rentang.
                                val pts = info.presentationTimeUs
                                val from = if (whole) 0L
                                else ((startUs - pts) * rate / 1_000_000).coerceIn(0L, frames.toLong())
                                val to = if (whole) frames.toLong()
                                else ((endUs - pts) * rate / 1_000_000).coerceIn(from, frames.toLong())
                                val n = ((to - from) * channels).toInt()
                                if (n > 0) {
                                    if (inBuf.size < n) inBuf = ShortArray(n)
                                    shorts.position((from * channels).toInt())
                                    shorts.get(inBuf, 0, n)
                                    val needed = converter.maxOutputSize(n / channels)
                                    if (outBuf.size < needed) outBuf = ShortArray(needed)
                                    val produced = converter.feed(inBuf, n, outBuf)
                                    w.write(outBuf, minOf(produced.toLong(), target - w.samplesWritten).toInt())
                                }
                                if (pts >= endUs) windowDone = true

                                if (selectedUs > 0 && pts >= 0) {
                                    val inWindow = (pts - startUs).coerceIn(0L, endUs - startUs)
                                    val p = ((doneMs * 1000 + inWindow) * 100 / selectedUs).toInt().coerceIn(0, 100)
                                    if (p != lastPercent) {
                                        lastPercent = p
                                        onProgress(p)
                                    }
                                }
                            }
                            decoder.releaseOutputBuffer(outIndex, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) windowDone = true
                        }

                        outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val f = decoder.outputFormat
                            if (f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                                f.getInteger(MediaFormat.KEY_PCM_ENCODING) != AudioFormat.ENCODING_PCM_16BIT
                            ) {
                                return Result.Failure("Decoder menghasilkan PCM selain 16-bit")
                            }
                            rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            converter = PcmConverter(rate, channels)
                        }
                    }
                }

                val tail = converter.flush(outBuf)
                w.write(outBuf, minOf(tail.toLong(), target - w.samplesWritten).toInt())
                if (!whole) {
                    // Bila suara lebih pendek dari rentang, sisanya diisi hening.
                    val silence = ShortArray(4096)
                    while (w.samplesWritten < target) {
                        w.write(silence, minOf(silence.size.toLong(), target - w.samplesWritten).toInt())
                    }
                    doneMs += window.last - window.first
                }
            }
            onProgress(100)

            finished = true
            return Result.Success(output, w.samplesWritten * 1000 / PcmConverter.TARGET_RATE)
        } catch (e: Exception) {
            return Result.Failure(e.message ?: e.javaClass.simpleName)
        } finally {
            try { codec?.stop() } catch (_: Exception) {}
            try { codec?.release() } catch (_: Exception) {}
            try { extractor.release() } catch (_: Exception) {}
            try { writer?.close() } catch (_: Exception) {}
            if (!finished) output.delete()
        }
    }

    private fun findAudioTrack(extractor: MediaExtractor): Int? {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)
            if (mime != null && mime.startsWith("audio/")) return i
        }
        return null
    }

    private companion object {
        const val TIMEOUT_US = 10_000L
    }
}
