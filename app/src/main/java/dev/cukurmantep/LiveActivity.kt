package dev.cukurmantep

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.*

/** Tombol mulai untuk wajah melayang + rekam layar (dan siaran, bila tahap 2 sudah dipasang). */
class LiveActivity : Activity() {
    private lateinit var address: EditText
    private var streaming = false
    private lateinit var status: TextView
    private val streamer: Class<*>? = runCatching { Class.forName("dev.cukurmantep.StreamService") }.getOrNull()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Wajah melayang"
        address = EditText(this).apply { hint = "rtmp://alamat-server/kunci-siaran"; isSingleLine = true }
        fun button(label: String, action: () -> Unit) = Button(this).apply {
            text = label
            Ui.style(this, true)
            setOnClickListener { action() }
        }
        val pad = Ui.dp(this, 16)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            val info = TextView(this@LiveActivity).apply {
                text = "Pakai posisi mendatar. Berhenti: tekan lama jendela wajah, atau tombol di notifikasi."
            }
            addView(Ui.card(this@LiveActivity, "Rekam layar", info, button("Mulai rekam") { begin(false) }))
            if (streamer != null) {
                addView(Ui.card(this@LiveActivity, "Siaran langsung", address, button("Mulai siaran") { begin(true) }))
            }
        }
        status = TextView(this).apply { textSize = 16f }
        box.addView(Ui.card(this, "Status", status, button("Buka izin aplikasi") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }))
        setContentView(ScrollView(this).apply { addView(box) })
    }

    private fun granted(name: String) = checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED

    private fun report(step: String) {
        fun mark(ok: Boolean) = if (ok) "sudah" else "BELUM"
        status.text = "Izin kamera: ${mark(granted(Manifest.permission.CAMERA))}\n" +
            "Izin mikrofon: ${mark(granted(Manifest.permission.RECORD_AUDIO))}\n" +
            "Izin tampil di atas aplikasi lain: ${mark(Settings.canDrawOverlays(this))}\n" +
            "Langkah terakhir: $step"
    }

    override fun onResume() {
        super.onResume()
        report(getSharedPreferences("live", MODE_PRIVATE).getString("status", "belum mulai")!!)
    }

    private fun note(step: String) {
        getSharedPreferences("live", MODE_PRIVATE).edit().putString("status", step).apply()
        report(step)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
            note("izin diberikan, tekan Mulai sekali lagi")
        } else {
            note("izin ditolak. Tekan Buka izin aplikasi, lalu izinkan Kamera dan Mikrofon")
        }
    }

    private fun begin(stream: Boolean) {
        if (stream && !address.text.toString().trim().startsWith("rtmp")) {
            address.error = "Isi alamat rtmp"
            note("alamat siaran belum diisi")
            return
        }
        val needed = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
            .filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (needed.isNotEmpty()) return requestPermissions(needed.toTypedArray(), 1)
        if (!Settings.canDrawOverlays(this)) {
            note("menunggu izin tampil di atas aplikasi lain")
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        streaming = stream
        note("meminta izin rekam layar")
        startActivityForResult(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent(), 2)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode != 2) return
        if (resultCode != RESULT_OK || data == null) return note("izin rekam layar dibatalkan")
        note("menyalakan layanan")
        val service = if (streaming) streamer!! else LiveService::class.java
        try {
            startForegroundService(
                Intent(this, service).putExtra("code", resultCode).putExtra("data", data)
                    .putExtra("url", address.text.toString().trim()),
            )
            moveTaskToBack(true)
        } catch (e: Exception) {
            note("layanan gagal dinyalakan: ${e.message}")
        }
    }
}
