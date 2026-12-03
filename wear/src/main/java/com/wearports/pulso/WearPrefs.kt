package com.wearports.pulso

import android.content.Context

class WearPrefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("pulso", Context.MODE_PRIVATE)

    var mode: ConnMode
        get() = runCatching { ConnMode.valueOf(sp.getString("mode", null)!!) }.getOrDefault(ConnMode.BLUETOOTH)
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
}
