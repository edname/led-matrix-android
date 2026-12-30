package io.github.edname.ledmatrix.proto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StripTest {
    private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    /** Advertisement of a real CoolLEDU strip (its device number replaced by zeros). */
    @Test fun coolLedU() {
        val s = Strip.identify("CoolLEDU", listOf(hex("ff00000500001800600204")))!!
        assertEquals("CoolLEDU", s.model)
        assertEquals("96×24", s.size)
        assertEquals(Strip.Colors.FULL, s.colors)
        assertEquals(4, s.version)
        assertTrue(s.supported)
    }

    @Test fun longerModelNamesWin() {
        assertEquals("CoolLEDUX", Strip.identify("CoolLEDUX", emptyList())!!.model)
        assertEquals("iLedHatC", Strip.identify("iLedHatC", emptyList())!!.model)
        assertEquals("CoolLED", Strip.identify("CoolLED", emptyList())!!.model)
    }

    @Test fun wideStrip() = assertEquals("512×32", Strip.identify("CoolLEDUX", listOf(hex("ff0000000000200200030a")))!!.size)

    @Test fun shortOrMissingDataHasNoSize() {
        assertNull(Strip.identify("CoolLEDU", listOf(hex("ff00")))!!.size)
        assertNull(Strip.identify("CoolLEDU", emptyList())!!.size)
    }

    @Test fun untestedModelsAreNotControlled() {
        assertFalse(Strip.identify("CoolLEDUX", listOf(hex("ff00000500001800600204")))!!.supported)
        assertFalse(Strip.identify("CoolLEDU", emptyList())!!.supported)       // size unknown
    }

    @Test fun loy() {
        val s = Strip.identify("YS0123456789", emptyList())!!
        assertEquals(Strip.Family.LOY, s.family)
        assertTrue(s.supported)
    }

    @Test fun othersAreNotStrips() {
        assertNull(Strip.identify(null, listOf(hex("ff00000500001800600204"))))
        assertNull(Strip.identify("Headphones", emptyList()))
    }
}
