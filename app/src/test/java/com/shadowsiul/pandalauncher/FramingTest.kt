package com.shadowsiul.pandalauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FramingTest {
    private fun check(p: Framing.Part, left: Float, top: Float, width: Float, height: Float) {
        assertEquals(left, p.left, 0.5f)
        assertEquals(top, p.top, 0.5f)
        assertEquals(width, p.width, 0.5f)
        assertEquals(height, p.height, 0.5f)
    }

    @Test fun startsCentred() {
        check(Framing().part(3000, 2000, 1200, 2000), 900f, 0f, 1200f, 2000f)
        check(Framing().part(1200, 2000, 2000, 1200), 0f, 640f, 1200f, 720f)
    }

    @Test fun alwaysMatchesTheScreenShape() {
        for (framing in listOf(Framing(), Framing(0f, 1f, 2.3f), Framing(0.9f, 0.2f, 6f))) {
            val p = framing.part(1333, 2001, 1200, 1920)
            assertEquals(1200f / 1920, p.width / p.height, 0.001f)
        }
    }

    @Test fun dragsWithTheFingerAndStopsAtTheEdge() {
        val right = Framing().moved(300f, 50f, 3000, 2000, 1200, 2000)
        check(right.part(3000, 2000, 1200, 2000), 600f, 0f, 1200f, 2000f)
        val edge = right.moved(5000f, 0f, 3000, 2000, 1200, 2000)
        check(edge.part(3000, 2000, 1200, 2000), 0f, 0f, 1200f, 2000f)
        // Coming back from the edge responds at once.
        check(edge.moved(-10f, 0f, 3000, 2000, 1200, 2000).part(3000, 2000, 1200, 2000), 10f, 0f, 1200f, 2000f)
    }

    @Test fun zoomKeepsTheSpotUnderTheFingers() {
        val before = Framing().part(3000, 2000, 1200, 2000)
        val after = Framing().zoomed(2f, 300f, 500f, 3000, 2000, 1200, 2000).part(3000, 2000, 1200, 2000)
        assertEquals(before.left + 300f, after.left + 300f / 2, 0.5f)
        assertEquals(before.top + 500f, after.top + 500f / 2, 0.5f)
    }

    @Test fun neverShowsGaps() {
        var f = Framing()
        repeat(50) { f = f.zoomed(if (it % 3 == 0) 0.5f else 1.4f, it * 37f % 1200, it * 91f % 2000, 997, 1501, 1200, 2000).moved(it * 70f - 1500, 900f - it * 40, 997, 1501, 1200, 2000) }
        val p = f.part(997, 1501, 1200, 2000)
        assertTrue(p.left >= 0 && p.top >= 0 && p.left + p.width <= 997.01f && p.top + p.height <= 1501.01f)
        assertTrue(f.zoom in 1f..Framing.MAX_ZOOM)
    }
}
