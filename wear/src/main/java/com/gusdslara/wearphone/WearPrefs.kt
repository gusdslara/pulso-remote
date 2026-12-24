package com.gusdslara.wearphone

import android.content.Context
import android.util.Base64
import com.gusdslara.wearphone.core.WearPhone

class WearPrefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("wearphone", Context.MODE_PRIVATE)

    var mode: ConnMode
        get() = runCatching { ConnMode.valueOf(sp.getString("mode", null)!!) }.getOrDefault(ConnMode.AUTO)
        set(v) = sp.edit().putString("mode", v.name).apply()

    var quality: Quality
        get() = runCatching { Quality.valueOf(sp.getString("quality", null)!!) }.getOrDefault(Quality.MID)
        set(v) = sp.edit().putString("quality", v.name).apply()

    /** Endpoint manual (apenas builds de teste): host:porta + segredo em Base64. */
    var debugEndpoint: String?
        get() = sp.getString("debugEndpoint", null)
        set(v) = sp.edit().putString("debugEndpoint", v).apply()

    var tipsSeen: Boolean
        get() = sp.getBoolean("tips", false)
        set(v) = sp.edit().putBoolean("tips", v).apply()

    /** Modo de visualização da última vez. */
    var view: View
        get() {
            val mode = runCatching { ViewMode.valueOf(sp.getString("viewMode", null)!!) }.getOrDefault(ViewMode.FIT)
            return View(mode, sp.getFloat("viewZoom", 1f))
        }
        set(v) = sp.edit().putString("viewMode", v.mode.name).putFloat("viewZoom", v.zoom).apply()

    /** Com zoom, um dedo move a imagem (true) ou rola o celular (false). */
    var dragMoves: Boolean
        get() = sp.getBoolean("dragMoves", true)
        set(v) = sp.edit().putBoolean("dragMoves", v).apply()

    /** Apps abertos por aqui, do mais recente ao mais antigo. */
    var recentApps: List<String>
        get() = sp.getString("recentApps", "").orEmpty().split('\n').filter { it.isNotBlank() }
        set(v) = sp.edit().putString("recentApps", v.take(5).joinToString("\n")).apply()

    /** A pessoa desconectou por aqui: nada conecta até ela escolher Parear. */
    val forgotten get() = sp.getBoolean("forgotten", false)

    /** Apaga a chave e o acesso remoto guardados. */
    fun forget() {
        sp.edit().putBoolean("forgotten", true).remove("cachedSecret").remove("cachedRelayUrl").remove("cachedRelayToken")
            .remove("cachedRelayEnabled").commit()
    }

    fun pairAgain() { sp.edit().putBoolean("forgotten", false).commit() }

    var cachedSecret: ByteArray?
        get() = sp.getString("cachedSecret", null)?.let { runCatching { Base64.decode(it, Base64.NO_WRAP) }.getOrNull() }
        set(v) = sp.edit().apply {
            if (v == null) remove("cachedSecret")
            else putString("cachedSecret", Base64.encodeToString(v, Base64.NO_WRAP))
        }.apply()

    var cachedRelayEnabled: Boolean
        get() = sp.getBoolean("cachedRelayEnabled", true)
        set(v) = sp.edit().putBoolean("cachedRelayEnabled", v).apply()

    var cachedRelayUrl: String
        get() = sp.getString("cachedRelayUrl", WearPhone.DEFAULT_RELAY_URL) ?: WearPhone.DEFAULT_RELAY_URL
        set(v) = sp.edit().putString("cachedRelayUrl", v).apply()

    var cachedRelayToken: String
        get() = sp.getString("cachedRelayToken", "") ?: ""
        set(v) = sp.edit().putString("cachedRelayToken", v).apply()
}
