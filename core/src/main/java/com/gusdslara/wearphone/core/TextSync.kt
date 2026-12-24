package com.gusdslara.wearphone.core

/**
 * Lado do relógio: o texto muda na hora aqui ([local]) e segue para o celular como uma edição por vez. Enquanto uma
 * está em voo, as próximas se acumulam em [local] e saem juntas na seguinte. Classe pura; não é thread-safe.
 */
class TextSync {
    private class Flight(val msg: TextEditMsg, val expected: TextBuf)

    var state: TextState = TextState.none()
        private set
    var local: TextBuf = TextBuf.EMPTY
        private set
    /** Texto que não entrou no campo (conflito ou recusa) e a pessoa ainda pode inserir. */
    var kept: String? = null
        private set
    var rejected = false
        private set

    private var flight: Flight? = null
    private var stale = false
    private var seq = 0
    private var enter = false

    val editable get() = state.status == TextState.PLAIN

    fun edit(to: TextBuf) { if (editable) { local = to; rejected = false } }

    fun insertKept() {
        val k = kept ?: return
        if (!editable) return
        kept = null
        edit(TextOps.insertPhrase(local, k))
    }

    fun dropKept() { kept = null; rejected = false }

    /** Guarda um texto que chegou quando não havia campo para recebê-lo. */
    fun keep(s: String) { if (s.isNotBlank()) kept = s.trim() }

    /** Próxima edição a enviar, ou null se não há diferença ou se já existe uma em voo. */
    fun next(): TextEditMsg? {
        if (flight != null || !editable) return null
        val from = state.buf
        if (from == local) return null
        val msg: TextEditMsg
        val expected: TextBuf
        if (from.text == local.text) {
            msg = TextEditMsg(++seq, state.token, state.offset + local.cursor, state.offset + local.cursor, "")
            expected = TextBuf.of(local.text, local.cursor, local.cursor)
            local = expected
        } else {
            val d = TextDiff.of(from.text, local.text)
            msg = TextEditMsg(++seq, state.token, state.offset + d.start, state.offset + d.end, d.text)
            expected = TextBuf.of(local.text, d.start + d.text.length, d.start + d.text.length)
        }
        flight = Flight(msg, expected)
        return msg
    }

    /** Campo protegido: o texto novo substitui tudo e nada fica guardado no relógio. */
    fun secure(text: String): TextEditMsg? =
        if (state.secure) TextEditMsg(++seq, state.token, 0, -1, text) else null

    /** Pede o Enter para depois de tudo o que já foi digitado; ver [takeEnter]. */
    fun requestEnter() { enter = true }

    /** Já pode mandar o Enter? Só quando o celular confirmou o texto todo. Responde true uma vez por pedido. */
    fun takeEnter(): Boolean {
        if (!enter || flight != null || (editable && state.buf.text != local.text)) return false
        enter = false
        return true
    }

    /** A conexão caiu: não se sabe se a edição em voo foi aplicada; o próximo estado responde. */
    fun onDisconnected() {
        if (flight != null) stale = true
        enter = false
    }

    fun onState(s: TextState) {
        val f = flight
        if (f != null && !stale && s.ack != f.msg.seq) return // aviso que cruzou com a edição: a resposta dela já vem
        val before = state
        state = s
        flight = null
        val lost = stale && f != null
        stale = false
        val idle = f == null && local == before.buf
        // Texto recusado ou outro campo: um Enter agora mandaria a coisa errada.
        if (s.result != TextState.OK || s.field != before.field) enter = false

        if (s.status != TextState.PLAIN) {
            // O mesmo campo passou a ser protegido: o que se digitou nele pode ser a senha.
            if (!idle && !(s.secure && s.field == before.field)) keepUnsent(before, f)
            local = TextBuf.EMPTY
            return
        }
        when {
            f == null -> if (!idle && s.token != before.token) { keepUnsent(before, null); local = s.buf } else if (idle) local = s.buf
            lost && s.token == f.msg.token -> Unit // não chegou a ser aplicada: next() reenvia
            s.result == TextState.CONFLICT || (lost && s.text != f.expected.text) -> { keepUnsent(before, f); local = s.buf }
            s.result == TextState.REJECTED -> { rejected = true; keepUnsent(before, f); local = s.buf }
            local == f.expected -> local = s.buf // o app pode ter formatado o texto
            s.text != f.expected.text -> rebase(f.expected, s) // formatou, e a pessoa já tinha digitado mais
        }
    }

    /** Leva o que foi digitado depois de [sent] para o texto que o app deixou no campo; se não couber, guarda. */
    private fun rebase(sent: TextBuf, s: TextState) {
        local = TextDiff.rebase(sent.text, local.text, s.text) ?: s.buf.also { keep(TextDiff.of(sent.text, local.text).text) }
    }

    private fun keepUnsent(before: TextState, f: Flight?) {
        if (before.status != TextState.PLAIN) return
        val t = (if (local.text == before.text) f?.msg?.text else TextDiff.of(before.text, local.text).text) ?: return
        keep(t)
    }
}

/** Trecho [start, end) trocado por [text]. */
class TextDiff private constructor(val start: Int, val end: Int, val text: String) {
    companion object {
        /** Menor troca que leva [a] a [b], sem partir um par substituto (emoji). */
        fun of(a: String, b: String): TextDiff {
            val max = minOf(a.length, b.length)
            var p = 0
            while (p < max && a[p] == b[p]) p++
            if (p > 0 && a[p - 1].isHighSurrogate()) p--
            var s = 0
            while (s < max - p && a[a.length - 1 - s] == b[b.length - 1 - s]) s++
            if (s > 0 && a[a.length - s].isLowSurrogate()) s--
            return TextDiff(p, a.length - s, b.substring(p, b.length - s))
        }

        /** Aplica em [theirs] a troca feita de [base] a [mine]; null se as duas mudanças se cruzam. */
        fun rebase(base: String, mine: String, theirs: String): TextBuf? {
            val m = of(base, mine)
            val t = of(base, theirs)
            val at = when {
                m.end <= t.start -> m.start
                m.start >= t.end -> m.start + theirs.length - base.length
                else -> return null
            }
            val cursor = at + m.text.length
            return TextBuf.of(theirs.replaceRange(at, at + m.end - m.start, m.text), cursor, cursor)
        }
    }
}
