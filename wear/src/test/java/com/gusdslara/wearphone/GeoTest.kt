package com.gusdslara.wearphone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class GeoTest {
    private val phones = listOf(1080 to 2340, 2340 to 1080, 1080 to 2400, 1600 to 2560)
    private val watches = listOf(384f, 450f, 480f)
    private val corners = listOf(0f to 0f, 1f to 0f, 0f to 1f, 1f to 1f)

    private fun geo(view: View, sw: Int = 1080, sh: Int = 2340, side: Float = 450f, round: Boolean = true) =
        Geo(side, side, sw, sh, view, round)

    private fun free(zoom: Float, cu: Float = 0.5f, cv: Float = 0.5f) = View(ViewMode.FREE, zoom, cu, cv)

    private fun each(block: (Int, Int, Float) -> Unit) =
        phones.forEach { (sw, sh) -> watches.forEach { block(sw, sh, it) } }

    private fun assertCovered(g: Geo) {
        for (i in 0 until 720) for (r in listOf(0.5f, 0.35f, 0.1f)) {
            val a = Math.toRadians(i / 2.0)
            val x = g.w / 2 + (g.w * r * cos(a)).toFloat(); val y = g.h / 2 + (g.h * r * sin(a)).toFloat()
            assertTrue("u=${g.u(x)} v=${g.v(y)}", g.u(x) in -1e-4f..1.0001f && g.v(y) in -1e-4f..1.0001f)
        }
    }

    @Test fun coordinateRoundTripIsConsistent() {
        val g = geo(free(3.2f, 0.42f, 0.67f))
        for (p in listOf(0f, 0.15f, 0.5f, 0.85f, 1f)) {
            assertEquals(p, g.u(g.x(p)), 1e-4f)
            assertEquals(p, g.v(g.y(p)), 1e-4f)
        }
    }

    @Test fun freeZoomIsClamped() {
        assertEquals(1f, geo(free(0.25f)).zoom, 1e-5f)
        assertEquals(4.5f, geo(free(4.5f)).zoom, 1e-5f)
        assertEquals(9f, geo(free(25f)).zoom, 1e-5f)
    }

    @Test fun fitShowsTheFourCornersInsideTheCircle() = each { sw, sh, side ->
        val g = geo(View(), sw, sh, side)
        for ((u, v) in corners) assertTrue(hypot(g.x(u) - side / 2, g.y(v) - side / 2) <= side / 2)
        val moved = geo(View(cu = 0f, cv = 1f), sw, sh, side)
        assertEquals(0.5f, moved.cu, 1e-6f)
        assertEquals(0.5f, moved.cv, 1e-6f)
    }

    @Test fun enteringFillCoversTheWholeCircle() = each { sw, sh, side ->
        for (cv in listOf(-1f, 0f, 0.3f, 0.5f, 1f)) assertCovered(geo(geo(View(), sw, sh, side).fill(cv), sw, sh, side))
    }

    @Test fun fillZoomFollowsTheScreensAndSurvivesRotation() {
        assertEquals(2.46f, geo(View()).fillZoom, 0.01f)
        assertEquals(2.51f, geo(View(), 1080, 2400).fillZoom, 0.01f)
        assertEquals(1.95f, geo(View(), 1600, 2560).fillZoom, 0.01f)
        val filled = geo(View()).fill(0.5f)
        val turned = geo(filled, 2340, 1080)
        assertEquals(ViewMode.FILL, turned.view.mode)
        assertEquals(turned.fillZoom, turned.zoom, 1e-5f)
        assertCovered(turned)
    }

    @Test fun everyPhoneCornerReachesTheCircle() = each { sw, sh, side ->
        for (view in listOf(View(ViewMode.FILL), free(4f))) for ((u, v) in corners) {
            val g = geo(view.copy(cu = u, cv = v), sw, sh, side)
            val d = hypot(g.x(u) - side / 2, g.y(v) - side / 2)
            assertTrue("canto $u,$v a $d de ${side / 2}", d <= side / 2 + 1f)
        }
    }

    @Test fun squareWatchStopsAtTheSquareCorner() {
        val g = geo(View(ViewMode.FILL, cu = 0f, cv = 0f), round = false)
        assertEquals(0f, g.x(0f), 0.01f)
        assertEquals(0f, g.y(0f), 0.01f)
    }

    @Test fun panRangeStartsAtZeroAndHasNoJumps() = each { sw, sh, side ->
        var before = geo(free(1f), sw, sh, side)
        assertEquals(0f, before.rangeU, 1e-6f)
        assertEquals(0f, before.rangeV, 1e-6f)
        for (i in 1..160) {
            val g = geo(free(1f + i * 0.05f), sw, sh, side)
            // A fórmula da especificação chega a 0,023 por passo logo que o eixo longo passa a ter folga.
            assertTrue(abs(g.rangeU - before.rangeU) <= 0.03f && abs(g.rangeV - before.rangeV) <= 0.03f)
            before = g
        }
    }

    @Test fun pinchKeepsThePointUnderTheFingers() {
        var g = geo(free(3f, 0.5f, 0.5f))
        val u = g.u(300f); val v = g.v(180f)
        repeat(20) { g = geo(g.zoomAt(g.zoom * 1.04f, 300f, 180f)) }
        assertEquals(300f, g.x(u), 1f)
        assertEquals(180f, g.y(v), 1f)
        val moved = geo(g.zoomAt(g.zoom, 300f, 180f, 290f, 200f))
        assertEquals(290f, moved.x(u), 1f)
        assertEquals(200f, moved.y(v), 1f)
    }

    @Test fun touchOnTheBlackMarginHitsNothing() {
        val corner = geo(View(ViewMode.FILL, cu = 0f, cv = 0f))
        assertNull(corner.hit(20f, 225f))
        assertNotNull(corner.hit(225f, 225f))
        assertNull(geo(View()).hit(20f, 225f))
        val (u, v) = geo(View()).hit(225f, 225f)!!
        assertEquals(0.5f, u, 1e-4f)
        assertEquals(0.5f, v, 1e-4f)
    }

    @Test fun requestAsksOnlyForWhatIsVisible() {
        val full = geo(View()).request(62)
        assertEquals(listOf(0f, 0f, 1f, 1f), listOf(full.x, full.y, full.w, full.h))
        val z = geo(free(4f)).request(62)
        assertTrue(z.w < 1f && z.h < 1f && z.x > 0f && z.y > 0f)
        assertTrue(z.outW in 16..450 && z.outH in 16..450)
        val corner = geo(View(ViewMode.FILL, cu = 0f, cv = 0f)).request(62)
        assertEquals(0f, corner.x, 1e-4f)
        assertTrue(corner.w < 1f)
    }

    // ---- paradas do zoom ----

    @Test fun threeBezelClicksGoFromFitToFillAndBack() {
        for ((sw, sh) in phones) {
            var v = View(); var clicks = 0
            while (v.mode != ViewMode.FILL) {
                val g = geo(v, sw, sh); v = ZoomRules.step(g, g.zoom * ZoomRules.rotaryFactor(136f)); clicks++
            }
            assertTrue("$clicks cliques", clicks <= 3)
            val on = geo(v, sw, sh)
            assertEquals(ViewMode.FREE, ZoomRules.step(on, on.zoom * ZoomRules.rotaryFactor(136f)).mode)
            clicks = 0
            while (v.mode != ViewMode.FIT) {
                val g = geo(v, sw, sh); v = ZoomRules.step(g, g.zoom * ZoomRules.rotaryFactor(-136f)); clicks++
            }
            assertTrue("$clicks cliques", clicks <= 3)
        }
    }

    @Test fun crossingFillStopsThereOnce() {
        val above = geo(free(4f))
        val v = ZoomRules.step(above, 2f)
        assertEquals(ViewMode.FILL, v.mode)
        assertEquals(2, ZoomRules.stop(geo(v)))
        assertEquals(ViewMode.FREE, ZoomRules.step(geo(v), 2f).mode)
        assertEquals(0, ZoomRules.stop(above))
        assertEquals(3, ZoomRules.stop(geo(free(9f))))
        assertEquals(1, ZoomRules.stop(geo(View())))
    }

    @Test fun releasingThePinchSettles() {
        val fill = geo(View()).fillZoom
        assertEquals(ViewMode.FIT, ZoomRules.settle(geo(free(1.1f))).mode)
        assertEquals(ViewMode.FREE, ZoomRules.settle(geo(free(1.2f))).mode)
        assertEquals(ViewMode.FILL, ZoomRules.settle(geo(free(fill * 1.05f))).mode)
        assertEquals(ViewMode.FREE, ZoomRules.settle(geo(free(fill * 1.08f))).mode)
        assertEquals(fill, ZoomRules.sticky(fill * 0.97f, fill), 1e-5f)
    }
}
