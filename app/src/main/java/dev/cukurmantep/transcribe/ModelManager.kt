package dev.cukurmantep.transcribe

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * Mengunduh dan memverifikasi model Whisper ke [dir] (mis. `filesDir/models`).
 *
 * - Unduhan ditulis ke `<nama>.part`, dilanjutkan (resume) jika terputus.
 * - Setelah selesai, SHA-256 dicek. Cocok -> di-rename ke nama final. Tidak cocok -> dihapus.
 * - File dengan nama final hanya ada jika sudah terverifikasi.
 * - Hanya HTTPS.
 *
 * Fungsi [ensure] memblokir; panggil dari thread latar belakang.
 */
class ModelManager(
    private val dir: File,
    private val source: HttpSource = UrlConnectionSource(),
) {

    sealed interface Result {
        data class Ready(val file: File) : Result
        data class Failure(val reason: String) : Result
        object Cancelled : Result
    }

    fun fileFor(spec: ModelSpec): File = File(dir, spec.fileName)

    fun isInstalled(spec: ModelSpec): Boolean {
        val f = fileFor(spec)
        return f.isFile && f.length() >= spec.approxSizeBytes * 9 / 10
    }

    fun delete(spec: ModelSpec) {
        fileFor(spec).delete()
        partFor(spec).delete()
    }

    fun ensure(
        spec: ModelSpec,
        onProgress: (downloaded: Long, total: Long) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false },
    ): Result {
        if (!spec.url.startsWith("https://")) return Result.Failure("URL model harus https")
        if (!dir.isDirectory && !dir.mkdirs()) return Result.Failure("Tidak bisa membuat folder model")

        val target = fileFor(spec)
        if (isInstalled(spec)) return Result.Ready(target)

        val part = partFor(spec)
        try {
            var offset = if (part.isFile) part.length() else 0L
            if (dir.usableSpace < spec.approxSizeBytes * 3 / 2 - offset) {
                return Result.Failure("Ruang penyimpanan tidak cukup")
            }

            source.open(spec.url, offset).use { r ->
                when (r.status) {
                    // Server mengirim ulang dari awal (tidak mendukung resume).
                    200 -> offset = 0L
                    206 -> Unit
                    // Offset sudah di ujung file: anggap .part lengkap, lanjut verifikasi.
                    416 -> Unit
                    else -> return Result.Failure("Server membalas HTTP ${r.status}")
                }

                if (r.status != 416) {
                    val body = r.body ?: return Result.Failure("Respons server kosong")
                    FileOutputStream(part, offset > 0).use { out ->
                        val buf = ByteArray(BUFFER_SIZE)
                        var done = offset
                        onProgress(done, r.totalLength)
                        while (true) {
                            if (isCancelled()) return Result.Cancelled
                            val n = body.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            onProgress(done, r.totalLength)
                        }
                    }
                    if (r.totalLength > 0 && part.length() != r.totalLength) {
                        return Result.Failure("Unduhan terputus sebelum selesai")
                    }
                }
            }

            if (!part.isFile) return Result.Failure("Berkas unduhan tidak ditemukan")
            if (!sha256Of(part).equals(spec.sha256, ignoreCase = true)) {
                part.delete()
                return Result.Failure("Checksum model tidak cocok, unduhan dihapus")
            }
            Files.move(part.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            return Result.Ready(target)
        } catch (e: IOException) {
            // .part sengaja dibiarkan supaya bisa dilanjutkan.
            return Result.Failure(e.message ?: e.javaClass.simpleName)
        }
    }

    private fun partFor(spec: ModelSpec) = File(dir, spec.fileName + ".part")

    private fun sha256Of(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(BUFFER_SIZE)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val BUFFER_SIZE = 64 * 1024
    }
}
