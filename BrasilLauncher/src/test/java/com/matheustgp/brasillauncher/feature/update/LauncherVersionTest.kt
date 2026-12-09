package com.matheustgp.brasillauncher.feature.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherVersionTest {
    private fun v(text: String) = requireNotNull(LauncherVersion.parse(text)) { text }

    @Test
    fun ordemSemVer() {
        val ordered = listOf("1.0.0-alpha", "1.0.0-beta.1", "1.0.0-beta.2", "1.0.0-beta.10", "1.0.0-rc.1", "1.0.0", "1.0.1", "1.1", "2.0.0")
        for (i in 0 until ordered.size - 1) {
            assertTrue("${ordered[i]} < ${ordered[i + 1]}", v(ordered[i]) < v(ordered[i + 1]))
        }
    }

    @Test
    fun prefixoEPartesFaltando() {
        assertEquals(v("1.0.0"), v("v1.0.0"))
        assertEquals(v("1.1"), v("1.1.0"))
        assertEquals(v("1.0.0+build.5"), v("1.0.0"))
        assertTrue(v("1.0.0-beta.1").isPreRelease)
        assertFalse(v("1.0.0").isPreRelease)
    }

    @Test
    fun textoQueNaoEVersao() {
        assertNull(LauncherVersion.parse("nightly"))
        assertNull(LauncherVersion.parse(""))
        assertNull(LauncherVersion.parse(null))
    }
}
