package com.gusdslara.wearphone.core

/**
 * Teclado ou voz por cima da tela: presa ao campo em que abriu. O editor do relógio entrega sempre o texto inteiro;
 * sem esta trava, a tecla seguinte gravaria o texto antigo no campo que tivesse ganhado o foco.
 */
class TypingSession(private val sync: TextSync) {
    enum class Change { NONE, TEXT, FIELD }

    private val field = sync.state.field
    val secure = sync.state.secure
    private val opened = sync.local.text
    /** O que o editor mostra. */
    private var shown = opened
    /** O campo mudou: nada mais será aplicado. */
    var over = false
        private set

    /** Compara com o que o celular tem agora. TEXT: o editor deve passar a mostrar o texto do campo. */
    fun check(): Change {
        if (moved()) return Change.FIELD
        if (secure || sync.local.text == shown) return Change.NONE
        shown = sync.local.text
        return Change.TEXT
    }

    /** O editor mudou para [b]. Devolve false se nada foi aplicado porque o campo já é outro. */
    fun type(b: TextBuf): Boolean {
        if (secure) return !moved()
        val base = shown
        shown = b.text
        // O teclado pode entregar o último trecho depois de o campo mudar: também vai para o texto guardado.
        if (moved()) { keep(); return false }
        val now = sync.local.text
        if (now == base) sync.edit(b)
        // O campo tinha outro texto: leva só a diferença digitada, nunca o texto antigo inteiro.
        else TextDiff.rebase(base, b.text, now)?.let { sync.edit(it) } ?: sync.keep(TextDiff.of(base, b.text).text)
        return true
    }

    /** Texto falado: entra no cursor, se o campo ainda for o mesmo. */
    fun phrase(s: String): Boolean {
        if (!moved()) { sync.edit(TextOps.insertPhrase(sync.local, s)); return true }
        if (!secure) sync.keep(s)
        return false
    }

    /** Senha confirmada: só para o campo em que o teclado abriu. */
    fun submit(password: String): TextEditMsg? = if (moved()) null else sync.secure(password)

    private fun moved(): Boolean {
        val s = sync.state
        if (!over && (s.field != field || s.status == TextState.NONE || s.secure != secure)) { over = true; keep() }
        return over
    }

    /** Guarda o que foi digitado nesta sessão. Senha não fica no relógio, nem o que pode ter sido uma. */
    private fun keep() {
        if (secure || (sync.state.secure && sync.state.field == field)) return
        sync.keep(TextDiff.of(opened, shown).text)
    }
}
