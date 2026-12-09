package it.domss.finanzepersonali

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.util.concurrent.TimeUnit

/** Preferenze delle notifiche e registro di quelle già inviate (per non ripeterle). */
class NotificationSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("finance_notifications", Context.MODE_PRIVATE)

    var due: Boolean
        get() = prefs.getBoolean("due", false)
        set(v) { prefs.edit().putBoolean("due", v).apply() }
    var negativeBalance: Boolean
        get() = prefs.getBoolean("negative", false)
        set(v) { prefs.edit().putBoolean("negative", v).apply() }
    var budgets: Boolean
        get() = prefs.getBoolean("budget", false)
        set(v) { prefs.edit().putBoolean("budget", v).apply() }

    val enabledKinds: Set<NotificationKind>
        get() = buildSet {
            if (due) add(NotificationKind.DUE)
            if (negativeBalance) add(NotificationKind.NEGATIVE_BALANCE)
            if (budgets) add(NotificationKind.BUDGET)
        }
    val anyEnabled: Boolean get() = enabledKinds.isNotEmpty()

    val sentKeys: Set<String> get() = prefs.getStringSet("sent", emptySet()).orEmpty()

    fun markSent(keys: Collection<String>) {
        if (keys.isEmpty()) return
        // Conserva solo le chiavi recenti. Il mese è l'ultima "AAAA-MM" della chiave
        // (prima può esserci l'id del budget, che contiene cifre e trattini).
        val cutoff = YearMonth.now().minusMonths(2).toString()
        val kept = sentKeys.filter { key -> Regex("\\d{4}-\\d{2}").findAll(key).lastOrNull()?.value?.let { it >= cutoff } ?: false }
        prefs.edit().putStringSet("sent", (kept + keys).toSet()).apply()
    }
}

object FinanceNotifications {
    const val CHANNEL_ID = "finance_alerts"
    private const val DAILY_WORK = "finance-daily-check"
    private const val NOW_WORK = "finance-check-now"
    /** Ora del controllo giornaliero: la sera, in tempo per le scadenze del giorno dopo. */
    private val CHECK_TIME: LocalTime = LocalTime.of(18, 30)

    fun hasPermission(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 33) ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        else NotificationManagerCompat.from(context).areNotificationsEnabled()

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val channel = NotificationChannel(CHANNEL_ID, "Scadenze e avvisi", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Promemoria delle scadenze, saldo previsto sotto zero e budget in esaurimento."
        }
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    /** Pianifica (o annulla) il controllo giornaliero in base alle preferenze. */
    fun schedule(context: Context, replace: Boolean) {
        val manager = WorkManager.getInstance(context)
        if (!NotificationSettings(context).anyEnabled) { manager.cancelUniqueWork(DAILY_WORK); return }
        val now = LocalDateTime.now()
        var next = now.toLocalDate().atTime(CHECK_TIME)
        if (!next.isAfter(now)) next = next.plusDays(1)
        val request = PeriodicWorkRequestBuilder<FinanceCheckWorker>(1, TimeUnit.DAYS)
            .setInitialDelay(Duration.between(now, next).toMillis(), TimeUnit.MILLISECONDS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        manager.enqueueUniquePeriodicWork(DAILY_WORK, if (replace) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** Esegue subito un controllo (rispetta comunque le notifiche già inviate). */
    fun checkNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<FinanceCheckWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(NOW_WORK, ExistingWorkPolicy.REPLACE, request)
    }

    @SuppressLint("MissingPermission")
    fun post(context: Context, id: Int, title: String, text: String) {
        if (!hasPermission(context)) return
        ensureChannel(context)
        val open = PendingIntent.getActivity(context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        // Sulla schermata di blocco non mostriamo importi: solo un avviso generico.
        val publicVersion = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_finance)
            .setContentTitle("Finanze Personali")
            .setContentText("Nuovo avviso sulle tue finanze")
            .build()
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_finance)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(id, notification) }
    }

    fun sendTest(context: Context) = post(context, 1, "Notifiche attive", "Riceverai qui promemoria e avvisi di Finanze Personali.")
}

/** Controllo giornaliero: carica i dati e invia le notifiche previste. */
class FinanceCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val context = applicationContext
        val settings = NotificationSettings(context)
        if (!settings.anyEnabled || !FinanceNotifications.hasPermission(context)) return Result.success()

        val repo = SupabaseRepository(context)
        val session = repo.restoreSession() ?: return Result.success()
        val data = runCatching { repo.load(session) }.getOrElse { return if (runAttemptCount < 3) Result.retry() else Result.success() }

        val displayCurrency = context.getSharedPreferences("finance_display", 0).getString("currency", "EUR") ?: "EUR"
        val fx = context.getSharedPreferences("finance_fx", 0)
        val rate = fx.getString("eur_usd", null)?.toDoubleOrNull()
        val rateDate = fx.getString("date", null)
        val fresh = System.currentTimeMillis() - fx.getLong("saved_at", 0L) < 7 * 86_400_000L
        val quote = if (rate != null && rateDate != null && fresh) FxQuote(rate, rateDate) else null

        val today = LocalDate.now()
        val allowance = calculateAllowance(data, displayCurrency, quote)
        val upcoming = allowance.dues.map { UpcomingItem(it.date, it.description, it.amount, it.currency, it.income) }
        val monthEnd = projectMonthEndBalance(allowance.balance, upcoming, today) { amount, currency -> convertAmount(amount, currency, displayCurrency, quote) }
        val budgets = budgetLinesFor(data, YearMonth.from(today).toString(), quote)

        val plan = planNotifications(today, upcoming, monthEnd, budgets, settings.enabledKinds, settings.sentKeys,
            format = { amount, currency -> money(amount, currency) }, displayCurrency = displayCurrency)
        plan.forEach { FinanceNotifications.post(context, it.key.hashCode(), it.title, it.text) }
        settings.markSent(plan.map { it.key })
        return Result.success()
    }
}
