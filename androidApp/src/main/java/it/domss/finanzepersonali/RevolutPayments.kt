package it.domss.finanzepersonali

import com.google.gson.JsonObject
import java.security.MessageDigest
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs

/**
 * Pagamenti letti dalle notifiche di Revolut (logica pura, testata).
 * Si riconoscono solo i testi noti, in inglese: tutto il resto (rifiutati, verifiche, pubblicità) viene ignorato.
 * Nessun movimento nasce da qui senza la conferma dell'utente.
 */
internal const val REVOLUT_PACKAGE = "com.revolut.revolut"

/** Inizio di transactions.external_id per i movimenti confermati da una notifica: impedisce i doppioni. */
internal const val PAYMENT_ID_PREFIX = "revolut-notif:"

internal data class ParsedPayment(val type: String, val amount: Double, val currency: String, val merchant: String, val pocket: String?)

internal enum class PaymentStatus { PENDING, ADDED, IGNORED }

/** Un pagamento rilevato. Non contiene il testo della notifica né il saldo. */
internal data class PaymentEvent(
    val id: String, val sourceKey: String, val type: String, val amount: Double, val currency: String,
    val merchant: String, val pocket: String?, val date: String, val postedAt: Long, val status: PaymentStatus = PaymentStatus.PENDING,
)

private const val AMOUNT = "([€$])\\s?(\\d[\\d.,]*)"
private val PAID = Regex("\\bPaid $AMOUNT at (.+)", RegexOption.IGNORE_CASE)
/** Testo usato da fine dicembre 2026: "You spent €42.50", poi il saldo. Il negozio è solo nel titolo; frasi come "You spent €200 this week" non passano. */
private val SPENT = Regex("^[^\\p{L}\\p{N}]*You spent $AMOUNT[^\\p{L}\\p{N}]*(?:([^\\n:]+?) balance:[\\s\\S]*)?$", RegexOption.IGNORE_CASE)
private val RECEIVED = Regex("^You received $AMOUNT", RegexOption.IGNORE_CASE)
private val RECEIVED_FROM = Regex("\\bPayment received from (.+?)(?:\\.\\s*Tap for details.*)?$", RegexOption.IGNORE_CASE)
private val POCKET = Regex("([\\p{L}\\p{N}][^\\n:]*?) Balance:", RegexOption.IGNORE_CASE)
private val REJECTED = Regex("\\b(declined|failed|verify|reverted|cancelled|canceled)\\b", RegexOption.IGNORE_CASE)
private val ENGLISH_NUMBER = Regex("^(\\d{1,3}(,\\d{3})+|\\d+)(\\.\\d{1,2})?$")

/** Importo all'inglese: "1,200" = milleduecento, "21.96" = ventuno e novantasei. null se non è chiaro. */
internal fun parseEnglishAmount(value: String): Double? {
    val clean = value.trimEnd('.', ',')
    return if (ENGLISH_NUMBER.matches(clean)) clean.replace(",", "").toDouble().takeIf { it > 0 } else null
}

/** Nome del pocket; "EUR" è il conto principale, non un pocket. */
private fun pocketName(value: String?): String? = value?.trim()?.takeUnless { it.isEmpty() || it.matches(Regex("[A-Z]{3}")) }
private fun cleanName(value: String): String = value.replace(Regex("\\s+"), " ").trim().trimEnd('.').take(200)

internal fun parseRevolutNotification(title: String, text: String): ParsedPayment? {
    fun currency(symbol: String) = if (symbol == "$") "USD" else "EUR"
    val heading = title.trim()
    RECEIVED.find(heading)?.let { match ->
        val amount = parseEnglishAmount(match.groupValues[2]) ?: return null
        val sender = RECEIVED_FROM.find(text.replace('\n', ' ').trim())?.groupValues?.get(1)?.let(::cleanName).orEmpty()
        return ParsedPayment("income", amount, currency(match.groupValues[1]), sender.ifEmpty { "Entrata Revolut" }, null)
    }
    // Il titolo di un pagamento riuscito è il nome del negozio: si controlla la frase intera, non il nome.
    if (heading.startsWith("Payment ", true) && REJECTED.containsMatchIn(heading) || heading.startsWith("Verify ", true)) return null
    SPENT.find(text.trim())?.let { match ->
        val amount = parseEnglishAmount(match.groupValues[2]) ?: return null
        return ParsedPayment("expense", amount, currency(match.groupValues[1]), cleanName(heading).ifEmpty { "Pagamento Revolut" }, pocketName(match.groupValues[3]))
    }
    val match = PAID.find(text) ?: return null
    val amount = parseEnglishAmount(match.groupValues[2]) ?: return null
    val rest = match.groupValues[3].substringBefore('⚠')
    val merchant = if (heading.isNotEmpty() && rest.startsWith(heading, true)) heading else rest
    val balanceLine = text.substring(match.range.first).let { it.substringAfter('\n', it.substringAfter('⚠', "")) }
    val pocket = POCKET.find(balanceLine)?.groupValues?.get(1).let(::pocketName)
    return ParsedPayment("expense", amount, currency(match.groupValues[1]), cleanName(merchant).ifEmpty { "Pagamento Revolut" }, pocket)
}

/** Identificativo stabile: la stessa notifica riletta non crea un secondo pagamento. */
internal fun paymentId(sourceKey: String, postedAt: Long, p: ParsedPayment): String =
    MessageDigest.getInstance("SHA-256").digest("$sourceKey|$postedAt|${p.type}|${p.amount}|${p.merchant}".toByteArray())
        .joinToString("") { "%02x".format(Locale.ROOT, it) }.take(32)

private const val SAME_NOTIFICATION_MS = 120_000L

/** true se è un aggiornamento della stessa notifica; due spese uguali hanno notifiche diverse e restano due. */
internal fun alreadySeen(seen: List<PaymentEvent>, event: PaymentEvent): Boolean = seen.any {
    it.id == event.id || it.sourceKey == event.sourceKey && it.type == event.type && it.amount == event.amount && it.merchant == event.merchant &&
        abs(it.postedAt - event.postedAt) < SAME_NOTIFICATION_MS
}

internal fun merchantKey(value: String): String = value.lowercase(Locale.ITALIAN).replace(Regex("\\s+"), " ").trim()

private fun nameTokens(value: String): Set<String> = merchantKey(value).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length >= 4 }.toSet()
private fun similarNames(a: String, b: String): Boolean = merchantKey(a) == merchantKey(b) || nameTokens(a).any { it in nameTokens(b) }
private fun sameCents(a: Double, b: Double): Boolean = Math.round(a * 100) == Math.round(b * 100)
private fun daysBetween(a: String, b: String): Long = runCatching { abs(ChronoUnit.DAYS.between(LocalDate.parse(a), LocalDate.parse(b))) }.getOrDefault(Long.MAX_VALUE)

/** Che cosa proporre all'utente per un pagamento. */
internal sealed interface PaymentProposal {
    data class New(val category: String?, /** Quanto costava prima, se è aumentato. */ val before: Double? = null) : PaymentProposal
    /** Sembra una ricorrenza prevista (es. lo stipendio): confermandola la data prevista risulta gestita. */
    data class Planned(val rule: JsonObject) : PaymentProposal
    /** Sembra già registrato. */
    data class Duplicate(val transaction: JsonObject) : PaymentProposal
}

/** Entrate: importo simile (25%) entro 10 giorni. Uscite: entro 5 giorni, stesso importo oppure nome simile e importo simile. */
private fun looksPlanned(event: PaymentEvent, description: String, amount: Double, date: String): Boolean {
    val similarAmount = amount > 0 && abs(event.amount - amount) <= amount * 0.25
    return if (event.type == "income") daysBetween(event.date, date) <= 10 && similarAmount
    else daysBetween(event.date, date) <= 5 && (sameCents(event.amount, amount) || similarAmount && similarNames(event.merchant, description))
}

internal fun proposePayment(event: PaymentEvent, data: FinanceData, accountId: String, learned: Map<String, String> = emptyMap()): PaymentProposal {
    val candidates = data.transactions.filter { it.s("account_id") == accountId && it.s("type") == event.type && !isAdjustment(it) && !it.s("external_id").startsWith(PAYMENT_ID_PREFIX) }
    candidates.firstOrNull { tx ->
        sameCents(tx.d("amount"), event.amount) && daysBetween(tx.s("occurred_on"), event.date) <= 1 ||
            tx.s("recurring_rule_id").isNotEmpty() && looksPlanned(event, tx.s("description"), tx.d("amount"), tx.s("occurred_on"))
    }?.let { return PaymentProposal.Duplicate(it) }
    data.recurring.filter { it.b("active") && it.s("type") == event.type && it.s("account_id") == accountId && looksPlanned(event, it.s("description"), it.d("amount"), it.s("next_due")) }
        .minWithOrNull(compareBy({ abs(it.d("amount") - event.amount) }, { daysBetween(it.s("next_due"), event.date) }))
        ?.let { return PaymentProposal.Planned(it) }
    return PaymentProposal.New(suggestCategory(event, data, learned), runCatching { previousPrice(data.transactions, event.merchant, event.type, event.amount, LocalDate.parse(event.date)) }.getOrNull())
}

/** Categoria scelta l'ultima volta per lo stesso negozio, solo se esiste ancora ed è adatta al tipo. */
internal fun suggestCategory(event: PaymentEvent, data: FinanceData, learned: Map<String, String>): String? {
    val key = merchantKey(event.merchant)
    val name = learned["${event.type}|$key"] ?: data.transactions
        .filter { it.s("type") == event.type && merchantKey(it.s("description")) == key && validSplits(it) == null && it.s("category").isNotBlank() }
        .maxByOrNull { it.s("occurred_on") }?.s("category")
    data.categories.firstOrNull { it.s("name").equals(name, true) && it.s("kind") in listOf(event.type, "both") }?.let { return it.s("name") }
    // Mai visto prima: si prova con le parole più comuni (pizza, tangenziale…).
    return data.categories.firstOrNull { it.s("id") == suggestCategoryId(event.merchant, event.type, data.categories, emptyList()) }?.s("name")
}

/** Provenienza come nell'importazione dell'estratto conto; se il pocket ha già un nome nei movimenti, si riusa. */
internal fun paymentSourceLabel(event: PaymentEvent, data: FinanceData): String {
    val pocket = event.pocket ?: return "Revolut"
    return (data.transactions.firstOrNull { it.s("source_label").contains(pocket, true) }?.s("source_label") ?: "Revolut · $pocket").take(80)
}

/** Movimento da salvare quando l'utente conferma senza modifiche. */
internal fun paymentPayload(event: PaymentEvent, data: FinanceData, accountId: String, category: String?): JsonObject = json(
    "description" to event.merchant, "amount" to event.amount, "type" to event.type, "currency" to event.currency, "occurred_on" to event.date,
    "category" to category, "category_id" to data.categories.firstOrNull { it.s("name").equals(category, true) && it.s("kind") in listOf(event.type, "both") }?.s("id"),
    "account_id" to accountId, "external_id" to PAYMENT_ID_PREFIX + event.id, "source_label" to paymentSourceLabel(event, data),
)

/** Conto su cui registrare: quello scelto, altrimenti quello che si chiama Revolut. */
internal fun revolutAccount(data: FinanceData, chosen: String?): JsonObject? =
    data.accounts.firstOrNull { it.s("id") == chosen } ?: data.accounts.firstOrNull { it.s("name").contains("revolut", true) }

internal fun paymentTitle(event: PaymentEvent): String = "${event.merchant} · ${signedAmount(event.type, money(event.amount, event.currency))}"

private fun raise(event: PaymentEvent, before: Double?): String =
    if (before != null && event.type == "expense" && cents(event.amount) - cents(before) >= 50) " Costa ${money(event.amount - before, event.currency)} più del solito." else ""

internal fun proposalText(event: PaymentEvent, proposal: PaymentProposal?): String = when (proposal) {
    is PaymentProposal.Planned -> "È “${proposal.rule.s("description")}”, previsto il ${formatDate(proposal.rule.s("next_due"))}?" + raise(event, proposal.rule.d("amount"))
    is PaymentProposal.Duplicate -> "Forse c’è già: “${proposal.transaction.s("description")}” del ${formatDate(proposal.transaction.s("occurred_on"))}."
    is PaymentProposal.New -> (proposal.category?.let { "Aggiungere in “$it”?" } ?: "Aggiungere senza categoria?") + raise(event, proposal.before)
    null -> if (event.type == "income") "Aggiungere questa entrata?" else "Aggiungere questa uscita?"
}
