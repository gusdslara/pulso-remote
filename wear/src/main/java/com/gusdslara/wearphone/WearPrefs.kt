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
