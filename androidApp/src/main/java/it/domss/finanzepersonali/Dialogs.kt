package it.domss.finanzepersonali

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.JsonObject
import java.time.LocalDate
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch

internal data class DeleteTarget(val table: String, val item: JsonObject)

@Composable internal fun DeleteDialog(target: DeleteTarget, data: FinanceData, onDismiss: () -> Unit, onConfirm: (DeleteTarget) -> Unit) {
    val message = when (target.table) {
        "transactions" -> "Il movimento verrà rimosso dai saldi e dai report."
        "recurring_rules" -> "La regola verrà rimossa. I movimenti già creati resteranno nello storico."
        "categories" -> "La categoria verrà rimossa. Le descrizioni già salvate nei movimenti resteranno nello storico." + if (data.budgets.any { it.s("category_id") == target.item.s("id") }) " Verrà eliminato anche il suo budget mensile." else ""
        "budgets" -> "Il budget verrà rimosso. I movimenti non vengono modificati."
        "accounts" -> if (data.transactions.any { it.s("account_id") == target.item.s("id") || it.s("to_account_id") == target.item.s("id") } || data.recurring.any { it.s("account_id") == target.item.s("id") || it.s("to_account_id") == target.item.s("id") }) "Questo conto è collegato a movimenti o ricorrenze: non potrà essere rimosso finché restano quei collegamenti." else "Il conto e il saldo iniziale verranno rimossi."
        else -> "L’elemento verrà rimosso dai dati sincronizzati."
    }
    AlertDialog(onDismissRequest = onDismiss, containerColor = Panel, title = { Text("Eliminare ${target.item.s("description", target.item.s("name", "questo elemento"))}?") }, text = { Text(message) }, confirmButton = { TextButton(onClick = { onConfirm(target) }) { Text("Elimina", color = Color(0xFFFF8288)) } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla", color = Muted) } })
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun EntryDialog(type: String, data: FinanceData, initial: JsonObject?, onDismiss: () -> Unit, onSave: (String, String?, JsonObject) -> Unit, onReceiptChange: (ReceiptChange) -> Unit = {}, onViewReceipt: (String) -> Unit = {}) {
    if (type == "Budget") { BudgetDialog(data, initial, onDismiss, onSave); return }
    val fields = when (type) { "Movimenti" -> "transactions"; "Conti" -> "accounts"; "Ricorrenze" -> "recurring_rules"; "Obiettivi" -> "savings_goals"; else -> "categories" }
    val itemId = initial?.s("id")
    val initialName = initial?.s(if (fields == "transactions" || fields == "recurring_rules") "description" else "name").orEmpty()
    var name by remember(itemId) { mutableStateOf(initialName) }
    var amount by remember(itemId) { mutableStateOf(initial?.d(when (fields) { "accounts" -> "opening_balance"; "savings_goals" -> "target_amount"; else -> "amount" })?.toString().orEmpty() ?: "") }
    var date by remember(itemId) { mutableStateOf(initial?.s(if (fields == "transactions") "occurred_on" else "next_due").takeUnless { it.isNullOrBlank() } ?: LocalDate.now().toString()) }
    var kind by remember(itemId) { mutableStateOf(initial?.s(if (fields == "categories") "kind" else "type").takeUnless { it.isNullOrBlank() } ?: if (type == "Movimenti" || type == "Ricorrenze") "expense" else "both") }
    var category by remember(itemId) { mutableStateOf(initial?.s("category").orEmpty()) }
    var frequency by remember(itemId) { mutableStateOf(initial?.s("frequency").takeUnless { it.isNullOrBlank() } ?: "monthly") }
    var intervalCount by remember(itemId) { mutableStateOf(initial?.d("interval_count")?.toInt()?.toString() ?: "1") }
    var account by remember(itemId) { mutableStateOf(initial?.s("account_id").takeUnless { it.isNullOrBlank() } ?: data.accounts.firstOrNull()?.s("id").orEmpty()) }
    var currency by remember(itemId) { mutableStateOf(initial?.s("currency", "EUR") ?: "EUR") }
    var destinationAccount by remember(itemId) { mutableStateOf(initial?.s("to_account_id").takeUnless { it.isNullOrBlank() } ?: data.accounts.firstOrNull { it.s("id") != account }?.s("id").orEmpty()) }
    var goalCurrent by remember(itemId) { mutableStateOf(initial?.d("current_amount")?.toString() ?: "0") }
    var notes by remember(itemId) { mutableStateOf(initial?.s("notes").orEmpty()) }
    var endDate by remember(itemId) { mutableStateOf(initial?.s("end_date").orEmpty()) }
    var targetDate by remember(itemId) { mutableStateOf(initial?.s("target_date").orEmpty()) }
    var active by remember(itemId) { mutableStateOf(initial?.b("active", true) ?: true) }
    var categoryOpen by remember { mutableStateOf(false) }
    var inputError by remember { mutableStateOf("") }
    // Scontrino (solo movimenti): foto nuova già ridotta, oppure rimozione di quella salvata.
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val existingReceipt = initial?.s("receipt_path").orEmpty()
    var receiptPhoto by remember(itemId) { mutableStateOf<ByteArray?>(null) }
    var receiptRemoved by remember(itemId) { mutableStateOf(false) }
    var receiptBusy by remember { mutableStateOf(false) }
    var cameraUri by remember { mutableStateOf<Uri?>(null) }
    fun usePhoto(uri: Uri?) {
        if (uri == null) return
        receiptBusy = true
        scope.launch {
            runCatching { compressReceipt(context, uri) }
                .onSuccess { receiptPhoto = it; receiptRemoved = false }
                .onFailure { inputError = it.message ?: "Foto non leggibile." }
            receiptBusy = false
        }
    }
    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) usePhoto(cameraUri) }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { usePhoto(it) }
    AlertDialog(onDismissRequest = onDismiss, containerColor = Panel, title = { Text("${if (itemId == null) "Nuovo" else "Modifica"} ${type.lowercase()}", fontWeight = FontWeight.Bold) }, text = {
        Column(Modifier.fillMaxWidth().heightIn(max = 570.dp).imePadding()) {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                item { OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text(when (type) { "Conti" -> "Nome conto"; "Obiettivi" -> "Nome obiettivo"; "Categorie" -> "Nome categoria"; else -> "Descrizione" }) }, singleLine = true) }
                if (fields != "categories") item { OutlinedTextField(amount, { amount = it }, Modifier.fillMaxWidth(), label = { Text(if (type == "Obiettivi") "Importo obiettivo" else if (type == "Conti") "Saldo iniziale" else "Importo") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true) }
                if (type == "Obiettivi") item { OutlinedTextField(goalCurrent, { goalCurrent = it }, Modifier.fillMaxWidth(), label = { Text("Risparmi già accantonati") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true) }
                if (type == "Movimenti" || type == "Ricorrenze") item { Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { listOf("expense" to "Uscita", "income" to "Entrata", "transfer" to "Giroconto").filter { it.first != "transfer" || data.accounts.size > 1 }.forEach { (value, label) -> FilterChip(selected = kind == value, onClick = { kind = value }, label = { Text(label, fontSize = 11.sp) }) } } }
                if ((type == "Movimenti" || type == "Ricorrenze") && kind != "transfer") item { ExposedDropdownMenuBox(expanded = categoryOpen, onExpandedChange = { categoryOpen = it }) { OutlinedTextField(category, { category = it }, Modifier.menuAnchor().fillMaxWidth(), label = { Text("Categoria (facoltativa)") }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(categoryOpen) }); ExposedDropdownMenu(categoryOpen, { categoryOpen = false }) { data.categories.filter { it.s("kind") in listOf(kind, "both") }.forEach { c -> DropdownMenuItem(text = { Text(c.s("name")) }, onClick = { category = c.s("name"); categoryOpen = false }) } } } }
                if ((type == "Movimenti" || type == "Ricorrenze") && data.accounts.isNotEmpty()) item { var expanded by remember { mutableStateOf(false) }; ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) { OutlinedTextField(data.accounts.firstOrNull { it.s("id") == account }?.s("name") ?: "Nessun conto", {}, Modifier.menuAnchor().fillMaxWidth(), label = { Text("Conto") }, readOnly = true); ExposedDropdownMenu(expanded, { expanded = false }) { if (kind != "transfer") DropdownMenuItem(text = { Text("Nessun conto") }, onClick = { account = ""; expanded = false }); data.accounts.forEach { a -> DropdownMenuItem(text = { Text("${a.s("name")} · ${a.s("currency", "EUR")}") }, onClick = { account = a.s("id"); if (destinationAccount == account) destinationAccount = data.accounts.firstOrNull { it.s("id") != account }?.s("id").orEmpty(); expanded = false }) } } } }
                if (type == "Conti") item { if (itemId == null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Text("Valuta", color = Muted); listOf("EUR", "USD").forEach { code -> FilterChip(selected = currency == code, onClick = { currency = code }, label = { Text(code) }) } } else Text("Valuta conto: ${initial?.s("currency", "EUR") ?: "EUR"} (non modificabile per proteggere gli importi storici)", color = Muted, fontSize = 12.sp) }
                if ((type == "Movimenti" || type == "Ricorrenze") && account.isBlank() && kind != "transfer" || type == "Obiettivi") item { Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Text("Valuta", color = Muted); listOf("EUR", "USD").forEach { code -> FilterChip(selected = currency == code, onClick = { currency = code }, label = { Text(code) }) } } }
                if ((type == "Movimenti" || type == "Ricorrenze") && kind == "transfer" && data.accounts.size > 1) item { var expanded by remember { mutableStateOf(false) }; ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) { OutlinedTextField(data.accounts.firstOrNull { it.s("id") == destinationAccount }?.s("name") ?: "Scegli il conto di destinazione", {}, Modifier.menuAnchor().fillMaxWidth(), label = { Text("Verso il conto") }, readOnly = true); ExposedDropdownMenu(expanded, { expanded = false }) { data.accounts.filter { it.s("id") != account }.forEach { a -> DropdownMenuItem(text = { Text(a.s("name")) }, onClick = { destinationAccount = a.s("id"); expanded = false }) } } } }
                if (type == "Movimenti" || type == "Ricorrenze") item { OutlinedTextField(date, { date = it }, Modifier.fillMaxWidth(), label = { Text(if (type == "Movimenti") "Data (AAAA-MM-GG)" else "Prossima ricorrenza (AAAA-MM-GG)") }, singleLine = true) }
                if (type == "Ricorrenze") item { Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("weekly" to "Settimanale", "monthly" to "Mensile", "yearly" to "Annuale").forEach { (value, label) -> FilterChip(selected = frequency == value, onClick = { frequency = value }, label = { Text(label, fontSize = 11.sp) }) } } }
                if (type == "Ricorrenze") item { OutlinedTextField(intervalCount, { intervalCount = it.filter(Char::isDigit).take(3) }, Modifier.fillMaxWidth(), label = { Text(when (frequency) { "weekly" -> "Ogni quante settimane?"; "monthly" -> "Ogni quanti mesi?"; else -> "Ogni quanti anni?" }) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true) }
                if (type == "Ricorrenze") item { Row(verticalAlignment = Alignment.CenterVertically) { Text("Ricorrenza attiva", modifier = Modifier.weight(1f)); Switch(active, { active = it }) } }
                if (type == "Ricorrenze") item { OutlinedTextField(endDate, { endDate = it }, Modifier.fillMaxWidth(), label = { Text("Fine (facoltativa, AAAA-MM-GG)") }, singleLine = true) }
                if (type == "Obiettivi") item { OutlinedTextField(targetDate, { targetDate = it }, Modifier.fillMaxWidth(), label = { Text("Data obiettivo (facoltativa, AAAA-MM-GG)") }, singleLine = true) }
                if (type == "Categorie") item { Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("both" to "Entrambe", "expense" to "Uscite", "income" to "Entrate").forEach { (value, label) -> FilterChip(selected = kind == value, onClick = { kind = value }, label = { Text(label, fontSize = 11.sp) }) } } }
                if (type != "Categorie") item { OutlinedTextField(notes, { notes = it }, Modifier.fillMaxWidth(), label = { Text("Note (facoltative)") }, minLines = 2) }
                if (type == "Movimenti") item {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Scontrino (facoltativo)", color = Muted, fontSize = 12.sp)
                        when {
                            receiptBusy -> Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(16.dp), color = Mint, strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)); Text("Preparo la foto…", color = Muted, fontSize = 13.sp) }
                            receiptPhoto != null -> Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.ReceiptLong, null, tint = Mint, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                                Text("Foto pronta · ${receiptPhoto!!.size / 1024} KB", fontSize = 13.sp, modifier = Modifier.weight(1f))
                                TextButton(onClick = { receiptPhoto = null }) { Text("Togli", color = Muted) }
                            }
                            existingReceipt.isNotEmpty() && !receiptRemoved -> Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.ReceiptLong, null, tint = Mint, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                                Text("Scontrino allegato", fontSize = 13.sp, modifier = Modifier.weight(1f))
                                TextButton(onClick = { onViewReceipt(existingReceipt) }) { Text("Vedi", color = Mint) }
                                TextButton(onClick = { receiptRemoved = true }) { Text("Rimuovi", color = Color(0xFFFF8288)) }
                            }
                        }
                        if (!receiptBusy && receiptPhoto == null && (existingReceipt.isEmpty() || receiptRemoved)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { receiptCameraUri(context).also { cameraUri = it; takePicture.launch(it) } }) { Icon(Icons.Default.PhotoCamera, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Scatta") }
                                OutlinedButton(onClick = { pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Icon(Icons.Default.Image, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Galleria") }
                            }
                            if (receiptRemoved) TextButton(onClick = { receiptRemoved = false }) { Text("Tieni lo scontrino salvato", color = Muted) }
                        }
                    }
                }
                if (inputError.isNotBlank()) item { Text(inputError, color = Color(0xFFFF8288), fontSize = 13.sp) }
            }
        }
    }, confirmButton = { TextButton(onClick = {
        val value = amount.replace(',', '.').toDoubleOrNull()
        inputError = ""
        if (name.isBlank()) { inputError = "Inserisci un nome o una descrizione."; return@TextButton }
        val parsedDate = runCatching { LocalDate.parse(date) }.getOrNull()
        if ((type == "Movimenti" || type == "Ricorrenze") && parsedDate == null) { inputError = "La data deve essere nel formato AAAA-MM-GG."; return@TextButton }
        if (type == "Ricorrenze" && (intervalCount.toIntOrNull() == null || intervalCount.toInt() !in 1..999)) { inputError = "Inserisci un intervallo da 1 a 999."; return@TextButton }
        if (type == "Ricorrenze" && endDate.isNotBlank() && runCatching { LocalDate.parse(endDate) }.isFailure) { inputError = "La data di fine deve essere nel formato AAAA-MM-GG."; return@TextButton }
        if (type == "Obiettivi" && targetDate.isNotBlank() && runCatching { LocalDate.parse(targetDate) }.isFailure) { inputError = "La data obiettivo deve essere nel formato AAAA-MM-GG."; return@TextButton }
        if ((type == "Movimenti" || type == "Ricorrenze" || type == "Obiettivi") && (value == null || value <= 0)) { inputError = "Inserisci un importo maggiore di zero."; return@TextButton }
                if (kind == "transfer" && (account.isBlank() || destinationAccount.isBlank() || account == destinationAccount)) { inputError = "Scegli due conti diversi per il giroconto."; return@TextButton }
                if (kind == "transfer" && currencyForAccount(data, account, currency) != currencyForAccount(data, destinationAccount, currency)) { inputError = "I due conti devono avere la stessa valuta per il giroconto."; return@TextButton }
                val entryCurrency = if (account.isBlank()) currency else currencyForAccount(data, account, currency)
        val payload = when (fields) {
            "accounts" -> json("name" to name.trim(), "opening_balance" to (value ?: 0.0), "notes" to notes.trim(), "currency" to (initial?.s("currency", "EUR") ?: currency))
            "transactions" -> json("description" to name.trim(), "amount" to value, "type" to kind, "currency" to entryCurrency, "occurred_on" to date, "category" to category.ifBlank { null }.takeIf { kind != "transfer" }, "category_id" to data.categories.firstOrNull { it.s("name").equals(category, true) }?.s("id").takeIf { kind != "transfer" }, "account_id" to account.ifBlank { null }, "to_account_id" to if (kind == "transfer") destinationAccount else null, "notes" to notes.trim())
            "recurring_rules" -> json("description" to name.trim(), "amount" to value, "type" to kind, "currency" to entryCurrency, "category" to category.ifBlank { null }.takeIf { kind != "transfer" }, "account_id" to account.ifBlank { null }, "to_account_id" to if (kind == "transfer") destinationAccount else null, "frequency" to frequency, "interval_count" to intervalCount.toInt(), "next_due" to date, "active" to active, "day_of_month" to (parsedDate?.dayOfMonth ?: 1), "start_date" to initial?.s("start_date").orEmpty().ifBlank { date }.takeIf { it.isNotBlank() }, "end_date" to endDate.ifBlank { null }, "notes" to notes.trim())
            "savings_goals" -> json("name" to name.trim(), "currency" to currency, "target_amount" to value, "current_amount" to (goalCurrent.replace(',', '.').toDoubleOrNull() ?: 0.0), "target_date" to targetDate.ifBlank { null }, "notes" to notes.trim())
            else -> json("name" to name.trim(), "kind" to kind, "color" to (initial?.s("color", "#9aa7b8") ?: "#9aa7b8"))
        }
        if (fields == "transactions") onReceiptChange(ReceiptChange(receiptPhoto, receiptRemoved && receiptPhoto == null))
        onSave(fields, itemId, payload)
    }, enabled = !receiptBusy) { Text("Salva", color = Mint, fontWeight = FontWeight.Bold) } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla", color = Muted) } })
}
