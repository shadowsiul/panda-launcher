package com.shadowsiul.pandalauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DrawerConfigTest {
    private val c = DrawerConfig()

    @Test fun sortsByDeclaredCategoryUnlessTheUserChose() {
        assertEquals("games", c.tabOf("a", 0))
        assertNull(c.tabOf("a", -1))
        assertEquals("media", c.assign("a", "media").tabOf("a", 0))
        assertNull("moved out of every tab", c.assign("a", null).tabOf("a", 0))
    }

    @Test fun newTabsAreCreatedOnceByName() {
        val d = c.assignToNew("a", "Emulators").assignToNew("b", "emulators").assignToNew("e", "Bank")
        assertEquals(c.tabs.size + 2, d.tabs.size)
        assertEquals(d.tabOf("a", -1), d.tabOf("b", -1))
        assertEquals(d.tabs.size, d.tabs.map { it.id }.toSet().size)
    }

    @Test fun deletingATabKeepsItsAppsOutOfTabs() {
        val d = c.assignToNew("a", "Emulators")
        val e = d.delete(d.tabOf("a", 0)!!)
        assertNull(e.tabOf("a", 0))
        assertNull(c.delete("games").tabOf("b", 0))
        assertEquals("games", c.delete("games").resetTabs().tabOf("b", 0))
    }

    @Test fun savesAndLoads() {
        val d = c.assignToNew("p/.A#0", "Émulators \"x\"").assign("p/.B#0", null).hide("p/.C#10").rename("news", "Reading")
        assertEquals(d, DrawerConfig.decode(d.encode()))
        assertEquals(c, DrawerConfig.decode(null))
        assertEquals(c, DrawerConfig.decode("{nope"))
    }
}
