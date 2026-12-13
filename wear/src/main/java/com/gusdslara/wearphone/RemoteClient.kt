package com.gusdslara.wearphone

import android.content.Context
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.Wearable
import com.gusdslara.wearphone.core.AppEntry
import com.gusdslara.wearphone.core.Codec
import com.gusdslara.wearphone.core.Frame
import com.gusdslara.wearphone.core.FrameRequest
import com.gusdslara.wearphone.core.Gesture
import com.gusdslara.wearphone.core.Handshake
import com.gusdslara.wearphone.core.Hello
import com.gusdslara.wearphone.core.Info
import com.gusdslara.wearphone.core.Link
import com.gusdslara.wearphone.core.Msg
import com.gusdslara.wearphone.core.SecureLink
import com.gusdslara.wearphone.core.StreamLink
import com.gusdslara.wearphone.core.WearPhone
import com.gusdslara.wearphone.core.WsClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import java.io.IOException
import java.net.InetSocketAddress
import kotlin.coroutines.resume

enum class ConnMode(val label: String) {
    BLUETOOTH("Bluetooth"),
    WIFI("Wi‑Fi LAN"),
    REMOTE("Remoto"),
    AUTO("Automático"),
}

enum class Quality(val label: String, val jpeg: Int) { LOW("Economia", 45), MID("Equilibrada", 62), HIGH("Nítida", 80) }

enum class Status { IDLE, CONNECTING, CONNECTED, ERROR }
data class ConnState(val status: Status, val transport: String? = null, val message: String? = null)

class ViewFrame(
    val image: ImageBitmap?,
    val x: Float, val y: Float, val w: Float, val h: Float,
    val screenW: Int, val screenH: Int,
    val screenOn: Boolean, val fluid: Boolean, val locked: Boolean,
    val at: Long,
) {
    val isFull get() = w > 0.98f && h > 0.98f
}

/** Conexão do relógio com o celular. Toda a rede roda em Dispatchers.IO. */
@OptIn(ExperimentalCoroutinesApi::class)
class RemoteClient(private val ctx: Context, private val scope: CoroutineScope) {
    val state = MutableStateFlow(ConnState(Status.IDLE))
    val frame = MutableStateFlow<ViewFrame?>(null)
    /** Último quadro da tela inteira: fica por baixo do zoom enquanto o detalhe carrega. */
    val base = MutableStateFlow<ViewFrame?>(null)
    val info = MutableStateFlow<Info?>(null)
    val apps = MutableStateFlow<List<AppEntry>>(emptyList())
    val fps = MutableStateFlow(0f)
    val toasts = MutableSharedFlow<String>(extraBufferCapacity = 4)

    private val viewport = MutableStateFlow<FrameRequest?>(null)
    private val io = Dispatchers.IO.limitedParallelism(1)
    @Volatile private var link: Link? = null
    private var job: Job? = null
    private var wifiCallback: ConnectivityManager.NetworkCallback? = null
    private val frameTimes = ArrayDeque<Long>()
    var mode: ConnMode = ConnMode.AUTO

    private data class PhoneConfig(
        val ip: String?,
        val port: Int,
        val secret: ByteArray?,
        val relayEnabled: Boolean,
        val relayUrl: String,
        val relayToken: String,
    )

    init {
        // Envia mudanças de zoom/posição com debounce, para não inundar o link.
        scope.launch(io) {
            viewport.collectLatest { req ->
                if (req != null) { delay(90); sendNow(Msg.REQ_FRAME, req.encode()) }
            }
        }
    }

    fun connect(m: ConnMode = mode) {
        mode = m
        job?.cancel()
        closeLink()
        job = scope.launch(Dispatchers.IO) { session() }
    }

    fun disconnect() {
        job?.cancel()
        job = null
        closeLink()
        state.value = ConnState(Status.IDLE)
    }

    private suspend fun session() {
        state.value = ConnState(Status.CONNECTING, message = "Conectando via ${mode.label}…")
        val l = try {
            when (mode) {
                ConnMode.BLUETOOTH -> openBluetooth()
                ConnMode.WIFI -> openWifi(fast = false)
                ConnMode.REMOTE -> openRemote()
                ConnMode.AUTO -> openAuto()
            }
        } catch (e: TimeoutCancellationException) {
            closeLink()
            state.value = ConnState(Status.ERROR, message = "Tempo esgotado ao conectar via ${mode.label}")
            return
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "falha ao conectar", e)
            closeLink()
            state.value = ConnState(Status.ERROR, message = e.message ?: "Falha ao conectar")
            return
        }
        link = l
        info.value = null
        apps.value = emptyList()
        val ctxScope = CoroutineScope(Dispatchers.IO + Job())
        try {
            l.send(Msg.HELLO, Hello(ctx.resources.displayMetrics.widthPixels, ctx.resources.displayMetrics.heightPixels).encode())
            viewport.value?.let { l.send(Msg.REQ_FRAME, it.encode()) }
            // Se o serviço do celular estiver desligado, ninguém responde.
            ctxScope.launch {
                delay(7000)
                if (info.value == null) {
                    state.value = ConnState(Status.ERROR, message = "O celular não respondeu. Ative o WearPhone em Acessibilidade no celular.")
                    l.close()
                }
            }
            ctxScope.launch {
                while (isActive) { delay(5000); runCatching { l.send(Msg.PING) } }
            }
            while (true) {
                val p = l.receive()
                when (p.type) {
                    Msg.INFO -> {
                        info.value = Info.decode(p.payload)
                        if (state.value.status != Status.CONNECTED) state.value = ConnState(Status.CONNECTED, l.label)
                    }
                    Msg.FRAME -> onFrame(Frame.decode(p.payload))
                    Msg.TOAST -> toasts.tryEmit(Codec.readStr(p.payload))
                    Msg.APPS -> apps.value = Codec.readApps(p.payload)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (state.value.status != Status.ERROR) {
                state.value = ConnState(Status.ERROR, message = "Conexão perdida")
            }
        } finally {
            ctxScope.coroutineContext[Job]?.cancel()
            closeLink()
        }
    }

    private suspend fun openAuto(): Link {
        val nearby = hasNearbyPhone()
        val errors = ArrayList<String>()

        suspend fun attempt(name: String, block: suspend () -> Link): Link? = try {
            block()
        } catch (e: CancellationException) {
            if (e !is TimeoutCancellationException) throw e
            closeLink()
            errors += "$name: tempo esgotado"
            null
        } catch (e: Exception) {
            closeLink()
            Log.i(TAG, "$name indisponível (${e.message})")
            errors += "$name: ${e.message ?: "falhou"}"
            null
        }

        attempt("Wi‑Fi") { openWifi(fast = true) }?.let { return it }
        if (nearby) {
            attempt("Bluetooth") { openBluetooth() }?.let { return it }
        }
        attempt("Remoto") { openRemote() }?.let { return it }
        throw IOException(errors.lastOrNull() ?: "Falha ao conectar")
    }

    private suspend fun hasNearbyPhone(): Boolean = runCatching {
        withTimeout(2000) {
            Wearable.getCapabilityClient(ctx)
                .getCapability(WearPhone.CAP_PHONE, CapabilityClient.FILTER_REACHABLE)
                .await()
                .nodes
                .any { it.isNearby }
        }
    }.getOrDefault(false)

    private fun onFrame(f: Frame) {
        val img = if (f.jpeg.isNotEmpty()) {
            BitmapFactory.decodeByteArray(f.jpeg, 0, f.jpeg.size)?.asImageBitmap()
        } else null
        val now = SystemClock.uptimeMillis()
        val prev = frame.value
        val vf = ViewFrame(
            img ?: prev?.image, f.x, f.y, f.w, f.h, f.screenW, f.screenH,
            f.screenOn, f.fluid, f.locked, now,
        ).let { if (img == null && prev != null) ViewFrame(prev.image, prev.x, prev.y, prev.w, prev.h, f.screenW, f.screenH, f.screenOn, f.fluid, f.locked, now) else it }
        frame.value = vf
        if (img != null && vf.isFull) base.value = vf
        if (state.value.status != Status.CONNECTED) state.value = ConnState(Status.CONNECTED, link?.label)
        if (img != null) {
            frameTimes.addLast(now)
            while (frameTimes.size > 1 && now - frameTimes.first() > 3000) frameTimes.removeFirst()
            fps.value = if (frameTimes.size > 1) (frameTimes.size - 1) * 1000f / (now - frameTimes.first()).coerceAtLeast(1) else 0f
        }
        // Pede o próximo quadro (sempre 1 pedido em andamento = controle de fluxo natural).
        viewport.value?.let { sendAsync(Msg.REQ_FRAME, it.encode()) }
    }

    // ---------- comandos ----------

    fun setViewport(req: FrameRequest) {
        if (!req.sameRegion(viewport.value)) viewport.value = req
    }

    fun gesture(g: Gesture) = sendAsync(Msg.GESTURE, g.encode())
    fun action(a: Int) = sendAsync(Msg.ACTION, Codec.int(a))
    fun pin(digits: String, submit: Boolean = true) = sendAsync(Msg.PIN, Codec.pin(digits, submit))
    fun text(s: String) = sendAsync(Msg.TEXT, Codec.str(s))
    fun listApps() = sendAsync(Msg.LIST_APPS, Link.EMPTY)
    fun launchApp(pkg: String) = sendAsync(Msg.LAUNCH_APP, Codec.str(pkg))

    private fun sendAsync(type: Int, payload: ByteArray) {
        scope.launch(io) { sendNow(type, payload) }
    }

    private fun sendNow(type: Int, payload: ByteArray) {
        val l = link ?: return
        try { l.send(type, payload) } catch (e: Exception) { Log.w(TAG, "envio falhou: ${e.message}") }
    }

    private fun closeLink() {
        link?.close()
        link = null
        wifiCallback?.let { cb ->
            runCatching { (ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).unregisterNetworkCallback(cb) }
        }
        wifiCallback = null
    }

    // ---------- Configuração via Data Layer + cache local ----------

    private suspend fun readPhoneConfig(): PhoneConfig {
        val prefs = WearPrefs(ctx)
        val map = runCatching {
            val uri = Uri.Builder().scheme("wear").path(WearPhone.PATH_WIFI).build()
            val items = Wearable.getDataClient(ctx).getDataItems(uri).await()
            try {
                items.firstOrNull()?.let { DataMapItem.fromDataItem(it).dataMap }
            } finally {
                items.release()
            }
        }.getOrNull()

        if (map != null) {
            val ip = map.getString("ip")?.takeIf { it.isNotBlank() }
            val port = map.getInt("port", 0)
            val secret = map.getByteArray("secret")
            val relayEnabled = if (map.containsKey("relayEnabled")) map.getBoolean("relayEnabled", true) else true
            val relayUrl = map.getString("relayUrl")?.takeIf { it.isNotBlank() } ?: WearPhone.DEFAULT_RELAY_URL
            val relayToken = map.getString("relayToken")?.trim() ?: ""
            if (secret != null) {
                prefs.cachedSecret = secret
                prefs.cachedRelayEnabled = relayEnabled
                prefs.cachedRelayUrl = relayUrl
                prefs.cachedRelayToken = relayToken
            }
            return PhoneConfig(ip, port, secret ?: prefs.cachedSecret, relayEnabled, relayUrl, relayToken)
        }

        return PhoneConfig(
            ip = null,
            port = 0,
            secret = prefs.cachedSecret,
            relayEnabled = prefs.cachedRelayEnabled,
            relayUrl = prefs.cachedRelayUrl.ifBlank { WearPhone.DEFAULT_RELAY_URL },
            relayToken = prefs.cachedRelayToken,
        )
    }

    // ---------- Bluetooth (Wear Data Layer) ----------

    private suspend fun openBluetooth(): Link {
        val nodes = Wearable.getCapabilityClient(ctx)
            .getCapability(WearPhone.CAP_PHONE, CapabilityClient.FILTER_REACHABLE).await().nodes
        val node = nodes.firstOrNull { it.isNearby } ?: nodes.firstOrNull()
            ?: throw IOException("Celular não encontrado. Instale o WearPhone no celular e confira o Bluetooth.")
        val cc = Wearable.getChannelClient(ctx)
        val ch = withTimeout(10_000) { cc.openChannel(node.id, WearPhone.PATH_STREAM).await() }
        val inp = cc.getInputStream(ch).await()
        val out = cc.getOutputStream(ch).await()
        return StreamLink(inp, out, "Bluetooth") { cc.close(ch) }
    }

    // ---------- Wi‑Fi LAN ----------

    /** host|porta|segredoBase64 — usado só em builds de teste (emuladores sem Data Layer). */
    var debugEndpoint: String? = null

    private suspend fun openWifi(fast: Boolean = false): Link {
        debugEndpoint?.split("|")?.takeIf { it.size == 3 }?.let { (host, port, sec) ->
            val sock = java.net.Socket()
            try {
                sock.connect(InetSocketAddress(host, port.toInt()), 5000)
            } catch (e: Exception) {
                runCatching { sock.close() }
                throw IOException("Celular não alcançável em $host (mesma rede Wi‑Fi?)", e)
            }
            sock.tcpNoDelay = true
            val key = Handshake.client(sock.getInputStream(), sock.getOutputStream(), android.util.Base64.decode(sec, 0))
            sock.soTimeout = 20000
            return SecureLink(sock.getInputStream(), sock.getOutputStream(), "Wi‑Fi", key, isServer = false) { sock.close() }
        }
        val cfg = readPhoneConfig()
        val ip = cfg.ip
        val port = cfg.port
        val secret = cfg.secret
        if (ip == null || secret == null || port == 0) {
            throw IOException("Wi‑Fi ainda não configurado. Abra o WearPhone no celular com o Wi‑Fi ligado.")
        }
        val net = activeWifiNetwork() ?: requestWifi(if (fast) 3_000L else 15_000L)
        val sock = net.socketFactory.createSocket()
        try {
            sock.connect(InetSocketAddress(ip, port), if (fast) 2500 else 5000)
            sock.tcpNoDelay = true
            sock.soTimeout = 8000
            val key = Handshake.client(sock.getInputStream(), sock.getOutputStream(), secret)
            sock.soTimeout = 20000
            return SecureLink(sock.getInputStream(), sock.getOutputStream(), "Wi‑Fi", key, isServer = false) { sock.close() }
        } catch (e: Exception) {
            runCatching { sock.close() }
            throw IOException("Celular não alcançável em $ip (mesma rede Wi‑Fi?)", e)
        }
    }

    // ---------- Relay WebSocket E2EE (Remoto) ----------

    private suspend fun openRemote(): Link {
        val cfg = readPhoneConfig()
        val secret = cfg.secret ?: throw IOException("Conecte uma vez perto do celular para parear.")
        if (!cfg.relayEnabled) throw IOException("Acesso remoto desativado no celular.")
        val baseUrl = cfg.relayUrl.ifBlank { WearPhone.DEFAULT_RELAY_URL }
        val sep = if ('?' in baseUrl) '&' else '?'
        val fullUrl = "${baseUrl}${sep}role=watch&room=${Handshake.roomId(secret)}"

        val net = activeInternetNetwork() ?: requestWifi(10_000L)
        val ws = WsClient.connect(
            fullUrl,
            token = cfg.relayToken.ifBlank { null },
            socketFactory = net.socketFactory,
            connectTimeoutMs = 8000,
            readTimeoutMs = 25_000,
        )
        try {
            ws.output.write(0x01)
            ws.output.flush()
            val key = Handshake.client(ws.input, ws.output, secret)
            return SecureLink(ws.input, ws.output, "Remoto", key, isServer = false) { ws.close() }
        } catch (t: Throwable) {
            runCatching { ws.close() }
            throw t
        }
    }

    @Suppress("DEPRECATION")
    private fun activeWifiNetwork(): Network? {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val active = cm.activeNetwork
        if (active != null && cm.getNetworkCapabilities(active)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) {
            return active
        }
        return cm.allNetworks.firstOrNull {
            cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }
    }

    @Suppress("DEPRECATION")
    private fun activeInternetNetwork(): Network? {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        fun isDirectInternet(n: Network): Boolean {
            val caps = cm.getNetworkCapabilities(n) ?: return false
            if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return false
            return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        }
        cm.activeNetwork?.let { if (isDirectInternet(it)) return it }
        return cm.allNetworks.firstOrNull { isDirectInternet(it) }
    }

    /** Liga o Wi‑Fi do relógio (o Wear OS desliga quando há Bluetooth) e espera a rede. */
    private suspend fun requestWifi(timeoutMs: Long = 15_000L): Network {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        return withTimeout(timeoutMs) {
            suspendCancellableCoroutine { cont ->
                val cb = object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        if (cont.isActive) cont.resume(network)
                    }
                }
                wifiCallback = cb
                cm.requestNetwork(
                    NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), cb,
                )
                cont.invokeOnCancellation { runCatching { cm.unregisterNetworkCallback(cb) }; wifiCallback = null }
            }
        }
    }

    companion object { private const val TAG = "WearPhoneClient" }
}
