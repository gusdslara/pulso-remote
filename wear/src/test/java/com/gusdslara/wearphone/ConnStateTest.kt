package com.gusdslara.wearphone

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.colorspace.ColorSpace
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnStateTest {
    private object Img : ImageBitmap {
        override val width = 1
        override val height = 1
        override val colorSpace: ColorSpace = ColorSpaces.Srgb
        override val hasAlpha = false
        override val config = ImageBitmapConfig.Argb8888
        override fun prepareToDraw() = Unit
        override fun readPixels(buffer: IntArray, startX: Int, startY: Int, width: Int, height: Int, bufferOffset: Int, stride: Int) = Unit
    }

    private fun frame(on: Boolean = true, blocked: Boolean = false, img: ImageBitmap? = Img) =
        ViewFrame(img, 0f, 0f, 1f, 1f, 1080, 2400, on, false, false, blocked)

    @Test fun touchOnlyWorksWhenTheRealScreenIsVisible() {
        assertTrue(acceptsTouch(Status.CONNECTED, frame()))
        for (s in Status.entries - Status.CONNECTED) assertFalse(acceptsTouch(s, frame()))
        assertFalse(acceptsTouch(Status.CONNECTED, null))
        assertFalse(acceptsTouch(Status.CONNECTED, frame(on = false)))
        assertFalse(acceptsTouch(Status.CONNECTED, frame(blocked = true)))
        assertFalse(acceptsTouch(Status.CONNECTED, frame(img = null)))
    }

    @Test fun imageFromBeforeTheDropDoesNotTakeTouch() {
        val old = frame().aged()
        assertFalse(acceptsTouch(Status.CONNECTED, old))
        // INFO e quadro sem imagem chegam antes: continua sem valer.
        assertFalse(acceptsTouch(Status.CONNECTED, old.withFlags(true, false, false, false, 1080, 2400)))
        assertFalse(acceptsTouch(Status.CONNECTED, mergeFrame(old, frame(img = null), wantsFull = true)))
        for (full in listOf(true, false)) assertTrue(acceptsTouch(Status.CONNECTED, mergeFrame(old, frame(), full)))
    }

    @Test fun zoomKeepsItsDetailWhenTheBackgroundArrives() {
        val detail = ViewFrame(Img, 0.2f, 0.2f, 0.3f, 0.3f, 1080, 2400, true, false, false)
        assertEquals(0.3f, mergeFrame(detail, frame(), wantsFull = false).w)
        assertEquals(1f, mergeFrame(detail, frame(), wantsFull = true).w)
        assertTrue(mergeFrame(detail, frame(blocked = true, img = null), wantsFull = false).blocked)
    }

    @Test fun finalMessageIsTheMostUsefulNotTheLast() {
        assertEquals(Cause.NOT_FOUND, mostUseful(listOf(Cause.NOT_FOUND, Cause.NOT_FOUND, Cause.NETWORK)))
        assertEquals(Cause.SERVICE_OFF, mostUseful(listOf(Cause.NETWORK, Cause.SERVICE_OFF)))
        assertEquals(Cause.UNPAIRED, mostUseful(listOf(Cause.NOT_FOUND, Cause.UNPAIRED)))
    }

    @Test fun disconnectedWatchDoesNotKeepTrying() {
        assertEquals(setOf(Cause.FORGOTTEN, Cause.REVOKED, Cause.SERVICE_OFF), Cause.entries.filter(::needsPerson).toSet())
        assertEquals(Cause.REVOKED, mostUseful(listOf(Cause.NOT_FOUND, Cause.REVOKED, Cause.SERVICE_OFF)))
    }

    @Test fun messagesHaveNoJargon() {
        for (c in Cause.entries) assertFalse(Regex("(?i)relay|e2ee|qps|\\d+\\.\\d+").containsMatchIn(c.text))
    }

    @Test fun appInitials() {
        assertEquals("A", initialOf("Ágil"))
        assertEquals("#", initialOf("1Password"))
        assertEquals("#", initialOf(""))
    }
}
