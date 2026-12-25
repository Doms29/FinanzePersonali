package it.domss.finanzepersonali

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import kotlin.math.abs

@Composable
internal fun HomeScreen(app: AppModel, allowance: Allowance, budgets: List<BudgetLine>, bottom: Dp) {
    val data = app.data
    val today = LocalDate.now()
    val nextIncome = allowance.payday?.let(LocalDate::parse)
    val fxMissing = allowance.balance == null && data.accounts.isNotEmpty()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, bottom), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "allowance") {
            Card(Modifier.fillMaxWidth().tourTarget("allowance"), shape = RoundedCornerShape(30.dp), colors = CardDefaults.cardColors(containerColor = Hero, contentColor = OnHero)) {
                Column(Modifier.padding(20.dp)) {
                    if (allowance.available != null && nextIncome != null) {
                        Text("Puoi spendere fino al ${dayMonth(nextIncome)}", color = OnHeroMuted)
                        RollingAmount(allowance.available, app.currency, TextStyle(fontSize = 44.sp, fontWeight = FontWeight.Bold), OnHero)
                        if (allowance.available > 0) Text("${cash(perDay(allowance.available, today, nextIncome), app.currency)} al giorno", fontWeight = FontWeight.SemiBold)
                        val out = (allowance.reserved ?: 0.0) + allowance.setAside
                        Text((if (out > 0) "Già tolti ${cash(out, app.currency)} di spese previste. " else "") + "Sui conti hai ${cash(allowance.balance ?: 0.0, app.currency)}.", Modifier.padding(top = 6.dp), color = OnHeroMuted, fontSize = 14.sp)
                        Row(Modifier.padding(top = 12.dp)) { FilledTonalButton({ app.affording = true }, colors = ButtonDefaults.filledTonalButtonColors(containerColor = OnHero.copy(alpha = .12f), contentColor = OnHero)) { Text("Me lo posso permettere?") } }
                    } else {
                        Text("Sui tuoi conti", color = OnHeroMuted)
                        RollingAmount(allowance.balance, app.currency, TextStyle(fontSize = 44.sp, fontWeight = FontWeight.Bold), OnHero)
                        Text(if (fxMissing) "Manca il cambio online per sommare euro e dollari." else "Aggiungi lo stipendio per sapere quanto puoi spendere fino al prossimo.", color = OnHeroMuted, fontSize = 14.sp)
                        if (!fxMissing) TextButton({ app.openPlan(PlanTab.UPCOMING); app.editor = Editor.Recurring(null) }) { Text("Aggiungi lo stipendio", color = OnHero, fontWeight = FontWeight.SemiBold) }
                    }
                }
            }
        }
        item(key = "accounts") { Accounts(app) }
        suggestions(app, today)
        if (app.payments.isNotEmpty()) item(key = "payments") {
            Panel(onClick = { app.open(Page.CONFIRM) }) { ListRow(if (app.payments.size == 1) "1 pagamento da confermare" else "${app.payments.size} pagamenti da confermare", app.payments.take(2).joinToString(" · ") { it.merchant }, icon = Icons.Default.NotificationsActive, iconColor = Mint.copy(alpha = .85f), chevron = true) }
        }
        val due = data.recurring.filter { it.b("active") }.sortedBy { it.s("next_due") }.take(3)
        if (due.isNotEmpty()) item(key = "due") {
            Panel {
                PanelTitle("In arrivo", "Vedi tutto") { app.openPlan(PlanTab.UPCOMING) }
                due.forEachIndexed { i, r ->
                    if (i > 0) RowDivider()
                    val style = styleOf(data.categories.firstOrNull { it.s("name").equals(r.s("category"), true) }, data.categories)
                    ListRow(r.s("description"), relativeDay(LocalDate.parse(r.s("next_due")), today), signedAmount(r.s("type"), cash(r.d("amount"), currencyForAccount(data, r.s("account_id").ifBlank { null }, r.s("currency", "EUR")))), if (r.s("type") == "income") Mint else OnInk, style.icon, style.color)
                }
            }
        }
        if (budgets.isNotEmpty()) item(key = "budgets") {
            Panel { PanelTitle("Budget del mese", "Vedi tutto") { app.openPlan(PlanTab.BUDGET) }; budgets.take(3).forEach { BudgetLineView(it); Spacer(Modifier.height(10.dp)) } }
        }
        item(key = "recent") {
            Panel {
                PanelTitle("Ultimi movimenti", if (data.transactions.isEmpty()) null else "Vedi tutti") { app.open(Page.MOVEMENTS) }
                if (data.transactions.isEmpty()) Text("Tocca + per registrare il primo.", color = Muted)
                data.transactions.filter { it.s("occurred_on") <= today.toString() }.take(5).forEachIndexed { i, tx -> if (i > 0) RowDivider(); MovementRow(tx, data, showDate = true) { if (!isAdjustment(tx)) app.editMovement(tx) } }
            }
        }
    }
}

/** I conti con il saldo di oggi: toccandone uno si controlla e si corregge. Sotto, il prelievo in un tocco. */
@Composable private fun Accounts(app: AppModel) {
    val data = app.data
    Column(Modifier.tourTarget("accounts"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        data.accounts.take(4).chunked(2).forEach { line ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                line.forEach { a -> Panel(Modifier.weight(1f), onClick = { app.aligning = a.s("id") }) { Text(a.s("name"), color = Muted, maxLines = 1); Text(cash(accountBalance(data, a), a.s("currency", "EUR")), fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 1) } }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            withdrawalDraft(data, app.inbox.accountId)?.let { draft -> AssistChip({ app.newEntry(draft) }, { Text("Prelievo") }, leadingIcon = { Icon(Icons.Default.Payments, null, Modifier.size(18.dp), tint = Mint) }) }
            AssistChip({ app.open(Page.ACCOUNTS) }, { Text(if (data.accounts.isEmpty()) "Aggiungi un conto" else "Gestisci i conti") }, leadingIcon = { Icon(Icons.Default.AccountBalanceWallet, null, Modifier.size(18.dp), tint = Mint) })
        }
    }
}

/** Promemoria che compaiono solo quando servono e si possono chiudere. */
private fun LazyListScope.suggestions(app: AppModel, today: LocalDate) {
    val data = app.data
    data.transactions.firstOrNull { it.s(PENDING_ERROR_FIELD).isNotEmpty() }?.let { tx -> item(key = "rejected") { Panel(onClick = { app.editMovement(tx) }) { ListRow("Un movimento non è stato accettato", "${tx.s("description")}: ${tx.s(PENDING_ERROR_FIELD)} Tocca per correggerlo.", icon = Icons.Default.SyncProblem, iconColor = Danger, chevron = true) } } }
    val cash = cashAccount(data)
    if (app.cashCheckOn && cash != null && isCashCheckDue(app.lastCashCheck, today)) item(key = "cash") {
        Panel {
            Text("Hai ancora ${cash(accountBalance(data, cash), cash.s("currency", "EUR"))} in contanti?", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ app.cashChecked() }, Modifier.weight(1f)) { Text("Sì") }
                FilledTonalButton({ app.aligning = cash.s("id") }, Modifier.weight(1f)) { Text("No") }
            }
        }
    }
    val loose = data.transactions.count { it.s("type") != "transfer" && !isAdjustment(it) && categoryOf(it, data) == null }
    if (loose >= 3 && "organize" !in app.dismissed) item(key = "organize") {
        Panel(onClick = { app.open(Page.ORGANIZE) }) { ListRow("$loose movimenti senza categoria", "Ti propongo categorie e sottocategorie: decidi tu.", icon = Icons.Default.AutoAwesome, iconColor = Mint.copy(alpha = .85f), trailing = { IconButton({ app.dismiss("organize") }) { Icon(Icons.Default.Close, "Nascondi", tint = Muted) } }) }
    }
    val last = previousMonth(today.toString().take(7))
    if (today.dayOfMonth <= 7 && "recap_$last" !in app.dismissed) monthRecap(data, last, app.currency, app.quote)?.let { text ->
        item(key = "recap") { Panel(onClick = { app.open(Page.ANALYSIS) }) { ListRow("Com’è andato ${fullMonthName(last).substringBefore(' ').lowercase()}", text, icon = Icons.Default.BarChart, iconColor = Mint.copy(alpha = .85f), trailing = { IconButton({ app.dismiss("recap_$last") }) { Icon(Icons.Default.Close, "Nascondi", tint = Muted) } }) } }
    }
}

/** Riepilogo di un mese in una frase; null se il mese è vuoto o manca il cambio. */
internal fun monthRecap(data: FinanceData, month: String, currency: String, quote: FxQuote?): String? {
    val trends = buildTrends(data, currency, quote, month) ?: return null
    val now = trends.totals.last(); val before = trends.totals[trends.totals.size - 2]
    if (now.income == 0.0 && now.expense == 0.0) return null
    val change = now.expense - before.expense
    val top = trends.categories.firstOrNull { it.current > 0 }
    return listOfNotNull(
        "Entrati ${cash(now.income, currency)}, usciti ${cash(now.expense, currency)}.",
        if (before.expense > 0 && abs(change) >= 1) "${cash(abs(change), currency)} ${if (change > 0) "in più" else "in meno"} del mese prima." else null,
        top?.let { "Di più in ${it.category}: ${cash(it.current, currency)}." },
    ).joinToString(" ")
}

private val MONTHS = listOf("gennaio", "febbraio", "marzo", "aprile", "maggio", "giugno", "luglio", "agosto", "settembre", "ottobre", "novembre", "dicembre")
internal fun dayMonth(date: LocalDate) = "${date.dayOfMonth} ${MONTHS[date.monthValue - 1]}"
internal fun relativeDay(date: LocalDate, today: LocalDate): String = when (val days = java.time.temporal.ChronoUnit.DAYS.between(today, date)) {
    0L -> "Oggi"; 1L -> "Domani"; -1L -> "Ieri"
    in 2L..30L -> "${dayMonth(date)}, tra $days giorni"
    else -> dayMonth(date) + if (date.year != today.year) " ${date.year}" else ""
}
