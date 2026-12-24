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

    @Test fun editingKeepsTheUsualDay() {
        fun day(date: String, old: String?, oldDay: Int?, freq: String = "monthly", oldFreq: String? = "monthly") = usualDayOfMonth(LocalDate.parse(date), freq, old, oldFreq, oldDay)
        org.junit.Assert.assertEquals(31, day("2027-02-28", "2027-02-28", 31)) // modifica a febbraio, data invariata
        org.junit.Assert.assertEquals(31, day("2027-02-28", "2027-01-31", 31)) // data spostata a fine febbraio
        org.junit.Assert.assertEquals(27, day("2026-12-24", "2026-12-24", 27)) // data una tantum scelta sul sito
        org.junit.Assert.assertEquals(15, day("2027-02-15", "2027-02-28", 31)) // giorno cambiato davvero
        org.junit.Assert.assertEquals(28, day("2027-02-28", "2027-02-28", 1, oldFreq = "weekly"))
        org.junit.Assert.assertEquals(10, day("2027-02-10", null, null, oldFreq = null)) // nuova ricorrenza
    }
}
