package com.gusdslara.wearphone

import com.gusdslara.wearphone.core.FrameRequest
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

const val MAX_ZOOM = 9f

/** FIT: tela inteira dentro do círculo. FILL: a imagem cobre o círculo todo. FREE: zoom livre. */
enum class ViewMode { FIT, FILL, FREE }

/** O que a pessoa está vendo. Em FIT e FILL o zoom não vale: sai das dimensões das duas telas. */
data class View(val mode: ViewMode = ViewMode.FIT, val zoom: Float = 1f, val cu: Float = 0.5f, val cv: Float = 0.5f)

/** Geometria da visualização: mapeia tela do celular (u,v ∈ 0..1) <-> pixels do relógio. */
class Geo(
    val w: Float, val h: Float, val sw: Int, val sh: Int,
    val view: View, private val round: Boolean = true,
) {
    /** Escala que faz a tela inteira caber no círculo do relógio. */
    private val s0 = min(w, h) * 0.97f / hypot(sw.toFloat(), sh.toFloat())
    /** Zoom em que a imagem passa a cobrir o círculo. */
    val fillZoom = max(w / sw, h / sh) / s0
    val zoom = when (view.mode) {
        ViewMode.FIT -> 1f
        ViewMode.FILL -> fillZoom
        ViewMode.FREE -> view.zoom.coerceIn(1f, MAX_ZOOM)
    }
    private val s = s0 * zoom
    val vw = w / (s * sw)
    val vh = h / (s * sh)

    /**
     * Folga do centro em cada eixo. Num relógio redondo, parar no canto do quadrado esconderia o canto do celular
     * fora do círculo; por isso a folga cresce até o canto alcançar a borda do círculo.
     */
    private val k = if (round) ((zoom - 1f) / (fillZoom - 1f)).coerceIn(0f, 1f) else 0f
    val rangeU = range(vw)
    val rangeV = range(vh)
    val cu = view.cu.coerceIn(0.5f - rangeU, 0.5f + rangeU)
    val cv = view.cv.coerceIn(0.5f - rangeV, 0.5f + rangeV)

    private fun range(vis: Float) = max(0f, 0.5f - vis * (0.5f - CORNER * k))

    fun x(u: Float) = w / 2 + (u - cu) * sw * s
    fun y(v: Float) = h / 2 + (v - cv) * sh * s
    fun u(x: Float) = cu + (x - w / 2) / (sw * s)
    fun v(y: Float) = cv + (y - h / 2) / (sh * s)

    /** Ponto do celular sob o dedo, ou null na sobra preta em volta da imagem. */
    fun hit(x: Float, y: Float): Pair<Float, Float>? {
        val u = u(x); val v = v(y)
        return if (u in 0f..1f && v in 0f..1f) u to v else null
    }

    fun pan(dx: Float, dy: Float) = view.copy(cu = cu - dx / (sw * s), cv = cv - dy / (sh * s))

    /** Zoom ancorado: o ponto que estava em (fromX, fromY) vai para (toX, toY). */
    fun zoomAt(newZoom: Float, fromX: Float, fromY: Float, toX: Float = fromX, toY: Float = fromY): View {
        val z = newZoom.coerceIn(1f, MAX_ZOOM)
        val ns = s0 * z
        return View(ViewMode.FREE, z, u(fromX) - (toX - w / 2) / (sw * ns), v(fromY) - (toY - h / 2) / (sh * ns))
    }

    /** Entrar em FILL cobre o círculo inteiro: centro horizontal no meio, vertical na última altura, sem sobra. */
    fun fill(cv: Float, cu: Float = 0.5f): View {
        val g = Geo(w, h, sw, sh, View(ViewMode.FILL), round)
        fun inside(c: Float, vis: Float) = if (vis >= 1f) 0.5f else c.coerceIn(vis / 2, 1 - vis / 2)
        return View(ViewMode.FILL, g.zoom, inside(cu, g.vw), inside(cv, g.vh))
    }

    fun request(quality: Int): FrameRequest {
        fun q(f: Float) = (f * 1000f).roundToInt() / 1000f
        val x0 = q(max(0f, cu - vw / 2)); val x1 = q(min(1f, cu + vw / 2))
        val y0 = q(max(0f, cv - vh / 2)); val y1 = q(min(1f, cv + vh / 2))
        val outW = ((x1 - x0) * sw * s).roundToInt().coerceIn(16, w.roundToInt())
        val outH = ((y1 - y0) * sh * s).roundToInt().coerceIn(16, h.roundToInt())
        return FrameRequest(x0, y0, x1 - x0, y1 - y0, outW, outH, quality)
    }

    companion object {
        /** (1 − 1/√2)/2: quanto o canto do quadrado passa do círculo, em fração da tela. */
        private const val CORNER = 0.1464f
    }
}

/** Regras de parada do zoom: onde a imagem encaixa sozinha. */
object ZoomRules {
    /** Fator de um movimento do bezel. Um clique (evento grande) amplia ~1,4×; a coroa, contínua, vai aos poucos. */
    fun rotaryFactor(pixels: Float): Float = exp(pixels.coerceIn(-CLICK_PX, CLICK_PX) / CLICK_PX * CLICK_STEP)

    /** Leva o zoom de [from] a [to], parando em FILL quando o movimento passaria por ele. */
    fun step(g: Geo, to: Float): View {
        val from = g.zoom
        val fill = g.fillZoom
        val crosses = (from < fill * 0.999f && to >= fill) || (from > fill * 1.001f && to <= fill)
        return when {
            crosses -> g.zoomAt(fill, g.w / 2, g.h / 2).copy(mode = ViewMode.FILL)
            to <= 1.02f -> View()
            else -> g.zoomAt(to, g.w / 2, g.h / 2)
        }
    }

    /** Durante a pinça a imagem gruda de leve em FILL. */
    fun sticky(raw: Float, fill: Float) = if (abs(raw / fill - 1f) < 0.04f) fill else raw

    /** Ao soltar a pinça: perto de FILL vira FILL, quase sem zoom volta à tela inteira. */
    fun settle(g: Geo): View = when {
        g.view.mode != ViewMode.FREE -> g.view
        g.zoom < 1.15f -> View()
        abs(g.zoom / g.fillZoom - 1f) <= 0.06f -> View(ViewMode.FILL, g.fillZoom, g.cu, g.cv)
        else -> g.view.copy(cu = g.cu, cv = g.cv)
    }

    /** Paradas que merecem háptico: tela inteira, preencher e o máximo. */
    fun stop(g: Geo): Int = when {
        g.zoom <= 1.001f -> 1
        abs(g.zoom / g.fillZoom - 1f) < 0.001f -> 2
        g.zoom >= MAX_ZOOM - 0.001f -> 3
        else -> 0
    }

    private const val CLICK_PX = 60f
    private const val CLICK_STEP = 0.34f
}
