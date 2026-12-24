package com.gusdslara.wearphone

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.view.Display
import com.gusdslara.wearphone.core.CapturePacer
import java.util.concurrent.Executor

/** Um quadro capturado. bmp == null significa "tela apagada" ou, com [blocked], "app não deixa capturar". */
class Shot(val bmp: Bitmap?, val version: Long, val fluid: Boolean, val locked: Boolean, val blocked: Boolean = false)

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

    /** Avisado a cada pedido novo: a projeção entrega o quadro que guardou enquanto ninguém olhava. */
    @Volatile var onDemand: (() -> Unit)? = null
    private val pacer = CapturePacer(MIN_INTERVAL)
    private val ticker = Runnable { tick() }
    private var capturing = false
    private var attempt = 0
    private var probedAt = 0L
    private var probedWindow = 0
    private var probedHidden = false

    /**
     * Há quem queira imagem? Vale enquanto houver pedido sem resposta numa sessão viva: o relógio só pede o próximo
     * quadro depois de receber um, então desistir por tempo congelaria a imagem até ele mudar o zoom.
     */
    fun wanted() = SystemClock.uptimeMillis() < demandUntil || svc.sessions.any { it.waiting }

    /** Chamado a cada pedido de quadro do relógio. */
    fun demand() {
        demandUntil = SystemClock.uptimeMillis() + 4000
        handler.post { if (!looping) { looping = true; tick() } }
        onDemand?.invoke()
    }

    /** Algo vai mudar na tela (gesto, ação, texto): volta ao ritmo normal na hora. */
    fun boost() = handler.post {
        val wasSlow = pacer.slow
        pacer.wake()
        if (wasSlow && looping && !capturing) { handler.removeCallbacks(ticker); handler.postDelayed(ticker, 60) }
    }

    fun latest(): Shot? = latest

    private fun tick() {
        if (!wanted()) { looping = false; return }
        if (!svc.isScreenOn()) {
            publish(null, false)
            pacer.wake()
            handler.postDelayed(ticker, 600)
            return
        }
        // Com o modo fluido ativo e a tela ligada, a projeção entrega os quadros.
        if (fluidActive) { handler.postDelayed(ticker, 500); return }
        val start = SystemClock.uptimeMillis()
        capturing = true
        val id = ++attempt
        // O sistema às vezes perde o pedido e não chama de volta: sem isto a imagem não voltaria nunca mais.
        handler.postDelayed({ if (capturing && id == attempt) { Log.w(TAG, "captura sem resposta"); capturing = false; tick() } }, LOST)
        try {
            svc.takeScreenshot(Display.DEFAULT_DISPLAY, executor, object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                    if (id != attempt) return result.hardwareBuffer.close()
                    capturing = false
                    var changed = true
                    var dark: Bitmap? = null
                    try {
                        val hb = result.hardwareBuffer
                        val hw = Bitmap.wrapHardwareBuffer(hb, result.colorSpace)
                        val sw = hw?.copy(Bitmap.Config.ARGB_8888, false)
                        hw?.recycle()
                        hb.close()
                        if (sw != null) { if (looksHidden(sw)) dark = sw else changed = publish(sw, false) }
                        if (BuildConfig.DEBUG) Log.d(TAG, "captura ${SystemClock.uptimeMillis() - start} ms")
                    } catch (t: Throwable) {
                        Log.w(TAG, "falha convertendo screenshot", t)
                    }
                    dark?.let { bmp ->
                        return probe { hidden -> next(start, if (hidden) publish(null, false, blocked = true) else publish(bmp, false)) }
                    }
                    next(start, changed)
                }

                override fun onFailure(errorCode: Int) {
                    if (id != attempt) return
                    capturing = false
                    if (errorCode == SECURE_WINDOW) publish(null, false, blocked = true)
                    handler.postDelayed(ticker, if (errorCode == AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) 120 else 500)
                }
            })
        } catch (t: Throwable) {
            capturing = false
            Log.w(TAG, "takeScreenshot falhou", t)
            handler.postDelayed(ticker, 800)
        }
    }

    /** Limite do sistema: ~3 capturas/s; tela parada cai para 1/s. */
    private fun next(start: Long, changed: Boolean) {
        val wait = (pacer.after(!changed) - (SystemClock.uptimeMillis() - start)).coerceAtLeast(10)
        handler.removeCallbacks(ticker)
        handler.postDelayed(ticker, wait)
    }

    /** Um app protegido sai preto na captura da tela inteira (a barra de status e o teclado ainda aparecem). */
    private fun looksHidden(b: Bitmap): Boolean {
        for (i in 1..12) for (j in 1..12) {
            val c = b.getPixel(b.width * i / 13, (b.height * (0.12f + 0.38f * j / 13)).toInt())
            if ((c and 0xFFFFFF) != 0) return false
        }
        return true
    }

    /** Preto de verdade ou app protegido? A captura só da janela responde (Android 14+). Antes disso, não há como saber. */
    private fun probe(done: (hidden: Boolean) -> Unit) {
        val window = if (Build.VERSION.SDK_INT >= 34) svc.rootInActiveWindow?.windowId else null
        val now = SystemClock.uptimeMillis()
        if (window == null || Build.VERSION.SDK_INT < 34) return done(false)
        if (now - probedAt < 2000 && window == probedWindow) return done(probedHidden)
        val answer = { hidden: Boolean ->
            probedAt = now; probedWindow = window; probedHidden = hidden
            done(hidden)
        }
        try {
            svc.takeScreenshotOfWindow(window, executor, object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(result: AccessibilityService.ScreenshotResult) { result.hardwareBuffer.close(); answer(false) }
                override fun onFailure(errorCode: Int) = answer(errorCode == SECURE_WINDOW)
            })
        } catch (t: Throwable) {
            Log.w(TAG, "takeScreenshotOfWindow falhou", t)
            answer(false)
        }
    }

    /** Guarda o quadro e acorda quem espera. Quadro idêntico ao anterior não conta: devolve false. */
    fun publish(bmp: Bitmap?, fluid: Boolean, blocked: Boolean = false): Boolean {
        val locked = svc.isLocked()
        val prev = latest
        val same = prev != null && prev.fluid == fluid && prev.locked == locked && prev.blocked == blocked &&
            (if (bmp == null) prev.bmp == null else prev.bmp != null && bmp.sameAs(prev.bmp))
        if (same) return false
        synchronized(lock) {
            latest = Shot(bmp, ++version, fluid, locked, blocked)
            lock.notifyAll()
        }
        return true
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
        private const val LOST = 3000L
        /** AccessibilityService.ERROR_TAKE_SCREENSHOT_SECURE_WINDOW (Android 14+). */
        private const val SECURE_WINDOW = 6
    }
}
