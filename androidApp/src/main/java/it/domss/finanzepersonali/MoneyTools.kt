package it.domss.finanzepersonali

import com.google.gson.JsonObject
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs

/**
 * Strumenti della 3.0: trova la differenza, quanto al giorno, "me lo posso permettere?", rate con una fine,
 * spese annuali a fette, soldi con le persone, controllo dei contanti.
 * Stesse regole del sito (src/lib/moneyTools.ts), verificate da shared-tests/version-3.json.
 */
private fun norm(value: String) = value.lowercase(Locale.ITALIAN).replace(Regex("\\s+"), " ").trim()

// Trova la differenza -------------------------------------------------------------------------------

/** OTHER_ACCOUNT: è sull'altro conto, forse va qui. WRONG_ACCOUNT: è qui, forse va altrove. DUPLICATE: sembra scritto due volte. */
internal enum class SuspectReason { DUPLICATE, OTHER_ACCOUNT, WRONG_ACCOUNT }
internal data class Suspect(val tx: JsonObject, val reason: SuspectReason, /** Quanto resterebbe da spiegare. */ val left: Double)
internal data class DifferenceReport(val difference: Double, val since: String, val suspects: List<Suspect>, val rows: List<JsonObject>)

/**
 * Perché il saldo dell'app è diverso da quello reale. difference > 0: hai più soldi di quanto dice l'app.
 * Guarda i movimenti dall'ultimo allineamento (o gli ultimi 30 giorni): quelli prima sono già compensati.
 * Un movimento è sospetto se sistemandolo la differenza sparisce o quasi (resta al massimo 5, e meno della metà).
 */
internal fun findDifference(accountId: String, current: Double, actual: Double, transactions: List<JsonObject>, today: LocalDate): DifferenceReport {
    val diff = cents(actual) - cents(current)
    val newest = compareByDescending<JsonObject> { it.s("occurred_on") }.thenByDescending { it.s("created_at") }
    val aligned = transactions.filter { isAdjustment(it) && it.s("account_id") == accountId }.sortedWith(newest).firstOrNull()
    val since = aligned?.s("occurred_on") ?: today.minusDays(30).toString()
    val recent = transactions.filter { !isAdjustment(it) && it.s("occurred_on") <= today.toString() }.filter {
        if (aligned != null && aligned.s("created_at").isNotEmpty() && it.s("created_at").isNotEmpty()) it.s("created_at") > aligned.s("created_at")
        else it.s("occurred_on") >= since
    }.sortedWith(newest)

    val suspects = mutableListOf<Suspect>()
    fun add(tx: JsonObject, reason: SuspectReason, change: Long) {
        val left = diff - change
        if (abs(left) <= 500 && abs(left) * 2 < abs(diff)) suspects += Suspect(tx, reason, left / 100.0)
    }
    if (diff != 0L) {
        val seen = mutableSetOf<String>()
        for (t in recent) {
            if (t.s("type") == "transfer") continue
            val effect = if (t.s("type") == "income") cents(t.d("amount")) else -cents(t.d("amount"))
            if (t.s("account_id") != accountId) { add(t, SuspectReason.OTHER_ACCOUNT, effect); continue }
            val repeated = !seen.add(listOf(norm(t.s("description")), t.s("type"), cents(t.d("amount")), t.s("occurred_on")).joinToString("|"))
            add(t, if (repeated) SuspectReason.DUPLICATE else SuspectReason.WRONG_ACCOUNT, -effect)
        }
    }
    suspects.sortWith(compareBy<Suspect> { abs(it.left) }.thenBy { it.reason.ordinal }.thenByDescending { it.tx.s("occurred_on") })
    return DifferenceReport(diff / 100.0, since, suspects, recent.filter { it.s("account_id") == accountId || it.s("to_account_id") == accountId })
}

// Puoi spendere --------------------------------------------------------------------------------------

/** Quanto fa al giorno da oggi fino al giorno prima della prossima entrata (almeno un giorno). */
internal fun perDay(amount: Double, today: LocalDate, nextIncome: LocalDate): Double =
    if (amount <= 0) 0.0 else Math.floorDiv(cents(amount), ChronoUnit.DAYS.between(today, nextIncome).coerceAtLeast(1)) / 100.0

internal enum class AffordLevel { YES, TIGHT, NO }
internal data class Affordability(val left: Double, val perDay: Double, val level: AffordLevel)

/** "Me lo posso permettere?": TIGHT se dopo resta meno di un quarto di quello che c'era prima. */
internal fun canAfford(available: Double, price: Double, today: LocalDate, nextIncome: LocalDate): Affordability {
    val left = (cents(available) - cents(price)) / 100.0
    return Affordability(left, perDay(left, today, nextIncome), if (left < 0) AffordLevel.NO else if (left < available / 4) AffordLevel.TIGHT else AffordLevel.YES)
}

// Ricorrenze -----------------------------------------------------------------------------------------

private fun JsonObject.interval() = d("interval_count", 1.0).toInt().coerceAtLeast(1)
private fun nextDue(rule: JsonObject, date: LocalDate) = nextRecurringDate(date, rule.s("frequency"), rule.d("day_of_month", 1.0).toInt(), rule.interval())
private fun JsonObject.date(key: String): LocalDate? = runCatching { LocalDate.parse(s(key)) }.getOrNull()

internal data class Instalments(val count: Int, val total: Double, val last: LocalDate)

/** Rate che mancano (compresa la prossima), quanto resta da pagare e data dell'ultima. Null senza data di fine. */
internal fun instalmentsLeft(rule: JsonObject): Instalments? {
    val end = rule.date("end_date") ?: return null
    var due = rule.date("next_due") ?: return null
    if (!rule.b("active") || due > end) return null
    var count = 0
    var last = due
    while (due <= end && count < 600) { count++; last = due; due = nextDue(rule, due) }
    return Instalments(count, cents(rule.d("amount")) * count / 100.0, last)
}

/** Data dell'ultima rata sapendo quante ne mancano (compresa la prossima). */
internal fun endDateForInstalments(rule: JsonObject, count: Int): LocalDate? {
    var due = rule.date("next_due") ?: return null
    repeat(count.coerceIn(1, 600) - 1) { due = nextDue(rule, due) }
    return due
}

/** Mesi tra una volta e l'altra; null per le ricorrenze settimanali o mensili, che non si dividono. */
internal fun spreadMonths(frequency: String, interval: Int): Int? =
    when (frequency) { "yearly" -> 12 * interval.coerceAtLeast(1); "monthly" -> interval.coerceAtLeast(1); else -> 0 }.takeIf { it >= 2 }

/** Quota mensile da mettere da parte. */
internal fun monthlyShare(rule: JsonObject): Double? = spreadMonths(rule.s("frequency"), rule.interval())?.let { (cents(rule.d("amount")) + it - 1) / it / 100.0 }

/**
 * Quanto dovrebbe essere già da parte per una spesa "a fette". Cresce con i giorni passati dall'ultima volta.
 * Zero se la spesa cade entro la prossima entrata: in quel caso "Puoi spendere" la toglie già tutta.
 */
internal fun setAside(rule: JsonObject, today: LocalDate, nextIncome: LocalDate?): Double {
    val months = spreadMonths(rule.s("frequency"), rule.interval()) ?: return 0.0
    if (!rule.b("active") || !rule.b("spread_monthly") || rule.s("type") != "expense") return 0.0
    val due = rule.date("next_due") ?: return 0.0
    if (due <= today || rule.date("end_date")?.let { due > it } == true || nextIncome != null && due <= nextIncome) return 0.0
    val start = YearMonth.from(due).minusMonths(months.toLong()).atDay(1)
    val total = ChronoUnit.DAYS.between(start, due)
    val passed = ChronoUnit.DAYS.between(start, today).coerceIn(0, total)
    return Math.round(cents(rule.d("amount")) * passed / total.toDouble()) / 100.0
}

// Soldi con le persone -------------------------------------------------------------------------------

internal data class DebtProgress(val paid: Double, val left: Double, val done: Boolean)

/** Restituito finora: uscite collegate se devo io, entrate collegate se devono a me. */
internal fun debtProgress(debt: JsonObject, transactions: List<JsonObject>): DebtProgress {
    val type = if (debt.s("direction") == "i_owe") "expense" else "income"
    val paid = transactions.filter { it.s("person_debt_id") == debt.s("id") && it.s("type") == type }.sumOf { cents(it.d("amount")) }
    val left = (cents(debt.d("amount")) - paid).coerceAtLeast(0)
    return DebtProgress(paid / 100.0, left / 100.0, left == 0L)
}

// Promemoria e cestino -------------------------------------------------------------------------------

/** Il controllo dei contanti si propone dopo 7 giorni dall'ultimo (o subito, se non è mai stato fatto). */
internal fun isCashCheckDue(last: LocalDate?, today: LocalDate): Boolean = last == null || ChronoUnit.DAYS.between(last, today) >= 7

internal const val TRASH_DAYS = 30L
/** Giorni per cui un movimento resta nel cestino; 0 = scaduto. */
internal fun trashDaysLeft(deletedOn: LocalDate, today: LocalDate): Long = (TRASH_DAYS - ChronoUnit.DAYS.between(deletedOn, today)).coerceAtLeast(0)
