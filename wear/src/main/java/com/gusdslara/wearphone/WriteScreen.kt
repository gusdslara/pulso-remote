package com.gusdslara.wearphone

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.Text
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.CornerDownLeft
import com.composables.icons.lucide.Delete
import com.composables.icons.lucide.Eraser
import com.composables.icons.lucide.Keyboard
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageSquareText
import com.composables.icons.lucide.Mic
import com.composables.icons.lucide.ShieldCheck
import com.composables.icons.lucide.Space
import com.composables.icons.lucide.TextCursorInput
import com.composables.icons.lucide.Undo2
import com.composables.icons.lucide.WholeWord
import com.composables.icons.lucide.X
import kotlinx.coroutines.delay

private val QUICK = listOf("Ok", "Sim", "Não", "Obrigado!", "Já te ligo", "Estou a caminho", "Chego em 10 minutos")

/**
 * Escrever no campo em foco do celular. A primeira dobra traz o texto e as três ações principais; o resto vem ao
 * rolar. O bezel anda com o cursor.
 */
@Composable
fun WriteScreen(vm: MainVm, onDictate: () -> Unit, onKeyboard: () -> Unit) {
    val t = vm.text
    val ui = t.ui
    val link by vm.client.state.collectAsState()
    val offline = link.status != Status.CONNECTED
    val haptic = LocalHapticFeedback.current
    val focus = remember { FocusRequester() }
    val stepper = remember { RotaryStepper() }
    val scroll = rememberScrollState()
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .onRotaryScrollEvent { e ->
                when (stepper.add(e.verticalScrollPixels)) {
                    1 -> { t.right(); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                    -1 -> { t.left(); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                }
                true
            }
            .focusRequester(focus)
            .focusable(),
    ) {
        val side = maxWidth
        when (ui.mode) {
            TextMode.LOADING -> Waiting(if (offline) "Reconectando…" else "Lendo o campo…")
            TextMode.NO_FIELD -> Column(
                Modifier.fillMaxSize().padding(horizontal = side * 0.12f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Tok.gap, Alignment.CenterVertically),
            ) {
                Icon(Lucide.TextCursorInput, null, tint = Tok.muted, modifier = Modifier.size(Tok.iconLg))
                Text("Toque num campo de texto no celular", style = Tok.body, color = Tok.text, textAlign = TextAlign.Center)
                ui.kept?.let { Text("Guardado: $it", style = Tok.label, color = Tok.muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                PillButton(Lucide.ArrowLeft, "Voltar") { vm.go(Screen.REMOTE) }
            }
            else -> Column(Modifier.fillMaxSize().verticalScroll(scroll), horizontalAlignment = Alignment.CenterHorizontally) {
                val row = side * 0.70f // centro da linha de ações: o mais baixo que ainda cabe no círculo
                Box(Modifier.fillMaxWidth().height(side)) {
                    Column(
                        Modifier.fillMaxWidth().height(row - 28.dp).padding(top = side * 0.07f, bottom = Tok.gapSm),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) { Content(ui, side, offline) { t.moveTo(it) } }
                    Row(
                        Modifier.align(Alignment.TopCenter).padding(top = row - 28.dp),
                        horizontalArrangement = Arrangement.spacedBy(Tok.gapSm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (ui.mode == TextMode.SECURE) {
                            // Senha falada em voz alta não é boa ideia: só teclado.
                            RoundAction(Lucide.Keyboard, "Teclado", 56.dp, primary = true, onClick = onKeyboard)
                            RoundAction(Lucide.Eraser, "Limpar o campo", 48.dp) { t.clear() }
                        } else {
                            RoundAction(Lucide.Keyboard, "Teclado", 48.dp, onClick = onKeyboard)
                            RoundAction(Lucide.Mic, "Ditar", 56.dp, primary = true, onClick = onDictate)
                            HoldAction(Lucide.Delete, "Apagar", 48.dp, onClick = { t.backspace() }, onRepeat = { t.deleteWord() })
                        }
                    }
                    MoreBelow()
                }
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = side * 0.06f),
                    verticalArrangement = Arrangement.spacedBy(Tok.gapXs),
                ) {
                    // Texto guardado pode ser de outro campo: não se oferece para um protegido.
                    ui.kept?.takeIf { ui.mode == TextMode.PLAIN }?.let { kept ->
                        WideChip(Lucide.TextCursorInput, "Inserir aqui", secondary = kept, primary = true) { t.insertKept() }
                        WideChip(Lucide.X, "Descartar o texto guardado") { t.dropKept() }
                    }
                    if (ui.mode == TextMode.PLAIN) {
                        WideChip(Lucide.Check, "Concluir", primary = ui.kept == null) { vm.finishWriting() }
                        WideChip(Lucide.Space, "Espaço") { t.insert(" ") }
                        WideChip(Lucide.WholeWord, "Apagar palavra") { t.deleteWord() }
                        ClearChip(ui, t)
                    }
                    WideChip(Lucide.CornerDownLeft, "Enter") { t.enter() }
                    if (ui.mode == TextMode.SECURE) WideChip(Lucide.Check, "Concluir") { vm.finishWriting() }
                    if (ui.mode != TextMode.SECURE) {
                        SectionTitle("Respostas rápidas")
                        QUICK.forEach { q -> WideChip(Lucide.MessageSquareText, q) { t.phrase(q) } }
                    }
                }
                Box(Modifier.height(side * 0.2f))
            }
        }
        Toasts(vm)
    }
}

@Composable
private fun ClearChip(ui: TextUi, t: TextModel) {
    var confirm by remember { mutableStateOf(false) }
    LaunchedEffect(confirm) { if (confirm) { delay(4000); confirm = false } }
    when {
        ui.canUndoClear -> WideChip(Lucide.Undo2, "Desfazer limpar", primary = true) { t.undoClear() }
        confirm -> WideChip(Lucide.Eraser, "Limpar tudo mesmo?", danger = true) { confirm = false; t.clear() }
        else -> WideChip(Lucide.Eraser, "Limpar") { if (ui.partial) confirm = true else t.clear() }
    }
}

@Composable
private fun ColumnScope.Content(ui: TextUi, side: Dp, offline: Boolean, onCursor: (Int) -> Unit) {
    when (ui.mode) {
        TextMode.SECURE -> {
            Icon(Lucide.ShieldCheck, null, tint = Tok.accent, modifier = Modifier.padding(top = Tok.gapXs).size(Tok.iconLg))
            Text("Campo protegido", style = Tok.title, color = Tok.text, modifier = Modifier.padding(top = Tok.gapXs))
            Text(
                "O que você digitar substitui tudo", style = Tok.label, color = Tok.muted, textAlign = TextAlign.Center,
                modifier = Modifier.width(side * 0.76f),
            )
        }
        TextMode.LEGACY -> Text(
            "Atualize o Wear Remote Phone no celular para ver e editar o texto", style = Tok.body, color = Tok.muted,
            textAlign = TextAlign.Center, modifier = Modifier.padding(top = Tok.gap).width(side * 0.7f),
        )
        else -> {
            Text(
                when { offline -> "Reconectando…"; ui.kept != null -> "Texto guardado"; ui.buf.text.isEmpty() || ui.hint.isBlank() -> "No celular"; else -> ui.hint },
                style = Tok.label, color = if (offline) Tok.warn else Tok.muted, maxLines = 1,
                overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.width(side * 0.54f),
            )
            // Nunca menos de duas linhas; daí para mais, até encostar nos botões, e então rola por dentro.
            EditableText(ui, Modifier.weight(1f, fill = false).padding(top = Tok.gapXs).width(side * 0.76f), onCursor)
        }
    }
}

/** Texto com o cursor desenhado; tocar posiciona o cursor. */
@Composable
private fun EditableText(ui: TextUi, modifier: Modifier, onCursor: (Int) -> Unit) {
    val buf = ui.buf
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val scroll = rememberScrollState()
    val empty = buf.text.isEmpty()
    LaunchedEffect(buf, layout) {
        val l = layout ?: return@LaunchedEffect
        val r = l.getCursorRect(buf.cursor.coerceIn(0, l.layoutInput.text.length))
        val view = scroll.viewportSize
        if (r.bottom > scroll.value + view) scroll.animateScrollTo((r.bottom - view).toInt() + 1)
        else if (r.top < scroll.value) scroll.animateScrollTo(r.top.toInt())
    }
    Box(modifier.testTag("campo").clip(RoundedCornerShape(Tok.radiusSm)).background(Tok.surface).padding(horizontal = Tok.gapSm, vertical = Tok.gapXs).verticalScroll(scroll)) {
        Text(
            if (empty) ui.hint.ifBlank { "Vazio" } else buf.text,
            style = Tok.input,
            minLines = 2,
            color = if (empty) Tok.muted else Tok.text,
            onTextLayout = { layout = it },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("texto")
                .semantics { contentDescription = if (empty) "Campo vazio" else buf.text }
                .drawWithContent {
                    val l = layout
                    if (l != null && buf.start < buf.end && buf.end <= l.layoutInput.text.length) {
                        drawPath(l.getPathForRange(buf.start, buf.end), Tok.accent.copy(alpha = 0.3f))
                    }
                    drawContent()
                    if (l != null) {
                        val at = if (empty) 0 else buf.cursor.coerceIn(0, l.layoutInput.text.length)
                        val r = l.getCursorRect(at)
                        drawRect(Tok.accent, Offset(r.left.coerceIn(0f, size.width - 2.dp.toPx()), r.top), Size(2.dp.toPx(), r.height))
                    }
                }
                .pointerInput(empty) {
                    detectTapGestures { p -> layout?.let { l -> if (!empty) onCursor(l.getOffsetForPosition(p)) } }
                },
        )
    }
}

@Composable
fun Waiting(message: String) {
    Column(
        Modifier.fillMaxSize().padding(Tok.gapLg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Tok.gap, Alignment.CenterVertically),
    ) {
        CircularProgressIndicator(indicatorColor = Tok.accent, modifier = Modifier.size(32.dp))
        Text(message, style = Tok.body, color = Tok.muted, textAlign = TextAlign.Center)
    }
}
