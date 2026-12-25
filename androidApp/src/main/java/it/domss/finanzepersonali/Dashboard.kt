package it.domss.finanzepersonali

import java.time.LocalDate

internal data class Allowance(val balance: Double?, val available: Double?, val payday: String?, val reserved: Double?, val dues: List<Due> = emptyList(), val paydayName: String = "", /** Già messo da parte per le spese annuali "a fette". */ val setAside: Double = 0.0)

internal data class Due(val date: LocalDate, val amount: Double, val currency: String, val income: Boolean, val recurringId: String? = null, val description: String = "")

internal fun calculateAllowance(data: FinanceData, displayCurrency: String, quote: FxQuote?, today: LocalDate = LocalDate.now()): Allowance {
    val balances = data.accounts.associate { account ->
        val id = account.s("id")
        id to (account.d("opening_balance") + data.transactions.filter { it.s("occurred_on") <= today.toString() }.sumOf { tx -> when {
            tx.s("type") == "transfer" && tx.s("account_id") == id -> -tx.d("amount")
            tx.s("type") == "transfer" && tx.s("to_account_id") == id -> tx.d("amount")
            tx.s("account_id") == id && tx.s("type") == "income" -> tx.d("amount")
            tx.s("account_id") == id && tx.s("type") == "expense" -> -tx.d("amount")
            else -> 0.0
        } })
    }
    val noAccountBalances = data.transactions.filter { it.s("account_id").isBlank() && it.s("type") != "transfer" && it.s("occurred_on") <= today.toString() }
        .groupBy { it.s("currency", "EUR") }.mapValues { (_, rows) -> rows.sumOf { if (it.s("type") == "income") it.d("amount") else -it.d("amount") } }
    val balanceParts = data.accounts.map { account -> convertAmount(balances[account.s("id")] ?: 0.0, account.s("currency", "EUR"), displayCurrency, quote) } +
        noAccountBalances.map { (currency, amount) -> convertAmount(amount, currency, displayCurrency, quote) }
    val balance = if (balanceParts.any { it == null }) null else balanceParts.filterNotNull().sum()
    val due = mutableListOf<Due>()
    data.transactions.forEach { tx ->
        val date = runCatching { LocalDate.parse(tx.s("occurred_on")) }.getOrNull() ?: return@forEach
        if (date > today && tx.s("type") != "transfer") due += Due(date, tx.d("amount"), currencyForAccount(data, tx.s("account_id").ifBlank { null }, tx.s("currency", "EUR")), tx.s("type") == "income", tx.s("recurring_rule_id").ifBlank { null }, tx.s("description"))
    }
    data.recurring.filter { it.b("active") && it.s("type") != "transfer" }.forEach { rule ->
        var date = runCatching { LocalDate.parse(rule.s("next_due")) }.getOrNull() ?: return@forEach
        repeat(400) {
            if (date.isAfter(today.plusYears(1))) return@repeat
            val end = rule.s("end_date")
            if (end.isNotBlank() && date.isAfter(LocalDate.parse(end))) return@repeat
            val exists = data.transactions.any { it.s("recurring_rule_id") == rule.s("id") && it.s("occurred_on") == date.toString() }
            if (date > today && !exists) due += Due(date, rule.d("amount"), currencyForAccount(data, rule.s("account_id").ifBlank { null }, rule.s("currency", "EUR")), rule.s("type") == "income", rule.s("id"), rule.s("description"))
            date = nextRecurringDate(date, rule.s("frequency"), rule.s("day_of_month").toIntOrNull(), rule.s("interval_count").toDoubleOrNull()?.toInt())
        }
    }
    val payday = due.filter { it.income }.minByOrNull { it.date }
    val reservedParts = payday?.let { next -> due.filter { item -> !item.income && item.date <= next.date }.map { item -> convertAmount(item.amount, item.currency, displayCurrency, quote) } }.orEmpty()
    val reserved = if (reservedParts.any { it == null }) null else reservedParts.filterNotNull().sum()
    val asideParts = if (payday == null) emptyList() else data.recurring.map { rule -> convertAmount(setAside(rule, today, payday.date), currencyForAccount(data, rule.s("account_id").ifBlank { null }, rule.s("currency", "EUR")), displayCurrency, quote) }
    val aside = if (asideParts.any { it == null }) null else asideParts.filterNotNull().sum()
    return Allowance(balance, if (balance == null || reserved == null || payday == null || aside == null) null else balance - reserved - aside, payday?.date?.toString(), reserved, due.sortedBy { it.date }, payday?.description.orEmpty(), aside ?: 0.0)
}

