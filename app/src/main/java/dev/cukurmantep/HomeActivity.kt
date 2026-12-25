package dev.cukurmantep

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Layar pembuka: pilih mau mengerjakan apa. */
class HomeActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "CukurMantep"
        ProjectLibrary.prepare(this)

        val pad = Ui.dp(this, 16)
        val tiles = listOf(
            tile("Proyek kliping", "Klip kampanye", "#00695C", editor = false),
            tile("Editor video", "Potong dan teks", "#283593", editor = true),
            tile(
                "Rekam audio", "Rekam dan efek suara", "#6A1B9A", editor = false,
                target = Intent(this, AudioActivity::class.java),
            ),
            tile(
                "Kamera", "Filter dan avatar", "#AD1457", editor = false,
                target = Intent(this, WebcamActivity::class.java),
            ),
            tile(
                "Edit foto", "Potong, spidol, cahaya", "#2E7D32", editor = false,
                target = Intent(this, PhotoActivity::class.java),
            ),
            soon("Konverter", "#E65100"),
        )
        // Tablet dan layar mendatar: 3 kolom. HP tegak: 2 kolom.
        val columns = if (resources.configuration.screenWidthDp >= 600) 3 else 2
        val side = (resources.displayMetrics.widthPixels - pad * 2) / columns - pad / 2
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        tiles.chunked(columns).forEach { group ->
            val row = LinearLayout(this)
            group.forEach {
                row.addView(it, LinearLayout.LayoutParams(side, side).apply { setMargins(pad / 4, pad / 4, pad / 4, pad / 4) })
            }
            box.addView(row)
        }
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            addView(box)
        })
    }

    /** Kotak untuk fitur yang belum dibuat. */
    private fun soon(name: String, color: String): View =
        tile(name, "Belum aktif", color, editor = false).apply {
            alpha = 0.5f
            setOnClickListener {
                Toast.makeText(this@HomeActivity, "$name belum dibuat.", Toast.LENGTH_SHORT).show()
            }
        }

    private fun tile(
        name: String, info: String, color: String, editor: Boolean, target: Intent? = null,
    ): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            val pad = Ui.dp(this@HomeActivity, 20)
            setPadding(pad, pad, pad, pad)
            val shape = GradientDrawable().apply {
                setColor(Color.parseColor(color))
                cornerRadius = Ui.dp(this@HomeActivity, 16).toFloat()
            }
            background = RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), shape, null)
            addView(line(name, 24f).apply { typeface = Typeface.DEFAULT_BOLD })
            addView(line(info, 14f))
            setOnClickListener {
                startActivity(
                    target ?: Intent(this@HomeActivity, ProjectListActivity::class.java)
                        .putExtra(ProjectListActivity.EXTRA_EDITOR, editor),
                )
            }
        }

    private fun line(value: String, size: Float) = TextView(this).apply {
        text = value
        textSize = size
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
    }
}
