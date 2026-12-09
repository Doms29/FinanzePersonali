package it.domss.finanzepersonali

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SplitsTest {
    private val categories = listOf(json("id" to "c1", "name" to "Spesa"), json("id" to "c2", "name" to "Casa"))
    private val fmt: (Double) -> String = { money(it) }

    @Test fun validRowsBecomeParts() {
        val result = parseSplitRows(listOf(SplitRow("spesa", "40"), SplitRow("Casa", "15,5"), SplitRow("Regali", "4.5")), 60.0, "expense", categories, fmt)
        assertEquals(SplitInput.Valid(listOf(TxSplit("spesa", "c1", 40.0), TxSplit("Casa", "c2", 15.5), TxSplit("Regali", null, 4.5))), result)
    }

    @Test fun sumMustMatchTheAmount() {
        val result = parseSplitRows(listOf(SplitRow("Spesa", "40"), SplitRow("Casa", "15")), 60.0, "expense", categories, fmt)
        assertTrue(result is SplitInput.Invalid && result.message.contains("55,00"))
    }

    @Test fun everyRowNeedsCategoryAndAmount() {
        assertTrue(parseSplitRows(listOf(SplitRow("Spesa", "60"), SplitRow("", "0")), 60.0, "expense", categories, fmt) is SplitInput.Invalid)
        assertTrue(parseSplitRows(listOf(SplitRow("Spesa", "60")), 60.0, "expense", categories, fmt) is SplitInput.Invalid)
    }

    @Test fun largestPartWinsAndFirstOnTies() {
        assertEquals("Casa", largestPart(listOf(TxSplit("Spesa", null, 10.0), TxSplit("Casa", null, 30.0), TxSplit("Igiene", null, 30.0))).category)
    }

    @Test fun labelJoinsCategories() {
        assertEquals("Spesa + Casa", splitCategoriesLabel(listOf(TxSplit("Spesa", null, 1.0), TxSplit("Casa", null, 1.0))))
    }
}
