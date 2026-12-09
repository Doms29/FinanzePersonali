package it.domss.finanzepersonali

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import com.google.gson.JsonObject
import org.json.JSONArray
import okhttp3.OkHttpClient
import okhttp3.Request
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Simboli fissi: punto per le migliaia, virgola per i decimali (non dipendono dalla versione di Android). */
private val italianSymbols = DecimalFormatSymbols(Locale.ITALY).apply { groupingSeparator = '.'; decimalSeparator = ','; minusSign = '-' }

/** Numero con le migliaia sempre separate ("6.382"), arrotondato a metà verso l'alto come sul sito. */
internal fun groupedNumber(value: Double, decimals: Int): String =
    DecimalFormat(if (decimals > 0) "#,##0." + "0".repeat(decimals) else "#,##0", italianSymbols).apply { roundingMode = RoundingMode.HALF_UP }.format(value)

/** Stesso risultato del sito (shared-tests/money-format.json): "6.382,00 €", "6.382,00 USD". */
internal fun money(value: Double, currency: String = "EUR"): String = groupedNumber(value, 2) + " " + (if (currency == "USD") "USD" else "€")

internal data class FxQuote(val eurToUsd: Double, val date: String)

internal fun convertAmount(amount: Double, currency: String, target: String, quote: FxQuote?): Double? {
    if (amount == 0.0) return 0.0
    val source = if (currency == "USD") "USD" else "EUR"
    val destination = if (target == "USD") "USD" else "EUR"
    if (source == destination) return amount
    val rate = quote?.eurToUsd ?: return null
    return if (source == "EUR") amount * rate else amount / rate
}

internal fun currencyForAccount(data: FinanceData, accountId: String?, fallback: String = "EUR"): String = data.accounts.firstOrNull { it.s("id") == accountId }?.s("currency", fallback) ?: fallback

internal suspend fun fetchFxQuote(): FxQuote = withContext(Dispatchers.IO) {
    val request = Request.Builder().url("https://api.frankfurter.dev/v2/rates?base=EUR&quotes=USD").build()
    OkHttpClient().newCall(request).execute().use { response ->
        check(response.isSuccessful) { "Cambio online non disponibile." }
        val item = JSONArray(response.body?.string().orEmpty()).getJSONObject(0)
        FxQuote(item.getDouble("rate"), item.getString("date"))
    }
}

internal fun JsonObject.s(key: String, fallback: String = "") = get(key)?.takeUnless { it.isJsonNull }?.asString ?: fallback

internal fun JsonObject.d(key: String, fallback: Double = 0.0) = get(key)?.takeUnless { it.isJsonNull }?.asDouble ?: fallback

internal fun JsonObject.b(key: String, fallback: Boolean = false) = get(key)?.takeUnless { it.isJsonNull }?.asBoolean ?: fallback

internal fun json(vararg entries: Pair<String, Any?>) = JsonObject().apply { entries.forEach { (k, v) -> if (v == null) add(k, null) else when (v) { is Number -> addProperty(k, v); is Boolean -> addProperty(k, v); else -> addProperty(k, v.toString()) } } }

internal fun formatDate(value: String): String = runCatching { LocalDate.parse(value).format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ITALY)) }.getOrElse { value }
