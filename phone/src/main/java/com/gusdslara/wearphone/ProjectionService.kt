package com.gusdslara.wearphone

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import kotlin.math.min
import kotlin.math.roundToInt

/** Modo fluido: espelha a tela via MediaProjection (~10 fps). Volta ao modo leve quando parar. */
class ProjectionService : Service() {
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private val thread = HandlerThread("wearphone-projection").apply { start() }
    private val handler = Handler(thread.looper)
    private var lastFrame = 0L
    /** Último quadro ainda não entregue. A projeção só avisa quando a tela muda, então ele não pode ser descartado. */
    private var held: Image? = null
    private val deliver = Runnable { deliverHeld() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        startForeground(7, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        val code = intent?.getIntExtra(EXTRA_CODE, 0) ?: 0
        @Suppress("DEPRECATION")
        val data = intent?.getParcelableExtra<Intent>(EXTRA_DATA)
        if (data == null || projection != null) return START_NOT_STICKY
        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val mp = mpm.getMediaProjection(code, data) ?: run { stopSelf(); return START_NOT_STICKY }
        projection = mp
        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { handler.post { stopSelf() } }
        }, handler)
        createDisplay()
        WearPhoneService.instance?.capturer?.let {
            it.fluidActive = true
            it.onDemand = { handler.post { schedule() } }
        }
        PhoneState.fluid.value = true
        WearPhoneService.instance?.broadcastToast("Modo fluido ligado")
        return START_NOT_STICKY
    }

    private fun size(): Triple<Int, Int, Int> {
        val (w, h) = WearPhoneService.instance?.screenSize() ?: (1080 to 2340)
        val scale = min(1f, MAX_SIDE.toFloat() / min(w, h))
        return Triple((w * scale).roundToInt(), (h * scale).roundToInt(), resources.displayMetrics.densityDpi)
    }

    private fun createDisplay() {
        val mp = projection ?: return
        val (w, h, dpi) = size()
        val r = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3)
        r.setOnImageAvailableListener({ onImage(it) }, handler)
        dropHeld()
        val old = reader
        reader = r
        val vd = display
        if (vd == null) {
            display = mp.createVirtualDisplay(
                "wearphone", w, h, dpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, handler,
            )
        } else {
            vd.resize(w, h, dpi)
            vd.surface = r.surface
        }
        old?.close()
    }

    private fun onImage(r: ImageReader) {
        val img = try { r.acquireLatestImage() } catch (_: Exception) { null } ?: return
        dropHeld()
        held = img
        schedule()
    }

    private fun dropHeld() {
        held?.let { runCatching { it.close() } }
        held = null
    }

    /** Entrega o quadro guardado assim que houver quem peça, respeitando o ritmo máximo. */
    private fun schedule() {
        val cap = WearPhoneService.instance?.capturer ?: return
        if (held == null || !cap.wanted()) return
        handler.removeCallbacks(deliver)
        handler.postDelayed(deliver, (MIN_INTERVAL - (SystemClock.uptimeMillis() - lastFrame)).coerceAtLeast(0))
    }

    private fun deliverHeld() {
        val img = held ?: return
        held = null
        try {
            val cap = WearPhoneService.instance?.capturer ?: return
            lastFrame = SystemClock.uptimeMillis()
            val plane = img.planes[0]
            val rowPx = plane.rowStride / plane.pixelStride
            val full = Bitmap.createBitmap(rowPx, img.height, Bitmap.Config.ARGB_8888)
            full.copyPixelsFromBuffer(plane.buffer)
            val bmp = if (rowPx != img.width) {
                Bitmap.createBitmap(full, 0, 0, img.width, img.height).also { full.recycle() }
            } else full
            cap.publish(bmp, fluid = true)
        } catch (t: Throwable) {
            Log.w("WearPhoneProjection", "frame falhou", t)
        } finally {
            img.close()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        handler.postDelayed({ createDisplay() }, 300) // rotação
    }

    private fun notification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("fluid", "Modo fluido", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(
            this, 1, Intent(this, ProjectionService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, "fluid")
            .setSmallIcon(R.drawable.ic_stat_remote)
            .setContentTitle("Wear Remote Phone: espelhando para o relógio")
            .setContentText("Modo fluido ativo")
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Parar", stop).build())
            .build()
    }

    override fun onDestroy() {
        WearPhoneService.instance?.capturer?.let { it.fluidActive = false; it.onDemand = null }
        PhoneState.fluid.value = false
        WearPhoneService.instance?.broadcastToast("Modo fluido desligado")
        runCatching { display?.release() }
        val r = reader
        handler.post { dropHeld(); runCatching { r?.close() } }
        runCatching { projection?.stop() }
        thread.quitSafely()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        const val ACTION_STOP = "stop"
        private const val MAX_SIDE = 1080
        private const val MIN_INTERVAL = 80L
    }
}
