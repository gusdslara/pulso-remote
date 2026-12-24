package com.gusdslara.wearphone

import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.Log
import com.gusdslara.wearphone.core.Codec
import com.gusdslara.wearphone.core.Feature
import com.gusdslara.wearphone.core.FieldInfo
import com.gusdslara.wearphone.core.Frame
import com.gusdslara.wearphone.core.FrameRequest
import com.gusdslara.wearphone.core.Gesture
import com.gusdslara.wearphone.core.Hello
import com.gusdslara.wearphone.core.Link
import com.gusdslara.wearphone.core.Msg
import com.gusdslara.wearphone.core.TextEditMsg
import com.gusdslara.wearphone.core.TextState
import java.io.ByteArrayOutputStream
import kotlin.concurrent.thread
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Uma conexão com o relógio (Bluetooth, Wi‑Fi ou Remoto). */
class Session(private val svc: WearPhoneService, val link: Link) {
    private val sig = Object()
    @Volatile private var pending: FrameRequest? = null
    @Volatile private var alive = true
    private var lastReq: FrameRequest? = null
    private var lastVersion = -1L

    /** Recursos anunciados pelo relógio (0 = 2.0.1). */
    @Volatile private var features = 0
    /** A tela Escrever do relógio está aberta: manda o conteúdo do campo quando mudar. */
    @Volatile var watchingText = false
        private set
    val editsText get() = Feature.has(features, Feature.TEXT_EDIT)

    /** Há um pedido de quadro ainda sem resposta. */
    val waiting get() = alive && pending != null

    fun run() {
        Log.i(TAG, "sessão aberta: ${link.label}")
        svc.sessions.add(this)
        // Revogado enquanto esta conexão ainda se identificava.
        if (svc.prefs.revoked) { svc.sessions.remove(this); return close() }
        PhoneState.addSession(link.label)
        svc.control.holdAwake()
        val sender = thread(name = "wearphone-send") { sendLoop() }
        try {
            sendInfo()
            while (alive) {
                val p = link.receive()
                when (p.type) {
                    Msg.HELLO -> {
                        features = Hello.decode(p.payload).features
                        sendInfo()
                        if (editsText) svc.fields.refresh()
                    }
                    Msg.REQ_FRAME -> {
                        pending = FrameRequest.decode(p.payload)
                        svc.capturer.demand()
                        synchronized(sig) { sig.notifyAll() }
                    }
                    Msg.GESTURE -> { svc.capturer.boost(); svc.control.gesture(Gesture.decode(p.payload)) }
                    Msg.ACTION -> {
                        val a = Codec.readInt(p.payload)
                        svc.capturer.boost()
                        svc.control.action(a)
                    }
                    Msg.PIN -> {
                        val (pin, submit) = Codec.readPin(p.payload)
                        svc.control.unlock(pin, submit)
                    }
                    Msg.TEXT -> { svc.capturer.boost(); svc.control.typeText(Codec.readStr(p.payload)) }
                    Msg.TEXT_GET -> {
                        watchingText = Codec.readBool(p.payload)
                        if (watchingText) svc.fields.sendText(this)
                    }
                    Msg.TEXT_EDIT -> { svc.capturer.boost(); svc.fields.edit(this, TextEditMsg.decode(p.payload)) }
                    Msg.PING -> link.send(Msg.PONG)
                    Msg.REVOKE -> WearPhoneService.setRevoked(svc, true)
                    Msg.LIST_APPS -> link.send(Msg.APPS, Codec.apps(svc.control.listApps()))
                    Msg.LAUNCH_APP -> svc.control.launchApp(Codec.readStr(p.payload))
                }
            }
        } catch (t: Throwable) {
            Log.i(TAG, "sessão encerrada (${link.label}): ${t.message}")
        } finally {
            close()
            sender.interrupt()
            svc.sessions.remove(this)
            PhoneState.removeSession(link.label)
            if (svc.sessions.isEmpty()) svc.control.releaseAwake()
        }
    }

    fun close() {
        alive = false
        synchronized(sig) { sig.notifyAll() }
        link.close()
    }

    fun toast(msg: String) = runCatching { link.send(Msg.TOAST, Codec.str(msg)) }

    fun sendField(f: FieldInfo) { if (editsText) runCatching { link.send(Msg.FIELD, f.encode()) } }

    fun sendText(s: TextState) { if (editsText) runCatching { link.send(Msg.TEXT_STATE, s.encode()) } }

    fun sendInfo() = runCatching { link.send(Msg.INFO, svc.info().encode()) }

    private fun sendLoop() {
        try {
            while (alive) {
                val req = pending ?: run {
                    synchronized(sig) { if (pending == null && alive) sig.wait(1000) }
                    null
                } ?: continue

                val regionChanged = !req.sameRegion(lastReq)
                val shot = if (regionChanged) {
                    svc.capturer.latest() ?: svc.capturer.awaitNewer(-1, 300)
                } else {
                    svc.capturer.awaitNewer(lastVersion, 250)
                } ?: continue  // volta e reavalia (pode ter chegado outro pedido)

                if (!regionChanged && shot.version <= lastVersion) continue
                val frame = encode(shot, req)
                link.send(Msg.FRAME, frame.encode())
                lastReq = req
                lastVersion = shot.version
                if (pending === req) pending = null
            }
        } catch (_: InterruptedException) {
        } catch (t: Throwable) {
            Log.i(TAG, "envio parou: ${t.message}")
            close()
        }
    }

    private fun encode(shot: Shot, req: FrameRequest): Frame {
        val bmp = shot.bmp
        val (sw, sh) = svc.screenSize()
        if (bmp == null) {
            return Frame(req.x, req.y, req.w, req.h, sw, sh, screenOn = shot.blocked, fluid = shot.fluid, locked = shot.locked, jpeg = ByteArray(0), blocked = shot.blocked)
        }
        val bw = bmp.width
        val bh = bmp.height
        val left = (req.x.coerceIn(0f, 1f) * bw).roundToInt().coerceIn(0, bw - 1)
        val top = (req.y.coerceIn(0f, 1f) * bh).roundToInt().coerceIn(0, bh - 1)
        val cw = (req.w.coerceIn(0.001f, 1f) * bw).roundToInt().coerceIn(1, bw - left)
        val ch = (req.h.coerceIn(0.001f, 1f) * bh).roundToInt().coerceIn(1, bh - top)
        val scale = min(
            req.outW.coerceIn(16, 1600).toFloat() / cw,
            req.outH.coerceIn(16, 1600).toFloat() / ch,
        ).coerceAtMost(1f)
        val m = Matrix().apply { setScale(scale, scale) }
        val out = Bitmap.createBitmap(bmp, left, top, cw, ch, m, true)
        val bos = ByteArrayOutputStream(max(8 * 1024, out.width * out.height / 6))
        out.compress(Bitmap.CompressFormat.JPEG, req.quality.coerceIn(20, 95), bos)
        if (out !== bmp) out.recycle()
        // Proporção da tela real (para mapear toques), mesmo se a captura fluida for reduzida.
        val aspectW = if (sw > 0) sw else bw
        val aspectH = if (sh > 0) sh else bh
        return Frame(
            left.toFloat() / bw, top.toFloat() / bh, cw.toFloat() / bw, ch.toFloat() / bh,
            aspectW, aspectH, screenOn = true, fluid = shot.fluid, locked = shot.locked, jpeg = bos.toByteArray(),
        )
    }

    companion object { private const val TAG = "WearPhoneSession" }
}
