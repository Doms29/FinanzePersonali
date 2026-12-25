package it.domss.finanzepersonali

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.JsonObject
import java.util.Locale

internal fun budgetLinesFor(data: FinanceData, month: String, quote: FxQuote?): List<BudgetLine> = calculateBudgetProgress(
    data.budgets.map { BudgetInput(it.s("id"), it.s("category_id"), it.d("amount"), it.s("currency", "EUR")) },
    data.categories.associate { it.s("id") to it.s("name") },
    expandSplits(withoutAdjustments(data.transactions)).map { BudgetTx(it.s("type"), it.d("amount"), currencyForAccount(data, it.s("account_id").ifBlank { null }, it.s("currency", "EUR")), it.s("occurred_on"), it.s("category_id").ifBlank { null }, it.s("category").ifBlank { null }) },
    month, quote?.eurToUsd, data.categories.filter { it.s("parent_id").isNotEmpty() }.associate { it.s("id") to it.s("parent_id") },
)

/** Riga di un budget: nome, importi, barra colorata (verde, arancione dall'80%, rossa oltre il limite). */

@Composable internal fun BudgetLineView(line: BudgetLine, actions: (@Composable () -> Unit)? = null) {
    val warning = Warning; val over = Danger
    val barColor = when (line.status) { BudgetStatus.OVER -> over; BudgetStatus.WARNING -> warning; BudgetStatus.OK -> Mint }
    val currency = line.budget.currency
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(line.categoryName, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(line.spent?.let { "${cash(it, currency)} di ${cash(line.budget.amount, currency)}" } ?: "Limite ${cash(line.budget.amount, currency)}", color = Muted, fontSize = 12.sp)
            }
            actions?.invoke()
        }
        LinearProgressIndicator({ (line.ratio ?: 0.0).coerceIn(0.0, 1.0).toFloat() }, Modifier.fillMaxWidth().padding(end = if (actions != null) 10.dp else 0.dp).height(8.dp), color = barColor, trackColor = Hairline, strokeCap = androidx.compose.ui.graphics.StrokeCap.Round, gapSize = 0.dp, drawStopIndicator = {})
        Text(
            when {
                line.spent == null -> "Riepilogo sospeso: manca il cambio di riferimento."
                line.status == BudgetStatus.OVER -> "Superato di ${cash(-(line.remaining ?: 0.0), currency)}"
                else -> "Restano ${cash(line.remaining ?: 0.0, currency)} · ${percent(line.ratio ?: 0.0)}% usato"
            },
            color = when (line.status) { BudgetStatus.OVER -> over; BudgetStatus.WARNING -> warning; BudgetStatus.OK -> Muted }, fontSize = 12.sp,
        )
    }
}

@Composable
internal fun BudgetDialog(app: AppModel, item: JsonObject?, onDismiss: () -> Unit) {
    val data = app.data
    val used = data.budgets.map { it.s("category_id") }.toSet()
    val options = categoryOptions(data, "expense").filter { it.first == item?.s("category_id") || it.first !in used }
    var category by remember { mutableStateOf(item?.s("category_id").orEmpty()) }
    var amount by remember { mutableStateOf(item?.d("amount")?.let(::fieldAmount) ?: "") }
    var currency by remember { mutableStateOf(item?.s("currency", "EUR") ?: "EUR") }
    var error by remember { mutableStateOf("") }
    FormDialog(if (item == null) "Nuovo budget mensile" else "Modifica budget", error.ifEmpty { app.error }, app.loading, onDismiss, {
        val value = parseBalance(amount)?.takeIf { it > 0 }
        error = if (category.isEmpty()) "Scegli la categoria." else if (value == null) "Scrivi un importo maggiore di zero." else ""
        if (error.isEmpty()) app.save("budgets", item?.s("id"), json("category_id" to category, "amount" to value, "currency" to currency), onDismiss)
    }, canSave = options.isNotEmpty()) {
        if (options.isEmpty()) Text("Crea prima una categoria di uscita, oppure tutte hanno già un budget.", color = Muted)
        else Dropdown("Categoria", options, category, enabled = item == null) { category = it }
        Field("Limite al mese", amount, true) { amount = it }
        Choices(listOf("EUR" to "Euro", "USD" to "Dollari"), currency) { currency = it }
        Text("Una categoria principale conta anche le sue sottocategorie. La barra diventa arancione all’80% e rossa quando superi il limite.", color = Muted, fontSize = 13.sp)
    }
}
