package com.gusdslara.wearphone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TouchTrackerTest {
    // Relógio de 225dp a 2 px/dp.
    private fun tracker() = TouchTracker(450f, 450f, 2f, 16f)

    private val toPhone = { t: Touch -> t is Touch.Tap || t is Touch.LongPress || t is Touch.Swipe || t is Touch.EdgeBack }

    private fun p(x: Float, y: Float, id: Long = 1) = Pt(id, x, y)

    private fun drag(from: Pt, to: Pt, pan: Boolean = false, steps: Int = 10, release: Boolean = true): List<Touch> {
        val k = tracker(); val out = ArrayList<Touch>()
        for (i in 0..steps) {
            val f = i / steps.toFloat()
            out += k.onEvent(i * 16L, listOf(p(from.x + (to.x - from.x) * f, from.y + (to.y - from.y) * f)), pan)
        }
        if (release) out += k.onEvent(steps * 16L + 5, emptyList(), pan)
        return out
    }

    @Test fun tapGoesToThePhoneInBothDragModes() {
        for (pan in listOf(false, true)) {
            val k = tracker()
            assertTrue(k.onEvent(0, listOf(p(200f, 200f)), pan).isEmpty())
            assertEquals(listOf(Touch.Tap(200f, 200f)), k.onEvent(60, emptyList(), pan))
        }
    }

    @Test fun twoQuickTapsAreTwoTapsWithoutDelay() {
        val k = tracker(); val out = ArrayList<Touch>()
        k.onEvent(0, listOf(p(200f, 200f)), true); out += k.onEvent(50, emptyList(), true)
        assertEquals(1, out.size)
        k.onEvent(120, listOf(p(202f, 200f, 2)), true); out += k.onEvent(170, emptyList(), true)
        assertEquals(2, out.count { it is Touch.Tap })
    }

    @Test fun pinchStartingWithOneFingerSendsNothingToThePhone() {
        for (moved in listOf(0f, 60f)) { // parado ou já arrastando quando o segundo dedo chega
            val k = tracker(); val out = ArrayList<Touch>()
            out += k.onEvent(0, listOf(p(200f, 200f)), false)
            out += k.onEvent(80, listOf(p(200f + moved, 200f)), false)
            out += k.onEvent(100, listOf(p(200f + moved, 200f), p(300f, 300f, 2)), false)
            out += k.onEvent(130, listOf(p(180f + moved, 180f), p(320f, 320f, 2)), false)
            out += k.onEvent(900, listOf(p(180f + moved, 180f)), false) // sobe um dedo antes do outro
            out += k.onEvent(950, listOf(p(100f, 100f)), false)
            out += k.onEvent(990, emptyList(), false)
            assertTrue(out.toString(), out.none(toPhone))
            assertEquals(1, out.count { it is Touch.PinchStart })
            assertEquals(1, out.count { it is Touch.PinchEnd })
            assertTrue(out.filterIsInstance<Touch.Pinch>().single().scale > 1f)
        }
    }

    @Test fun twoFingerDragMovesWithoutScaling() {
        val k = tracker()
        k.onEvent(0, listOf(p(150f, 200f), p(300f, 200f, 2)), false)
        val z = k.onEvent(16, listOf(p(160f, 230f), p(310f, 230f, 2)), false).single() as Touch.Pinch
        assertEquals(1f, z.scale, 1e-4f)
        assertEquals(10f, z.toX - z.fromX, 1e-3f)
        assertEquals(30f, z.toY - z.fromY, 1e-3f)
    }

    @Test fun swappingAFingerDoesNotJump() {
        val k = tracker()
        k.onEvent(0, listOf(p(150f, 200f), p(300f, 200f, 2)), false)
        k.onEvent(10, listOf(p(150f, 200f)), false)
        assertTrue(k.onEvent(20, listOf(p(150f, 200f), p(400f, 400f, 3)), false).none { it is Touch.Pinch })
    }

    @Test fun longPressFiresWithTheFingerStillDownAndOnlyOnce() {
        val k = tracker()
        k.onEvent(0, listOf(p(200f, 200f)), false)
        assertEquals(500L, k.deadline)
        assertTrue(k.onTimeout(400).isEmpty())
        assertEquals(listOf(Touch.LongPress(200f, 200f)), k.onTimeout(500))
        assertNull(k.deadline)
        assertTrue(k.onEvent(700, emptyList(), false).isEmpty())
    }

    @Test fun movingCancelsTheLongPress() {
        val k = tracker()
        k.onEvent(0, listOf(p(200f, 200f)), false)
        assertNotNull(k.deadline)
        k.onEvent(50, listOf(p(200f, 240f)), false)
        assertNull(k.deadline)
    }

    @Test fun dragScrollsOrPansByMode() {
        val scroll = drag(p(200f, 300f), p(200f, 100f))
        val swipe = scroll.filterIsInstance<Touch.Swipe>().single()
        assertEquals(300f, swipe.points.first().y, 0f)
        assertEquals(100f, swipe.points.last().y, 0f)
        assertTrue(scroll.none { it is Touch.Pan })
        val pan = drag(p(200f, 300f), p(200f, 100f), pan = true)
        assertTrue(pan.none(toPhone))
        assertEquals(-200f, pan.filterIsInstance<Touch.Pan>().sumOf { it.dy.toDouble() }.toFloat(), 0.01f)
        assertEquals(Touch.PanEnd, pan.last())
    }

    @Test fun leftEdgeGoesBackOnlyWhenHorizontal() {
        assertEquals(1, drag(p(10f, 225f), p(200f, 230f)).count { it is Touch.EdgeBack })
        assertTrue(drag(p(10f, 225f), p(200f, 230f)).none { it is Touch.Swipe })
        val vertical = drag(p(10f, 150f), p(30f, 330f))
        assertTrue(vertical.none { it is Touch.EdgeBack })
        assertEquals(1, vertical.count { it is Touch.Swipe })
        assertTrue(drag(p(10f, 150f), p(30f, 330f), pan = true).any { it is Touch.Pan })
        val short = drag(p(10f, 225f), p(80f, 225f))
        assertTrue(short.none(toPhone))
        assertEquals(Touch.EdgeProgress(0f), short.last())
    }

    @Test fun menuOpensOnlyFromTheNarrowBase() {
        assertEquals(1, drag(p(225f, 445f), p(225f, 300f)).count { it is Touch.OpenMenu })
        assertTrue(drag(p(225f, 445f), p(225f, 300f)).none(toPhone))
        assertTrue(drag(p(225f, 390f), p(225f, 200f)).none { it is Touch.OpenMenu }) // a 30dp da base
        assertTrue(drag(p(120f, 430f), p(120f, 200f)).none { it is Touch.OpenMenu }) // fora do centro
    }

    @Test fun handleTapShowsControls() {
        val k = tracker()
        k.onEvent(0, listOf(p(225f, 440f)), true)
        assertEquals(listOf(Touch.HandleTap), k.onEvent(50, emptyList(), true))
    }

    @Test fun rotaryCountsClicksAndAccumulatesTheCrown() {
        val r = RotaryStepper(40f)
        assertEquals(1, r.add(136f))
        assertEquals(-1, r.add(-136f))
        assertEquals(listOf(0, 0, 1), listOf(r.add(15f), r.add(15f), r.add(15f)))
        r.add(30f)
        assertEquals(0, r.add(-15f))
    }

    // ---- dedos sobre os botões ----

    @Test fun oneFingerOnAButtonBelongsToTheButton() {
        val r = TouchRouter(tracker())
        assertEquals(false, r.claims(1))
        assertTrue(r.onEvent(0, listOf(p(100f, 100f)), taken = true, pan = false).isEmpty())
        assertEquals(false, r.claims(0))
        assertTrue(r.onEvent(60, emptyList(), taken = false, pan = false).isEmpty())
        // O dedo seguinte, na imagem, volta a valer.
        r.claims(1); r.onEvent(100, listOf(p(200f, 200f)), taken = false, pan = false)
        r.claims(0)
        assertEquals(listOf(Touch.Tap(200f, 200f)), r.onEvent(160, emptyList(), taken = false, pan = false))
    }

    @Test fun secondFingerTakesTheGestureFromTheButton() {
        val r = TouchRouter(tracker()); val out = ArrayList<Touch>()
        r.claims(1); out += r.onEvent(0, listOf(p(100f, 100f)), taken = true, pan = false)
        assertTrue(r.claims(2))
        out += r.onEvent(40, listOf(p(100f, 100f), p(300f, 300f, 2)), taken = false, pan = false)
        assertTrue(r.claims(1)) // sobe o da imagem; o do botão continua cancelado
        out += r.onEvent(90, listOf(p(100f, 100f)), taken = false, pan = false)
        assertTrue(r.claims(0))
        out += r.onEvent(120, emptyList(), taken = false, pan = false)
        assertTrue(out.toString(), out.none(toPhone))
        assertEquals(1, out.count { it is Touch.PinchStart })
        assertEquals(false, r.claims(1))
    }
}
