package org.astravia.android.domain.work

import java.util.Calendar
import java.util.GregorianCalendar
import java.util.TimeZone

/** Material's calendar represents the selected calendar day at midnight UTC.
 * Preserve the wall date when pairing it with the phone's local time picker. */
data class AutomationDate(val dayUtc: Long, val hour: Int, val minute: Int) {
    fun instant(zone: TimeZone = TimeZone.getDefault()): Long? {
        val day = GregorianCalendar(TimeZone.getTimeZone("UTC")).apply { timeInMillis = dayUtc }
        val local = GregorianCalendar(zone).apply {
            clear()
            isLenient = false
            set(day.get(Calendar.YEAR), day.get(Calendar.MONTH), day.get(Calendar.DAY_OF_MONTH), hour, minute)
        }
        return try {
            local.timeInMillis
        } catch (_: IllegalArgumentException) {
            // A local time inside the daylight-saving gap does not exist.
            null
        }
    }

    companion object {
        fun from(epochMs: Long, zone: TimeZone = TimeZone.getDefault()): AutomationDate {
            val local = GregorianCalendar(zone).apply { timeInMillis = epochMs }
            val day = GregorianCalendar(TimeZone.getTimeZone("UTC")).apply {
                clear()
                set(local.get(Calendar.YEAR), local.get(Calendar.MONTH), local.get(Calendar.DAY_OF_MONTH))
            }
            return AutomationDate(day.timeInMillis, local.get(Calendar.HOUR_OF_DAY), local.get(Calendar.MINUTE))
        }
    }
}
