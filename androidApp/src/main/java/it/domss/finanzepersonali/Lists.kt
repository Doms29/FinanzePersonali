package it.domss.finanzepersonali

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.JsonObject
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.launch

@Composable internal fun MovementsScreen(app: AppModel, bottom: Dp) {
    val data = app.data
    if (data.transactions.isEmpty()) { EmptyState("Nessun movimento", "Tocca + per registrare entrate e uscite."); return }
    val rows = remember(data.transactions, app.filters, data.categories) { filterTransactions(data.transactions, app.filters, data.categories) }
    val days = remember(rows) { rows.groupBy { it.s("occurred_on") }.toList() }
    val today = LocalDate.now()
    val view = LocalView.current
    Column(Modifier.fillMaxSize()) {
        FilterBar(app, rows.size)
        if (rows.isEmpty()) EmptyState("Nessun movimento trovato", "Prova a cambiare la ricerca o i filtri.")
        else LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, bottom)) {
            days.forEach { (day, list) ->
                item(key = "day$day") { Text(runCatching { relativeDay(LocalDate.parse(day), today) }.getOrDefault(day), Modifier.padding(top = 14.dp, bottom = 6.dp, start = 4.dp), color = Muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
                items(list, key = { it.s("id") }) { tx ->
                    SwipeRow(canRepeat = !isAdjustment(tx), onRepeat = { view.tick(); app.newEntry(EntryDraft.repeat(tx), EntryStep.SUMMARY) }, onDelete = { view.tick(strong = true); app.deleteMovement(tx) }) {
                        Panel(padding = 10.dp) { MovementRow(tx, data, onReceipt = { app.showReceipt(tx.s("receipt_path"), tx.s("description")) }, onDelete = if (isAdjustment(tx)) ({ app.deleteMovement(tx) }) else null) { if (!isAdjustment(tx)) app.editMovement(tx) } }
                    }
                }
            }
        }
    }
}

/** Trascinando verso destra si ripete, verso sinistra si elimina. La riga torna sempre al suo posto. */
@Composable private fun SwipeRow(canRepeat: Boolean, onRepeat: () -> Unit, onDelete: () -> Unit, content: @Composable () -> Unit) {
    val state = rememberSwipeToDismissBoxState()
    val scope = rememberCoroutineScope()
    SwipeToDismissBox(state, modifier = Modifier.padding(bottom = 8.dp), enableDismissFromStartToEnd = canRepeat, onDismiss = { side ->
        if (side == SwipeToDismissBoxValue.StartToEnd) onRepeat() else if (side == SwipeToDismissBoxValue.EndToStart) onDelete()
        scope.launch { state.reset() }
    }, backgroundContent = {
        val repeat = state.dismissDirection == SwipeToDismissBoxValue.StartToEnd
        Row(Modifier.fillMaxSize().clip(RoundedCornerShape(24.dp)).background(if (repeat) Hero else DangerBox).padding(horizontal = 20.dp), if (repeat) Arrangement.Start else Arrangement.End, Alignment.CenterVertically) {
            Icon(if (repeat) Icons.Default.Repeat else Icons.Default.DeleteOutline, null, tint = if (repeat) OnHero else Danger); Text(if (repeat) "  Ripeti oggi" else "  Elimina", color = if (repeat) OnHero else Danger, fontWeight = FontWeight.SemiBold)
        }
    }) { content() }
}

/** Ricerca e filtri come sul sito: testo, tipo, conto, mese, categoria. */
@Composable private fun FilterBar(app: AppModel, count: Int) {
    val data = app.data
    val filters = app.filters
    val months = remember(data.transactions) { movementMonths(data.transactions) }
    val legacy = remember(data.transactions) { legacyCategoryNames(data.transactions) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        OutlinedTextField(filters.search, { app.filters = filters.copy(search = it) }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(20.dp), placeholder = { Text("Cerca", color = Muted) }, leadingIcon = { Icon(Icons.Default.Search, null, tint = Muted) },
            trailingIcon = { if (filters.search.isNotEmpty()) IconButton({ app.filters = filters.copy(search = "") }) { Icon(Icons.Default.Close, "Cancella ricerca", tint = Muted) } },
            colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = Panel, focusedContainerColor = Panel, unfocusedBorderColor = Panel))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (filters.isActive) IconButton({ app.filters = TxFilters() }) { Icon(Icons.Default.FilterAltOff, "Azzera filtri", tint = Mint) }
            FilterMenu("Tipo", filters.type, listOf("all" to "Tutti i tipi", "income" to "Entrate", "expense" to "Uscite", "transfer" to "Spostamenti")) { app.filters = filters.copy(type = it) }
            FilterMenu("Conto", filters.account, listOf("all" to "Tutti i conti") + data.accounts.map { it.s("id") to it.s("name") }) { app.filters = filters.copy(account = it) }
            FilterMenu("Mese", filters.month, listOf("all" to "Tutti i mesi") + months.map { it to fullMonthName(it) }) { app.filters = filters.copy(month = it) }
            FilterMenu("Categoria", filters.category, listOf("all" to "Tutte le categorie") + categoryTree(data.categories).flatMap { b -> listOf(b.main.s("id") to b.main.s("name")) + b.children.map { it.s("id") to "    ${it.s("name")}" } } + legacy.map { LEGACY_CATEGORY_PREFIX + it to "$it (storica)" }) { app.filters = filters.copy(category = it) }
        }
        if (filters.isActive) Text(if (count == 1) "1 movimento" else "$count movimenti", Modifier.padding(top = 4.dp), color = Muted, fontSize = 13.sp)
    }
}

@Composable private fun FilterMenu(label: String, selected: String, options: List<Pair<String, String>>, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(selected != "all", { open = true }, { Text(if (selected == "all") label else options.firstOrNull { it.first == selected }?.second?.trim() ?: label, maxLines = 1) }, trailingIcon = { Icon(Icons.Default.ArrowDropDown, null, Modifier.size(18.dp)) }, shape = RoundedCornerShape(14.dp))
        DropdownMenu(open, { open = false }, Modifier.heightIn(max = 420.dp), containerColor = PanelHigh) { options.forEach { (value, text) -> DropdownMenuItem({ Text(text) }, { onSelect(value); open = false }, trailingIcon = { if (value == selected) Icon(Icons.Default.Check, null, tint = Mint) }) } }
    }
}

internal fun fullMonthName(month: String): String = runCatching { YearMonth.parse(month).format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ITALIAN)).replaceFirstChar { it.uppercase() } }.getOrDefault(month)

@Composable internal fun MovementRow(tx: JsonObject, data: FinanceData, showDate: Boolean = false, onReceipt: (() -> Unit)? = null, onDelete: (() -> Unit)? = null, onClick: () -> Unit) {
    val type = tx.s("type")
    val transfer = type == "transfer"
    val category = categoryOf(tx, data)
    val style = styleOf(category, data.categories)
    fun account(id: String) = data.accounts.firstOrNull { it.s("id") == id }?.s("name")
    val detail = listOfNotNull(
        if (showDate) runCatching { relativeDay(LocalDate.parse(tx.s("occurred_on")), LocalDate.now()) }.getOrNull() else null,
        if (isPending(tx)) "Da inviare" else null,
        if (isAdjustment(tx)) "Non conta in entrate e uscite" else if (transfer) null else validSplits(tx)?.let(::splitCategoriesLabel) ?: tx.s("category").ifBlank { NO_CATEGORY },
        if (transfer) "${account(tx.s("account_id"))} → ${account(tx.s("to_account_id"))}" else account(tx.s("account_id")),
    ).joinToString(" · ")
    ListRow(tx.s("description", "Movimento"), detail, signedAmount(type, cash(tx.d("amount"), currencyForAccount(data, tx.s("account_id").ifBlank { null }, tx.s("currency", "EUR")))).removePrefix("↔ "), if (type == "income") Mint else if (transfer) Muted else OnInk,
        if (isAdjustment(tx)) Icons.Default.Balance else if (transfer) Icons.Default.SwapHoriz else style.icon, if (isAdjustment(tx) || transfer) styleOf(null, emptyList()).color else style.color, onClick) {
        if (onReceipt != null && tx.s("receipt_path").isNotEmpty()) IconButton(onReceipt) { Icon(Icons.Default.ReceiptLong, "Vedi scontrino", tint = Muted) }
        if (onDelete != null) IconButton(onDelete) { Icon(Icons.Default.DeleteOutline, "Elimina", tint = Danger) }
    }
}

@Composable internal fun RecordActions(onEdit: () -> Unit, onDelete: () -> Unit) = Row { IconButton(onEdit, Modifier.size(42.dp)) { Icon(Icons.Default.Edit, "Modifica", tint = Muted, modifier = Modifier.size(19.dp)) }; IconButton(onDelete, Modifier.size(42.dp)) { Icon(Icons.Default.DeleteOutline, "Elimina", tint = Danger, modifier = Modifier.size(19.dp)) } }

@Composable internal fun EmptyState(title: String, detail: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) = Column(modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 60.dp), Arrangement.Center, Alignment.CenterHorizontally) {
    Icon(Icons.Default.Inbox, null, tint = Muted, modifier = Modifier.size(44.dp)); Spacer(Modifier.height(12.dp)); Text(title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold); Spacer(Modifier.height(6.dp)); Text(detail, color = Muted, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    if (action != null) Button(onAction, Modifier.padding(top = 16.dp)) { Text(action) }
}

@Composable internal fun NoticeCard(text: String, isError: Boolean, dismiss: () -> Unit) = Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clip(RoundedCornerShape(18.dp)).background(if (isError) DangerBox else NoticeBox).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(text, Modifier.weight(1f).padding(vertical = 10.dp), color = if (isError) Danger else OnInk, fontSize = 14.sp); IconButton(dismiss) { Icon(Icons.Default.Close, "Chiudi", tint = Muted) }
}
