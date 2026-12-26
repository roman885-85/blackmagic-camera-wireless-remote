// Живе відео на Android: камери самого пристрою (Camera2; зовнішні — якщо їх показує сама система) і USB-карти
// захоплення та веб-камери (UVC) через бібліотеку UVCAndroid: телефони такі пристрої як камери зазвичай не показують.
// Картинка — TextureView (під напівпрозорими блоками вкладки це працює, на відміну від SurfaceView).
package ua.bmpcc.control

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.display.DisplayManager
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Handler
import android.os.Looper
import android.util.Size
import android.view.Surface
import android.view.TextureView
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.herohan.uvcapp.CameraException
import com.herohan.uvcapp.CameraHelper
import com.herohan.uvcapp.ICameraHelper
import ua.bmpcc.control.ui.VideoBackend
import ua.bmpcc.control.ui.VideoDevice
import ua.bmpcc.control.ui.VideoMode
import ua.bmpcc.control.ui.VideoSession
import ua.bmpcc.control.ui.s
import com.serenegiant.usb.Size as UvcSize

class AndroidVideo(private val activity: ComponentActivity) : VideoBackend {
    private val cameras by lazy { activity.getSystemService(Context.CAMERA_SERVICE) as CameraManager }
    private val usb by lazy { activity.getSystemService(Context.USB_SERVICE) as UsbManager }
    private val usbModes = HashMap<String, List<VideoMode>>()      // режими USB-пристрою відомі лише після відкриття
    private var changed: (() -> Unit)? = null
    private var requests = 0

    override val hint: String get() = "v_pick_hint_m"
    override fun onListChanged(cb: () -> Unit) { changed = cb }

    override suspend fun devices(): List<VideoDevice> =
        usbDevices().map { (key, d) -> VideoDevice(key, "usb", d.productName?.trim().orEmpty().ifEmpty { s("v_usb") }, "USB", modes = usbModes[key].orEmpty()) } + ownCameras()

    override fun open(device: VideoDevice, mode: String, maxWidth: Int): VideoSession =
        (if (device.kind == "usb") UvcSession(device.id, mode, maxWidth) else CameraSession(device.id.substringAfter(':'), mode, maxWidth)).also { it.begin() }

    // ---- переліки ----------------------------------------------------------------------------------------------
    private fun usbDevices(): List<Pair<String, UsbDevice>> = runCatching {
        val seen = HashMap<String, Int>()
        usb.deviceList.values.filter { d -> d.deviceClass == UsbConstants.USB_CLASS_VIDEO || (0 until d.interfaceCount).any { d.getInterface(it).interfaceClass == UsbConstants.USB_CLASS_VIDEO } }
            .sortedBy { it.deviceName }.map { d ->
                val base = "usb:%04x:%04x".format(d.vendorId, d.productId)      // ключ переживає перепідключення
                val n = (seen[base] ?: 0) + 1; seen[base] = n
                (if (n == 1) base else "$base:$n") to d
            }
    }.getOrDefault(emptyList())

    private fun ownCameras(): List<VideoDevice> = runCatching {
        val list = cameras.cameraIdList.mapNotNull { id ->
            runCatching {
                val c = cameras.getCameraCharacteristics(id)
                val name = s(when (c.get(CameraCharacteristics.LENS_FACING)) {
                    CameraCharacteristics.LENS_FACING_BACK -> "v_cam_back"
                    CameraCharacteristics.LENS_FACING_FRONT -> "v_cam_front"
                    else -> "v_cam_ext"
                })
                VideoDevice("cam:$id", "camera", name, modes = sizes(c).map { VideoMode("${it.width}x${it.height}", "${it.width}×${it.height}") })
            }.getOrNull()
        }
        list.map { d -> if (list.count { it.name == d.name } > 1) d.copy(name = "${d.name} ${d.id.substringAfter(':')}") else d }
    }.getOrDefault(emptyList())

    private fun sizes(c: CameraCharacteristics): List<Size> =
        c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)?.getOutputSizes(SurfaceTexture::class.java)
            ?.filter { it.width in 640..1920 && it.height <= 1440 }?.sortedByDescending { it.width * it.height }.orEmpty()

    /** «Авто»: найбільший 16:9 не ширший за вибрану ширину кадру, інакше — найбільший з тих, що вміщаються. */
    private fun <T> auto(all: List<T>, maxWidth: Int, w: (T) -> Int, h: (T) -> Int, extra: (T) -> Int = { 0 }): T? {
        val limit = if (maxWidth <= 0) 1920 else maxWidth
        val fits = all.filter { w(it) <= limit }.ifEmpty { listOfNotNull(all.minByOrNull { w(it) }) }
        val wide = fits.filter { w(it) * 9 == h(it) * 16 }.ifEmpty { fits }
        return wide.maxWithOrNull(compareBy<T> { w(it) * h(it) }.thenBy { extra(it) })
    }

    private fun withCameraPermission(result: (Boolean) -> Unit) {
        if (activity.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) return result(true)
        var launcher: ActivityResultLauncher<String>? = null
        launcher = activity.activityResultRegistry.register("bmpcc-camera-${++requests}", ActivityResultContracts.RequestPermission()) { ok -> launcher?.unregister(); result(ok) }
        launcher.launch(Manifest.permission.CAMERA)
    }

    // ---- сеанс ---------------------------------------------------------------------------------------------------
    private abstract inner class Session : VideoSession, DefaultLifecycleObserver {
        final override var state by mutableStateOf("permission"); protected set
        final override var error by mutableStateOf(""); private set
        final override var format by mutableStateOf(""); private set
        final override var aspect by mutableFloatStateOf(0f)
        protected val main = Handler(Looper.getMainLooper())
        protected var texture: SurfaceTexture? = null
        protected var w = 0                       // розмір кадру пристрою
        protected var h = 0
        private var granted = false
        protected var active = true; private set  // програма на екрані
        protected var closed = false; private set
        var view: Preview? = null
        private var frames = 0
        private var quiet = 0
        private val tick = object : Runnable {    // раз на секунду: скільки кадрів прийшло насправді
            override fun run() {
                if (closed) return
                if (active && (state == "running" || state == "nosignal")) {
                    if (frames > 0) { quiet = 0; state = "running"; format = "$w×$h · $frames" } else if (++quiet >= 3) state = "nosignal"
                }
                frames = 0
                main.postDelayed(this, 1000)
            }
        }

        fun begin() {
            activity.lifecycle.addObserver(this)
            withCameraPermission { ok ->
                if (closed) return@withCameraPermission
                if (!ok) fail("denied") else { granted = true; state = "starting"; start() }
            }
            main.postDelayed(tick, 1000)
        }
        protected fun fail(code: String) { error = code; state = "error" }
        protected abstract fun start()                    // відкрити пристрій (поверхні може ще не бути)
        protected abstract fun surfaceReady()             // є і пристрій, і поверхня — пустити в неї картинку
        protected abstract fun surfaceGone()
        protected abstract fun release()                  // відпустити пристрій
        /** Кадр у природній орієнтації пристрою (ширина, висота). */
        abstract fun content(): Pair<Int, Int>?
        /** На скільки чвертей повернутий екран відносно кадру. */
        open fun turns(displayRotation: Int): Int = 0

        fun attach(t: SurfaceTexture) { if (texture != null && texture !== t) surfaceGone(); texture = t; if (granted && active) surfaceReady() }
        fun resized(t: SurfaceTexture) { if (texture === t && w > 0) t.setDefaultBufferSize(w, h) }
        fun detach(t: SurfaceTexture) { if (texture === t) { surfaceGone(); texture = null } }
        fun frame() { frames++; if (state == "starting") { state = "running"; format = "$w×$h" } }

        // Програму згорнули — камеру відпускаємо; повернулися — відкриваємо знову
        override fun onStop(owner: LifecycleOwner) { if (active) { active = false; release() } }
        override fun onStart(owner: LifecycleOwner) { if (!active) { active = true; if (granted && !closed && state != "error") { state = "starting"; start() } } }

        override fun close() {
            if (closed) return
            closed = true
            activity.lifecycle.removeObserver(this); main.removeCallbacks(tick); release()
        }

        @Composable
        override fun Picture(modifier: Modifier, fill: Boolean) {
            AndroidView(factory = { Preview(it, this) }, modifier = modifier, update = { it.fill = fill; it.fit() })
        }
    }

    // ---- камери самого пристрою (Camera2) --------------------------------------------------------------------------
    private inner class CameraSession(private val id: String, mode: String, maxWidth: Int) : Session() {
        private val chars = runCatching { cameras.getCameraCharacteristics(id) }.getOrNull()
        private val orientation = chars?.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
        private val external = chars?.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_EXTERNAL
        private val size: Size? = chars?.let { c -> sizes(c).let { all -> all.firstOrNull { "${it.width}x${it.height}" == mode } ?: auto(all, maxWidth, { it.width }, { it.height }) } }
        private var device: CameraDevice? = null
        private var capture: CameraCaptureSession? = null
        private var surface: Surface? = null
        private var opening = false

        init { size?.let { w = it.width; h = it.height } }

        override fun content(): Pair<Int, Int>? = size?.let { if (!external && orientation % 180 != 0) it.height to it.width else it.width to it.height }
        override fun turns(displayRotation: Int): Int = if (external) 0 else displayRotation

        @SuppressLint("MissingPermission")            // дозвіл перевірено в begin()
        override fun start() {
            if (size == null) return fail("gone")
            if (device != null) return surfaceReady()
            if (opening) return
            opening = true
            val callback = object : CameraDevice.StateCallback() {
                override fun onOpened(d: CameraDevice) { opening = false; if (closed || !active) { d.close(); return }; device = d; surfaceReady() }
                override fun onDisconnected(d: CameraDevice) {          // зовнішню вийняли або камеру забрала інша програма
                    d.close(); opening = false; device = null; capture = null
                    if (!closed && active) fail(if (external) "gone" else "busy")
                }
                override fun onError(d: CameraDevice, code: Int) {
                    d.close(); opening = false; device = null; capture = null
                    if (!closed) fail(if (code == ERROR_CAMERA_IN_USE || code == ERROR_MAX_CAMERAS_IN_USE) "busy" else if (code == ERROR_CAMERA_DISABLED) "denied" else "start")
                }
            }
            runCatching { cameras.openCamera(id, callback, main) }.onFailure {
                opening = false
                fail(if (it is CameraAccessException && it.reason == CameraAccessException.CAMERA_IN_USE) "busy" else "start")
            }
        }

        @Suppress("DEPRECATION")                       // новий спосіб — лише з Android 9, а підтримуємо з 8
        override fun surfaceReady() {
            val d = device ?: return; val t = texture ?: return; val sz = size ?: return
            surfaceGone()
            t.setDefaultBufferSize(sz.width, sz.height)
            val out = Surface(t); surface = out
            val callback = object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(cs: CameraCaptureSession) {
                    if (device !== d || surface !== out) return
                    capture = cs
                    runCatching {
                        val request = d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
                        request.addTarget(out); request.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                        cs.setRepeatingRequest(request.build(), null, main)
                    }.onFailure { fail("start") }
                }
                override fun onConfigureFailed(cs: CameraCaptureSession) { if (surface === out) fail("mode") }
            }
            runCatching { d.createCaptureSession(listOf(out), callback, main) }.onFailure { fail("start") }
        }

        override fun surfaceGone() { runCatching { capture?.close() }; capture = null; surface?.release(); surface = null }
        // [opening] не скидаємо: відкриття ще в дорозі — його відповідь прийде й закриє зайве. Інакше швидке «згорнули — повернулися»
        // відкривало камеру двічі, і перша картинка гасла з «камеру забрала інша програма».
        override fun release() { surfaceGone(); runCatching { device?.close() }; device = null }
    }

    // ---- USB-карти захоплення й веб-камери (UVC) -----------------------------------------------------------------
    private inner class UvcSession(private val key: String, private val mode: String, private val maxWidth: Int) : Session() {
        private var helper: CameraHelper? = null
        private var selected: String? = null           // системне ім’я вибраного пристрою (щоб дозвіл не питати двічі)
        private var opened = false
        private var added: SurfaceTexture? = null

        override fun content(): Pair<Int, Int>? = if (w > 0) w to h else null

        private fun mine(): UsbDevice? = usbDevices().firstOrNull { it.first == key }?.second
        private fun select(c: CameraHelper, d: UsbDevice) {
            if (selected == d.deviceName) return
            selected = d.deviceName
            runCatching { c.selectDevice(d) }.onFailure { fail("start") }     // тут система питає дозвіл на USB-пристрій
        }

        override fun start() {
            if (helper != null) return
            if (mine() == null) return fail("gone")
            val c = runCatching { CameraHelper() }.getOrNull() ?: return fail("start")
            helper = c
            c.setStateCallback(object : ICameraHelper.StateCallback {
                override fun onAttach(device: UsbDevice) { if (helper === c && device.deviceName == mine()?.deviceName) select(c, device) }
                override fun onDeviceOpen(device: UsbDevice, isFirstOpen: Boolean) { if (helper === c) runCatching { c.openCamera() }.onFailure { fail("start") } }
                override fun onCameraOpen(device: UsbDevice) { if (helper === c) cameraOpened(c) }
                override fun onCameraClose(device: UsbDevice) { if (helper === c) { opened = false; added = null } }
                override fun onDeviceClose(device: UsbDevice) {}
                override fun onDetach(device: UsbDevice) { if (helper === c && device.deviceName == selected) { release(); fail("gone") } }
                override fun onCancel(device: UsbDevice) { if (helper === c) fail("usb") }
                override fun onError(device: UsbDevice, e: CameraException) { if (helper === c) fail(if (e.code == CameraException.CAMERA_OPEN_ERROR_BUSY) "busy" else "start") }
            })
            // уже під’єднаний пристрій бібліотека не завжди повідомляє сама
            main.postDelayed({ if (helper === c && selected == null) mine()?.let { select(c, it) } }, 800)
        }

        private fun id(z: UvcSize) = "${z.width}x${z.height}@${z.fps}:${z.type}"
        private fun label(z: UvcSize) = "${z.width}×${z.height} · ${z.fps} · " + if (z.type == 6 || z.type == 7) "MJPEG" else "YUY2"

        private fun cameraOpened(c: CameraHelper) {
            opened = true
            val all = runCatching { c.supportedSizeList }.getOrNull().orEmpty()
            val modes = all.sortedWith(compareByDescending<UvcSize> { it.width * it.height }.thenByDescending { it.fps }).map { VideoMode(id(it), label(it)) }.distinctBy { it.id }
            val pick = all.firstOrNull { id(it) == mode } ?: auto(all, maxWidth, { it.width }, { it.height }, { it.fps })
            if (pick != null) runCatching { c.previewSize = pick }
            val now = runCatching { c.previewSize }.getOrNull()
            w = now?.width ?: 0; h = now?.height ?: 0
            if (runCatching { c.startPreview() }.isFailure) return fail("start")
            surfaceReady(); view?.fit()
            if (modes.isNotEmpty() && usbModes[key] != modes) { usbModes[key] = modes; changed?.invoke() }
        }

        override fun surfaceReady() {
            val c = helper ?: return; val t = texture ?: return
            if (!opened || w == 0 || added === t) return
            t.setDefaultBufferSize(w, h)
            if (runCatching { c.addSurface(t, false) }.isSuccess) added = t else fail("start")
        }

        override fun surfaceGone() { val t = added ?: return; added = null; runCatching { helper?.removeSurface(t) } }
        override fun release() { surfaceGone(); val c = helper; helper = null; opened = false; selected = null; runCatching { c?.release() } }
    }

    // ---- картинка ------------------------------------------------------------------------------------------------
    @SuppressLint("ViewConstructor")
    private inner class Preview(context: Context, private val session: Session) : TextureView(context), TextureView.SurfaceTextureListener, DisplayManager.DisplayListener {
        var fill = false
        private val displays = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager

        init { isOpaque = false; surfaceTextureListener = this; session.view = this }

        /** TextureView розтягує кадр на всю себе — повертаємо пропорції, вписуємо (чи заповнюємо) і враховуємо поворот. */
        fun fit() {
            val (cw, ch) = session.content() ?: return
            val vw = width.toFloat(); val vh = height.toFloat()
            if (vw <= 0f || vh <= 0f) return
            val r = session.turns(display?.rotation ?: Surface.ROTATION_0)
            val dw = if (r % 2 == 0) cw else ch; val dh = if (r % 2 == 0) ch else cw
            val k = if (fill) maxOf(vw / dw, vh / dh) else minOf(vw / dw, vh / dh)
            setTransform(Matrix().apply { setScale(k * cw / vw, k * ch / vh, vw / 2, vh / 2); postRotate(-90f * r, vw / 2, vh / 2) })
            session.aspect = dw.toFloat() / dh
        }

        override fun onSurfaceTextureAvailable(t: SurfaceTexture, width: Int, height: Int) { session.attach(t); fit() }
        override fun onSurfaceTextureSizeChanged(t: SurfaceTexture, width: Int, height: Int) { session.resized(t); fit() }
        override fun onSurfaceTextureDestroyed(t: SurfaceTexture): Boolean { session.detach(t); return true }
        override fun onSurfaceTextureUpdated(t: SurfaceTexture) { session.frame() }

        override fun onAttachedToWindow() { super.onAttachedToWindow(); displays.registerDisplayListener(this, Handler(Looper.getMainLooper())) }
        override fun onDetachedFromWindow() { displays.unregisterDisplayListener(this); super.onDetachedFromWindow() }
        override fun onDisplayChanged(displayId: Int) { fit() }        // перевертання на 180° розмірів не міняє
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
    }
}
