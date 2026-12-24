package com.shadowsiul.pandalauncher

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchTest {
    private val names = listOf("Amazon Maps", "Bitmap", "Maps", "Phone")

    @Test fun bestMatchesComeFirst() =
        assertEquals(listOf("Maps", "Amazon Maps", "Bitmap"), searchApps(names, "map") { it })

    @Test fun emptyQueryShowsEverything() = assertEquals(names, searchApps(names, "") { it })

    @Test fun noMatch() = assertEquals(emptyList<String>(), searchApps(names, "zzz") { it })
}
