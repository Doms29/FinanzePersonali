package it.domss.finanzepersonali

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class RecurringDatesTest {
    private fun d(value: String) = LocalDate.parse(value)

    @Test fun monthlyRespectsTheInterval() {
        assertEquals(d("2026-03-15"), nextRecurringDate(d("2026-01-15"), "monthly", 15, 2))
        assertEquals(d("2026-02-15"), nextRecurringDate(d("2026-01-15"), "monthly", 15, 1))
    }

    @Test fun missingIntervalMeansOne() {
        assertEquals(d("2026-02-10"), nextRecurringDate(d("2026-01-10"), "monthly", 10, null))
        assertEquals(d("2026-02-10"), nextRecurringDate(d("2026-01-10"), "monthly", 10, 0))
    }

    @Test fun monthEndIsClampedAndRestored() {
        assertEquals(d("2026-02-28"), nextRecurringDate(d("2026-01-31"), "monthly", 31, 1))
        assertEquals(d("2026-03-31"), nextRecurringDate(d("2026-02-28"), "monthly", 31, 1))
    }

    @Test fun weeklyAndYearlyIntervals() {
        assertEquals(d("2026-01-15"), nextRecurringDate(d("2026-01-01"), "weekly", null, 2))
        assertEquals(d("2029-02-28"), nextRecurringDate(d("2028-02-29"), "yearly", 29, 1))
        assertEquals(d("2028-06-01"), nextRecurringDate(d("2026-06-01"), "yearly", 1, 2))
    }

    @Test fun monthlyIntervalCrossesTheYear() {
        assertEquals(d("2027-02-05"), nextRecurringDate(d("2026-11-05"), "monthly", 5, 3))
    }
}
