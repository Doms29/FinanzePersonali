package it.domss.finanzepersonali

import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Changelog: le note di ogni versione sono quelle delle release GitHub "android-vX.Y.Z"
 * (scritte da androidApp/release-notes.md al momento della pubblicazione).
 */
internal data class ReleaseNote(val versionName: String, val versionCode: Int, val date: String, val items: List<String>)

private const val GITHUB_RELEASES_API = "https://api.github.com/repos/Doms29/FinanzePersonali/releases?per_page=100"
private val RELEASE_TAG = Regex("^android-v(\\d+\\.\\d+\\.(\\d+))$")

/** Logica pura (testata): dall'elenco JSON delle release alle note, dalla versione più recente. */
internal fun parseReleaseNotes(json: String): List<ReleaseNote> =
    JsonParser.parseString(json).asJsonArray.mapNotNull { element ->
        val release = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
        if (release.b("draft") || release.b("prerelease")) return@mapNotNull null
        val match = RELEASE_TAG.matchEntire(release.s("tag_name")) ?: return@mapNotNull null
        val items = release.s("body").lines().map { it.trim() }.filter { it.isNotEmpty() }
            .map { it.removePrefix("- ").removePrefix("* ").trim() }
            .ifEmpty { listOf("Nessuna nota per questa versione.") }
        ReleaseNote(match.groupValues[1], match.groupValues[2].toInt(), formatDate(release.s("published_at").take(10)), items)
    }.sortedByDescending { it.versionCode }

internal suspend fun fetchReleaseNotes(): List<ReleaseNote> = withContext(Dispatchers.IO) {
    val request = Request.Builder().url(GITHUB_RELEASES_API)
        .header("Accept", "application/vnd.github+json")
        .header("User-Agent", "FinanzePersonali-Android")
        .build()
    OkHttpClient().newCall(request).execute().use { response ->
        check(response.isSuccessful) { if (response.code == 403) "GitHub ha limitato le richieste: riprova tra un po’." else "Changelog non disponibile (${response.code})." }
        parseReleaseNotes(response.body?.string().orEmpty())
    }
}
