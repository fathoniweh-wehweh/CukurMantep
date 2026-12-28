package dev.cukurmantep

import android.app.Activity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup

/** Modul tarik aset dengan jari, dipakai editor video dan Bingkai. Ketuk tetap sebagai ketuk. */
object AssetDrag {
    fun attach(
        activity: Activity, source: View, makeGhost: () -> View, enabled: () -> Boolean = { true },
        onTap: () -> Unit, onOver: (Float, Float) -> Unit, onDrop: (Float, Float) -> Unit, onCancel: () -> Unit,
    ) {
        val slop = ViewConfiguration.get(activity).scaledTouchSlop
        val size = Ui.dp(activity, 72)
        var startX = 0f
        var startY = 0f
        var ghost: View? = null
        fun clear() {
            ghost?.let { (it.parent as? ViewGroup)?.removeView(it) }
            ghost = null
        }
        source.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.rawX
                    startY = event.rawY
                    view.parent.requestDisallowInterceptTouchEvent(true)
                }
                MotionEvent.ACTION_MOVE -> {
                    val root = activity.window.decorView as ViewGroup
                    val far = kotlin.math.hypot(event.rawX - startX, event.rawY - startY) > slop
                    if (ghost == null && far && enabled()) {
                        ghost = makeGhost().apply {
                            setBackgroundColor(0xFF0F4F4A.toInt())
                            alpha = 0.85f
                        }
                        root.addView(ghost, ViewGroup.LayoutParams(size, size))
                    }
                    ghost?.let {
                        val at = IntArray(2)
                        root.getLocationOnScreen(at)
                        // Bayangan di atas jari supaya titik lepasnya kelihatan.
                        it.x = event.rawX - at[0] - size / 2
                        it.y = event.rawY - at[1] - size
                        onOver(event.rawX, event.rawY)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (ghost == null) onTap()
                    else {
                        clear()
                        onDrop(event.rawX, event.rawY)
                    }
                }
                MotionEvent.ACTION_CANCEL -> {
                    clear()
                    onCancel()
                }
            }
            true
        }
    }
}
