package it.domss.finanzepersonali

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.JsonObject
import java.time.LocalDate

@Composable internal fun ReportScreen(data: FinanceData, displayCurrency: String, quote: FxQuote?, modifier: Modifier) {
    val month = LocalDate.now().toString().take(7)
    val rows = withoutAdjustments(data.transactions).filter { it.s("occurred_on").startsWith(month) }
    fun converted(row: JsonObject): Double? = convertAmount(row.d("amount"), currencyForAccount(data, row.s("account_id").ifBlank { null }, row.s("currency", "EUR")), displayCurrency, quote)
    val incomeValues = rows.filter { it.s("type") == "income" }.map { converted(it) }
    val expenseValues = rows.filter { it.s("type") == "expense" }.map { converted(it) }
    val income = incomeValues.filterNotNull().sum()
    val expense = expenseValues.filterNotNull().sum()
    val reportSuspended = incomeValues.any { it == null } || expenseValues.any { it == null }
    val trends = remember(data, displayCurrency, quote) { buildTrends(data, displayCurrency, quote, month) }
    LazyColumn(modifier, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Riepilogo $month", color = Muted) }
        item { if (reportSuspended) Text("Cambio non disponibile: report sospeso per evitare totali incompleti.", color = Color(0xFFFFA0A5)) else Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { MetricCard("Entrate", money(income, displayCurrency), Modifier.weight(1f)); MetricCard("Uscite", money(expense, displayCurrency), Modifier.weight(1f)) } }
        if (!reportSuspended) item { MetricCard("Differenza", money(income - expense, displayCurrency), Modifier.fillMaxWidth()) }
        item { Text("Uscite per categoria", fontSize = 18.sp, fontWeight = FontWeight.SemiBold) }
        if (!reportSuspended) items(expandSplits(rows).filter { it.s("type") == "expense" }.groupBy { it.s("category", "Senza categoria") }.map { (category, txs) -> category to txs.sumOf { converted(it) ?: 0.0 } }.sortedByDescending { it.second }) { (category, amount) -> SimpleRow(category, "Questo mese", money(amount, displayCurrency), false) }
        item { Column(Modifier.padding(top = 14.dp)) { Text("ANDAMENTO", color = Mint, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp); Text("Ultimi 12 mesi", fontSize = 18.sp, fontWeight = FontWeight.SemiBold); Text("Tocca o trascina sui grafici per leggere un mese.", color = Muted, fontSize = 12.sp) } }
        if (trends == null) item { Text("Grafici sospesi: manca il cambio online per convertire tutte le valute.", color = Color(0xFFFFA0A5)) }
        else {
            item { TrendCard("Saldo a fine mese", "Saldi iniziali più i movimenti registrati fino a fine mese.") { BalanceTrendChart(trends.balances, displayCurrency) } }
            item { TrendCard("Entrate e uscite", "Totale per mese, giroconti esclusi.") { IncomeExpenseChart(trends.totals, displayCurrency) } }
            item { TrendCard("Uscite per categoria", "${monthLabel(month)} rispetto a ${monthLabel(previousMonth(month))}.") { if (trends.categories.isEmpty()) Text("Nessuna uscita in questi due mesi.", color = Muted) else CategoryComparisonChart(trends.categories, month, previousMonth(month), displayCurrency) } }
        }
    }
}

internal class TrendData(val balances: List<MonthBalance>, val totals: List<MonthTotals>, val categories: List<CategoryComparison>)

/** Serie dei grafici nella valuta di visualizzazione; null se manca il cambio per convertire. */

internal fun buildTrends(data: FinanceData, displayCurrency: String, quote: FxQuote?, endMonth: String): TrendData? {
    val txs = data.transactions.map { tx ->
        val amount = convertAmount(tx.d("amount"), currencyForAccount(data, tx.s("account_id").ifBlank { null }, tx.s("currency", "EUR")), displayCurrency, quote) ?: return null
        TrendTx(tx.s("type"), amount, tx.s("occurred_on"), tx.s("category").ifBlank { null }, isAdjustment(tx))
    }
    // Confronto per categoria: i movimenti divisi contano una riga per parte.
    val categoryTxs = expandSplits(data.transactions).map { tx ->
        val amount = convertAmount(tx.d("amount"), currencyForAccount(data, tx.s("account_id").ifBlank { null }, tx.s("currency", "EUR")), displayCurrency, quote) ?: return null
        TrendTx(tx.s("type"), amount, tx.s("occurred_on"), tx.s("category").ifBlank { null }, isAdjustment(tx))
    }
    val opening = data.accounts.sumOf { a -> convertAmount(a.d("opening_balance"), a.s("currency", "EUR"), displayCurrency, quote) ?: return null }
    val months = lastMonths(endMonth, 12)
    return TrendData(monthEndBalances(opening, txs, months), monthlyIncomeExpense(txs, months), categoryComparison(categoryTxs, endMonth, 6))
}

@Composable internal fun TrendCard(title: String, subtitle: String, content: @Composable ColumnScope.() -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 10.dp))
            content()
        }
    }
}
