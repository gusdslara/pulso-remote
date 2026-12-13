package com.gusdslara.wearphone

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.view.Display
import java.util.concurrent.Executor

/** Um quadro capturado. bmp == null significa "tela apagada". */
class Shot(val bmp: Bitmap?, val version: Long, val fluid: Boolean)

/**
 * Captura a tela sob demanda.
 * - Modo leve: AccessibilityService.takeScreenshot (sem pedir permissão, ~3 fps, funciona na tela de bloqueio).
 * - Modo fluido: frames da MediaProjection (ProjectionService) quando ativo.
 */
class Capturer(private val svc: WearPhoneService) {
    private val thread = HandlerThread("wearphone-capture").apply { start() }
    private val handler = Handler(thread.looper)
    private val executor = Executor { handler.post(it) }
    private val lock = Object()

    @Volatile private var latest: Shot? = null
    private var version = 0L
    @Volatile private var demandUntil = 0L
    @Volatile private var looping = false
    @Volatile var fluidActive = false

    fun wanted() = SystemClock.uptimeMillis() < demandUntil

    /** Chamado a cada pedido de quadro do relógio. */
    fun demand() {
        demandUntil = SystemClock.uptimeMillis() + 4000
        if (!looping) handler.post { if (!looping) { looping = true; tick() } }
    }

    fun latest(): Shot? = latest

    private fun tick() {
        if (!wanted()) { looping = false; return }
        if (!svc.isScreenOn()) {
            publish(null, false)
            handler.postDelayed(::tick, 600)
            return
        }
        // Com o modo fluido ativo e a tela ligada, a projeção entrega os quadros.
        if (fluidActive) { handler.postDelayed(::tick, 500); return }
        val start = SystemClock.uptimeMillis()
        try {
            svc.takeScreenshot(Display.DEFAULT_DISPLAY, executor, object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                    try {
                        val hb = result.hardwareBuffer
                        val hw = Bitmap.wrapHardwareBuffer(hb, result.colorSpace)
                        val sw = hw?.copy(Bitmap.Config.ARGB_8888, false)
                        hw?.recycle()
                        hb.close()
                        if (sw != null) publish(sw, false)
                        if (BuildConfig.DEBUG) Log.d(TAG, "captura ${SystemClock.uptimeMillis() - start} ms")
                    } catch (t: Throwable) {
                        Log.w(TAG, "falha convertendo screenshot", t)
                    }
                    // Limite do sistema: ~3 capturas/s.
                    val wait = (MIN_INTERVAL - (SystemClock.uptimeMillis() - start)).coerceAtLeast(10)
                    handler.postDelayed(::tick, wait)
                }

                override fun onFailure(errorCode: Int) {
                    handler.postDelayed(::tick, if (errorCode == AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) 120 else 500)
                }
            })
        } catch (t: Throwable) {
            Log.w(TAG, "takeScreenshot falhou", t)
            handler.postDelayed(::tick, 800)
        }
    }

    fun publish(bmp: Bitmap?, fluid: Boolean) {
        synchronized(lock) {
            val prev = latest
            // Evita reenviar "tela apagada" repetidamente.
            if (bmp == null && prev != null && prev.bmp == null) return
            latest = Shot(bmp, ++version, fluid)
            lock.notifyAll()
        }
    }

    /** Espera um quadro mais novo que [after] por até [timeoutMs]. */
    fun awaitNewer(after: Long, timeoutMs: Long): Shot? {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        synchronized(lock) {
            while (true) {
                val s = latest
                if (s != null && s.version > after) return s
                val left = deadline - SystemClock.uptimeMillis()
                if (left <= 0) return null
                lock.wait(left)
            }
        }
    }

    fun release() {
        thread.quitSafely()
    }

    companion object {
        private const val TAG = "WearPhoneCapture"
        private const val MIN_INTERVAL = 340L
    }
}
