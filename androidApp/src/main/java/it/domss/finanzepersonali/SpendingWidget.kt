package it.domss.finanzepersonali

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/** Testi del widget "Puoi spendere", già pronti da mostrare. */
internal data class WidgetContent(val amount: String, val detail: String, val negative: Boolean)

private val shortDate = DateTimeFormatter.ofPattern("dd/MM")

/** Logica pura (testata): dal risultato di "Puoi spendere" ai testi del widget. */
internal fun widgetContent(allowance: Allowance, currency: String, fxMissing: Boolean): WidgetContent {
    if (fxMissing) return WidgetContent("—", "Manca il cambio EUR/USD: apri l’app", false)
    val available = allowance.available ?: return WidgetContent("—", "Apri l’app per il calcolo", false)
    val detail = allowance.payday?.let { runCatching { "fino al ${LocalDate.parse(it).format(shortDate)}" }.getOrNull() }
        ?: "Aggiungi lo stipendio come ricorrenza"
    return WidgetContent(money(available, currency), detail, available < 0)
}

internal fun widgetUpdatedLabel(updated: LocalDateTime, now: LocalDateTime): String {
    val time = "%02d:%02d".format(updated.hour, updated.minute)
    return if (updated.toLocalDate() == now.toLocalDate()) "Aggiornato alle $time" else "Aggiornato il ${updated.format(shortDate)} alle $time"
}

/** Salva l'ultimo valore calcolato e ridisegna i widget presenti sulla Home. */
object SpendingWidget {
    private const val PREFS = "finance_widget"
    private const val PERIODIC_WORK = "spending-widget-refresh"
    private const val NOW_WORK = "spending-widget-refresh-now"

    /** content = null: nessun utente collegato, il widget invita ad accedere. */
    internal fun save(context: Context, content: WidgetContent?, now: LocalDateTime = LocalDateTime.now()) {
        val prefs = context.getSharedPreferences(PREFS, 0).edit()
        if (content == null) prefs.clear()
        else prefs.putString("amount", content.amount).putString("detail", content.detail).putBoolean("negative", content.negative).putString("updated", now.toString())
        prefs.apply()
        render(context)
    }

    fun render(context: Context) {
        val manager = AppWidgetManager.getInstance(context) ?: return
        val ids = manager.getAppWidgetIds(ComponentName(context, SpendingWidgetProvider::class.java))
        if (ids.isNotEmpty()) manager.updateAppWidget(ids, views(context))
    }

    fun hasWidgets(context: Context): Boolean =
        AppWidgetManager.getInstance(context)?.getAppWidgetIds(ComponentName(context, SpendingWidgetProvider::class.java))?.isNotEmpty() == true

    private fun views(context: Context): RemoteViews {
        val prefs = context.getSharedPreferences(PREFS, 0)
        val amount = prefs.getString("amount", null)
        val updated = prefs.getString("updated", null)?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }
        val accentHex = context.getSharedPreferences("finance_theme", 0).getString("accent_hex", DEFAULT_ACCENT_HEX) ?: DEFAULT_ACCENT_HEX
        val accent = runCatching { android.graphics.Color.parseColor(accentHex) }.getOrDefault(android.graphics.Color.parseColor(DEFAULT_ACCENT_HEX))
        val open = PendingIntent.getActivity(context, 2,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return RemoteViews(context.packageName, R.layout.widget_spending).apply {
            setTextColor(R.id.widget_title, accent)
            setTextViewText(R.id.widget_amount, amount ?: "—")
            setTextColor(R.id.widget_amount, if (prefs.getBoolean("negative", false)) 0xFFFF8585.toInt() else 0xFFFFFFFF.toInt())
            setTextViewText(R.id.widget_detail, if (amount == null) "Apri l’app e accedi per vedere l’importo" else prefs.getString("detail", ""))
            setTextViewText(R.id.widget_updated, updated?.let { widgetUpdatedLabel(it, LocalDateTime.now()) } ?: "")
            setOnClickPendingIntent(R.id.widget_root, open)
        }
    }

    /** Aggiornamento in background ogni 3 ore (con rete), finché c'è almeno un widget. */
    fun schedule(context: Context) {
        val request = PeriodicWorkRequestBuilder<SpendingWidgetWorker>(3, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODIC_WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    fun refreshNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<SpendingWidgetWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(NOW_WORK, ExistingWorkPolicy.REPLACE, request)
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_WORK)
    }
}

class SpendingWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        SpendingWidget.render(context)
        SpendingWidget.schedule(context)
    }

    override fun onEnabled(context: Context) {
        SpendingWidget.schedule(context)
        SpendingWidget.refreshNow(context)
    }

    override fun onDisabled(context: Context) = SpendingWidget.cancel(context)
}

/** Ricarica i dati con la sessione salvata e ricalcola "Puoi spendere" come la Panoramica. */
class SpendingWidgetWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val context = applicationContext
        if (!SpendingWidget.hasWidgets(context)) return Result.success()
        val repo = SupabaseRepository(context)
        val session = repo.restoreSession() ?: run { SpendingWidget.save(context, null); return Result.success() }
        val data = runCatching { repo.load(session) }.getOrElse { return if (runAttemptCount < 3) Result.retry() else Result.success() }

        val currency = context.getSharedPreferences("finance_display", 0).getString("currency", "EUR") ?: "EUR"
        val fx = context.getSharedPreferences("finance_fx", 0)
        val rate = fx.getString("eur_usd", null)?.toDoubleOrNull()
        val rateDate = fx.getString("date", null)
        val fresh = System.currentTimeMillis() - fx.getLong("saved_at", 0L) < 7 * 86_400_000L
        val quote = if (rate != null && rateDate != null && fresh) FxQuote(rate, rateDate) else null

        val allowance = calculateAllowance(data, currency, quote)
        val fxMissing = quote == null && (allowance.balance == null || (allowance.payday != null && allowance.reserved == null))
        SpendingWidget.save(context, widgetContent(allowance, currency, fxMissing))
        return Result.success()
    }
}
