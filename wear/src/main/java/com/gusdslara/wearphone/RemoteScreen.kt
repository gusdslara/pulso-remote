package com.gusdslara.wearphone

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.Text
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.House
import com.composables.icons.lucide.Keyboard
import com.composables.icons.lucide.LayoutGrid
import com.composables.icons.lucide.LockOpen
import com.composables.icons.lucide.Link
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Maximize
import com.composables.icons.lucide.Minimize
import com.composables.icons.lucide.Move
import com.composables.icons.lucide.MoveVertical
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Settings
import com.composables.icons.lucide.ShieldCheck
import com.composables.icons.lucide.Sun
import com.composables.icons.lucide.Unplug
import com.composables.icons.lucide.X
import com.composables.icons.lucide.ZoomIn
import com.composables.icons.lucide.ZoomOut
import com.gusdslara.wearphone.core.Act
import com.gusdslara.wearphone.core.Gesture
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private class Fx(val at: Offset, val long: Boolean) { val p = Animatable(0f) }

/** Move a visão com animação; qualquer toque ou giro interrompe. */
private class Camera(private val vm: MainVm, private val scope: CoroutineScope) {
    private var job: Job? = null
    /** Para onde a animação em curso vai: cliques seguidos do bezel somam a partir daqui. */
    private var target: View? = null
    val aim get() = target ?: vm.view

    fun stop() { job?.cancel(); job = null; target = null }

    fun set(v: View) {
        stop()
        val g = vm.geo(v)
        vm.view = v.copy(cu = g.cu, cv = g.cv)
        if (v.mode != ViewMode.FIT) vm.lastCv = g.cv
    }

    /** A escala do sistema de animação vale aqui: com animações desligadas, a troca é direta. */
    fun goTo(v: View, ms: Int = Tok.NORMAL) {
        stop()
        val a = vm.geo(); val b = vm.geo(v)
        target = v
        job = scope.launch {
            Animatable(0f).animateTo(1f, tween(ms, easing = FastOutSlowInEasing)) {
                val f = value
                vm.view = View(ViewMode.FREE, a.zoom * (b.zoom / a.zoom).pow(f), a.cu + (b.cu - a.cu) * f, a.cv + (b.cv - a.cv) * f)
            }
            target = null
            vm.view = v.copy(cu = b.cu, cv = b.cv)
            if (v.mode != ViewMode.FIT) vm.lastCv = b.cv
        }
    }

    fun fling(v: Velocity) {
        if (abs(v.x) + abs(v.y) < 200f) return
        job = scope.launch {
            var before = 0f
            val speed = kotlin.math.hypot(v.x, v.y)
            AnimationState(0f, speed).animateDecay(exponentialDecay(frictionMultiplier = 1.6f)) {
                val d = value - before
                before = value
                val g = vm.geo()
                val next = g.pan(v.x / speed * d, v.y / speed * d)
                val ng = vm.geo(next)
                if (ng.cu == g.cu && ng.cv == g.cv) cancelAnimation()
                vm.view = next.copy(cu = ng.cu, cv = ng.cv)
                vm.lastCv = ng.cv
            }
        }
    }
}

@Composable
fun RemoteScreen(vm: MainVm) {
    val client = vm.client
    val st by client.state.collectAsState()
    val frame by client.frame.collectAsState()
    val base by client.base.collectAsState()
    val info by client.info.collectAsState()
    val field by client.field.collectAsState()
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val camera = remember { Camera(vm, scope) }
    val focus = remember { FocusRequester() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val trail = remember { mutableStateListOf<Offset>() }
    val effects = remember { mutableStateListOf<Fx>() }
    var edge by remember { mutableFloatStateOf(0f) }
    var note by remember { mutableStateOf<String?>(null) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) runCatching { focus.requestFocus() }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Tok.bg)) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        vm.size = w to h
        val sw = frame?.screenW ?: info?.screenW ?: 1080
        val sh = frame?.screenH ?: info?.screenH ?: 2340
        val geo = Geo(w, h, sw, sh, vm.view, vm.round)
        val fit = vm.view.mode == ViewMode.FIT
        val live = acceptsTouch(st.status, frame)

        LaunchedEffect(vm.view, sw, sh, vm.quality, w, h) { client.setViewport(geo.request(vm.quality.jpeg)) }
        // O celular girou: a posição antiga não quer dizer nada na tela nova.
        val wide = sw > sh
        var wasWide by remember { mutableStateOf(wide) }
        LaunchedEffect(wide) {
            if (wide == wasWide) return@LaunchedEffect
            wasWide = wide
            vm.lastCv = 0.5f
            camera.set(vm.view.copy(cu = 0.5f, cv = 0.5f))
        }
        LaunchedEffect(vm.view) { delay(800); vm.prefs.view = vm.view }

        // Controles: fixos na tela inteira; com zoom, somem 3 s depois do último uso.
        var shown by remember { mutableStateOf(true) }
        // − e + ficam sobre a imagem: só entram quando a pessoa chama os controles pela alça.
        var sides by remember { mutableStateOf(false) }
        var poke by remember { mutableIntStateOf(0) }
        LaunchedEffect(poke, fit, field.focused) { shown = true; if (!fit) { delay(3000); shown = false; sides = false } else sides = false }
        val controls = fit || shown

        // Zoom ou movimento recente: mostra minimapa e nível por 1 s.
        var moving by remember { mutableStateOf(false) }
        var first by remember { mutableStateOf(true) }
        LaunchedEffect(geo.zoom, geo.cu, geo.cv) {
            if (first) { first = false; return@LaunchedEffect }
            moving = true; delay(1000); moving = false
        }
        LaunchedEffect(note) { if (note != null) { delay(1500); note = null } }
        LaunchedEffect(st.transport) { st.transport?.let { note = "Conectado por $it" } }

        fun feedback(at: Offset, long: Boolean) {
            val fx = Fx(at, long)
            effects.add(fx)
            scope.launch { fx.p.animateTo(1f, tween(420)); effects.remove(fx) }
        }

        fun change(v: View) { poke++; camera.goTo(v) }

        var raw by remember { mutableFloatStateOf(1f) }
        // Há um cartão ou uma dica por cima: o gesto não é para a imagem.
        val covered = !live || vm.tips
        fun onTouch(t: Touch) {
            // Os fins passam: limpam o rastro e assentam o zoom, sem mandar nada.
            if (covered && t !is Touch.Swipe && t != Touch.PinchEnd && t != Touch.PanEnd) return
            val ready = acceptsTouch(client.state.value.status, client.frame.value)
            when (t) {
                is Touch.Tap -> vm.geo().hit(t.x, t.y)?.takeIf { ready }?.let { (u, v) ->
                    client.gesture(Gesture.tap(u, v)); feedback(Offset(t.x, t.y), false)
                }
                is Touch.LongPress -> vm.geo().hit(t.x, t.y)?.takeIf { ready }?.let { (u, v) ->
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    client.gesture(Gesture.tap(u, v, LONG_HOLD)); feedback(Offset(t.x, t.y), true)
                }
                is Touch.Trail -> if (ready) trail.add(Offset(t.x, t.y))
                is Touch.Swipe -> {
                    trail.clear()
                    val g = vm.geo()
                    val start = t.points.first(); val end = t.points.last()
                    if (ready && g.hit(start.x, start.y) != null) {
                        client.gesture(swipeOf(g, t)); feedback(Offset(end.x, end.y), false)
                    }
                }
                is Touch.Pan -> { if (!fit) shown = false; camera.set(vm.geo().pan(t.dx, t.dy)) }
                Touch.PanEnd -> Unit
                Touch.PinchStart -> { trail.clear(); edge = 0f; camera.stop(); raw = vm.geo().zoom }
                is Touch.Pinch -> {
                    val g = vm.geo()
                    raw = (raw * t.scale).coerceIn(0.8f, MAX_ZOOM * 1.1f)
                    val v = g.zoomAt(ZoomRules.sticky(raw, g.fillZoom), t.fromX, t.fromY, t.toX, t.toY)
                    val stop = ZoomRules.stop(vm.geo(v))
                    if (stop != 0 && stop != ZoomRules.stop(g)) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    camera.set(v)
                }
                Touch.PinchEnd -> camera.goTo(ZoomRules.settle(vm.geo()), Tok.FAST)
                is Touch.EdgeProgress -> edge = t.f
                Touch.EdgeBack -> {
                    edge = 0f
                    if (client.state.value.status == Status.CONNECTED) {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        client.action(Act.BACK)
                    }
                }
                Touch.OpenMenu -> vm.go(Screen.MENU)
                // Na tela inteira os controles já estão à vista: a alça leva às ações.
                Touch.HandleTap -> if (vm.view.mode == ViewMode.FIT) vm.go(Screen.MENU) else { sides = true; poke++ }
            }
        }

        BackHandler(enabled = !fit) { change(View()) }
        // Aqui dentro: fora do BoxWithConstraints a imagem ainda não existe para receber o foco do bezel.
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

        val touch by rememberUpdatedState<(Touch) -> Unit>({ onTouch(it) })
        Box(
            // No contêiner, e não na imagem: os botões são irmãos por cima dela, e um dedo em cada não seria visto junto.
            Modifier.fillMaxSize().pointerInput(w, h) {
                val tracker = TouchTracker(w, h, density, viewConfiguration.touchSlop)
                val router = TouchRouter(tracker)
                val velocity = VelocityTracker()
                awaitPointerEventScope {
                    while (true) {
                        val due = tracker.deadline
                        val first = if (due == null) awaitPointerEvent(PointerEventPass.Initial) else try {
                            withTimeout((due - SystemClock.uptimeMillis()).coerceAtLeast(1)) { awaitPointerEvent(PointerEventPass.Initial) }
                        } catch (_: PointerEventTimeoutCancellationException) {
                            tracker.onTimeout(max(due, SystemClock.uptimeMillis())).forEach { touch(it) }
                            continue
                        }
                        // O sistema tomou o gesto: não é um toque.
                        if (first.changes.any { !it.pressed && it.previousPressed && it.isConsumed }) {
                            router.cancel(); trail.clear(); edge = 0f
                            continue
                        }
                        val claimed = router.claims(first.changes.count { it.pressed })
                        if (claimed) first.changes.forEach { it.consume() }
                        val ev = awaitPointerEvent(PointerEventPass.Main)
                        val taken = !claimed && ev.changes.any { it.pressed && !it.previousPressed && it.isConsumed }
                        val down = ev.changes.filter { it.pressed }.map { Pt(it.id.value, it.position.x, it.position.y) }
                        val time = ev.changes.first().uptimeMillis
                        if (!taken && ev.changes.any { it.pressed && !it.previousPressed }) { camera.stop(); velocity.resetTracking() }
                        if (down.size == 1) velocity.addPosition(time, Offset(down[0].x, down[0].y))
                        val pan = vm.dragMoves && vm.view.mode != ViewMode.FIT
                        val out = router.onEvent(time, down, taken, pan)
                        out.forEach { touch(it) }
                        if (out.lastOrNull() == Touch.PanEnd) camera.fling(velocity.calculateVelocity())
                    }
                }
            },
        ) {
        Canvas(
            Modifier
                .fillMaxSize()
                .semantics {
                    contentDescription = "Tela do celular"
                    stateDescription = when (vm.view.mode) {
                        ViewMode.FIT -> "Tela inteira"
                        ViewMode.FILL -> "Preenchendo o relógio"
                        ViewMode.FREE -> "Zoom " + zoomLabel(geo.zoom)
                    }
                    customActions = listOf(
                        CustomAccessibilityAction("Ampliar") { change(vm.zoomed(true)); true },
                        CustomAccessibilityAction("Reduzir") { change(vm.zoomed(false)); true },
                        CustomAccessibilityAction("Preencher") { change(vm.filled()); true },
                        CustomAccessibilityAction("Tela inteira") { change(View()); true },
                        CustomAccessibilityAction("Abrir ações") { vm.go(Screen.MENU); true },
                    )
                }
                .onRotaryScrollEvent { e ->
                    val g = vm.geo(camera.aim)
                    val v = ZoomRules.step(g, (g.zoom * ZoomRules.rotaryFactor(e.verticalScrollPixels)).coerceAtMost(MAX_ZOOM))
                    val stop = ZoomRules.stop(vm.geo(v))
                    if (stop != 0 && stop != ZoomRules.stop(g)) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    if (abs(e.verticalScrollPixels) > 30f) camera.goTo(v, Tok.FAST) else camera.set(v)
                    true
                }
                .focusRequester(focus)
                .focusable(),
        ) {
            val tl = Offset(geo.x(0f), geo.y(0f))
            val br = Offset(geo.x(1f), geo.y(1f))
            drawRoundRect(Tok.phoneFrame, tl, Size(br.x - tl.x, br.y - tl.y), CornerRadius(7.dp.toPx() * geo.zoom))
            // Um quadro de outra orientação ficaria esticado: espera o novo.
            val f = frame?.takeIf { it.image != null && turnedLike(it, sw, sh) }
            val b = base?.takeIf { it.image != null && turnedLike(it, sw, sh) }
            if (b != null && (f == null || !f.isFull)) drawFrame(geo, b)
            if (f != null) drawFrame(geo, f)
            for (i in 1 until trail.size) {
                drawLine(Tok.accent.copy(alpha = 0.25f + 0.6f * i / trail.size), trail[i - 1], trail[i], 3.5.dp.toPx(), StrokeCap.Round)
            }
            for (fx in effects) {
                val p = fx.p.value
                drawCircle(
                    Tok.accent.copy(alpha = (1f - p) * 0.8f),
                    radius = (if (fx.long) 17.dp else 10.dp).toPx() + p * 14.dp.toPx(),
                    center = fx.at, style = Stroke(2.5.dp.toPx()),
                )
            }
            if (moving && !fit) {
                drawZoomArc(geo.zoom)
                if (!shown) drawMinimap(geo, sw, sh)
            }
            if (edge > 0f) drawEdgeBack(edge)
            if (live && !fit) drawHandle()
        }

        if (st.status == Status.CONNECTED && frame != null) {
            // Atrás das dicas os botões só confundem: não reagem.
            AnimatedVisibility(live && controls && !vm.tips, Modifier.fillMaxSize(), enter = fadeIn(tween(Tok.FAST)), exit = fadeOut(tween(Tok.FAST))) {
                Controls(vm, fit, sides, enabled = controls, locked = frame?.locked == true, writing = field.focused, onUse = { poke++ }, onView = ::change) { note = it }
            }
        }

        val top = when {
            vm.unlocking -> "Desbloqueando…"
            note != null -> note
            moving && !fit -> zoomLabel(geo.zoom)
            else -> null
        }
        val lastTop = remember { mutableStateOf("") }
        top?.let { lastTop.value = it }
        AnimatedVisibility(live && top != null, Modifier.align(Alignment.TopCenter).padding(top = 10.dp), enter = fadeIn(), exit = fadeOut()) {
            Pill(lastTop.value, Modifier.padding(horizontal = this@BoxWithConstraints.maxWidth * 0.22f))
        }

        StateLayer(vm, st, frame, field.focused)
        Toasts(vm)
        if (vm.tips && live) Tips { vm.showTips(false) }
        }
    }
}

private fun turnedLike(f: ViewFrame, sw: Int, sh: Int) = (f.screenW > f.screenH) == (sw > sh) &&
    // A imagem recortada segue a proporção do pedido; a inteira precisa ter a mesma orientação da tela.
    (!f.isFull || f.image == null || (f.image.width > f.image.height) == (sw > sh))

private const val LONG_HOLD = 650

/** Arrasto com os tempos da pessoa, dentro do que o Android aceita injetar. */
private fun swipeOf(g: Geo, t: Touch.Swipe): Gesture {
    val total = t.times.last().coerceAtLeast(1)
    val target = total.coerceIn(90, 1800)
    val ts = IntArray(t.points.size) { (t.times[it] * target / total).toInt() }
    ts[ts.size - 1] = max(ts.last(), 1)
    return Gesture(FloatArray(ts.size) { g.u(t.points[it].x) }, FloatArray(ts.size) { g.v(t.points[it].y) }, ts)
}

/** Botões nas diagonais do círculo. Com zoom, tocar na alça traz também − e + nas laterais, para quem não tem bezel. */
@Composable
private fun Controls(
    vm: MainVm, fit: Boolean, sides: Boolean, enabled: Boolean, locked: Boolean, writing: Boolean,
    onUse: () -> Unit, onView: (View) -> Unit, onNote: (String) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val r = maxWidth / 2 - Tok.target / 2
        val d = r * 0.7071f

        @Composable
        fun at(x: Dp, y: Dp, icon: ImageVector, label: String, active: Boolean = false, state: String? = null, run: () -> Unit) =
            RoundIcon(icon, label, Modifier.align(Alignment.Center).offset(x, y), active, if (fit) Tok.surfaceHi else Tok.scrim, state) { if (enabled) { onUse(); run() } }

        // Bloqueado, o único campo é o do PIN, que tem tela própria.
        if (writing && !locked) at(-d, -d, Lucide.Keyboard, "Escrever", active = true) { vm.go(Screen.WRITE) }
        when {
            locked -> at(d, -d, Lucide.LockOpen, "Desbloquear", active = true) { vm.go(Screen.PIN) }
            !fit -> at(d, -d, Lucide.Minimize, "Tela inteira") { onView(View()) }
        }
        if (fit) at(-d, d, Lucide.Maximize, "Preencher") { onView(vm.filled()) }
        else {
            val moves = vm.dragMoves
            at(-d, d, if (moves) Lucide.Move else Lucide.MoveVertical, "Arrasto", state = if (moves) "Mover a imagem" else "Rolar o celular") {
                vm.chooseDrag(!moves)
                onNote(if (moves) "Arrastar rola o celular" else "Arrastar move a imagem")
            }
            if (sides) {
                at(-r, 0.dp, Lucide.ZoomOut, "Reduzir") { onView(vm.zoomed(false)) }
                at(r, 0.dp, Lucide.ZoomIn, "Ampliar") { onView(vm.zoomed(true)) }
            }
        }
        at(d, d, Lucide.LayoutGrid, "Ações") { vm.go(Screen.MENU) }
    }
}

/** Conexão, tela apagada e app protegido. Cobre a imagem e segura os toques: ninguém toca às cegas. */
@Composable
private fun BoxScope.StateLayer(vm: MainVm, st: ConnState, frame: ViewFrame?, writing: Boolean) {
    val client = vm.client
    if (acceptsTouch(st.status, frame)) return
    val hold = Modifier.fillMaxSize().clickable(interactionSource = null, indication = null) {}
    when {
        // Já conectou, mas a imagem ainda é a de antes da queda.
        st.status == Status.RECONNECTING || (st.status == Status.CONNECTED && frame?.stale == true && frame.image != null && frame.screenOn && !frame.blocked) -> Box(hold.background(Tok.bg.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Tok.gapSm)) {
                CircularProgressIndicator(indicatorColor = Tok.accent, modifier = Modifier.size(32.dp))
                Pill("Reconectando…")
            }
        }
        st.status == Status.ERROR -> StateCard(hold, Lucide.Unplug, st.message ?: Cause.NETWORK.text) {
            if (st.reason == Cause.FORGOTTEN) IconLabel(Lucide.Link, "Parear", true) { client.pairAgain() }
            else IconLabel(Lucide.RefreshCw, "Tentar", true) { client.connect() }
            if (!needsPerson(st.reason ?: Cause.NETWORK)) IconLabel(Lucide.Settings, "Ajustes") { vm.go(Screen.SETTINGS) }
        }
        st.status == Status.CONNECTED && frame?.blocked == true -> StateCard(hold, Lucide.ShieldCheck, "Este app não permite mostrar a tela") {
            IconLabel(Lucide.ArrowLeft, "Voltar") { client.action(Act.BACK) }
            // Dá para preencher a senha do banco sem ver a tela: o campo em foco basta.
            if (writing) IconLabel(Lucide.Keyboard, "Escrever", true) { vm.go(Screen.WRITE) }
            else IconLabel(Lucide.House, "Início") { client.action(Act.HOME) }
        }
        st.status == Status.CONNECTED && frame?.screenOn == false -> StateCard(hold, Lucide.Sun, "Tela do celular apagada") {
            IconLabel(Lucide.Sun, "Acordar", true) { client.action(Act.WAKE) }
            if (frame.locked) IconLabel(Lucide.LockOpen, "PIN") { vm.go(Screen.PIN) }
        }
        else -> Box(hold.background(Tok.bg)) {
            Waiting(if (st.status == Status.CONNECTED) "Carregando a tela…" else st.message ?: "Conectando…")
            var slow by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) { delay(5000); slow = true }
            if (slow && st.status == Status.CONNECTING) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 20.dp)) {
                PillButton(Lucide.X, "Cancelar") { client.cancel() }
            }
        }
    }
}

@Composable
private fun StateCard(modifier: Modifier, icon: ImageVector, text: String, actions: @Composable () -> Unit) {
    BoxWithConstraints(modifier.background(Tok.bg)) {
        Column(
            Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Tok.gapSm, Alignment.CenterVertically),
        ) {
            // Em relógio pequeno ou com letra grande, o ícone cede o lugar ao texto e aos rótulos.
            if (this@BoxWithConstraints.maxHeight >= 200.dp * LocalDensity.current.fontScale) {
                Icon(icon, null, tint = Tok.muted, modifier = Modifier.size(Tok.iconLg))
            }
            Text(
                text, style = Tok.body, color = Tok.text, textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = this@BoxWithConstraints.maxWidth * 0.12f),
            )
            Row(Modifier.padding(top = Tok.gapXs), horizontalArrangement = Arrangement.spacedBy(Tok.gapXs)) { actions() }
        }
    }
}

/** Botão com o rótulo embaixo: um só nó para o leitor de tela, e o rótulo também recebe o toque. */
@Composable
private fun IconLabel(icon: ImageVector, label: String, primary: Boolean = false, onClick: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            // Raio pequeno: um maior cortaria as pontas do rótulo.
            .clip(RoundedCornerShape(Tok.gapSm))
            .clickable(role = Role.Button) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onClick() }
            .padding(horizontal = Tok.gapXs),
    ) {
        Box(Modifier.size(Tok.target).background(if (primary) Tok.accent else Tok.surfaceHi, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = if (primary) Tok.onAccent else Tok.text, modifier = Modifier.size(Tok.iconLg))
        }
        Text(label, style = Tok.label, color = Tok.muted, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
    }
}

/** Três dicas na primeira conexão. O toque avança e nunca chega ao celular. */
@Composable
private fun Tips(onDone: () -> Unit) {
    val tips = remember {
        listOf(
            "Toque para usar" to "O que você toca aqui, toca no celular.",
            "Pinça ou bezel para ampliar" to "Dois dedos também movem a imagem.",
            "Deslize de baixo para as ações" to "Voltar, apps, escrever e mais.",
        )
    }
    var i by remember { mutableIntStateOf(0) }
    BoxWithConstraints(
        Modifier.fillMaxSize().background(Tok.scrim)
            .clickable(interactionSource = null, indication = null, onClickLabel = "Próxima dica") { if (i < tips.lastIndex) i++ else onDone() },
    ) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = maxWidth * 0.14f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Tok.gapSm, Alignment.CenterVertically),
        ) {
            Text(tips[i].first, style = Tok.title, color = Tok.text, textAlign = TextAlign.Center)
            Text(tips[i].second, style = Tok.body, color = Tok.text, textAlign = TextAlign.Center)
            Row(horizontalArrangement = Arrangement.spacedBy(Tok.gapXs)) {
                tips.indices.forEach { k -> Canvas(Modifier.size(6.dp)) { drawCircle(if (k == i) Tok.accent else Tok.muted) } }
            }
            if (i < tips.lastIndex) PillButton(Lucide.X, "Pular") { onDone() } else PillButton(Lucide.Check, "Entendi") { onDone() }
        }
    }
}

// ---------- desenho ----------

private fun DrawScope.drawFrame(geo: Geo, f: ViewFrame) {
    val img = f.image ?: return
    val l = geo.x(f.x).roundToInt(); val t = geo.y(f.y).roundToInt()
    val r = geo.x(f.x + f.w).roundToInt(); val b = geo.y(f.y + f.h).roundToInt()
    if (r <= l || b <= t) return
    drawImage(
        img,
        srcOffset = IntOffset.Zero, srcSize = IntSize(img.width, img.height),
        dstOffset = IntOffset(l, t), dstSize = IntSize(r - l, b - t),
        filterQuality = FilterQuality.Low,
    )
}

/** Alça na base: sinal de que há controles. Contorno escuro para aparecer sobre imagem clara. */
private fun DrawScope.drawHandle() {
    val w = 24.dp.toPx(); val h = 3.dp.toPx()
    val at = Offset((size.width - w) / 2, size.height - 6.dp.toPx() - h)
    val o = 1.dp.toPx()
    drawRoundRect(Tok.bg.copy(alpha = 0.5f), at - Offset(o, o), Size(w + 2 * o, h + 2 * o), CornerRadius(h))
    drawRoundRect(Tok.text.copy(alpha = 0.6f), at, Size(w, h), CornerRadius(h / 2))
}

private fun DrawScope.drawZoomArc(zoom: Float) {
    val sweep = 50f
    val stroke = 3.dp.toPx(); val inset = 4.dp.toPx()
    val f = (kotlin.math.ln(zoom) / kotlin.math.ln(MAX_ZOOM)).coerceIn(0f, 1f)
    val box = Size(size.width - 2 * inset, size.height - 2 * inset)
    drawArc(Tok.scrim, sweep / 2, -sweep, false, Offset(inset, inset), box, style = Stroke(stroke * 2, cap = StrokeCap.Round))
    drawArc(Tok.outline, sweep / 2, -sweep, false, Offset(inset, inset), box, style = Stroke(stroke, cap = StrokeCap.Round))
    drawArc(Tok.accent, sweep / 2, -sweep * f, false, Offset(inset, inset), box, style = Stroke(stroke, cap = StrokeCap.Round))
}

private fun DrawScope.drawMinimap(geo: Geo, sw: Int, sh: Int) {
    val long = 40.dp.toPx()
    val mw = if (sw > sh) long else long * sw / sh
    val mh = if (sw > sh) long * sh / sw else long
    val at = Offset(14.dp.toPx(), (size.height - mh) / 2)
    val r = CornerRadius(3.dp.toPx())
    val line = 1.dp.toPx()
    drawRoundRect(Tok.scrim, at, Size(mw, mh), r)
    drawRoundRect(Tok.outline, at, Size(mw, mh), r, style = Stroke(line))
    val x0 = (geo.cu - geo.vw / 2).coerceIn(0f, 1f); val x1 = (geo.cu + geo.vw / 2).coerceIn(0f, 1f)
    val y0 = (geo.cv - geo.vh / 2).coerceIn(0f, 1f); val y1 = (geo.cv + geo.vh / 2).coerceIn(0f, 1f)
    val o = at + Offset(x0 * mw, y0 * mh)
    val s = Size(max(2f, (x1 - x0) * mw), max(2f, (y1 - y0) * mh))
    drawRect(Tok.accent.copy(alpha = 0.25f), o, s)
    drawRect(Tok.accent, o, s, style = Stroke(line))
}

/** Arco com seta que cresce com o gesto de voltar. */
private fun DrawScope.drawEdgeBack(f: Float) {
    val r = 40.dp.toPx() * f
    val c = Offset(0f, size.height / 2)
    drawCircle(Tok.scrim, r + 2.dp.toPx(), c)
    drawCircle(Tok.accent.copy(alpha = 0.3f + 0.7f * f), r, c, style = Stroke(2.dp.toPx()))
    val a = 6.dp.toPx() * f
    val x = r * 0.5f
    drawPath(Path().apply { moveTo(x + a / 2, c.y - a); lineTo(x - a / 2, c.y); lineTo(x + a / 2, c.y + a) }, Tok.text, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
}
