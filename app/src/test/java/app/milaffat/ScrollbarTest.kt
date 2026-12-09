package app.milaffat

import app.milaffat.ui.components.Scrollbar
import org.junit.Assert.assertEquals
import org.junit.Test

class ScrollbarTest {
    @Test fun topMiddleBottom() {
        assertEquals(0, Scrollbar.itemFor(0f, 1770))
        assertEquals(884, Scrollbar.itemFor(0.5f, 1770))
        assertEquals(1769, Scrollbar.itemFor(1f, 1770))
        assertEquals(1769, Scrollbar.itemFor(1.5f, 1770)) // utanför listen
        assertEquals(0, Scrollbar.itemFor(-1f, 1770))
        assertEquals(0, Scrollbar.itemFor(0.5f, 0))
    }

    @Test fun thumbFollowsList() {
        assertEquals(0f, Scrollbar.fractionFor(0, 100), 0f)
        assertEquals(1f, Scrollbar.fractionFor(99, 100), 0f)
        assertEquals(0.5f, Scrollbar.fractionFor(50, 101), 0.001f)
        // fram och tillbaka ger samma rad
        for (i in listOf(0, 7, 300, 1769)) assertEquals(i, Scrollbar.itemFor(Scrollbar.fractionFor(i, 1770) + 1e-6f, 1770))
    }
}
