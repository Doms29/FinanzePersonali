package it.domss.finanzepersonali

import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate

/**
 * Esportazioni dei dati, nello stesso formato del sito:
 * - backup JSON "finanze-personali-cloud-backup" versione 1 (backupJson in src/App.tsx);
 * - movimenti in CSV con separatore ";" e BOM, colonne come txCsv in src/App.tsx.
 */
object FinanceBackup {
    const val FORMAT = "finanze-personali-cloud-backup"

    fun json(data: FinanceData, exportedAt: Instant = Instant.now()): String {
        fun array(rows: List<JsonObject>) = JsonArray().apply { rows.forEach { add(it.deepCopy()) } }
        val root = JsonObject().apply {
            addProperty("format", FORMAT)
            addProperty("version", 1)
            addProperty("exported_at", exportedAt.toString())
            add("accounts", array(data.accounts))
            add("transactions", array(data.transactions.map(::forServer)))
            add("recurring_rules", array(data.recurring))
            add("savings_goals", array(data.goals))
            add("categories", array(data.categories))
            add("budgets", array(data.budgets))
            add("person_debts", array(data.debts))
        }
        return GsonBuilder().setPrettyPrinting().serializeNulls().disableHtmlEscaping().create().toJson(root)
    }

    private fun kindLabel(type: String) = when (type) { "income" -> "Entrata"; "expense" -> "Uscita"; else -> "Giroconto" }

    /** Come txKindLabel del sito: le rettifiche del saldo non sono vere entrate o uscite. */
    private fun txKindLabel(tx: JsonObject) = when {
        !isAdjustment(tx) -> kindLabel(tx.s("type"))
        tx.s("type") == "income" -> "Rettifica in aumento"
        else -> "Rettifica in diminuzione"
    }

    /** Importo come nel sito (String(numero) in JavaScript): 700, 12.5, 0.1. */
    private fun plainAmount(value: Double): String = BigDecimal.valueOf(value).stripTrailingZeros().toPlainString()

    private fun cell(value: String) = "\"" + value.replace("\"", "\"\"") + "\""

    fun transactionsCsv(data: FinanceData): String {
        val accounts = data.accounts.associateBy { it.s("id") }
        val header = listOf("Data", "Tipo", "Descrizione", "Categoria", "Importo", "Valuta", "Conto", "Conto destinazione", "Note")
        val lines = data.transactions.map { t ->
            listOf(
                t.s("occurred_on"), txKindLabel(t), t.s("description"), t.s("category"), plainAmount(t.d("amount")),
                currencyForAccount(data, t.s("account_id").ifBlank { null }, t.s("currency", "EUR")),
                accounts[t.s("account_id")]?.s("name").orEmpty(), accounts[t.s("to_account_id")]?.s("name").orEmpty(), t.s("notes"),
            )
        }
        return "﻿" + (listOf(header) + lines).joinToString("\r\n") { row -> row.joinToString(";") { cell(it) } }
    }

    fun backupFileName(today: LocalDate = LocalDate.now()) = "finanze-personali-backup-$today.json"
    fun csvFileName(today: LocalDate = LocalDate.now()) = "finanze-personali-movimenti-$today.csv"
}
