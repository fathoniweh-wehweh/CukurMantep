package dev.cukurmantep

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** Gaya tampilan bersama, hanya komponen bawaan Android (tanpa library). */
object Ui {
    private val PRIMARY = Color.parseColor("#00695C")
    private val OFF = Color.parseColor("#C9D1CF")
    private val OFF_TEXT = Color.parseColor("#5A6663")
    private val BORDER = Color.parseColor("#DCE3E1")

    fun dp(context: Context, value: Int): Int = (value * context.resources.displayMetrics.density).toInt()

    /** Satu per layar untuk langkah berikutnya (main = true); sisanya bergaris tepi saja. */
    fun style(button: Button, main: Boolean) {
        if (button.tag == main) return
        button.tag = main
        val context = button.context
        val states = arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf())
        val shape = GradientDrawable().apply {
            cornerRadius = dp(context, 10).toFloat()
            color = ColorStateList(states, if (main) intArrayOf(OFF, PRIMARY) else intArrayOf(Color.TRANSPARENT, Color.WHITE))
            if (!main) setStroke(dp(context, 1), ColorStateList(states, intArrayOf(OFF, PRIMARY)))
        }
        val ripple = ColorStateList.valueOf(if (main) 0x40FFFFFF else 0x3000695C)
        button.background = RippleDrawable(ripple, shape, null)
        button.setTextColor(ColorStateList(states, intArrayOf(OFF_TEXT, if (main) Color.WHITE else PRIMARY)))
        button.isAllCaps = false
        // Layar kliping dibuat ringkas seperti editor; alat lain tetap seperti semula.
        val compact = context is MainActivity || context is LayoutActivity || context is CutActivity ||
            context is TranscribeActivity || context is RenderActivity || context is PlannerActivity ||
            context is SubtitleEditorActivity || context is ProjectListActivity
        button.textSize = if (compact) 13f else 16f
        button.stateListAnimator = null
        button.minHeight = dp(context, if (compact) 40 else 48)
        button.minimumHeight = button.minHeight
        val side = dp(context, if (compact) 10 else 12)
        val edge = dp(context, if (compact) 4 else 8)
        button.setPadding(side, edge, side, edge)
    }

    /** Bidang putih tanpa judul, gaya yang sama dengan kartu. */
    fun panel(context: Context): LinearLayout = LinearLayout(context).also { fillPanel(it) }

    private fun fillPanel(view: LinearLayout) {
        val context = view.context
        view.orientation = LinearLayout.VERTICAL
        view.background = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = dp(context, 12).toFloat()
            setStroke(dp(context, 1), BORDER)
        }
        val pad = dp(context, 14)
        view.setPadding(pad, pad, pad, pad)
    }

    /** Kartu putih berjudul untuk satu bagian layar. */
    fun card(context: Context, title: String, vararg views: View): LinearLayout = LinearLayout(context).apply {
        fillPanel(this)
        layoutParams = spaced(context, 12)
        addView(TextView(context).apply {
            text = title
            textSize = 17f
            setTextColor(PRIMARY)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        for (v in views) addView(v, spaced(context, 8, top = true))
    }

    private fun spaced(context: Context, gap: Int, top: Boolean = false) = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT,
    ).apply { if (top) topMargin = dp(context, gap) else bottomMargin = dp(context, gap) }
}
