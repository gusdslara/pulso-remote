package com.gusdslara.wearphone

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyListScope
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Colors
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.Text
import com.composables.icons.lucide.AppWindow
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Bell
import com.composables.icons.lucide.Bluetooth
import com.composables.icons.lucide.Camera
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.Delete
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.House
import com.composables.icons.lucide.Keyboard
import com.composables.icons.lucide.Layers
import com.composables.icons.lucide.Lightbulb
import com.composables.icons.lucide.Lock
import com.composables.icons.lucide.LockOpen
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.X
import com.composables.icons.lucide.Unplug
import com.composables.icons.lucide.Maximize
import com.composables.icons.lucide.Minimize
import com.composables.icons.lucide.Power
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Settings
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.Volume1
import com.composables.icons.lucide.Volume2
import com.composables.icons.lucide.Wifi
import com.composables.icons.lucide.Zap
import com.composables.icons.lucide.ZoomIn
import com.composables.icons.lucide.ZoomOut
import com.gusdslara.wearphone.core.Act
import com.gusdslara.wearphone.core.AppEntry
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withTimeoutOrNull
import java.text.Normalizer

/** Único lugar com cores, medidas e estilos de texto do relógio. */
object Tok {
    val bg = Color(0xFF000000)
    val surface = Color(0xFF1B1F23)
    val surfaceHi = Color(0xFF262B30)
    val phoneFrame = Color(0xFF15181B)
    val scrim = Color(0xCC000000)
    val outline = Color(0x47FFFFFF)
    val text = Color(0xFFECEFF1)
    val muted = Color(0xFF9AA3AB)
    val accent = Color(0xFF3DDC97)
    val onAccent = Color(0xFF00281A)
    val danger = Color(0xFFFF8A80)
    val warn = Color(0xFFFFB74D)

    val gapXs = 4.dp
    val gapSm = 8.dp
    val gap = 12.dp
    val gapLg = 24.dp
    val radius = 24.dp
    val radiusSm = 16.dp
    val icon = 20.dp
    val iconSm = 16.dp
    val iconLg = 24.dp
    /** Alvo de toque e círculo visual dos botões sobre a imagem. */
    val target = 48.dp
    val button = 40.dp

    val title = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    val body = TextStyle(fontSize = 14.sp, lineHeight = 18.sp)
    val label = TextStyle(fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium)
    val input = TextStyle(fontSize = 16.sp, lineHeight = 20.sp)
    val digit = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Medium)

    const val FAST = 120
    const val NORMAL = 220
}

val WearPhoneColors = Colors(
    primary = Tok.accent, onPrimary = Tok.onAccent,
    secondary = Tok.accent, onSecondary = Tok.onAccent,
    background = Tok.bg, onBackground = Tok.text,
    surface = Tok.surface, onSurface = Tok.text, onSurfaceVariant = Tok.muted,
    error = Tok.danger,
)

// ---------- componentes ----------

/** Botão sobre a imagem: alvo de 48dp, círculo de 40dp. [state] descreve o estado para o leitor de tela. */
@Composable
fun RoundIcon(icon: ImageVector, label: String, modifier: Modifier = Modifier, active: Boolean = false, fill: Color = Tok.scrim, state: String? = null, onClick: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    Box(
        modifier
            .size(Tok.target)
            .clip(CircleShape)
            .clickable { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onClick() }
            .semantics { contentDescription = label; role = Role.Button; if (state != null) stateDescription = state },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(Tok.button).background(if (active) Tok.accent else fill, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = if (active) Tok.onAccent else Tok.text, modifier = Modifier.size(Tok.icon))
        }
    }
}

@Composable
fun RoundAction(icon: ImageVector, label: String, size: Dp, primary: Boolean = false, onClick: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(if (primary) Tok.accent else Tok.surfaceHi)
            .clickable { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onClick() }
            .semantics { contentDescription = label; role = Role.Button },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = if (primary) Tok.onAccent else Tok.text, modifier = Modifier.size(Tok.iconLg)) }
}

/** Como [RoundAction], mas segurar repete [onRepeat]. */
@Composable
fun HoldAction(icon: ImageVector, label: String, size: Dp, onClick: () -> Unit, onRepeat: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    val click by rememberUpdatedState(onClick)
    val repeat by rememberUpdatedState(onRepeat)
    var pressed by remember { mutableStateOf(false) }
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(if (pressed) Tok.muted else Tok.surfaceHi)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown().consume()
                    pressed = true
                    var released = false
                    val quick = withTimeoutOrNull(500) { waitForUpOrCancellation().also { released = true } }
                    if (released) {
                        if (quick != null) { quick.consume(); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); click() }
                    } else {
                        while (!released) {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            repeat()
                            withTimeoutOrNull(350) { waitForUpOrCancellation()?.consume(); released = true }
                        }
                    }
                    pressed = false
                }
            }
            .semantics { contentDescription = label; role = Role.Button; onClick { click(); true } },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = Tok.text, modifier = Modifier.size(Tok.iconLg)) }
}

/** Item de lista em largura total. */
@Composable
fun WideChip(
    icon: ImageVector?, label: String, modifier: Modifier = Modifier, secondary: String? = null,
    primary: Boolean = false, danger: Boolean = false, selected: Boolean? = null, onClick: () -> Unit,
) {
    val haptic = LocalHapticFeedback.current
    val fg = when { primary -> Tok.onAccent; danger -> Tok.danger; else -> Tok.text }
    Row(
        modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = Tok.target)
            .clip(RoundedCornerShape(Tok.radius))
            .background(if (primary) Tok.accent else if (selected == true) Tok.surfaceHi else Tok.surface)
            .clickable { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onClick() }
            .semantics(mergeDescendants = true) {
                role = if (selected != null) Role.RadioButton else Role.Button
                if (selected != null) stateDescription = if (selected) "Selecionado" else "Não selecionado"
            }
            .padding(horizontal = 16.dp, vertical = Tok.gapSm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Tok.gap),
    ) {
        if (icon != null) Icon(icon, null, tint = if (primary) Tok.onAccent else if (danger) Tok.danger else Tok.muted, modifier = Modifier.size(Tok.icon))
        Column(Modifier.weight(1f)) {
            Text(label, style = Tok.body, color = fg, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!secondary.isNullOrBlank()) Text(secondary, style = Tok.label, color = if (primary) Tok.onAccent else Tok.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (selected == true) Icon(Lucide.Check, null, tint = Tok.accent, modifier = Modifier.size(Tok.icon))
    }
}

@Composable
fun PillButton(icon: ImageVector, label: String, primary: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier
            .defaultMinSize(minHeight = Tok.target)
            .clip(RoundedCornerShape(Tok.radius))
            .background(if (primary) Tok.accent else Tok.surfaceHi)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) { role = Role.Button }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Tok.gapSm),
    ) {
        Icon(icon, null, tint = if (primary) Tok.onAccent else Tok.text, modifier = Modifier.size(Tok.icon))
        Text(label, style = Tok.body, color = if (primary) Tok.onAccent else Tok.text, maxLines = 1)
    }
}

@Composable
fun SectionTitle(text: String) {
    Text(text, style = Tok.label, color = Tok.muted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = Tok.gapSm, bottom = Tok.gapXs))
}

/** Aviso curto sobre a imagem, sempre com fundo próprio. */
@Composable
fun Pill(text: String, modifier: Modifier = Modifier) {
    Text(
        text, style = Tok.label, color = Tok.text, textAlign = TextAlign.Center, maxLines = 3,
        modifier = modifier.background(Tok.scrim, RoundedCornerShape(Tok.radiusSm)).padding(horizontal = 10.dp, vertical = 3.dp),
    )
}

/** Mensagens vindas do celular, por cima de qualquer tela. */
@Composable
fun BoxScope.Toasts(vm: MainVm) {
    var toast by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { vm.client.toasts.collectLatest { toast = it; delay(2800); toast = null } }
    val last = remember { mutableStateOf("") }
    toast?.let { last.value = it }
    AnimatedVisibility(toast != null, Modifier.align(Alignment.Center), enter = fadeIn(), exit = fadeOut()) {
        Text(
            last.value, style = Tok.body, color = Tok.text, textAlign = TextAlign.Center,
            modifier = Modifier
                .padding(horizontal = Tok.gapLg)
                .background(Tok.surfaceHi, RoundedCornerShape(Tok.radiusSm))
                .padding(horizontal = Tok.gap, vertical = Tok.gapSm),
        )
    }
}

/** Lista curva com respiro no topo e na base; o bezel rola sem precisar tocar antes. */
@Composable
private fun RoundList(content: ScalingLazyListScope.() -> Unit) {
    val h = LocalConfiguration.current.screenHeightDp.dp
    ScalingLazyColumn(
        Modifier.fillMaxSize(),
        state = rememberScalingLazyListState(initialCenterItemIndex = 0),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = h * 0.2f),
        verticalArrangement = Arrangement.spacedBy(Tok.gapXs),
        autoCentering = null,
        content = content,
    )
}

/** Sinal discreto de que a tela rola. Fica na sobra do círculo, abaixo do último botão da primeira dobra. */
@Composable
fun BoxScope.MoreBelow() {
    Icon(Lucide.ChevronDown, null, tint = Tok.muted, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = Tok.gapXs).size(Tok.iconSm))
}

// ---------- menu ----------

@Composable
private fun Tile(icon: ImageVector, label: String, w: Dp, h: Dp, onClick: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    Column(
        Modifier
            .width(w).height(h)
            .clip(RoundedCornerShape(Tok.radius))
            .background(Tok.surfaceHi)
            .clickable { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onClick() }
            .semantics(mergeDescendants = true) { role = Role.Button },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
    ) {
        Icon(icon, null, tint = Tok.accent, modifier = Modifier.size(Tok.iconLg))
        Text(label, style = Tok.label, color = Tok.text, maxLines = 1)
    }
}

@Composable
fun MenuScreen(vm: MainVm) {
    val c = vm.client
    val frame by c.frame.collectAsState()
    val fluid = frame?.fluid == true
    val locked = frame?.locked == true
    fun act(a: Int) { c.action(a); vm.go(Screen.REMOTE) }
    fun look(v: View) { vm.view = v; vm.go(Screen.REMOTE) }
    val side = LocalConfiguration.current.screenWidthDp.dp
    val w = side * 0.37f
    val h = side * 0.31f
    val list = rememberScalingLazyListState(initialCenterItemIndex = 0)
    ScalingLazyColumn(
        Modifier.fillMaxSize(), state = list,
        contentPadding = PaddingValues(start = 10.dp, end = 10.dp, bottom = side * 0.2f),
        verticalArrangement = Arrangement.spacedBy(Tok.gapXs),
        autoCentering = null,
    ) {
        // A primeira dobra é só dos quatro blocos, no centro do círculo; a seta diz que há mais abaixo.
        item {
          Box(Modifier.fillMaxWidth().height(side), contentAlignment = Alignment.Center) {
            Column(verticalArrangement = Arrangement.spacedBy(Tok.gapXs)) {
                Row(horizontalArrangement = Arrangement.spacedBy(Tok.gapXs)) {
                    Tile(Lucide.ArrowLeft, "Voltar", w, h) { act(Act.BACK) }
                    Tile(Lucide.House, "Início", w, h) { act(Act.HOME) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Tok.gapXs)) {
                    Tile(Lucide.AppWindow, "Apps", w, h) { vm.go(Screen.APPS) }
                    Tile(Lucide.Keyboard, "Escrever", w, h) { vm.go(Screen.WRITE) }
                }
            }
            MoreBelow()
          }
        }
        item { SectionTitle("Navegar") }
        item { WideChip(Lucide.Layers, "Recentes") { act(Act.RECENTS) } }
        item { WideChip(Lucide.Bell, "Notificações") { act(Act.NOTIFICATIONS) } }
        item { WideChip(Lucide.SlidersHorizontal, "Atalhos rápidos") { act(Act.QUICK_SETTINGS) } }
        item { SectionTitle("Visualização") }
        item { WideChip(Lucide.Minimize, "Tela inteira") { look(View()) } }
        item { WideChip(Lucide.Maximize, "Preencher") { look(vm.filled()) } }
        item { WideChip(Lucide.ZoomIn, "Ampliar", secondary = zoomLabel(vm.geo().zoom)) { vm.view = vm.zoomed(true) } }
        item { WideChip(Lucide.ZoomOut, "Reduzir") { vm.view = vm.zoomed(false) } }
        item { SectionTitle("Celular") }
        item {
            if (locked) WideChip(Lucide.LockOpen, "Desbloquear") { vm.go(Screen.PIN) }
            else WideChip(Lucide.Lock, "Bloquear") { act(Act.LOCK) }
        }
        item { WideChip(Lucide.Volume1, "Volume −") { c.action(Act.VOL_DOWN) } }
        item { WideChip(Lucide.Volume2, "Volume +") { c.action(Act.VOL_UP) } }
        item { WideChip(Lucide.Camera, "Captura de tela") { act(Act.SCREENSHOT) } }
        item { SectionTitle("Mais") }
        item {
            WideChip(Lucide.Zap, "Modo fluido", secondary = if (fluid) "Ligado" else "Pede permissão no celular") {
                act(if (fluid) Act.FLUID_OFF else Act.FLUID_ON)
            }
        }
        item { WideChip(Lucide.Power, "Menu de energia") { act(Act.POWER_DIALOG) } }
        item { WideChip(Lucide.Settings, "Ajustes") { vm.go(Screen.SETTINGS) } }
    }
}

fun zoomLabel(z: Float) = "%.1f×".format(z)

// ---------- apps ----------

/** Letra do cabeçalho na lista A–Z; o que não é letra vai para "#". */
fun initialOf(label: String): String {
    val c = Normalizer.normalize(label.trim(), Normalizer.Form.NFD).firstOrNull()?.uppercaseChar() ?: '#'
    return if (c.isLetter()) c.toString() else "#"
}

@Composable
fun AppsScreen(vm: MainVm) {
    val apps by vm.client.apps.collectAsState()
    var attempt by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(attempt) {
        failed = false
        vm.client.listApps()
        delay(5000)
        failed = vm.client.apps.value.isEmpty()
    }
    if (apps.isEmpty()) {
        if (!failed) Waiting("Carregando apps…")
        else Column(
            Modifier.fillMaxSize().padding(Tok.gapLg),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Tok.gap, Alignment.CenterVertically),
        ) {
            Text("Não foi possível carregar os apps", style = Tok.body, color = Tok.text, textAlign = TextAlign.Center)
            PillButton(Lucide.RefreshCw, "Tentar de novo", primary = true) { attempt++ }
        }
        return
    }
    val recent = remember(apps) { vm.prefs.recentApps.mapNotNull { p -> apps.find { it.pkg == p } } }
    val groups = remember(apps) { apps.groupBy { initialOf(it.label) }.toSortedMap() }
    RoundList {
        fun app(a: AppEntry) = item { WideChip(null, a.label) { vm.launchApp(a.pkg) } }
        if (recent.isNotEmpty()) {
            item { SectionTitle("Abertos por aqui") }
            recent.forEach { app(it) }
        }
        groups.forEach { (letter, list) ->
            item { SectionTitle(letter) }
            list.forEach { app(it) }
        }
    }
}

// ---------- PIN ----------

@Composable
fun PinScreen(vm: MainVm) {
    var digits by remember { mutableStateOf("") }
    val haptic = LocalHapticFeedback.current
    // Já acorda o celular e abre o teclado do PIN enquanto você digita aqui.
    LaunchedEffect(Unit) { vm.client.action(Act.SHOW_BOUNCER) }

    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val side = minOf(maxWidth, maxHeight)
        val keyW = side * 0.22f
        val keyH = side * 0.17f
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(
                Modifier.height(side * 0.12f).semantics { contentDescription = "${digits.length} dígitos" },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (digits.isEmpty()) Text("PIN do celular", style = Tok.label, color = Tok.muted)
                else repeat(digits.length.coerceAtMost(12)) {
                    Box(Modifier.padding(horizontal = 3.dp).size(Tok.gapSm).background(Tok.accent, CircleShape))
                }
            }
            listOf("123", "456", "789", "<0>").forEach { r ->
                Row {
                    r.forEach { ch ->
                        val label = when (ch) { '<' -> "Apagar"; '>' -> "Confirmar"; else -> ch.toString() }
                        val press = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            when (ch) {
                                '<' -> digits = digits.dropLast(1)
                                '>' -> if (digits.isNotEmpty()) { vm.unlock(digits); digits = "" }
                                else -> if (digits.length < 16) digits += ch
                            }
                        }
                        Box(
                            Modifier
                                .width(keyW).height(keyH)
                                .clickable(onClick = press)
                                .clearAndSetSemantics { contentDescription = label; role = Role.Button; onClick { press(); true } }
                                .padding(2.dp)
                                .background(if (ch == '>') Tok.accent else Tok.surface, RoundedCornerShape(50)),
                            contentAlignment = Alignment.Center,
                        ) {
                            when (ch) {
                                '<' -> Icon(Lucide.Delete, null, tint = Tok.text, modifier = Modifier.size(Tok.icon))
                                '>' -> Icon(Lucide.Check, null, tint = Tok.onAccent, modifier = Modifier.size(Tok.icon))
                                else -> Text(ch.toString(), style = Tok.digit, color = Tok.text)
                            }
                        }
                    }
                }
            }
        }
        Toasts(vm)
    }
}

// ---------- ajustes ----------

@Composable
fun SettingsScreen(vm: MainVm) {
    val st by vm.client.state.collectAsState()
    val fps by vm.client.fps.collectAsState()
    val details by vm.client.details.collectAsState()
    var mode by remember { mutableStateOf(vm.prefs.mode) }
    var showDetails by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    RoundList {
        item { SectionTitle("Conexão") }
        ConnMode.entries.forEach { m ->
            item {
                WideChip(
                    when (m) {
                        ConnMode.BLUETOOTH -> Lucide.Bluetooth
                        ConnMode.WIFI -> Lucide.Wifi
                        ConnMode.REMOTE -> Lucide.Globe
                        ConnMode.AUTO -> Lucide.RefreshCw
                    },
                    m.label,
                    secondary = when (m) {
                        ConnMode.BLUETOOTH -> "Perto do celular"
                        ConnMode.WIFI -> "Mais rápido, na mesma rede"
                        ConnMode.REMOTE -> "Longe, pela internet"
                        ConnMode.AUTO -> "Escolhe o melhor caminho"
                    },
                    selected = mode == m,
                ) { mode = m; vm.setMode(m); vm.go(Screen.REMOTE) }
            }
        }
        item { SectionTitle("Qualidade da imagem") }
        Quality.entries.forEach { q -> item { WideChip(null, q.label, selected = vm.quality == q) { vm.chooseQuality(q) } } }
        item { SectionTitle("Ajuda") }
        item { WideChip(Lucide.Lightbulb, "Rever dicas") { vm.showTips(true); vm.go(Screen.REMOTE) } }
        item { WideChip(Lucide.RefreshCw, "Reconectar") { vm.client.connect(); vm.go(Screen.REMOTE) } }
        item {
            val text = buildString {
                append(st.transport?.let { "Via $it, %.0f quadros/s".format(fps) } ?: "Sem conexão")
                if (details.isNotBlank()) append("\nÚltima falha:\n").append(details)
                append("\nVersão ").append(BuildConfig.VERSION_NAME)
            }
            if (showDetails) Text(text, style = Tok.label, color = Tok.muted, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = Tok.gap))
            else WideChip(null, "Detalhes") { showDetails = true }
        }
        if (st.reason != Cause.FORGOTTEN) {
            item { SectionTitle("Segurança") }
            if (!asking) item { WideChip(Lucide.Unplug, "Desconectar", secondary = "Tira o acesso ao celular", danger = true) { asking = true } }
            else {
                item {
                    Text(
                        "Este relógio deixa de ver e controlar o celular. Para voltar, será preciso permitir no celular.",
                        style = Tok.label, color = Tok.muted, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = Tok.gap),
                    )
                }
                item { WideChip(Lucide.Unplug, "Sim, desconectar", danger = true) { vm.client.forget(); vm.go(Screen.REMOTE) } }
                item { WideChip(Lucide.X, "Cancelar") { asking = false } }
            }
        }
    }
}
