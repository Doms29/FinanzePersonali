package it.domss.finanzepersonali

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.JsonObject
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun BottomSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) = ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Panel, contentColor = OnInk) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 28.dp).imePadding(), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
}

/**
 * "Allinea saldo" e "Trova la differenza": si scrive quanto c'è davvero, l'app mostra quali movimenti
 * possono spiegare la differenza e, se non si trova, la registra come rettifica.
 */
@Composable internal fun AlignSheet(app: AppModel, account: JsonObject, onDismiss: () -> Unit) {
    val data = app.data
    val id = account.s("id")
    val currency = account.s("currency", "EUR")
    val balance = accountBalance(data, account)
    var text by remember(id) { mutableStateOf("") }
    val actual = parseBalance(text)
    val report = remember(text, data) { actual?.let { findDifference(id, balance, it, data.transactions, LocalDate.now()) } }
    BottomSheet(onDismiss) {
        Text(account.s("name"), fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text("Per l’app hai ${money(balance, currency)}. Quanto hai davvero?", color = Muted)
        OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text("Saldo reale di oggi") }, placeholder = { Text("Es. 1.240,50", color = Muted) }, singleLine = true, shape = RoundedCornerShape(16.dp), isError = text.isNotBlank() && actual == null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
        if (report != null) {
            val diff = report.difference
            Text(when { diff == 0.0 -> "Tutto torna."; diff > 0 -> "Hai ${money(diff, currency)} in più di quanto dice l’app."; else -> "Ti mancano ${money(-diff, currency)} rispetto all’app." }, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            if (diff == 0.0) MainButton("Fatto") { if (id == cashAccount(data)?.s("id")) app.cashChecked(); onDismiss() }
            else {
                if (report.suspects.isNotEmpty()) Text("Potrebbe essere uno di questi:", color = Muted)
                report.suspects.take(4).forEach { s ->
                    val from = data.accounts.firstOrNull { it.s("id") == s.tx.s("account_id") }
                    val others = data.accounts.filter { it.s("id") != id && it.s("currency", "EUR") == currency }
                    Column(Modifier.fillMaxWidth()) {
                        ListRow(s.tx.s("description"), relativeDay(LocalDate.parse(s.tx.s("occurred_on")), LocalDate.now()) + " · " + when (s.reason) {
                            SuspectReason.OTHER_ACCOUNT -> "segnato ${from?.let { "su ${it.s("name")}" } ?: "senza conto"}: era qui?"
                            SuspectReason.WRONG_ACCOUNT -> "segnato qui: era su un altro conto?"
                            SuspectReason.DUPLICATE -> "sembra scritto due volte"
                        } + if (s.left != 0.0) " Resterebbero ${money(abs(s.left), currency)} da spiegare." else "", signedAmount(s.tx.s("type"), money(s.tx.d("amount"), currency)))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            when (s.reason) {
                                SuspectReason.OTHER_ACCOUNT -> if (from == null || from.s("currency", "EUR") == currency) FilledTonalButton({ app.moveToAccount(s.tx, id) }, enabled = !app.loading) { Text("Sì, sposta su ${account.s("name")}") }
                                SuspectReason.WRONG_ACCOUNT -> others.take(2).forEach { o -> FilledTonalButton({ app.moveToAccount(s.tx, o.s("id")) }, enabled = !app.loading) { Text("Era su ${o.s("name")}") } }
                                SuspectReason.DUPLICATE -> FilledTonalButton({ app.deleteMovement(s.tx) }, enabled = !app.loading) { Text("Elimina il doppione") }
                            }
                        }
                    }
                }
                var all by remember { mutableStateOf(false) }
                if (report.rows.isNotEmpty()) TextButton({ all = !all }) { Text(if (all) "Nascondi i movimenti" else "Vedi i ${report.rows.size} movimenti dal ${formatDate(report.since)}") }
                if (all) report.rows.take(40).forEach { tx -> MovementRow(tx, data, showDate = true) { app.aligning = null; app.editMovement(tx) } }
                upcomingRules(data.recurring, id).forEach { rule -> Notice("In arrivo: ${rule.s("description")}, ${money(rule.d("amount"), currency)}, il ${formatDate(rule.s("next_due"))}. Se è già in questi soldi, prima tocca “${settleLabel(rule.s("type"))}” in Piano, così non conta due volte.") }
                if (app.error.isNotBlank()) Text(app.error, color = Danger)
                Text("Se non lo trovi, puoi registrare la differenza: corregge il saldo ma non conta in entrate, uscite e budget.", color = Muted, fontSize = 14.sp)
                MainButton("Registra ${if (diff > 0) "+" else "−"}${money(abs(diff), currency)}", busy = app.loading) { app.align(account, actual!!) }
            }
        }
        if (report == null) TextButton({ onDismiss(); app.filters = TxFilters(account = id); app.open(Page.MOVEMENTS) }) { Text("Vedi i movimenti di questo conto") }
    }
}

/** "Me lo posso permettere?" */
@Composable internal fun AffordSheet(app: AppModel, allowance: Allowance, onDismiss: () -> Unit) {
    val available = allowance.available
    val next = allowance.payday?.let(LocalDate::parse)
    var text by remember { mutableStateOf("") }
    val price = parseBalance(text)?.takeIf { it > 0 }
    BottomSheet(onDismiss) {
        Text("Me lo posso permettere?", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        if (available == null || next == null) { Text("Prima aggiungi lo stipendio in Piano: serve per sapere quanto deve durare il saldo.", color = Muted); return@BottomSheet }
        OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text("Quanto costa?") }, singleLine = true, shape = RoundedCornerShape(16.dp), isError = text.isNotBlank() && price == null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
        val r = price?.let { canAfford(available, it, LocalDate.now(), next) }
        if (r == null) Text("Adesso puoi spendere ${money(available, app.currency)} fino al ${dayMonth(next)}.", color = Muted)
        else {
            Text(when (r.level) { AffordLevel.YES -> "Sì."; AffordLevel.TIGHT -> "Sì, ma poi devi stare attento."; AffordLevel.NO -> "Non ancora." }, fontSize = 30.sp, fontWeight = FontWeight.Bold, color = when (r.level) { AffordLevel.YES -> Mint; AffordLevel.TIGHT -> Warning; AffordLevel.NO -> Danger })
            Text(if (r.left < 0) "Ti mancherebbero ${money(-r.left, app.currency)} per arrivare al ${dayMonth(next)} con le spese già previste." else "Ti resterebbero ${money(r.left, app.currency)} fino al ${dayMonth(next)}: ${money(r.perDay, app.currency)} al giorno.")
        }
    }
}

@Composable internal fun TrashScreen(app: AppModel, bottom: Dp) = LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, bottom), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    if (app.data.trash.isEmpty()) item { EmptyState("Il cestino è vuoto", "I movimenti eliminati restano qui per 30 giorni.") }
    items(app.data.trash, key = { it.s("id") }) { row ->
        val tx = row.getAsJsonObject("payload") ?: return@items
        val left = runCatching { trashDaysLeft(OffsetDateTime.parse(row.s("deleted_at")).atZoneSameInstant(ZoneId.systemDefault()).toLocalDate(), LocalDate.now()) }.getOrDefault(TRASH_DAYS)
        Panel(padding = 12.dp) {
            ListRow(tx.s("description"), "${formatDate(tx.s("occurred_on"))} · ${if (left <= 1) "sparisce presto" else "ancora $left giorni"}", signedAmount(tx.s("type"), cash(tx.d("amount"), tx.s("currency", "EUR"))))
            TextButton({ app.act("Movimento recuperato.") { app.repo.restoreFromTrash(it, row.s("id")); null } }, enabled = !app.loading) { Icon(Icons.Default.RestoreFromTrash, null, Modifier.size(18.dp)); Text(" Recupera") }
        }
    }
}

/** Una proposta di categoria per un movimento già registrato. */
internal data class Reclass(val tx: JsonObject, val name: String, val from: String?, /** Già spuntata: solo se il movimento non aveva categoria. */ val preset: Boolean)

/** Logica pura (testata): categorie proposte dal catalogo per i movimenti che non ne hanno, o che stanno in un gruppo diverso. */
internal fun reclassify(data: FinanceData): List<Reclass> {
    fun group(name: String) = CATEGORY_CATALOG.firstOrNull { g -> g.name.equals(name, true) || g.aliases.orEmpty().any { it.equals(name, true) } || g.children.any { it.name.equals(name, true) } }?.name
    return data.transactions.filter { it.s("type") != "transfer" && !isAdjustment(it) && !isPending(it) && validSplits(it) == null }.mapNotNull { tx ->
        val name = catalogMatch(tx.s("description"), tx.s("type")) ?: return@mapNotNull null
        val now = categoryOf(tx, data)
        when {
            now == null -> Reclass(tx, name, tx.s("category").ifBlank { null }, true)
            // Già nel gruppo giusto ma non nella sottocategoria: si propone solo il dettaglio.
            now.s("name").equals(name, true) || now.s("parent_id").isNotEmpty() -> null
            group(now.s("name")) == null -> null
            else -> Reclass(tx, name, now.s("name"), group(now.s("name")) == group(name))
        }
    }
}

@Composable internal fun OrganizeScreen(app: AppModel, bottom: Dp) {
    val data = app.data
    val plan = remember(data.categories) { planCategories(data.categories) }
    val proposals = remember(data.transactions, data.categories) { reclassify(data) }
    val picked = remember(proposals) { mutableStateMapOf<String, Boolean>().apply { proposals.forEach { put(it.tx.s("id"), it.preset) } } }
    var create by remember { mutableStateOf(true) }
    val count = picked.count { it.value }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, bottom), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Non cambio nulla finché non tocchi Salva. I saldi restano uguali: cambia solo come sono raggruppati i movimenti.", color = Muted) }
        if (plan.create.isNotEmpty() || plan.rename.isNotEmpty()) item {
            Panel {
                SwitchLine("Aggiungi le categorie pronte", "Potrai rinominarle, spostarle o eliminarle.", create) { create = it }
                plan.rename.forEach { Text("“${it.from}” diventa “${it.to}”", Modifier.padding(top = 8.dp)) }
                CATEGORY_CATALOG.forEach { g ->
                    val children = plan.create.filter { it.parent == g.name }.map { it.name }
                    val isNew = plan.create.any { it.parent == null && it.name == g.name }
                    if (isNew || children.isNotEmpty()) Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) { IconTile(iconFor(g.icon), parseAccentColor(g.color), 34.dp); Column(Modifier.padding(start = 12.dp)) { Text(g.name, fontWeight = FontWeight.SemiBold); if (children.isNotEmpty()) Text(children.joinToString(" · "), color = Muted, fontSize = 13.sp) } }
                }
            }
        }
        if (proposals.isNotEmpty()) item {
            Panel {
                PanelTitle("Movimenti da ordinare", if (count == proposals.size) "Nessuno" else "Tutti") { val on = count != proposals.size; proposals.forEach { picked[it.tx.s("id")] = on } }
                proposals.forEach { p ->
                    val id = p.tx.s("id")
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { picked[id] = picked[id] != true }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(picked[id] == true, null, Modifier.padding(8.dp))
                        Column(Modifier.weight(1f)) { Text(p.tx.s("description")); Text("${p.from?.let { "$it → " }.orEmpty()}${p.name}", color = Muted, fontSize = 13.sp) }
                        Text(cash(p.tx.d("amount"), p.tx.s("currency", "EUR")))
                    }
                }
            }
        }
        val nothing = plan.create.isEmpty() && plan.rename.isEmpty() && proposals.isEmpty()
        if (nothing) item { EmptyState("È già tutto in ordine", "Non ho altre categorie da proporre.") }
        else item {
            MainButton("Salva", enabled = create || count > 0, busy = app.loading) {
                val chosen = proposals.filter { picked[it.tx.s("id")] == true }
                app.act(onDone = { app.dismiss("organize"); app.back() }) { organize(app.repo, it, data, plan.takeIf { create }, chosen) }
            }
        }
    }
}

/** Crea le categorie scelte e sposta i movimenti. Se si interrompe a metà si può rifare: riparte da quello che manca. */
internal suspend fun organize(repo: SupabaseRepository, session: CloudSession, data: FinanceData, plan: CategoryPlan?, chosen: List<Reclass>): String {
    val ids = data.categories.associate { it.s("name").lowercase() to it.s("id") }.toMutableMap()
    plan?.rename?.forEach { repo.update(session, "categories", it.id, json("name" to it.to)); ids[it.to.lowercase()] = it.id }
    suspend fun create(c: CategoryCreate) { ids[c.name.lowercase()] = repo.insertReturning(session, "categories", json("name" to c.name, "kind" to c.kind, "icon" to c.icon, "color" to c.color, "parent_id" to c.parent?.let { ids[it.lowercase()] })).s("id") }
    plan?.create?.forEach { create(it) }
    var moved = 0
    for (p in chosen) {
        // Senza le categorie pronte si usano solo quelle che esistono già.
        val id = ids[p.name.lowercase()] ?: continue
        repo.update(session, "transactions", p.tx.s("id"), json("category_id" to id, "category" to p.name)); moved++
    }
    return listOfNotNull(plan?.create?.size?.takeIf { it > 0 }?.let { "$it categorie aggiunte" }, if (moved == 1) "1 movimento ordinato" else if (moved > 1) "$moved movimenti ordinati" else null).joinToString(", ").ifEmpty { "Fatto" } + "."
}
