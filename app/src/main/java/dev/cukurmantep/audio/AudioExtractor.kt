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

            var converter = PcmConverter(
                format.getInteger(MediaFormat.KEY_SAMPLE_RATE),
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT),
            )

            val decoder = MediaCodec.createDecoderByType(mime)
            codec = decoder
            decoder.configure(format, null, null, 0)
            decoder.start()

            val w = WavWriter(output)
            writer = w

            val info = MediaCodec.BufferInfo()
            var inBuf = ShortArray(8192)
            var outBuf = ShortArray(8192)
            var inputDone = false
            var outputDone = false
            var lastPercent = -1

            while (!outputDone) {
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
                            val n = shorts.remaining()
                            if (inBuf.size < n) inBuf = ShortArray(n)
                            shorts.get(inBuf, 0, n)

                            val needed = converter.maxOutputSize(n / converter.channels)
                            if (outBuf.size < needed) outBuf = ShortArray(needed)
                            val produced = converter.feed(inBuf, n, outBuf)
                            w.write(outBuf, produced)
                        }
                        decoder.releaseOutputBuffer(outIndex, false)

                        if (totalUs > 0 && info.presentationTimeUs >= 0) {
                            val p = (info.presentationTimeUs * 100 / totalUs).toInt().coerceIn(0, 100)
                            if (p != lastPercent) {
                                lastPercent = p
                                onProgress(p)
                            }
                        }
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            outputDone = true
                        }
                    }

                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val f = decoder.outputFormat
                        if (f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            f.getInteger(MediaFormat.KEY_PCM_ENCODING) != AudioFormat.ENCODING_PCM_16BIT
                        ) {
                            return Result.Failure("Decoder menghasilkan PCM selain 16-bit")
                        }
                        converter = PcmConverter(
                            f.getInteger(MediaFormat.KEY_SAMPLE_RATE),
                            f.getInteger(MediaFormat.KEY_CHANNEL_COUNT),
                        )
                    }
                }
            }

            val tail = converter.flush(outBuf)
            w.write(outBuf, tail)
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
