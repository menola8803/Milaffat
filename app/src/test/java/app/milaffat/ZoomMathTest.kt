package app.milaffat

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import app.milaffat.ui.viewer.TextZoom
import app.milaffat.ui.viewer.ZoomMath
import org.junit.Assert.assertEquals
import org.junit.Test

/** Nypzoom: punkten mellan fingrarna ligger kvar, bilden stannar inom kanterna. */
class ZoomMathTest {
    private val size = Size(1000f, 2000f)
    private val center = Offset(500f, 1000f)

    /** Var en punkt i innehållet (relativ till mitten) syns på skärmen. */
    private fun screen(q: Offset, scale: Float, offset: Offset) = center + offset + q * scale

    @Test fun pointUnderFingersStaysPut() {
        var scale = 1f
        var offset = Offset.Zero
        val focus = Offset(800f, 400f)
        val q = (focus - center - offset) / scale
        repeat(10) {
            val (s, o) = ZoomMath.step(scale, offset, focus, 1.15f, Offset.Zero, size)
            scale = s; offset = o
            val p = screen(q, scale, offset)
            assertEquals(focus.x, p.x, 0.5f)
            assertEquals(focus.y, p.y, 0.5f)
        }
        assertEquals(1.15f * 1.15f * 1.15f * 1.15f * 1.15f * 1.15f * 1.15f * 1.15f * 1.15f * 1.15f, scale, 0.01f)
    }

    @Test fun panStaysInsideEdges() {
        val (s, o) = ZoomMath.step(2f, Offset.Zero, center, 1f, Offset(5000f, -5000f), size)
        assertEquals(2f, s)
        assertEquals(500f, o.x) // (2-1)*1000/2
        assertEquals(-1000f, o.y)
    }

    @Test fun cannotZoomOutBelowOneOrAboveMax() {
        assertEquals(1f, ZoomMath.step(1f, Offset.Zero, center, 0.5f, Offset(30f, 30f), size).first)
        assertEquals(Offset.Zero, ZoomMath.step(1f, Offset.Zero, center, 0.5f, Offset(30f, 30f), size).second)
        assertEquals(ZoomMath.MAX, ZoomMath.step(5f, Offset.Zero, center, 3f, Offset.Zero, size).first)
    }

    @Test fun doubleTapZoomsWhereTappedThenOut() {
        val tap = Offset(700f, 1200f)
        val (s, o) = ZoomMath.doubleTap(1f, Offset.Zero, tap, size)
        assertEquals(ZoomMath.DOUBLE_TAP, s)
        val p = screen(tap - center, s, o)
        assertEquals(tap.x, p.x, 0.5f)
        assertEquals(tap.y, p.y, 0.5f)
        assertEquals(1f to Offset.Zero, ZoomMath.doubleTap(s, o, tap, size))
    }

    @Test fun textZoomLimits() {
        assertEquals(1.5f, TextZoom.next(1f, 1.5f), 0.001f)
        assertEquals(TextZoom.MAX, TextZoom.next(3f, 2f))
        assertEquals(TextZoom.MIN, TextZoom.next(0.7f, 0.5f))
    }
}
