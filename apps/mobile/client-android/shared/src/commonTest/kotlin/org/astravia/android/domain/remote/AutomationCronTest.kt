package org.astravia.android.domain.remote

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import org.astravia.android.domain.remote.AutomationCron.Field

class AutomationCronTest {
    @Test
    fun expandsListsRangesStepsAndSundayWithoutRewritingOtherFields() {
        val raw = "  */15  8-12/2,18 \t1,15 1-3,7 5-7  "
        val plan = assertNotNull(AutomationCron.parse(raw))
        assertEquals(true, plan.matchesEitherDay)
        assertEquals(setOf(0, 15, 30, 45), plan.selection(Field.Minute))
        assertEquals(setOf(8, 10, 12, 18), plan.selection(Field.Hour))
        assertEquals(setOf(1, 15), plan.selection(Field.Day))
        assertEquals(setOf(1, 2, 3, 7), plan.selection(Field.Month))
        assertEquals(setOf(5, 6, 0), plan.selection(Field.Weekday))
        assertEquals(raw, plan.replacing(Field.Weekday, setOf(0, 5, 6)))
        assertEquals("  */15  6,7,9-11 \t1,15 1-3,7 5-7  ", plan.replacing(Field.Hour, setOf(11, 10, 7, 9, 6)))
        assertEquals("  *  8-12/2,18 \t1,15 1-3,7 5-7  ", plan.replacing(Field.Minute, emptySet()))
        assertEquals(setOf(5, 25, 45), AutomationCron.parse("5/20 9 * * 7")?.selection(Field.Minute))
    }

    @Test
    fun keepsTextOnlyFieldsAndRejectsIncompleteOrInvalidPickerValues() {
        for (input in listOf("", "1 2 3 4", "0 1 2 3 4 5")) assertNull(AutomationCron.parse(input))
        for (day in listOf("L", "15W", "?", "0", "1-32", "9-1", "*/0", "3,,5", "2,", "1/")) {
            val plan = assertNotNull(AutomationCron.parse("0 9 $day * MON#2"))
            assertNull(plan.selection(Field.Day))
            assertNull(plan.replacing(Field.Day, setOf(1)))
            assertNull(plan.selection(Field.Weekday))
            assertEquals("0 9 $day 2 MON#2", plan.replacing(Field.Month, setOf(2)))
        }
        val plan = assertNotNull(AutomationCron.parse("* * * * *"))
        assertEquals(false, plan.matchesEitherDay)
        for (field in Field.entries) {
            assertEquals(emptySet(), plan.selection(field))
            assertNull(plan.replacing(field, setOf(field.values.last + 1)))
            assertNull(plan.replacing(field, setOf(field.values.first - 1)))
            val text = assertNotNull(plan.replacing(field, field.values.toSet()))
            assertEquals(field.values.toSet(), AutomationCron.parse(text)?.selection(field))
        }
    }
}
