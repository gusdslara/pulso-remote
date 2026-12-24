package com.gusdslara.wearphone.core

import java.text.BreakIterator

/** Texto de um campo com a seleção normalizada (0 ≤ start ≤ end ≤ tamanho). */
class TextBuf private constructor(val text: String, val start: Int, val end: Int) {
    val cursor get() = end

    override fun equals(other: Any?) = other is TextBuf && other.text == text && other.start == start && other.end == end
    override fun hashCode() = 31 * (31 * text.hashCode() + start) + end
    /** Sem o conteúdo, para nunca vazar texto digitado em log. */
    override fun toString() = "TextBuf(${text.length} chars, $start..$end)"

    companion object {
        val EMPTY = TextBuf("", 0, 0)

        /** Aceita a seleção como o Android entrega: −1 quando desconhecida e às vezes invertida. */
        fun of(text: String, start: Int = -1, end: Int = -1): TextBuf {
            if (start < 0 || end < 0) return TextBuf(text, text.length, text.length)
            val a = start.coerceAtMost(text.length)
            val b = end.coerceAtMost(text.length)
            return TextBuf(text, minOf(a, b), maxOf(a, b))
        }
    }
}

/** Edições na posição do cursor ou sobre a seleção. Um "caractere" é o que a pessoa vê (acento e emoji inteiros). */
object TextOps {
    fun insert(b: TextBuf, s: String) = replace(b, b.start, b.end, s)
    fun backspace(b: TextBuf) = if (b.start < b.end) insert(b, "") else replace(b, prev(b.text, b.start), b.start, "")
    fun deleteWord(b: TextBuf) = if (b.start < b.end) insert(b, "") else replace(b, wordStart(b.text, b.start), b.start, "")
    fun left(b: TextBuf) = at(b.text, if (b.start < b.end) b.start else prev(b.text, b.start))
    fun right(b: TextBuf) = at(b.text, if (b.start < b.end) b.end else next(b.text, b.end))
    fun moveTo(b: TextBuf, i: Int) = at(b.text, i.coerceIn(0, b.text.length))

    /** Insere um trecho falado ou pronto, com espaço só onde duas palavras se colariam. */
    fun insertPhrase(b: TextBuf, phrase: String) =
        insert(b, spaced(b.text.substring(0, b.start), phrase, b.text.substring(b.end)))

    fun spaced(before: String, phrase: String, after: String): String {
        val s = phrase.trim()
        if (s.isEmpty()) return ""
        val left = before.isNotEmpty() && !before.last().isWhitespace() && before.last() !in OPENERS && s.first() !in CLOSERS
        val right = after.isNotEmpty() && !after.first().isWhitespace() && after.first() !in CLOSERS
        return (if (left) " " else "") + s + (if (right) " " else "")
    }

    private fun at(text: String, i: Int) = TextBuf.of(text, i, i)

    private fun replace(b: TextBuf, from: Int, to: Int, with: String) =
        at(b.text.substring(0, from) + with + b.text.substring(to), from + with.length)

    private fun prev(s: String, i: Int): Int {
        if (i <= 0) return 0
        val p = BreakIterator.getCharacterInstance().apply { setText(s) }.preceding(i)
        return if (p == BreakIterator.DONE) 0 else p
    }

    private fun next(s: String, i: Int): Int {
        if (i >= s.length) return s.length
        val n = BreakIterator.getCharacterInstance().apply { setText(s) }.following(i)
        return if (n == BreakIterator.DONE) s.length else n
    }

    /** Início da palavra antes do cursor, levando junto os espaços que ficam entre os dois. */
    private fun wordStart(s: String, i: Int): Int {
        var p = i
        while (p > 0 && s[p - 1].isWhitespace()) p--
        while (p > 0 && !s[p - 1].isWhitespace()) p--
        return p
    }

    private const val OPENERS = "([{\"'“‘/@#"
    private const val CLOSERS = ".,;:!?)]}…"
}

/** Decide se um campo é protegido. Na dúvida, é. */
object SecretField {
    private val WORDS = setOf(
        "senha", "password", "passwd", "pwd", "passcode", "passphrase", "contrasena", "contraseña", "pin", "cvv", "cvc", "otp",
    )
    private const val DOTS = "•●∙·*⁎"

    /**
     * [isPassword] vira falso quando a pessoa toca em "mostrar senha"; por isso contam também o inputType
     * (android.text.InputType: classe em 0xF, variação em 0xFF0), o id, a dica e o rótulo do campo, e o texto
     * mascarado. Quando nenhum desses sinais sobra, quem segura é a [SecretMemory].
     */
    fun isSecret(
        isPassword: Boolean, inputType: Int, viewId: String = "", hint: String = "", text: String = "", label: String = "",
    ): Boolean {
        if (isPassword) return true
        val variation = inputType and 0xFF0
        val byType = when (inputType and 0xF) {
            1 -> variation == 0x80 || variation == 0x90 || variation == 0xE0 // PASSWORD, VISIBLE_PASSWORD, WEB_PASSWORD
            2 -> variation == 0x10 // NUMBER_VARIATION_PASSWORD
            else -> false
        }
        if (byType) return true
        if (text.length >= 2 && text.all { it in DOTS }) return true
        return words(viewId.substringAfterLast('/')).any { it in WORDS } || words(hint).any { it in WORDS } ||
            words(label).any { it in WORDS }
    }

    private fun words(s: String) =
        s.replace(Regex("(?<=[a-z])(?=[A-Z])"), " ").lowercase().split(Regex("[^\\p{L}]+"))
}

/**
 * Campo visto como protegido continua protegido enquanto for o mesmo da mesma janela: "mostrar senha" tira todos os
 * sinais em alguns apps e páginas. Não esquece ao trocar de janela e voltar (gaveta de avisos, por exemplo).
 */
class SecretMemory(private val max: Int = 128) {
    private val seen = LinkedHashSet<Pair<Int, Any>>()

    /**
     * [keys]: tudo o que identifica o campo. Basta uma já conhecida, e as outras passam a valer também: páginas web
     * trocam o nó do campo ao revelar a senha, mas não o lugar dele. [now]: o campo parece protegido agora.
     */
    @Synchronized
    fun secure(window: Int, keys: List<Any>, now: Boolean): Boolean {
        val all = keys.map { window to it }
        if (!now && all.none { it in seen }) return false
        seen.removeAll(all.toSet()); seen.addAll(all) // os mais recentes vão para o fim
        while (seen.size > max) seen.remove(seen.first())
        return true
    }
}

/** O campo em foco como o celular o lê, antes de qualquer filtro. Nunca sai do celular. */
class FieldSnapshot(
    val id: Int,
    val secure: Boolean,
    val buf: TextBuf,
    val multiline: Boolean = false,
    val hint: String = "",
    val bounds: Bounds = Bounds.NONE,
)

/** Lado do celular: identifica o conteúdo do campo e decide o que uma edição do relógio faz. */
class FieldEditor(private var counter: Int = 1) {
    private var id = 0
    private var text: String? = null
    private var known = false
    private var field = counter

    /** Mesmo campo e mesmo texto = mesmo token. Em campo protegido só o campo conta, para não revelar nada. */
    @Synchronized
    fun token(s: FieldSnapshot): Int {
        val t = if (s.secure) null else s.buf.text
        if (!known || id != s.id || text != t) {
            if (!known || id != s.id) field++
            known = true; id = s.id; text = t; counter++
        }
        return counter
    }

    /** Estado do campo para o relógio, com o conteúdo (token) e o campo identificados em separado. */
    @Synchronized
    fun state(s: FieldSnapshot, result: Int = TextState.OK, ack: Int = 0): TextState {
        val t = token(s)
        return TextState.of(s, t, result, ack, field)
    }

    /** Conteúdo novo do campo, ou null se a edição foi feita sobre um conteúdo que não existe mais. */
    fun resolve(s: FieldSnapshot, e: TextEditMsg): TextBuf? {
        if (e.token != token(s)) return null
        // O que se lê de um campo protegido são marcadores: concatenar gravaria "••••" na senha.
        if (s.secure) return TextBuf.of(e.text)
        val len = s.buf.text.length
        val from = e.start.coerceIn(0, len)
        val to = if (e.end < 0) len else e.end.coerceIn(from, len)
        val at = from + e.text.length
        return TextBuf.of(s.buf.text.replaceRange(from, to, e.text), at, at)
    }

    companion object {
        /** TEXT da 2.0.1: insere no cursor; em campo protegido substitui, nunca concatena. */
        fun legacyInsert(s: FieldSnapshot, t: String): TextBuf = if (s.secure) TextBuf.of(t) else TextOps.insert(s.buf, t)
        fun legacyDelete(s: FieldSnapshot): TextBuf = if (s.secure) TextBuf.EMPTY else TextOps.backspace(s.buf)
    }
}
