package it.domss.finanzepersonali

import java.time.LocalDate
import java.time.YearMonth

/**
 * Prossima data di una ricorrenza. Stessa regola del sito (src/lib/recurringDates.ts → addInterval):
 * - settimanale: + 7 × intervallo giorni;
 * - mensile/annuale: + intervallo mesi/anni, sul giorno del mese richiesto
 *   (limitato all'ultimo giorno del mese, es. 31 → 28/29 febbraio).
 */
fun nextRecurringDate(date: LocalDate, frequency: String, dayOfMonth: Int?, intervalCount: Int?): LocalDate {
    val count = (intervalCount ?: 1).coerceAtLeast(1).toLong()
    val day = (dayOfMonth ?: date.dayOfMonth).coerceIn(1, 31)
    val month = when (frequency) {
        "weekly" -> return date.plusWeeks(count)
        "yearly" -> YearMonth.from(date).plusYears(count)
        else -> YearMonth.from(date).plusMonths(count)
    }
    return month.atDay(minOf(day, month.lengthOfMonth()))
}
