package it.domss.finanzepersonali

import androidx.compose.foundation.background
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
import com.google.gson.JsonObject
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState

@Composable internal fun MovementList(data: FinanceData, filters: TxFilters, onFilters: (TxFilters) -> Unit, modifier: Modifier, onEdit: (JsonObject) -> Unit, onDelete: (JsonObject) -> Unit, onReceipt: (JsonObject) -> Unit = {}) {
    if (data.transactions.isEmpty()) { EmptyState("Nessun movimento", "Aggiungi entrate e uscite con il pulsante +.", modifier); return }
    val rows = remember(data.transactions, filters) { filterTransactions(data.transactions, filters) }
    Column(modifier) {
        MovementFilterBar(data, filters, onFilters, rows.size)
        if (rows.isEmpty()) EmptyState("Nessun movimento trovato", "Prova a cambiare la ricerca o i filtri.", Modifier.weight(1f))
        else LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) { items(rows, key = { it.s("id") }) { TransactionRow(it, data, onEdit = { onEdit(it) }, onDelete = { onDelete(it) }, onReceipt = { onReceipt(it) }) } }
    }
}

/** Ricerca e filtri come sul sito: testo, tipo, conto, mese, categoria. */
@Composable private fun MovementFilterBar(data: FinanceData, filters: TxFilters, onFilters: (TxFilters) -> Unit, count: Int) {
    val months = remember(data.transactions) { movementMonths(data.transactions) }
    val legacy = remember(data.transactions) { legacyCategoryNames(data.transactions) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        OutlinedTextField(filters.search, { onFilters(filters.copy(search = it)) }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(14.dp),
            placeholder = { Text("Cerca descrizione, categoria o note", color = Muted) },
            leadingIcon = { Icon(Icons.Default.Search, null, tint = Muted) },
            trailingIcon = { if (filters.search.isNotEmpty()) IconButton(onClick = { onFilters(filters.copy(search = "")) }) { Icon(Icons.Default.Close, "Cancella ricerca", tint = Muted) } })
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterMenu("Tipo", filters.type, listOf("all" to "Tutti i tipi", "income" to "Entrate", "expense" to "Uscite", "transfer" to "Giroconti")) { onFilters(filters.copy(type = it)) }
            FilterMenu("Conto", filters.account, listOf("all" to "Tutti i conti") + data.accounts.map { it.s("id") to it.s("name") }) { onFilters(filters.copy(account = it)) }
            FilterMenu("Mese", filters.month, listOf("all" to "Tutti i mesi") + months.map { it to fullMonthName(it) }) { onFilters(filters.copy(month = it)) }
            FilterMenu("Categoria", filters.category, listOf("all" to "Tutte le categorie") + data.categories.map { it.s("id") to it.s("name") } + legacy.map { LEGACY_CATEGORY_PREFIX + it to "$it (storica)" }) { onFilters(filters.copy(category = it)) }
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(if (count == 1) "1 movimento" else "$count movimenti", color = Muted, fontSize = 12.sp)
            if (filters.isActive) TextButton(onClick = { onFilters(TxFilters()) }) { Text("Azzera filtri", color = Mint) }
        }
    }
}

@Composable private fun FilterMenu(label: String, selected: String, options: List<Pair<String, String>>, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(selected = selected != "all", onClick = { open = true },
            label = { Text(if (selected == "all") label else options.firstOrNull { it.first == selected }?.second ?: label, maxLines = 1) },
            trailingIcon = { Icon(Icons.Default.ArrowDropDown, null, Modifier.size(18.dp)) })
        DropdownMenu(open, onDismissRequest = { open = false }, modifier = Modifier.heightIn(max = 360.dp)) {
            options.forEach { (value, text) ->
                DropdownMenuItem(text = { Text(text) }, onClick = { onSelect(value); open = false },
                    trailingIcon = { if (value == selected) Icon(Icons.Default.Check, null, tint = Mint) })
            }
        }
    }
}

private fun fullMonthName(month: String): String = runCatching {
    YearMonth.parse(month).format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ITALIAN)).replaceFirstChar { it.uppercase() }
}.getOrDefault(month)

@Composable internal fun TransactionRow(tx: JsonObject, data: FinanceData, onEdit: (() -> Unit)? = null, onDelete: (() -> Unit)? = null, onReceipt: (() -> Unit)? = null) {
    val income = tx.s("type") == "income"; val transfer = tx.s("type") == "transfer"
    val tint = if (income) Mint else if (transfer) Muted else Color(0xFFFF8288)
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(17.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (income) Icons.Default.ArrowDownward else if (transfer) Icons.Default.SwapHoriz else Icons.Default.ArrowUpward, null, tint = tint, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(13.dp)); Column(Modifier.weight(1f)) { Text(tx.s("description", "Movimento"), fontWeight = FontWeight.SemiBold); Text("${formatDate(tx.s("occurred_on"))} · ${validSplits(tx)?.let(::splitCategoriesLabel) ?: tx.s("category", "Senza categoria")}" + tx.s("source_label").let { if (it.isBlank()) "" else " · $it" }, color = Muted, fontSize = 12.sp) }
            Text((if (income) "+" else if (transfer) "↔ " else "−") + money(tx.d("amount"), currencyForAccount(data, tx.s("account_id").ifBlank { null }, tx.s("currency", "EUR"))), color = tint, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            if (onReceipt != null && tx.s("receipt_path").isNotEmpty()) IconButton(onClick = onReceipt) { Icon(Icons.Default.ReceiptLong, "Vedi scontrino", tint = Muted) }
            if (onEdit != null) IconButton(onClick = onEdit) { Icon(Icons.Default.Edit, "Modifica movimento", tint = Muted) }
            if (onDelete != null) IconButton(onClick = onDelete) { Icon(Icons.Default.DeleteOutline, "Elimina movimento", tint = Color(0xFFFF8288)) }
        }
    }
}

@Composable internal fun AccountList(data: FinanceData, modifier: Modifier, onEdit: (JsonObject) -> Unit, onDelete: (JsonObject) -> Unit) {
    if (data.accounts.isEmpty()) { EmptyState("Nessun conto", "Aggiungi i conti che vuoi tenere sotto controllo.", modifier); return }
    LazyColumn(modifier, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(data.accounts, key = { it.s("id") }) { account ->
            val total = account.d("opening_balance") + data.transactions.sumOf { tx ->
                if (tx.s("occurred_on") > LocalDate.now().toString()) 0.0 else when {
                    tx.s("type") == "transfer" && tx.s("account_id") == account.s("id") -> -tx.d("amount")
                    tx.s("type") == "transfer" && tx.s("to_account_id") == account.s("id") -> tx.d("amount")
                    tx.s("account_id") == account.s("id") && tx.s("type") == "income" -> tx.d("amount")
                    tx.s("account_id") == account.s("id") && tx.s("type") == "expense" -> -tx.d("amount")
                    else -> 0.0
                }
            }
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(19.dp)) { Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Default.AccountBalanceWallet, null, tint = Mint); Spacer(Modifier.width(10.dp)); Column(Modifier.weight(1f)) { Text(account.s("name") + " · " + account.s("currency", "EUR"), fontWeight = FontWeight.SemiBold); Text("Saldo iniziale ${money(account.d("opening_balance"), account.s("currency", "EUR"))}", color = Muted, fontSize = 12.sp) }; Text(money(total, account.s("currency", "EUR")), fontWeight = FontWeight.Bold); IconButton(onClick = { onEdit(account) }) { Icon(Icons.Default.Edit, "Modifica conto", tint = Muted) }; IconButton(onClick = { onDelete(account) }) { Icon(Icons.Default.DeleteOutline, "Elimina conto", tint = Color(0xFFFF8288)) } } }
        }
    }
}

@Composable internal fun OtherPages(page: String, data: FinanceData, displayCurrency: String, quote: FxQuote?, hasUnavailableFx: Boolean, modifier: Modifier, onPage: (String) -> Unit, onAddSaving: (JsonObject) -> Unit, onEdit: (String, JsonObject) -> Unit, onDelete: (String, JsonObject) -> Unit, onAccentChange: (String) -> Unit, biometricEnabled: Boolean, onBiometricChange: (Boolean) -> Unit, budgetLines: List<BudgetLine> = emptyList(), onRestartTour: () -> Unit = {}) {
    val pages = listOf("Budget", "Ricorrenze", "Obiettivi", "Report", "Scadenze", "Categorie")
    if (page == "Altro" || page !in pages) {
        var showAccentDialog by remember { mutableStateOf(false) }
        LazyColumn(modifier, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { Box(Modifier.tourTarget("settings:updates")) { AppUpdateCenter() } }
            item { Box(Modifier.tourTarget("settings:security")) { BiometricSettingCard(biometricEnabled, onBiometricChange) } }
            item { Card(onClick = onRestartTour, colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) { Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Default.School, null, tint = Mint); Spacer(Modifier.width(10.dp)); Column(Modifier.weight(1f)) { Text("Rivedi la guida", fontWeight = FontWeight.SemiBold); Text("Il giro dell'app che compare al primo accesso", color = Muted, fontSize = 12.sp) }; Icon(Icons.Default.ChevronRight, null, tint = Muted) } } }
            item { NotificationSettingsCard() }
            item { BackupCard(data) }
            item { Card(onClick = { showAccentDialog = true }, colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) { Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { Icon(Icons.Default.Palette, null, tint = Mint); Column(Modifier.weight(1f)) { Text("Colore d’accento", fontSize = 16.sp, fontWeight = FontWeight.SemiBold); Text("Personalizza pulsanti e dettagli", color = Muted, fontSize = 12.sp) }; Box(Modifier.size(25.dp).background(Mint, RoundedCornerShape(50))) } } }
            items(pages) { label -> Card(onClick = { onPage(label) }, colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) { Row(Modifier.fillMaxWidth().padding(18.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) { Text(label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold); Icon(Icons.Default.ChevronRight, null, tint = Mint) } } }
        }
        if (showAccentDialog) AccentColorDialog(accentHex(Mint), onDismiss = { showAccentDialog = false }, onApply = { onAccentChange(it); showAccentDialog = false })
        return
    }
    when (page) {
        "Budget" -> if (budgetLines.isEmpty()) EmptyState("Nessun budget", "Tocca + per fissare un limite mensile a una categoria di uscita.", modifier) else LazyColumn(modifier, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { Text("Mese corrente · arancione dall’80%, rosso oltre il limite", color = Muted, fontSize = 12.sp) }
            items(budgetLines, key = { it.budget.id }) { line ->
                val item = data.budgets.firstOrNull { it.s("id") == line.budget.id }
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 14.dp)) {
                        BudgetLineView(line, actions = { if (item != null) RecordActions(onEdit = { onEdit("budgets", item) }, onDelete = { onDelete("budgets", item) }) })
                    }
                }
            }
        }
        "Ricorrenze" -> if (data.recurring.isEmpty()) EmptyState("Nessuna ricorrenza", "Aggiungi stipendio e pagamenti mensili.", modifier) else LazyColumn(modifier, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { items(data.recurring, key = { it.s("id") }) { r -> SimpleRow(r.s("description"), "Ogni ${r.s("interval_count", "1")} ${when (r.s("frequency")) { "weekly" -> if (r.s("interval_count", "1") == "1") "settimana" else "settimane"; "monthly" -> if (r.s("interval_count", "1") == "1") "mese" else "mesi"; else -> if (r.s("interval_count", "1") == "1") "anno" else "anni" }} · Prossima ricorrenza: ${formatDate(r.s("next_due"))}", money(r.d("amount"), currencyForAccount(data, r.s("account_id").ifBlank { null }, r.s("currency", "EUR"))), r.s("type") == "income", onEdit = { onEdit("recurring_rules", r) }, onDelete = { onDelete("recurring_rules", r) }) } }
        "Obiettivi" -> if (data.goals.isEmpty()) EmptyState("Nessun obiettivo", "Crea un traguardo e segui i tuoi risparmi.", modifier) else LazyColumn(modifier, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { items(data.goals, key = { it.s("id") }) { g -> val progress = (g.d("current_amount") / g.d("target_amount").coerceAtLeast(.01)).coerceIn(0.0, 1.0); val goalCurrency = g.s("currency", "EUR"); Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) { Column(Modifier.fillMaxWidth().padding(17.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text(g.s("name"), fontWeight = FontWeight.SemiBold); Text("${(progress * 100).toInt()}%", color = Mint) }; LinearProgressIndicator({ progress.toFloat() }, Modifier.fillMaxWidth(), color = Mint, trackColor = Hairline); Text("${money(g.d("current_amount"), goalCurrency)} di ${money(g.d("target_amount"), goalCurrency)}", color = Muted, fontSize = 13.sp); Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) { TextButton(onClick = { onAddSaving(g) }) { Icon(Icons.Default.Add, null, tint = Mint); Spacer(Modifier.width(6.dp)); Text("Aggiungi risparmio", color = Mint) }; RecordActions(onEdit = { onEdit("savings_goals", g) }, onDelete = { onDelete("savings_goals", g) }) } } } } }
        "Report" -> ReportScreen(data, displayCurrency, quote, modifier)
        "Scadenze" -> { val rows = data.recurring.filter { it.b("active") }.sortedBy { it.s("next_due") }; if (rows.isEmpty()) EmptyState("Nessuna ricorrenza", "Le prossime ricorrenze appariranno qui.", modifier) else LazyColumn(modifier, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { items(rows, key = { it.s("id") }) { r -> SimpleRow(r.s("description"), "Prossima ricorrenza: ${formatDate(r.s("next_due"))}", money(r.d("amount"), currencyForAccount(data, r.s("account_id").ifBlank { null }, r.s("currency", "EUR"))), r.s("type") == "income", onEdit = { onEdit("recurring_rules", r) }, onDelete = { onDelete("recurring_rules", r) }) } } }
        "Categorie" -> if (data.categories.isEmpty()) EmptyState("Nessuna categoria", "Aggiungi categorie per organizzare i movimenti.", modifier) else LazyColumn(modifier, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) { items(data.categories, key = { it.s("id") }) { c -> SimpleRow(c.s("name"), c.s("kind"), "", false, onEdit = { onEdit("categories", c) }, onDelete = { onDelete("categories", c) }) } }
    }
}

@Composable internal fun SimpleRow(title: String, subtitle: String, value: String, income: Boolean, onEdit: (() -> Unit)? = null, onDelete: (() -> Unit)? = null) { Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(17.dp)) { Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(title, fontWeight = FontWeight.SemiBold); Text(subtitle, color = Muted, fontSize = 12.sp) }; if (value.isNotEmpty()) Text((if (income) "+" else "−") + value, color = if (income) Mint else Color(0xFFFF8288), fontWeight = FontWeight.Bold); if (onEdit != null && onDelete != null) RecordActions(onEdit, onDelete) } } }

@Composable internal fun RecordActions(onEdit: () -> Unit, onDelete: () -> Unit) { Row { IconButton(onClick = onEdit, modifier = Modifier.size(40.dp)) { Icon(Icons.Default.Edit, "Modifica", tint = Muted, modifier = Modifier.size(19.dp)) }; IconButton(onClick = onDelete, modifier = Modifier.size(40.dp)) { Icon(Icons.Default.DeleteOutline, "Elimina", tint = Color(0xFFFF8288), modifier = Modifier.size(19.dp)) } } }

@Composable internal fun EmptyState(title: String, detail: String, modifier: Modifier) { Column(modifier.fillMaxSize().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) { Icon(Icons.Default.Inbox, null, tint = Muted, modifier = Modifier.size(40.dp)); Spacer(Modifier.height(12.dp)); Text(title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold); Spacer(Modifier.height(6.dp)); Text(detail, color = Muted) } }

@Composable internal fun NoticeCard(text: String, isError: Boolean, dismiss: () -> Unit) { Surface(color = if (isError) Color(0xFF4A202A) else Color(0xFF1E382E), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) { Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) { Text(text, color = if (isError) Color(0xFFFFA0A5) else Mint, modifier = Modifier.weight(1f), fontSize = 13.sp); IconButton(onClick = dismiss, modifier = Modifier.size(28.dp)) { Icon(Icons.Default.Close, "Chiudi", tint = Muted) } } } }
