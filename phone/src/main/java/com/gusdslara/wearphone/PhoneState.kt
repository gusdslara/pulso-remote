package com.gusdslara.wearphone

import android.content.Context
import android.util.Base64
import com.gusdslara.wearphone.core.Handshake
import com.gusdslara.wearphone.core.WearPhone
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Estado observável pela tela de configuração do celular. */
object PhoneState {
    val serviceOn = MutableStateFlow(false)
    val sessions = MutableStateFlow<List<String>>(emptyList())
    val lanAddress = MutableStateFlow<String?>(null)
    val relayStatus = MutableStateFlow<String?>(null)
    val fluid = MutableStateFlow(false)
    val revoked = MutableStateFlow(false)

    fun addSession(label: String) = sessions.update { it + label }
    fun removeSession(label: String) = sessions.update { list ->
        val i = list.indexOf(label)
        if (i < 0) list else list.toMutableList().also { it.removeAt(i) }
    }
}

class PhonePrefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("wearphone", Context.MODE_PRIVATE)

    var wifiEnabled: Boolean
        get() = sp.getBoolean("wifi", true)
        set(v) = sp.edit().putBoolean("wifi", v).apply()

    var keepAwake: Boolean
        get() = sp.getBoolean("keepAwake", true)
        set(v) = sp.edit().putBoolean("keepAwake", v).apply()

    var relayEnabled: Boolean
        get() = sp.getBoolean("relayEnabled", true)
        set(v) = sp.edit().putBoolean("relayEnabled", v).apply()

    var relayUrl: String
        get() = sp.getString("relayUrl", WearPhone.DEFAULT_RELAY_URL) ?: WearPhone.DEFAULT_RELAY_URL
        set(v) = sp.edit().putString("relayUrl", v).apply()

    var relayToken: String
        get() = sp.getString("relayToken", "") ?: ""
        set(v) = sp.edit().putString("relayToken", v).apply()

    /** Segredo de 256 bits usado para autenticar/criptografar o Wi‑Fi e o relay E2EE. */
    val secret: ByteArray
        get() {
            sp.getString("secret", null)?.let { return Base64.decode(it, Base64.NO_WRAP) }
            val s = Handshake.newSecret()
            sp.edit().putString("secret", Base64.encodeToString(s, Base64.NO_WRAP)).apply()
            return s
        }

    /** Relógio desconectado pela pessoa: nada conecta até ela permitir de novo neste celular. */
    val revoked get() = sp.getBoolean("revoked", false)

    /** A chave antiga some junto com a permissão, numa gravação só. */
    fun revoke() { sp.edit().putBoolean("revoked", true).remove("secret").commit() }

    fun allow() { sp.edit().putBoolean("revoked", false).commit() }
}
