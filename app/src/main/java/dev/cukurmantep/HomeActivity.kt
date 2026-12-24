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

/** Layar pembuka: pilih mau mengerjakan apa. */
class HomeActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "CukurMantep"
        ProjectLibrary.prepare(this)

        val pad = Ui.dp(this, 16)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            addView(tile(
                "Proyek kliping", "Klip sesuai aturan pemilik kampanye", "#00695C", editor = false,
            ))
            addView(tile(
                "Editor video", "Potong, subtitle, dan teks. Tanpa aturan kampanye", "#283593", editor = true,
            ))
            addView(tile(
                "Rekam audio", "Rekam suaramu sendiri", "#6A1B9A", editor = false,
                target = Intent(this@HomeActivity, AudioActivity::class.java),
            ))
        }
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            isFillViewport = true
            addView(box)
        })
    }

    private fun tile(
        name: String, info: String, color: String, editor: Boolean, target: Intent? = null,
    ): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            val pad = Ui.dp(this@HomeActivity, 20)
            setPadding(pad, pad, pad, pad)
            minimumHeight = Ui.dp(this@HomeActivity, 130)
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
            layoutParams = LinearLayout.LayoutParams(-1, 0, 1f).apply { bottomMargin = pad }
        }

    private fun line(value: String, size: Float) = TextView(this).apply {
        text = value
        textSize = size
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
    }
}
