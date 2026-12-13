package com.gusdslara.wearphone

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.Text
import com.composables.icons.lucide.LayoutGrid
import com.composables.icons.lucide.LockOpen
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Move
import com.composables.icons.lucide.Pointer
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Settings
import com.composables.icons.lucide.Sun
import com.gusdslara.wearphone.core.Act
import com.gusdslara.wearphone.core.FrameRequest
import com.gusdslara.wearphone.core.Gesture
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val MAX_ZOOM = 9f

/** Geometria da visualização: mapeia tela do celular (u,v ∈ 0..1) <-> pixels do relógio. */
class Geo(val w: Float, val h: Float, val sw: Int, val sh: Int, zoomIn: Float, cuIn: Float, cvIn: Float) {
    /** Escala que faz a tela inteira caber no círculo do relógio. */
    private val s0 = min(w, h) * 0.97f / hypot(sw.toFloat(), sh.toFloat())
    val zoom = zoomIn.coerceIn(1f, MAX_ZOOM)
    val s = s0 * zoom
    val vw = w / (s * sw)
    val vh = h / (s * sh)
    val cu = if (vw >= 1f) 0.5f else cuIn.coerceIn(vw / 2, 1 - vw / 2)
    val cv = if (vh >= 1f) 0.5f else cvIn.coerceIn(vh / 2, 1 - vh / 2)

    fun x(u: Float) = w / 2 + (u - cu) * sw * s
    fun y(v: Float) = h / 2 + (v - cv) * sh * s
    fun u(x: Float) = cu + (x - w / 2) / (sw * s)
    fun v(y: Float) = cv + (y - h / 2) / (sh * s)

    fun request(quality: Int): FrameRequest {
        fun q(f: Float) = (f * 1000f).roundToInt() / 1000f
        val x0 = q(max(0f, cu - vw / 2)); val x1 = q(min(1f, cu + vw / 2))
        val y0 = q(max(0f, cv - vh / 2)); val y1 = q(min(1f, cv + vh / 2))
        val outW = ((x1 - x0) * sw * s).roundToInt().coerceIn(16, w.roundToInt())
        val outH = ((y1 - y0) * sh * s).roundToInt().coerceIn(16, h.roundToInt())
        return FrameRequest(x0, y0, x1 - x0, y1 - y0, outW, outH, quality)
    }
}

private class Fx(val at: Offset, val long: Boolean) { val p = Animatable(0f) }

@Composable
fun RemoteScreen(vm: MainVm) {
    val client = vm.client
    val st by client.state.collectAsState()
    val frame by client.frame.collectAsState()
    val base by client.base.collectAsState()
    val info by client.info.collectAsState()
    val fps by client.fps.collectAsState()
    val view = vm.view
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    val lifecycleOwner = LocalLifecycleOwner.current
    var toast by remember { mutableStateOf<String?>(null) }
    val trail = remember { mutableStateListOf<Offset>() }
    val effects = remember { mutableStateListOf<Fx>() }

    LaunchedEffect(Unit) { focus.requestFocus() }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                runCatching { focus.requestFocus() }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) {
        client.toasts.collectLatest { toast = it; delay(2600); toast = null }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(Tok.bg)) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val sw = frame?.screenW ?: info?.screenW ?: 1080
        val sh = frame?.screenH ?: info?.screenH ?: 2340
        val geo = Geo(w, h, sw, sh, view.zoom, view.cu, view.cv)
        val geoRef = rememberUpdatedState(geo)
        val moveMode = vm.moveMode

        LaunchedEffect(geo.zoom, geo.cu, geo.cv, sw, sh, vm.quality) {
            client.setViewport(geo.request(vm.quality.jpeg))
        }

        fun feedback(at: Offset, long: Boolean) {
            val fx = Fx(at, long)
            effects.add(fx)
            scope.launch { fx.p.animateTo(1f, tween(420)); effects.remove(fx) }
        }

        Canvas(
            Modifier
                .fillMaxSize()
                .onRotaryScrollEvent { e ->
                    val g = geoRef.value
                    view.cu = g.cu; view.cv = g.cv
                    val nextZoom = (g.zoom * exp(e.verticalScrollPixels / 260f)).coerceIn(1f, MAX_ZOOM)
                    if (nextZoom != g.zoom && (nextZoom == 1f || nextZoom == MAX_ZOOM)) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    view.zoom = nextZoom
                    true
                }
                .focusRequester(focus)
                .focusable()
                .pointerInput(moveMode) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val start = down.position
                        val t0 = down.uptimeMillis
                        val pts = arrayListOf(start)
                        val times = arrayListOf(0L)
                        var last = start
                        var maxDist = 0f
                        val slop = viewConfiguration.touchSlop
                        val leftEdge = start.x < size.width * 0.09f
                        val bottomEdge = start.y > size.height * 0.88f
                        var tUp = t0
                        trail.clear()
                        while (true) {
                            val ev = awaitPointerEvent()
                            val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                            tUp = c.uptimeMillis
                            val p = c.position
                            maxDist = max(maxDist, (p - start).getDistance())
                            if (!c.pressed) {
                                last = p
                                c.consume()
                                break
                            }
                            if (moveMode && maxDist > slop && !leftEdge && !bottomEdge) {
                                val g = geoRef.value
                                val d = p - last
                                view.cu = g.cu - d.x / (g.sw * g.s)
                                view.cv = g.cv - d.y / (g.sh * g.s)
                            } else if (!moveMode && maxDist > slop) {
                                trail.add(p)
                            }
                            if (c.uptimeMillis - times.last() - t0 >= 12) { pts.add(p); times.add(c.uptimeMillis - t0) }
                            last = p
                            c.consume()
                        }
                        if (last != pts.last()) {
                            pts.add(last)
                            times.add(max(tUp - t0, times.last() + 1))
                        }
                        trail.clear()
                        val dur = tUp - t0
                        val delta = last - start
                        // Gestos de borda do relógio: ← voltar; ↑ menu.
                        if (leftEdge && delta.x > size.width * 0.2f && abs(delta.y) < size.height * 0.3f) {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            client.action(Act.BACK)
                            return@awaitEachGesture
                        }
                        if (bottomEdge && -delta.y > size.height * 0.12f) {
                            vm.screen = Screen.MENU
                            return@awaitEachGesture
                        }
                        val g = geoRef.value
                        if (maxDist <= slop) {
                            val u = g.u(start.x); val v = g.v(start.y)
                            if (moveMode) {
                                if (g.zoom < 1.8f) { view.zoom = 3.2f; view.cu = u; view.cv = v } else view.fit()
                                return@awaitEachGesture
                            }
                            if (u !in 0f..1f || v !in 0f..1f) return@awaitEachGesture
                            val long = dur >= 450
                            if (long) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            client.gesture(Gesture.tap(u, v, if (long) 750 else 40))
                            feedback(start, long)
                        } else if (!moveMode) {
                            val total = times.last().coerceAtLeast(1)
                            val target = total.coerceIn(90, 1800)
                            val xs = FloatArray(pts.size) { g.u(pts[it].x) }
                            val ys = FloatArray(pts.size) { g.v(pts[it].y) }
                            val ts = IntArray(pts.size) { (times[it] * target / total).toInt() }
                            ts[ts.size - 1] = max(ts.last(), 1)
                            client.gesture(Gesture(xs, ys, ts))
                            feedback(last, false)
                        }
                    }
                },
        ) {
            // Contorno da tela do celular
            val tl = Offset(geo.x(0f), geo.y(0f))
            val br = Offset(geo.x(1f), geo.y(1f))
            drawRoundRect(Tok.phoneFrame, tl, Size(br.x - tl.x, br.y - tl.y), CornerRadius(14f * geo.zoom))
            val f = frame
            val b = base
            if (b != null && b.image != null && (f == null || !f.isFull)) drawFrame(geo, b)
            if (f?.image != null) drawFrame(geo, f)
            if (f != null && !f.screenOn) drawRect(Color.Black.copy(alpha = 0.72f))
            // Rastro do dedo e toques
            for (i in 1 until trail.size) {
                drawLine(Tok.accent.copy(alpha = 0.25f + 0.6f * i / trail.size), trail[i - 1], trail[i], strokeWidth = 7f, cap = StrokeCap.Round)
            }
            for (fx in effects) {
                val p = fx.p.value
                drawCircle(
                    Tok.accent.copy(alpha = (1f - p) * 0.8f),
                    radius = (if (fx.long) 34f else 20f) + p * 28f,
                    center = fx.at,
                    style = Stroke(width = 5f),
                )
            }
            // Minimapa discreto quando em zoom
            if (geo.zoom > 1.25f) {
                val mh = 44f
                val mw = (mh * sw / sh.toFloat()).coerceIn(14f, 44f)
                val mx = w * 0.16f
                val my = h * 0.24f
                val mapOrigin = Offset(mx, my)
                val mapSize = Size(mw, mh)
                drawRoundRect(
                    color = Color.Black.copy(alpha = 0.55f),
                    topLeft = mapOrigin,
                    size = mapSize,
                    cornerRadius = CornerRadius(4f),
                )
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.28f),
                    topLeft = mapOrigin,
                    size = mapSize,
                    cornerRadius = CornerRadius(4f),
                    style = Stroke(width = 1.5f),
                )
                val vx0 = (geo.cu - geo.vw / 2f).coerceIn(0f, 1f)
                val vy0 = (geo.cv - geo.vh / 2f).coerceIn(0f, 1f)
                val vx1 = (geo.cu + geo.vw / 2f).coerceIn(0f, 1f)
                val vy1 = (geo.cv + geo.vh / 2f).coerceIn(0f, 1f)
                val vpOrigin = Offset(mx + vx0 * mw, my + vy0 * mh)
                val vpSize = Size(max(2f, (vx1 - vx0) * mw), max(2f, (vy1 - vy0) * mh))
                drawRect(
                    color = Tok.accent.copy(alpha = 0.25f),
                    topLeft = vpOrigin,
                    size = vpSize,
                )
                drawRect(
                    color = Tok.accent,
                    topLeft = vpOrigin,
                    size = vpSize,
                    style = Stroke(width = 1.5f),
                )
            }
        }

        // Status (topo): aparece por alguns segundos quando algo muda.
        var showStatus by remember { mutableStateOf(true) }
        LaunchedEffect(st.transport, frame?.fluid, (geo.zoom * 10).roundToInt()) {
            showStatus = true; delay(3000); showStatus = false
        }
        AnimatedVisibility(
            st.status == Status.CONNECTED && frame != null && showStatus,
            Modifier.align(Alignment.TopCenter).padding(top = 8.dp),
            enter = fadeIn(), exit = fadeOut(),
        ) {
            Text(
                buildString {
                    append(st.transport ?: "")
                    if (fps > 0) append(" · ").append("%.0f".format(fps)).append(" qps")
                    if (frame?.fluid == true) append(" · fluido")
                    if (geo.zoom > 1.05f) append(" · ").append("%.1f".format(geo.zoom)).append("×")
                },
                modifier = Modifier
                    .background(Tok.scrim, RoundedCornerShape(50))
                    .padding(horizontal = 7.dp, vertical = 1.dp),
                fontSize = 10.sp, color = Tok.muted, maxLines = 1,
            )
        }
        AnimatedVisibility(toast != null, Modifier.align(Alignment.TopCenter).padding(top = 34.dp, start = 24.dp, end = 24.dp), enter = fadeIn(), exit = fadeOut()) {
            Text(
                toast ?: "",
                modifier = Modifier.background(Tok.surface, RoundedCornerShape(14.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
                fontSize = 13.sp, color = Tok.text, textAlign = TextAlign.Center,
            )
        }

        // Botões nas "cantoneiras" do círculo, onde a tela do celular (estreita) não chega.
        if (st.status == Status.CONNECTED) {
            val r = maxWidth * 0.39f
            val d = r * 0.7071f
            Box(Modifier.align(Alignment.Center).offset(x = -d, y = d)) {
                RoundIcon(
                    if (vm.moveMode) Lucide.Move else Lucide.Pointer,
                    if (vm.moveMode) "Modo mover (toque para tocar)" else "Modo tocar (toque para mover)",
                    active = vm.moveMode,
                ) { vm.moveMode = !vm.moveMode; haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
            }
            Box(Modifier.align(Alignment.Center).offset(x = d, y = d)) {
                RoundIcon(Lucide.LayoutGrid, "Ações") { vm.screen = Screen.MENU }
            }
            if (frame?.locked == true) {
                Box(Modifier.align(Alignment.Center).offset(x = d, y = -d)) {
                    RoundIcon(Lucide.LockOpen, "Desbloquear com PIN", active = true) { vm.screen = Screen.PIN }
                }
            }
        }

        // Tela do celular apagada
        if (st.status == Status.CONNECTED && frame?.screenOn == false) {
            Column(
                Modifier.align(Alignment.Center).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Tela do celular apagada", color = Tok.text, fontSize = 14.sp, textAlign = TextAlign.Center)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BigAction(Lucide.Sun, "Acordar") { client.action(Act.WAKE) }
                    BigAction(Lucide.LockOpen, "PIN") { vm.screen = Screen.PIN }
                }
            }
        }

        // Conectando / erro
        if (st.status != Status.CONNECTED || frame == null) {
            Column(
                Modifier.fillMaxSize().background(Tok.bg.copy(alpha = if (frame == null) 1f else 0.8f)).padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                when (st.status) {
                    Status.ERROR -> {
                        Text(st.message ?: "Erro", color = Tok.text, fontSize = 13.sp, textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis)
                        Box(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            BigAction(Lucide.RefreshCw, "Tentar") { client.connect() }
                            BigAction(Lucide.Settings, "Ajustes") { vm.screen = Screen.SETTINGS }
                        }
                    }
                    else -> {
                        CircularProgressIndicator(indicatorColor = Tok.accent, modifier = Modifier.size(36.dp))
                        Box(Modifier.height(10.dp))
                        Text(
                            if (st.status == Status.CONNECTED) "Carregando a tela…" else st.message ?: "Conectando…",
                            color = Tok.muted, fontSize = 13.sp, textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawFrame(geo: Geo, f: ViewFrame) {
    val img = f.image ?: return
    val l = geo.x(f.x); val t = geo.y(f.y)
    val r = geo.x(f.x + f.w); val b = geo.y(f.y + f.h)
    if (r <= l || b <= t) return
    drawImage(
        img,
        srcOffset = IntOffset.Zero,
        srcSize = IntSize(img.width, img.height),
        dstOffset = IntOffset(l.roundToInt(), t.roundToInt()),
        dstSize = IntSize((r - l).roundToInt(), (b - t).roundToInt()),
        filterQuality = FilterQuality.Low,
    )
}
