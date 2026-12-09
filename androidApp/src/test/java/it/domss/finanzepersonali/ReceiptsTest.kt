package it.domss.finanzepersonali

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Stesse regole di tests/receipts.test.mjs (sito). */
class ReceiptsTest {
    @Test fun pathLivesInTheUserFolder() {
        assertEquals("user-1/abc.jpg", newReceiptPath("user-1", "abc"))
        assertTrue(Regex("^user-1/[0-9a-f-]{36}\\.jpg$").matches(newReceiptPath("user-1")))
    }

    @Test fun largePhotosAreScaledKeepingProportions() {
        assertEquals(1600 to 1200, receiptScaledSize(4000, 3000))
        assertEquals(1200 to 1600, receiptScaledSize(3000, 4000))
    }

    @Test fun smallPhotosAreNotEnlarged() {
        assertEquals(800 to 600, receiptScaledSize(800, 600))
    }

    @Test fun changeIsDetected() {
        assertFalse(ReceiptChange().changed)
        assertTrue(ReceiptChange(remove = true).changed)
        assertTrue(ReceiptChange(newPhoto = ByteArray(1)).changed)
    }
}
