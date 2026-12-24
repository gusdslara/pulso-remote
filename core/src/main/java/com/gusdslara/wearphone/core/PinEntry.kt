package com.gusdslara.wearphone.core

enum class PinResult { ALREADY_UNLOCKED, MISSING_KEY, TYPED, SUBMITTED, NO_ENTER }

/**
 * Digita o PIN no teclado da tela de bloqueio. PIN incompleto nunca é confirmado: gastaria uma tentativa.
 * [key] acha a tecla, [click] a aciona, [erase] apaga o último dígito e [enter] confirma.
 */
class PinEntry<K : Any>(
    private val key: (Char) -> K?,
    private val click: (K) -> Boolean,
    private val erase: () -> Unit,
    private val enter: () -> Boolean,
) {
    fun type(locked: Boolean, pin: String, submit: Boolean): PinResult {
        if (!locked) return PinResult.ALREADY_UNLOCKED
        // Confere todas antes de tocar em alguma.
        if (pin.isEmpty() || pin.toSet().any { key(it) == null }) return PinResult.MISSING_KEY
        var typed = 0
        for (d in pin) {
            val k = key(d)
            if (k == null || !click(k)) {
                repeat(typed) { erase() }
                return PinResult.MISSING_KEY
            }
            typed++
        }
        if (!submit) return PinResult.TYPED
        return if (enter()) PinResult.SUBMITTED else PinResult.NO_ENTER
    }
}
