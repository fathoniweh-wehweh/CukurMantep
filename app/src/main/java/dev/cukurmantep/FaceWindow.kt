package dev.cukurmantep

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Matrix
import android.graphics.PixelFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.*
import android.os.Handler
import android.os.Looper
import android.view.*

/** Jendela kamera depan yang melayang di atas aplikasi lain. Geser untuk pindah, tekan lama untuk berhenti. */
@SuppressLint("MissingPermission", "ClickableViewAccessibility")
class FaceWindow(private val context: Context, private val onStop: () -> Unit) {
    private val windows = context.getSystemService(WindowManager::class.java)
    private val view = TextureView(context)
    private var camera: CameraDevice? = null
    private var closed = false
    private val main = Handler(Looper.getMainLooper())

    private val prefs = context.getSharedPreferences("live", Context.MODE_PRIVATE)
    private var turned = -1

    @Suppress("DEPRECATION")
    private fun rotation() = windows.defaultDisplay.rotation

    /** Meluruskan gambar mengikuti putaran layar, ditambah koreksi manual lewat ketuk dua kali. */
    private fun straighten() {
        turned = rotation()
        val degrees = (360 - turned * 90 + prefs.getInt("putar", 0)) % 360
        val w = view.width.toFloat()
        val h = view.height.toFloat()
        if (w == 0f || h == 0f) return
        val matrix = Matrix()
        if (degrees % 180 != 0) matrix.postScale(h / w, w / h, w / 2, h / 2)
        matrix.postRotate(degrees.toFloat(), w / 2, h / 2)
        view.setTransform(matrix)
    }

    fun show() {
        val d = context.resources.displayMetrics.density
        val place = WindowManager.LayoutParams(
            (200 * d).toInt(), (150 * d).toInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.BOTTOM or Gravity.END; x = 24; y = 24 }
        val gesture = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onLongPress(e: MotionEvent) = onStop()
            override fun onDoubleTap(e: MotionEvent): Boolean {
                prefs.edit().putInt("putar", (prefs.getInt("putar", 0) + 90) % 360).apply()
                straighten()
                return true
            }
            override fun onScroll(a: MotionEvent?, b: MotionEvent, dx: Float, dy: Float): Boolean {
                place.x += dx.toInt()
                place.y += dy.toInt()
                windows.updateViewLayout(view, place)
                return true
            }
        })
        view.setOnTouchListener { _, event -> gesture.onTouchEvent(event) }
        view.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(s: SurfaceTexture, w: Int, h: Int) {
                straighten()
                open(s)
            }
            override fun onSurfaceTextureSizeChanged(s: SurfaceTexture, w: Int, h: Int) {}
            override fun onSurfaceTextureUpdated(s: SurfaceTexture) {
                if (rotation() != turned) straighten()
            }
            override fun onSurfaceTextureDestroyed(s: SurfaceTexture) = true
        }
        windows.addView(view, place)
    }

    private fun open(texture: SurfaceTexture) {
        val manager = context.getSystemService(CameraManager::class.java)
        val id = manager.cameraIdList.firstOrNull {
            manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT
        } ?: manager.cameraIdList.firstOrNull() ?: return
        texture.setDefaultBufferSize(640, 480)
        val surface = Surface(texture)
        runCatching {
            manager.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(device: CameraDevice) {
                    if (closed) return device.close()
                    camera = device
                    val request = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply { addTarget(surface) }
                    @Suppress("DEPRECATION")
                    device.createCaptureSession(listOf(surface), object : CameraCaptureSession.StateCallback() {
                        override fun onConfigured(session: CameraCaptureSession) {
                            runCatching { session.setRepeatingRequest(request.build(), null, main) }
                        }
                        override fun onConfigureFailed(session: CameraCaptureSession) {}
                    }, main)
                }
                override fun onDisconnected(device: CameraDevice) = device.close()
                override fun onError(device: CameraDevice, error: Int) = device.close()
            }, main)
        }
    }

    fun close() {
        closed = true
        camera?.close()
        runCatching { windows.removeView(view) }
    }
}
