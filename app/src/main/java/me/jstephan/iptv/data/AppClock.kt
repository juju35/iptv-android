package me.jstephan.iptv.data

import java.util.Calendar

/** The time guides and programmes are shown at: the real one, or a fixed one in the demo mode so its screenshots stay the same. */
object AppClock {
    private const val DEMO_HOUR = 9
    private const val DEMO_MINUTE = 30

    @Volatile
    private var fixedMillis: Long? = null

    fun now(): Long = fixedMillis ?: System.currentTimeMillis()

    /** 9:30 today, the time the screenshots' status bar shows. */
    fun freezeForDemo() {
        fixedMillis = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, DEMO_HOUR)
            set(Calendar.MINUTE, DEMO_MINUTE)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }
}
