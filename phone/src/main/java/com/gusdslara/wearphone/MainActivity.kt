package com.gusdslara.wearphone

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.Accessibility
import com.composables.icons.lucide.Bluetooth
import com.composables.icons.lucide.Globe
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Sun
import com.composables.icons.lucide.Watch
import com.composables.icons.lucide.Wifi
import com.composables.icons.lucide.Zap
import com.google.android.gms.wearable.Wearable
import com.gusdslara.wearphone.core.WearPhone
import kotlinx.coroutines.delay
import kotlinx.coroutines.tasks.await

private object Tok {
    val bg = Color(0xFF0E1012)
    val surface = Color(0xFF171A1D)
    val line = Color(0xFF262A2F)
    val text = Color(0xFFECEFF1)
    val muted = Color(0xFF9AA3AB)
    val accent = Color(0xFF3DDC97)
    val warn = Color(0xFFFFB74D)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Tok.accent, onPrimary = Color(0xFF00281A),
                    background = Tok.bg, surface = Tok.surface, onSurface = Tok.text,
                ),
            ) { Setup() }
        }
    }

    @Composable
    private fun Setup() {
        val serviceOn by PhoneState.serviceOn.collectAsState()
        val sessions by PhoneState.sessions.collectAsState()
        val lan by PhoneState.lanAddress.collectAsState()
        val relayStatus by PhoneState.relayStatus.collectAsState()
        val fluid by PhoneState.fluid.collectAsState()
        var watches by remember { mutableStateOf<List<String>?>(null) }
        val prefs = remember { PhonePrefs(this) }
        var wifi by remember { mutableStateOf(prefs.wifiEnabled) }
        var relayEnabled by remember { mutableStateOf(prefs.relayEnabled) }
        var relayUrl by remember { mutableStateOf(prefs.relayUrl) }
        var relayToken by remember { mutableStateOf(prefs.relayToken) }
        var keepAwake by remember { mutableStateOf(prefs.keepAwake) }

        LaunchedEffect(Unit) {
            while (true) {
                watches = runCatching {
                    Wearable.getNodeClient(this@MainActivity).connectedNodes.await().map { it.displayName }
                }.getOrDefault(emptyList())
                PhoneState.serviceOn.value = WearPhoneService.instance != null
                delay(3000)
            }
        }

        Column(
            Modifier
                .fillMaxSize()
                .background(Tok.bg)
                .systemBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("WearPhone", color = Tok.text, fontSize = 34.sp, fontWeight = FontWeight.Bold)
            Text(
                "Veja e controle este celular pelo Galaxy Watch. Configure uma vez; depois é só abrir o app no relógio.",
                color = Tok.muted, fontSize = 15.sp,
            )
            Spacer(Modifier.height(8.dp))

            Step(
                icon = Lucide.Accessibility, title = "1. Serviço de controle",
                ok = serviceOn,
                body = if (serviceOn) "Ativo. O relógio pode ver a tela, tocar e desbloquear."
                else "Ative \"WearPhone\" em Acessibilidade › Apps instalados. Se aparecer \"Configuração restrita\", toque em Info do app › ⋮ › Permitir configurações restritas.",
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) {
                        Text(if (serviceOn) "Abrir ajustes" else "Ativar")
                    }
                    if (!serviceOn) OutlinedButton(onClick = {
                        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                    }) { Text("Info do app") }
                }
            }

            val w = watches
            Step(
                icon = Lucide.Watch, title = "2. Relógio",
                ok = !w.isNullOrEmpty(),
                body = when {
                    w == null -> "Procurando…"
                    w.isEmpty() -> "Nenhum relógio conectado. Verifique o app Galaxy Wearable e instale o WearPhone no relógio."
                    else -> "Conectado: ${w.joinToString()}" +
                        if (sessions.isNotEmpty()) "\nControlando agora via ${sessions.distinct().joinToString()}" else ""
                },
            )

            Step(
                icon = if (wifi) Lucide.Wifi else Lucide.Bluetooth, title = "3. Wi‑Fi LAN (opcional)",
                ok = wifi && lan != null,
                body = if (!wifi) "Desligado. O relógio não usa a rede local."
                else lan?.let { "Pronto em $it. Mais rápido que Bluetooth; o relógio recebe a chave sozinho, criptografado." }
                    ?: "Conecte o celular a uma rede Wi‑Fi.",
                trailing = {
                    Switch(
                        checked = wifi,
                        onCheckedChange = { wifi = it; prefs.wifiEnabled = it; WearPhoneService.instance?.setWifiEnabled(it) },
                        colors = SwitchDefaults.colors(checkedTrackColor = Tok.accent),
                    )
                },
            )

            Step(
                icon = Lucide.Globe, title = "4. Acesso remoto (fora do Wi‑Fi)",
                ok = relayEnabled && relayStatus == "Conectado ao relay",
                body = buildString {
                    if (!relayEnabled) {
                        append("Desligado. O relógio só conecta por Bluetooth ou na mesma rede Wi‑Fi.")
                    } else {
                        append("Permite controlar o celular pela internet via WebSocket com criptografia ponta a ponta (E2EE). Use o relay padrão ou sua própria VPS, IP público ou domínio.")
                        relayStatus?.let { append("\nStatus: ").append(it) }
                    }
                },
                trailing = {
                    Switch(
                        checked = relayEnabled,
                        onCheckedChange = {
                            relayEnabled = it
                            prefs.relayEnabled = it
                            WearPhoneService.instance?.updateRelayConfig(it, relayUrl, relayToken)
                        },
                        colors = SwitchDefaults.colors(checkedTrackColor = Tok.accent),
                    )
                },
            ) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = relayUrl,
                        onValueChange = { relayUrl = it },
                        label = { Text("URL do relay") },
                        placeholder = { Text(WearPhone.DEFAULT_RELAY_URL) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = relayToken,
                        onValueChange = { relayToken = it },
                        label = { Text("Token do relay (opcional)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            val cleanUrl = relayUrl.trim().ifEmpty { WearPhone.DEFAULT_RELAY_URL }
                            val cleanToken = relayToken.trim()
                            relayUrl = cleanUrl
                            relayToken = cleanToken
                            prefs.relayEnabled = relayEnabled
                            prefs.relayUrl = cleanUrl
                            prefs.relayToken = cleanToken
                            WearPhoneService.instance?.updateRelayConfig(relayEnabled, cleanUrl, cleanToken)
                        }) { Text("Salvar") }
                        OutlinedButton(onClick = {
                            relayUrl = WearPhone.DEFAULT_RELAY_URL
                            relayToken = ""
                            prefs.relayUrl = WearPhone.DEFAULT_RELAY_URL
                            prefs.relayToken = ""
                            WearPhoneService.instance?.updateRelayConfig(relayEnabled, WearPhone.DEFAULT_RELAY_URL, "")
                        }) { Text("Usar padrão") }
                    }
                }
            }

            Step(
                icon = Lucide.Zap, title = "5. Modo fluido (opcional)",
                ok = fluid,
                body = if (fluid) "Ligado: imagem mais suave (~10 qps). Desliga sozinho ao bloquear o celular."
                else "Padrão: ~3 quadros/s, sem pedir nada. O modo fluido pede permissão de gravação de tela a cada uso.",
            ) {
                if (fluid) OutlinedButton(onClick = { stopService(Intent(this@MainActivity, ProjectionService::class.java)) }) { Text("Desligar") }
                else OutlinedButton(
                    enabled = serviceOn,
                    onClick = { startActivity(Intent(this@MainActivity, ProjectionActivity::class.java)) },
                ) { Text("Ligar agora") }
            }

            Step(
                icon = Lucide.Sun, title = "Manter tela acesa",
                ok = keepAwake, neutral = true,
                body = "Enquanto o relógio estiver mostrando a tela, o celular não apaga sozinho.",
                trailing = {
                    Switch(
                        checked = keepAwake,
                        onCheckedChange = { keepAwake = it; prefs.keepAwake = it; if (!it) WearPhoneService.instance?.control?.releaseAwake() },
                        colors = SwitchDefaults.colors(checkedTrackColor = Tok.accent),
                    )
                },
            )
        }
    }

    @Composable
    private fun Step(
        icon: ImageVector,
        title: String,
        ok: Boolean,
        body: String,
        neutral: Boolean = false,
        trailing: (@Composable () -> Unit)? = null,
        actions: (@Composable () -> Unit)? = null,
    ) {
        Surface(color = Tok.surface, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(40.dp)
                            .background(if (ok && !neutral) Tok.accent.copy(alpha = 0.15f) else Tok.line, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(icon, null, tint = if (ok) Tok.accent else Tok.muted, modifier = Modifier.size(20.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(title, color = Tok.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        if (!neutral) Text(
                            if (ok) "OK" else "Pendente",
                            color = if (ok) Tok.accent else Tok.warn, fontSize = 13.sp,
                        )
                    }
                    trailing?.invoke()
                }
                Text(body, color = Tok.muted, fontSize = 14.sp, lineHeight = 20.sp)
                actions?.let { Box(Modifier.fillMaxWidth()) { it() } }
            }
        }
    }
}
