package com.gusdslara.wearphone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoTest {

    @Test
    fun coordinateRoundTripIsConsistent() {
        val geo = Geo(w = 450f, h = 450f, sw = 1080, sh = 2340, zoomIn = 3.2f, cuIn = 0.42f, cvIn = 0.67f)
        val samples = listOf(0f, 0.15f, 0.5f, 0.85f, 1f)
        for (u in samples) {
            assertEquals(u, geo.u(geo.x(u)), 1e-4f)
        }
        for (v in samples) {
            assertEquals(v, geo.v(geo.y(v)), 1e-4f)
        }
    }

    @Test
    fun zoomIsClampedToOneAndNine() {
        val low = Geo(w = 450f, h = 450f, sw = 1080, sh = 2340, zoomIn = 0.25f, cuIn = 0.5f, cvIn = 0.5f)
        assertEquals(1f, low.zoom, 1e-5f)

        val mid = Geo(w = 450f, h = 450f, sw = 1080, sh = 2340, zoomIn = 4.5f, cuIn = 0.5f, cvIn = 0.5f)
        assertEquals(4.5f, mid.zoom, 1e-5f)

        val high = Geo(w = 450f, h = 450f, sw = 1080, sh = 2340, zoomIn = 25f, cuIn = 0.5f, cvIn = 0.5f)
        assertEquals(9f, high.zoom, 1e-5f)
    }

    @Test
    fun panIsClampedInsideUnitBounds() {
        val fit = Geo(w = 450f, h = 450f, sw = 1080, sh = 2340, zoomIn = 1f, cuIn = -2f, cvIn = 3f)
        assertEquals(0.5f, fit.cu, 1e-5f)
        assertEquals(0.5f, fit.cv, 1e-5f)

        val zoomedTopLeft = Geo(w = 450f, h = 450f, sw = 1080, sh = 2340, zoomIn = 5f, cuIn = -1f, cvIn = -1f)
        assertTrue(zoomedTopLeft.cu in 0f..1f)
        assertTrue(zoomedTopLeft.cv in 0f..1f)
        assertEquals(zoomedTopLeft.vw / 2f, zoomedTopLeft.cu, 1e-5f)
        assertEquals(zoomedTopLeft.vh / 2f, zoomedTopLeft.cv, 1e-5f)

        val zoomedBottomRight = Geo(w = 450f, h = 450f, sw = 1080, sh = 2340, zoomIn = 5f, cuIn = 2f, cvIn = 2f)
        assertTrue(zoomedBottomRight.cu in 0f..1f)
        assertTrue(zoomedBottomRight.cv in 0f..1f)
        assertEquals(1f - zoomedBottomRight.vw / 2f, zoomedBottomRight.cu, 1e-5f)
        assertEquals(1f - zoomedBottomRight.vh / 2f, zoomedBottomRight.cv, 1e-5f)
    }

    @Test
    fun requestReturnsReducedRegionWhenZoomedIn() {
        val full = Geo(w = 450f, h = 450f, sw = 1080, sh = 2340, zoomIn = 1f, cuIn = 0.5f, cvIn = 0.5f).request(62)
        assertEquals(0f, full.x, 1e-4f)
        assertEquals(0f, full.y, 1e-4f)
        assertEquals(1f, full.w, 1e-4f)
        assertEquals(1f, full.h, 1e-4f)
        assertEquals(62, full.quality)

        val zoomed = Geo(w = 450f, h = 450f, sw = 1080, sh = 2340, zoomIn = 4f, cuIn = 0.5f, cvIn = 0.5f).request(62)
        assertTrue(zoomed.w < 1f)
        assertTrue(zoomed.h < 1f)
        assertTrue(zoomed.x > 0f)
        assertTrue(zoomed.y > 0f)
        assertTrue(zoomed.x + zoomed.w <= 1f)
        assertTrue(zoomed.y + zoomed.h <= 1f)
        assertTrue(zoomed.outW in 16..450)
        assertTrue(zoomed.outH in 16..450)
        assertEquals(62, zoomed.quality)
    }
}
