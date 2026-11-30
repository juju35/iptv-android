package me.jstephan.iptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class AccountInfoTest {
    private fun day(millis: Long?): Triple<Int, Int, Int> {
        val calendar = Calendar.getInstance().apply { timeInMillis = checkNotNull(millis) }
        return Triple(calendar.get(Calendar.YEAR), calendar.get(Calendar.MONTH) + 1, calendar.get(Calendar.DAY_OF_MONTH))
    }

    @Test
    fun readsPortalDates() {
        assertEquals(Triple(2026, 12, 31), day(AccountInfo.date("2026-12-31 23:59:59")))
        assertEquals(Triple(2026, 12, 31), day(AccountInfo.date("2026-12-31")))
        assertEquals(Triple(2026, 12, 31), day(AccountInfo.date("December 31, 2026, 11:59 pm")))
        assertEquals(Triple(2026, 12, 31), day(AccountInfo.date("31.12.2026")))
        assertNotNull(AccountInfo.date("1798675200"))
    }

    @Test
    fun timestampsInMilliseconds() {
        val calendar = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        calendar.timeInMillis = checkNotNull(AccountInfo.date("1798675200"))
        assertEquals(2026, calendar.get(Calendar.YEAR))
    }

    @Test
    fun ignoresWhatIsNoDate() {
        assertNull(AccountInfo.date(null))
        assertNull(AccountInfo.date(""))
        assertNull(AccountInfo.date("0612345678"))
        assertNull(AccountInfo.date("unlimited"))
    }
}
