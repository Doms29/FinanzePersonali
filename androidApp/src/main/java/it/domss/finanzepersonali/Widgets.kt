package it.domss.finanzepersonali

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.*
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import androidx.work.*
import com.google.gson.Gson
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Una spesa frequente pronta da registrare con un tocco. */
internal data class WidgetExpense(val description: String, val amount: Double, val currency: String, val accountId: String, val account: String, val category: String?, val categoryId: String?)
internal data class WidgetPayment(val id: String, val title: String, val detail: String, /** Si può aggiungere senza aprire l'app: niente doppioni o ricorrenze da scegliere. */ val direct: Boolean)
internal data class WidgetBudget(val id: String, val name: String, val ratio: Double, val left: Double, val currency: String)
internal data class WidgetDue(val name: String, val date: String, val amount: Double, val currency: String, val income: Boolean)
internal data class WidgetAccount(val id: String, val name: String, val balance: Double, val currency: String)

/** Quello che i widget mostrano: ultimo stato calcolato dall'app, salvato sul telefono. */
internal data class WidgetState(
    val currency: String = "EUR", val available: Double? = null, val payday: String? = null, val note: String = "", val updated: String = "",
    val cash: WidgetAccount? = null, val card: WidgetAccount? = null, val frequent: List<WidgetExpense> = emptyList(), val payments: List<WidgetPayment> = emptyList(),
    val budgets: List<WidgetBudget> = emptyList(), val due: List<WidgetDue> = emptyList(),
)
/** Ultima spesa registrata da un widget, finché si può annullare. */
internal data class WidgetUndo(val id: String, val text: String, val amount: Double, val accountId: String, val at: Long)

private val shortDate = java.time.format.DateTimeFormatter.ofPattern("dd/MM")
internal fun widgetUpdatedLabel(updated: LocalDateTime, now: LocalDateTime): String {
    val time = "%02d:%02d".format(updated.hour, updated.minute)
    return if (updated.toLocalDate() == now.toLocalDate()) "Aggiornato alle $time" else "Aggiornato il ${updated.format(shortDate)} alle $time"
}

/** Logica pura (testata): dai dati dell'app a quello che serve ai widget. */
internal fun widgetState(data: FinanceData, allowance: Allowance, currency: String, budgets: List<BudgetLine>, events: List<PaymentEvent>, revolutId: String?, learned: Map<String, String>, now: LocalDateTime = LocalDateTime.now()): WidgetState {
    val today = now.toLocalDate()
    fun account(a: com.google.gson.JsonObject) = WidgetAccount(a.s("id"), a.s("name"), accountBalance(data, a, today), a.s("currency", "EUR"))
    val cash = cashAccount(data)
    val revolut = revolutAccount(data, revolutId)
    return WidgetState(
        currency, allowance.available, allowance.payday,
        when { allowance.available != null -> ""; allowance.balance == null && data.accounts.isNotEmpty() -> "Manca il cambio EUR/USD: apri l’app"; else -> "Aggiungi lo stipendio come ricorrenza" }, now.toString(),
        cash?.let(::account), (revolut ?: data.accounts.firstOrNull { it.s("id") != cash?.s("id") })?.takeIf { it.s("id") != cash?.s("id") }?.let(::account),
        frequentExpenses(data.transactions, today, 3).mapNotNull { tx -> val a = data.accounts.firstOrNull { it.s("id") == tx.s("account_id") } ?: return@mapNotNull null
            WidgetExpense(tx.s("description"), tx.d("amount"), a.s("currency", "EUR"), a.s("id"), a.s("name"), tx.s("category").ifBlank { null }, tx.s("category_id").ifEmpty { null }) },
        events.map { e -> val p = revolut?.let { proposePayment(e, data, it.s("id"), learned) }
            WidgetPayment(e.id, e.merchant, proposalText(e, p), p is PaymentProposal.New && revolut.s("currency", "EUR") == e.currency) },
        budgets.mapNotNull { b -> WidgetBudget(b.budget.id, b.categoryName, b.ratio ?: return@mapNotNull null, b.remaining ?: 0.0, b.budget.currency) },
        allowance.dues.take(4).map { WidgetDue(it.description, it.date.toString(), it.amount, it.currency, it.income) },
    )
}

internal enum class WidgetKind(val title: String, val receiver: Class<out GlanceAppWidgetReceiver>) {
    SPENDING("Puoi spendere", SpendingWidgetProvider::class.java), QUICK("Spesa rapida", QuickWidgetProvider::class.java), PAYMENTS("Da confermare", PaymentsWidgetProvider::class.java),
    CASH("Contanti", CashWidgetProvider::class.java), BUDGET("Budget", BudgetWidgetProvider::class.java), DUE("In arrivo", DueWidgetProvider::class.java);
    fun widget(): GlanceAppWidget = when (this) { SPENDING -> SpendingGlance(); QUICK -> QuickGlance(); PAYMENTS -> PaymentsGlance(); CASH -> CashGlance(); BUDGET -> BudgetGlance(); DUE -> DueGlance() }
}

internal object FinanceWidgets {
    private const val PREFS = "finance_widget"
    private val gson = Gson()
    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, 0)

    fun state(context: Context): WidgetState? = prefs(context).getString("state", null)?.let { runCatching { gson.fromJson(it, WidgetState::class.java) }.getOrNull() }
    fun undo(context: Context): WidgetUndo? = prefs(context).getString("undo", null)?.let { runCatching { gson.fromJson(it, WidgetUndo::class.java) }.getOrNull() }
        // Dopo l'invio non c'è più niente da togliere dalla coda: "Annulla" sparisce.
        ?.takeIf { System.currentTimeMillis() - it.at < UNDO_MS || waiting(context, it.id) }
    private fun waiting(context: Context, id: String) = SupabaseRepository(context).restoreSession()?.let { s -> OfflineStore(context).pending(s.userId).any { it.s("id") == id } } == true
    fun save(context: Context, state: WidgetState) = prefs(context).edit().putString("state", gson.toJson(state)).apply()
    fun saveUndo(context: Context, undo: WidgetUndo?) = prefs(context).edit().putString("undo", undo?.let(gson::toJson)).commit()

    fun hidden(context: Context, kind: WidgetKind) = prefs(context).getBoolean("hide_${kind.name}", false)
    fun hide(context: Context, kind: WidgetKind, value: Boolean) = prefs(context).edit().putBoolean("hide_${kind.name}", value).apply()
    fun budget(context: Context): String? = prefs(context).getString("budget", null)
    fun chooseBudget(context: Context, id: String?) = prefs(context).edit().putString("budget", id).apply()

    fun installed(context: Context): List<WidgetKind> = AppWidgetManager.getInstance(context)?.let { m -> WidgetKind.entries.filter { m.getAppWidgetIds(ComponentName(context, it.receiver)).isNotEmpty() } }.orEmpty()
    suspend fun redraw(context: Context) { installed(context).forEach { runCatching { it.widget().updateAll(context) } } }

    suspend fun publish(context: Context, data: FinanceData, allowance: Allowance, currency: String, budgets: List<BudgetLine>) {
        val inbox = PaymentInbox(context)
        save(context, widgetState(data, allowance, currency, budgets, inbox.pending(), inbox.accountId, inbox.learned)); redraw(context)
    }

    /** Uscita dall'account: i widget tornano vuoti. */
    fun clear(context: Context) { prefs(context).edit().remove("state").remove("undo").apply(); enqueue(context, OneTimeWorkRequestBuilder<WidgetWorker>().build()) }

    internal fun clearForTest(context: Context) = prefs(context).edit().clear().commit()
    private fun enqueue(context: Context, request: OneTimeWorkRequest) = WorkManager.getInstance(context).enqueueUniqueWork("widgets-now", ExistingWorkPolicy.REPLACE, request)
    fun refreshNow(context: Context) { if (installed(context).isNotEmpty()) enqueue(context, OneTimeWorkRequestBuilder<WidgetWorker>().build()) }

    /** Aggiornamento in background ogni 3 ore, finché c'è almeno un widget. */
    fun schedule(context: Context) = WorkManager.getInstance(context).enqueueUniquePeriodicWork("spending-widget-refresh", ExistingPeriodicWorkPolicy.UPDATE,
        PeriodicWorkRequestBuilder<WidgetWorker>(3, TimeUnit.HOURS).setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build())
    fun cancelIfUnused(context: Context) { if (installed(context).isEmpty()) WorkManager.getInstance(context).cancelUniqueWork("spending-widget-refresh") }

    const val UNDO_MS = 10_000L
}

/** Ricarica i dati con la sessione salvata e ridisegna i widget. */
class WidgetWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val context = applicationContext
        if (FinanceWidgets.installed(context).isEmpty()) return Result.success()
        val repo = SupabaseRepository(context)
        val session = repo.restoreSession() ?: run { FinanceWidgets.redraw(context); return Result.success() }
        val data = runCatching { repo.load(session) }.getOrElse { return if (runAttemptCount < 3) Result.retry() else Result.success() }
        val currency = context.getSharedPreferences("finance_display", 0).getString("currency", "EUR") ?: "EUR"
        val quote = cachedQuote(context)
        FinanceWidgets.publish(context, data, calculateAllowance(data, currency, quote), currency, budgetLinesFor(data, LocalDate.now().toString().take(7), quote))
        return Result.success()
    }
}

// Aspetto comune ---------------------------------------------------------------------------------------

internal class Skin(context: Context, kind: WidgetKind) {
    private val p = paletteFor(context, Look.load(context), context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES)
    private val hidden = FinanceWidgets.hidden(context, kind)
    val background = ColorProvider(p.ink); val button = ColorProvider(p.panelHigh); val accent = ColorProvider(p.accent); val onAccent = ColorProvider(p.onAccent)
    val text = ColorProvider(p.onInk); val muted = ColorProvider(p.muted); val danger = ColorProvider(p.danger); val warning = ColorProvider(p.warning)
    fun amount(value: Double, currency: String) = if (hidden) "•••• " + (if (currency == "USD") "USD" else "€") else money(value, currency)
}

internal const val EXTRA_OPEN = "open"
internal const val EXTRA_ACCOUNT = "account"
/** Apre l'app in un punto preciso: "entry", "confirm", "plan", "budget", "cash". */
internal fun openIntent(context: Context, where: String, account: String? = null): Intent = Intent(context, MainActivity::class.java)
    .setData(Uri.parse("finanze://$where/${account.orEmpty()}")).putExtra(EXTRA_OPEN, where).putExtra(EXTRA_ACCOUNT, account).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

@Composable private fun Frame(skin: Skin, open: Action, content: @Composable ColumnScope.() -> Unit) = Column(GlanceModifier.fillMaxSize().background(skin.background).cornerRadius(28.dp).padding(14.dp).clickable(open), content = content)
@Composable private fun Label(text: String, color: ColorProvider, size: Int = 14, bold: Boolean = false, modifier: GlanceModifier = GlanceModifier, align: TextAlign = TextAlign.Start, lines: Int = 1) = Text(text, modifier, TextStyle(color, size.sp, if (bold) FontWeight.Bold else FontWeight.Normal, textAlign = align), maxLines = lines)
@Composable private fun Pill(text: String, background: ColorProvider, color: ColorProvider, action: Action, modifier: GlanceModifier, detail: String? = null, detailColor: ColorProvider = color) = Column(modifier.background(background).cornerRadius(18.dp).clickable(action).padding(horizontal = 6.dp, vertical = 6.dp), Alignment.CenterVertically, Alignment.CenterHorizontally) {
    Label(text, color, 14, true, align = TextAlign.Center); if (detail != null) Label(detail, detailColor, 13, align = TextAlign.Center)
}
@Composable private fun RoundButton(icon: Int, label: String, background: ColorProvider, color: ColorProvider, action: Action, size: Dp = 44.dp) = Box(GlanceModifier.size(size).background(background).cornerRadius(size / 2).clickable(action).semantics { contentDescription = label }, Alignment.Center) { Image(ImageProvider(icon), null, GlanceModifier.size(22.dp), colorFilter = ColorFilter.tint(color)) }
@Composable private fun SignIn(skin: Skin, context: Context) = Frame(skin, actionStartActivity(openIntent(context, "home"))) { Label("Finanze Personali", skin.accent, 14, true); Label("Apri l’app e accedi", skin.muted, lines = 2) }
@Composable private fun ColumnScope.Fill() = Spacer(GlanceModifier.defaultWeight())

internal abstract class FinanceWidget(private val kind: WidgetKind) : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) = provideContent { Render(context) }
    @Composable fun Render(context: Context) { val skin = Skin(context, kind); val state = FinanceWidgets.state(context); if (state == null) SignIn(skin, context) else Body(context, skin, state) }
    @Composable protected abstract fun Body(context: Context, skin: Skin, state: WidgetState)
}

internal class SpendingGlance : FinanceWidget(WidgetKind.SPENDING) {
    @Composable override fun Body(context: Context, skin: Skin, state: WidgetState) {
        val payday = state.payday?.let(LocalDate::parse)
        Frame(skin, actionStartActivity(openIntent(context, "home"))) {
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(GlanceModifier.defaultWeight()) {
                    Label(if (payday != null) "Puoi spendere fino al ${dayMonth(payday)}" else "Puoi spendere", skin.muted, 13, lines = 2)
                    Label(state.available?.let { skin.amount(it, state.currency) } ?: "—", if ((state.available ?: 0.0) < 0) skin.danger else skin.accent, 25, true)
                }
                RoundButton(R.drawable.ic_widget_add, "Nuova spesa", skin.accent, skin.onAccent, actionStartActivity(openIntent(context, "entry")), 48.dp)
            }
            Fill()
            if (state.available != null && payday != null) Label("${skin.amount(perDay(state.available, LocalDate.now(), payday), state.currency)} al giorno", skin.text) else Label(state.note, skin.text, lines = 2)
            runCatching { LocalDateTime.parse(state.updated) }.getOrNull()?.let { Label(widgetUpdatedLabel(it, LocalDateTime.now()), skin.muted, 12) }
        }
    }
}

internal class QuickGlance : FinanceWidget(WidgetKind.QUICK) {
    @Composable override fun Body(context: Context, skin: Skin, state: WidgetState) {
        val undo = FinanceWidgets.undo(context)
        Frame(skin, actionStartActivity(openIntent(context, "home"))) {
            Row(GlanceModifier.fillMaxWidth()) {
                listOfNotNull(state.cash, state.card).ifEmpty { listOf(null) }.forEachIndexed { i, a ->
                    if (i > 0) Spacer(GlanceModifier.width(8.dp))
                    Pill(a?.name ?: "Nuova spesa", skin.accent, skin.onAccent, actionStartActivity(openIntent(context, "entry", a?.id)), GlanceModifier.defaultWeight().height(46.dp))
                }
            }
            Spacer(GlanceModifier.height(8.dp))
            if (state.frequent.isEmpty()) Label("Qui compariranno le spese che ripeti: basta registrarne una due volte.", skin.muted, lines = 3)
            else Row(GlanceModifier.fillMaxWidth()) {
                state.frequent.forEachIndexed { i, f ->
                    if (i > 0) Spacer(GlanceModifier.width(8.dp))
                    Pill(f.description, skin.button, skin.text, actionRunCallback<QuickExpenseAction>(actionParametersOf(INDEX to i, NAME to f.description)), GlanceModifier.defaultWeight().height(54.dp), skin.amount(f.amount, f.currency), skin.muted)
                }
            }
            Fill()
            if (undo != null) Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Label(undo.text, skin.accent, modifier = GlanceModifier.defaultWeight())
                Text("Annulla", GlanceModifier.padding(8.dp).clickable(actionRunCallback<UndoExpenseAction>()), TextStyle(skin.text, 14.sp, FontWeight.Bold))
            } else if (state.frequent.isNotEmpty()) Label("Un tocco e la spesa è registrata", skin.muted, 13)
        }
    }
}

internal class PaymentsGlance : FinanceWidget(WidgetKind.PAYMENTS) {
    @Composable override fun Body(context: Context, skin: Skin, state: WidgetState) {
        val events = PaymentInbox(context).pending()
        val open = actionStartActivity(openIntent(context, "confirm"))
        Frame(skin, open) {
            Label(if (events.isEmpty()) "Da confermare" else "Da confermare: ${events.size}", skin.muted, 13)
            if (events.isEmpty()) { Fill(); Label("Tutto confermato", skin.text, 16, true); Fill() }
            events.take(2).forEach { e ->
                val known = state.payments.firstOrNull { it.id == e.id }
                Row(GlanceModifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(GlanceModifier.defaultWeight()) { Label("${e.merchant} · ${skin.amount(e.amount, e.currency)}", skin.text, 15, true); Label(known?.detail ?: "Tocca per vedere", skin.muted, 13) }
                    Spacer(GlanceModifier.width(6.dp))
                    RoundButton(R.drawable.ic_widget_close, "Ignora ${e.merchant}", skin.button, skin.text, actionRunCallback<IgnorePaymentAction>(actionParametersOf(EVENT to e.id)))
                    Spacer(GlanceModifier.width(8.dp))
                    // Doppioni e ricorrenze previste si scelgono dentro l'app.
                    RoundButton(R.drawable.ic_widget_check, "Aggiungi ${e.merchant}", skin.accent, skin.onAccent, if (known?.direct == true) actionRunCallback<AddPaymentAction>(actionParametersOf(EVENT to e.id)) else open)
                }
            }
        }
    }
}

internal class CashGlance : FinanceWidget(WidgetKind.CASH) {
    @Composable override fun Body(context: Context, skin: Skin, state: WidgetState) {
        val cash = state.cash
        Frame(skin, actionStartActivity(openIntent(context, "home"))) {
            if (cash == null) { Label("Contanti", skin.accent, 14, true); Label("Crea un conto chiamato Contanti", skin.muted, lines = 3); return@Frame }
            val checked = context.getSharedPreferences("finance_tools", 0).getString("cash_checked", null) == LocalDate.now().toString()
            Label(if (checked) "In contanti" else "Hai ancora", skin.muted, 13)
            Label(skin.amount(cash.balance, cash.currency) + if (checked) "" else "?", skin.accent, 24, true)
            Fill()
            if (checked) Label("Controllato oggi", skin.text) else Row(GlanceModifier.fillMaxWidth()) {
                Pill("Sì", skin.accent, skin.onAccent, actionRunCallback<CashOkAction>(), GlanceModifier.defaultWeight().height(44.dp)); Spacer(GlanceModifier.width(8.dp))
                Pill("No", skin.button, skin.text, actionStartActivity(openIntent(context, "cash")), GlanceModifier.defaultWeight().height(44.dp))
            }
        }
    }
}

internal class BudgetGlance : FinanceWidget(WidgetKind.BUDGET) {
    @Composable override fun Body(context: Context, skin: Skin, state: WidgetState) {
        val b = state.budgets.firstOrNull { it.id == FinanceWidgets.budget(context) } ?: state.budgets.firstOrNull()
        Frame(skin, actionStartActivity(openIntent(context, "budget"))) {
            if (b == null) { Label("Budget", skin.accent, 14, true); Label("Tocca per crearne uno", skin.muted, lines = 3); return@Frame }
            val color = if (b.ratio > 1) skin.danger else if (b.ratio >= BUDGET_WARNING_RATIO) skin.warning else skin.accent
            Label(b.name, skin.muted, 13)
            Label("${percent(b.ratio)}%", color, 28, true)
            LinearProgressIndicator(b.ratio.coerceIn(0.0, 1.0).toFloat(), GlanceModifier.fillMaxWidth().padding(top = 6.dp).height(10.dp), color, skin.button)
            Fill()
            Label(if (b.left < 0) "Superato di ${skin.amount(-b.left, b.currency)}" else "Restano ${skin.amount(b.left, b.currency)}", skin.text, lines = 2)
        }
    }
}

internal class DueGlance : FinanceWidget(WidgetKind.DUE) {
    override val sizeMode = SizeMode.Exact
    @Composable override fun Body(context: Context, skin: Skin, state: WidgetState) {
        val today = LocalDate.now()
        Frame(skin, actionStartActivity(openIntent(context, "plan"))) {
            Label("In arrivo", skin.muted, 13)
            val rows = state.due.filter { it.date > today.toString() }
            if (rows.isEmpty()) Label("Niente in programma", skin.text, lines = 2)
            // Solo le righe che ci stanno intere.
            rows.take(((LocalSize.current.height.value - 46) / 44).toInt().coerceIn(1, 4)).forEach { d ->
                Row(GlanceModifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(GlanceModifier.defaultWeight()) { Label(d.name, skin.text, 14, true); Label(relativeDay(LocalDate.parse(d.date), today).substringAfter(", "), skin.muted, 12) }
                    Label((if (d.income) "+" else "") + skin.amount(d.amount, d.currency), if (d.income) skin.accent else skin.text, 14)
                }
            }
        }
    }
}

// Tocchi ------------------------------------------------------------------------------------------------

private val INDEX = ActionParameters.Key<Int>("index")
private val NAME = ActionParameters.Key<String>("name")
private val EVENT = ActionParameters.Key<String>("event")

private fun WidgetState.shift(accountId: String, delta: Double) = copy(available = available?.plus(delta), cash = cash?.let { if (it.id == accountId) it.copy(balance = it.balance + delta) else it }, card = card?.let { if (it.id == accountId) it.copy(balance = it.balance + delta) else it })

/** Registra la spesa sul telefono e la invia dopo qualche secondo: fino ad allora "Annulla" la toglie e basta. */
internal class QuickExpenseAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val state = FinanceWidgets.state(context) ?: return
        val session = SupabaseRepository(context).restoreSession() ?: return
        // L'elenco può essere cambiato mentre il widget era ancora quello vecchio: si controlla anche il nome.
        val f = state.frequent.getOrNull(parameters[INDEX] ?: return)?.takeIf { it.description == parameters[NAME] } ?: return FinanceWidgets.redraw(context)
        val now = System.currentTimeMillis()
        if (FinanceWidgets.undo(context)?.let { now - it.at < 1_500 } == true) return // doppio tocco
        val tx = newMovement(json("description" to f.description, "amount" to f.amount, "type" to "expense", "currency" to f.currency, "occurred_on" to LocalDate.now().toString(), "category" to f.category, "category_id" to f.categoryId, "account_id" to f.accountId, "notes" to ""), session.userId)
        OfflineStore(context).put(tx)
        FinanceWidgets.save(context, state.shift(f.accountId, -f.amount))
        FinanceWidgets.saveUndo(context, WidgetUndo(tx.s("id"), "${f.description}, da ${f.account}", f.amount, f.accountId, now))
        SyncPendingWorker.schedule(context, FinanceWidgets.UNDO_MS)
        FinanceWidgets.redraw(context)
    }
}

internal class UndoExpenseAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val undo = FinanceWidgets.undo(context) ?: return FinanceWidgets.redraw(context)
        val removed = OfflineStore(context).remove(undo.id) || runCatching { SupabaseRepository(context).run { restoreSession()?.let { delete(it, "transactions", undo.id); true } } }.getOrNull() == true
        if (removed) { FinanceWidgets.saveUndo(context, null); FinanceWidgets.state(context)?.let { FinanceWidgets.save(context, it.shift(undo.accountId, undo.amount)) } }
        FinanceWidgets.redraw(context)
    }
}

internal class AddPaymentAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = parameters[EVENT] ?: return
        if (PaymentInbox(context).find(id)?.status == PaymentStatus.PENDING) AddPaymentWorker.enqueue(context, id, null, null)
    }
}
internal class IgnorePaymentAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = parameters[EVENT] ?: return
        PaymentInbox(context).mark(id, PaymentStatus.IGNORED); PaymentNotifications.dismiss(context, id); FinanceWidgets.redraw(context)
    }
}
internal class CashOkAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) { markCashChecked(context); FinanceWidgets.redraw(context) }
}

abstract class FinanceWidgetReceiver : GlanceAppWidgetReceiver() {
    override fun onEnabled(context: Context) { super.onEnabled(context); FinanceWidgets.schedule(context); FinanceWidgets.refreshNow(context) }
    override fun onDisabled(context: Context) { super.onDisabled(context); FinanceWidgets.cancelIfUnused(context) }
}
// Il nome resta quello di prima: il widget già presente sulla schermata del telefono si aggiorna da solo.
class SpendingWidgetProvider : FinanceWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = SpendingGlance() }
class QuickWidgetProvider : FinanceWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = QuickGlance() }
class PaymentsWidgetProvider : FinanceWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = PaymentsGlance() }
class CashWidgetProvider : FinanceWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = CashGlance() }
class BudgetWidgetProvider : FinanceWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = BudgetGlance() }
class DueWidgetProvider : FinanceWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = DueGlance() }
