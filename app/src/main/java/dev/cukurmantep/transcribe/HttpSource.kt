package dev.cukurmantep.transcribe

import java.io.Closeable
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** Sumber unduhan, dipisahkan dari [ModelManager] supaya bisa diganti tiruan di unit test. */
interface HttpSource {

    /**
     * [status]: kode HTTP. [totalLength]: ukuran total file (bukan hanya bagian yang dikirim),
     * atau -1 jika tidak diketahui. [body]: null jika tidak ada isi yang boleh dibaca.
     */
    class Response(
        val status: Int,
        val totalLength: Long,
        val body: InputStream?,
        private val onClose: () -> Unit = {},
    ) : Closeable {
        override fun close() {
            try { body?.close() } catch (_: Exception) {}
            onClose()
        }
    }

    /** Membuka [url] mulai dari byte [rangeStart] (0 = dari awal). Boleh melempar IOException. */
    fun open(url: String, rangeStart: Long): Response
}

/** Implementasi nyata berbasis HttpURLConnection (tanpa library tambahan, ukuran APK tetap kecil). */
class UrlConnectionSource(
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 30_000,
) : HttpSource {

    override fun open(url: String, rangeStart: Long): HttpSource.Response {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = connectTimeoutMs
        conn.readTimeout = readTimeoutMs
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("Accept-Encoding", "identity")
        if (rangeStart > 0) conn.setRequestProperty("Range", "bytes=$rangeStart-")

        val status = conn.responseCode
        val total = when (status) {
            200 -> conn.contentLengthLong
            206 -> conn.getHeaderField("Content-Range")
                ?.substringAfterLast('/')?.toLongOrNull() ?: -1L
            else -> -1L
        }
        val body = if (status == 200 || status == 206) conn.inputStream else null
        return HttpSource.Response(status, total, body) { conn.disconnect() }
    }
}
