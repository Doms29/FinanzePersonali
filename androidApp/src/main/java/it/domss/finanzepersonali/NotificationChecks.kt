package it.domss.finanzepersonali

import java.time.LocalDate
import java.time.YearMonth

/** Una scadenza futura: movimento già registrato o ricorrenza prevista. */
data class UpcomingItem(val date: LocalDate, val description: String, val amount: Double, val currency: String, val income: Boolean)

/** Una notifica da mostrare; [key] serve a non ripeterla. */
data class PlannedNotification(val key: String, val kind: NotificationKind, val title: String, val text: String)
enum class NotificationKind { DUE, NEGATIVE_BALANCE, BUDGET }

/**
 * Saldo previsto a fine mese: saldo di oggi più entrate e meno uscite previste
 * da domani all'ultimo giorno del mese. Null se manca il cambio per convertire.
 */
fun projectMonthEndBalance(balance: Double?, items: List<UpcomingItem>, today: LocalDate, convert: (Double, String) -> Double?): Double? {
    if (balance == null) return null
    val monthEnd = YearMonth.from(today).atEndOfMonth()
    var total = balance
    for (item in items) {
        if (!item.date.isAfter(today) || item.date.isAfter(monthEnd)) continue
        val value = convert(item.amount, item.currency) ?: return null
        total += if (item.income) value else -value
    }
    return total
}

/**
 * Decide quali notifiche inviare oggi. Le chiavi in [alreadySent] evitano i doppioni:
 * - scadenze: una notifica il giorno prima, per data;
 * - saldo negativo: una volta al mese;
 * - budget: una volta al mese all'80% e una volta quando si supera il limite.
 */
fun planNotifications(
    today: LocalDate,
    upcoming: List<UpcomingItem>,
    monthEndBalance: Double?,
    budgets: List<BudgetLine>,
    enabled: Set<NotificationKind>,
    alreadySent: Set<String>,
    format: (Double, String) -> String,
    displayCurrency: String,
): List<PlannedNotification> {
    val out = mutableListOf<PlannedNotification>()
    val month = YearMonth.from(today).toString()

    if (NotificationKind.DUE in enabled) {
        val tomorrow = today.plusDays(1)
        val items = upcoming.filter { it.date == tomorrow }
        val key = "due_$tomorrow"
        if (items.isNotEmpty() && key !in alreadySent) {
            val title = if (items.size == 1) "Domani: ${items[0].description.ifBlank { "scadenza" }}" else "Domani hai ${items.size} scadenze"
            val text = items.joinToString(" · ") { "${it.description.ifBlank { "Movimento" }} ${if (it.income) "+" else "−"}${format(it.amount, it.currency)}" }
            out += PlannedNotification(key, NotificationKind.DUE, title, text)
        }
    }

    if (NotificationKind.NEGATIVE_BALANCE in enabled && monthEndBalance != null && monthEndBalance < 0) {
        val key = "negative_$month"
        if (key !in alreadySent) out += PlannedNotification(key, NotificationKind.NEGATIVE_BALANCE,
            "Saldo previsto sotto zero",
            "A fine mese il saldo previsto è ${format(monthEndBalance, displayCurrency)}. Controlla le uscite in programma.")
    }

    if (NotificationKind.BUDGET in enabled) {
        for (line in budgets) {
            if (line.status == BudgetStatus.OK || line.spent == null) continue
            val key = "budget_${line.budget.id}_${month}_${line.status.name.lowercase()}"
            if (key in alreadySent) continue
            val c = line.budget.currency
            out += if (line.status == BudgetStatus.OVER) PlannedNotification(key, NotificationKind.BUDGET,
                "Budget superato: ${line.categoryName}",
                "Hai speso ${format(line.spent, c)} su ${format(line.budget.amount, c)} (oltre di ${format(-(line.remaining ?: 0.0), c)}).")
            else PlannedNotification(key, NotificationKind.BUDGET,
                "Budget quasi esaurito: ${line.categoryName}",
                "Hai usato il ${((line.ratio ?: 0.0) * 100).toInt()}%: restano ${format(line.remaining ?: 0.0, c)} per questo mese.")
        }
    }
    return out
}
