package it.domss.finanzepersonali

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupTest {
    private fun obj(vararg pairs: Pair<String, Any?>) = JsonObject().apply {
        pairs.forEach { (k, v) -> when (v) { null -> add(k, null); is Number -> addProperty(k, v); is Boolean -> addProperty(k, v); else -> addProperty(k, v.toString()) } }
    }

    private val data = FinanceData(
        accounts = listOf(obj("id" to "a1", "name" to "Conto \"principale\"", "currency" to "EUR"), obj("id" to "a2", "name" to "Risparmi", "currency" to "EUR"), obj("id" to "u1", "name" to "USA", "currency" to "USD")),
        transactions = listOf(
            obj("id" to "t1", "occurred_on" to "2026-12-01", "type" to "expense", "description" to "Spesa; frutta", "category" to "Spesa", "amount" to 12.5, "account_id" to "a1", "to_account_id" to null, "currency" to "EUR", "notes" to null),
            obj("id" to "t2", "occurred_on" to "2026-12-02", "type" to "transfer", "description" to "Accantonamento", "category" to null, "amount" to 700.0, "account_id" to "a1", "to_account_id" to "a2", "currency" to "EUR", "notes" to "mensile"),
            obj("id" to "t3", "occurred_on" to "2026-12-03", "type" to "income", "description" to "Rimborso", "category" to null, "amount" to 20.0, "account_id" to "u1", "to_account_id" to null, "currency" to "EUR", "notes" to null),
        ),
        recurring = listOf(obj("id" to "r1")), goals = emptyList(), categories = listOf(obj("id" to "c1", "name" to "Spesa")), budgets = listOf(obj("id" to "b1", "category_id" to "c1", "amount" to 300.0)),
    )

    @Test fun jsonBackupHasTheWebsiteFormatAndAllTables() {
        val root = JsonParser.parseString(FinanceBackup.json(data, Instant.parse("2026-12-09T10:00:00Z"))).asJsonObject
        assertEquals("finanze-personali-cloud-backup", root.get("format").asString)
        assertEquals(1, root.get("version").asInt)
        assertEquals("2026-12-09T10:00:00Z", root.get("exported_at").asString)
        assertEquals(3, root.getAsJsonArray("accounts").size())
        assertEquals(3, root.getAsJsonArray("transactions").size())
        assertEquals(1, root.getAsJsonArray("recurring_rules").size())
        assertEquals(0, root.getAsJsonArray("savings_goals").size())
        assertEquals(1, root.getAsJsonArray("budgets").size())
        assertTrue("i valori null restano nel backup", root.getAsJsonArray("transactions")[0].asJsonObject.has("notes"))
    }

    @Test fun csvMatchesTheWebsiteColumnsAndEscaping() {
        val csv = FinanceBackup.transactionsCsv(data)
        assertTrue(csv.startsWith("﻿"))
        val lines = csv.removePrefix("﻿").split("\r\n")
        assertEquals("\"Data\";\"Tipo\";\"Descrizione\";\"Categoria\";\"Importo\";\"Valuta\";\"Conto\";\"Conto destinazione\";\"Note\"", lines[0])
        assertEquals("\"2026-12-01\";\"Uscita\";\"Spesa; frutta\";\"Spesa\";\"12.5\";\"EUR\";\"Conto \"\"principale\"\"\";\"\";\"\"", lines[1])
        assertEquals("\"2026-12-02\";\"Giroconto\";\"Accantonamento\";\"\";\"700\";\"EUR\";\"Conto \"\"principale\"\"\";\"Risparmi\";\"mensile\"", lines[2])
        // La valuta è quella del conto, come sul sito.
        assertTrue(lines[3].contains("\"Entrata\"") && lines[3].contains("\"USD\""))
        assertEquals(4, lines.size)
    }

    @Test fun fileNamesContainTheDate() {
        assertEquals("finanze-personali-backup-2026-12-09.json", FinanceBackup.backupFileName(LocalDate.parse("2026-12-09")))
        assertEquals("finanze-personali-movimenti-2026-12-09.csv", FinanceBackup.csvFileName(LocalDate.parse("2026-12-09")))
    }
}
