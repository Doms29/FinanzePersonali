package it.domss.finanzepersonali

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.JsonObject
import java.time.LocalDate

internal data class DeleteTarget(val table: String, val item: JsonObject)

@Composable internal fun DeleteDialog(target: DeleteTarget, data: FinanceData, onDismiss: () -> Unit, onConfirm: (DeleteTarget) -> Unit) {
    val message = when (target.table) {
        "recurring_rules" -> "La regola verrà rimossa. I movimenti già creati resteranno nello storico."
        "categories" -> "I movimenti restano, con il nome scritto." + (if (data.categories.any { it.s("parent_id") == target.item.s("id") }) " Le sue sottocategorie diventano categorie principali." else "") + if (data.budgets.any { it.s("category_id") == target.item.s("id") }) " Verrà eliminato anche il suo budget mensile." else ""
        "budgets" -> "Il budget verrà rimosso. I movimenti non vengono modificati."
        "person_debts" -> "I movimenti già registrati restano, ma non saranno più collegati a questa persona."
        "accounts" -> "Il conto verrà eliminato."
        else -> "L’elemento verrà eliminato."
    }
    AlertDialog(onDismissRequest = onDismiss, containerColor = Panel, title = { Text("Eliminare ${target.item.s("description", target.item.s("name", target.item.s("person", "questo elemento")))}?") }, text = { Text(message) },
        confirmButton = { TextButton(onClick = { onConfirm(target) }) { Text("Elimina", color = Danger) } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla", color = Muted) } })
}

/** Cornice comune delle finestre: titolo, contenuto che scorre, errore, Salva e Annulla. */
@Composable
internal fun FormDialog(title: String, error: String, busy: Boolean, onDismiss: () -> Unit, onSave: () -> Unit, saveLabel: String = "Salva", canSave: Boolean = true, content: @Composable ColumnScope.() -> Unit) = AlertDialog(
    onDismissRequest = { if (!busy) onDismiss() }, containerColor = Panel, title = { Text(title, fontWeight = FontWeight.Bold) },
    text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) { content(); if (error.isNotBlank()) Text(error, color = Danger, fontSize = 14.sp) } },
    confirmButton = { TextButton(onSave, enabled = !busy && canSave) { Text(if (busy) "Attendi…" else saveLabel, fontWeight = FontWeight.Bold) } },
    dismissButton = { TextButton(onDismiss, enabled = !busy) { Text("Annulla", color = Muted) } },
)

@Composable internal fun Field(label: String, value: String, number: Boolean = false, hint: String? = null, onChange: (String) -> Unit) =
    OutlinedTextField(value, onChange, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true, shape = RoundedCornerShape(14.dp), placeholder = hint?.let { { Text(it, color = Muted) } }, keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Decimal else KeyboardType.Text))

@Composable internal fun Choices(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) = Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { options.forEach { (value, label) -> Pick(label, value == selected) { onSelect(value) } } }

/** Menu a tendina: coppie valore-testo. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun Dropdown(label: String, options: List<Pair<String, String>>, selected: String, enabled: Boolean = true, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(open && enabled, { if (enabled) open = it }) {
        OutlinedTextField(options.firstOrNull { it.first == selected }?.second ?: "Scegli", {}, Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth(), readOnly = true, enabled = enabled, label = { Text(label) }, shape = RoundedCornerShape(14.dp), trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open && enabled) })
        ExposedDropdownMenu(open && enabled, { open = false }, containerColor = PanelHigh) { options.forEach { (value, text) -> DropdownMenuItem({ Text(text) }, { onSelect(value); open = false }) } }
    }
}

/** Categorie per i menu a tendina: le sottocategorie sono rientrate sotto la principale. */
internal fun categoryOptions(data: FinanceData, type: String): List<Pair<String, String>> = categoryTree(data.categories, type).flatMap { b -> listOf(b.main.s("id") to b.main.s("name")) + b.children.map { it.s("id") to "    ${it.s("name")}" } }

/** Numero scritto dall'utente come testo per un campo: "12,5". */
internal fun fieldAmount(value: Double) = plainAmountText(value).replace('.', ',')

@Composable internal fun AccountDialog(app: AppModel, item: JsonObject?, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(item?.s("name").orEmpty()) }
    var opening by remember { mutableStateOf(item?.d("opening_balance")?.let(::fieldAmount) ?: "") }
    var currency by remember { mutableStateOf(item?.s("currency", "EUR") ?: "EUR") }
    var notes by remember { mutableStateOf(item?.s("notes").orEmpty()) }
    var error by remember { mutableStateOf("") }
    FormDialog(if (item == null) "Nuovo conto" else "Modifica conto", error.ifEmpty { app.error }, app.loading, onDismiss, {
        val value = if (opening.isBlank()) 0.0 else parseBalance(opening)
        error = if (name.isBlank()) "Scrivi il nome del conto." else if (value == null) "Scrivi un importo, per esempio 1.240,50." else ""
        if (error.isEmpty()) app.save("accounts", item?.s("id"), json("name" to name.trim(), "opening_balance" to value, "notes" to notes.trim(), "currency" to currency), onDismiss)
    }) {
        Field("Nome", name, hint = "Contanti, Revolut, banca…") { name = it }
        Field(if (item == null) "Quanto c’è adesso" else "Saldo iniziale", opening, hint = "0,00") { opening = it }
        if (item == null) Choices(listOf("EUR" to "Euro", "USD" to "Dollari"), currency) { currency = it }
        else Text("Cambiare il saldo iniziale sposta tutto lo storico. Per correggere il saldo di oggi tocca il conto nella Home.", color = Muted, fontSize = 13.sp)
        Field("Note", notes) { notes = it }
    }
}

@Composable internal fun GoalDialog(app: AppModel, item: JsonObject?, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(item?.s("name").orEmpty()) }
    var target by remember { mutableStateOf(item?.d("target_amount")?.let(::fieldAmount) ?: "") }
    var current by remember { mutableStateOf(item?.d("current_amount")?.let(::fieldAmount) ?: "") }
    var date by remember { mutableStateOf(item?.s("target_date").orEmpty()) }
    var currency by remember { mutableStateOf(item?.s("currency", "EUR") ?: "EUR") }
    var notes by remember { mutableStateOf(item?.s("notes").orEmpty()) }
    var error by remember { mutableStateOf("") }
    FormDialog(if (item == null) "Nuovo obiettivo" else "Modifica obiettivo", error.ifEmpty { app.error }, app.loading, onDismiss, {
        val value = parseBalance(target)?.takeIf { it > 0 }
        val saved = if (current.isBlank()) 0.0 else parseBalance(current)?.takeIf { it >= 0 }
        error = if (name.isBlank()) "Scrivi il nome dell’obiettivo." else if (value == null || saved == null) "Scrivi un importo maggiore di zero." else ""
        if (error.isEmpty()) app.save("savings_goals", item?.s("id"), json("name" to name.trim(), "currency" to currency, "target_amount" to value, "current_amount" to saved, "target_date" to date.ifBlank { null }, "notes" to notes.trim()), onDismiss)
    }) {
        Field("Nome", name, hint = "Vacanza, telefono…") { name = it }
        Field("Quanto vuoi raggiungere", target, true) { target = it }
        Field("Quanto hai già da parte", current, true, "0,00") { current = it }
        DateField("Entro il (facoltativo)", date, { date = it }, optional = true)
        Choices(listOf("EUR" to "Euro", "USD" to "Dollari"), currency) { currency = it }
        Field("Note", notes) { notes = it }
    }
}

@Composable internal fun RecurringDialog(app: AppModel, item: JsonObject?, onDismiss: () -> Unit) {
    val data = app.data
    var type by remember { mutableStateOf(item?.s("type") ?: "expense") }
    var name by remember { mutableStateOf(item?.s("description").orEmpty()) }
    var amount by remember { mutableStateOf(item?.d("amount")?.let(::fieldAmount) ?: "") }
    var category by remember { mutableStateOf(data.categories.firstOrNull { it.s("name").equals(item?.s("category"), true) }?.s("id").orEmpty()) }
    var account by remember { mutableStateOf(item?.s("account_id")) }
    var to by remember { mutableStateOf(item?.s("to_account_id").orEmpty()) }
    var frequency by remember { mutableStateOf(item?.s("frequency") ?: "monthly") }
    var every by remember { mutableStateOf((item?.d("interval_count", 1.0) ?: 1.0).toInt().toString()) }
    var next by remember { mutableStateOf(item?.s("next_due") ?: LocalDate.now().toString()) }
    var end by remember { mutableStateOf(item?.s("end_date").orEmpty()) }
    var active by remember { mutableStateOf(item?.b("active", true) ?: true) }
    var spread by remember { mutableStateOf(item?.b("spread_monthly") ?: false) }
    var notes by remember { mutableStateOf(item?.s("notes").orEmpty()) }
    var error by remember { mutableStateOf("") }
    fun day(): Int = usualDayOfMonth(LocalDate.parse(next), frequency, item?.s("next_due"), item?.s("frequency"), item?.s("day_of_month")?.toIntOrNull())
    fun draft() = json("type" to type, "amount" to (parseBalance(amount) ?: 0.0), "frequency" to frequency, "interval_count" to (every.toIntOrNull() ?: 1).coerceAtLeast(1), "day_of_month" to day(), "next_due" to next, "end_date" to end.ifBlank { null }, "active" to true)
    val months = spreadMonths(frequency, every.toIntOrNull() ?: 1)
    FormDialog(if (item == null) "Nuova ricorrenza" else "Modifica ricorrenza", error.ifEmpty { app.error }, app.loading, onDismiss, {
        val value = parseBalance(amount)?.takeIf { it > 0 }
        val count = every.toIntOrNull()
        val transfer = type == "transfer"
        error = when {
            name.isBlank() -> "Scrivi un nome, per esempio Stipendio."
            value == null -> "Scrivi un importo maggiore di zero."
            count == null || count !in 1..999 -> "Scrivi ogni quanto si ripete (da 1 a 999)."
            account == null -> "Scegli il conto."
            transfer && (account.isNullOrEmpty() || to.isEmpty() || account == to) -> "Scegli due conti diversi."
            transfer && currencyForAccount(data, account) != currencyForAccount(data, to) -> "I due conti devono avere la stessa valuta."
            end.isNotBlank() && end < next -> "La fine deve essere dopo la prossima data."
            else -> ""
        }
        if (error.isEmpty()) app.save("recurring_rules", item?.s("id"), json(
            "description" to name.trim(), "amount" to value, "type" to type, "currency" to if (account.isNullOrEmpty()) item?.s("currency", "EUR") ?: "EUR" else currencyForAccount(data, account),
            "category" to data.categories.firstOrNull { it.s("id") == category }?.s("name")?.takeIf { !transfer }, "account_id" to account?.ifEmpty { null }, "to_account_id" to to.takeIf { transfer },
            "frequency" to frequency, "interval_count" to count, "next_due" to next, "active" to active, "day_of_month" to day(), "start_date" to item?.s("start_date").orEmpty().ifBlank { next },
            "end_date" to end.ifBlank { null }, "notes" to notes.trim(),
        ).apply { if (spread || item?.b("spread_monthly") == true) addProperty("spread_monthly", spread && months != null && type == "expense") }, onDismiss)
    }) {
        Choices(listOf("expense" to "Uscita", "income" to "Entrata") + if (data.accounts.size > 1) listOf("transfer" to "Sposta") else emptyList(), type) { type = it; category = "" }
        Field("Nome", name, hint = "Stipendio, Netflix, rata…") { name = it }
        Field("Importo", amount, true) { amount = it }
        Dropdown(if (type == "transfer") "Da" else "Conto", data.accounts.map { it.s("id") to it.s("name") } + if (type == "transfer") emptyList() else listOf("" to "Senza conto"), account ?: "?") { account = it }
        if (type == "transfer") Dropdown("A", data.accounts.filter { it.s("id") != account }.map { it.s("id") to it.s("name") }, to) { to = it }
        else Dropdown("Categoria", listOf("" to "Senza categoria") + categoryOptions(data, type), category) { category = it }
        Choices(listOf("weekly" to "Settimane", "monthly" to "Mesi", "yearly" to "Anni"), frequency) { frequency = it }
        Field(when (frequency) { "weekly" -> "Ogni quante settimane?"; "monthly" -> "Ogni quanti mesi?"; else -> "Ogni quanti anni?" }, every, true) { every = it.filter(Char::isDigit).take(3) }
        DateField("Prossima data", next, { if (it.isNotEmpty()) next = it })
        if (type == "expense") {
            val left = instalmentsLeft(draft())
            Field("Quante rate mancano? (se ha una fine)", left?.count?.toString().orEmpty(), true, "Senza fine") { text -> end = text.filter(Char::isDigit).take(3).toIntOrNull()?.takeIf { it > 0 }?.let { endDateForInstalments(draft(), it)?.toString() }.orEmpty() }
            if (left != null) Text("Ultima il ${formatDate(left.last.toString())}, in tutto ${money(left.total)} ancora da pagare.", color = Muted, fontSize = 13.sp)
        } else DateField("Fine (facoltativa)", end, { end = it }, optional = true)
        if (type == "expense" && months != null) SwitchLine("Metti da parte ogni mese", monthlyShare(draft())?.let { "${money(it)} al mese, tolti da “Puoi spendere”" }.orEmpty(), spread) { spread = it }
        SwitchLine("Attiva", if (active) "Si aggiunge da sola nel giorno previsto" else "In pausa: non viene aggiunta", active) { active = it }
        Field("Note", notes) { notes = it }
        if (item != null) Text("Le modifiche valgono dalle prossime volte. Se è arrivata prima, non spostare la data: tocca “${settleLabel(type)}”.", color = Muted, fontSize = 13.sp)
    }
}

/** Nuova categoria o modifica: nome, dove sta, icona e colore. */
@Composable internal fun CategoryDialog(app: AppModel, item: JsonObject?, kind: String = "expense", parent: String? = null, onDismiss: () -> Unit, onSaved: (String) -> Unit = { onDismiss() }) {
    val data = app.data
    var name by remember { mutableStateOf(item?.s("name").orEmpty()) }
    var type by remember { mutableStateOf(item?.s("kind") ?: kind) }
    var above by remember { mutableStateOf(item?.s("parent_id") ?: parent.orEmpty()) }
    val current = remember { item?.let { styleOf(it, data.categories) } }
    var icon by remember { mutableStateOf(item?.s("icon").orEmpty()) }
    var color by remember { mutableStateOf(item?.s("color")?.takeUnless { it.equals("#9aa7b8", true) } ?: current?.let { accentHex(it.color) } ?: CATEGORY_COLORS[data.categories.size % CATEGORY_COLORS.size]) }
    var error by remember { mutableStateOf("") }
    val hasChildren = item != null && data.categories.any { it.s("parent_id") == item.s("id") }
    FormDialog(if (item == null) "Nuova categoria" else "Modifica categoria", error.ifEmpty { app.error }, app.loading, onDismiss, {
        error = if (name.isBlank()) "Scrivi il nome della categoria." else if (data.categories.any { it.s("name").equals(name.trim(), true) && it.s("id") != item?.s("id").orEmpty() }) "Hai già una categoria con questo nome." else ""
        if (error.isEmpty()) {
            val values = json("name" to name.trim(), "kind" to (data.categories.firstOrNull { it.s("id") == above }?.s("kind") ?: type), "color" to color, "parent_id" to above.ifEmpty { null }, "icon" to icon.ifEmpty { null })
            var id = item?.s("id").orEmpty()
            app.act("Categoria salvata.", { onSaved(id) }) { if (item == null) id = app.repo.insertReturning(it, "categories", values).s("id") else app.repo.update(it, "categories", id, values); null }
        }
    }) {
        Field("Nome", name) { name = it.take(60) }
        if (!hasChildren) Dropdown("Dentro", listOf("" to "Nessuna: è una principale") + categoryTree(data.categories).filter { it.main.s("id") != item?.s("id").orEmpty() }.map { it.main.s("id") to it.main.s("name") }, above) { above = it }
        if (above.isEmpty()) {
            Choices(listOf("expense" to "Uscite", "income" to "Entrate", "both" to "Entrambe"), type) { type = it }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { CATEGORY_COLORS.forEach { c -> Box(Modifier.size(40.dp).clip(CircleShape).background(parseAccentColor(c)).border(if (c.equals(color, true)) 3.dp else 0.dp, if (c.equals(color, true)) OnInk else Color.Transparent, CircleShape).clickable { color = c }.semantics { contentDescription = "Colore $c" }) } }
        }
        val tint = parseAccentColor(data.categories.firstOrNull { it.s("id") == above }?.let { accentHex(styleOf(it, data.categories).color) } ?: color)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { CATEGORY_ICONS.forEach { key -> Box(Modifier.clip(RoundedCornerShape(14.dp)).clickable { icon = key }.semantics { contentDescription = "Icona $key" }) { IconTile(iconFor(key), if (key == icon) tint else PanelHigh, 44.dp) } } }
    }
}

@Composable internal fun DebtDialog(app: AppModel, item: JsonObject?, onDismiss: () -> Unit) {
    var direction by remember { mutableStateOf(item?.s("direction") ?: "i_owe") }
    var person by remember { mutableStateOf(item?.s("person").orEmpty()) }
    var amount by remember { mutableStateOf(item?.d("amount")?.let(::fieldAmount) ?: "") }
    var notes by remember { mutableStateOf(item?.s("notes").orEmpty()) }
    var error by remember { mutableStateOf("") }
    FormDialog(if (item == null) "Soldi con una persona" else "Modifica", error.ifEmpty { app.error }, app.loading, onDismiss, {
        val value = parseBalance(amount)?.takeIf { it > 0 }
        error = if (person.isBlank()) "Scrivi il nome della persona." else if (value == null) "Scrivi un importo maggiore di zero." else ""
        if (error.isEmpty()) app.save("person_debts", item?.s("id"), json("person" to person.trim().take(80), "direction" to direction, "amount" to value, "currency" to (item?.s("currency") ?: "EUR"), "notes" to notes.trim()), onDismiss)
    }) {
        Choices(listOf("i_owe" to "Devo io", "they_owe" to "Mi deve"), direction) { direction = it }
        Field("Persona", person) { person = it }
        Field("Quanto in tutto", amount, true) { amount = it }
        Field("Note", notes) { notes = it }
        Text("Non cambia i saldi: segna solo quanto manca. Quando restituisci o ricevi soldi, collega il movimento e il conto si aggiorna.", color = Muted, fontSize = 13.sp)
    }
}

/** Righe del movimento diviso: categoria (scelta o scritta) e importo, con il totale ancora da assegnare. */
@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun SplitEditor(rows: List<SplitRow>, onRows: (List<SplitRow>) -> Unit, total: Double, categoryNames: List<String>, currency: String, onSingle: () -> Unit) {
    val assigned = rows.sumOf { it.amount.replace(',', '.').toDoubleOrNull() ?: 0.0 }
    val remaining = total - assigned
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Categorie (movimento diviso)", color = Muted, fontSize = 12.sp)
        rows.forEachIndexed { index, row ->
            fun update(changed: SplitRow) = onRows(rows.mapIndexed { i, r -> if (i == index) changed else r })
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                var open by remember { mutableStateOf(false) }
                ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }, modifier = Modifier.weight(1f)) {
                    OutlinedTextField(row.category, { update(row.copy(category = it)) }, Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable).fillMaxWidth(), label = { Text("Categoria") }, singleLine = true,
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) })
                    ExposedDropdownMenu(open, { open = false }) {
                        categoryNames.forEach { name -> DropdownMenuItem(text = { Text(name) }, onClick = { update(row.copy(category = name)); open = false }) }
                    }
                }
                OutlinedTextField(row.amount, { update(row.copy(amount = it)) }, Modifier.width(96.dp), label = { Text("Importo") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                IconButton(onClick = { onRows(rows.filterIndexed { i, _ -> i != index }) }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Close, "Togli la parte ${index + 1}", tint = Danger, modifier = Modifier.size(18.dp))
                }
            }
        }
        Text(
            when {
                kotlin.math.abs(remaining) < 0.005 -> "Le parti corrispondono all’importo"
                remaining > 0 -> "Da assegnare: ${money(remaining, currency)}"
                else -> "Oltre l’importo di ${money(-remaining, currency)}"
            },
            color = if (kotlin.math.abs(remaining) < 0.005) Mint else Muted, fontSize = 12.sp,
        )
        Row {
            if (rows.size < MAX_SPLITS) TextButton(onClick = { onRows(rows + SplitRow()) }) { Text("+ Aggiungi categoria", color = Mint, fontSize = 13.sp) }
            TextButton(onClick = onSingle) { Text("Una sola categoria", color = Muted, fontSize = 13.sp) }
        }
    }
}
