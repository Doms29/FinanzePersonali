package it.domss.finanzepersonali

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.reflect.TypeToken
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Pagamenti rilevati e preferenze, solo su questo telefono. All'uscita dall'account si cancella tutto. */
internal class PaymentInbox(context: Context) {
    val prefs: SharedPreferences = context.applicationContext.getSharedPreferences("finance_payments", Context.MODE_PRIVATE)
    private val gson = Gson()

    val enabled: Boolean get() = prefs.getBoolean("enabled", false)
    var accountId: String?
        get() = prefs.getString("account", null)
        set(v) { prefs.edit().putString("account", v).apply() }
    /** Quando è arrivata l'ultima notifica di Revolut e se è stata riconosciuta: aiuta a capire se la lettura funziona. */
    val lastRead: Pair<Long, Boolean>? get() = prefs.getLong("last_at", 0L).takeIf { it > 0 }?.let { it to prefs.getBoolean("last_known", false) }

    /** Si considerano solo le notifiche arrivate dopo l'attivazione. */
    fun setEnabled(value: Boolean) { prefs.edit().putBoolean("enabled", value).apply { if (value) putLong("since", System.currentTimeMillis()) }.apply() }
    fun wants(postedAt: Long) = enabled && postedAt >= prefs.getLong("since", Long.MAX_VALUE)
    fun noteRead(postedAt: Long, known: Boolean) { prefs.edit().putLong("last_at", postedAt).putBoolean("last_known", known).apply() }

    private fun all(): List<PaymentEvent> = runCatching {
        gson.fromJson<List<PaymentEvent>>(prefs.getString("events", "[]"), object : TypeToken<List<PaymentEvent>>() {}.type)
    }.getOrNull().orEmpty()

    fun pending(): List<PaymentEvent> = all().filter { it.status == PaymentStatus.PENDING }.sortedByDescending { it.postedAt }
    fun addedCount(): Int = all().count { it.status == PaymentStatus.ADDED }
    fun find(id: String): PaymentEvent? = all().firstOrNull { it.id == id }

    fun addIfNew(event: PaymentEvent): Boolean = synchronized(LOCK) {
        val events = all()
        if (alreadySeen(events, event)) return false
        // Quelli da confermare restano sempre; degli altri basta un registro recente contro i doppioni.
        val (open, closed) = events.partition { it.status == PaymentStatus.PENDING }
        save(open + closed.sortedByDescending { it.postedAt }.take(200) + event)
        true
    }

    fun mark(id: String, status: PaymentStatus) = synchronized(LOCK) { save(all().map { if (it.id == id) it.copy(status = status) else it }) }

    val learned: Map<String, String> get() = runCatching {
        gson.fromJson<Map<String, String>>(prefs.getString("learned", "{}"), object : TypeToken<Map<String, String>>() {}.type)
    }.getOrNull().orEmpty()

    /** Ricorda la categoria scelta per il negozio, anche se la descrizione viene cambiata. */
    fun learn(event: PaymentEvent, category: String?) = synchronized(LOCK) {
        if (!category.isNullOrBlank()) prefs.edit().putString("learned", gson.toJson(learned + ("${event.type}|${merchantKey(event.merchant)}" to category))).commit()
    }

    fun clear() = synchronized(LOCK) { prefs.edit().clear().commit() }

    @SuppressLint("ApplySharedPref")
    private fun save(events: List<PaymentEvent>) { prefs.edit().putString("events", gson.toJson(events)).commit() }

    private companion object { val LOCK = Any() }
}

/** Legge le notifiche: scarta subito tutte le app tranne Revolut e non salva mai i testi. */
class RevolutListenerService : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Al collegamento recupera le notifiche ancora presenti, arrivate mentre il servizio era fermo. */
    override fun onListenerConnected() { runCatching { activeNotifications?.forEach(::handle) } }
    override fun onNotificationPosted(sbn: StatusBarNotification?) { sbn?.let(::handle) }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    private fun handle(sbn: StatusBarNotification) {
        if (sbn.packageName != REVOLUT_PACKAGE) return
        val notification = sbn.notification ?: return
        if (notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val inbox = PaymentInbox(this)
        if (!inbox.wants(sbn.postTime)) return
        val title = notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val short = notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val long = notification.extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val payment = parseRevolutNotification(title, long) ?: parseRevolutNotification(title, short)
        inbox.noteRead(sbn.postTime, payment != null)
        if (payment == null) return
        val at = notification.`when`.takeIf { it > 0 } ?: sbn.postTime
        val date = Instant.ofEpochMilli(sbn.postTime).atZone(ZoneId.systemDefault()).toLocalDate().toString()
        val event = PaymentEvent(paymentId(sbn.key, at, payment), sbn.key, payment.type, payment.amount, payment.currency, payment.merchant, payment.pocket, date, sbn.postTime)
        if (!inbox.addIfNew(event)) return
        scope.launch {
            // Con i dati aggiornati la proposta è più precisa; senza rete si chiede comunque la conferma.
            val proposal = withTimeoutOrNull(10_000) {
                runCatching {
                    val repo = SupabaseRepository(applicationContext)
                    val data = repo.load(repo.restoreSession() ?: return@runCatching null)
                    revolutAccount(data, inbox.accountId)?.let { proposePayment(event, data, it.s("id"), inbox.learned) }
                }.getOrNull()
            }
            if (inbox.find(event.id)?.status == PaymentStatus.PENDING) PaymentNotifications.ask(applicationContext, event, proposal)
            FinanceWidgets.refreshNow(applicationContext)
        }
    }
}

internal object PaymentNotifications {
    private const val CHANNEL = "finance_payments"
    const val ACTION_ADD = "it.domss.finanzepersonali.PAYMENT_ADD"
    const val ACTION_IGNORE = "it.domss.finanzepersonali.PAYMENT_IGNORE"
    const val EXTRA_ID = "payment_id"
    const val EXTRA_RULE = "payment_rule"
    const val EXTRA_DUE = "payment_due"

    fun hasAccess(context: Context) = context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)
    fun reconnect(context: Context) { if (hasAccess(context)) runCatching { NotificationListenerService.requestRebind(ComponentName(context, RevolutListenerService::class.java)) } }

    private fun uri(event: PaymentEvent, what: String): Uri = Uri.parse("finanze-payment://$what/${event.id}")
    private fun open(context: Context, event: PaymentEvent): PendingIntent = PendingIntent.getActivity(context, 0,
        Intent(context, MainActivity::class.java).setData(uri(event, "open")).putExtra(EXTRA_ID, event.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun action(context: Context, event: PaymentEvent, name: String, label: String, what: String, rule: JsonObject? = null): NotificationCompat.Action {
        val intent = Intent(context, PaymentActionReceiver::class.java).setAction(name).setData(uri(event, what)).putExtra(EXTRA_ID, event.id)
        if (rule != null) intent.putExtra(EXTRA_RULE, rule.s("id")).putExtra(EXTRA_DUE, rule.s("next_due"))
        // Con il telefono bloccato serve prima lo sblocco.
        return NotificationCompat.Action.Builder(0, label, PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .setAuthenticationRequired(true).build()
    }

    fun ask(context: Context, event: PaymentEvent, proposal: PaymentProposal?) {
        val builder = base(context, event, paymentTitle(event), proposalText(event, proposal))
        val edit = NotificationCompat.Action.Builder(0, "Modifica", open(context, event)).build()
        when (proposal) {
            is PaymentProposal.Planned -> builder
                .addAction(action(context, event, ACTION_ADD, "Sì, è questa", "planned", proposal.rule))
                .addAction(action(context, event, ACTION_ADD, "No, è un’altra", "add"))
                .addAction(action(context, event, ACTION_IGNORE, "Ignora", "ignore"))
            is PaymentProposal.Duplicate -> builder
                .addAction(action(context, event, ACTION_IGNORE, "C’è già", "ignore"))
                .addAction(action(context, event, ACTION_ADD, "Aggiungi", "add")).addAction(edit)
            else -> builder.addAction(action(context, event, ACTION_ADD, "Aggiungi", "add")).addAction(edit)
                .addAction(action(context, event, ACTION_IGNORE, "Ignora", "ignore"))
        }
        post(context, event, builder)
    }

    fun update(context: Context, event: PaymentEvent, title: String, text: String, closeAfterMs: Long? = null) {
        val builder = base(context, event, title, text).setSilent(true)
        if (closeAfterMs != null) builder.setTimeoutAfter(closeAfterMs)
        post(context, event, builder)
    }

    fun dismiss(context: Context, id: String) = NotificationManagerCompat.from(context).cancel("payment", id.hashCode())

    private fun base(context: Context, event: PaymentEvent, title: String, text: String): NotificationCompat.Builder {
        val hidden = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_stat_finance)
            .setContentTitle("Finanze Personali").setContentText("Un pagamento da confermare").build()
        return NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_stat_finance).setContentTitle(title).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text)).setContentIntent(open(context, event)).setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH).setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(hidden)
    }

    @SuppressLint("MissingPermission")
    private fun post(context: Context, event: PaymentEvent, builder: NotificationCompat.Builder) {
        if (!FinanceNotifications.hasPermission(context)) return
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CHANNEL, "Pagamenti da confermare", NotificationManager.IMPORTANCE_HIGH).apply { description = "Chiede se aggiungere i pagamenti letti dalle notifiche di Revolut." })
        runCatching { NotificationManagerCompat.from(context).notify("payment", event.id.hashCode(), builder.build()) }
    }
}

class PaymentActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(PaymentNotifications.EXTRA_ID) ?: return
        val inbox = PaymentInbox(context)
        val event = inbox.find(id)?.takeIf { it.status == PaymentStatus.PENDING } ?: return PaymentNotifications.dismiss(context, id)
        when (intent.action) {
            PaymentNotifications.ACTION_IGNORE -> { inbox.mark(id, PaymentStatus.IGNORED); PaymentNotifications.dismiss(context, id) }
            PaymentNotifications.ACTION_ADD -> {
                PaymentNotifications.update(context, event, paymentTitle(event), "Sto salvando… Senza internet lo farò appena torna la connessione.")
                AddPaymentWorker.enqueue(context, id, intent.getStringExtra(PaymentNotifications.EXTRA_RULE), intent.getStringExtra(PaymentNotifications.EXTRA_DUE))
            }
        }
    }
}

/** Salva un pagamento confermato. Usato dalla notifica e dall'elenco "Da confermare". */
internal suspend fun confirmPayment(repo: SupabaseRepository, session: CloudSession, inbox: PaymentInbox, event: PaymentEvent, data: FinanceData, ruleId: String?, due: String?): String {
    val account = revolutAccount(data, inbox.accountId) ?: error("Scegli in Impostazioni → Pagamenti Revolut il conto su cui registrare.")
    if (account.s("currency", "EUR") != event.currency) error("La valuta del pagamento è diversa da quella del conto: aggiungilo a mano.")
    if (ruleId != null && due != null) {
        val rule = data.recurring.firstOrNull { it.s("id") == ruleId } ?: error("Ricorrenza non trovata.")
        val next = repo.settleRecurring(session, json("id" to ruleId, "next_due" to due), SettleChoice.Record(LocalDate.parse(event.date), event.amount))
        inbox.mark(event.id, PaymentStatus.ADDED)
        return settleMessage(rule, SettleChoice.Record(LocalDate.parse(event.date), event.amount), next)
    }
    val category = suggestCategory(event, data, inbox.learned)
    repo.insertPayment(session, paymentPayload(event, data, account.s("id"), category))
    inbox.mark(event.id, PaymentStatus.ADDED)
    return "Aggiunto su “${account.s("name")}”${category?.let { ", categoria “$it”" } ?: ", senza categoria"}."
}

class AddPaymentWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val context = applicationContext
        val inbox = PaymentInbox(context)
        val event = inputData.getString(PaymentNotifications.EXTRA_ID)?.let(inbox::find)?.takeIf { it.status == PaymentStatus.PENDING } ?: return Result.success()
        val repo = SupabaseRepository(context)
        return try {
            val session = repo.restoreSession() ?: error("Apri l’app e accedi.")
            val message = confirmPayment(repo, session, inbox, event, repo.load(session), inputData.getString(PaymentNotifications.EXTRA_RULE), inputData.getString(PaymentNotifications.EXTRA_DUE))
            PaymentNotifications.update(context, event, paymentTitle(event), message, closeAfterMs = 20_000)
            FinanceWidgets.refreshNow(context)
            Result.success()
        } catch (e: IOException) {
            if (runAttemptCount < 8) Result.retry() else failed(context, event, "connessione assente")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed(context, event, e.message ?: "errore sconosciuto")
        }
    }

    private fun failed(context: Context, event: PaymentEvent, reason: String): Result {
        PaymentNotifications.update(context, event, "Non salvato: ${event.merchant}", "${reason.trimEnd('.')}. Lo trovi in Da confermare.")
        return Result.failure()
    }

    companion object {
        fun enqueue(context: Context, id: String, rule: String?, due: String?) {
            val request = OneTimeWorkRequestBuilder<AddPaymentWorker>()
                .setInputData(workDataOf(PaymentNotifications.EXTRA_ID to id, PaymentNotifications.EXTRA_RULE to rule, PaymentNotifications.EXTRA_DUE to due))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS).build()
            WorkManager.getInstance(context).enqueueUniqueWork("payment-$id", ExistingWorkPolicy.KEEP, request)
        }
    }
}
