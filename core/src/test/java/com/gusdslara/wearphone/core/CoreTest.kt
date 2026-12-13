package com.gusdslara.wearphone.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.net.ServerSocket
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class CoreTest {

    @Test
    fun protocolConstantsAndMsgTypes() {
        assertEquals("wearphone_phone", WearPhone.CAP_PHONE)
        assertEquals("/wearphone/stream", WearPhone.PATH_STREAM)
        assertEquals("/wearphone/wifi", WearPhone.PATH_WIFI)
        assertEquals(47800, WearPhone.TCP_PORT)
        assertEquals("wss://projetos.gustavolara.pro/wearphone/ws", WearPhone.DEFAULT_RELAY_URL)
        assertEquals(1, WearPhone.PROTOCOL_VERSION)

        assertEquals(8, Msg.LIST_APPS)
        assertEquals(9, Msg.LAUNCH_APP)
        assertEquals(105, Msg.APPS)
    }

    @Test
    fun encodeDecodeProtocolMessages() {
        val hello = Hello(450, 450, WearPhone.PROTOCOL_VERSION)
        assertEquals(hello, Hello.decode(hello.encode()))

        val req = FrameRequest(0.1f, 0.2f, 0.5f, 0.6f, 320, 480, 75)
        val reqDecoded = FrameRequest.decode(req.encode())
        assertEquals(req, reqDecoded)
        assertTrue(req.sameRegion(reqDecoded))

        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3, 0xFF.toByte(), 0xD9.toByte())
        val frame = Frame(0f, 0f, 1f, 1f, 1080, 2400, screenOn = true, fluid = false, locked = true, jpeg = jpeg)
        val frameDecoded = Frame.decode(frame.encode())
        assertEquals(frame.x, frameDecoded.x, 0.0001f)
        assertEquals(frame.y, frameDecoded.y, 0.0001f)
        assertEquals(frame.w, frameDecoded.w, 0.0001f)
        assertEquals(frame.h, frameDecoded.h, 0.0001f)
        assertEquals(1080, frameDecoded.screenW)
        assertEquals(2400, frameDecoded.screenH)
        assertEquals(true, frameDecoded.screenOn)
        assertEquals(false, frameDecoded.fluid)
        assertEquals(true, frameDecoded.locked)
        assertArrayEquals(jpeg, frameDecoded.jpeg)

        val gesture = Gesture(floatArrayOf(0.1f, 0.5f), floatArrayOf(0.2f, 0.8f), intArrayOf(0, 120))
        val gestureDecoded = Gesture.decode(gesture.encode())
        assertArrayEquals(gesture.xs, gestureDecoded.xs, 0.0001f)
        assertArrayEquals(gesture.ys, gestureDecoded.ys, 0.0001f)
        assertArrayEquals(gesture.ts, gestureDecoded.ts)

        val info = Info(1080, 2400, screenOn = true, locked = false, fluid = true, device = "Pixel 9")
        assertEquals(info, Info.decode(info.encode()))

        assertEquals(42, Codec.readInt(Codec.int(42)))
        assertEquals("com.android.settings", Codec.readStr(Codec.str("com.android.settings")))
        assertEquals("1234" to true, Codec.readPin(Codec.pin("1234", true)))
        assertEquals("99" to false, Codec.readPin(Codec.pin("99", false)))

        val apps = listOf(
            AppEntry("com.whatsapp", "WhatsApp"),
            AppEntry("com.spotify.music", "Spotify"),
            AppEntry("org.example.app", "Ação & Teste"),
        )
        assertEquals(apps, Codec.readApps(Codec.apps(apps)))
        assertEquals(emptyList<AppEntry>(), Codec.readApps(Codec.apps(emptyList())))
    }

    @Test
    fun handshakeRoomIdProperties() {
        val secret1 = ByteArray(32) { it.toByte() }
        val secret2 = ByteArray(32) { (it + 1).toByte() }

        val id1a = Handshake.roomId(secret1)
        val id1b = Handshake.roomId(secret1.copyOf())
        val id2 = Handshake.roomId(secret2)

        assertEquals(64, id1a.length)
        assertTrue(id1a.all { it in '0'..'9' || it in 'a'..'f' })
        assertEquals(id1a, id1b)
        assertNotEquals(id1a, id2)

        val expected = MessageDigest.getInstance("SHA-256")
            .digest("wearphone-room:".toByteArray(Charsets.UTF_8) + secret1)
            .joinToString("") { "%02x".format(it) }
        assertEquals(expected, id1a)
    }

    @Test
    fun handshakeAndSecureLinkOverPipes() {
        val secret = Handshake.newSecret()
        val c2sOut = PipedOutputStream()
        val c2sIn = PipedInputStream(c2sOut, 64 * 1024)
        val s2cOut = PipedOutputStream()
        val s2cIn = PipedInputStream(s2cOut, 64 * 1024)

        val serverKeyRef = AtomicReference<ByteArray>()
        val serverErrRef = AtomicReference<Throwable>()
        val doneLatch = CountDownLatch(1)
        val serverThread = Thread {
            try {
                val serverKey = Handshake.server(c2sIn, s2cOut, secret)
                serverKeyRef.set(serverKey)
                val serverLink = SecureLink(c2sIn, s2cOut, "server", serverKey, isServer = true)
                try {
                    val p1 = serverLink.receive()
                    assertEquals(Msg.HELLO, p1.type)
                    assertEquals(Hello(400, 400), Hello.decode(p1.payload))

                    val apps = listOf(AppEntry("com.app.one", "One"))
                    serverLink.send(Msg.APPS, Codec.apps(apps))
                    doneLatch.await(5, TimeUnit.SECONDS)
                } finally {
                    serverLink.close()
                }
            } catch (t: Throwable) {
                serverErrRef.set(t)
            }
        }
        serverThread.start()

        val clientKey = Handshake.client(s2cIn, c2sOut, secret)
        val clientLink = SecureLink(s2cIn, c2sOut, "client", clientKey, isServer = false)
        try {
            clientLink.send(Msg.HELLO, Hello(400, 400).encode())
            val p2 = clientLink.receive()
            assertEquals(Msg.APPS, p2.type)
            assertEquals(listOf(AppEntry("com.app.one", "One")), Codec.readApps(p2.payload))
        } finally {
            doneLatch.countDown()
            clientLink.close()
        }

        serverThread.join(5000)
        serverErrRef.get()?.let { throw it }
        assertArrayEquals(clientKey, serverKeyRef.get())
    }

    @Test
    fun handshakeRejectsWrongSecret() {
        val serverSecret = Handshake.newSecret()
        val wrongSecret = Handshake.newSecret()

        val c2sOut = PipedOutputStream()
        val c2sIn = PipedInputStream(c2sOut, 64 * 1024)
        val s2cOut = PipedOutputStream()
        val s2cIn = PipedInputStream(s2cOut, 64 * 1024)

        val serverErr = AtomicReference<Throwable>()
        val serverThread = Thread {
            try {
                Handshake.server(c2sIn, s2cOut, serverSecret)
            } catch (t: Throwable) {
                serverErr.set(t)
            }
        }
        serverThread.start()

        try {
            Handshake.client(s2cIn, c2sOut, wrongSecret)
            fail("Esperava rejeição de segredo inválido")
        } catch (_: IOException) {
            // esperado
        }
        serverThread.join(5000)
        assertTrue(serverErr.get() is IOException)
    }

    @Test
    fun secureLinkRejectsTamperedPacket() {
        val key = ByteArray(32) { (it * 3).toByte() }
        val rawOut = ByteArrayOutputStream()
        val sender = SecureLink(PipedInputStream(), rawOut, "sender", key, isServer = false)
        sender.send(Msg.LAUNCH_APP, Codec.str("com.whatsapp"))

        val bytes = rawOut.toByteArray()
        // Adultera o último byte (tag GCM)
        bytes[bytes.size - 1] = (bytes[bytes.size - 1].toInt() xor 0xFF).toByte()

        val receiver = SecureLink(bytes.inputStream(), ByteArrayOutputStream(), "receiver", key, isServer = true)
        try {
            receiver.receive()
            fail("Esperava falha de autenticação GCM no pacote adulterado")
        } catch (_: Exception) {
            // AEADBadTagException / GeneralSecurityException esperado
        }
    }

    @Test
    fun wsClientHandshakeSecureLinkAndControlFrames() {
        val secret = Handshake.newSecret()
        val expectedToken = "secret-relay-token"
        val receivedToken = AtomicReference<String?>()
        val receivedTarget = AtomicReference<String?>()
        val pongReceived = CountDownLatch(1)
        val pongPayloadRef = AtomicReference<ByteArray>()
        val serverErr = AtomicReference<Throwable>()

        ServerSocket(0).use { serverSocket ->
            serverSocket.soTimeout = 10_000
            val port = serverSocket.localPort

            val serverThread = Thread {
                try {
                    serverSocket.accept().use { sock ->
                        sock.soTimeout = 10_000
                        val rawIn = BufferedInputStream(sock.getInputStream(), 16 * 1024)
                        val rawOut = sock.getOutputStream()

                        val requestLine = readAsciiLine(rawIn)
                        receivedTarget.set(requestLine.split(" ").getOrNull(1))
                        val headers = HashMap<String, String>()
                        while (true) {
                            val line = readAsciiLine(rawIn)
                            if (line.isEmpty()) break
                            val idx = line.indexOf(':')
                            if (idx > 0) {
                                headers[line.substring(0, idx).trim().lowercase()] =
                                    line.substring(idx + 1).trim()
                            }
                        }
                        receivedToken.set(headers["authorization"])

                        val wsKey = headers["sec-websocket-key"]!!
                        val accept = Base64.getEncoder().encodeToString(
                            MessageDigest.getInstance("SHA-1")
                                .digest((wsKey + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray(Charsets.US_ASCII))
                        )
                        val resp = "HTTP/1.1 101 Switching Protocols\r\n" +
                            "Upgrade: websocket\r\n" +
                            "Connection: Upgrade\r\n" +
                            "Sec-WebSocket-Accept: $accept\r\n\r\n"
                        rawOut.write(resp.toByteArray(Charsets.US_ASCII))
                        rawOut.flush()

                        // Envia um Ping antes do handshake WearPhone; o WsClient deve responder com Pong mascarado
                        val pingData = "hb-1".toByteArray(Charsets.UTF_8)
                        writeServerWsFrame(rawOut, 0x9, pingData)

                        val wsIn = ServerWsInputStream(rawIn, onPong = { payload ->
                            pongPayloadRef.set(payload)
                            pongReceived.countDown()
                        })
                        val wsOut = ServerWsOutputStream(rawOut)

                        val sessionKey = Handshake.server(wsIn, wsOut, secret)
                        val serverLink = SecureLink(wsIn, wsOut, "ws-server", sessionKey, isServer = true)

                        val helloPkt = serverLink.receive()
                        assertEquals(Msg.LIST_APPS, helloPkt.type)

                        // Envia frame > 125 bytes para exercitar cabeçalho de 16 bits do WebSocket
                        val largeApps = (1..20).map { AppEntry("com.wearphone.app$it", "WearPhone App Número $it") }
                        serverLink.send(Msg.APPS, Codec.apps(largeApps))

                        val launchPkt = serverLink.receive()
                        assertEquals(Msg.LAUNCH_APP, launchPkt.type)
                        assertEquals("com.wearphone.app7", Codec.readStr(launchPkt.payload))

                        // Envia frame Close (0x8) para testar EOF limpo no cliente
                        writeServerWsFrame(rawOut, 0x8, ByteArray(0))
                    }
                } catch (t: Throwable) {
                    serverErr.set(t)
                }
            }
            serverThread.start()

            val room = Handshake.roomId(secret)
            val url = "ws://127.0.0.1:$port/wearphone/ws?room=$room&role=watch"
            WsClient.connect(url, token = expectedToken, connectTimeoutMs = 5000, readTimeoutMs = 5000).use { ws ->
                val sessionKey = Handshake.client(ws.input, ws.output, secret)
                val clientLink = SecureLink(ws.input, ws.output, "ws-client", sessionKey, isServer = false)

                clientLink.send(Msg.LIST_APPS)
                val appsPkt = clientLink.receive()
                assertEquals(Msg.APPS, appsPkt.type)
                val decodedApps = Codec.readApps(appsPkt.payload)
                assertEquals(20, decodedApps.size)
                assertEquals("com.wearphone.app20", decodedApps.last().pkg)

                clientLink.send(Msg.LAUNCH_APP, Codec.str("com.wearphone.app7"))

                assertTrue("Pong automático não recebido", pongReceived.await(5, TimeUnit.SECONDS))
                assertArrayEquals("hb-1".toByteArray(Charsets.UTF_8), pongPayloadRef.get())

                // Após Close do servidor, leitura deve retornar EOF (-1)
                try {
                    clientLink.receive()
                    fail("Esperava EOFException após frame Close")
                } catch (_: IOException) {
                    // esperado (EOFException em DataInputStream.readUnsignedByte)
                }
            }

            serverThread.join(5000)
            serverErr.get()?.let { throw it }
            assertEquals("Bearer $expectedToken", receivedToken.get())
            assertEquals("/wearphone/ws?room=$room&role=watch", receivedTarget.get())
        }
    }

    @Test
    fun wsClientRejectsInvalidAcceptHeader() {
        ServerSocket(0).use { serverSocket ->
            serverSocket.soTimeout = 5000
            val port = serverSocket.localPort
            val serverThread = Thread {
                runCatching {
                    serverSocket.accept().use { sock ->
                        val rawIn = BufferedInputStream(sock.getInputStream())
                        while (readAsciiLine(rawIn).isNotEmpty()) { /* drain */ }
                        val resp = "HTTP/1.1 101 Switching Protocols\r\n" +
                            "Upgrade: websocket\r\n" +
                            "Connection: Upgrade\r\n" +
                            "Sec-WebSocket-Accept: invalid-accept\r\n\r\n"
                        sock.getOutputStream().write(resp.toByteArray(Charsets.US_ASCII))
                        sock.getOutputStream().flush()
                    }
                }
            }
            serverThread.start()

            try {
                WsClient.connect("ws://127.0.0.1:$port/ws")
                fail("Esperava IOException por Sec-WebSocket-Accept inválido")
            } catch (_: IOException) {
                // esperado
            }
            serverThread.join(3000)
        }
    }

    private fun readAsciiLine(inp: InputStream): String {
        val out = ByteArrayOutputStream()
        while (true) {
            val b = inp.read()
            if (b == -1) throw IOException("EOF inesperado")
            if (b == '\n'.code) break
            if (b != '\r'.code) out.write(b)
        }
        return out.toString(Charsets.ISO_8859_1.name())
    }

    private fun writeServerWsFrame(out: OutputStream, opcode: Int, payload: ByteArray) {
        synchronized(out) {
            out.write(0x80 or opcode)
            when {
                payload.size <= 125 -> out.write(payload.size)
                payload.size <= 65_535 -> {
                    out.write(126)
                    out.write((payload.size ushr 8) and 0xFF)
                    out.write(payload.size and 0xFF)
                }
                else -> error("payload grande demais para helper de teste")
            }
            out.write(payload)
            out.flush()
        }
    }

    private class ServerWsOutputStream(private val rawOut: OutputStream) : OutputStream() {
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
        override fun write(b: ByteArray, off: Int, len: Int) {
            if (len == 0) return
            val slice = b.copyOfRange(off, off + len)
            synchronized(rawOut) {
                rawOut.write(0x82)
                when {
                    len <= 125 -> rawOut.write(len)
                    len <= 65_535 -> {
                        rawOut.write(126)
                        rawOut.write((len ushr 8) and 0xFF)
                        rawOut.write(len and 0xFF)
                    }
                    else -> error("payload grande demais")
                }
                rawOut.write(slice)
                rawOut.flush()
            }
        }
        override fun flush() = synchronized(rawOut) { rawOut.flush() }
    }

    private class ServerWsInputStream(
        rawIn: InputStream,
        private val onPong: (ByteArray) -> Unit,
    ) : InputStream() {
        private val dataIn = DataInputStream(rawIn)
        private var buf = ByteArray(0)
        private var pos = 0

        private fun nextFrame(): Boolean {
            while (pos >= buf.size) {
                val b0 = dataIn.read()
                if (b0 == -1) return false
                val b1 = dataIn.readUnsignedByte()
                val opcode = b0 and 0x0F
                val masked = (b1 and 0x80) != 0
                var len = (b1 and 0x7F)
                if (len == 126) len = dataIn.readUnsignedShort()
                val mask = ByteArray(4)
                if (masked) dataIn.readFully(mask)
                val payload = ByteArray(len)
                dataIn.readFully(payload)
                if (masked) {
                    for (i in payload.indices) {
                        payload[i] = (payload[i].toInt() xor mask[i and 3].toInt()).toByte()
                    }
                }
                when (opcode) {
                    0xA -> onPong(payload)
                    0x8 -> return false
                    0x2, 0x0 -> {
                        buf = payload
                        pos = 0
                    }
                }
            }
            return true
        }

        override fun read(): Int {
            if (!nextFrame()) return -1
            return buf[pos++].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (!nextFrame()) return -1
            val n = minOf(len, buf.size - pos)
            System.arraycopy(buf, pos, b, off, n)
            pos += n
            return n
        }
    }
}
