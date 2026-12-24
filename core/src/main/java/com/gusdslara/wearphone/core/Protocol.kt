package com.gusdslara.wearphone.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException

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
    /** O relógio pediu para ser desconectado: o celular troca a chave e só aceita relógio de novo com permissão dada nele. */
    const val REVOKE = 20
    /** Edição do campo em foco, só quando o celular anuncia [Feature.TEXT_EDIT]. */
    const val TEXT_EDIT = 10
    /** Liga/desliga o envio do conteúdo do campo em foco (tela Escrever aberta). */
    const val TEXT_GET = 11

    const val INFO = 101
    const val FRAME = 102
    const val TOAST = 103
    const val PONG = 104
    const val APPS = 105
    /** Há campo em foco? Só para relógios que anunciam [Feature.TEXT_EDIT]. */
    const val FIELD = 106
    /** Conteúdo do campo em foco: resposta a TEXT_GET e TEXT_EDIT. */
    const val TEXT_STATE = 107
}

/**
 * Recursos opcionais, anunciados no fim de HELLO (relógio) e INFO (celular). A 2.0.1 ignora os bytes a mais e
 * os tipos de mensagem que não conhece; quando o anúncio falta, vale 0 e cada lado usa só o protocolo antigo.
 */
object Feature {
    const val TEXT_EDIT = 1
    const val ALL = TEXT_EDIT

    fun has(set: Int, feature: Int) = set and feature != 0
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

/** Inteiro opcional no fim da mensagem: ausente em versões antigas. */
private fun DataInputStream.optionalInt() = if (available() >= 4) readInt() else 0

/** Texto UTF‑8 com tamanho em 4 bytes (writeUTF para em 64 KB). */
private fun DataOutputStream.writeText(s: String) {
    val b = s.toByteArray(Charsets.UTF_8)
    writeInt(b.size); write(b)
}

private fun DataInputStream.readText(): String {
    val n = readInt()
    if (n < 0 || n > available()) throw IOException("texto inválido ($n)")
    return ByteArray(n).also { readFully(it) }.toString(Charsets.UTF_8)
}

data class Hello(
    val watchW: Int, val watchH: Int,
    val version: Int = WearPhone.PROTOCOL_VERSION,
    val features: Int = 0,
) {
    fun encode() = encode { writeInt(version); writeInt(watchW); writeInt(watchH); writeInt(features) }
    companion object {
        fun decode(b: ByteArray) = b.reader().run { val v = readInt(); Hello(readInt(), readInt(), v, optionalInt()) }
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
    /** O app aberto no celular proíbe capturar a tela (campo opcional no fim do pacote). */
    val blocked: Boolean = false,
) {
    fun encode() = encode {
        writeFloat(x); writeFloat(y); writeFloat(w); writeFloat(h)
        writeInt(screenW); writeInt(screenH)
        writeBoolean(screenOn); writeBoolean(fluid); writeBoolean(locked)
        writeInt(jpeg.size); write(jpeg)
        writeInt(if (blocked) 1 else 0)
    }
    companion object {
        fun decode(b: ByteArray) = b.reader().run {
            val x = readFloat(); val y = readFloat(); val w = readFloat(); val h = readFloat()
            val sw = readInt(); val sh = readInt()
            val on = readBoolean(); val fl = readBoolean(); val lk = readBoolean()
            val n = readInt(); val img = ByteArray(n); readFully(img)
            Frame(x, y, w, h, sw, sh, on, fl, lk, img, optionalInt() and 1 != 0)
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
    val features: Int = 0,
) {
    fun encode() = encode {
        writeInt(screenW); writeInt(screenH)
        writeBoolean(screenOn); writeBoolean(locked); writeBoolean(fluid)
        writeUTF(device)
        writeInt(features)
    }
    companion object {
        fun decode(b: ByteArray) = b.reader().run {
            Info(readInt(), readInt(), readBoolean(), readBoolean(), readBoolean(), readUTF(), optionalInt())
        }
    }
}

/** Retângulo normalizado (0..1) na tela do celular. */
data class Bounds(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val centerX get() = (left + right) / 2
    val centerY get() = (top + bottom) / 2

    companion object { val NONE = Bounds(0f, 0f, 0f, 0f) }
}

private fun DataOutputStream.writeBounds(b: Bounds) { writeFloat(b.left); writeFloat(b.top); writeFloat(b.right); writeFloat(b.bottom) }
private fun DataInputStream.readBounds() = Bounds(readFloat(), readFloat(), readFloat(), readFloat())

/** Aviso leve de foco: acende o botão Escrever no relógio. */
data class FieldInfo(val focused: Boolean, val secure: Boolean = false, val bounds: Bounds = Bounds.NONE) {
    fun encode() = encode { writeBoolean(focused); writeBoolean(secure); writeBounds(bounds) }
    companion object {
        val NONE = FieldInfo(false)
        fun decode(b: ByteArray) = b.reader().run { FieldInfo(readBoolean(), readBoolean(), readBounds()) }
    }
}

/**
 * Troca o trecho [start, end) do campo (índices no texto inteiro) por [text]; end = −1 vai até o fim.
 * Cobre inserir, apagar, substituir, limpar e só mover o cursor (start = end, texto vazio).
 * Só vale para o conteúdo identificado por [token].
 */
data class TextEditMsg(val seq: Int, val token: Int, val start: Int, val end: Int, val text: String) {
    fun encode() = encode { writeInt(seq); writeInt(token); writeInt(start); writeInt(end); writeText(text) }
    /** Sem o conteúdo, para nunca vazar texto digitado em log. */
    override fun toString() = "TextEditMsg(seq=$seq, $start..$end, ${text.length} chars)"
    companion object {
        fun decode(b: ByteArray) = b.reader().run { TextEditMsg(readInt(), readInt(), readInt(), readInt(), readText()) }
    }
}

/** O que o relógio sabe do campo em foco. Montar sempre por [of], que filtra campos protegidos. */
class TextState private constructor(
    val status: Int, val result: Int, val ack: Int, val token: Int,
    val text: String, val offset: Int, val selStart: Int, val selEnd: Int, val moreAfter: Boolean,
    val multiline: Boolean, val hint: String, val bounds: Bounds,
    /** Qual campo é este, sem depender do conteúdo. Muda quando o foco vai para outro; 0 = nenhum. */
    val field: Int,
) {
    val secure get() = status == SECURE
    /** O recorte é o texto inteiro? */
    val whole get() = offset == 0 && !moreAfter
    val buf get() = TextBuf.of(text, selStart, selEnd)

    fun encode() = encode {
        writeByte(status); writeByte(result); writeInt(ack); writeInt(token)
        writeText(text); writeInt(offset); writeInt(selStart); writeInt(selEnd); writeBoolean(moreAfter)
        writeBoolean(multiline); writeText(hint); writeBounds(bounds); writeInt(field)
    }

    override fun toString() = "TextState(status=$status, result=$result, ack=$ack)"

    companion object {
        const val NONE = 0
        const val PLAIN = 1
        const val SECURE = 2

        const val OK = 0
        /** O campo ou o conteúdo mudou antes da edição chegar: nada foi aplicado. */
        const val CONFLICT = 1
        /** O app dono do campo recusou o texto. */
        const val REJECTED = 2

        const val WINDOW = 4000
        private const val HINT_MAX = 80

        fun none(result: Int = OK, ack: Int = 0) =
            TextState(NONE, result, ack, 0, "", 0, 0, 0, false, false, "", Bounds.NONE, 0)

        /** Campo protegido sai sem texto, tamanho, seleção nem dica: os bytes são os mesmos para qualquer senha. */
        fun of(snap: FieldSnapshot, token: Int, result: Int = OK, ack: Int = 0, field: Int = 0): TextState {
            if (snap.secure) return TextState(SECURE, result, ack, token, "", 0, 0, 0, false, false, "", snap.bounds, field)
            val t = snap.buf.text
            var from = 0
            var to = t.length
            if (t.length > WINDOW) {
                from = (snap.buf.cursor - WINDOW / 2).coerceIn(0, t.length - WINDOW)
                to = from + WINDOW
                if (t[from].isLowSurrogate()) from++
                if (to < t.length && t[to - 1].isHighSurrogate()) to--
            }
            return TextState(
                PLAIN, result, ack, token, t.substring(from, to), from,
                (snap.buf.start - from).coerceIn(0, to - from), (snap.buf.end - from).coerceIn(0, to - from),
                to < t.length, snap.multiline, snap.hint.take(HINT_MAX), snap.bounds, field,
            )
        }

        fun decode(b: ByteArray) = b.reader().run {
            TextState(
                readUnsignedByte(), readUnsignedByte(), readInt(), readInt(), readText(), readInt(), readInt(), readInt(),
                readBoolean(), readBoolean(), readText(), readBounds(), optionalInt(),
            )
        }
    }
}

data class AppEntry(val pkg: String, val label: String)

object Codec {
    fun bool(v: Boolean) = encode { writeBoolean(v) }
    fun readBool(b: ByteArray) = b.reader().readBoolean()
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
