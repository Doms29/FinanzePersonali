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
    month, quote?.eurToUsd,
)

/** Riga di un budget: nome, importi, barra colorata (verde, arancione dall'80%, rossa oltre il limite). */

@Composable internal fun BudgetLineView(line: BudgetLine, actions: (@Composable () -> Unit)? = null) {
    val warning = Color(0xFFF5B453); val over = Color(0xFFFF7B82)
    val barColor = when (line.status) { BudgetStatus.OVER -> over; BudgetStatus.WARNING -> warning; BudgetStatus.OK -> Mint }
    val currency = line.budget.currency
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(line.categoryName, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(line.spent?.let { "${money(it, currency)} di ${money(line.budget.amount, currency)}" } ?: "Limite ${money(line.budget.amount, currency)}", color = Muted, fontSize = 12.sp)
            }
            actions?.invoke()
        }
        LinearProgressIndicator({ (line.ratio ?: 0.0).coerceIn(0.0, 1.0).toFloat() }, Modifier.fillMaxWidth().padding(end = if (actions != null) 10.dp else 0.dp).height(8.dp), color = barColor, trackColor = Hairline, strokeCap = androidx.compose.ui.graphics.StrokeCap.Round, gapSize = 0.dp, drawStopIndicator = {})
        Text(
            when {
                line.spent == null -> "Riepilogo sospeso: manca il cambio di riferimento."
                line.status == BudgetStatus.OVER -> "Superato di ${money(-(line.remaining ?: 0.0), currency)}"
                else -> "Restano ${money(line.remaining ?: 0.0, currency)} · ${((line.ratio ?: 0.0) * 100).toInt()}% usato"
            },
            color = when (line.status) { BudgetStatus.OVER -> over; BudgetStatus.WARNING -> warning; BudgetStatus.OK -> Muted }, fontSize = 12.sp,
        )
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun BudgetDialog(data: FinanceData, initial: JsonObject?, onDismiss: () -> Unit, onSave: (String, String?, JsonObject) -> Unit) {
    val itemId = initial?.s("id")
    val used = data.budgets.map { it.s("category_id") }.toSet()
    val choices = data.categories.filter { it.s("kind") in listOf("expense", "both") && (it.s("id") == initial?.s("category_id") || it.s("id") !in used) }
    var categoryId by remember(itemId) { mutableStateOf(initial?.s("category_id") ?: "") }
    var amount by remember(itemId) { mutableStateOf(initial?.d("amount")?.let { String.format(Locale.ITALY, "%.2f", it) } ?: "") }
    var currency by remember(itemId) { mutableStateOf(initial?.s("currency", "EUR") ?: "EUR") }
    var open by remember { mutableStateOf(false) }
    var inputError by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, containerColor = Panel, title = { Text(if (itemId == null) "Nuovo budget mensile" else "Modifica budget", fontWeight = FontWeight.Bold) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (choices.isEmpty()) Text("Crea prima una categoria di uscita, oppure tutte le categorie hanno già un budget.", color = Muted)
            else ExposedDropdownMenuBox(expanded = open && itemId == null, onExpandedChange = { if (itemId == null) open = it }) {
                OutlinedTextField(data.categories.firstOrNull { it.s("id") == categoryId }?.s("name") ?: "Scegli una categoria", {}, Modifier.menuAnchor().fillMaxWidth(), label = { Text("Categoria di uscita") }, readOnly = true, enabled = itemId == null, trailingIcon = { if (itemId == null) ExposedDropdownMenuDefaults.TrailingIcon(open) })
                ExposedDropdownMenu(open && itemId == null, { open = false }) { choices.forEach { c -> DropdownMenuItem(text = { Text(c.s("name")) }, onClick = { categoryId = c.s("id"); open = false }) } }
            }
            OutlinedTextField(amount, { amount = it }, Modifier.fillMaxWidth(), label = { Text("Limite mensile") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Text("Valuta", color = Muted); listOf("EUR", "USD").forEach { code -> FilterChip(selected = currency == code, onClick = { currency = code }, label = { Text(code) }) } }
            Text("Il limite vale per ogni mese. La barra diventa arancione all’80% e rossa quando lo superi.", color = Muted, fontSize = 12.sp)
            if (inputError.isNotBlank()) Text(inputError, color = Color(0xFFFF8288), fontSize = 13.sp)
        }
    }, confirmButton = { TextButton(onClick = {
        // Come parseEuroAmount del sito: con la virgola i punti sono migliaia ("1.250,50"), altrimenti il punto è decimale.
        val raw = amount.trim().replace(" ", "")
        val value = (if (raw.contains(',')) raw.replace(".", "").replace(',', '.') else raw).toDoubleOrNull()
        inputError = ""
        if (categoryId.isBlank()) { inputError = "Scegli la categoria del budget."; return@TextButton }
        if (value == null || value <= 0) { inputError = "Inserisci un importo mensile maggiore di zero."; return@TextButton }
        onSave("budgets", itemId, json("category_id" to categoryId, "amount" to value, "currency" to currency))
    }, enabled = choices.isNotEmpty()) { Text("Salva", color = Mint, fontWeight = FontWeight.Bold) } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla", color = Muted) } })
}
