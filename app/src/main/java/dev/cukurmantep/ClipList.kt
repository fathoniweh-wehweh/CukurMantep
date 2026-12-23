package dev.cukurmantep

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.ListView
import android.widget.TextView

/** Daftar klip setinggi tiga baris yang bisa digulir; satu klip terpilih. */
class ClipList(context: Context, onPick: (Int) -> Unit) : ListView(context) {

    private val rows = object : ArrayAdapter<String>(context, android.R.layout.simple_list_item_single_choice) {
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
            super.getView(position, convertView, parent).also {
                (it as TextView).apply {
                    textSize = 14f
                    maxLines = 1
                }
            }
    }

    init {
        adapter = rows
        choiceMode = CHOICE_MODE_SINGLE
        setOnItemClickListener { _, _, position, _ -> onPick(position) }
    }

    fun show(labels: List<String>, selected: Int) {
        rows.setNotifyOnChange(false)
        rows.clear()
        rows.addAll(labels)
        rows.notifyDataSetChanged()
        clearChoices()
        if (selected in labels.indices) setItemChecked(selected, true)
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val height = Ui.dp(context, 48) * ROWS + dividerHeight * (ROWS - 1)
        super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
    }

    // Di dalam layar yang juga bisa digulir, jari di daftar menggulir daftarnya.
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) parent?.requestDisallowInterceptTouchEvent(true)
        return super.dispatchTouchEvent(event)
    }

    private companion object {
        const val ROWS = 3
    }
}
