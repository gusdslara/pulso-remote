package com.gusdslara.wearphone

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.CircularProgressIndicator
import androidx.wear.compose.material.Colors
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.ListHeader
import androidx.wear.compose.material.RadioButton
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.ToggleChip
import androidx.wear.compose.material.ToggleChipDefaults
import com.composables.icons.lucide.AppWindow
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Bell
import com.composables.icons.lucide.Bluetooth
import com.composables.icons.lucide.Camera
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.CornerDownLeft
import com.composables.icons.lucide.Delete
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.House
import com.composables.icons.lucide.Keyboard
import com.composables.icons.lucide.Layers
import com.composables.icons.lucide.Lock
import com.composables.icons.lucide.LockOpen
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Maximize
import com.composables.icons.lucide.Power
import com.composables.icons.lucide.RefreshCw
import com.composables.icons.lucide.Settings
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.Sun
import com.composables.icons.lucide.Volume1
import com.composables.icons.lucide.Volume2
import com.composables.icons.lucide.Wifi
import com.composables.icons.lucide.Zap
import com.composables.icons.lucide.ZoomIn
import com.gusdslara.wearphone.core.Act

object Tok {
    val bg = Color(0xFF000000)
    val surface = Color(0xFF1B1F23)
    val surfaceHi = Color(0xFF262B30)
    val phoneFrame = Color(0xFF15181B)
    val scrim = Color(0xCC0B0D0F)
    val text = Color(0xFFECEFF1)
    val muted = Color(0xFF9AA3AB)
    val accent = Color(0xFF3DDC97)
    val onAccent = Color(0xFF00281A)
    val danger = Color(0xFFFF8A80)
}

val WearPhoneColors = Colors(
    primary = Tok.accent, onPrimary = Tok.onAccent,
    secondary = Tok.accent, onSecondary = Tok.onAccent,
    background = Tok.bg, onBackground = Tok.text,
    surface = Tok.surface, onSurface = Tok.text, onSurfaceVariant = Tok.muted,
    error = Tok.danger,
)

/** Botão redondo pequeno (48dp de área de toque). */
@Composable
fun RoundIcon(icon: ImageVector, label: String, active: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(if (active) Tok.accent else Tok.scrim)
            .clickable(onClick = onClick)
            .semantics { contentDescription = label; role = Role.Button },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = if (active) Tok.onAccent else Tok.text, modifier = Modifier.size(18.dp))
    }
}

/** Botão de ação com rótulo (grade do menu e overlays). */
@Composable
fun BigAction(icon: ImageVector, label: String, tint: Color = Tok.text, size: Int = 50, onClick: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(size.dp)
                .clip(CircleShape)
                .background(Tok.surfaceHi)
                .clickable { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onClick() }
                .semantics { contentDescription = label; role = Role.Button },
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, tint = tint, modifier = Modifier.size((size * 0.44f).dp)) }
        Text(label, fontSize = 10.sp, color = Tok.muted, modifier = Modifier.padding(top = 2.dp), maxLines = 1)
    }
}

private class Item(val icon: ImageVector, val label: String, val tint: Color = Tok.text, val run: () -> Unit)

@Composable
fun MenuScreen(vm: MainVm, onText: () -> Unit) {
    val c = vm.client
    val frame by c.frame.collectAsState()
    fun act(a: Int) { c.action(a); vm.screen = Screen.REMOTE }
    val fluid = frame?.fluid == true
    val groups = listOf(
        "Navegar" to listOf(
            Item(Lucide.AppWindow, "Apps", Tok.accent) { vm.client.listApps(); vm.screen = Screen.APPS },
            Item(Lucide.ArrowLeft, "Voltar") { act(Act.BACK) },
            Item(Lucide.House, "Início") { act(Act.HOME) },
            Item(Lucide.Layers, "Recentes") { act(Act.RECENTS) },
            Item(Lucide.Bell, "Notific.") { act(Act.NOTIFICATIONS) },
            Item(Lucide.SlidersHorizontal, "Atalhos") { act(Act.QUICK_SETTINGS) },
            Item(Lucide.Keyboard, "Digitar") { vm.screen = Screen.REMOTE; onText() },
        ),
        "Tela" to listOf(
            Item(Lucide.LockOpen, "PIN", Tok.accent) { vm.screen = Screen.PIN },
            Item(Lucide.Sun, "Acordar") { act(Act.WAKE) },
            Item(Lucide.Lock, "Bloquear") { act(Act.LOCK) },
            Item(Lucide.Maximize, "Ver tudo") { vm.view.fit(); vm.screen = Screen.REMOTE },
            Item(Lucide.ZoomIn, "Zoom 3×") { vm.view.zoom = 3f; vm.screen = Screen.REMOTE },
            Item(Lucide.Zap, if (fluid) "Fluido off" else "Fluido", if (fluid) Tok.accent else Tok.text) {
                act(if (fluid) Act.FLUID_OFF else Act.FLUID_ON)
            },
        ),
        "Mais" to listOf(
            Item(Lucide.Volume1, "Vol −") { c.action(Act.VOL_DOWN) },
            Item(Lucide.Volume2, "Vol +") { c.action(Act.VOL_UP) },
            Item(Lucide.CornerDownLeft, "Enter") { act(Act.ENTER) },
            Item(Lucide.Camera, "Print") { act(Act.SCREENSHOT) },
            Item(Lucide.Power, "Energia") { act(Act.POWER_DIALOG) },
            Item(Lucide.Settings, "Ajustes") { vm.screen = Screen.SETTINGS },
        ),
    )
    val state = rememberScalingLazyListState()
    ScalingLazyColumn(Modifier.fillMaxSize().background(Tok.bg), state = state) {
        groups.forEach { (title, items) ->
            item { ListHeader { Text(title, color = Tok.muted, fontSize = 12.sp) } }
            items.chunked(3).forEach { row ->
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { BigAction(it.icon, it.label, it.tint, onClick = it.run) }
                    }
                }
            }
        }
    }
}

@Composable
fun AppsScreen(vm: MainVm) {
    val apps by vm.client.apps.collectAsState()
    if (apps.isEmpty()) {
        Column(
            Modifier.fillMaxSize().background(Tok.bg).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            CircularProgressIndicator(indicatorColor = Tok.accent, modifier = Modifier.size(32.dp))
            Box(Modifier.height(10.dp))
            Text("Carregando apps…", color = Tok.muted, fontSize = 13.sp, textAlign = TextAlign.Center)
        }
        return
    }
    ScalingLazyColumn(Modifier.fillMaxSize().background(Tok.bg), state = rememberScalingLazyListState()) {
        item { ListHeader { Text("Abrir app", color = Tok.muted) } }
        items(apps.size) { i ->
            val app = apps[i]
            Chip(
                label = { Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                onClick = {
                    vm.client.launchApp(app.pkg)
                    vm.screen = Screen.REMOTE
                },
                colors = ChipDefaults.secondaryChipColors(),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
fun PinScreen(vm: MainVm) {
    var digits by remember { mutableStateOf("") }
    val haptic = LocalHapticFeedback.current
    // Já acorda o celular e abre o teclado do PIN enquanto você digita aqui.
    LaunchedEffect(Unit) { vm.client.action(Act.SHOW_BOUNCER) }

    BoxWithConstraints(Modifier.fillMaxSize().background(Tok.bg), contentAlignment = Alignment.Center) {
        val side = with(LocalDensity.current) { minOf(constraints.maxWidth, constraints.maxHeight).toDp() }
        val keyW = side * 0.22f
        val keyH = side * 0.145f
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.height(side * 0.1f), verticalAlignment = Alignment.CenterVertically) {
                if (digits.isEmpty()) Text("PIN do celular", color = Tok.muted, fontSize = 12.sp)
                else repeat(digits.length.coerceAtMost(12)) {
                    Box(Modifier.padding(horizontal = 3.dp).size(8.dp).background(Tok.accent, CircleShape))
                }
            }
            val rows = listOf("123", "456", "789", "<0>")
            rows.forEach { r ->
                Row {
                    r.forEach { ch ->
                        val label = when (ch) { '<' -> "Apagar"; '>' -> "Confirmar"; else -> ch.toString() }
                        Box(
                            Modifier
                                .width(keyW).height(keyH)
                                .padding(2.dp)
                                .clip(RoundedCornerShape(50))
                                .background(if (ch == '>') Tok.accent else Tok.surface)
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    when (ch) {
                                        '<' -> digits = digits.dropLast(1)
                                        '>' -> if (digits.isNotEmpty()) {
                                            vm.client.pin(digits, submit = true)
                                            digits = ""
                                            vm.screen = Screen.REMOTE
                                        }
                                        else -> if (digits.length < 16) digits += ch
                                    }
                                }
                                .semantics { contentDescription = label; role = Role.Button },
                            contentAlignment = Alignment.Center,
                        ) {
                            when (ch) {
                                '<' -> Icon(Lucide.Delete, null, tint = Tok.text, modifier = Modifier.size(18.dp))
                                '>' -> Icon(Lucide.Check, null, tint = Tok.onAccent, modifier = Modifier.size(20.dp))
                                else -> Text(ch.toString(), fontSize = 20.sp, fontWeight = FontWeight.Medium, color = Tok.text)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(vm: MainVm) {
    val st by vm.client.state.collectAsState()
    var mode by remember { mutableStateOf(vm.prefs.mode) }
    ScalingLazyColumn(Modifier.fillMaxSize().background(Tok.bg), state = rememberScalingLazyListState()) {
        item { ListHeader { Text("Conexão", color = Tok.muted) } }
        ConnMode.entries.forEach { m ->
            item {
                ToggleChip(
                    checked = mode == m,
                    onCheckedChange = { mode = m; vm.setMode(m); vm.screen = Screen.REMOTE },
                    label = { Text(m.label) },
                    secondaryLabel = {
                        Text(
                            when (m) {
                                ConnMode.BLUETOOTH -> "Sempre funciona, ~3 qps"
                                ConnMode.WIFI -> "Mais rápido, mesma rede"
                                ConnMode.REMOTE -> "Fora do Wi‑Fi (relay E2EE)"
                                ConnMode.AUTO -> "LAN → BT → Remoto"
                            },
                            fontSize = 11.sp,
                        )
                    },
                    appIcon = {
                        Icon(
                            when (m) {
                                ConnMode.BLUETOOTH -> Lucide.Bluetooth
                                ConnMode.WIFI -> Lucide.Wifi
                                ConnMode.REMOTE -> Lucide.Globe
                                ConnMode.AUTO -> Lucide.RefreshCw
                            },
                            null, modifier = Modifier.size(18.dp),
                        )
                    },
                    toggleControl = { RadioButton(selected = mode == m) },
                    colors = ToggleChipDefaults.toggleChipColors(checkedEndBackgroundColor = Tok.accent.copy(alpha = 0.25f)),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        item { ListHeader { Text("Qualidade da imagem", color = Tok.muted) } }
        Quality.entries.forEach { q ->
            item {
                ToggleChip(
                    checked = vm.quality == q,
                    onCheckedChange = { vm.chooseQuality(q) },
                    label = { Text(q.label) },
                    toggleControl = { RadioButton(selected = vm.quality == q) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        item {
            Chip(
                label = { Text("Reconectar") },
                secondaryLabel = { Text(st.transport ?: st.message ?: "", maxLines = 1, fontSize = 11.sp) },
                icon = { Icon(Lucide.RefreshCw, null, modifier = Modifier.size(18.dp)) },
                onClick = { vm.client.connect(); vm.screen = Screen.REMOTE },
                colors = ChipDefaults.secondaryChipColors(),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item {
            Text(
                "Dicas: gire o bezel para zoom · arraste da borda esquerda = Voltar · arraste de baixo para cima = Ações · toque segurando = toque longo.",
                color = Tok.muted, fontSize = 11.sp, textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }
}
