package com.gusdslara.wearphone

import android.app.Application
import android.app.RemoteInput
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.speech.RecognizerIntent
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.SwipeToDismissBox
import androidx.wear.input.RemoteInputIntentHelper
import com.gusdslara.wearphone.core.Bounds
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** [parent] é para onde o Voltar e o deslize para a direita levam. */
enum class Screen(val parent: Screen?) {
    REMOTE(null), MENU(REMOTE), PIN(REMOTE), WRITE(REMOTE), SETTINGS(MENU), APPS(MENU)
}

class MainVm(app: Application) : AndroidViewModel(app) {
    val prefs = WearPrefs(app)
    val client = RemoteClient(app, viewModelScope).also { it.mode = prefs.mode }
    val text = TextModel(client, viewModelScope)

    var screen by mutableStateOf(Screen.REMOTE)
        private set
    var view by mutableStateOf(prefs.view)
    /** Última altura vista com zoom: é para lá que Preencher volta. */
    var lastCv = 0.5f
    var dragMoves by mutableStateOf(prefs.dragMoves)
        private set
    var quality by mutableStateOf(prefs.quality)
        private set
    var tips by mutableStateOf(!prefs.tipsSeen)
        private set
    var unlocking by mutableStateOf(false)
        private set
    private var unlockJob: Job? = null

    /** Tela do relógio em pixels, informada pela tela remota. */
    var size = 0f to 0f
    var round = true

    init {
        viewModelScope.launch { client.toasts.collect { unlocking = false } }
        viewModelScope.launch { client.frame.collect { if (it?.locked == false) unlocking = false } }
    }

    fun geo(v: View = view): Geo {
        val f = client.frame.value
        val i = client.info.value
        return Geo(size.first.coerceAtLeast(1f), size.second.coerceAtLeast(1f), f?.screenW ?: i?.screenW ?: 1080, f?.screenH ?: i?.screenH ?: 2340, v, round)
    }

    fun go(to: Screen) {
        if (screen == Screen.WRITE && to != Screen.WRITE) text.close()
        if (to == Screen.WRITE && screen != Screen.WRITE) text.open()
        screen = to
        // Escrevendo, ninguém vê a imagem: para de pedir quadros.
        client.paused = to == Screen.WRITE
    }

    fun back() { screen.parent?.let { go(it) } }

    /** Zoom por botão ou menu, sem depender de pinça nem de bezel. */
    fun zoomed(inward: Boolean): View {
        val g = geo()
        return ZoomRules.step(g, g.zoom * if (inward) 1.4f else 1 / 1.4f)
    }

    fun filled(): View = geo().fill(lastCv)

    /** Concluir a escrita: volta em Preencher, com o campo no centro, perto do botão enviar do app. */
    fun finishWriting() {
        val b = client.field.value.takeIf { it.focused }?.bounds ?: Bounds.NONE
        if (b != Bounds.NONE) view = geo().fill(b.centerY)
        go(Screen.REMOTE)
    }

    fun unlock(pin: String) {
        client.pin(pin, submit = true)
        go(Screen.REMOTE)
        unlocking = true
        unlockJob?.cancel()
        unlockJob = viewModelScope.launch { delay(12_000); unlocking = false }
    }

    fun launchApp(pkg: String) {
        client.launchApp(pkg)
        prefs.recentApps = listOf(pkg) + (prefs.recentApps - pkg)
        go(Screen.REMOTE)
    }

    fun setMode(m: ConnMode) { prefs.mode = m; client.connect(m) }
    fun chooseQuality(q: Quality) { prefs.quality = q; quality = q }
    fun chooseDrag(moves: Boolean) { prefs.dragMoves = moves; dragMoves = moves }
    fun showTips(on: Boolean) { prefs.tipsSeen = !on; tips = on }

    override fun onCleared() { client.disconnect() }
}

class MainActivity : ComponentActivity() {
    private val vm: MainVm by viewModels()
    private var lastTouch = 0L
    private var leaving: Job? = null
    /** Teclado ou voz por cima: a conexão espera um pouco em vez de cair. */
    private var awaitingInput = false

    private val textInput = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val text = r.data?.let { RemoteInput.getResultsFromIntent(it) }?.getCharSequence(KEY_TEXT)?.toString()
        if (text != null) vm.text.spoken(text)
    }

    private val voiceInput = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { vm.text.spoken(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        KeyboardActivity.model = vm.text
        vm.round = resources.configuration.isScreenRound
        if (BuildConfig.DEBUG) {
            intent.getStringExtra("endpoint")?.let { vm.prefs.debugEndpoint = it; vm.prefs.mode = ConnMode.WIFI }
            vm.client.debugEndpoint = vm.prefs.debugEndpoint
        }
        setContent {
            MaterialTheme(colors = WearPhoneColors) {
                BackHandler(enabled = vm.screen != Screen.REMOTE) { vm.back() }
                key(vm.screen) {
                    if (vm.screen == Screen.REMOTE) RemoteScreen(vm)
                    else SwipeToDismissBox(onDismissed = { vm.back() }, backgroundScrimColor = Tok.bg, contentScrimColor = Tok.bg) { behind ->
                        Box(Modifier.fillMaxSize().background(Tok.bg)) {
                            if (!behind) when (vm.screen) {
                                Screen.MENU -> MenuScreen(vm)
                                Screen.PIN -> PinScreen(vm)
                                Screen.WRITE -> WriteScreen(vm, onDictate = ::dictate, onKeyboard = ::openKeyboard)
                                Screen.SETTINGS -> SettingsScreen(vm)
                                Screen.APPS -> AppsScreen(vm)
                                Screen.REMOTE -> Unit
                            }
                        }
                    }
                }
            }
        }
        lifecycleScope.launch { while (isActive) { keepScreenOn(); delay(5000) } }
    }

    /** Fala direto, sem passar pelo seletor. Sem reconhecedor no relógio, cai no seletor do sistema. */
    private fun dictate() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Fale o texto")
        awaitingInput = true
        vm.text.beginTyping()
        try {
            voiceInput.launch(intent)
        } catch (_: ActivityNotFoundException) {
            systemInput()
        }
    }

    /** Teclado no nosso campo, já com o texto atual. Um celular antigo não manda o texto: usa o seletor do sistema. */
    private fun openKeyboard() {
        val ime = (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).enabledInputMethodList.isNotEmpty()
        if (!ime || vm.text.ui.mode == TextMode.LEGACY) return systemInput()
        awaitingInput = true
        startActivity(Intent(this, KeyboardActivity::class.java))
    }

    private fun systemInput() {
        val intent = RemoteInputIntentHelper.createActionRemoteInputIntent()
        RemoteInputIntentHelper.putRemoteInputsExtra(
            intent, listOf(RemoteInput.Builder(KEY_TEXT).setLabel("Texto para o celular").build()),
        )
        awaitingInput = true
        vm.text.beginTyping()
        try {
            textInput.launch(intent)
        } catch (_: ActivityNotFoundException) {
            awaitingInput = false
            vm.client.toasts.tryEmit("Este relógio não tem teclado nem voz instalados")
        }
    }

    override fun onStart() {
        super.onStart()
        leaving?.cancel()
        lastTouch = SystemClock.uptimeMillis()
        awaitingInput = false
        val st = vm.client.state.value.status
        if (st == Status.CONNECTED || st == Status.RECONNECTING) {
            vm.client.paused = vm.screen == Screen.WRITE
        } else vm.client.connect(vm.prefs.mode)
    }

    override fun onStop() {
        // Economiza bateria: desconecta (e libera o Wi‑Fi) quando o app sai da tela. Durante teclado ou voz, pausa os
        // quadros e espera; se a pessoa for para o mostrador em vez de voltar, o prazo encerra a conexão.
        if (awaitingInput) {
            vm.client.paused = true
            leaving = lifecycleScope.launch { delay(INPUT_LIMIT); vm.client.disconnect() }
        } else vm.client.disconnect()
        super.onStop()
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        val idle = SystemClock.uptimeMillis() - lastTouch
        lastTouch = SystemClock.uptimeMillis()
        if (idle > 5000) keepScreenOn()
    }

    /** Tela sempre acesa só com o celular conectado e alguém usando. */
    private fun keepScreenOn() {
        val on = vm.client.state.value.status == Status.CONNECTED && SystemClock.uptimeMillis() - lastTouch < IDLE_LIMIT
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    companion object {
        private const val KEY_TEXT = "wearphone_text"
        private const val INPUT_LIMIT = 2 * 60_000L
        private const val IDLE_LIMIT = 3 * 60_000L
    }
}
