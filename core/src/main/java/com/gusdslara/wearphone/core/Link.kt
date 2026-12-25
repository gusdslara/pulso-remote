package com.gusdslara.wearphone.core

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Canal bidirecional de pacotes. send() é thread-safe; receive() bloqueia. */
interface Link : Closeable {
    val label: String
    fun send(type: Int, payload: ByteArray = EMPTY)
    fun receive(): Packet

    companion object {
        val EMPTY = ByteArray(0)
        const val MAX_PACKET = 4 * 1024 * 1024
    }
}

/** Framing simples [tipo:1][tamanho:4][payload] — usado no canal Bluetooth (já criptografado pelo Wear OS). */
open class StreamLink(
    input: InputStream,
    output: OutputStream,
    override val label: String,
    private val onClose: () -> Unit = {},
) : Link {
    protected val inp = DataInputStream(BufferedInputStream(input, 64 * 1024))
    protected val out = DataOutputStream(BufferedOutputStream(output, 64 * 1024))
    private val raw = listOf<Closeable>(input, output)
    @Volatile private var closed = false

    override fun send(type: Int, payload: ByteArray) = synchronized(out) {
        val body = seal(type, payload)
        out.writeByte(if (body === payload) type else 0)
        out.writeInt(body.size)
        out.write(body)
        out.flush()
    }

    override fun receive(): Packet {
        val type = inp.readUnsignedByte()
        val n = inp.readInt()
        if (n < 0 || n > Link.MAX_PACKET + 64) throw IOException("pacote inválido ($n)")
        val body = ByteArray(n)
        inp.readFully(body)
        return open(type, body)
    }

    /** Hooks para criptografia. Padrão: sem transformação. */
    protected open fun seal(type: Int, payload: ByteArray): ByteArray = payload
    protected open fun open(type: Int, body: ByteArray): Packet = Packet(type, body)

    override fun close() {
        if (closed) return
        closed = true
        raw.forEach { runCatching { it.close() } }
        runCatching { onClose() }
    }
}

/**
 * Link Wi‑Fi / Relay: AES‑256‑GCM por pacote, IV = direção + contador (anti‑replay).
 * O tipo do pacote vai dentro do conteúdo cifrado.
 */
class SecureLink(
    input: InputStream,
    output: OutputStream,
    label: String,
    key: ByteArray,
    private val isServer: Boolean,
    onClose: () -> Unit = {},
) : StreamLink(input, output, label, onClose) {
    private val keySpec = SecretKeySpec(key, "AES")
    private var sendCounter = 0L
    private var recvCounter = 0L

    private fun iv(dir: Int, counter: Long): ByteArray =
        ByteBuffer.allocate(12).put(dir.toByte()).put(0).put(0).put(0).putLong(counter).array()

    override fun seal(type: Int, payload: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, keySpec, GCMParameterSpec(128, iv(if (isServer) 1 else 2, sendCounter++)))
        val plain = ByteArray(payload.size + 1)
        plain[0] = type.toByte()
        System.arraycopy(payload, 0, plain, 1, payload.size)
        return c.doFinal(plain)
    }

    override fun open(type: Int, body: ByteArray): Packet {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, keySpec, GCMParameterSpec(128, iv(if (isServer) 2 else 1, recvCounter++)))
        val plain = c.doFinal(body)
        if (plain.isEmpty()) throw IOException("pacote vazio")
        return Packet(plain[0].toInt() and 0xFF, plain.copyOfRange(1, plain.size))
    }
}

/** Handshake mútuo com segredo compartilhado (trocado pelo Data Layer do Wear OS). */
object Handshake {
    private val MAGIC = byteArrayOf('W'.code.toByte(), 'P'.code.toByte(), 'H'.code.toByte(), '1'.code.toByte())
    private val rnd = SecureRandom()

    fun newSecret(): ByteArray = ByteArray(32).also { rnd.nextBytes(it) }

    fun roomId(secret: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").run {
            update("wearphone-room:".toByteArray(Charsets.UTF_8))
            update(secret)
            digest()
        }
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun hmac(secret: ByteArray, vararg parts: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret, "HmacSHA256"))
        parts.forEach { mac.update(it) }
        return mac.doFinal()
    }

    /** Lado do celular. Retorna a chave de sessão. */
    fun server(input: InputStream, output: OutputStream, secret: ByteArray): ByteArray {
        val inp = DataInputStream(input)
        val out = DataOutputStream(output)
        val ns = ByteArray(16).also { rnd.nextBytes(it) }
        out.write(MAGIC); out.write(ns); out.flush()
        val nc = ByteArray(16); inp.readFully(nc)
        val proof = ByteArray(32); inp.readFully(proof)
        if (!MessageDigest.isEqual(proof, hmac(secret, "C".toByteArray(), ns, nc))) {
            out.writeByte(0); out.flush()
            throw IOException("relógio não autorizado")
        }
        out.writeByte(1)
        out.write(hmac(secret, "S".toByteArray(), ns, nc)); out.flush()
        return hmac(secret, "K".toByteArray(), ns, nc)
    }

    /** Lado do relógio. */
    fun client(input: InputStream, output: OutputStream, secret: ByteArray): ByteArray {
        val inp = DataInputStream(input)
        val out = DataOutputStream(output)
        val magic = ByteArray(4); inp.readFully(magic)
        if (!magic.contentEquals(MAGIC)) throw IOException("não é um celular com o Wear Remote Phone")
        val ns = ByteArray(16); inp.readFully(ns)
        val nc = ByteArray(16).also { rnd.nextBytes(it) }
        out.write(nc); out.write(hmac(secret, "C".toByteArray(), ns, nc)); out.flush()
        if (inp.readUnsignedByte() != 1) throw IOException("pareamento recusado — reconecte por Bluetooth uma vez")
        val sp = ByteArray(32); inp.readFully(sp)
        if (!MessageDigest.isEqual(sp, hmac(secret, "S".toByteArray(), ns, nc))) throw IOException("celular não autêntico")
        return hmac(secret, "K".toByteArray(), ns, nc)
    }
}
