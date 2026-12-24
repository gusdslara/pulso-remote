package com.gusdslara.wearphone

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Context
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.PowerManager
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.ChannelClient
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.gusdslara.wearphone.core.Feature
import com.gusdslara.wearphone.core.Handshake
import com.gusdslara.wearphone.core.Info
import com.gusdslara.wearphone.core.SecureLink
import com.gusdslara.wearphone.core.StreamLink
import com.gusdslara.wearphone.core.WearPhone
import com.gusdslara.wearphone.core.WsClient
import com.gusdslara.wearphone.core.WsConnection
import java.io.EOFException
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * Coração do app do celular. Enquanto o serviço de acessibilidade estiver ativo:
 * aceita conexões do relógio (Bluetooth via Wear Data Layer, Wi‑Fi LAN e relay WebSocket E2EE),
 * captura a tela e executa comandos.
 */
class WearPhoneService : AccessibilityService() {
    lateinit var capturer: Capturer
    lateinit var control: Controller
    lateinit var fields: Fields
    lateinit var prefs: PhonePrefs
    val sessions = CopyOnWriteArrayList<Session>()

    private var server: ServerSocket? = null
    @Volatile private var publishedIp: String? = null
    @Volatile private var hasPublished = false

    @Volatile private var relayActive = false
    @Volatile private var relayGen = 0L
    @Volatile private var relaySocket: WsConnection? = null
    private var relayThread: Thread? = null

    private val channelClient by lazy { Wearable.getChannelClient(this) }

    private val channelCallback = object : ChannelClient.ChannelCallback() {
        override fun onChannelOpened(channel: ChannelClient.Channel) {
            if (channel.path != WearPhone.PATH_STREAM) return
            if (prefs.revoked) { channelClient.close(channel); return }
            thread(name = "wearphone-bt") {
                try {
                    val inp = Tasks.await(channelClient.getInputStream(channel))
                    val out = Tasks.await(channelClient.getOutputStream(channel))
                    val link = StreamLink(inp, out, "Bluetooth") { channelClient.close(channel) }
                    Session(this@WearPhoneService, link).run()
                } catch (t: Throwable) {
                    Log.w(TAG, "canal BT falhou", t)
                    runCatching { channelClient.close(channel) }
                }
            }
        }

        override fun onChannelClosed(channel: ChannelClient.Channel, closeReason: Int, appErrorCode: Int) {
            sessions.filter { it.link.label == "Bluetooth" }.forEach { it.close() }
        }
    }

    private val netCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onLinkPropertiesChanged(network: Network, lp: LinkProperties) = publishWifi()
        override fun onLost(network: Network) = publishWifi()
        override fun onAvailable(network: Network) = publishWifi()
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        prefs = PhonePrefs(this)
        capturer = Capturer(this)
        control = Controller(this)
        fields = Fields(this)
        channelClient.registerChannelCallback(channelCallback)
        if (prefs.wifiEnabled) startServer()
        publishWifi(force = true)
        runCatching { (getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager).registerDefaultNetworkCallback(netCallback) }
        if (prefs.relayEnabled && prefs.relayUrl.isNotBlank()) startRelay()
        PhoneState.revoked.value = prefs.revoked
        PhoneState.serviceOn.value = true
        Log.i(TAG, "WearPhone ativo")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!::fields.isInitialized) return
        val fromField = event?.eventType == AccessibilityEvent.TYPE_VIEW_FOCUSED || event?.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED
        // Sem relógio, só interessa lembrar quais campos são de senha.
        if (event != null && fromField && (event.isPassword || sessions.isNotEmpty())) {
            event.source?.let { fields.onField(it, event.isPassword) }
        }
        fields.onChanged()
    }
    override fun onInterrupt() {}

    override fun onDestroy() {
        instance = null
        PhoneState.serviceOn.value = false
        runCatching { channelClient.unregisterChannelCallback(channelCallback) }
        runCatching { (getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager).unregisterNetworkCallback(netCallback) }
        stopRelay()
        stopServer()
        sessions.forEach { it.close() }
        if (::control.isInitialized) control.release()
        if (::fields.isInitialized) fields.release()
        if (::capturer.isInitialized) capturer.release()
        super.onDestroy()
    }

    // ---------- Wi‑Fi LAN ----------

    fun setWifiEnabled(on: Boolean) {
        prefs.wifiEnabled = on
        if (on) startServer() else {
            stopServer()
            publishWifi(force = true)
        }
    }

    @Synchronized
    private fun startServer() {
        if (server != null || prefs.revoked) return
        val ss = ServerSocket()
        ss.reuseAddress = true
        try {
            ss.bind(InetSocketAddress(WearPhone.TCP_PORT))
        } catch (_: Exception) {
            ss.bind(InetSocketAddress(0))
        }
        server = ss
        thread(name = "wearphone-tcp") {
            while (!ss.isClosed) {
                val s = try { ss.accept() } catch (_: Exception) { break }
                thread(name = "wearphone-tcp-client") { handleTcp(s) }
            }
        }
        publishWifi(force = true)
    }

    private fun handleTcp(s: Socket) {
        try {
            s.tcpNoDelay = true
            s.soTimeout = 8000
            val key = Handshake.server(s.getInputStream(), s.getOutputStream(), prefs.secret)
            s.soTimeout = 30000 // o relógio manda PING a cada 5 s
            val link = SecureLink(s.getInputStream(), s.getOutputStream(), "Wi‑Fi", key, isServer = true) { s.close() }
            Session(this, link).run()
        } catch (t: Throwable) {
            Log.w(TAG, "conexão Wi‑Fi recusada: ${t.message}")
            runCatching { s.close() }
        }
    }

    @Synchronized
    private fun stopServer() {
        runCatching { server?.close() }
        server = null
        sessions.filter { it.link.label == "Wi‑Fi" }.forEach { it.close() }
        PhoneState.lanAddress.value = null
    }

    @Suppress("DEPRECATION")
    private fun wifiIp(): String? {
        val cm = getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager
        for (n in cm.allNetworks) {
            val caps = cm.getNetworkCapabilities(n) ?: continue
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            ) continue
            val lp = cm.getLinkProperties(n) ?: continue
            lp.linkAddresses.firstOrNull { it.address is Inet4Address && !it.address.isLoopbackAddress }
                ?.let { return it.address.hostAddress }
        }
        return null
    }

    /** Publica IP/porta/segredo/configuração de relay no Data Layer para o relógio. */
    private fun publishWifi(force: Boolean = false) {
        val ss = server
        val ip = if (ss != null) wifiIp() else null
        PhoneState.lanAddress.value = if (ss != null && ip != null) "$ip:${ss.localPort}" else null
        if (!force && hasPublished && ip == publishedIp) return
        hasPublished = true
        publishedIp = ip
        val req = PutDataMapRequest.create(WearPhone.PATH_WIFI).apply {
            dataMap.putString("ip", ip ?: "")
            dataMap.putInt("port", ss?.localPort ?: 0)
            // Revogado: sem chave, e o aviso faz o relógio apagar a cópia dele.
            dataMap.putBoolean("revoked", prefs.revoked)
            if (!prefs.revoked) dataMap.putByteArray("secret", prefs.secret)
            dataMap.putString("device", deviceName())
            dataMap.putBoolean("relayEnabled", prefs.relayEnabled)
            dataMap.putString("relayUrl", prefs.relayUrl.trim())
            dataMap.putString("relayToken", prefs.relayToken.trim())
        }.asPutDataRequest().setUrgent()
        Wearable.getDataClient(this).putDataItem(req)
            .addOnFailureListener { Log.w(TAG, "falha ao publicar config no Data Layer", it) }
    }

    // ---------- Relay WebSocket E2EE ----------

    fun updateRelayConfig(enabled: Boolean, url: String, token: String) {
        prefs.relayEnabled = enabled
        prefs.relayUrl = url.trim()
        prefs.relayToken = token.trim()
        publishWifi(force = true)
        stopRelay()
        if (enabled && prefs.relayUrl.isNotBlank()) startRelay()
    }

    @Synchronized
    private fun startRelay() {
        val baseUrl = prefs.relayUrl.trim()
        if (!prefs.relayEnabled || baseUrl.isEmpty() || prefs.revoked) {
            PhoneState.relayStatus.value = null
            return
        }
        if (relayActive) return
        relayActive = true
        val gen = ++relayGen
        val token = prefs.relayToken.trim().ifBlank { null }
        relayThread = thread(name = "wearphone-relay") {
            var backoffMs = 2000L
            while (relayActive && relayGen == gen) {
                var ws: WsConnection? = null
                var sessionRan = false
                try {
                    PhoneState.relayStatus.value = "Conectando…"
                    val room = Handshake.roomId(prefs.secret)
                    val sep = if ('?' in baseUrl) '&' else '?'
                    val fullUrl = "${baseUrl}${sep}role=phone&room=$room"
                    ws = WsClient.connect(
                        fullUrl,
                        token = token,
                        connectTimeoutMs = 8000,
                        readTimeoutMs = 0,
                    )
                    if (!relayActive || relayGen != gen) {
                        runCatching { ws.close() }
                        break
                    }
                    relaySocket = ws
                    backoffMs = 2000L
                    PhoneState.relayStatus.value = "Conectado ao relay"

                    // Aguarda o byte de entrada do relógio antes de iniciar o Handshake (o relay não faz buffer sem o par).
                    val knock = ws.input.read()
                    if (knock == -1) throw EOFException("Relay encerrou conexão")

                    val key = Handshake.server(ws.input, ws.output, prefs.secret)
                    val link = SecureLink(ws.input, ws.output, "Remoto", key, isServer = true) { ws.close() }
                    sessionRan = true
                    Session(this@WearPhoneService, link).run()
                } catch (t: Throwable) {
                    if (!relayActive || relayGen != gen) break
                    Log.w(TAG, "relay desconectado: ${t.message}")
                    if (!sessionRan) {
                        PhoneState.relayStatus.value = "Erro: ${t.message ?: "falha de conexão"}"
                    }
                } finally {
                    if (relaySocket === ws) relaySocket = null
                    runCatching { ws?.close() }
                }

                if (!relayActive || relayGen != gen) break
                val waitMs = if (sessionRan) 1000L else backoffMs
                if (!sessionRan) backoffMs = (backoffMs * 2).coerceAtMost(15_000L)
                try {
                    Thread.sleep(waitMs)
                } catch (_: InterruptedException) {
                    break
                }
            }
            if (relayGen == gen && !relayActive) {
                PhoneState.relayStatus.value = null
            }
        }
    }

    @Synchronized
    private fun stopRelay() {
        relayActive = false
        relayGen++
        runCatching { relaySocket?.close() }
        relaySocket = null
        relayThread?.interrupt()
        relayThread = null
        sessions.filter { it.link.label == "Remoto" }.forEach { it.close() }
        PhoneState.relayStatus.value = null
    }

    // ---------- desconectar o relógio ----------

    /** Fecha todos os caminhos. A chave já foi trocada em [setRevoked]. */
    private fun applyRevoked() {
        if (prefs.revoked) {
            stopRelay()
            stopServer()
            sessions.forEach { it.close() }
        } else {
            if (prefs.wifiEnabled) startServer()
            if (prefs.relayEnabled && prefs.relayUrl.isNotBlank()) startRelay()
        }
        publishWifi(force = true)
    }

    // ---------- utilidades ----------

    fun isLocked() = (getSystemService(KEYGUARD_SERVICE) as KeyguardManager).isKeyguardLocked

    fun isScreenOn() = (getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive

    @Suppress("DEPRECATION")
    fun screenSize(): Pair<Int, Int> {
        val d = (getSystemService(DISPLAY_SERVICE) as DisplayManager).getDisplay(Display.DEFAULT_DISPLAY)
        val p = Point(); d.getRealSize(p)
        return p.x to p.y
    }

    fun info(): Info {
        val (w, h) = screenSize()
        val km = getSystemService(KEYGUARD_SERVICE) as KeyguardManager
        return Info(w, h, isScreenOn(), km.isKeyguardLocked, PhoneState.fluid.value, deviceName(), Feature.ALL)
    }

    private fun deviceName(): String = Build.MODEL ?: "Celular"

    fun broadcastInfo() = sessions.forEach { it.sendInfo() }

    fun broadcastToast(msg: String) = sessions.forEach { it.toast(msg) }

    companion object {
        private const val TAG = "WearPhone"
        @Volatile var instance: WearPhoneService? = null

        /** Desconecta o relógio (ou permite de novo). Vale mesmo com o serviço desligado. */
        fun setRevoked(ctx: Context, on: Boolean) {
            val prefs = PhonePrefs(ctx)
            if (on) prefs.revoke() else prefs.allow()
            PhoneState.revoked.value = on
            instance?.let { svc -> thread(name = "wearphone-revoke") { svc.applyRevoked() } }
        }
    }
}
