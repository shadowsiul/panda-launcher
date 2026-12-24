package com.shadowsiul.pandalauncher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DoubleTapTest {
    private val d = DoubleTap(maxTap = 400, maxGap = 300, maxDistance = 100f)

    @Test fun twoQuickTapsCountOnce() {
        assertFalse(d.tap(0, 50, 10f, 10f))
        assertTrue(d.tap(200, 250, 20f, 15f))
        assertFalse("a third tap starts over", d.tap(400, 450, 20f, 15f))
    }

    @Test fun slowOrFarApartTapsDoNot() {
        assertFalse(d.tap(0, 50, 10f, 10f))
        assertFalse(d.tap(500, 550, 10f, 10f))
        assertFalse(d.tap(700, 750, 400f, 10f))
    }

    @Test fun swipeOrHoldInBetweenBreaksIt() {
        assertFalse(d.tap(0, 50, 10f, 10f))
        d.reset()
        assertFalse(d.tap(150, 200, 10f, 10f))
        assertFalse(d.tap(300, 900, 10f, 10f))
        assertFalse(d.tap(1000, 1050, 10f, 10f))
    }
}
