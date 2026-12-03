package com.wearports.pulso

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
import com.google.android.gms.wearable.ChannelClient
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.tasks.Tasks
import com.wearports.pulso.core.Handshake
import com.wearports.pulso.core.Info
import com.wearports.pulso.core.Pulso
import com.wearports.pulso.core.SecureLink
import com.wearports.pulso.core.StreamLink
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * Coração do app do celular. Enquanto o serviço de acessibilidade estiver ativo:
 * aceita conexões do relógio (Bluetooth via Wear Data Layer e Wi‑Fi LAN), captura a tela e executa comandos.
 */
class PulsoService : AccessibilityService() {
    lateinit var capturer: Capturer
    lateinit var control: Controller
    lateinit var prefs: PhonePrefs
    val sessions = CopyOnWriteArrayList<Session>()

    private var server: ServerSocket? = null
    private var publishedIp: String? = null
    private val channelClient by lazy { Wearable.getChannelClient(this) }

    private val channelCallback = object : ChannelClient.ChannelCallback() {
        override fun onChannelOpened(channel: ChannelClient.Channel) {
            if (channel.path != Pulso.PATH_STREAM) return
            thread(name = "pulso-bt") {
                try {
                    val inp = Tasks.await(channelClient.getInputStream(channel))
                    val out = Tasks.await(channelClient.getOutputStream(channel))
                    val link = StreamLink(inp, out, "Bluetooth") { channelClient.close(channel) }
                    Session(this@PulsoService, link).run()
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
        channelClient.registerChannelCallback(channelCallback)
        if (prefs.wifiEnabled) startServer()
        runCatching { (getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager).registerDefaultNetworkCallback(netCallback) }
        PhoneState.serviceOn.value = true
        Log.i(TAG, "Pulso ativo")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onDestroy() {
        instance = null
        PhoneState.serviceOn.value = false
        runCatching { channelClient.unregisterChannelCallback(channelCallback) }
        runCatching { (getSystemService(CONNECTIVITY_SERVICE) as ConnectivityManager).unregisterNetworkCallback(netCallback) }
        stopServer()
        sessions.forEach { it.close() }
        if (::control.isInitialized) control.release()
        if (::capturer.isInitialized) capturer.release()
        super.onDestroy()
    }

    // ---------- Wi‑Fi LAN ----------

    fun setWifiEnabled(on: Boolean) {
        prefs.wifiEnabled = on
        if (on) startServer() else stopServer()
    }

    @Synchronized
    private fun startServer() {
        if (server != null) return
        val ss = ServerSocket()
        ss.reuseAddress = true
        try {
            ss.bind(InetSocketAddress(Pulso.TCP_PORT))
        } catch (_: Exception) {
            ss.bind(InetSocketAddress(0))
        }
        server = ss
        thread(name = "pulso-tcp") {
            while (!ss.isClosed) {
                val s = try { ss.accept() } catch (_: Exception) { break }
                thread(name = "pulso-tcp-client") { handleTcp(s) }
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

    /** Publica IP/porta/segredo no Data Layer: o relógio usa para conectar por Wi‑Fi sem digitar nada. */
    private fun publishWifi(force: Boolean = false) {
        val ss = server ?: return
        val ip = wifiIp()
        PhoneState.lanAddress.value = ip?.let { "$it:${ss.localPort}" }
        if (ip == null || (!force && ip == publishedIp)) return
        publishedIp = ip
        val req = PutDataMapRequest.create(Pulso.PATH_WIFI).apply {
            dataMap.putString("ip", ip)
            dataMap.putInt("port", ss.localPort)
            dataMap.putByteArray("secret", prefs.secret)
            dataMap.putString("device", deviceName())
        }.asPutDataRequest().setUrgent()
        Wearable.getDataClient(this).putDataItem(req)
            .addOnFailureListener { Log.w(TAG, "falha ao publicar Wi‑Fi", it) }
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
        return Info(w, h, isScreenOn(), km.isKeyguardLocked, PhoneState.fluid.value, deviceName())
    }

    private fun deviceName(): String = Build.MODEL ?: "Celular"

    fun broadcastToast(msg: String) = sessions.forEach { it.toast(msg) }

    companion object {
        private const val TAG = "Pulso"
        @Volatile var instance: PulsoService? = null
    }
}
