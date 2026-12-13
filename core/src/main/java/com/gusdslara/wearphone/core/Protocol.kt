package com.gusdslara.wearphone.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

/** Constantes compartilhadas entre relógio e celular. */
object WearPhone {
    const val CAP_PHONE = "wearphone_phone"
    const val PATH_STREAM = "/wearphone/stream"
    const val PATH_WIFI = "/wearphone/wifi"
    const val TCP_PORT = 47800
    const val DEFAULT_RELAY_URL = "wss://projetos.gustavolara.pro/wearphone/ws"
    const val PROTOCOL_VERSION = 1
}

/** Tipos de pacote. 1..99 relógio -> celular; 100+ celular -> relógio. */
object Msg {
    const val HELLO = 1
    const val REQ_FRAME = 2
    const val GESTURE = 3
    const val ACTION = 4
    const val PIN = 5
    const val TEXT = 6
    const val PING = 7
    const val LIST_APPS = 8
    const val LAUNCH_APP = 9

    const val INFO = 101
    const val FRAME = 102
    const val TOAST = 103
    const val PONG = 104
    const val APPS = 105
}

/** Ações globais pedidas pelo relógio. */
object Act {
    const val BACK = 1
    const val HOME = 2
    const val RECENTS = 3
    const val NOTIFICATIONS = 4
    const val QUICK_SETTINGS = 5
    const val LOCK = 6
    const val WAKE = 7
    const val POWER_DIALOG = 8
    const val SCREENSHOT = 9
    const val VOL_UP = 10
    const val VOL_DOWN = 11
    const val ENTER = 12
    const val DELETE = 13
    const val FLUID_ON = 14
    const val FLUID_OFF = 15
    const val SHOW_BOUNCER = 16
}

class Packet(val type: Int, val payload: ByteArray)

private inline fun encode(block: DataOutputStream.() -> Unit): ByteArray {
    val bos = ByteArrayOutputStream(64)
    DataOutputStream(bos).use { it.block() }
    return bos.toByteArray()
}

private fun ByteArray.reader() = DataInputStream(ByteArrayInputStream(this))

data class Hello(val watchW: Int, val watchH: Int, val version: Int = WearPhone.PROTOCOL_VERSION) {
    fun encode() = encode { writeInt(version); writeInt(watchW); writeInt(watchH) }
    companion object {
        fun decode(b: ByteArray) = b.reader().run { val v = readInt(); Hello(readInt(), readInt(), v) }
    }
}

/** Região normalizada (0..1) da tela do celular + tamanho máximo de saída em px. */
data class FrameRequest(
    val x: Float, val y: Float, val w: Float, val h: Float,
    val outW: Int, val outH: Int, val quality: Int,
) {
    fun encode() = encode {
        writeFloat(x); writeFloat(y); writeFloat(w); writeFloat(h)
        writeInt(outW); writeInt(outH); writeInt(quality)
    }
    fun sameRegion(o: FrameRequest?) = o != null && o.x == x && o.y == y && o.w == w && o.h == h &&
        o.outW == outW && o.outH == outH && o.quality == quality

    companion object {
        fun decode(b: ByteArray) = b.reader().run {
            FrameRequest(readFloat(), readFloat(), readFloat(), readFloat(), readInt(), readInt(), readInt())
        }
    }
}

/** Quadro JPEG da região [x,y,w,h] (normalizada) de uma tela screenW x screenH. */
class Frame(
    val x: Float, val y: Float, val w: Float, val h: Float,
    val screenW: Int, val screenH: Int,
    val screenOn: Boolean, val fluid: Boolean, val locked: Boolean,
    val jpeg: ByteArray,
) {
    fun encode() = encode {
        writeFloat(x); writeFloat(y); writeFloat(w); writeFloat(h)
        writeInt(screenW); writeInt(screenH)
        writeBoolean(screenOn); writeBoolean(fluid); writeBoolean(locked)
        writeInt(jpeg.size); write(jpeg)
    }
    companion object {
        fun decode(b: ByteArray) = b.reader().run {
            val x = readFloat(); val y = readFloat(); val w = readFloat(); val h = readFloat()
            val sw = readInt(); val sh = readInt()
            val on = readBoolean(); val fl = readBoolean(); val lk = readBoolean()
            val n = readInt(); val img = ByteArray(n); readFully(img)
            Frame(x, y, w, h, sw, sh, on, fl, lk, img)
        }
    }
}

/** Gesto: pontos normalizados (0..1) com tempo em ms desde o início. */
class Gesture(val xs: FloatArray, val ys: FloatArray, val ts: IntArray) {
    fun encode() = encode {
        writeInt(xs.size)
        for (i in xs.indices) { writeFloat(xs[i]); writeFloat(ys[i]); writeInt(ts[i]) }
    }
    companion object {
        fun decode(b: ByteArray) = b.reader().run {
            val n = readInt().coerceIn(0, 512)
            val xs = FloatArray(n); val ys = FloatArray(n); val ts = IntArray(n)
            for (i in 0 until n) { xs[i] = readFloat(); ys[i] = readFloat(); ts[i] = readInt() }
            Gesture(xs, ys, ts)
        }
        fun tap(x: Float, y: Float, holdMs: Int = 40) =
            Gesture(floatArrayOf(x), floatArrayOf(y), intArrayOf(holdMs))
    }
}

data class Info(
    val screenW: Int, val screenH: Int,
    val screenOn: Boolean, val locked: Boolean, val fluid: Boolean,
    val device: String,
) {
    fun encode() = encode {
        writeInt(screenW); writeInt(screenH)
        writeBoolean(screenOn); writeBoolean(locked); writeBoolean(fluid)
        writeUTF(device)
    }
    companion object {
        fun decode(b: ByteArray) = b.reader().run {
            Info(readInt(), readInt(), readBoolean(), readBoolean(), readBoolean(), readUTF())
        }
    }
}

data class AppEntry(val pkg: String, val label: String)

object Codec {
    fun int(v: Int) = encode { writeInt(v) }
    fun readInt(b: ByteArray) = b.reader().readInt()
    fun str(s: String) = encode { writeUTF(s) }
    fun readStr(b: ByteArray): String = b.reader().readUTF()
    fun pin(digits: String, submit: Boolean) = encode { writeUTF(digits); writeBoolean(submit) }
    fun readPin(b: ByteArray): Pair<String, Boolean> = b.reader().run { readUTF() to readBoolean() }
    fun apps(list: List<AppEntry>): ByteArray = encode {
        writeInt(list.size)
        for (app in list) {
            writeUTF(app.pkg)
            writeUTF(app.label)
        }
    }
    fun readApps(b: ByteArray): List<AppEntry> = b.reader().run {
        val n = readInt().coerceIn(0, 10_000)
        List(n) { AppEntry(readUTF(), readUTF()) }
    }
}
