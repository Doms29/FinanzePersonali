package it.domss.finanzepersonali

import com.google.gson.JsonArray
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import kotlin.math.abs

/**
 * Movimenti divisi su più categorie (colonna transactions.splits): stessa regola del sito
 * (src/lib/splits.ts), verificata da shared-tests/split-categories.json.
 * Saldi e totali usano l'importo del movimento; i calcoli per categoria usano le parti.
 */
internal const val MAX_SPLITS = 10

internal data class TxSplit(val category: String, val categoryId: String?, val amount: Double)

/** Parti valide (2-10, importi > 0, categoria non vuota, somma = importo al centesimo, non giroconto); altrimenti null. */
internal fun validSplits(tx: JsonObject): List<TxSplit>? {
    if (tx.s("type") == "transfer") return null
    val array = tx.get("splits")?.takeIf { it.isJsonArray }?.asJsonArray ?: return null
    if (array.size() !in 2..MAX_SPLITS) return null
    val parts = array.map { element ->
        val part = element.takeIf { it.isJsonObject }?.asJsonObject ?: return null
        val amount = part.get("amount")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asDouble ?: return null
        val category = part.get("category")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString?.trim().orEmpty()
        if (amount <= 0 || category.isEmpty()) return null
        TxSplit(category, part.get("category_id")?.takeUnless { it.isJsonNull }?.asString, amount)
    }
    return parts.takeIf { abs(it.sumOf(TxSplit::amount) - tx.d("amount")) < 0.005 }
}

/** Il movimento come elenco di parti per categoria; senza divisione valida è una sola parte (sé stesso). */
internal fun splitParts(tx: JsonObject): List<JsonObject> {
    val parts = validSplits(tx) ?: return listOf(tx)
    return parts.map { part ->
        tx.deepCopy().apply {
            addProperty("amount", part.amount)
            addProperty("category", part.category)
            if (part.categoryId == null) add("category_id", JsonNull.INSTANCE) else addProperty("category_id", part.categoryId)
            add("splits", JsonNull.INSTANCE)
        }
    }
}

internal fun expandSplits(rows: List<JsonObject>): List<JsonObject> = rows.flatMap(::splitParts)

/** JSON da salvare nella colonna splits. */
internal fun splitsJson(parts: List<TxSplit>): JsonArray = JsonArray().apply {
    parts.forEach { part -> add(json("category" to part.category, "category_id" to part.categoryId, "amount" to part.amount)) }
}

/** Importo da mostrare in un campo di testo: "40", "15.5". */
internal fun plainAmountText(value: Double): String =
    java.math.BigDecimal.valueOf(value).setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

/** Testo per la lista, come sul sito: "Spesa + Casa + Igiene". */
internal fun splitCategoriesLabel(parts: List<TxSplit>): String = parts.joinToString(" + ") { it.category }

/** Riga del modulo: nome della categoria e importo come scritto dall'utente. */
internal data class SplitRow(val category: String = "", val amount: String = "")

internal sealed class SplitInput {
    data class Valid(val parts: List<TxSplit>) : SplitInput()
    data class Invalid(val message: String) : SplitInput()
}

/** Controlla le righe del modulo: stesse regole del sito e del database. */
internal fun parseSplitRows(rows: List<SplitRow>, total: Double, kind: String, categories: List<JsonObject>, format: (Double) -> String): SplitInput {
    if (rows.size < 2) return SplitInput.Invalid("Per dividere il movimento servono almeno due categorie.")
    val parts = rows.map { row ->
        val name = row.category.trim()
        val amount = row.amount.replace(',', '.').toDoubleOrNull()?.let { Math.round(it * 100) / 100.0 } ?: 0.0
        TxSplit(name, categories.firstOrNull { it.s("name").equals(name, true) }?.s("id"), amount)
    }
    if (parts.any { it.category.isEmpty() || it.amount <= 0 }) return SplitInput.Invalid("Scegli una categoria e un importo maggiore di zero per ogni parte.")
    val sum = parts.sumOf(TxSplit::amount)
    if (kind == "transfer" || abs(sum - total) >= 0.005) return SplitInput.Invalid("La somma delle parti (${format(sum)}) deve essere uguale all’importo (${format(total)}).")
    return SplitInput.Valid(parts)
}

/** Categoria "principale" da salvare nelle colonne classiche: la parte più grande (la prima a parità), come sul sito. */
internal fun largestPart(parts: List<TxSplit>): TxSplit = parts.reduce { best, part -> if (part.amount > best.amount) part else best }
