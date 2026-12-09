package it.domss.finanzepersonali

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlin.math.min
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withContext

internal data class AppUpdate(val versionName: String, val versionCode: Int, val downloadUrl: String)

internal const val GITHUB_LATEST_APK_URL = "https://github.com/Doms29/FinanzePersonali/releases/latest/download/androidApp-release.apk"

internal const val GITHUB_RELEASES_PAGE = "https://github.com/Doms29/FinanzePersonali/releases/latest"

internal suspend fun findAppUpdate(): AppUpdate? = withContext(Dispatchers.IO) {
    val request = Request.Builder().url(GITHUB_LATEST_APK_URL)
        .header("User-Agent", "FinanzePersonali-Android")
        .head()
        .build()
    val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).build()
    client.newCall(request).execute().use { response ->
        check(response.code == 302) { "Controllo aggiornamenti non riuscito (${response.code})." }
        val location = response.header("Location") ?: error("GitHub non ha indicato la versione APK disponibile.")
        val target = Uri.parse(location)
        check(target.scheme == "https" && target.host == "github.com") { "Il collegamento di aggiornamento non è valido." }
        val versionMatch = Regex("^/Doms29/FinanzePersonali/releases/download/android-v(\\d+\\.\\d+\\.(\\d+))/androidApp-release\\.apk$")
            .matchEntire(target.path.orEmpty())
            ?: return@withContext null
        val versionCode = versionMatch.groupValues[2].toIntOrNull() ?: return@withContext null
        if (versionCode <= BuildConfig.VERSION_CODE) return@withContext null
        AppUpdate(versionMatch.groupValues[1], versionCode, GITHUB_LATEST_APK_URL)
    }
}

internal suspend fun downloadUpdateApk(context: Context, update: AppUpdate): Uri = withContext(Dispatchers.IO) {
    val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    val request = DownloadManager.Request(Uri.parse(update.downloadUrl))
        .setTitle("Finanze Personali ${update.versionName}")
        .setDescription("Download dell’aggiornamento")
        .setMimeType("application/vnd.android.package-archive")
        .setAllowedOverMetered(true)
        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
        .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, "FinanzePersonali-${update.versionName}.apk")
    val downloadId = manager.enqueue(request)
    withTimeout(20 * 60 * 1000L) {
        while (true) {
            val cursor = manager.query(DownloadManager.Query().setFilterById(downloadId))
            val result = cursor?.use {
                if (!it.moveToFirst()) null else Pair(
                    it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)),
                    it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                )
            }
            when (result?.first) {
                DownloadManager.STATUS_SUCCESSFUL -> return@withTimeout manager.getUriForDownloadedFile(downloadId)
                    ?: error("Download completato ma file APK non trovato.")
                DownloadManager.STATUS_FAILED -> error("Download APK non riuscito (codice ${result.second}).")
            }
            delay(700)
        }
        error("Download APK non riuscito.")
    }
}

@Composable internal fun AppUpdateCenter() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var update by remember { mutableStateOf<AppUpdate?>(null) }
    var checked by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var pendingInstallUri by remember { mutableStateOf<Uri?>(null) }
    var showChangelog by remember { mutableStateOf(false) }
    if (showChangelog) ChangelogDialog(onDismiss = { showChangelog = false })

    fun openInstaller(uri: Uri) {
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    val installPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val uri = pendingInstallUri
        if (uri != null && (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls())) {
            runCatching { openInstaller(uri) }.onFailure { status = "Impossibile aprire l’installazione: ${it.message ?: "errore sconosciuto"}" }
        } else if (uri != null) {
            status = "Consenti a Finanze Personali di installare l’APK, poi tocca Installa aggiornamento."
        }
    }

    fun installDownloadedApk(uri: Uri) {
        pendingInstallUri = uri
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            installPermissionLauncher.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
        } else {
            runCatching { openInstaller(uri) }.onFailure { status = "Impossibile aprire l’installazione: ${it.message ?: "errore sconosciuto"}" }
        }
    }

    fun checkForUpdate() {
        if (checking) return
        checking = true
        status = "Controllo aggiornamenti…"
        scope.launch {
            runCatching { findAppUpdate() }
                .onSuccess { found ->
                    update = found
                    checked = true
                    status = if (found == null) "L’app è aggiornata (${BuildConfig.VERSION_NAME})." else "È disponibile la versione ${found.versionName}."
                }
                .onFailure { status = it.message ?: "Controllo aggiornamenti non riuscito." }
            checking = false
        }
    }

    fun downloadAndInstall() {
        val available = update ?: return
        if (downloading) return
        downloading = true
        status = "Download dell’APK in corso…"
        scope.launch {
            runCatching { downloadUpdateApk(context, available) }
                .onSuccess { uri ->
                    status = "Download completato. Apertura installazione…"
                    installDownloadedApk(uri)
                }
                .onFailure { status = it.message ?: "Download non riuscito. Riprova." }
            downloading = false
        }
    }

    LaunchedEffect(Unit) { checkForUpdate() }
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxWidth().padding(17.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.SystemUpdate, null, tint = Mint)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("Aggiornamenti app", fontWeight = FontWeight.SemiBold)
                    Text("Versione installata ${BuildConfig.VERSION_NAME}", color = Muted, fontSize = 12.sp)
                }
            }
            if (status.isNotBlank()) Text(status, color = if (update != null) Mint else Muted, fontSize = 13.sp)
            if (downloading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Mint, trackColor = Hairline)
            // Pulsanti uno sotto l'altro a tutta larghezza: affiancati, il testo lungo veniva compresso.
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (update != null) Button(onClick = { pendingInstallUri?.let(::installDownloadedApk) ?: downloadAndInstall() }, enabled = !downloading, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = AccentForeground)) {
                    Icon(Icons.Default.Download, null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (downloading) "Download…" else if (pendingInstallUri != null) "Installa aggiornamento" else "Scarica e installa ${update!!.versionName}", fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(onClick = ::checkForUpdate, enabled = !checking && !downloading, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Refresh, null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (checked) "Ricontrolla" else "Controlla", maxLines = 1)
                }
                OutlinedButton(onClick = { showChangelog = true }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.History, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Changelog", maxLines = 1)
                }
            }
            TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(GITHUB_RELEASES_PAGE))) }) {
                Text("Apri pagina release", color = Muted, fontSize = 12.sp)
            }
        }
    }
}

/** Elenco delle versioni con le novità di ciascuna (note delle release GitHub). */
@Composable private fun ChangelogDialog(onDismiss: () -> Unit) {
    var notes by remember { mutableStateOf<List<ReleaseNote>?>(null) }
    var failure by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        runCatching { fetchReleaseNotes() }
            .onSuccess { notes = it }
            .onFailure { failure = it.message ?: "Changelog non disponibile. Controlla la connessione e riprova." }
    }
    AlertDialog(onDismissRequest = onDismiss, containerColor = Panel,
        title = { Text("Changelog", fontWeight = FontWeight.Bold) },
        text = {
            when {
                failure.isNotEmpty() -> Text(failure, color = Muted)
                notes == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = Mint, strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp)); Text("Carico le novità…", color = Muted)
                }
                notes!!.isEmpty() -> Text("Nessuna versione pubblicata.", color = Muted)
                else -> androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 480.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(notes!!.size) { index ->
                        val note = notes!![index]
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Versione ${note.versionName}", fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.width(8.dp))
                                when {
                                    note.versionCode == BuildConfig.VERSION_CODE -> Text("INSTALLATA", color = Mint, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    note.versionCode > BuildConfig.VERSION_CODE -> Text("NUOVA", color = Color(0xFFF5B453), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            Text(note.date, color = Muted, fontSize = 12.sp)
                            note.items.forEach { item -> Text("• $item", fontSize = 14.sp) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Chiudi", color = Mint) } })
}
