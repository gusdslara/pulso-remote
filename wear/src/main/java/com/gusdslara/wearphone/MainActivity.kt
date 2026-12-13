package com.gusdslara.wearphone

import android.app.Application
import android.app.RemoteInput
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.input.RemoteInputIntentHelper

enum class Screen { REMOTE, MENU, PIN, SETTINGS, APPS }

/** Estado de zoom/posição (normalizado na tela do celular). */
class ViewState {
    var zoom by mutableFloatStateOf(1f)
    var cu by mutableFloatStateOf(0.5f)
    var cv by mutableFloatStateOf(0.5f)
    fun fit() { zoom = 1f; cu = 0.5f; cv = 0.5f }
}

class MainVm(app: Application) : AndroidViewModel(app) {
    val prefs = WearPrefs(app)
    val client = RemoteClient(app, viewModelScope).also { it.mode = prefs.mode }
    val view = ViewState()
    var screen by mutableStateOf(Screen.REMOTE)
    var moveMode by mutableStateOf(false)
    var quality by mutableStateOf(prefs.quality)

    fun setMode(m: ConnMode) { prefs.mode = m; client.connect(m) }
    fun chooseQuality(q: Quality) { prefs.quality = q; quality = q }

    override fun onCleared() { client.disconnect() }
}

class MainActivity : ComponentActivity() {
    private val vm: MainVm by viewModels()

    private val textInput = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val data = r.data ?: return@registerForActivityResult
        val text = RemoteInput.getResultsFromIntent(data)?.getCharSequence(KEY_TEXT)?.toString()
        if (!text.isNullOrEmpty()) vm.client.text(text)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (BuildConfig.DEBUG) {
            intent.getStringExtra("endpoint")?.let { vm.prefs.debugEndpoint = it; vm.prefs.mode = ConnMode.WIFI }
            vm.client.debugEndpoint = vm.prefs.debugEndpoint
        }
        setContent {
            MaterialTheme(colors = WearPhoneColors) {
                BackHandler(enabled = vm.screen != Screen.REMOTE) {
                    vm.screen = if (vm.screen == Screen.APPS) Screen.MENU else Screen.REMOTE
                }
                when (vm.screen) {
                    Screen.REMOTE -> RemoteScreen(vm)
                    Screen.MENU -> MenuScreen(vm, onText = ::askText)
                    Screen.PIN -> PinScreen(vm)
                    Screen.SETTINGS -> SettingsScreen(vm)
                    Screen.APPS -> AppsScreen(vm)
                }
            }
        }
    }

    private fun askText() {
        val intent: Intent = RemoteInputIntentHelper.createActionRemoteInputIntent()
        RemoteInputIntentHelper.putRemoteInputsExtra(
            intent, listOf(RemoteInput.Builder(KEY_TEXT).setLabel("Digite para o celular").build()),
        )
        RemoteInputIntentHelper.putTitleExtra(intent, "Texto")
        keepConnected = true
        textInput.launch(intent)
    }

    private var keepConnected = false

    override fun onStart() {
        super.onStart()
        if (keepConnected && vm.client.state.value.status == Status.CONNECTED) {
            keepConnected = false
        } else {
            keepConnected = false
            vm.client.connect(vm.prefs.mode)
        }
    }

    override fun onStop() {
        // Economiza bateria: desconecta (e libera o Wi‑Fi) quando o app sai da tela.
        if (!keepConnected) vm.client.disconnect()
        super.onStop()
    }

    companion object { private const val KEY_TEXT = "wearphone_text" }
}
