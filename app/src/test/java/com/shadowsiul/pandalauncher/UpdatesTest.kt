package com.shadowsiul.pandalauncher

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class UpdatesTest {
    private val hash = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad" // SHA-256 of "abc"
    private fun json(apk: String = "panda-launcher-v1.8.apk", sha: String = hash) =
        """{"versionCode":10800,"versionName":"1.8","apk":"$apk","size":3,"sha256":"$sha","notes":"New things\n"}"""

    @Test fun readsARelease() =
        assertEquals(Update(10800, "1.8", "panda-launcher-v1.8.apk", 3, hash, "New things"), Update.parse(json()))

    @Test fun refusesBadReleases() {
        assertNull(Update.parse("<html>Not found</html>"))
        assertNull(Update.parse("{}"))
        assertNull(Update.parse(json(apk = "https://elsewhere.example/x.apk")))
        assertNull(Update.parse(json(apk = "../x.apk")))
        assertNull(Update.parse(json(sha = "abc")))
    }

    @Test fun checksOnceADay() {
        val day = 86_400_000L
        assertTrue(UpdateRules.isCheckDue(0, day * 20_000))
        assertFalse(UpdateRules.isCheckDue(day, day * 2 - 1))
        assertTrue(UpdateRules.isCheckDue(day, day * 2))
        assertTrue(UpdateRules.isCheckDue(day * 5, day))
    }

    @Test fun copiesAndHashes() {
        val out = ByteArrayOutputStream()
        assertEquals(hash, UpdateRules.copyHashed(ByteArrayInputStream("abc".toByteArray()), out) { true })
        assertArrayEquals("abc".toByteArray(), out.toByteArray())
    }

    @Test fun stopsWhenCancelled() =
        assertNull(UpdateRules.copyHashed(ByteArrayInputStream(ByteArray(200_000)), ByteArrayOutputStream()) { it < 65_536 })
}
