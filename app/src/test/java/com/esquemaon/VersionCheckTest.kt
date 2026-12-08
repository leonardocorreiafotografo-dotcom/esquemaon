package com.esquemaon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionCheckTest {
    @Test fun leVersionJson() {
        val v = VersionCheck.parse("""{"code":3,"name":"0.3.0"}""")
        assertEquals(3, v?.first)
        assertEquals("0.3.0", v?.second)
    }

    @Test fun rejeitaJsonInvalido() {
        assertNull(VersionCheck.parse(null))
        assertNull(VersionCheck.parse("lixo"))
        assertNull(VersionCheck.parse("""{"name":"x"}"""))
        assertNull(VersionCheck.parse("""{"code":0}"""))
    }

    @Test fun soAtualizaSeForMaisNova() {
        assertTrue(VersionCheck.isNewer(2, 1))
        assertFalse(VersionCheck.isNewer(1, 1))
        assertFalse(VersionCheck.isNewer(1, 2))
    }
}
