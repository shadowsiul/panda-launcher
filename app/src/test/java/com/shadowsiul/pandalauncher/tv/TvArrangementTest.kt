package com.shadowsiul.pandalauncher.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TvArrangementTest {
    private fun app(name: String, label: String = name) = TvApp("$name/.Main", label, false)
    private val all = listOf("a", "b", "c", "d").map { app(it) }
    private val home = Home(listOf("a/.Main", "gone/.Main", "b/.Main", "c/.Main"))
    private fun Home.names() = favoriteApps(all).joinToString("") { it.packageName }

    @Test fun splitsFavoritesFromTheRest() {
        assertEquals("abc", home.names())
        assertEquals(listOf(app("d")), home.otherApps(all))
        assertTrue(home.hide("d/.Main").otherApps(all).isEmpty())
    }

    @Test fun movesPastMissingAppsAndStopsAtTheEnds() {
        assertEquals("bac", home.move("a/.Main", 1, all).names())
        assertEquals("gone/.Main", home.move("a/.Main", 1, all).favorites[1])
        assertEquals("cba", home.move("a/.Main", 2, all).names())
        assertEquals(home, home.move("a/.Main", -1, all))
        assertEquals(home, home.move("c/.Main", 1, all))
        assertEquals(home, home.move("d/.Main", 1, all))
    }

    @Test fun favoritesAreNeverHidden() {
        val hidden = home.hide("a/.Main")
        assertEquals("bc", hidden.names())
        val back = hidden.addFavorite("a/.Main")
        assertEquals("bca", back.names())
        assertTrue(back.hidden.isEmpty())
        assertEquals(back, back.addFavorite("a/.Main"))
    }

    @Test fun prefersTvVersionsAndSorts() {
        val tv = TvApp("yt/.Tv", "youtube", false)
        val phone = TvApp("yt/.Phone", "YouTube", false)
        assertEquals(listOf(app("x", "Apple"), tv, app("z", "Zoo")), Home.tidy(listOf(tv), listOf(app("z", "Zoo"), phone, app("x", "Apple"))))
    }

    @Test fun startsWithPopularApps() {
        val installed = listOf("org.xbmc.kodi", "com.netflix.ninja", "com.example", "com.hulu.plus").map { app(it) }
        assertEquals(listOf("com.netflix.ninja/.Main", "com.hulu.plus/.Main", "org.xbmc.kodi/.Main"), Home.starter(installed).favorites)
        assertTrue(Home.starter(all).favorites.isEmpty())
    }

    @Test fun shrinksBigPhotosButKeepsSmallOnesSharp() {
        assertEquals(1, Backgrounds.sample(1920, 1080, 1920, 1080))
        assertEquals(2, Backgrounds.sample(4000, 3000, 1920, 1080))
        assertEquals(1, Backgrounds.sample(3000, 2000, 1920, 1080))
        assertTrue(12000L * 9000 / Backgrounds.sample(12000, 9000, 1920, 1080).let { it * it } <= 8_000_000)
    }

    @Test fun tellsTvsFromPhonesAndTablets() {
        fun tv(tv: Boolean = false, touch: Boolean = true, motion: Boolean = true, phone: Boolean = false) =
            TvMode.looksLikeTv(tv, touch, motion, phone)
        assertTrue(tv(tv = true))
        assertTrue(tv(touch = false))
        assertTrue(tv(motion = false)) // A projector that claims to have a touchscreen.
        assertEquals(false, tv()) // Tablet
        assertEquals(false, tv(phone = true))
    }

    @Test fun takesTheHomeButtonOnlyWhenTheOldHomeScreenAppears() {
        val homes = setOf("maker/.Home")
        val gate = HomeGate()
        assertTrue(gate.opened("maker", ".Home", homes))
        assertEquals(false, gate.opened("maker", ".HdmiInput", homes))
        assertEquals(false, gate.opened("netflix", ".Main", homes))
        // Opened on purpose from Panda: stays, even with the volume bar on top, until something else is opened.
        gate.invite("maker")
        assertEquals(false, gate.opened("maker", ".Home", homes))
        assertEquals(false, gate.opened("com.android.systemui", ".Volume", homes))
        assertEquals(false, gate.opened("maker", ".Home", homes))
        assertEquals(false, gate.opened("netflix", ".Main", homes))
        assertTrue(gate.opened("maker", ".Home", homes))
    }

    @Test fun findsRealSettingsPages() {
        val tv = "com.android.tv.settings/com.android.tv.settings"
        val pages = listOf("$tv.a.AccessibilityShortcutActivity", "$tv.system.AccessibilityActivity", "$tv.MainSettings", "$tv.StubAccessibility")
        assertEquals(listOf("$tv.system.AccessibilityActivity", "$tv.a.AccessibilityShortcutActivity"), PageNames.matching(pages, "accessibility"))
        assertTrue(PageNames.isPlaceholder("com.android.tv.frameworkpackagestubs/.Stubs\$SettingsStub"))
        assertEquals("Accessibility Shortcut", PageNames.title(pages[0]))
    }
}
