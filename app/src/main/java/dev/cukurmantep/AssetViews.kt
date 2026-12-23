package dev.cukurmantep

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.LruCache
import android.util.Size
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.Executors

/** Kotak aset bergambar dan gambar kecilnya. Hanya komponen bawaan Android. */
object AssetViews {
    private val PRIMARY = Color.parseColor("#00695C")
    private val BORDER = Color.parseColor("#DCE3E1")
    private val BACK = Color.parseColor("#E8EEEC")
    private val queue = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())
    /** Maksimal sekitar 8 MB, supaya ringan di RAM 4 GB. */
    private val cache = object : LruCache<String, Bitmap>(8 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
    }

    /** [mark] tampil bila tidak ada gambar kecil; [badge] penanda di pojok, mis. "Dipakai". */
    fun tile(
        context: Context, name: String, mark: String, uri: Uri?, bitmap: Bitmap?,
        badge: String?, selected: Boolean, onClick: () -> Unit,
    ): View {
        val symbol = TextView(context).apply {
            text = mark
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(PRIMARY)
        }
        val image = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        val frame = FrameLayout(context).apply {
            setBackgroundColor(BACK)
            addView(symbol, FrameLayout.LayoutParams(-1, -1))
            addView(image, FrameLayout.LayoutParams(-1, -1))
            if (badge != null) addView(TextView(context).apply {
                text = badge
                textSize = 11f
                setTextColor(Color.WHITE)
                setBackgroundColor(PRIMARY)
                setPadding(Ui.dp(context, 6), Ui.dp(context, 2), Ui.dp(context, 6), Ui.dp(context, 2))
            }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END))
        }
        if (bitmap != null) {
            image.setImageBitmap(bitmap)
            symbol.visibility = View.GONE
        } else if (uri != null) {
            load(context.applicationContext, uri) {
                image.setImageBitmap(it)
                symbol.visibility = View.GONE
            }
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val pad = Ui.dp(context, 4)
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = Ui.dp(context, 8).toFloat()
                setStroke(Ui.dp(context, if (selected) 3 else 1), if (selected) PRIMARY else BORDER)
            }
            addView(frame, LinearLayout.LayoutParams(-1, Ui.dp(context, 84)))
            addView(TextView(context).apply {
                text = name
                textSize = 12f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.MIDDLE
                gravity = Gravity.CENTER
                setPadding(0, Ui.dp(context, 4), 0, 0)
            })
            contentDescription = name
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }
    }

    private fun load(context: Context, uri: Uri, done: (Bitmap) -> Unit) {
        val key = uri.toString()
        cache.get(key)?.let { return done(it) }
        queue.execute {
            val bitmap = thumbnail(context, uri) ?: return@execute
            cache.put(key, bitmap)
            ui.post { done(bitmap) }
        }
    }

    private fun thumbnail(context: Context, uri: Uri): Bitmap? {
        val resolver = context.contentResolver
        runCatching { resolver.loadThumbnail(uri, Size(240, 240), null) }.getOrNull()?.let { return it }
        val type = resolver.getType(uri).orEmpty()
        return runCatching {
            if (type == "application/pdf") {
                resolver.openFileDescriptor(uri, "r")!!.use { fd ->
                    PdfRenderer(fd).use { pdf ->
                        pdf.openPage(0).use { page ->
                            Bitmap.createBitmap(240, 240 * page.height / page.width, Bitmap.Config.ARGB_8888).also {
                                it.eraseColor(Color.WHITE)
                                page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            }
                        }
                    }
                }
            } else if (type.startsWith("image/")) {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                resolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, bounds) }
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 480) sample *= 2
                val options = BitmapFactory.Options().apply { inSampleSize = sample }
                resolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, options) }
            } else null
        }.getOrNull()
    }
}
