package com.gusdslara.wearphone.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

class TextTest {
    private val face = String(Character.toChars(0x1F600))
    private val accent = String(Character.toChars(0x301))

    private fun b(s: String): TextBuf { // "|" marca o cursor
        val i = s.indexOf('|')
        return TextBuf.of(s.replace("|", ""), i, i)
    }

    private fun snap(text: String, start: Int = -1, secure: Boolean = false, id: Int = 1) =
        FieldSnapshot(id, secure, TextBuf.of(text, start, start), hint = "Mensagem")

    // ---- operações ----

    @Test fun insertsAtCursorAndOverSelection() {
        assertEquals(b("bom dia |mundo"), TextOps.insert(b("bom |mundo"), "dia "))
        assertEquals(b("oi Bia|!"), TextOps.insert(TextBuf.of("oi Ana!", 6, 3), "Bia"))
        assertEquals(b("abc|"), TextOps.insert(TextBuf.of("ab", -1, -1), "c"))
        assertEquals(b("abc|"), TextOps.insert(TextBuf.of("ab", 9, 12), "c"))
    }

    @Test fun backspaceRemovesOneVisibleCharacter() {
        assertEquals(b("a|c"), TextOps.backspace(b("ab|c")))
        assertEquals(b("oi |"), TextOps.backspace(b("oi $face|")))
        assertEquals(b("caf|"), TextOps.backspace(b("cafe$accent|")))
        assertEquals(b("|abc"), TextOps.backspace(b("|abc")))
        assertEquals(b("a|"), TextOps.backspace(TextBuf.of("abc", 1, 3)))
    }

    @Test fun deleteWordTakesTrailingSpaces() {
        assertEquals(b("bom |"), TextOps.deleteWord(b("bom dia  |")))
        assertEquals(b("bom |ia"), TextOps.deleteWord(b("bom d|ia")))
        assertEquals(b("|"), TextOps.deleteWord(b("bom|")))
    }

    @Test fun cursorMovesByVisibleCharacter() {
        assertEquals(b("oi |$face"), TextOps.left(b("oi $face|")))
        assertEquals(b("oi $face|"), TextOps.right(b("oi |$face")))
        assertEquals(b("|a"), TextOps.left(b("|a")))
        assertEquals(b("a|"), TextOps.right(b("a|")))
    }

    @Test fun phraseAddsSpacesOnlyWhereWordsWouldTouch() {
        assertEquals(" tudo bem", TextOps.spaced("oi", "tudo bem", ""))
        assertEquals("tudo bem", TextOps.spaced("oi ", " tudo bem ", "?"))
        assertEquals(" tudo ", TextOps.spaced("oi", "tudo", "bem"))
        assertEquals("!", TextOps.spaced("oi", "!", ""))
        assertEquals("", TextOps.spaced("oi", "  ", ""))
    }

    // ---- campo protegido ----

    @Test fun secureStateBytesDoNotDependOnThePassword() {
        val a = TextState.of(snap("hunter2", secure = true), 5).encode()
        val c = TextState.of(snap("outra-senha-bem-maior", 3, secure = true), 5).encode()
        assertArrayEquals(a, c)
        assertFalse(String(a, Charsets.ISO_8859_1).contains("hunter2"))
        assertFalse(String(a, Charsets.ISO_8859_1).contains("Mensagem"))
        assertEquals(TextState.SECURE, TextState.decode(a).status)
    }

    @Test fun shownPasswordIsStillSecure() {
        assertTrue(SecretField.isSecret(true, 0))
        for (type in listOf(0x81, 0x91, 0xE1, 0x12)) assertTrue(SecretField.isSecret(false, type))
        assertTrue(SecretField.isSecret(false, 0, viewId = "com.app:id/loginPassword"))
        assertTrue(SecretField.isSecret(false, 1, hint = "Digite sua senha"))
        assertTrue(SecretField.isSecret(false, 1, text = "••••"))
        assertTrue(SecretField.isSecret(false, 1, label = "Confirme a senha"))
        // Sem sinal e sem história o campo é comum; com história, ver passwordStaysSecureAfterItIsShown.
        for (type in listOf(0, 0x1, 0x21, 0x2)) assertFalse(SecretField.isSecret(false, type))
        assertFalse(SecretField.isSecret(false, 1, viewId = "x:id/shipping_address", hint = "Opinião", text = "ok"))
    }

    @Test fun passwordStaysSecureAfterItIsShown() {
        val memory = SecretMemory(); val ed = FieldEditor()
        fun read(node: Int, isPassword: Boolean, text: String, window: Int = 7, place: Any = "lugar $node") = ed.state(
            FieldSnapshot(node, memory.secure(window, listOf(node, place), SecretField.isSecret(isPassword, 0, text = text)), TextBuf.of(text), hint = "x"),
        ).encode()
        val hidden = read(3, true, "•••••••")
        assertArrayEquals(hidden, read(3, false, "hunter2")) // "mostrar senha": nenhum sinal sobrou
        assertEquals(TextState.PLAIN, TextState.decode(read(4, false, "oi")).status) // outro campo da janela
        assertEquals(TextState.PLAIN, TextState.decode(read(3, false, "oi", window = 8)).status) // outra janela
        assertEquals(TextState.SECURE, TextState.decode(read(3, false, "hunter2")).status) // foi e voltou
        // Página web: revelar troca o nó, mas não o lugar; depois disso o nó novo também é lembrado.
        assertEquals(TextState.SECURE, TextState.decode(read(9, false, "hunter2", place = "lugar 3")).status)
        assertEquals(TextState.SECURE, TextState.decode(read(9, false, "hunter2", place = "outro")).status)
    }

    @Test fun editingSecureFieldReplacesAndNeverConcatenates() {
        val s = snap("••••", secure = true)
        val ed = FieldEditor()
        assertEquals("nova", ed.resolve(s, TextEditMsg(1, ed.token(s), 4, 4, "nova"))!!.text)
        assertEquals("x", FieldEditor.legacyInsert(s, "x").text)
        assertEquals("", FieldEditor.legacyDelete(s).text)
        assertEquals("ab", FieldEditor.legacyInsert(snap("a"), "b").text)
    }

    @Test fun secureTokenDoesNotRevealTyping() {
        val ed = FieldEditor()
        assertEquals(ed.token(snap("•", secure = true)), ed.token(snap("•••", secure = true)))
    }

    @Test fun contentNeverReachesLogs() {
        assertFalse(TextBuf.of("hunter2").toString().contains("hunter2"))
        assertFalse(TextEditMsg(1, 1, 0, 0, "hunter2").toString().contains("hunter2"))
        assertFalse(TextState.of(snap("hunter2"), 1).toString().contains("hunter2"))
    }

    // ---- celular aplica ----

    @Test fun editInsertsDeletesAndReplacesInTheMiddle() {
        val s = snap("Olá $face tudo")
        val ed = FieldEditor()
        val t = ed.token(s)
        assertEquals("Olá, $face tudo", ed.resolve(s, TextEditMsg(1, t, 3, 3, ","))!!.text)
        assertEquals("Olá tudo", ed.resolve(s, TextEditMsg(1, t, 3, 6, ""))!!.text)
        val r = ed.resolve(s, TextEditMsg(1, t, 7, -1, "nada"))!!
        assertEquals("Olá $face nada", r.text)
        assertEquals(r.text.length, r.cursor)
    }

    @Test fun staleTokenChangesNothing() {
        val ed = FieldEditor()
        val old = ed.token(snap("a"))
        assertNull(ed.resolve(snap("ab"), TextEditMsg(1, old, 0, 0, "x")))
        assertNull(ed.resolve(snap("ab", id = 2), TextEditMsg(1, old, 0, 0, "x")))
        assertNotEquals(old, ed.token(snap("a")))
    }

    @Test fun longTextIsWindowedAroundCursor() {
        val text = "a".repeat(5000) + "|" + "b".repeat(5000)
        val s = TextState.decode(TextState.of(snap(text, 5001), 1).encode())
        assertEquals(TextState.WINDOW, s.text.length)
        assertEquals('|', s.text[s.selStart - 1])
        assertEquals(5001, s.offset + s.selStart)
        assertFalse(s.whole)
        assertTrue(TextState.of(snap("curto"), 1).whole)
    }

    // ---- relógio sincroniza ----

    /** Celular de mentira: aplica o que o relógio manda no "campo". */
    private class Phone(var buf: TextBuf, var id: Int = 1, var secure: Boolean = false) {
        val editor = FieldEditor()
        fun snap() = FieldSnapshot(id, secure, buf)
        fun state(result: Int = TextState.OK, ack: Int = 0) = TextState.decode(editor.state(snap(), result, ack).encode())
        fun focus(id: Int, text: String, secure: Boolean = false) { this.id = id; buf = TextBuf.of(text); this.secure = secure }
        fun apply(e: TextEditMsg): TextState {
            val r = editor.resolve(snap(), e) ?: return state(TextState.CONFLICT, e.seq)
            buf = r
            return state(ack = e.seq)
        }
        fun drain(s: TextSync) {
            var guard = 0
            while (true) { val m = s.next() ?: break; s.onState(apply(m)); check(guard++ < 20) }
        }
    }

    private fun open(p: Phone) = TextSync().also { it.onState(p.state()) }

    @Test fun fixesOneWordWithoutRetypingThePhrase() {
        val p = Phone(TextBuf.of("Vou chegar as 8"))
        val s = open(p)
        s.edit(TextOps.insert(TextOps.backspace(s.local), "9"))
        s.edit(TextOps.moveTo(s.local, 12))
        s.edit(TextOps.insert(TextOps.backspace(s.local), "à"))
        p.drain(s)
        assertEquals("Vou chegar às 9", p.buf.text)
        assertEquals(p.buf, s.local)
        assertNull(s.next())
    }

    @Test fun editsMadeWhileOneIsInFlightAreNotLost() {
        val p = Phone(TextBuf.of("abcd"))
        val s = open(p)
        s.edit(TextOps.backspace(s.local))
        val first = s.next()!!
        s.edit(TextOps.backspace(s.local))
        assertNull(s.next())
        s.onState(p.state()) // aviso que cruzou: ainda sem a edição
        assertEquals("ab", s.local.text)
        s.onState(p.apply(first))
        p.drain(s)
        assertEquals("ab", p.buf.text)
    }

    @Test fun typingAheadSurvivesAFieldThatFormats() {
        val p = Phone(TextBuf.of("11"))
        val s = open(p)
        s.edit(TextBuf.of("119"))
        s.next()!!
        s.edit(TextBuf.of("1198"))
        // o app trocou "119" por "(11) 9"
        p.buf = TextBuf.of("(11) 9")
        s.onState(p.state(ack = 1))
        assertEquals("(11) 98", s.local.text)
        p.drain(s)
        assertEquals("(11) 98", p.buf.text)
    }

    @Test fun typingThatDoesNotFitTheFormattedTextIsKept() {
        val p = Phone(TextBuf.of("ab"))
        val s = open(p)
        s.edit(TextBuf.of("abc"))
        s.next()!!
        s.edit(TextBuf.of("abXYc", 4, 4))
        s.edit(TextBuf.of("aZZ"))
        p.buf = TextBuf.of("a-c")
        s.onState(p.state(ack = 1))
        assertEquals("a-c", s.local.text)
        assertEquals("ZZ", s.kept)
    }

    @Test fun conflictKeepsWhatTheUserWrote() {
        val p = Phone(TextBuf.of("oi"))
        val s = open(p)
        s.edit(TextOps.insertPhrase(s.local, "tudo bem"))
        val m = s.next()!!
        p.buf = TextBuf.of("outro texto")
        s.onState(p.apply(m))
        assertEquals("outro texto", p.buf.text)
        assertEquals("tudo bem", s.kept)
        s.insertKept(); p.drain(s)
        assertEquals("outro texto tudo bem", p.buf.text)
        assertNull(s.kept)
    }

    // ---- teclado preso ao campo ----

    @Test fun keyboardNeverWritesIntoAnotherField() {
        val p = Phone(TextBuf.of("oi"))
        val s = open(p)
        val k = TypingSession(s)
        assertTrue(k.type(TextBuf.of("oi, Ana")))
        p.drain(s)
        p.focus(2, "assunto")
        s.onState(p.state())
        assertEquals(TypingSession.Change.FIELD, k.check())
        assertFalse(k.type(TextBuf.of("oi, Ana!"))) // o teclado ainda entrega um trecho
        p.drain(s)
        assertEquals("assunto", p.buf.text)
        assertEquals(", Ana!", s.kept)
    }

    @Test fun keyInFlightWhenFocusMovesIsNotApplied() {
        val p = Phone(TextBuf.of(""))
        val s = open(p)
        val k = TypingSession(s)
        k.type(TextBuf.of("olá"))
        val m = s.next()!!
        p.focus(2, "") // mesmo conteúdo, outro campo
        s.onState(p.apply(m))
        assertEquals(TypingSession.Change.FIELD, k.check())
        p.drain(s)
        assertEquals("", p.buf.text)
        assertEquals("olá", s.kept)
    }

    @Test fun fieldClearedByTheAppDoesNotGetTheOldTextBack() {
        val p = Phone(TextBuf.of(""))
        val s = open(p)
        val k = TypingSession(s)
        k.type(TextBuf.of("mensagem"))
        p.drain(s)
        p.buf = TextBuf.EMPTY // enviada pelo celular
        s.onState(p.state())
        k.type(TextBuf.of("mensagem?")) // tecla que saiu antes de o editor ser atualizado
        p.drain(s)
        assertEquals("?", p.buf.text)
        assertEquals(TypingSession.Change.TEXT, k.check())
        assertEquals("?", s.local.text)
        k.type(TextBuf.of("?!"))
        p.drain(s)
        assertEquals("?!", p.buf.text)
    }

    @Test fun passwordOfOneFieldNeverGoesToAnother() {
        val p = Phone(TextBuf.of("••"), secure = true)
        val s = open(p)
        val k = TypingSession(s)
        // O relógio já soube da troca.
        p.focus(2, "•••", secure = true)
        s.onState(p.state())
        assertNull(k.submit("hunter2"))
        assertNull(s.kept) // senha não fica guardada no relógio
        // O relógio ainda não soube: o celular recusa.
        val k2 = TypingSession(s)
        val m = k2.submit("hunter2")!!
        p.focus(3, "", secure = true)
        val r = p.apply(m)
        assertEquals(TextState.CONFLICT, r.result)
        assertEquals("", p.buf.text)
    }

    @Test fun dictationStaysInItsField() {
        val p = Phone(TextBuf.of("oi"))
        val s = open(p)
        val k = TypingSession(s)
        p.focus(2, "assunto")
        s.onState(p.state())
        assertFalse(k.phrase("tudo bem"))
        p.drain(s)
        assertEquals("assunto", p.buf.text)
        assertEquals("tudo bem", s.kept)
        assertTrue(TypingSession(s).phrase("novo"))
        assertEquals("assunto novo", s.local.text)
    }

    @Test fun reconnectKeepsTheKeyboardOpenOnTheSameField() {
        val p = Phone(TextBuf.of("a"))
        val s = open(p)
        val k = TypingSession(s)
        s.onDisconnected()
        k.type(TextBuf.of("ab"))
        s.onState(p.state())
        assertEquals(TypingSession.Change.NONE, k.check())
        p.drain(s)
        assertEquals("ab", p.buf.text)
    }

    @Test fun keptTextIsNotLostNorOfferedToASecretField() {
        val p = Phone(TextBuf.of(""), secure = true)
        val s = open(p)
        s.keep("oi")
        s.insertKept()
        assertEquals("oi", s.kept)
    }

    // ---- Enter depois do texto ----

    @Test fun enterWaitsForTextNotYetConfirmed() {
        val p = Phone(TextBuf.of(""))
        val s = open(p)
        s.edit(TextBuf.of("o"))
        val m = s.next()!!
        s.edit(TextBuf.of("oi")) // acumulado
        s.requestEnter()
        assertFalse(s.takeEnter())
        s.onState(p.apply(m))
        assertFalse(s.takeEnter()) // falta o "i"
        p.drain(s)
        assertTrue(s.takeEnter())
        assertFalse(s.takeEnter())
        s.requestEnter()
        assertTrue(s.takeEnter()) // nada pendente: na hora
    }

    @Test fun enterIsDroppedWhenTheTextDidNotArrive() {
        for (case in 0..2) {
            val p = Phone(TextBuf.of(""))
            val s = open(p)
            s.edit(TextBuf.of("oi"))
            val m = s.next()!!
            s.requestEnter()
            when (case) {
                0 -> s.onState(p.state(TextState.REJECTED, m.seq))
                1 -> { p.focus(2, "x"); s.onState(p.apply(m)) }
                else -> { s.onDisconnected(); s.onState(p.state()) }
            }
            p.drain(s)
            assertFalse("caso $case", s.takeEnter())
        }
    }

    @Test fun rejectedTextIsKept() {
        val p = Phone(TextBuf.of(""))
        val s = open(p)
        s.edit(TextOps.insert(s.local, "olá"))
        val m = s.next()!!
        s.onState(p.state(TextState.REJECTED, m.seq))
        assertTrue(s.rejected)
        assertEquals("olá", s.kept)
        assertEquals("", s.local.text)
    }

    @Test fun reconnectDoesNotApplyTwiceNorLose() {
        for (arrived in listOf(true, false)) {
            val p = Phone(TextBuf.of("a"))
            val s = open(p)
            s.edit(TextOps.insert(s.local, "b"))
            val m = s.next()!!
            if (arrived) p.apply(m)
            s.onDisconnected()
            s.onState(p.state())
            p.drain(s)
            assertEquals("ab", p.buf.text)
            assertNull(s.kept)
        }
    }

    @Test fun fieldThatIgnoresTheCursorDoesNotLoop() {
        val s = open(Phone(TextBuf.of("abc")))
        s.edit(TextOps.left(s.local))
        val m = s.next()!!
        s.onState(TextState.of(snap("abc", 3), m.token, ack = m.seq))
        assertNull(s.next())
    }

    @Test fun editDoesNotSplitEmoji() {
        val a = String(Character.toChars(0x1F600)); val c = String(Character.toChars(0x1F601))
        val p = Phone(TextBuf.of("x$a"))
        val s = open(p)
        s.edit(TextBuf.of("x$c"))
        val m = s.next()!!
        assertEquals(c, m.text)
        s.onState(p.apply(m))
        assertEquals("x$c", p.buf.text)
    }

    // ---- codec e compatibilidade com a 2.0.1 ----

    private fun raw(block: DataOutputStream.() -> Unit) = ByteArrayOutputStream().also { DataOutputStream(it).block() }.toByteArray()

    @Test fun codecRoundTrip() {
        val e = TextEditMsg(3, -9, 1, -1, "ç".repeat(70_000))
        assertEquals(e, TextEditMsg.decode(e.encode()))
        val f = FieldInfo(true, false, Bounds(0.1f, 0.2f, 0.3f, 0.4f))
        assertEquals(f, FieldInfo.decode(f.encode()))
        val s = TextState.decode(TextState.of(snap("olá", 1), 8, TextState.CONFLICT, 4).encode())
        assertEquals(listOf(8, 1, 4, 1), listOf(s.token, s.result, s.ack, s.selStart))
        assertEquals("Mensagem", s.hint)
    }

    @Test fun oldPeersAnnounceNoFeatures() {
        assertEquals(0, Hello.decode(raw { writeInt(1); writeInt(450); writeInt(450) }).features)
        val info = Info.decode(raw {
            writeInt(1080); writeInt(2400); writeBoolean(true); writeBoolean(false); writeBoolean(false); writeUTF("Pixel")
        })
        assertEquals(0, info.features)
        assertEquals("Pixel", info.device)
    }

    @Test fun newMessagesKeepTheOldPrefix() {
        val old = raw {
            writeInt(1080); writeInt(2400); writeBoolean(true); writeBoolean(false); writeBoolean(false); writeUTF("Pixel")
        }
        val now = Info(1080, 2400, true, false, false, "Pixel", Feature.ALL).encode()
        assertEquals(old.toList(), now.take(old.size))
        assertTrue(Feature.has(Info.decode(now).features, Feature.TEXT_EDIT))
        assertEquals(Feature.ALL, Hello.decode(Hello(450, 450, features = Feature.ALL).encode()).features)
        val frame = Frame(0f, 0f, 1f, 1f, 1080, 2400, true, false, false, ByteArray(3), blocked = true).encode()
        assertTrue(Frame.decode(frame).blocked)
        assertFalse(Frame.decode(frame.copyOf(frame.size - 4)).blocked)
    }

    // ---- PIN ----

    private class Pad(val missing: Char? = null, val failAt: Int = -1) {
        val screen = StringBuilder()
        var confirmed = false
        var clicks = 0
        val entry = PinEntry<Char>(
            key = { if (it == missing) null else it },
            click = { if (clicks++ == failAt) false else { screen.append(it); true } },
            erase = { screen.deleteCharAt(screen.length - 1) },
            enter = { confirmed = true; true },
        )
    }

    @Test fun completePinIsConfirmed() {
        val p = Pad()
        assertEquals(PinResult.SUBMITTED, p.entry.type(true, "1234", true))
        assertEquals("1234", p.screen.toString())
        assertTrue(p.confirmed)
    }

    @Test fun incompletePinIsNeverConfirmed() {
        val a = Pad(missing = '3')
        assertEquals(PinResult.MISSING_KEY, a.entry.type(true, "1234", true))
        assertEquals(0, a.clicks)
        assertFalse(a.confirmed)
        val c = Pad(failAt = 2)
        assertEquals(PinResult.MISSING_KEY, c.entry.type(true, "1234", true))
        assertEquals("", c.screen.toString())
        assertFalse(c.confirmed)
    }

    @Test fun unlockedPhoneGetsNoClicks() {
        val p = Pad()
        assertEquals(PinResult.ALREADY_UNLOCKED, p.entry.type(false, "1234", true))
        assertEquals(0, p.clicks)
        assertFalse(p.confirmed)
    }

    // ---- ritmo ----

    @Test fun captureSlowsDownAfterTenEqualShots() {
        val c = CapturePacer(340)
        repeat(9) { assertEquals(340, c.after(true)) }
        assertEquals(1000, c.after(true))
        assertEquals(340, c.after(false))
        repeat(10) { c.after(true) }
        c.wake()
        assertEquals(340, c.after(true))
    }

    @Test fun backoffGivesUpAndRestarts() {
        val k = Backoff()
        assertEquals(listOf(1000L, 2000L, 4000L, 8000L, 15000L, null), List(6) { k.next() })
        k.reset()
        assertEquals(1000L, k.next())
    }
}
