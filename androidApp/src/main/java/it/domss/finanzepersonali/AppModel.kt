package it.domss.finanzepersonali

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Pagine dell'app. Le prime quattro stanno nella barra in basso; le altre si aprono sopra e hanno "Indietro". */
internal enum class Page(val title: String) {
    HOME("Home"), MOVEMENTS("Movimenti"), PLAN("Piano"), ANALYSIS("Analisi"),
    ACCOUNTS("Conti"), CONFIRM("Da confermare"), CATEGORIES("Categorie"), ORGANIZE("Organizza categorie"), TRASH("Cestino"),
    SETTINGS("Impostazioni"), LOOK("Aspetto"), REVOLUT("Pagamenti Revolut"), ALERTS("Avvisi"), SECURITY("Sicurezza"), BACKUP("Backup"), UPDATES("Aggiornamenti");
    val main: Boolean get() = ordinal < 4
}
internal enum class PlanTab(val title: String) { UPCOMING("In arrivo"), BUDGET("Budget"), GOALS("Obiettivi"), PEOPLE("Persone") }

/** Finestre che modificano un elemento. */
internal sealed interface Editor {
    data class Account(val item: JsonObject?) : Editor
    data class Recurring(val item: JsonObject?) : Editor
    data class Goal(val item: JsonObject?) : Editor
    data class Budget(val item: JsonObject?) : Editor
    data class Category(val item: JsonObject?, val parent: String? = null) : Editor
    data class Debt(val item: JsonObject?) : Editor
}
internal data class EntryStart(val draft: EntryDraft, val step: EntryStep)

/** Per quanto resta visibile l'avviso "Movimento eliminato · Annulla" (come sul sito). */
private const val UNDO_DELETE_MS = 6_000L

/** Stato e azioni condivisi dalle schermate. */
@Stable
internal class AppModel(val context: Context, val repo: SupabaseRepository, val scope: CoroutineScope) {
    val snackbar = SnackbarHostState()
    val inbox = PaymentInbox(context)
    private val tools = context.getSharedPreferences("finance_tools", 0)

    var session by mutableStateOf(repo.restoreSession())
    var ready by mutableStateOf(false)
    var data by mutableStateOf(FinanceData())
    var loading by mutableStateOf(false)
    var error by mutableStateOf("")
    var banner by mutableStateOf("")
    var payments by mutableStateOf(inbox.pending())
    var filters by mutableStateOf(TxFilters())
    var planTab by mutableStateOf(PlanTab.UPCOMING)

    var entry by mutableStateOf<EntryStart?>(null)
    var editor by mutableStateOf<Editor?>(null)
    var deleting by mutableStateOf<DeleteTarget?>(null)
    var aligning by mutableStateOf<String?>(null)
    var settling by mutableStateOf<JsonObject?>(null)
    var saving by mutableStateOf<JsonObject?>(null)
    var affording by mutableStateOf(false)
    var receiptView by mutableStateOf<Pair<String, ImageBitmap>?>(null)

    var currency by mutableStateOf(context.getSharedPreferences("finance_display", 0).getString("currency", "EUR") ?: "EUR")
        private set
    var quote by mutableStateOf(cachedQuote(context, 86_400_000L))

    // Navigazione -----------------------------------------------------------------------------------
    private var stack by mutableStateOf(listOf(Page.HOME))
    val page: Page get() = stack.last()
    fun open(next: Page) { error = ""; if (next != page) stack = if (next.main) listOf(next) else stack + next }
    fun openPlan(tab: PlanTab) { planTab = tab; open(Page.PLAN) }
    /** false se non c'è una pagina a cui tornare (si esce dall'app). */
    fun back(): Boolean { error = ""; if (stack.size > 1) stack = stack.dropLast(1) else if (page != Page.HOME) stack = listOf(Page.HOME) else return false; return true }
    val canGoBack: Boolean get() = stack.size > 1 || page != Page.HOME

    // Preferenze ------------------------------------------------------------------------------------
    fun showIn(code: String) { currency = code; context.getSharedPreferences("finance_display", 0).edit().putString("currency", code).apply() }
    fun hideAmounts(hide: Boolean) { hideAmountsState.value = hide; tools.edit().putBoolean("hide", hide).apply() }
    var cashCheckOn by mutableStateOf(tools.getBoolean("cash_check", true)); private set
    var lastCashCheck by mutableStateOf(tools.getString("cash_checked", null)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }); private set
    fun remindCash(on: Boolean) { cashCheckOn = on; tools.edit().putBoolean("cash_check", on).apply() }
    fun cashChecked() { lastCashCheck = LocalDate.now(); markCashChecked(context) }
    var dismissed by mutableStateOf(tools.getStringSet("dismissed", emptySet()).orEmpty()); private set
    /** Nasconde per sempre un suggerimento della Home. */
    fun dismiss(key: String) { dismissed = dismissed + key; tools.edit().putStringSet("dismissed", dismissed).apply() }
    init { hideAmountsState.value = tools.getBoolean("hide", false) }

    // Dati ------------------------------------------------------------------------------------------
    fun refresh(fx: Boolean = false) {
        val active = session ?: return
        if (loading) return
        loading = true; error = ""
        scope.launch {
            if (!ready) runCatching { repo.cached(active) }.getOrNull()?.let { data = it; ready = true }
            runCatching {
                var snapshot = repo.load(active)
                var batches = 0
                while (snapshot.offlineSince == null && batches < 10 && repo.generateDueMovements(active, snapshot)) { snapshot = repo.load(active); batches++ }
                snapshot
            }.onSuccess { data = it }.onFailure { error = it.message ?: "Sincronizzazione non riuscita." }
            loading = false; ready = true
        }
        if (fx || quote == null) scope.launch { runCatching { fetchFxQuote() }.onSuccess { quote = it; saveQuote(context, it) } }
    }

    /** Esegue un'azione sul server, rilegge i dati e mostra l'esito. Una alla volta: il doppio tocco non fa nulla. */
    fun act(done: String? = null, onDone: () -> Unit = {}, block: suspend (CloudSession) -> String?) {
        val active = session ?: return
        if (loading) return
        loading = true; error = ""; banner = ""
        scope.launch {
            runCatching { block(active) }
                .onSuccess { message ->
                    // Il salvataggio è riuscito: se fallisce solo la rilettura, non va ripetuto.
                    runCatching { repo.load(active) }.onSuccess { data = it }.onFailure { error = "Salvato, ma i dati non sono aggiornati: trascina verso il basso per aggiornare." }
                    banner = message ?: done.orEmpty(); onDone()
                }
                .onFailure { error = if (it is IOException) "Per questa operazione serve internet." else it.message ?: "Operazione non riuscita." }
            loading = false
        }
    }

    fun save(table: String, id: String?, values: JsonObject, onDone: () -> Unit = {}) =
        act(if (id == null) "Salvato." else "Modifiche salvate.", onDone) { if (id == null) repo.insert(it, table, values) else repo.update(it, table, id, values); null }

    // Movimenti -------------------------------------------------------------------------------------
    fun newEntry(draft: EntryDraft = EntryDraft(), step: EntryStep = EntryStep.AMOUNT) { error = ""; entry = EntryStart(draft, step) }
    fun editMovement(tx: JsonObject) = newEntry(EntryDraft.edit(tx), EntryStep.SUMMARY)

    fun saveEntry(draft: EntryDraft, receipt: ReceiptChange, onDone: () -> Unit) = act(onDone = onDone) { active ->
        val values = draft.payload(data)
        var uploaded: String? = null
        try {
            // Prima si carica la foto nuova, poi si salva il movimento che la indica.
            receipt.newPhoto?.let { photo -> uploaded = newReceiptPath(active.userId).also { repo.uploadReceipt(active, it, photo); values.addProperty("receipt_path", it) } }
            if (receipt.remove) values.add("receipt_path", JsonNull.INSTANCE)
            val payment = draft.payment
            val online = when {
                payment != null -> {
                    values.addProperty("external_id", PAYMENT_ID_PREFIX + payment.id); values.addProperty("source_label", paymentSourceLabel(payment, data))
                    repo.insertPayment(active, values)
                    inbox.learn(payment, values.s("category")); inbox.mark(payment.id, PaymentStatus.ADDED); PaymentNotifications.dismiss(context, payment.id)
                    true
                }
                draft.id == null -> repo.addMovement(active, values)
                else -> { repo.changeMovement(active, draft.id, values); true }
            }
            if (receipt.changed && draft.receiptPath.isNotEmpty()) runCatching { repo.deleteReceipt(active, draft.receiptPath) }
            if (!online) "Salvato sul telefono. Lo invio appena torna internet." else if (draft.id == null) "Salvato." else "Modifiche salvate."
        } catch (e: Exception) {
            uploaded?.let { path -> runCatching { repo.deleteReceipt(active, path) } }
            throw e
        }
    }

    /** Eliminazione immediata; per qualche secondo "Annulla" la recupera, poi resta 30 giorni nel cestino. */
    fun deleteMovement(tx: JsonObject) = act(onDone = {
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = withTimeoutOrNull(UNDO_DELETE_MS) { snackbar.showSnackbar("Eliminato: ${tx.s("description")}", actionLabel = "Annulla", withDismissAction = true, duration = SnackbarDuration.Indefinite) }
            if (result == SnackbarResult.ActionPerformed) act("Movimento ripristinato.") { if (isPending(tx)) repo.addMovement(it, forServer(tx)) else repo.insert(it, "transactions", tx); null }
        }
    }) { repo.removeMovement(it, tx.s("id")); null }

    fun moveToAccount(tx: JsonObject, accountId: String) = act("${tx.s("description")} spostato su ${data.accounts.firstOrNull { it.s("id") == accountId }?.s("name")}.") {
        repo.changeMovement(it, tx.s("id"), json("account_id" to accountId)); null
    }

    fun align(account: JsonObject, actual: Double) = act(onDone = { aligning = null; if (account.s("id") == cashAccount(data)?.s("id")) cashChecked() }) { active ->
        // Rilegge prima i dati: conta anche ciò che è stato inserito da un altro dispositivo.
        adjustmentPayload(repo.load(active), account.s("id"), actual)?.let { repo.addMovement(active, it) }
        "Saldo di “${account.s("name")}” allineato a ${money(actual, account.s("currency", "EUR"))}."
    }

    fun settle(rule: JsonObject, choice: SettleChoice) = act(onDone = { settling = null }) { settleMessage(rule, choice, repo.settleRecurring(it, rule, choice)) }

    fun showReceipt(path: String, title: String) {
        val active = session ?: return
        scope.launch {
            runCatching {
                val bytes = repo.downloadReceipt(active, path)
                withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) } ?: error("Foto non leggibile.")
            }.onSuccess { receiptView = title.ifBlank { "Scontrino" } to it.asImageBitmap() }.onFailure { error = "Scontrino non disponibile: ${it.message ?: "errore sconosciuto"}" }
        }
    }

    // Pagamenti letti dalle notifiche ---------------------------------------------------------------
    fun ignorePayment(event: PaymentEvent) { inbox.mark(event.id, PaymentStatus.IGNORED); PaymentNotifications.dismiss(context, event.id) }

    fun editPayment(event: PaymentEvent) {
        val account = revolutAccount(data, inbox.accountId)
        newEntry(EntryDraft.edit(paymentPayload(event, data, account?.s("id").orEmpty(), suggestCategory(event, data, inbox.learned))).copy(accountId = account?.s("id"), payment = event), EntryStep.SUMMARY)
    }

    fun addPayments(chosen: List<Pair<PaymentEvent, PaymentProposal.Planned?>>) = act { active ->
        var message: String? = null
        for ((event, planned) in chosen) {
            message = confirmPayment(repo, active, inbox, event, data, planned?.rule?.s("id"), planned?.rule?.s("next_due"))
            PaymentNotifications.dismiss(context, event.id)
        }
        if (chosen.size == 1) message else "${chosen.size} pagamenti aggiunti."
    }

    fun delete(target: DeleteTarget) {
        val id = target.item.s("id")
        val used = target.table == "accounts" && (data.transactions.any { it.s("account_id") == id || it.s("to_account_id") == id } || data.recurring.any { it.s("account_id") == id || it.s("to_account_id") == id })
        deleting = null
        if (target.table == "accounts" && data.accounts.size <= 1) error = "Deve rimanere almeno un conto."
        else if (used) error = "Questo conto è collegato a movimenti o ricorrenze. Modifica prima i collegamenti."
        else act("Eliminato.") { repo.delete(it, target.table, id); null }
    }

    fun signOut() = scope.launch {
        repo.logout(session)
        session = null; data = FinanceData(); ready = false; stack = listOf(Page.HOME); error = ""; banner = ""
        FinanceWidgets.clear(context)
    }
}

internal fun markCashChecked(context: Context) = context.getSharedPreferences("finance_tools", 0).edit().putString("cash_checked", LocalDate.now().toString()).apply()

/** Ultimo cambio EUR/USD scaricato, se non è troppo vecchio. */
internal fun cachedQuote(context: Context, maxAgeMs: Long = 7 * 86_400_000L): FxQuote? {
    val fx = context.getSharedPreferences("finance_fx", 0)
    val rate = fx.getString("eur_usd", null)?.toDoubleOrNull() ?: return null
    val date = fx.getString("date", null) ?: return null
    return if (System.currentTimeMillis() - fx.getLong("saved_at", 0L) < maxAgeMs) FxQuote(rate, date) else null
}
internal fun saveQuote(context: Context, quote: FxQuote) = context.getSharedPreferences("finance_fx", 0).edit().putString("eur_usd", quote.eurToUsd.toString()).putString("date", quote.date).putLong("saved_at", System.currentTimeMillis()).apply()
