package com.gusdslara.wearphone

import java.io.IOException

enum class Status { IDLE, CONNECTING, CONNECTED, RECONNECTING, ERROR }

/** Motivos de falha, do mais útil para quem usa ao menos útil. A ordem decide qual aparece. */
enum class Cause(val text: String) {
    FORGOTTEN("Você desconectou este relógio do celular."),
    REVOKED("Relógio desconectado. No celular, toque em Permitir de novo."),
    SERVICE_OFF("Ative o Wear Remote Phone em Acessibilidade no celular."),
    UNPAIRED("Abra o Wear Remote Phone perto do celular uma vez para parear."),
    NOT_FOUND("Não achei o celular. Aproxime o relógio ou ligue o Bluetooth."),
    REMOTE_OFF("O acesso remoto está desligado no celular."),
    NETWORK("Sem conexão. Confira a rede do relógio."),
}

/** [detail] é técnico: só aparece em Ajustes, Detalhes. */
class LinkException(val reason: Cause, val detail: String) : IOException(detail)

data class ConnState(
    val status: Status,
    val transport: String? = null,
    val message: String? = null,
    val reason: Cause? = null,
)

/** Motivos em que insistir sozinho não adianta: depende de a pessoa agir. */
fun needsPerson(reason: Cause) = reason == Cause.SERVICE_OFF || reason == Cause.FORGOTTEN || reason == Cause.REVOKED

fun mostUseful(reasons: List<Cause>): Cause = reasons.minByOrNull { it.ordinal } ?: Cause.NETWORK

/** O toque só vale quando a pessoa está vendo a tela de verdade, com imagem recebida nesta conexão. */
fun acceptsTouch(status: Status, frame: ViewFrame?): Boolean =
    status == Status.CONNECTED && frame != null && frame.screenOn && !frame.blocked && frame.image != null && !frame.stale

/** O que mostrar quando chega [got]. [wantsFull]: a pessoa está vendo a tela inteira, sem zoom. */
fun mergeFrame(prev: ViewFrame?, got: ViewFrame, wantsFull: Boolean): ViewFrame {
    if (prev == null) return got
    // Sem imagem (tela apagada, app protegido) ou só o fundo do zoom: fica o detalhe anterior, com o estado novo.
    val background = got.isFull && !wantsFull && prev.image != null && !prev.stale
    return if (got.image == null || background) prev.withFlags(got.screenOn, got.fluid, got.locked, got.blocked, got.screenW, got.screenH) else got
}
