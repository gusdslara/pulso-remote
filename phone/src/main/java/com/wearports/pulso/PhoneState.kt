package com.wearports.pulso

import android.content.Context
import android.util.Base64
import com.wearports.pulso.core.Handshake
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Estado observável pela tela de configuração do celular. */
object PhoneState {
    val serviceOn = MutableStateFlow(false)
    val sessions = MutableStateFlow<List<String>>(emptyList())
    val lanAddress = MutableStateFlow<String?>(null)
    val fluid = MutableStateFlow(false)

    fun addSession(label: String) = sessions.update { it + label }
    fun removeSession(label: String) = sessions.update { list ->
        val i = list.indexOf(label)
        if (i < 0) list else list.toMutableList().also { it.removeAt(i) }
    }
}

class PhonePrefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("pulso", Context.MODE_PRIVATE)

    var wifiEnabled: Boolean
        get() = sp.getBoolean("wifi", true)
        set(v) = sp.edit().putBoolean("wifi", v).apply()

    var keepAwake: Boolean
        get() = sp.getBoolean("keepAwake", true)
        set(v) = sp.edit().putBoolean("keepAwake", v).apply()

    /** Segredo de 256 bits usado para autenticar/criptografar o Wi‑Fi. */
    val secret: ByteArray
        get() {
            sp.getString("secret", null)?.let { return Base64.decode(it, Base64.NO_WRAP) }
            val s = Handshake.newSecret()
            sp.edit().putString("secret", Base64.encodeToString(s, Base64.NO_WRAP)).apply()
            return s
        }

    fun resetSecret() = sp.edit().remove("secret").apply()
}
