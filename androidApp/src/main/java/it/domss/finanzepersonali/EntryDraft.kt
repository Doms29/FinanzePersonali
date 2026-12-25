package it.domss.finanzepersonali

import com.google.gson.JsonNull
import com.google.gson.JsonObject
import java.time.LocalDate

/** Le quattro domande dell'inserimento guidato. */
internal enum class EntryStep { AMOUNT, ACCOUNT, CATEGORY, SUMMARY }

/** Conto scelto apposta "senza conto" (diverso da null = non ancora scelto). */
internal const val NO_ACCOUNT = ""

/** Movimento in preparazione. Logica pura (testata): passi, controlli e riga da salvare. */
internal data class EntryDraft(
    val id: String? = null,
    val type: String = "expense",
    val amount: String = "",
    val accountId: String? = null,
    val toAccountId: String? = null,
    val categoryId: String? = null,
    /** Nome di una categoria "storica", senza collegamento. */
    val categoryName: String = "",
    val description: String = "",
    val date: LocalDate = LocalDate.now(),
    val notes: String = "",
    val splits: List<SplitRow> = emptyList(),
    val hadSplits: Boolean = false,
    val debtId: String? = null,
    val receiptPath: String = "",
    val currency: String = "EUR",
    val payment: PaymentEvent? = null,
) {
    val value: Double? get() = parseBalance(amount)?.takeIf { it > 0 }

    fun withType(next: String) = if (next == type) this else copy(type = next, categoryId = null, categoryName = "", splits = emptyList(), debtId = null, toAccountId = null)

    /** Prossima domanda senza risposta; il riepilogo se non manca nulla. */
    fun after(step: EntryStep): EntryStep = when (step) {
        EntryStep.AMOUNT -> if (accountId == null || type == "transfer" && toAccountId == null) EntryStep.ACCOUNT else after(EntryStep.ACCOUNT)
        EntryStep.ACCOUNT -> if (type == "transfer" || categoryId != null) EntryStep.SUMMARY else EntryStep.CATEGORY
        else -> EntryStep.SUMMARY
    }

    fun before(step: EntryStep): EntryStep? = when (step) {
        EntryStep.AMOUNT -> null
        EntryStep.ACCOUNT -> EntryStep.AMOUNT
        EntryStep.CATEGORY -> EntryStep.ACCOUNT
        EntryStep.SUMMARY -> if (type == "transfer") EntryStep.ACCOUNT else EntryStep.CATEGORY
    }

    fun problem(data: FinanceData): String? {
        if (value == null) return "Scrivi un importo maggiore di zero."
        if (accountId == null) return "Scegli il conto."
        if (type == "transfer") {
            if (accountId == NO_ACCOUNT || toAccountId.isNullOrEmpty() || accountId == toAccountId) return "Scegli due conti diversi."
            if (currencyForAccount(data, accountId) != currencyForAccount(data, toAccountId)) return "I due conti devono avere la stessa valuta."
        }
        return (splitResult(data) as? SplitInput.Invalid)?.message
    }

    private fun splitResult(data: FinanceData): SplitInput? = if (type == "transfer" || splits.isEmpty()) null
        else parseSplitRows(splits, value ?: 0.0, type, data.categories) { money(it, effectiveCurrency(data)) }

    fun effectiveCurrency(data: FinanceData): String = if (accountId.isNullOrEmpty()) currency else currencyForAccount(data, accountId, currency)

    /** Nome mostrato e salvato: quello scritto, altrimenti la categoria o il tipo. */
    fun title(data: FinanceData): String = description.trim().ifEmpty {
        if (type == "transfer") "Verso ${data.accounts.firstOrNull { it.s("id") == toAccountId }?.s("name") ?: "altro conto"}"
        else data.categories.firstOrNull { it.s("id") == categoryId }?.s("name") ?: categoryName.ifBlank { if (type == "income") "Entrata" else "Uscita" }
    }

    fun payload(data: FinanceData): JsonObject {
        val parts = (splitResult(data) as? SplitInput.Valid)?.parts
        val main = parts?.let(::largestPart)
        val category = data.categories.firstOrNull { it.s("id") == categoryId }
        val transfer = type == "transfer"
        return json(
            "description" to title(data), "amount" to value, "type" to type, "currency" to effectiveCurrency(data), "occurred_on" to date.toString(),
            "category" to if (transfer) null else main?.category ?: category?.s("name") ?: categoryName.ifBlank { null },
            "category_id" to if (transfer) null else if (main != null) main.categoryId else category?.s("id"),
            "account_id" to accountId?.ifEmpty { null }, "to_account_id" to toAccountId?.takeIf { transfer }, "notes" to notes.trim(),
        ).apply {
            if (parts != null || hadSplits) add("splits", parts?.let(::splitsJson) ?: JsonNull.INSTANCE)
            // Il campo esiste solo dalla 3.0: si invia quando serve.
            if (debtId != null) addProperty("person_debt_id", debtId.ifEmpty { null })
        }
    }

    companion object {
        fun edit(tx: JsonObject) = EntryDraft(
            id = tx.s("id").ifEmpty { null }, type = tx.s("type", "expense"), amount = plainAmountText(tx.d("amount")).replace('.', ','), accountId = tx.s("account_id"),
            toAccountId = tx.s("to_account_id").ifEmpty { null }, categoryId = tx.s("category_id").ifEmpty { null }, categoryName = tx.s("category"), description = tx.s("description"),
            date = runCatching { LocalDate.parse(tx.s("occurred_on")) }.getOrDefault(LocalDate.now()), notes = tx.s("notes"),
            splits = validSplits(tx)?.map { SplitRow(it.category, plainAmountText(it.amount)) }.orEmpty(), hadSplits = tx.get("splits")?.isJsonArray == true,
            debtId = tx.s("person_debt_id").ifEmpty { null }, receiptPath = tx.s("receipt_path"), currency = tx.s("currency", "EUR"),
        )

        /** Lo stesso movimento, oggi: senza foto, collegamento bancario o identificativo. */
        fun repeat(tx: JsonObject, today: LocalDate = LocalDate.now()) = edit(tx).copy(id = null, date = today, receiptPath = "", hadSplits = false, debtId = null)
    }
}

/** Conto dei contanti: quello che si chiama così. */
internal fun cashAccount(data: FinanceData): JsonObject? = data.accounts.firstOrNull { a -> listOf("contant", "cash", "portafogli").any { a.s("name").contains(it, true) } }

/** Prelievo: dal conto Revolut (o dal primo che non sono i contanti) ai contanti. Null se manca uno dei due. */
internal fun withdrawalDraft(data: FinanceData, revolutId: String?): EntryDraft? {
    val cash = cashAccount(data) ?: return null
    val from = revolutAccount(data, revolutId)?.takeIf { it.s("id") != cash.s("id") } ?: data.accounts.firstOrNull { it.s("id") != cash.s("id") } ?: return null
    if (from.s("currency", "EUR") != cash.s("currency", "EUR")) return null
    return EntryDraft(type = "transfer", accountId = from.s("id"), toAccountId = cash.s("id"), description = "Prelievo")
}
