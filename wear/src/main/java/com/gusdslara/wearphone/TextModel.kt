package com.gusdslara.wearphone

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.gusdslara.wearphone.core.Act
import com.gusdslara.wearphone.core.TextBuf
import com.gusdslara.wearphone.core.TextOps
import com.gusdslara.wearphone.core.TextState
import com.gusdslara.wearphone.core.TextSync
import com.gusdslara.wearphone.core.TypingSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

enum class TextMode { LOADING, NO_FIELD, PLAIN, SECURE, LEGACY }

data class TextUi(
    val mode: TextMode = TextMode.LOADING,
    val buf: TextBuf = TextBuf.EMPTY,
    val hint: String = "",
    val multiline: Boolean = false,
    /** Texto que não entrou no campo e ainda pode ser inserido. */
    val kept: String? = null,
    val canUndoClear: Boolean = false,
    /** O recorte não é o texto inteiro: limpar pede confirmação, porque não dá para desfazer. */
    val partial: Boolean = false,
)

/** Editor nativo por cima da tela Escrever. */
interface Keyboard {
    /** O campo do celular tem outro texto: mostrar este. */
    fun show(buf: TextBuf)
    /** O campo não é mais o mesmo: fechar sem aplicar nada. */
    fun leave()
}

/** Tela Escrever: junta o texto do campo do celular com o que a pessoa faz no relógio. Só roda na thread principal. */
class TextModel(private val client: RemoteClient, private val scope: CoroutineScope) {
    private val sync = TextSync()
    private var opened = false
    private var loaded = false
    private var cleared: TextBuf? = null
    private var undoJob: Job? = null
    private var typing: TypingSession? = null
    private var keyboard: Keyboard? = null
    private var owner: Keyboard? = null

    var ui by mutableStateOf(TextUi())
        private set

    init {
        scope.launch {
            client.texts.collect { s ->
                sync.onState(s)
                loaded = true
                if (s.result == TextState.REJECTED) client.toasts.tryEmit("Este campo não aceitou o texto")
                else if (s.secure && s.ack != 0) {
                    client.toasts.tryEmit(if (s.result == TextState.OK) "Campo atualizado" else PASSWORD_LOST)
                }
                followField()
                flush()
            }
        }
        scope.launch {
            combine(client.state, client.info) { st, info -> (st.status == Status.CONNECTED) to (info != null) }
                .distinctUntilChanged()
                .collect { (up, known) ->
                    if (!up) sync.onDisconnected()
                    else if (known && opened) client.watchText(true)
                    publish()
                }
        }
    }

    private val up get() = client.state.value.status == Status.CONNECTED

    fun open() {
        opened = true
        loaded = false
        if (up && client.editsText) client.watchText(true)
        publish()
    }

    fun close() {
        opened = false
        if (up && client.editsText) client.watchText(false)
    }

    // ---------- edição ----------

    fun left() = change(TextOps::left)
    fun right() = change(TextOps::right)
    fun moveTo(i: Int) = change { TextOps.moveTo(it, i) }
    fun insert(s: String) = change { TextOps.insert(it, s) }

    // ---------- teclado e voz por cima da tela ----------

    /** Prende o que vier do teclado ou da voz ao campo de agora. */
    fun beginTyping(k: Keyboard? = null) {
        typing = if (ui.mode == TextMode.PLAIN || ui.mode == TextMode.SECURE) TypingSession(sync) else null
        keyboard = k
        owner = k
    }

    /** Texto do teclado nativo, que já traz o conteúdo inteiro. */
    fun type(buf: TextBuf) {
        val s = typing ?: return
        if (s.type(buf)) { followField(); flush() } else publish()
    }

    /** Senha confirmada no teclado. */
    fun submit(password: String) {
        val msg = typing?.submit(password)
        when {
            msg != null && up -> client.editText(msg)
            typing?.over == true -> Unit // já avisado ao fechar o teclado
            else -> client.toasts.tryEmit("Sem conexão. Digite de novo.")
        }
    }

    /** [k] que já deu lugar a outro teclado não encerra a sessão do novo. */
    fun endTyping(k: Keyboard? = null) { if (owner === k) { typing = null; keyboard = null; owner = null } }

    /** Resultado do ditado ou do seletor do sistema, que chega com a tela já de volta. */
    fun spoken(s: String) {
        val t = typing
        endTyping()
        when {
            s.isBlank() -> return
            t == null -> phrase(s)
            t.secure && t.check() != TypingSession.Change.FIELD -> secure(s)
            !t.secure && t.phrase(s) -> flush()
            else -> { warnMoved(t); publish() }
        }
    }

    private fun followField() {
        val s = typing ?: return
        when (s.check()) {
            TypingSession.Change.NONE -> Unit
            TypingSession.Change.TEXT -> keyboard?.show(sync.local)
            TypingSession.Change.FIELD -> keyboard?.let { k -> keyboard = null; k.leave(); warnMoved(s) }
        }
    }

    private fun warnMoved(s: TypingSession) {
        client.toasts.tryEmit(if (s.secure) PASSWORD_LOST else if (sync.kept != null) "O campo mudou. Seu texto está guardado." else "O campo mudou")
    }

    fun backspace() = when (ui.mode) {
        TextMode.LEGACY -> client.action(Act.DELETE)
        else -> change(TextOps::backspace)
    }

    fun deleteWord() = change(TextOps::deleteWord)

    /** Ditado, resposta pronta ou texto do seletor do sistema: entra no cursor, com os espaços que faltarem. */
    fun phrase(s: String) {
        when {
            s.isBlank() -> return
            ui.mode == TextMode.LEGACY -> client.text(s)
            sync.state.secure -> secure(s)
            sync.editable -> change { TextOps.insertPhrase(it, s) }
            else -> { sync.keep(s); publish() }
        }
    }

    /** Substitui o conteúdo de um campo protegido. */
    fun secure(s: String) {
        val msg = sync.secure(s)
        if (msg != null && up) client.editText(msg) else client.toasts.tryEmit("Sem conexão. Digite de novo.")
    }

    fun clear() {
        if (sync.state.secure) return secure("")
        if (!sync.editable) return
        cleared = if (sync.state.whole) sync.local else null
        change { TextBuf.EMPTY }
        undoJob?.cancel()
        undoJob = scope.launch { delay(5000); cleared = null; publish() }
    }

    fun undoClear() {
        val b = cleared ?: return
        cleared = null
        change { b }
    }

    fun insertKept() { sync.insertKept(); flush() }
    fun dropKept() { sync.dropKept(); publish() }

    /** Enter do campo, só depois de o celular confirmar tudo o que já foi digitado. */
    fun enter() {
        if (!up) { client.toasts.tryEmit("Sem conexão"); return }
        sync.requestEnter()
        flush()
    }

    private fun change(f: (TextBuf) -> TextBuf) {
        sync.edit(f(sync.local))
        flush()
    }

    private fun flush() {
        if (up) {
            sync.next()?.let { client.editText(it) }
            if (sync.takeEnter()) client.action(Act.ENTER)
        }
        publish()
    }

    private fun publish() {
        val s = sync.state
        ui = TextUi(
            mode = when {
                client.info.value != null && !client.editsText -> TextMode.LEGACY
                !loaded -> TextMode.LOADING
                s.status == TextState.PLAIN -> TextMode.PLAIN
                s.secure -> TextMode.SECURE
                else -> TextMode.NO_FIELD
            },
            buf = sync.local, hint = s.hint, multiline = s.multiline, kept = sync.kept,
            canUndoClear = cleared != null, partial = !s.whole,
        )
    }

    private companion object { const val PASSWORD_LOST = "O campo mudou. Digite a senha de novo." }
}
