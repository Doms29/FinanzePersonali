package it.domss.finanzepersonali

import com.google.gson.Gson
import com.google.gson.JsonObject
import java.util.Locale

/**
 * Categorie e sottocategorie (due livelli). Stesse regole del sito (src/lib/categoryTree.ts),
 * verificate da shared-tests/version-3.json. Il catalogo proposto è shared/category-catalog.json,
 * incluso nell'app come risorsa.
 */
internal data class CatalogEntry(val name: String, val icon: String, val keywords: List<String>)
internal data class CatalogGroup(
    val name: String, val kind: String, val icon: String, val color: String,
    val aliases: List<String>?, val keywords: List<String>, val children: List<CatalogEntry>,
)
private data class CatalogFile(val groups: List<CatalogGroup>)

internal val CATEGORY_CATALOG: List<CatalogGroup> by lazy {
    val stream = CatalogGroup::class.java.getResourceAsStream("/category-catalog.json") ?: error("Catalogo delle categorie mancante.")
    stream.bufferedReader(Charsets.UTF_8).use { Gson().fromJson(it, CatalogFile::class.java).groups }
}

internal const val NO_CATEGORY = "Senza categoria"
private fun norm(value: String) = value.trim().lowercase(Locale.ITALIAN)
private fun JsonObject.fits(type: String?) = type == null || s("kind") == type || s("kind") == "both"

/** Categoria principale: la madre, oppure sé stessa. */
internal fun mainCategory(categories: List<JsonObject>, id: String?): JsonObject? {
    val own = categories.firstOrNull { it.s("id") == id } ?: return null
    return own.s("parent_id").ifEmpty { null }?.let { parent -> categories.firstOrNull { it.s("id") == parent } } ?: own
}

internal data class CategoryBranch(val main: JsonObject, val children: List<JsonObject>)

/** Principali in ordine alfabetico, ognuna con le proprie sottocategorie. */
internal fun categoryTree(categories: List<JsonObject>, type: String? = null): List<CategoryBranch> {
    val ids = categories.map { it.s("id") }.toSet()
    return categories.filter { it.s("parent_id").isEmpty() || it.s("parent_id") !in ids }
        .map { main -> CategoryBranch(main, categories.filter { it.s("parent_id") == main.s("id") && it.fits(type) }.sortedBy { norm(it.s("name")) }) }
        .filter { it.main.fits(type) || it.children.isNotEmpty() }
        .sortedBy { norm(it.main.s("name")) }
}

internal data class CategorySlice(val id: String?, val name: String, val amount: Double)
internal data class CategoryGroup(val id: String?, val name: String, val amount: Double, val children: List<CategorySlice>)
internal data class CategoryPart(val amount: Double, val categoryId: String?, val category: String?)

/** Somma per categoria principale; children divide per sottocategoria (vuoto se non c'è niente da dividere). */
internal fun groupByMain(parts: List<CategoryPart>, categories: List<JsonObject>): List<CategoryGroup> {
    class Sub(val id: String?, val name: String) { var cents = 0L }
    class Group(val id: String?, val name: String) { val subs = LinkedHashMap<String, Sub>() }
    val groups = LinkedHashMap<String, Group>()
    for (part in parts) {
        val own = if (!part.categoryId.isNullOrEmpty()) categories.firstOrNull { it.s("id") == part.categoryId }
        else part.category?.takeIf { it.isNotBlank() }?.let { name -> categories.firstOrNull { norm(it.s("name")) == norm(name) } }
        val main = own?.let { mainCategory(categories, it.s("id")) }
        val name = main?.s("name") ?: part.category?.trim()?.ifEmpty { null } ?: NO_CATEGORY
        val group = groups.getOrPut(main?.s("id") ?: "name:${norm(name)}") { Group(main?.s("id"), name) }
        val subId = own?.s("id")?.takeIf { it != main?.s("id") }
        group.subs.getOrPut(subId.orEmpty()) { Sub(subId, if (subId != null) own.s("name") else "Altro") }.cents += Math.round(part.amount * 100)
    }
    return groups.values.map { group ->
        val children = if (group.subs.values.none { it.id != null }) emptyList() else group.subs.values.map { CategorySlice(it.id, it.name, it.cents / 100.0) }
            .sortedWith(compareByDescending<CategorySlice> { it.amount }.thenBy { norm(it.name) })
        CategoryGroup(group.id, group.name, group.subs.values.sumOf { it.cents } / 100.0, children)
    }.sortedWith(compareByDescending<CategoryGroup> { it.amount }.thenBy { norm(it.name) })
}

private val SEPARATORS = Regex("[^\\p{L}\\p{N}&]+")
internal fun descriptionWords(value: String): List<String> = norm(value).split(SEPARATORS).filter { it.isNotEmpty() }

/** Lunghezza della parola chiave trovata (0 = nessuna). Le parole di almeno 6 lettere valgono anche come inizio. */
private fun keywordScore(text: List<String>, keyword: String): Int {
    val key = descriptionWords(keyword)
    for (start in 0..text.size - key.size) {
        if (key.indices.all { text[start + it] == key[it] || key.size == 1 && key[0].length >= 6 && text[start].startsWith(key[0]) }) return norm(keyword).length
    }
    return 0
}

/** Nome della voce del catalogo che corrisponde meglio alla descrizione, null se nessuna. */
internal fun catalogMatch(description: String, type: String, groups: List<CatalogGroup> = CATEGORY_CATALOG): String? {
    val text = descriptionWords(description)
    var best: String? = null
    var score = 0
    for (group in groups) {
        if (group.kind != type) continue
        for (entry in group.children + CatalogEntry(group.name, group.icon, group.keywords)) for (keyword in entry.keywords) {
            val value = keywordScore(text, keyword)
            if (value > score) { best = entry.name; score = value }
        }
    }
    return best
}

/** Categoria da proporre: quella usata l'ultima volta per la stessa descrizione, altrimenti quella del catalogo. */
internal fun suggestCategoryId(description: String, type: String, categories: List<JsonObject>, history: List<JsonObject>, groups: List<CatalogGroup> = CATEGORY_CATALOG): String? {
    val key = descriptionWords(description).joinToString(" ")
    if (key.isEmpty() || type == "transfer") return null
    val usable = categories.filter { it.fits(type) }
    val ids = usable.map { it.s("id") }.toSet()
    history.filter { it.s("type") == type && !isAdjustment(it) && it.get("splits")?.isJsonArray != true && it.s("category_id") in ids && descriptionWords(it.s("description")).joinToString(" ") == key }
        .maxByOrNull { it.s("occurred_on") }?.let { return it.s("category_id") }
    val name = catalogMatch(description, type, groups) ?: return null
    return usable.firstOrNull { norm(it.s("name")) == norm(name) }?.s("id")
}

internal data class CategoryRename(val id: String, val from: String, val to: String)
internal data class CategoryCreate(val name: String, val kind: String, val icon: String, val color: String, val parent: String?)
internal data class CategoryPlan(val rename: List<CategoryRename>, val create: List<CategoryCreate>)

/** Cosa manca per avere tutto il catalogo, senza toccare le categorie create dall'utente. */
internal fun planCategories(categories: List<JsonObject>, groups: List<CatalogGroup> = CATEGORY_CATALOG): CategoryPlan {
    fun find(name: String) = categories.firstOrNull { norm(it.s("name")) == norm(name) }
    val rename = mutableListOf<CategoryRename>()
    val create = mutableListOf<CategoryCreate>()
    for (g in groups) {
        if (find(g.name) != null) continue
        val alias = g.aliases.orEmpty().mapNotNull(::find).firstOrNull { it.s("parent_id").isEmpty() }
        if (alias != null) rename += CategoryRename(alias.s("id"), alias.s("name"), g.name)
        else create += CategoryCreate(g.name, g.kind, g.icon, g.color, null)
    }
    for (g in groups) {
        // Se l'utente ha già spostato la madre sotto un'altra categoria, le figlie non si possono creare lì.
        if (find(g.name)?.s("parent_id").orEmpty().isNotEmpty()) continue
        for (c in g.children) if (find(c.name) == null) create += CategoryCreate(c.name, g.kind, c.icon, g.color, g.name)
    }
    return CategoryPlan(rename, create)
}

/** Voce del catalogo con lo stesso nome: dà icona e colore alle categorie create prima della 3.0. */
internal fun catalogStyle(name: String): Pair<String, String>? {
    for (g in CATEGORY_CATALOG) {
        if (norm(g.name) == norm(name) || g.aliases.orEmpty().any { norm(it) == norm(name) }) return g.icon to g.color
        g.children.firstOrNull { norm(it.name) == norm(name) }?.let { return it.icon to g.color }
    }
    return null
}
