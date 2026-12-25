package it.domss.finanzepersonali

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.JsonObject
import java.time.LocalDate
import kotlinx.coroutines.launch

/**
 * Inserimento passo per passo: quanto, con cosa hai pagato, per cosa, tutto giusto?
 * Il conto non è mai già scelto. Dal riepilogo si può riaprire ogni domanda.
 */
@Composable
internal fun EntryFlow(app: AppModel, start: EntryDraft, firstStep: EntryStep, onClose: () -> Unit) {
    val data = app.data
    val view = LocalView.current
    var draft by remember(start) { mutableStateOf(start) }
    var step by remember(start) { mutableStateOf(firstStep) }
    // Aperta dal riepilogo: dopo la risposta si torna lì.
    var fromSummary by remember(start) { mutableStateOf(firstStep == EntryStep.SUMMARY) }
    var receipt by remember(start) { mutableStateOf(ReceiptChange()) }

    fun next(from: EntryStep) { view.tick(); step = if (fromSummary) EntryStep.SUMMARY else draft.after(from); if (step == EntryStep.SUMMARY) fromSummary = true }
    fun back() {
        val previous = if (fromSummary && step != EntryStep.SUMMARY) EntryStep.SUMMARY else if (start.id != null || firstStep == EntryStep.SUMMARY) null else draft.before(step)
        if (previous == null) onClose() else { if (step == EntryStep.SUMMARY) fromSummary = false; step = previous }
    }
    BackHandler { back() }

    Column(Modifier.fillMaxSize().background(Ink).pointerInput(Unit) { detectTapGestures { } }.systemBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundIcon(Icons.AutoMirrored.Filled.ArrowBack, "Indietro") { back() }
            Text(if (start.id != null) "Modifica movimento" else "Passo ${step.ordinal + 1} di 4", Modifier.weight(1f), color = Muted, textAlign = TextAlign.Center)
            RoundIcon(Icons.Default.Close, "Chiudi", onClick = onClose)
        }
        if (start.id == null) Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            EntryStep.entries.forEach { Box(Modifier.weight(1f).height(5.dp).clip(RoundedCornerShape(5.dp)).background(if (it <= step) Mint else PanelHigh)) }
        }
        // Ogni domanda riparte dall'alto.
        key(step) { Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp)) {
            when (step) {
                EntryStep.AMOUNT -> AmountStep(app, draft, { draft = it }, onQuick = { draft = it; view.tick(); step = it.after(EntryStep.AMOUNT); fromSummary = step == EntryStep.SUMMARY }) { next(EntryStep.AMOUNT) }
                EntryStep.ACCOUNT -> AccountStep(data, draft, { draft = it }) { next(EntryStep.ACCOUNT) }
                EntryStep.CATEGORY -> CategoryStep(app, draft, { draft = it }) { next(EntryStep.CATEGORY) }
                EntryStep.SUMMARY -> SummaryStep(app, draft, { draft = it }, receipt, { receipt = it }, onOpen = { fromSummary = true; step = it }) {
                    view.tick(strong = true); app.saveEntry(draft, receipt, onClose)
                }
            }
        } }
    }
}

@Composable private fun Question(text: String) = Text(text, Modifier.padding(top = 8.dp, bottom = 16.dp), fontSize = 27.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold)

@Composable
private fun AmountStep(app: AppModel, draft: EntryDraft, onDraft: (EntryDraft) -> Unit, onQuick: (EntryDraft) -> Unit, onNext: () -> Unit) {
    val data = app.data
    val view = LocalView.current
    val types = listOf("expense" to "Uscita", "income" to "Entrata") + if (data.accounts.size > 1) listOf("transfer" to "Sposta") else emptyList()
    Segments(types, draft.type) { onDraft(draft.withType(it)) }
    Text(draft.amount.ifEmpty { "0" } + " " + if (draft.effectiveCurrency(data) == "USD") "$" else "€", Modifier.fillMaxWidth().padding(vertical = 22.dp).semantics { contentDescription = "Importo ${draft.amount.ifEmpty { "0" }}" },
        fontSize = 58.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 1)
    fun key(k: String) {
        view.tick()
        val a = draft.amount
        onDraft(draft.copy(amount = when {
            k == "⌫" -> a.dropLast(1)
            k == "," -> if (',' in a) a else a.ifEmpty { "0" } + ","
            a.substringAfter(',', "").length >= 2 || a.length >= 9 -> a
            a == "0" -> k
            else -> a + k
        }))
    }
    listOf("123", "456", "789", ",0⌫").forEach { line ->
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            line.forEach { c ->
                Box(Modifier.weight(1f).height(60.dp).clip(RoundedCornerShape(20.dp)).background(Panel).clickable(role = Role.Button) { key(c.toString()) }, Alignment.Center) {
                    if (c == '⌫') Icon(Icons.AutoMirrored.Filled.Backspace, "Cancella", tint = OnInk) else Text(c.toString(), fontSize = 25.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
    MainButton("Avanti", enabled = draft.value != null, onClick = onNext)

    val quickStart = draft.id == null && draft.type == "expense" && draft.accountId == null
    if (quickStart) {
        val frequent = remember(data.transactions) { frequentExpenses(data.transactions, LocalDate.now()) }
        if (frequent.isNotEmpty() && draft.amount.isEmpty()) {
            Text("Spese frequenti", Modifier.padding(top = 18.dp, bottom = 8.dp), color = Muted, fontSize = 14.sp)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                frequent.forEach { tx -> Pick("${tx.s("description")} ${money(tx.d("amount"), currencyForAccount(data, tx.s("account_id")))}", false) { onQuick(EntryDraft.repeat(tx)) } }
            }
        }
        var line by remember { mutableStateOf("") }
        val parsed = remember(line, data.accounts) { parseQuickEntry(line, data.accounts, LocalDate.now()) }
        fun use() { parsed?.let { q -> onQuick(draft.copy(type = q.type, amount = plainAmountText(q.amount).replace('.', ','), description = q.description, accountId = q.accountId, date = q.date, categoryId = suggestCategoryId(q.description, q.type, data.categories, data.transactions))) } }
        OutlinedTextField(line, { line = it }, Modifier.fillMaxWidth().padding(top = 16.dp), singleLine = true, shape = RoundedCornerShape(16.dp),
            label = { Text("Oppure scrivi tutto in una riga") }, placeholder = { Text("12 pizza contanti", color = Muted) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { use() }),
            supportingText = { Text(when { line.isBlank() -> "Puoi anche dettarlo con il microfono della tastiera."; parsed == null -> "Serve un solo importo, per esempio “12 pizza contanti”."
                else -> listOfNotNull(money(parsed.amount), parsed.description.ifEmpty { null }, data.accounts.firstOrNull { it.s("id") == parsed.accountId }?.s("name")).joinToString(" · ") }, color = Muted) },
            trailingIcon = { if (parsed != null) IconButton({ use() }) { Icon(Icons.Default.Check, "Usa questa riga", tint = Mint) } })
    }
}

@Composable
private fun AccountStep(data: FinanceData, draft: EntryDraft, onDraft: (EntryDraft) -> Unit, onNext: () -> Unit) {
    val transfer = draft.type == "transfer"
    // Spostamento: prima da dove, poi (se serve) verso dove.
    var from by remember { mutableStateOf<String?>(null) }
    val choosingTo = transfer && from != null
    Question(when { choosingTo -> "Dove li metti?"; transfer -> "Da dove li sposti?"; draft.type == "income" -> "Dove li hai ricevuti?"; else -> "Con cosa hai pagato?" })
    data.accounts.filter { !choosingTo || it.s("id") != from && it.s("currency", "EUR") == currencyForAccount(data, from) }.forEach { account ->
        val id = account.s("id")
        Panel(Modifier.padding(bottom = 12.dp), onClick = {
            val others = data.accounts.filter { it.s("id") != id && it.s("currency", "EUR") == account.s("currency", "EUR") }
            when {
                !transfer -> { onDraft(draft.copy(accountId = id)); onNext() }
                choosingTo -> { onDraft(draft.copy(accountId = from, toAccountId = id)); onNext() }
                others.size == 1 -> { onDraft(draft.copy(accountId = id, toAccountId = others[0].s("id"))); onNext() }
                else -> from = id
            }
        }) {
            ListRow(account.s("name"), "Ora hai ${cash(accountBalance(data, account), account.s("currency", "EUR"))}", icon = accountIcon(account, data), iconColor = Mint.copy(alpha = .85f), trailing = { if (!transfer && id == draft.accountId) Icon(Icons.Default.Check, "Scelto adesso", tint = Mint) })
        }
    }
    if (choosingTo && data.accounts.none { it.s("id") != from && it.s("currency", "EUR") == currencyForAccount(data, from) }) Text("Non c’è un altro conto con la stessa valuta.", color = Warning)
    if (!transfer) TextButton({ onDraft(draft.copy(accountId = NO_ACCOUNT)); onNext() }) { Text("Senza conto", color = Muted) }
}

internal fun accountIcon(account: JsonObject, data: FinanceData) = if (cashAccount(data)?.s("id") == account.s("id")) Icons.Default.Payments else Icons.Default.CreditCard

@Composable
private fun CategoryStep(app: AppModel, draft: EntryDraft, onDraft: (EntryDraft) -> Unit, onNext: () -> Unit) {
    Question("Per cosa?")
    CategoryPicker(app, draft.type, draft.categoryId) { onDraft(draft.copy(categoryId = it, categoryName = "", splits = emptyList())) }
    MainButton(if (draft.categoryId == null) "Salta" else "Avanti", Modifier.padding(top = 12.dp), onClick = onNext)
}

/** Categorie principali in griglia; toccandone una si aprono le sue sottocategorie. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CategoryPicker(app: AppModel, type: String, selected: String?, onSelect: (String?) -> Unit) {
    val data = app.data
    val view = LocalView.current
    val tree = remember(data.categories, type) { categoryTree(data.categories, type) }
    val main = mainCategory(data.categories, selected)?.s("id")
    var creating by remember { mutableStateOf(false) }
    // Prima quelle usate di più.
    val uses = remember(data.transactions, data.categories) { data.transactions.filter { it.s("type") == type }.groupingBy { mainCategory(data.categories, it.s("category_id"))?.s("id").orEmpty() }.eachCount() }
    (tree.sortedByDescending { uses[it.main.s("id")] ?: 0 }.map { it.main } + listOf(null)).chunked(3).forEach { line ->
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp).height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            line.forEach { c ->
                val on = c != null && c.s("id") == main
                val style = if (c == null) null else styleOf(c, data.categories)
                Column(Modifier.weight(1f).fillMaxHeight().heightIn(min = 92.dp).clip(RoundedCornerShape(20.dp)).background(if (on) Hero else Panel)
                    .clickable(role = Role.Button) { view.tick(); if (c == null) creating = true else onSelect(if (on) null else c.s("id")) }.padding(8.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                    if (style == null) Icon(Icons.Default.Add, null, Modifier.size(34.dp), tint = Muted) else IconTile(style.icon, style.color, 36.dp)
                    Text(c?.s("name") ?: "Nuova", Modifier.padding(top = 6.dp), fontSize = 13.sp, lineHeight = 16.sp, textAlign = TextAlign.Center, color = if (on) OnHero else OnInk, maxLines = 2)
                }
            }
            repeat(3 - line.size) { Spacer(Modifier.weight(1f)) }
        }
    }
    tree.firstOrNull { it.main.s("id") == main }?.children?.takeIf { it.isNotEmpty() }?.let { children ->
        FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            children.forEach { c -> Pick(c.s("name"), c.s("id") == selected) { view.tick(); onSelect(if (c.s("id") == selected) main else c.s("id")) } }
        }
    }
    if (creating) CategoryDialog(app, null, kind = type, parent = main, onDismiss = { creating = false }, onSaved = { creating = false; onSelect(it) })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SummaryStep(app: AppModel, draft: EntryDraft, onDraft: (EntryDraft) -> Unit, receipt: ReceiptChange, onReceipt: (ReceiptChange) -> Unit, onOpen: (EntryStep) -> Unit, onSave: () -> Unit) {
    val data = app.data
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currency = draft.effectiveCurrency(data)
    val account = data.accounts.firstOrNull { it.s("id") == draft.accountId }
    val to = data.accounts.firstOrNull { it.s("id") == draft.toAccountId }
    val value = draft.value ?: 0.0
    val transfer = draft.type == "transfer"
    val income = draft.type == "income"
    // Modificando un movimento già contato, prima si toglie il suo effetto di adesso.
    val without = remember(data, draft.id) { data.copy(transactions = data.transactions.filter { draft.id == null || it.s("id") != draft.id }) }
    val category = data.categories.firstOrNull { it.s("id") == draft.categoryId }
    val today = LocalDate.now()
    var more by remember { mutableStateOf(draft.notes.isNotBlank() || draft.splits.isNotEmpty() || draft.receiptPath.isNotEmpty()) }
    var picking by remember { mutableStateOf(false) }
    var photoBusy by remember { mutableStateOf(false) }

    Question(if (draft.id == null) "Tutto giusto?" else draft.title(data))
    Card(onClick = { onOpen(EntryStep.AMOUNT) }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), colors = CardDefaults.cardColors(containerColor = Hero, contentColor = OnHero)) {
        Column(Modifier.padding(20.dp)) {
            Text((if (transfer) "" else if (income) "+" else "−") + money(value, currency), fontSize = 38.sp, fontWeight = FontWeight.Bold)
            Text(when {
                transfer -> "Da ${account?.s("name")} a ${to?.s("name")}."
                account == null -> "Senza conto."
                draft.date > today -> "${if (income) "Su" else "Da"} ${account.s("name")}, dal ${formatDate(draft.date.toString())}."
                else -> "${if (income) "Su" else "Da"} ${account.s("name")}. ${if (income) "Avrai" else "Ti restano"} ${cash(accountBalance(without, account) + if (income) value else -value, currency)}."
            }, color = OnHeroMuted)
        }
    }
    Spacer(Modifier.height(12.dp))
    Panel {
        ListRow(if (transfer) "${account?.s("name")} → ${to?.s("name")}" else account?.s("name") ?: "Senza conto", "Conto", icon = account?.let { accountIcon(it, data) } ?: Icons.Default.CreditCard, iconColor = Mint.copy(alpha = .85f), onClick = { onOpen(EntryStep.ACCOUNT) }, chevron = true)
        if (!transfer) {
            RowDivider()
            val style = styleOf(category, data.categories)
            val main = category?.let { mainCategory(data.categories, it.s("id")) }
            ListRow(if (draft.splits.isNotEmpty()) "Divisa su più categorie" else category?.s("name") ?: draft.categoryName.ifBlank { "Senza categoria" }, main?.s("name")?.takeIf { it != category.s("name") } ?: "Categoria", icon = style.icon, iconColor = style.color, onClick = { onOpen(EntryStep.CATEGORY) }, chevron = true)
        }
        OutlinedTextField(draft.description, { onDraft(draft.copy(description = it.take(120))) }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("Nome, se vuoi") }, placeholder = { Text(draft.copy(description = "").title(data), color = Muted) }, singleLine = true, shape = RoundedCornerShape(16.dp),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
        val hint = remember(draft.description, draft.type, data) { if (transfer || draft.categoryId != null || draft.splits.isNotEmpty()) null else suggestCategoryId(draft.description, draft.type, data.categories, data.transactions) }
        data.categories.firstOrNull { it.s("id") == hint }?.let { c -> AssistChip({ onDraft(draft.copy(categoryId = c.s("id"), categoryName = "")) }, { Text("Mettere in “${c.s("name")}”?") }, Modifier.padding(top = 6.dp), leadingIcon = { Icon(Icons.Default.AutoAwesome, null, Modifier.size(18.dp), tint = Mint) }) }
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Pick("Oggi", draft.date == today) { onDraft(draft.copy(date = today)) }
        Pick("Ieri", draft.date == today.minusDays(1)) { onDraft(draft.copy(date = today.minusDays(1))) }
        Pick(if (draft.date in listOf(today, today.minusDays(1))) "Altro giorno" else formatDate(draft.date.toString()), draft.date !in listOf(today, today.minusDays(1))) { picking = true }
    }
    if (picking) DatePick(draft.date, { picking = false }) { onDraft(draft.copy(date = it)) }

    val debts = if (transfer) emptyList() else data.debts.filter { d -> (d.s("direction") == "i_owe") == !income && (d.s("id") == draft.debtId || !debtProgress(d, without.transactions).done) }
    if (debts.isNotEmpty()) {
        Text(if (income) "Ti stanno restituendo dei soldi?" else "Stai restituendo dei soldi?", color = Muted, fontSize = 14.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { debts.forEach { d -> Pick("${d.s("person")} · ${cash(debtProgress(d, without.transactions).left, d.s("currency", "EUR"))}", d.s("id") == draft.debtId) { onDraft(draft.copy(debtId = if (d.s("id") == draft.debtId) "" else d.s("id"))) } } }
    }

    TextButton({ more = !more }) { Text(if (more) "Meno dettagli" else "Note, scontrino, dividi la spesa", color = Mint); Icon(if (more) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, tint = Mint) }
    if (more) Panel(Modifier.padding(bottom = 12.dp)) {
        OutlinedTextField(draft.notes, { onDraft(draft.copy(notes = it)) }, Modifier.fillMaxWidth(), label = { Text("Note") }, minLines = 2, shape = RoundedCornerShape(16.dp))
        if (!transfer) {
            Spacer(Modifier.height(10.dp))
            if (draft.splits.isEmpty()) OutlinedButton({ onDraft(draft.copy(splits = listOf(SplitRow(category?.s("name") ?: draft.categoryName, plainAmountText(value)), SplitRow()), categoryId = null, categoryName = "")) }, Modifier.fillMaxWidth()) { Icon(Icons.Default.CallSplit, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Dividi su più categorie") }
            else SplitEditor(draft.splits, { onDraft(draft.copy(splits = it)) }, value, categoryNames(data, draft.type), currency) { onDraft(draft.copy(splits = emptyList())) }
        }
        fun usePhoto(uri: Uri?) { if (uri == null) return; photoBusy = true; scope.launch { runCatching { compressReceipt(context, uri) }.onSuccess { onReceipt(ReceiptChange(it, false)) }.onFailure { app.error = it.message ?: "Foto non leggibile." }; photoBusy = false } }
        var camera by remember { mutableStateOf<Uri?>(null) }
        val take = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { if (it) usePhoto(camera) }
        val choose = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { usePhoto(it) }
        Spacer(Modifier.height(10.dp)); Text("Scontrino", color = Muted, fontSize = 13.sp)
        when {
            photoBusy -> Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(18.dp), color = Mint, strokeWidth = 2.dp); Text("  Preparo la foto…", color = Muted) }
            receipt.newPhoto != null -> Row(verticalAlignment = Alignment.CenterVertically) { Text("Foto pronta", Modifier.weight(1f)); TextButton({ onReceipt(ReceiptChange()) }) { Text("Togli", color = Muted) } }
            draft.receiptPath.isNotEmpty() && !receipt.remove -> Row(verticalAlignment = Alignment.CenterVertically) { Text("Scontrino allegato", Modifier.weight(1f)); TextButton({ app.showReceipt(draft.receiptPath, draft.title(data)) }) { Text("Vedi", color = Mint) }; TextButton({ onReceipt(ReceiptChange(null, true)) }) { Text("Rimuovi", color = Danger) } }
            else -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ receiptCameraUri(context).also { camera = it; take.launch(it) } }) { Icon(Icons.Default.PhotoCamera, null, Modifier.size(18.dp)); Text("  Scatta") }
                OutlinedButton({ choose.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Icon(Icons.Default.Image, null, Modifier.size(18.dp)); Text("  Galleria") }
            }
        }
    }

    val duplicate = remember(draft, data.transactions) { draft.value?.let { findDuplicate(data.transactions, draft.payload(data), draft.id) } }
    val before = remember(draft, data.transactions) { draft.value?.takeIf { draft.id == null }?.let { previousPrice(data.transactions, draft.title(data), draft.type, it, draft.date) } }
    if (duplicate != null) Notice("C’è già un movimento uguale: ${duplicate.s("description")}, ${money(duplicate.d("amount"), currency)}, stesso giorno e stesso conto. Salva solo se è davvero un’altra spesa.")
    if (before != null) Notice("Costa più del solito: l’ultima volta erano ${money(before, currency)}, adesso ${money(value - before, currency)} in più.")
    val problem = draft.problem(data)
    if (problem != null) Text(problem, Modifier.padding(vertical = 6.dp), color = Danger)
    if (app.error.isNotBlank()) Text(app.error, Modifier.padding(vertical = 6.dp), color = Danger)
    MainButton(if (duplicate != null) "Salva lo stesso" else "Salva", enabled = problem == null && !photoBusy, busy = app.loading, onClick = onSave)
    if (draft.id != null) TextButton({ app.data.transactions.firstOrNull { it.s("id") == draft.id }?.let { app.deleteMovement(it); app.entry = null } }, Modifier.fillMaxWidth(), enabled = !app.loading) { Text("Elimina movimento", color = Danger) }
}

@Composable internal fun Notice(text: String) = Row(Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(16.dp)).background(PanelHigh).padding(12.dp)) {
    Icon(Icons.Default.Info, null, tint = Warning); Spacer(Modifier.width(10.dp)); Text(text, fontSize = 14.sp, lineHeight = 19.sp)
}

/** Nomi per i menu a tendina: principali e, subito dopo, le loro sottocategorie. */
internal fun categoryNames(data: FinanceData, type: String): List<String> = categoryTree(data.categories, type).flatMap { b -> listOf(b.main.s("name")) + b.children.map { it.s("name") } }
