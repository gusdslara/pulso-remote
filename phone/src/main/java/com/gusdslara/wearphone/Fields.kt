package com.gusdslara.wearphone

import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import com.gusdslara.wearphone.core.Bounds
import com.gusdslara.wearphone.core.FieldEditor
import com.gusdslara.wearphone.core.FieldInfo
import com.gusdslara.wearphone.core.FieldSnapshot
import com.gusdslara.wearphone.core.SecretField
import com.gusdslara.wearphone.core.SecretMemory
import com.gusdslara.wearphone.core.TextBuf
import com.gusdslara.wearphone.core.TextEditMsg
import com.gusdslara.wearphone.core.TextState
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Campo de texto em foco no celular: avisa o relógio, mostra o conteúdo e aplica as edições.
 * O filtro de campo protegido acontece aqui, antes de serializar; nenhum conteúdo vai para log.
 */
class Fields(private val svc: WearPhoneService) {
    private val worker = Executors.newSingleThreadScheduledExecutor()
    private val editor = FieldEditor((System.nanoTime() and 0xFFFFFF).toInt())
    private val secrets = SecretMemory()
    private var pending: ScheduledFuture<*>? = null
    private var recheck: ScheduledFuture<*>? = null
    private var watch: ScheduledFuture<*>? = null
    private var lastInfo = FieldInfo.NONE
    private var lastToken = 0

    /** Quem avisou que ganhou o foco ou mudou de texto por último. */
    @Volatile private var lastFocus: AccessibilityNodeInfo? = null

    /** Evento vindo de um campo. [secret]: lembra dele mesmo sem relógio conectado, antes de "mostrar senha". */
    fun onField(node: AccessibilityNodeInfo, secret: Boolean) {
        if (node.isEditable) lastFocus = node
        if (secret) run { secrets.secure(node.windowId, keysOf(node), true) }
    }

    /** Algo mudou nos campos do celular. Junta rajadas de eventos num aviso só e confere de novo quando tudo assenta. */
    @Synchronized
    fun onChanged() {
        if (svc.sessions.none { it.editsText }) return
        recheck?.cancel(false)
        recheck = later(RECHECK) { publish(force = false) }
        if (pending != null) return
        pending = later(150) {
            synchronized(this) { pending = null } // o que chegar durante a leitura pede outra
            publish(force = false)
        }
    }

    private fun later(ms: Long, block: () -> Unit) =
        runCatching { worker.schedule({ guarded(block) }, ms, TimeUnit.MILLISECONDS) }.getOrNull()

    /** Relógio novo na linha: manda o estado mesmo que não tenha mudado. */
    fun refresh() = run { publish(force = true) }

    fun sendText(to: Session) = run { to.sendText(state()); keepWatching() }

    /** Com alguém escrevendo no relógio, confere o campo a cada segundo: nem todo app avisa todas as mudanças. */
    private fun keepWatching() {
        watch?.cancel(false)
        watch = if (svc.sessions.none { it.watchingText }) null else later(1000) {
            publish(force = false, onlyNews = true)
            keepWatching()
        }
    }

    fun edit(from: Session, e: TextEditMsg) = run {
        val node = focused() ?: return@run from.sendText(TextState.none(TextState.CONFLICT, e.seq))
        val before = read(node)
        val target = editor.resolve(before, e)
            ?: return@run from.sendText(editor.state(before, TextState.CONFLICT, e.seq))
        val ok = write(node, before, target) && (before.secure || settle(node, before.buf.text, target.text))
        val after = read(node)
        from.sendText(editor.state(after, if (ok) TextState.OK else TextState.REJECTED, e.seq))
    }

    /** Edição vinda de um relógio 2.0.1, que não vê o conteúdo. */
    fun legacy(change: (FieldSnapshot) -> TextBuf) = run {
        val node = focused() ?: return@run svc.broadcastToast("Toque num campo de texto primeiro")
        val s = read(node)
        if (!write(node, s, change(s))) svc.broadcastToast("Este campo não aceitou o texto")
    }

    fun enter() = run {
        val node = focused() ?: return@run svc.broadcastToast("Nenhum campo de texto em foco")
        if (!node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)) {
            svc.broadcastToast("Este campo não aceitou o Enter")
        }
    }

    fun release() { worker.shutdownNow() }

    // ---------- leitura ----------

    private fun publish(force: Boolean, onlyNews: Boolean = false) {
        // Trocas de tela deixam o foco vazio por um instante: só acredita se continuar assim.
        val node = focused() ?: if (lastInfo.focused) { Thread.sleep(BLINK); focused() } else null
        val snap = node?.let { read(it) }
        // O PIN do bloqueio tem tela própria no relógio, e o campo dele ainda existe por um instante depois de aberto.
        val offer = snap != null && !svc.isLocked() && !(snap.secure && node.packageName == SYSTEM_UI)
        val info = if (snap == null || !offer) FieldInfo.NONE else FieldInfo(true, snap.secure, snap.bounds)
        if (force || info != lastInfo) {
            lastInfo = info
            svc.sessions.forEach { it.sendField(info) }
        }
        val watching = svc.sessions.filter { it.watchingText }
        if (watching.isNotEmpty()) {
            val st = if (snap == null) TextState.none() else editor.state(snap)
            if (onlyNews && st.token == lastToken) return
            lastToken = st.token
            watching.forEach { it.sendText(st) }
        }
    }

    private fun state(): TextState {
        val snap = focused()?.let { read(it) } ?: return TextState.none()
        return editor.state(snap)
    }

    /**
     * O campo em foco. Só o próprio nó sabe dizer: em telas Compose, findFocus às vezes devolve nada ou o campo
     * anterior, e gravar nele poria o texto no lugar errado. Por isso cada resposta é conferida, e a última saída é
     * procurar na árvore.
     */
    private fun focused(): AccessibilityNodeInfo? {
        // O sistema guarda nós antigos: não pedimos os eventos de conteúdo, que os renovariam.
        if (Build.VERSION.SDK_INT >= 33) svc.clearCache()
        val active = svc.rootInActiveWindow
        val hint = lastFocus?.takeIf { it.refresh() && it.isFocused && it.isEditable }
        if (hint != null && hint.windowId == active?.windowId) return hint
        active?.let { fieldIn(it) }?.let { return it }
        for (w in runCatching { svc.windows }.getOrDefault(emptyList())) {
            if (w.id != active?.windowId) w.root?.let { fieldIn(it) }?.let { return it }
        }
        return null
    }

    private fun fieldIn(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.let { if (it.refresh() && it.isFocused) return it.takeIf { n -> n.isEditable } }
        val queue = ArrayDeque(listOf(root))
        var seen = 0
        while (queue.isNotEmpty() && seen++ < MAX_NODES) {
            val n = queue.removeFirst()
            if (n.isFocused && n.isEditable) return n
            for (i in 0 until n.childCount) n.getChild(i)?.let { queue += it }
        }
        return null
    }

    /**
     * O que identifica um campo para a memória de senhas. Em página web, o nó muda quando o tipo do campo muda; vale
     * também o lugar dele no pai. Fora da web não: telas Compose reaproveitam o mesmo pai para telas diferentes.
     */
    private fun keysOf(n: AccessibilityNodeInfo): List<Any> {
        val id: Any = n.hashCode()
        if (!n.extras.containsKey("AccessibilityNodeInfo.chromeRole")) return listOf(id)
        val parent = n.parent ?: return listOf(id)
        val at = (0 until parent.childCount.coerceAtMost(200)).firstOrNull { parent.getChild(it) == n } ?: return listOf(id)
        return listOf(id, "${parent.hashCode()}/$at")
    }

    private fun read(n: AccessibilityNodeInfo): FieldSnapshot {
        val shown = n.text?.toString() ?: ""
        val text = if (n.isShowingHintText) "" else shown
        val hint = n.hintText?.toString() ?: if (n.isShowingHintText) shown else ""
        // Na tela de bloqueio, qualquer campo é credencial.
        val label = listOfNotNull(n.contentDescription, n.labeledBy?.text).joinToString(" ")
        val secure = svc.isLocked() || secrets.secure(
            n.windowId, keysOf(n), SecretField.isSecret(n.isPassword, n.inputType, n.viewIdResourceName ?: "", hint, text, label),
        )
        val (w, h) = svc.screenSize()
        val r = Rect().also { n.getBoundsInScreen(it) }
        return FieldSnapshot(
            id = n.hashCode(),
            secure = secure,
            buf = TextBuf.of(text, n.textSelectionStart, n.textSelectionEnd),
            multiline = n.isMultiLine,
            hint = hint,
            bounds = Bounds(
                (r.left / w.toFloat()).coerceIn(0f, 1f), (r.top / h.toFloat()).coerceIn(0f, 1f),
                (r.right / w.toFloat()).coerceIn(0f, 1f), (r.bottom / h.toFloat()).coerceIn(0f, 1f),
            ),
        )
    }

    // ---------- escrita ----------

    private fun write(n: AccessibilityNodeInfo, before: FieldSnapshot, target: TextBuf): Boolean {
        if (before.secure || target.text != before.buf.text) {
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, target.text)
            }
            if (!n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return false
            // Depois do SET_TEXT o cursor já vai para o fim.
            if (target.cursor == target.text.length) return true
        }
        val sel = Bundle().apply {
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, target.start)
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, target.end)
        }
        n.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, sel)
        return true
    }

    /**
     * O app aplica o texto de forma assíncrona: espera aparecer antes de ler de volta, senão o relógio receberia o
     * conteúdo antigo como se fosse o novo. Devolve false se o campo ficou como estava.
     */
    private fun settle(n: AccessibilityNodeInfo, before: String, expected: String): Boolean {
        if (expected == before) return true
        var changed = 0
        for (i in 0 until 30) {
            n.refresh()
            val now = if (n.isShowingHintText) "" else n.text?.toString() ?: ""
            if (now == expected) return true
            if (now != before && ++changed >= 4) return true // o app formatou o texto
            Thread.sleep(50)
        }
        return changed > 0
    }

    private companion object {
        /** Depois do último evento: pega o foco que some só no fim da animação (desbloqueio, por exemplo). */
        const val RECHECK = 600L
        const val BLINK = 200L
        const val MAX_NODES = 500
        const val SYSTEM_UI = "com.android.systemui"
    }

    private fun run(block: () -> Unit) { runCatching { worker.execute { guarded(block) } } }

    private fun guarded(block: () -> Unit) {
        // Só o tipo do erro: a mensagem poderia citar o conteúdo.
        try { block() } catch (t: Throwable) { Log.w("WearPhoneFields", "campo: ${t.javaClass.simpleName}") }
    }
}
