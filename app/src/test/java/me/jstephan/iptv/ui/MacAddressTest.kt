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

    @Test
    fun keepsTheDigitsAloneWhileTyped() {
        assertEquals("001A79ABCDEF", MacAddress.digits("00:1a:79:ab:cd:ef"))
        assertEquals("0A", MacAddress.digits("0a:"))
    }

    @Test
    fun theCursorFollowsTheDigitsPastTheColons() {
        // "00:1A:79": after 2 digits the cursor stays before the colon, after 3 it is past it.
        assertEquals(0, MacAddress.shownOffset(0))
        assertEquals(2, MacAddress.shownOffset(2))
        assertEquals(4, MacAddress.shownOffset(3))
        assertEquals(8, MacAddress.shownOffset(6))
        assertEquals(17, MacAddress.shownOffset(12))
        assertEquals(2, MacAddress.digitOffset(3))
        assertEquals(3, MacAddress.digitOffset(4))
        assertEquals(12, MacAddress.digitOffset(17))
    }
}
