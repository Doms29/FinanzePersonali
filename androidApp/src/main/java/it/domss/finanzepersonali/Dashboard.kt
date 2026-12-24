package it.domss.finanzepersonali

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate

internal data class Allowance(val balance: Double?, val available: Double?, val payday: String?, val reserved: Double?, val dues: List<Due> = emptyList(), val paydayName: String = "")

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
    return Allowance(balance, if (balance == null || reserved == null || payday == null) null else balance - reserved, payday?.date?.toString(), reserved, due.sortedBy { it.date }, payday?.description.orEmpty())
}

@Composable
internal fun Dashboard(data: FinanceData, allowance: Allowance, displayCurrency: String, hasUnavailableFx: Boolean, modifier: Modifier, onOpen: (String) -> Unit, onRefresh: () -> Unit, budgets: List<BudgetLine> = emptyList(), pendingPayments: Int = 0) {
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Card(Modifier.tourTarget("allowance"), colors = CardDefaults.cardColors(containerColor = Color(0xFF17362F)), shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.fillMaxWidth().padding(22.dp)) {
                    Text("PUOI SPENDERE", color = Mint, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                    Spacer(Modifier.height(10.dp)); Text(allowance.available?.let { money(it, displayCurrency) } ?: "—", fontSize = 38.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp)); Text(if (hasUnavailableFx) "Riepilogo sospeso: manca il cambio online per convertire tutte le valute." else if (allowance.payday != null && allowance.reserved != null) "Fino alla prossima entrata prevista: ${allowance.paydayName.ifBlank { "entrata" }}, il ${formatDate(allowance.payday)}. Sono già tolti ${money(allowance.reserved, displayCurrency)} di uscite previste." else "Aggiungi una ricorrenza di entrata per stimare quanto resta fino alla prossima entrata.", color = Color(0xFFD4E4D9), fontSize = 14.sp)
                    Spacer(Modifier.height(14.dp)); HorizontalDivider(color = Mint.copy(alpha = .18f)); Spacer(Modifier.height(12.dp)); Text("Saldo totale di oggi: ${allowance.balance?.let { money(it, displayCurrency) } ?: "—"}", color = Color(0xFFD4E4D9), fontSize = 13.sp)
                }
            }
        }
        if (pendingPayments > 0) item { PendingPaymentsCard(pendingPayments) { onOpen("Da confermare") } }
        if (budgets.isNotEmpty()) item {
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) { Text("Budget del mese", fontSize = 18.sp, fontWeight = FontWeight.SemiBold); TextButton(onClick = { onOpen("Budget") }) { Text("Gestisci", color = Mint) } }
                    budgets.take(4).forEach { BudgetLineView(it) }
                    if (budgets.size > 4) Text("Altri ${budgets.size - 4} budget nella pagina Budget", color = Muted, fontSize = 12.sp)
                }
            }
        }
        item { Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { MetricCard("Conti", data.accounts.size.toString(), Modifier.weight(1f)); MetricCard("Obiettivi", data.goals.size.toString(), Modifier.weight(1f)) } }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) { Text("Prossime entrate e uscite", modifier = Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.SemiBold); TextButton(onClick = { onOpen("Scadenze") }) { Text("Vedi tutto", color = Mint) } }
                    val due = data.recurring.filter { it.b("active") }.sortedBy { it.s("next_due") }.take(4)
                    if (due.isEmpty()) Text("Nessuna scadenza in programma", color = Muted) else due.forEach { r -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(r.s("description")); Text(formatDate(r.s("next_due")), color = Muted, fontSize = 12.sp) }; Text(signedAmount(r.s("type"), money(r.d("amount"), currencyForAccount(data, r.s("account_id").ifBlank { null }, r.s("currency", "EUR")))), color = if (r.s("type") == "income") Mint else if (r.s("type") == "expense") Color(0xFFFF8288) else Muted, fontSize = 14.sp) } }
                }
            }
        }
        item { Text("Attività recente", fontSize = 18.sp, fontWeight = FontWeight.SemiBold) }
        items(data.transactions.take(5), key = { it.s("id") }) { TransactionRow(it, data) }
        item { OutlinedButton(onClick = onRefresh, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Sync, null); Spacer(Modifier.width(8.dp)); Text("Aggiorna dati") } }
    }
}

@Composable internal fun MetricCard(title: String, value: String, modifier: Modifier) { Card(modifier, colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) { Column(Modifier.padding(16.dp)) { Text(title, color = Muted); Spacer(Modifier.height(7.dp)); Text(value, fontSize = 25.sp, fontWeight = FontWeight.Bold) } } }
