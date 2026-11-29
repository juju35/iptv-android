package me.jstephan.iptv.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MacAddressTest {
    @Test
    fun formatsWhileTyped() {
        assertEquals("00:1A:79:AB", MacAddress.format("001a79ab"))
        assertEquals("00:1A:79:AB:CD:EF", MacAddress.format("00-1a-79-ab-cd-ef-99"))
        assertTrue(MacAddress.isValid("00:1A:79:AB:CD:EF"))
        assertFalse(MacAddress.isValid("00:1A:79"))
    }
}
