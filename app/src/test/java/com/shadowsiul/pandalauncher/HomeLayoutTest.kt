package com.shadowsiul.pandalauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

class HomeLayoutTest {
    private fun app(id: Long, page: Int, x: Int, y: Int) = HomeItem(id, Kind.APP, "p/.A$id", 0, page, x, y)
    private fun widget(id: Long, page: Int, x: Int, y: Int, w: Int, h: Int) =
        HomeItem(id, Kind.WIDGET, "p/.W$id", 0, page, x, y, w, h, id.toInt())

    private fun assertValid(l: HomeLayout) {
        for (i in l.items) assertTrue("$i overlaps or is off the grid", l.fits(i.page, i.x, i.y, i.w, i.h, i.id))
    }

    @Test fun overlapAndBounds() {
        val l = HomeLayout(5, 6, listOf(widget(1, 0, 1, 1, 3, 2)))
        assertFalse(l.fits(0, 3, 2, 1, 1))
        assertTrue(l.fits(0, 4, 2, 1, 1))
        assertTrue(l.fits(0, 1, 1, 3, 2, ignore = 1))
        assertFalse(l.fits(0, 4, 0, 2, 1))
        assertFalse(l.fits(HomeLayout.DOCK, 0, 1, 1, 1))
        assertTrue(l.fits(1, 1, 1, 1, 1))
    }

    @Test fun nearestFreePicksNeighbour() {
        val l = HomeLayout(5, 6, listOf(app(1, 0, 2, 2)))
        val c = l.nearestFree(0, 2, 2, 1, 1)!!
        assertEquals(1, Math.abs(c.x - 2) + Math.abs(c.y - 2))
        assertEquals(Cell(0, 2, 2), l.nearestFree(0, 2, 2, 1, 1, ignore = 1))
    }

    @Test fun fullDockHasNoRoom() {
        val l = HomeLayout(3, 3, (0..2).map { app(it + 1L, HomeLayout.DOCK, it, 0) })
        assertNull(l.nearestFree(HomeLayout.DOCK, 1, 0, 1, 1))
        assertEquals(1, l.pageCount)
    }

    @Test fun firstFreeOpensNewPageWhenFull() {
        val l = HomeLayout(4, 4, listOf(widget(1, 0, 0, 0, 4, 4)))
        assertEquals(Cell(1, 0, 0), l.firstFree(1, 1))
    }

    @Test fun compactRemovesGapsButKeepsFirstPageAndDock() {
        val l = HomeLayout(4, 4, listOf(app(1, 2, 0, 0), app(2, 5, 1, 1), app(3, HomeLayout.DOCK, 0, 0)))
        l.compact()
        assertEquals(1, l[1]!!.page)
        assertEquals(2, l[2]!!.page)
        assertEquals(HomeLayout.DOCK, l[3]!!.page)
        assertEquals(3, l.pageCount)
    }

    @Test fun shrinkingTheGridNeverLosesOrOverlapsItems() {
        val rnd = Random(7)
        repeat(300) {
            val l = HomeLayout(8, 9)
            repeat(40) {
                val w = rnd.nextInt(1, 6); val h = rnd.nextInt(1, 6)
                val c = l.firstFree(w, h)
                l.put(widget(l.nextId(), c.page, c.x, c.y, w, h))
            }
            repeat(8) { x -> l.put(app(l.nextId(), HomeLayout.DOCK, x, 0)) }
            l.resizeGrid(rnd.nextInt(3, 9), rnd.nextInt(3, 10))
            assertEquals(48, l.items.size)
            assertValid(l)
            l.compact()
            assertValid(l)
        }
    }

    @Test fun savesAndLoads() {
        val f = File.createTempFile("layout", ".json")
        val l = HomeLayout(5, 6, listOf(app(1, 0, 2, 3), widget(2, 1, 0, 0, 4, 2)))
        LayoutStore(f).save(l)
        val back = LayoutStore(f).load()!!
        assertEquals(l.items, back.items)
        assertEquals(6, back.rows)
        f.writeText("{broken")
        assertNull(LayoutStore(f).load())
    }
}
