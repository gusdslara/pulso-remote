package com.gusdslara.wearphone.core

/** Ritmo da captura: rápido enquanto a tela muda, 1 por segundo depois de [still] capturas iguais. */
class CapturePacer(private val fastMs: Long, private val slowMs: Long = 1000, private val still: Int = 10) {
    private var same = 0
    val slow get() = same >= still

    /** Intervalo até a próxima captura, contado do início da anterior. */
    fun after(unchanged: Boolean): Long {
        same = if (unchanged) same + 1 else 0
        return if (slow) slowMs else fastMs
    }

    fun wake() { same = 0 }
}

/** Esperas entre tentativas de reconexão; null = desistir. */
class Backoff(private val steps: List<Long> = listOf(1000, 2000, 4000, 8000, 15000)) {
    private var i = 0
    fun next(): Long? = steps.getOrNull(i)?.also { i++ }
    fun reset() { i = 0 }
}
