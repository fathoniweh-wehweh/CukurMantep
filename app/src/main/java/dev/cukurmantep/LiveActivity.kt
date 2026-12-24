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
        setContentView(ScrollView(this).apply { addView(box) })
    }

    private fun begin(stream: Boolean) {
        if (stream && !address.text.toString().trim().startsWith("rtmp")) {
            address.error = "Isi alamat rtmp"
            return
        }
        val needed = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
            .filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (needed.isNotEmpty()) return requestPermissions(needed.toTypedArray(), 1)
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        streaming = stream
        startActivityForResult(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent(), 2)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode != 2 || resultCode != RESULT_OK || data == null) return
        val service = if (streaming) streamer!! else LiveService::class.java
        startForegroundService(
            Intent(this, service).putExtra("code", resultCode).putExtra("data", data)
                .putExtra("url", address.text.toString().trim()),
        )
        moveTaskToBack(true)
    }
}
