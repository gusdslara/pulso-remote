package com.wearports.pulso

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
import com.wearports.pulso.core.Codec
import com.wearports.pulso.core.Frame
import com.wearports.pulso.core.FrameRequest
import com.wearports.pulso.core.Gesture
import com.wearports.pulso.core.Handshake
import com.wearports.pulso.core.Hello
import com.wearports.pulso.core.Info
import com.wearports.pulso.core.Link
import com.wearports.pulso.core.Msg
import com.wearports.pulso.core.Pulso
import com.wearports.pulso.core.SecureLink
import com.wearports.pulso.core.StreamLink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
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

enum class ConnMode(val label: String) { BLUETOOTH("Bluetooth"), WIFI("Wi‑Fi LAN"), AUTO("Automático") }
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
    val fps = MutableStateFlow(0f)
    val toasts = MutableSharedFlow<String>(extraBufferCapacity = 4)

    private val viewport = MutableStateFlow<FrameRequest?>(null)
    private val io = Dispatchers.IO.limitedParallelism(1)
    @Volatile private var link: Link? = null
    private var job: Job? = null
    private var wifiCallback: ConnectivityManager.NetworkCallback? = null
    private val frameTimes = ArrayDeque<Long>()
    var mode: ConnMode = ConnMode.BLUETOOTH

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
                ConnMode.WIFI -> openWifi()
                ConnMode.AUTO -> try { openWifi() } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException && e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                    closeLink()
                    Log.i(TAG, "Wi‑Fi indisponível (${e.message}), usando Bluetooth")
                    openBluetooth()
                }
            }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            closeLink()
            state.value = ConnState(Status.ERROR, message = "Tempo esgotado ao conectar via ${mode.label}")
            return
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "falha ao conectar", e)
            closeLink()
            state.value = ConnState(Status.ERROR, message = e.message ?: "Falha ao conectar")
            return
        }
        link = l
        info.value = null
        val ctxScope = CoroutineScope(Dispatchers.IO + Job())
        try {
            l.send(Msg.HELLO, Hello(ctx.resources.displayMetrics.widthPixels, ctx.resources.displayMetrics.heightPixels).encode())
            viewport.value?.let { l.send(Msg.REQ_FRAME, it.encode()) }
            // Se o serviço do celular estiver desligado, ninguém responde.
            ctxScope.launch {
                delay(7000)
                if (info.value == null) {
                    state.value = ConnState(Status.ERROR, message = "O celular não respondeu. Ative o Pulso em Acessibilidade no celular.")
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
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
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

    // ---------- Bluetooth (Wear Data Layer) ----------

    private suspend fun openBluetooth(): Link {
        val nodes = Wearable.getCapabilityClient(ctx)
            .getCapability(Pulso.CAP_PHONE, CapabilityClient.FILTER_REACHABLE).await().nodes
        val node = nodes.firstOrNull { it.isNearby } ?: nodes.firstOrNull()
            ?: throw IOException("Celular não encontrado. Instale o Pulso no celular e confira o Bluetooth.")
        val cc = Wearable.getChannelClient(ctx)
        val ch = withTimeout(10_000) { cc.openChannel(node.id, Pulso.PATH_STREAM).await() }
        val inp = cc.getInputStream(ch).await()
        val out = cc.getOutputStream(ch).await()
        return StreamLink(inp, out, "Bluetooth") { cc.close(ch) }
    }

    // ---------- Wi‑Fi LAN ----------

    /** host|porta|segredoBase64 — usado só em builds de teste (emuladores sem Data Layer). */
    var debugEndpoint: String? = null

    private suspend fun openWifi(): Link {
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
        val uri = Uri.Builder().scheme("wear").path(Pulso.PATH_WIFI).build()
        val items = Wearable.getDataClient(ctx).getDataItems(uri).await()
        val map = try {
            items.firstOrNull()?.let { DataMapItem.fromDataItem(it).dataMap }
        } finally {
            items.release()
        }
        val ip = map?.getString("ip")
        val port = map?.getInt("port") ?: 0
        val secret = map?.getByteArray("secret")
        if (ip == null || secret == null || port == 0) {
            throw IOException("Wi‑Fi ainda não configurado. Abra o Pulso no celular com o Wi‑Fi ligado.")
        }
        val net = requestWifi()
        val sock = net.socketFactory.createSocket()
        try {
            sock.connect(InetSocketAddress(ip, port), 5000)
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

    /** Liga o Wi‑Fi do relógio (o Wear OS desliga quando há Bluetooth) e espera a rede. */
    private suspend fun requestWifi(): Network {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        return withTimeout(15_000) {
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

    companion object { private const val TAG = "PulsoClient" }
}
