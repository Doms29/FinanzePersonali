package it.domss.finanzepersonali

import org.junit.Assert.assertEquals
import org.junit.Test

class ChangelogTest {
    private val json = """
        [
          {"tag_name": "android-v1.0.9", "published_at": "2026-12-03T10:00:00Z", "draft": false, "prerelease": false, "body": "- Colore principale\n- Altro"},
          {"tag_name": "android-v1.0.28", "published_at": "2026-12-09T21:40:00Z", "draft": false, "prerelease": false, "body": "- Categorie divise\r\n\r\n* Seconda novità\nTesto libero"},
          {"tag_name": "android-v1.0.30", "published_at": "2026-12-10T08:00:00Z", "draft": true, "prerelease": false, "body": "- Bozza"},
          {"tag_name": "web-v2", "published_at": "2026-12-10T08:00:00Z", "draft": false, "prerelease": false, "body": "- Altro progetto"},
          {"tag_name": "android-v1.0.29", "published_at": "2026-12-10T09:00:00Z", "draft": false, "prerelease": false, "body": ""}
        ]
    """.trimIndent()

    @Test fun releasesAreSortedFromNewestAndFiltered() {
        assertEquals(listOf("1.0.29", "1.0.28", "1.0.9"), parseReleaseNotes(json).map { it.versionName })
    }

    @Test fun bulletsAndLinesBecomeItems() {
        val note = parseReleaseNotes(json).first { it.versionName == "1.0.28" }
        assertEquals(28, note.versionCode)
        assertEquals("09/12/2026", note.date)
        assertEquals(listOf("Categorie divise", "Seconda novità", "Testo libero"), note.items)
    }

    @Test fun emptyBodyGetsAPlaceholder() {
        assertEquals(listOf("Nessuna nota per questa versione."), parseReleaseNotes(json).first().items)
    }
}
