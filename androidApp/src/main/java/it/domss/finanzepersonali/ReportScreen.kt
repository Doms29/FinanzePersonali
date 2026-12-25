package it.domss.finanzepersonali

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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
        TrendTx(tx.s("type"), amount, tx.s("occurred_on"), categoryOf(tx, data)?.let { mainCategory(data.categories, it.s("id"))?.s("name") } ?: tx.s("category").ifBlank { null }, isAdjustment(tx))
    }
    val opening = data.accounts.sumOf { a -> convertAmount(a.d("opening_balance"), a.s("currency", "EUR"), displayCurrency, quote) ?: return null }
    val months = lastMonths(endMonth, 12)
    return TrendData(monthEndBalances(opening, txs, months), monthlyIncomeExpense(txs, months), categoryComparison(categoryTxs, endMonth, 6))
}

@Composable internal fun TrendCard(title: String, subtitle: String, content: @Composable ColumnScope.() -> Unit) = Panel {
    Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    Text(subtitle, Modifier.padding(bottom = 10.dp), color = Muted, fontSize = 13.sp)
    content()
}
