package it.domss.finanzepersonali

import com.google.gson.JsonObject
import java.util.Locale

/**
 * Filtri della lista movimenti: stessa regola del sito (src/lib/transactionFilters.ts),
 * verificata dai casi condivisi in shared-tests/transaction-filters.json. "all" = nessun filtro.
 */
internal data class TxFilters(
    val search: String = "",
    val type: String = "all",
    val account: String = "all",
    val month: String = "all",
    val category: String = "all",
) {
    val isActive: Boolean get() = this != TxFilters()
}

/** Prefisso per le categorie "storiche": movimenti con il solo nome della categoria, senza category_id. */
internal const val LEGACY_CATEGORY_PREFIX = "legacy:"

/**
 * Un movimento diviso corrisponde se almeno una delle sue parti corrisponde (categoria e testo).
 * Scegliendo una categoria principale si vedono anche le sue sottocategorie.
 */
internal fun filterTransactions(rows: List<JsonObject>, filters: TxFilters, categories: List<JsonObject> = emptyList()): List<JsonObject> {
    val children = categories.filter { filters.category != "all" && it.s("parent_id") == filters.category }.map { it.s("id") }.toSet()
    val term = filters.search.trim().lowercase(Locale.ITALIAN)
    fun categoryMatches(p: JsonObject) = p.s("category_id") == filters.category || p.s("category_id") in children ||
        (p.s("category_id").isEmpty() && filters.category.startsWith(LEGACY_CATEGORY_PREFIX) &&
            p.s("category") == filters.category.removePrefix(LEGACY_CATEGORY_PREFIX))
    return rows.filter { t ->
        val parts = splitParts(t)
        (term.isEmpty() || (listOf(t.s("description"), t.s("category"), t.s("notes")) + parts.map { it.s("category") }).any { it.lowercase(Locale.ITALIAN).contains(term) }) &&
            (filters.type == "all" || t.s("type") == filters.type) &&
            (filters.account == "all" || t.s("account_id") == filters.account || t.s("to_account_id") == filters.account) &&
            (filters.month == "all" || t.s("occurred_on").startsWith(filters.month)) &&
            (filters.category == "all" || parts.any(::categoryMatches))
    }
}

/** Nomi delle categorie "storiche" presenti nei movimenti, in ordine alfabetico. */
internal fun legacyCategoryNames(rows: List<JsonObject>): List<String> =
    expandSplits(rows).filter { it.s("category_id").isEmpty() && it.s("category").isNotEmpty() }.map { it.s("category") }.distinct().sorted()

/** Mesi (AAAA-MM) che hanno almeno un movimento, dal più recente. */
internal fun movementMonths(rows: List<JsonObject>): List<String> =
    rows.map { it.s("occurred_on").take(7) }.filter { it.length == 7 }.distinct().sortedDescending()
