package it.domss.finanzepersonali

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Build
import android.provider.Settings
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.platform.LocalContext
import com.google.gson.JsonObject
import org.json.JSONArray
import okhttp3.OkHttpClient
import okhttp3.Request
import java.text.NumberFormat
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withContext

private val Ink = Color(0xFF0B1220)
private val Panel = Color(0xFF151F30)
private const val DEFAULT_ACCENT_HEX = "#A8F06A"
private val accentColorState = mutableStateOf(Color(0xFFA8F06A))
private val Mint: Color get() = accentColorState.value
private val AccentForeground: Color get() = if (Mint.luminance() > .42f) Ink else Color(0xFFF8FAFC)
private fun parseAccentColor(hex: String): Color = runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Color(0xFFA8F06A))
private fun accentHex(color: Color): String = String.format(Locale.ROOT, "#%06X", 0xFFFFFF and color.toArgb())
private val Muted = Color(0xFFA0AEC2)
private val Hairline = Color(0xFF29374D)
internal fun money(value: Double, currency: String = "EUR"): String = NumberFormat.getCurrencyInstance(Locale.ITALY).apply { this.currency = java.util.Currency.getInstance(if (currency == "USD") "USD" else "EUR") }.format(value)
internal data class FxQuote(val eurToUsd: Double, val date: String)
private data class AppUpdate(val versionName: String, val versionCode: Int, val downloadUrl: String)
private const val GITHUB_LATEST_APK_URL = "https://github.com/Doms29/FinanzePersonali/releases/latest/download/androidApp-release.apk"
private const val GITHUB_RELEASES_PAGE = "https://github.com/Doms29/FinanzePersonali/releases/latest"
internal fun convertAmount(amount: Double, currency: String, target: String, quote: FxQuote?): Double? {
    if (amount == 0.0) return 0.0
    val source = if (currency == "USD") "USD" else "EUR"
    val destination = if (target == "USD") "USD" else "EUR"
    if (source == destination) return amount
    val rate = quote?.eurToUsd ?: return null
    return if (source == "EUR") amount * rate else amount / rate
}
internal fun currencyForAccount(data: FinanceData, accountId: String?, fallback: String = "EUR"): String = data.accounts.firstOrNull { it.s("id") == accountId }?.s("currency", fallback) ?: fallback
private suspend fun fetchFxQuote(): FxQuote = withContext(Dispatchers.IO) {
    val request = Request.Builder().url("https://api.frankfurter.dev/v2/rates?base=EUR&quotes=USD").build()
    OkHttpClient().newCall(request).execute().use { response ->
        check(response.isSuccessful) { "Cambio online non disponibile." }
        val item = JSONArray(response.body?.string().orEmpty()).getJSONObject(0)
        FxQuote(item.getDouble("rate"), item.getString("date"))
    }
}
private suspend fun findAppUpdate(): AppUpdate? = withContext(Dispatchers.IO) {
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

private suspend fun downloadUpdateApk(context: Context, update: AppUpdate): Uri = withContext(Dispatchers.IO) {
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
internal fun JsonObject.s(key: String, fallback: String = "") = get(key)?.takeUnless { it.isJsonNull }?.asString ?: fallback
internal fun JsonObject.d(key: String, fallback: Double = 0.0) = get(key)?.takeUnless { it.isJsonNull }?.asDouble ?: fallback
internal fun JsonObject.b(key: String, fallback: Boolean = false) = get(key)?.takeUnless { it.isJsonNull }?.asBoolean ?: fallback
private fun json(vararg entries: Pair<String, Any?>) = JsonObject().apply { entries.forEach { (k, v) -> if (v == null) add(k, null) else when (v) { is Number -> addProperty(k, v); is Boolean -> addProperty(k, v); else -> addProperty(k, v.toString()) } } }

// FragmentActivity (sottoclasse di ComponentActivity) è richiesta da BiometricPrompt.
class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Mantiene attivo il controllo serale delle notifiche (se l'utente le ha abilitate).
        FinanceNotifications.ensureChannel(this)
        FinanceNotifications.schedule(this, replace = false)
        val repo = SupabaseRepository(this)
        setContent { FinanceApp(repo) }
    }
}

@Composable
private fun FinanceApp(repo: SupabaseRepository) {
    val context = LocalContext.current
    val accentPrefs = remember { context.getSharedPreferences("finance_theme", 0) }
    var accentHexSetting by remember { mutableStateOf(accentPrefs.getString("accent_hex", DEFAULT_ACCENT_HEX) ?: DEFAULT_ACCENT_HEX) }
    LaunchedEffect(accentHexSetting) { accentColorState.value = parseAccentColor(accentHexSetting) }
    val colors = darkColorScheme(primary = Mint, onPrimary = AccentForeground, background = Ink, surface = Panel, onSurface = Color(0xFFE7ECF5), onSurfaceVariant = Muted, outline = Hairline)
    MaterialTheme(colorScheme = colors) {
        val scope = rememberCoroutineScope()
        var session by remember { mutableStateOf(repo.restoreSession()) }
        var ready by remember { mutableStateOf(false) }
        var data by remember { mutableStateOf(FinanceData()) }
        var loading by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf("") }
        var banner by remember { mutableStateOf("") }
        var email by remember { mutableStateOf("") }
        var password by remember { mutableStateOf("") }
        var signup by remember { mutableStateOf(false) }
        var page by remember { mutableStateOf("Panoramica") }
        var form by remember { mutableStateOf<String?>(null) }
        var editingRecord by remember { mutableStateOf<JsonObject?>(null) }
        var pendingDelete by remember { mutableStateOf<DeleteTarget?>(null) }
        var savingGoal by remember { mutableStateOf<JsonObject?>(null) }
        var savingAmount by remember { mutableStateOf("") }
        var displayCurrency by remember { mutableStateOf(context.getSharedPreferences("finance_display", 0).getString("currency", "EUR") ?: "EUR") }
        val fxPrefs = remember { context.getSharedPreferences("finance_fx", 0) }
        var fxQuote by remember { mutableStateOf<FxQuote?>(run {
            val savedAt = fxPrefs.getLong("saved_at", 0L)
            val rate = fxPrefs.getString("eur_usd", null)?.toDoubleOrNull()
            val date = fxPrefs.getString("date", null)
            if (System.currentTimeMillis() - savedAt < 86_400_000L && rate != null && date != null) FxQuote(rate, date) else null
        }) }
        var fxLoading by remember { mutableStateOf(false) }
        val biometricLock = remember { BiometricLock(context) }
        var biometricEnabled by remember { mutableStateOf(biometricLock.enabled) }
        var locked by remember { mutableStateOf(session != null && biometricLock.enabled) }
        var lockMessage by remember { mutableStateOf("") }

        // Richiede di nuovo lo sblocco se l'app resta in background oltre RELOCK_AFTER_MS.
        val lifecycleOwner = LocalLifecycleOwner.current
        DisposableEffect(lifecycleOwner) {
            var stoppedAt = 0L
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_STOP -> stoppedAt = System.currentTimeMillis()
                    Lifecycle.Event.ON_START -> if (stoppedAt > 0 && biometricLock.enabled && session != null &&
                        System.currentTimeMillis() - stoppedAt > BiometricLock.RELOCK_AFTER_MS) locked = true
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }

        fun usePasswordInstead() {
            scope.launch {
                repo.logout(session)
                session = null; data = FinanceData(); locked = false; lockMessage = ""
            }
        }

        fun unlock() {
            val activity = context.findFragmentActivity() ?: run { lockMessage = "Impossibile mostrare la richiesta di sblocco."; return }
            val availability = BiometricLock.availability(context)
            if (availability != BiometricAvailability.AVAILABLE) { lockMessage = BiometricLock.availabilityMessage(availability); return }
            lockMessage = ""
            BiometricLock.authenticate(activity, "Sblocca Finanze Personali", "Usa l’impronta o il volto", "Usa email e password",
                onSuccess = { locked = false; lockMessage = "" },
                onUsePassword = { usePasswordInstead() },
                onError = { lockMessage = it ?: "" })
        }

        fun setBiometric(wanted: Boolean) {
            error = ""; banner = ""
            if (!wanted) {
                biometricLock.enabled = false; biometricEnabled = false
                banner = "Sblocco con impronta disattivato."
                return
            }
            val availability = BiometricLock.availability(context)
            if (availability != BiometricAvailability.AVAILABLE) { error = BiometricLock.availabilityMessage(availability); return }
            val activity = context.findFragmentActivity() ?: return
            BiometricLock.authenticate(activity, "Attiva lo sblocco con impronta", "Conferma con l’impronta o il volto", "Annulla",
                onSuccess = {
                    biometricLock.enabled = true; biometricEnabled = true
                    banner = "Sblocco con impronta attivato: verrà richiesto a ogni apertura dell’app."
                },
                onUsePassword = { },
                onError = { if (it != null) error = it })
        }

        fun refresh() {
            val current = session ?: return
            loading = true; error = ""
            scope.launch {
                runCatching {
                    var snapshot = repo.load(current)
                    var batches = 0
                    while (batches < 10 && repo.generateDueMovements(current, snapshot)) {
                        snapshot = repo.load(current)
                        batches++
                    }
                    snapshot
                }.onSuccess { data = it }.onFailure { error = it.message ?: "Sincronizzazione non riuscita." }
                loading = false; ready = true
            }
        }
        LaunchedEffect(session, locked) { if (session != null) { if (!locked) refresh() } else ready = true }
        LaunchedEffect(session) {
            if (session != null) {
                fxLoading = true
                runCatching { fetchFxQuote() }.onSuccess { quote ->
                    fxQuote = quote
                    fxPrefs.edit().putString("eur_usd", quote.eurToUsd.toString()).putString("date", quote.date).putLong("saved_at", System.currentTimeMillis()).apply()
                }
                fxLoading = false
            }
        }

        Surface(Modifier.fillMaxSize(), color = Ink) {
            if (session == null) {
                LoginScreen(email, { email = it }, password, { password = it }, signup, { signup = it }, error, banner, loading, onForgot = {
                    error = ""; banner = ""
                    if (email.isBlank()) { error = "Inserisci prima il tuo indirizzo email." }
                    else scope.launch { loading = true; runCatching { repo.requestPasswordReset(email) }.onSuccess { banner = "Se l’indirizzo è registrato, riceverai un’email per reimpostare la password." }.onFailure { error = it.message ?: "Impossibile inviare l’email." }; loading = false }
                }) {
                    error = ""; banner = ""; loading = true
                    scope.launch {
                        runCatching { if (signup) repo.signUp(email, password).also { banner = it } else repo.login(email, password) }
                            .onSuccess {
                                if (it is CloudSession) {
                                    session = it; password = ""; locked = false
                                    if (!biometricLock.enabled && BiometricLock.availability(context) == BiometricAvailability.AVAILABLE)
                                        banner = "Suggerimento: puoi attivare lo sblocco con impronta o volto da Altro."
                                }
                            }
                            .onFailure { error = it.message ?: "Accesso non riuscito." }
                        loading = false
                    }
                }
            } else if (locked) {
                LockScreen(lockMessage, onUnlock = { unlock() }, onUsePassword = { usePasswordInstead() })
            } else {
                val computed = remember(data, displayCurrency, fxQuote) { calculateAllowance(data, displayCurrency, fxQuote) }
                val budgetLines = remember(data, fxQuote) { budgetLinesFor(data, LocalDate.now().toString().take(7), fxQuote) }
                val hasUnavailableFx = fxQuote == null && (computed.balance == null || (computed.payday != null && computed.reserved == null))
                Scaffold(
                    containerColor = Ink,
                    bottomBar = { NavigationBar(containerColor = Panel) {
                        listOf("Panoramica" to Icons.Default.Dashboard, "Movimenti" to Icons.Default.ReceiptLong, "Conti" to Icons.Default.AccountBalanceWallet, "Altro" to Icons.Default.MoreHoriz).forEach { (label, icon) ->
                            NavigationBarItem(selected = page == label || (page != "Panoramica" && page != "Movimenti" && page != "Conti" && label == "Altro"), onClick = { page = label; error = "" }, icon = { Icon(icon, null) }, label = { Text(label, fontSize = 11.sp) }, colors = NavigationBarItemDefaults.colors(selectedIconColor = Mint, selectedTextColor = Mint, indicatorColor = Mint.copy(alpha = .14f), unselectedIconColor = Muted, unselectedTextColor = Muted))
                        }
                    } },
                    floatingActionButton = { if (page in listOf("Movimenti", "Conti", "Ricorrenze", "Obiettivi", "Categorie", "Budget")) FloatingActionButton(onClick = { editingRecord = null; form = page }, containerColor = Mint, contentColor = AccentForeground) { Icon(Icons.Default.Add, "Aggiungi") } }
                ) { pad ->
                    Column(Modifier.fillMaxSize().padding(pad)) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 13.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (page in listOf("Ricorrenze", "Obiettivi", "Report", "Scadenze", "Categorie", "Budget")) IconButton(onClick = { page = "Altro" }) { Icon(Icons.Default.ArrowBack, "Indietro", tint = Muted) }
                                Column { Text("FINANZE PERSONALI", color = Mint, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.8.sp); Text(page, fontSize = 24.sp, fontWeight = FontWeight.Bold) }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                listOf("EUR", "USD").forEach { currency -> FilterChip(selected = displayCurrency == currency, onClick = { displayCurrency = currency; context.getSharedPreferences("finance_display", 0).edit().putString("currency", currency).apply() }, label = { Text(currency) }, modifier = Modifier.padding(end = 4.dp)) }
                                if (loading || fxLoading) CircularProgressIndicator(Modifier.size(18.dp), color = Mint, strokeWidth = 2.dp)
                                IconButton(onClick = { refresh(); scope.launch { runCatching { fetchFxQuote() }.onSuccess { quote -> fxQuote = quote; fxPrefs.edit().putString("eur_usd", quote.eurToUsd.toString()).putString("date", quote.date).putLong("saved_at", System.currentTimeMillis()).apply() } } }) { Icon(Icons.Default.Sync, "Sincronizza e aggiorna cambio", tint = Muted) }
                                IconButton(onClick = { scope.launch { repo.logout(session); session = null; data = FinanceData() } }) { Icon(Icons.Default.Logout, "Esci", tint = Muted) }
                            }
                        }
                        if (fxQuote != null) Text("Cambio di riferimento · 1 EUR = ${String.format(Locale.ITALY, "%.4f", fxQuote!!.eurToUsd)} USD · ${fxQuote!!.date}", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(start = 20.dp, bottom = 4.dp))
                        else if (hasUnavailableFx) NoticeCard("Cambio online non disponibile. I riepiloghi in valuta mista sono sospesi; gli importi dei singoli conti restano nella loro valuta.", true) { }
                        if (error.isNotBlank()) NoticeCard(error, true) { error = "" }
                        if (banner.isNotBlank()) NoticeCard(banner, false) { banner = "" }
                        when (page) {
                            "Panoramica" -> Dashboard(data, computed, displayCurrency, hasUnavailableFx, Modifier.weight(1f), onOpen = { page = it }, onRefresh = { refresh() }, budgets = budgetLines)
                            "Movimenti" -> MovementList(data, Modifier.weight(1f), onEdit = { editingRecord = it; form = "Movimenti" }, onDelete = { pendingDelete = DeleteTarget("transactions", it) })
                            "Conti" -> AccountList(data, Modifier.weight(1f), onEdit = { editingRecord = it; form = "Conti" }, onDelete = { pendingDelete = DeleteTarget("accounts", it) })
                            else -> OtherPages(page, data, displayCurrency, fxQuote, hasUnavailableFx, Modifier.weight(1f), onPage = { page = it }, onAddSaving = { savingGoal = it; savingAmount = "" }, onEdit = { table, item -> editingRecord = item; form = when (table) { "recurring_rules" -> "Ricorrenze"; "savings_goals" -> "Obiettivi"; "budgets" -> "Budget"; else -> "Categorie" } }, onDelete = { table, item -> pendingDelete = DeleteTarget(table, item) }, onAccentChange = { hex -> accentHexSetting = hex; accentPrefs.edit().putString("accent_hex", hex).apply() }, biometricEnabled = biometricEnabled, onBiometricChange = { setBiometric(it) }, budgetLines = budgetLines)
                        }
                    }
                }
                if (form != null) EntryDialog(form!!, data, editingRecord, onDismiss = { form = null; editingRecord = null }, onSave = { table, id, values ->
                    val active = session ?: return@EntryDialog
                    scope.launch {
                        loading = true
                        runCatching {
                            if (id == null) repo.insert(active, table, values)
                            else {
                                repo.update(active, table, id, values)
                                if (table == "recurring_rules") {
                                    val movementType = values.s("type")
                                    val categoryName = values.s("category").ifBlank { null }.takeIf { movementType != "transfer" }
                                    val categoryId = data.categories.firstOrNull { it.s("name").equals(categoryName, true) && it.s("kind") in listOf(movementType, "both") }?.s("id")
                                    repo.updateCurrentMonthRecurringMovement(active, id, json("description" to values.s("description"), "amount" to values.d("amount"), "type" to movementType, "currency" to values.s("currency", "EUR"), "category" to categoryName, "category_id" to categoryId, "account_id" to values.s("account_id").ifBlank { null }, "to_account_id" to values.s("to_account_id").ifBlank { null }))
                                }
                            }
                            repo.load(active)
                        }
                            .onSuccess { data = it; banner = if (id == null) "Salvato e sincronizzato." else "Modifiche salvate."; form = null; editingRecord = null }
                            .onFailure { error = it.message ?: "Salvataggio non riuscito." }
                        loading = false
                    }
                })
                if (pendingDelete != null) DeleteDialog(pendingDelete!!, data, onDismiss = { pendingDelete = null }, onConfirm = { target ->
                    val id = target.item.s("id")
                    val blocksAccount = target.table == "accounts" && (data.accounts.size <= 1 || data.transactions.any { it.s("account_id") == id || it.s("to_account_id") == id } || data.recurring.any { it.s("account_id") == id || it.s("to_account_id") == id })
                    if (blocksAccount) { error = if (data.accounts.size <= 1) "Deve rimanere almeno un conto." else "Questo conto è collegato a movimenti o ricorrenze. Modifica prima i collegamenti."; pendingDelete = null }
                    else {
                        val active = session ?: return@DeleteDialog
                        scope.launch {
                            loading = true
                            runCatching { repo.delete(active, target.table, id); repo.load(active) }
                                .onSuccess { data = it; banner = "Elemento eliminato."; pendingDelete = null }
                                .onFailure { error = it.message ?: "Eliminazione non riuscita." }
                            loading = false
                        }
                    }
                })
                if (savingGoal != null) AlertDialog(
                    onDismissRequest = { savingGoal = null }, containerColor = Panel,
                    title = { Text("Aggiungi ai risparmi") },
                    text = { OutlinedTextField(savingAmount, { savingAmount = it }, Modifier.fillMaxWidth(), label = { Text("Quota da accantonare") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true) },
                    confirmButton = { TextButton(onClick = {
                        val goal = savingGoal ?: return@TextButton
                        val amount = savingAmount.replace(',', '.').toDoubleOrNull()
                        if (amount == null || amount <= 0) { error = "Inserisci una quota maggiore di zero."; return@TextButton }
                        scope.launch {
                            loading = true
                            runCatching { repo.update(session!!, "savings_goals", goal.s("id"), json("current_amount" to (goal.d("current_amount") + amount))); repo.load(session!!) }
                                .onSuccess { data = it; banner = "Quota aggiunta all’obiettivo."; savingGoal = null }
                                .onFailure { error = it.message ?: "Aggiornamento non riuscito." }
                            loading = false
                        }
                    }) { Text("Aggiungi", color = Mint) } },
                    dismissButton = { TextButton(onClick = { savingGoal = null }) { Text("Annulla", color = Muted) } }
                )
            }
        }
    }
}

@Composable
private fun LoginScreen(email: String, onEmail: (String) -> Unit, password: String, onPassword: (String) -> Unit, signup: Boolean, onSignup: (Boolean) -> Unit, error: String, banner: String, busy: Boolean, onForgot: () -> Unit, submit: () -> Unit) {
    Column(Modifier.fillMaxSize().background(Ink).imePadding().padding(horizontal = 26.dp), verticalArrangement = Arrangement.Center) {
        Text("FINANZE PERSONALI", color = Mint, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
        Spacer(Modifier.height(12.dp)); Text(if (signup) "Crea il tuo account" else "Bentornato.", fontSize = 34.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp)); Text("Accedi per sincronizzare i tuoi conti in modo sicuro.", color = Muted)
        Spacer(Modifier.height(28.dp)); OutlinedTextField(email, onEmail, Modifier.fillMaxWidth(), label = { Text("Email") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
        Spacer(Modifier.height(12.dp)); OutlinedTextField(password, onPassword, Modifier.fillMaxWidth(), label = { Text("Password") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
        if (error.isNotBlank()) { Spacer(Modifier.height(12.dp)); Text(error, color = Color(0xFFFF7B82)) }
        if (banner.isNotBlank()) { Spacer(Modifier.height(12.dp)); Text(banner, color = Mint) }
        Spacer(Modifier.height(20.dp)); Button(onClick = submit, enabled = !busy && email.isNotBlank() && password.length >= 8, modifier = Modifier.fillMaxWidth().height(54.dp), colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = AccentForeground)) { if (busy) CircularProgressIndicator(Modifier.size(22.dp), color = AccentForeground) else Text(if (signup) "Crea account" else "Accedi", fontWeight = FontWeight.Bold) }
        if (!signup) TextButton(onClick = onForgot, enabled = !busy, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Password dimenticata?", color = Muted) }
        TextButton(onClick = { onSignup(!signup) }, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text(if (signup) "Ho già un account" else "Crea un account", color = Muted) }
    }
}

@Composable
private fun LockScreen(message: String, onUnlock: () -> Unit, onUsePassword: () -> Unit) {
    // Mostra subito la richiesta biometrica all'apertura della schermata.
    LaunchedEffect(Unit) { onUnlock() }
    Column(Modifier.fillMaxSize().background(Ink).padding(horizontal = 26.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(84.dp).background(Mint.copy(alpha = .14f), RoundedCornerShape(50)), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Fingerprint, null, tint = Mint, modifier = Modifier.size(46.dp))
        }
        Spacer(Modifier.height(22.dp)); Text("FINANZE PERSONALI", color = Mint, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
        Spacer(Modifier.height(10.dp)); Text("App bloccata", fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp)); Text("Sblocca con l’impronta o il volto per vedere i tuoi dati.", color = Muted)
        if (message.isNotBlank()) { Spacer(Modifier.height(14.dp)); Text(message, color = Color(0xFFFF7B82)) }
        Spacer(Modifier.height(26.dp))
        Button(onClick = onUnlock, modifier = Modifier.fillMaxWidth().height(54.dp), colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = AccentForeground)) {
            Icon(Icons.Default.Fingerprint, null); Spacer(Modifier.width(8.dp)); Text("Sblocca", fontWeight = FontWeight.Bold)
        }
        TextButton(onClick = onUsePassword) { Text("Accedi con email e password", color = Muted) }
    }
}

/** Esporta backup JSON e movimenti CSV in una cartella scelta dall'utente (Download, Drive…). */
@Composable
private fun BackupCard(data: FinanceData) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf("") }
    var failed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    fun save(uri: Uri?, label: String, content: () -> String) {
        if (uri == null) return // l'utente ha annullato
        busy = true; message = ""
        scope.launch {
            runCatching {
                val text = content()
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) } ?: error("Impossibile aprire il file di destinazione.")
                }
            }.onSuccess { failed = false; message = "$label salvato." }
                .onFailure { failed = true; message = "Salvataggio non riuscito: ${it.message ?: "errore sconosciuto"}" }
            busy = false
        }
    }
    val jsonLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> save(uri, "Backup completo") { FinanceBackup.json(data) } }
    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri -> save(uri, "File CSV dei movimenti") { FinanceBackup.transactionsCsv(data) } }
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Default.Backup, null, tint = Mint)
                Column(Modifier.weight(1f)) {
                    Text("Backup dei dati", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text("${data.accounts.size} conti · ${data.transactions.size} movimenti · ${data.recurring.size} ricorrenze", color = Muted, fontSize = 12.sp)
                }
            }
            Button(onClick = { jsonLauncher.launch(FinanceBackup.backupFileName()) }, enabled = !busy, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = AccentForeground)) {
                Icon(Icons.Default.Download, null); Spacer(Modifier.width(8.dp)); Text("Esporta backup completo (JSON)", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            OutlinedButton(onClick = { csvLauncher.launch(FinanceBackup.csvFileName()) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Description, null); Spacer(Modifier.width(8.dp)); Text("Esporta movimenti (CSV)", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Mint, trackColor = Hairline)
            if (message.isNotBlank()) Text(message, color = if (failed) Color(0xFFFFA0A5) else Mint, fontSize = 12.sp)
            Text("Il JSON contiene tutti i dati (anche budget e categorie) nello stesso formato del sito. Il CSV si apre con Excel o Fogli Google.", color = Muted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun NotificationSettingsCard() {
    val context = LocalContext.current
    val settings = remember { NotificationSettings(context) }
    var due by remember { mutableStateOf(settings.due) }
    var negative by remember { mutableStateOf(settings.negativeBalance) }
    var budget by remember { mutableStateOf(settings.budgets) }
    var message by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) { pending?.invoke(); message = "" }
        else message = "Permesso negato: abilita le notifiche di Finanze Personali nelle impostazioni del telefono."
        pending = null
    }
    fun change(enabling: Boolean, apply: () -> Unit) {
        val commit = { apply(); FinanceNotifications.schedule(context, replace = true) }
        if (enabling && !FinanceNotifications.hasPermission(context)) {
            if (Build.VERSION.SDK_INT >= 33) { pending = commit; permissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS) }
            else message = "Le notifiche di questa app sono disattivate nelle impostazioni del telefono."
            return
        }
        commit(); message = ""
    }
    @Composable fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) { Text(title, fontWeight = FontWeight.Medium); Text(subtitle, color = Muted, fontSize = 12.sp) }
            Switch(checked = checked, onCheckedChange = onChange, colors = SwitchDefaults.colors(checkedThumbColor = AccentForeground, checkedTrackColor = Mint))
        }
    }
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Default.NotificationsActive, null, tint = Mint)
                Column(Modifier.weight(1f)) { Text("Notifiche", fontSize = 16.sp, fontWeight = FontWeight.SemiBold); Text("Controllo ogni sera verso le 18:30", color = Muted, fontSize = 12.sp) }
            }
            SwitchRow("Scadenze di domani", "Promemoria la sera prima di ogni scadenza", due) { v -> change(v) { settings.due = v; due = v } }
            SwitchRow("Saldo sotto zero", "Se il saldo previsto a fine mese è negativo", negative) { v -> change(v) { settings.negativeBalance = v; negative = v } }
            SwitchRow("Budget", "All’80% e quando superi il limite", budget) { v -> change(v) { settings.budgets = v; budget = v } }
            if (message.isNotBlank()) Text(message, color = Color(0xFFFFA0A5), fontSize = 12.sp)
            if (due || negative || budget) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = {
                    if (FinanceNotifications.hasPermission(context)) { FinanceNotifications.sendTest(context); message = "" }
                    else message = "Le notifiche non sono consentite: abilitale nelle impostazioni del telefono."
                }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.NotificationsActive, null); Spacer(Modifier.width(8.dp)); Text("Invia notifica di prova", maxLines = 1) }
                TextButton(onClick = { FinanceNotifications.checkNow(context); message = "Controllo avviato: se c’è qualcosa da segnalare riceverai una notifica." }, modifier = Modifier.fillMaxWidth()) { Text("Controlla adesso", color = Mint) }
            }
        }
    }
}

@Composable
private fun BiometricSettingCard(enabled: Boolean, onChange: (Boolean) -> Unit) {
    val context = LocalContext.current
    val availability = remember { BiometricLock.availability(context) }
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Default.Fingerprint, null, tint = Mint)
            Column(Modifier.weight(1f)) {
                Text("Sblocco con impronta", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(if (availability == BiometricAvailability.AVAILABLE) "Chiedi impronta o volto all’apertura dell’app" else BiometricLock.availabilityMessage(availability), color = Muted, fontSize = 12.sp)
            }
            Switch(checked = enabled, onCheckedChange = onChange, enabled = enabled || availability == BiometricAvailability.AVAILABLE,
                colors = SwitchDefaults.colors(checkedThumbColor = AccentForeground, checkedTrackColor = Mint))
        }
    }
}

internal data class Allowance(val balance: Double?, val available: Double?, val payday: String?, val reserved: Double?, val dues: List<Due> = emptyList())
internal data class Due(val date: LocalDate, val amount: Double, val currency: String, val income: Boolean, val recurringId: String? = null, val description: String = "")
private data class DeleteTarget(val table: String, val item: JsonObject)

internal fun calculateAllowance(data: FinanceData, displayCurrency: String, quote: FxQuote?, today: LocalDate = LocalDate.now()): Allowance {
    val balances = data.accounts.associate { account ->
        val id = account.s("id")
        id to (account.d("opening_balance") + data.transactions.filter { it.s("occurred_on") <= today.toString() }.sumOf { tx -> when {
            tx.s("type") == "transfer" && tx.s("account_id") == id -> -tx.d("amount")
            tx.s("type") == "transfer" && tx.s("to_account_id") == id -> tx.d("amount")
            tx.s("account_id") == id && tx.s("type") == "income" -> tx.d("amount")
            tx.s("account_id") == id && tx.s("type") == "expense" -> -tx.d("amount")
            else -> 0.0
        } })
    }
    val noAccountBalances = data.transactions.filter { it.s("account_id").isBlank() && it.s("type") != "transfer" && it.s("occurred_on") <= today.toString() }
        .groupBy { it.s("currency", "EUR") }.mapValues { (_, rows) -> rows.sumOf { if (it.s("type") == "income") it.d("amount") else -it.d("amount") } }
    val balanceParts = data.accounts.map { account -> convertAmount(balances[account.s("id")] ?: 0.0, account.s("currency", "EUR"), displayCurrency, quote) } +
        noAccountBalances.map { (currency, amount) -> convertAmount(amount, currency, displayCurrency, quote) }
    val balance = if (balanceParts.any { it == null }) null else balanceParts.filterNotNull().sum()
    val due = mutableListOf<Due>()
    data.transactions.forEach { tx ->
        val date = runCatching { LocalDate.parse(tx.s("occurred_on")) }.getOrNull() ?: return@forEach
        if (date > today && tx.s("type") != "transfer") due += Due(date, tx.d("amount"), currencyForAccount(data, tx.s("account_id").ifBlank { null }, tx.s("currency", "EUR")), tx.s("type") == "income", tx.s("recurring_rule_id").ifBlank { null }, tx.s("description"))
    }
    data.recurring.filter { it.b("active") && it.s("type") != "transfer" }.forEach { rule ->
        var date = runCatching { LocalDate.parse(rule.s("next_due")) }.getOrNull() ?: return@forEach
        repeat(400) {
            if (date.isAfter(today.plusYears(1))) return@repeat
            val end = rule.s("end_date")
            if (end.isNotBlank() && date.isAfter(LocalDate.parse(end))) return@repeat
            val exists = data.transactions.any { it.s("recurring_rule_id") == rule.s("id") && it.s("occurred_on") == date.toString() }
            if (date > today && !exists) due += Due(date, rule.d("amount"), currencyForAccount(data, rule.s("account_id").ifBlank { null }, rule.s("currency", "EUR")), rule.s("type") == "income", rule.s("id"), rule.s("description"))
            date = nextRecurringDate(date, rule.s("frequency"), rule.s("day_of_month").toIntOrNull(), rule.s("interval_count").toDoubleOrNull()?.toInt())
        }
    }
    val payday = due.filter { it.income }.minByOrNull { it.date }
    val reservedParts = payday?.let { next -> due.filter { item -> !item.income && item.date <= next.date }.map { item -> convertAmount(item.amount, item.currency, displayCurrency, quote) } }.orEmpty()
    val reserved = if (reservedParts.any { it == null }) null else reservedParts.filterNotNull().sum()
    return Allowance(balance, if (balance == null || reserved == null || payday == null) null else balance - reserved, payday?.date?.toString(), reserved, due.sortedBy { it.date })
}

@Composable
private fun Dashboard(data: FinanceData, allowance: Allowance, displayCurrency: String, hasUnavailableFx: Boolean, modifier: Modifier, onOpen: (String) -> Unit, onRefresh: () -> Unit, budgets: List<BudgetLine> = emptyList()) {
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF17362F)), shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.fillMaxWidth().padding(22.dp)) {
                    Text("PUOI SPENDERE", color = Mint, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                    Spacer(Modifier.height(10.dp)); Text(allowance.available?.let { money(it, displayCurrency) } ?: "—", fontSize = 38.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp)); Text(if (hasUnavailableFx) "Riepilogo sospeso: manca il cambio online per convertire tutte le valute." else if (allowance.payday != null && allowance.reserved != null) "Dopo aver riservato ${money(allowance.reserved, displayCurrency)} alle uscite, fino al prossimo stipendio del ${formatDate(allowance.payday)}." else "Aggiungi una ricorrenza di entrata per stimare quanto resta fino al prossimo stipendio.", color = Color(0xFFD4E4D9), fontSize = 14.sp)
                    Spacer(Modifier.height(14.dp)); HorizontalDivider(color = Mint.copy(alpha = .18f)); Spacer(Modifier.height(12.dp)); Text("Saldo totale: ${allowance.balance?.let { money(it, displayCurrency) } ?: "—"}", color = Color(0xFFD4E4D9), fontSize = 13.sp)
                }
            }
        }
        if (budgets.isNotEmpty()) item {
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) { Text("Budget del mese", fontSize = 18.sp, fontWeight = FontWeight.SemiBold); TextButton(onClick = { onOpen("Budget") }) { Text("Gestisci", color = Mint) } }
                    budgets.take(4).forEach { BudgetLineView(it) }
                    if (budgets.size > 4) Text("Altri ${budgets.size - 4} budget nella pagina Budget", color = Muted, fontSize = 12.sp)
                }
            }
        }
        item { Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { MetricCard("Conti", data.accounts.size.toString(), Modifier.weight(1f)); MetricCard("Obiettivi", data.goals.size.toString(), Modifier.weight(1f)) } }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("In scadenza", fontSize = 18.sp, fontWeight = FontWeight.SemiBold); TextButton(onClick = { onOpen("Scadenze") }) { Text("Vedi tutto", color = Mint) } }
                    val due = (data.recurring.filter { it.b("active") }.map { it.s("next_due") to it.s("description") }).sortedBy { it.first }.take(4)
                    if (due.isEmpty()) Text("Nessuna scadenza in programma", color = Muted) else due.forEach { (date, title) -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text(title); Text(formatDate(date), color = Muted) } }
                }
            }
        }
        item { Text("Attività recente", fontSize = 18.sp, fontWeight = FontWeight.SemiBold) }
        items(data.transactions.take(5), key = { it.s("id") }) { TransactionRow(it, data) }
        item { OutlinedButton(onClick = onRefresh, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Sync, null); Spacer(Modifier.width(8.dp)); Text("Aggiorna dati") } }
    }
}

@Composable private fun MetricCard(title: String, value: String, modifier: Modifier) { Card(modifier, colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) { Column(Modifier.padding(16.dp)) { Text(title, color = Muted); Spacer(Modifier.height(7.dp)); Text(value, fontSize = 25.sp, fontWeight = FontWeight.Bold) } } }

@Composable private fun MovementList(data: FinanceData, modifier: Modifier, onEdit: (JsonObject) -> Unit, onDelete: (JsonObject) -> Unit) {
    if (data.transactions.isEmpty()) EmptyState("Nessun movimento", "Aggiungi entrate e uscite con il pulsante +.", modifier)
    else LazyColumn(modifier, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) { items(data.transactions, key = { it.s("id") }) { TransactionRow(it, data, onEdit = { onEdit(it) }, onDelete = { onDelete(it) }) } }
}

@Composable private fun TransactionRow(tx: JsonObject, data: FinanceData, onEdit: (() -> Unit)? = null, onDelete: (() -> Unit)? = null) {
    val income = tx.s("type") == "income"; val transfer = tx.s("type") == "transfer"
    val tint = if (income) Mint else if (transfer) Muted else Color(0xFFFF8288)
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(17.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (income) Icons.Default.ArrowDownward else if (transfer) Icons.Default.SwapHoriz else Icons.Default.ArrowUpward, null, tint = tint, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(13.dp)); Column(Modifier.weight(1f)) { Text(tx.s("description", "Movimento"), fontWeight = FontWeight.SemiBold); Text("${formatDate(tx.s("occurred_on"))} · ${tx.s("category", "Senza categoria")}" + tx.s("source_label").let { if (it.isBlank()) "" else " · $it" }, color = Muted, fontSize = 12.sp) }
            Text((if (income) "+" else if (transfer) "↔ " else "−") + money(tx.d("amount"), currencyForAccount(data, tx.s("account_id").ifBlank { null }, tx.s("currency", "EUR"))), color = tint, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            if (onEdit != null) IconButton(onClick = onEdit) { Icon(Icons.Default.Edit, "Modifica movimento", tint = Muted) }
            if (onDelete != null) IconButton(onClick = onDelete) { Icon(Icons.Default.DeleteOutline, "Elimina movimento", tint = Color(0xFFFF8288)) }
        }
    }
}

@Composable private fun AccountList(data: FinanceData, modifier: Modifier, onEdit: (JsonObject) -> Unit, onDelete: (JsonObject) -> Unit) {
    if (data.accounts.isEmpty()) { EmptyState("Nessun conto", "Aggiungi i conti che vuoi tenere sotto controllo.", modifier); return }
    LazyColumn(modifier, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(data.accounts, key = { it.s("id") }) { account ->
            val total = account.d("opening_balance") + data.transactions.sumOf { tx ->
                if (tx.s("occurred_on") > LocalDate.now().toString()) 0.0 else when {
                    tx.s("type") == "transfer" && tx.s("account_id") == account.s("id") -> -tx.d("amount")
                    tx.s("type") == "transfer" && tx.s("to_account_id") == account.s("id") -> tx.d("amount")
                    tx.s("account_id") == account.s("id") && tx.s("type") == "income" -> tx.d("amount")
                    tx.s("account_id") == account.s("id") && tx.s("type") == "expense" -> -tx.d("amount")
                    else -> 0.0
                }
            }
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(19.dp)) { Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Default.AccountBalanceWallet, null, tint = Mint); Spacer(Modifier.width(10.dp)); Column(Modifier.weight(1f)) { Text(account.s("name") + " · " + account.s("currency", "EUR"), fontWeight = FontWeight.SemiBold); Text("Saldo iniziale ${money(account.d("opening_balance"), account.s("currency", "EUR"))}", color = Muted, fontSize = 12.sp) }; Text(money(total, account.s("currency", "EUR")), fontWeight = FontWeight.Bold); IconButton(onClick = { onEdit(account) }) { Icon(Icons.Default.Edit, "Modifica conto", tint = Muted) }; IconButton(onClick = { onDelete(account) }) { Icon(Icons.Default.DeleteOutline, "Elimina conto", tint = Color(0xFFFF8288)) } } }
        }
    }
}

@Composable private fun AccentColorDialog(currentHex: String, onDismiss: () -> Unit, onApply: (String) -> Unit) {
    val initial = remember(currentHex) { FloatArray(3).also { android.graphics.Color.colorToHSV(android.graphics.Color.parseColor(currentHex), it) } }
    var hue by remember(currentHex) { mutableFloatStateOf(initial[0]) }
    var saturation by remember(currentHex) { mutableFloatStateOf(initial[1]) }
    var brightness by remember(currentHex) { mutableFloatStateOf(initial[2]) }
    var hex by remember(currentHex) { mutableStateOf(currentHex) }
    val selected = Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, saturation, brightness)))
    val selectedHex = accentHex(selected)
    val presets = listOf("#A8F06A", "#58D6C5", "#62B8FF", "#8D83FF", "#E875D8", "#FF8A78", "#FFC05F", "#F3E76B", "#E8EDF5", "#D96B87")
    fun chooseColor(value: String) {
        runCatching { android.graphics.Color.parseColor(value) }.onSuccess { color ->
            val hsv = FloatArray(3); android.graphics.Color.colorToHSV(color, hsv)
            hue = hsv[0]; saturation = hsv[1]; brightness = hsv[2]; hex = value.uppercase(Locale.ROOT)
        }
    }
    Dialog(onDismissRequest = onDismiss) {
        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(24.dp)) {
            Column(Modifier.fillMaxWidth().padding(20.dp).heightIn(max = 720.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column { Text("PERSONALIZZA", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp); Text("Colore d’accento", fontSize = 21.sp, fontWeight = FontWeight.Bold) }
                    IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, "Chiudi", tint = Muted) }
                }
                Text("Regola tonalità, saturazione e luminosità. La scelta vale su questo dispositivo.", color = Muted, fontSize = 13.sp)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Canvas(Modifier.weight(1f).aspectRatio(1f).pointerInput(Unit) {
                        fun update(position: Offset) {
                            val dx = position.x - size.width / 2f; val dy = position.y - size.height / 2f
                            val radius = min(size.width, size.height) / 2f
                            hue = ((atan2(dy, dx) * 180f / Math.PI.toFloat()) + 360f) % 360f
                            saturation = (hypot(dx.toDouble(), dy.toDouble()).toFloat() / radius).coerceIn(0f, 1f)
                            hex = accentHex(Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, saturation, brightness))))
                        }
                        detectTapGestures { update(it) }
                    }.pointerInput(Unit) {
                        detectDragGestures { change, _ -> change.consume(); val dx = change.position.x - size.width / 2f; val dy = change.position.y - size.height / 2f; val radius = min(size.width, size.height) / 2f; hue = ((atan2(dy, dx) * 180f / Math.PI.toFloat()) + 360f) % 360f; saturation = (hypot(dx.toDouble(), dy.toDouble()).toFloat() / radius).coerceIn(0f, 1f); hex = accentHex(Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, saturation, brightness)))) }
                    }) {
                        val radius = size.minDimension / 2f - 6.dp.toPx()
                        val center = Offset(size.width / 2f, size.height / 2f)
                        drawCircle(Brush.sweepGradient(listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red), center), radius)
                        drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = .98f), Color.White.copy(alpha = .82f), Color.Transparent), center, radius), radius)
                        val angle = hue * Math.PI.toFloat() / 180f
                        val marker = Offset(center.x + kotlin.math.cos(angle) * radius * saturation, center.y + kotlin.math.sin(angle) * radius * saturation)
                        drawCircle(Color.White, 11.dp.toPx(), marker, style = Stroke(3.dp.toPx()))
                        drawCircle(selected, 8.dp.toPx(), marker)
                    }
                    Surface(Modifier.weight(.65f).height(90.dp), color = selected, shape = RoundedCornerShape(16.dp)) { Column(Modifier.fillMaxSize().padding(13.dp), verticalArrangement = Arrangement.Center) { Text("Anteprima", color = if (selected.luminance() > .42f) Ink else Color.White, fontWeight = FontWeight.Bold); Text("Accenti dell’app", color = if (selected.luminance() > .42f) Ink else Color.White, fontSize = 11.sp) } }
                }
                Text("Luminosità", color = Muted, fontSize = 12.sp)
                Slider(value = brightness, onValueChange = { brightness = it; hex = accentHex(Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, saturation, it)))) }, valueRange = 0f..1f, colors = SliderDefaults.colors(thumbColor = selected, activeTrackColor = selected))
                OutlinedTextField(value = hex, onValueChange = { next -> hex = next.uppercase(Locale.ROOT); if (Regex("^#[0-9A-F]{6}$").matches(hex)) chooseColor(hex) }, label = { Text("Codice colore HEX") }, singleLine = true, trailingIcon = { IconButton(onClick = { chooseColor(hex) }) { Icon(Icons.Default.Colorize, "Scegli colore", tint = Mint) } }, modifier = Modifier.fillMaxWidth())
                Text("Colori rapidi", color = Muted, fontSize = 12.sp)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { presets.take(5).forEach { preset -> Surface(Modifier.size(35.dp).clickable { chooseColor(preset) }, color = parseAccentColor(preset), shape = RoundedCornerShape(50)) {} } }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { presets.drop(5).forEach { preset -> Surface(Modifier.size(35.dp).clickable { chooseColor(preset) }, color = parseAccentColor(preset), shape = RoundedCornerShape(50)) {} } }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { chooseColor(DEFAULT_ACCENT_HEX) }, modifier = Modifier.weight(1f)) { Text("Ripristina verde") }
                    Button(onClick = { onApply(selectedHex) }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = selected, contentColor = if (selected.luminance() > .42f) Ink else Color.White)) { Text("Applica") }
                }
            }
        }
    }
}

@Composable private fun OtherPages(page: String, data: FinanceData, displayCurrency: String, quote: FxQuote?, hasUnavailableFx: Boolean, modifier: Modifier, onPage: (String) -> Unit, onAddSaving: (JsonObject) -> Unit, onEdit: (String, JsonObject) -> Unit, onDelete: (String, JsonObject) -> Unit, onAccentChange: (String) -> Unit, biometricEnabled: Boolean, onBiometricChange: (Boolean) -> Unit, budgetLines: List<BudgetLine> = emptyList()) {
    val pages = listOf("Budget", "Ricorrenze", "Obiettivi", "Report", "Scadenze", "Categorie")
    if (page == "Altro" || page !in pages) {
        var showAccentDialog by remember { mutableStateOf(false) }
        LazyColumn(modifier, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { AppUpdateCenter() }
            item { BiometricSettingCard(biometricEnabled, onBiometricChange) }
            item { NotificationSettingsCard() }
            item { BackupCard(data) }
            item { Card(onClick = { showAccentDialog = true }, colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) { Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { Icon(Icons.Default.Palette, null, tint = Mint); Column(Modifier.weight(1f)) { Text("Colore d’accento", fontSize = 16.sp, fontWeight = FontWeight.SemiBold); Text("Personalizza pulsanti e dettagli", color = Muted, fontSize = 12.sp) }; Box(Modifier.size(25.dp).background(Mint, RoundedCornerShape(50))) } } }
            items(pages) { label -> Card(onClick = { onPage(label) }, colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) { Row(Modifier.fillMaxWidth().padding(18.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) { Text(label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold); Icon(Icons.Default.ChevronRight, null, tint = Mint) } } }
        }
        if (showAccentDialog) AccentColorDialog(accentHex(Mint), onDismiss = { showAccentDialog = false }, onApply = { onAccentChange(it); showAccentDialog = false })
        return
    }
    when (page) {
        "Budget" -> if (budgetLines.isEmpty()) EmptyState("Nessun budget", "Tocca + per fissare un limite mensile a una categoria di uscita.", modifier) else LazyColumn(modifier, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { Text("Mese corrente · arancione dall’80%, rosso oltre il limite", color = Muted, fontSize = 12.sp) }
            items(budgetLines, key = { it.budget.id }) { line ->
                val item = data.budgets.firstOrNull { it.s("id") == line.budget.id }
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 14.dp)) {
                        BudgetLineView(line, actions = { if (item != null) RecordActions(onEdit = { onEdit("budgets", item) }, onDelete = { onDelete("budgets", item) }) })
                    }
                }
            }
        }
        "Ricorrenze" -> if (data.recurring.isEmpty()) EmptyState("Nessuna ricorrenza", "Aggiungi stipendio e pagamenti mensili.", modifier) else LazyColumn(modifier, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { items(data.recurring, key = { it.s("id") }) { r -> SimpleRow(r.s("description"), "Ogni ${r.s("interval_count", "1")} ${when (r.s("frequency")) { "weekly" -> if (r.s("interval_count", "1") == "1") "settimana" else "settimane"; "monthly" -> if (r.s("interval_count", "1") == "1") "mese" else "mesi"; else -> if (r.s("interval_count", "1") == "1") "anno" else "anni" }} · Prossima ricorrenza: ${formatDate(r.s("next_due"))}", money(r.d("amount"), currencyForAccount(data, r.s("account_id").ifBlank { null }, r.s("currency", "EUR"))), r.s("type") == "income", onEdit = { onEdit("recurring_rules", r) }, onDelete = { onDelete("recurring_rules", r) }) } }
        "Obiettivi" -> if (data.goals.isEmpty()) EmptyState("Nessun obiettivo", "Crea un traguardo e segui i tuoi risparmi.", modifier) else LazyColumn(modifier, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { items(data.goals, key = { it.s("id") }) { g -> val progress = (g.d("current_amount") / g.d("target_amount").coerceAtLeast(.01)).coerceIn(0.0, 1.0); val goalCurrency = g.s("currency", "EUR"); Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) { Column(Modifier.fillMaxWidth().padding(17.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text(g.s("name"), fontWeight = FontWeight.SemiBold); Text("${(progress * 100).toInt()}%", color = Mint) }; LinearProgressIndicator({ progress.toFloat() }, Modifier.fillMaxWidth(), color = Mint, trackColor = Hairline); Text("${money(g.d("current_amount"), goalCurrency)} di ${money(g.d("target_amount"), goalCurrency)}", color = Muted, fontSize = 13.sp); Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) { TextButton(onClick = { onAddSaving(g) }) { Icon(Icons.Default.Add, null, tint = Mint); Spacer(Modifier.width(6.dp)); Text("Aggiungi risparmio", color = Mint) }; RecordActions(onEdit = { onEdit("savings_goals", g) }, onDelete = { onDelete("savings_goals", g) }) } } } } }
        "Report" -> ReportScreen(data, displayCurrency, quote, modifier)
        "Scadenze" -> { val rows = data.recurring.filter { it.b("active") }.sortedBy { it.s("next_due") }; if (rows.isEmpty()) EmptyState("Nessuna ricorrenza", "Le prossime ricorrenze appariranno qui.", modifier) else LazyColumn(modifier, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { items(rows, key = { it.s("id") }) { r -> SimpleRow(r.s("description"), "Prossima ricorrenza: ${formatDate(r.s("next_due"))}", money(r.d("amount"), currencyForAccount(data, r.s("account_id").ifBlank { null }, r.s("currency", "EUR"))), r.s("type") == "income", onEdit = { onEdit("recurring_rules", r) }, onDelete = { onDelete("recurring_rules", r) }) } } }
        "Categorie" -> if (data.categories.isEmpty()) EmptyState("Nessuna categoria", "Aggiungi categorie per organizzare i movimenti.", modifier) else LazyColumn(modifier, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) { items(data.categories, key = { it.s("id") }) { c -> SimpleRow(c.s("name"), c.s("kind"), "", false, onEdit = { onEdit("categories", c) }, onDelete = { onDelete("categories", c) }) } }
    }
}

@Composable private fun AppUpdateCenter() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var update by remember { mutableStateOf<AppUpdate?>(null) }
    var checked by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var pendingInstallUri by remember { mutableStateOf<Uri?>(null) }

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
            }
            TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(GITHUB_RELEASES_PAGE))) }) {
                Text("Apri pagina release", color = Muted, fontSize = 12.sp)
            }
        }
    }
}

@Composable private fun SimpleRow(title: String, subtitle: String, value: String, income: Boolean, onEdit: (() -> Unit)? = null, onDelete: (() -> Unit)? = null) { Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(17.dp)) { Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(title, fontWeight = FontWeight.SemiBold); Text(subtitle, color = Muted, fontSize = 12.sp) }; if (value.isNotEmpty()) Text((if (income) "+" else "−") + value, color = if (income) Mint else Color(0xFFFF8288), fontWeight = FontWeight.Bold); if (onEdit != null && onDelete != null) RecordActions(onEdit, onDelete) } } }

@Composable private fun RecordActions(onEdit: () -> Unit, onDelete: () -> Unit) { Row { IconButton(onClick = onEdit, modifier = Modifier.size(40.dp)) { Icon(Icons.Default.Edit, "Modifica", tint = Muted, modifier = Modifier.size(19.dp)) }; IconButton(onClick = onDelete, modifier = Modifier.size(40.dp)) { Icon(Icons.Default.DeleteOutline, "Elimina", tint = Color(0xFFFF8288), modifier = Modifier.size(19.dp)) } } }

@Composable private fun ReportScreen(data: FinanceData, displayCurrency: String, quote: FxQuote?, modifier: Modifier) {
    val month = LocalDate.now().toString().take(7)
    val rows = data.transactions.filter { it.s("occurred_on").startsWith(month) }
    fun converted(row: JsonObject): Double? = convertAmount(row.d("amount"), currencyForAccount(data, row.s("account_id").ifBlank { null }, row.s("currency", "EUR")), displayCurrency, quote)
    val incomeValues = rows.filter { it.s("type") == "income" }.map { converted(it) }
    val expenseValues = rows.filter { it.s("type") == "expense" }.map { converted(it) }
    val income = incomeValues.filterNotNull().sum()
    val expense = expenseValues.filterNotNull().sum()
    val reportSuspended = incomeValues.any { it == null } || expenseValues.any { it == null }
    val trends = remember(data, displayCurrency, quote) { buildTrends(data, displayCurrency, quote, month) }
    LazyColumn(modifier, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Riepilogo $month", color = Muted) }
        item { if (reportSuspended) Text("Cambio non disponibile: report sospeso per evitare totali incompleti.", color = Color(0xFFFFA0A5)) else Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { MetricCard("Entrate", money(income, displayCurrency), Modifier.weight(1f)); MetricCard("Uscite", money(expense, displayCurrency), Modifier.weight(1f)) } }
        if (!reportSuspended) item { MetricCard("Differenza", money(income - expense, displayCurrency), Modifier.fillMaxWidth()) }
        item { Text("Uscite per categoria", fontSize = 18.sp, fontWeight = FontWeight.SemiBold) }
        if (!reportSuspended) items(rows.filter { it.s("type") == "expense" }.groupBy { it.s("category", "Senza categoria") }.map { (category, txs) -> category to txs.sumOf { converted(it) ?: 0.0 } }.sortedByDescending { it.second }) { (category, amount) -> SimpleRow(category, "Questo mese", money(amount, displayCurrency), false) }
        item { Column(Modifier.padding(top = 14.dp)) { Text("ANDAMENTO", color = Mint, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp); Text("Ultimi 12 mesi", fontSize = 18.sp, fontWeight = FontWeight.SemiBold); Text("Tocca o trascina sui grafici per leggere un mese.", color = Muted, fontSize = 12.sp) } }
        if (trends == null) item { Text("Grafici sospesi: manca il cambio online per convertire tutte le valute.", color = Color(0xFFFFA0A5)) }
        else {
            item { TrendCard("Saldo a fine mese", "Saldi iniziali più i movimenti registrati fino a fine mese.") { BalanceTrendChart(trends.balances, displayCurrency) } }
            item { TrendCard("Entrate e uscite", "Totale per mese, giroconti esclusi.") { IncomeExpenseChart(trends.totals, displayCurrency) } }
            item { TrendCard("Uscite per categoria", "${monthLabel(month)} rispetto a ${monthLabel(previousMonth(month))}.") { if (trends.categories.isEmpty()) Text("Nessuna uscita in questi due mesi.", color = Muted) else CategoryComparisonChart(trends.categories, month, previousMonth(month), displayCurrency) } }
        }
    }
}

@Composable private fun EmptyState(title: String, detail: String, modifier: Modifier) { Column(modifier.fillMaxSize().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) { Icon(Icons.Default.Inbox, null, tint = Muted, modifier = Modifier.size(40.dp)); Spacer(Modifier.height(12.dp)); Text(title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold); Spacer(Modifier.height(6.dp)); Text(detail, color = Muted) } }
@Composable private fun NoticeCard(text: String, isError: Boolean, dismiss: () -> Unit) { Surface(color = if (isError) Color(0xFF4A202A) else Color(0xFF1E382E), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) { Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) { Text(text, color = if (isError) Color(0xFFFFA0A5) else Mint, modifier = Modifier.weight(1f), fontSize = 13.sp); IconButton(onClick = dismiss, modifier = Modifier.size(28.dp)) { Icon(Icons.Default.Close, "Chiudi", tint = Muted) } } } }
private class TrendData(val balances: List<MonthBalance>, val totals: List<MonthTotals>, val categories: List<CategoryComparison>)

/** Serie dei grafici nella valuta di visualizzazione; null se manca il cambio per convertire. */
private fun buildTrends(data: FinanceData, displayCurrency: String, quote: FxQuote?, endMonth: String): TrendData? {
    val txs = data.transactions.map { tx ->
        val amount = convertAmount(tx.d("amount"), currencyForAccount(data, tx.s("account_id").ifBlank { null }, tx.s("currency", "EUR")), displayCurrency, quote) ?: return null
        TrendTx(tx.s("type"), amount, tx.s("occurred_on"), tx.s("category").ifBlank { null })
    }
    val opening = data.accounts.sumOf { a -> convertAmount(a.d("opening_balance"), a.s("currency", "EUR"), displayCurrency, quote) ?: return null }
    val months = lastMonths(endMonth, 12)
    return TrendData(monthEndBalances(opening, txs, months), monthlyIncomeExpense(txs, months), categoryComparison(txs, endMonth, 6))
}

@Composable private fun TrendCard(title: String, subtitle: String, content: @Composable ColumnScope.() -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 10.dp))
            content()
        }
    }
}

internal fun budgetLinesFor(data: FinanceData, month: String, quote: FxQuote?): List<BudgetLine> = calculateBudgetProgress(
    data.budgets.map { BudgetInput(it.s("id"), it.s("category_id"), it.d("amount"), it.s("currency", "EUR")) },
    data.categories.associate { it.s("id") to it.s("name") },
    data.transactions.map { BudgetTx(it.s("type"), it.d("amount"), currencyForAccount(data, it.s("account_id").ifBlank { null }, it.s("currency", "EUR")), it.s("occurred_on"), it.s("category_id").ifBlank { null }, it.s("category").ifBlank { null }) },
    month, quote?.eurToUsd,
)

/** Riga di un budget: nome, importi, barra colorata (verde, arancione dall'80%, rossa oltre il limite). */
@Composable private fun BudgetLineView(line: BudgetLine, actions: (@Composable () -> Unit)? = null) {
    val warning = Color(0xFFF5B453); val over = Color(0xFFFF7B82)
    val barColor = when (line.status) { BudgetStatus.OVER -> over; BudgetStatus.WARNING -> warning; BudgetStatus.OK -> Mint }
    val currency = line.budget.currency
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(line.categoryName, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(line.spent?.let { "${money(it, currency)} di ${money(line.budget.amount, currency)}" } ?: "Limite ${money(line.budget.amount, currency)}", color = Muted, fontSize = 12.sp)
            }
            actions?.invoke()
        }
        LinearProgressIndicator({ (line.ratio ?: 0.0).coerceIn(0.0, 1.0).toFloat() }, Modifier.fillMaxWidth().padding(end = if (actions != null) 10.dp else 0.dp).height(8.dp), color = barColor, trackColor = Hairline, strokeCap = androidx.compose.ui.graphics.StrokeCap.Round, gapSize = 0.dp, drawStopIndicator = {})
        Text(
            when {
                line.spent == null -> "Riepilogo sospeso: manca il cambio di riferimento."
                line.status == BudgetStatus.OVER -> "Superato di ${money(-(line.remaining ?: 0.0), currency)}"
                else -> "Restano ${money(line.remaining ?: 0.0, currency)} · ${((line.ratio ?: 0.0) * 100).toInt()}% usato"
            },
            color = when (line.status) { BudgetStatus.OVER -> over; BudgetStatus.WARNING -> warning; BudgetStatus.OK -> Muted }, fontSize = 12.sp,
        )
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun BudgetDialog(data: FinanceData, initial: JsonObject?, onDismiss: () -> Unit, onSave: (String, String?, JsonObject) -> Unit) {
    val itemId = initial?.s("id")
    val used = data.budgets.map { it.s("category_id") }.toSet()
    val choices = data.categories.filter { it.s("kind") in listOf("expense", "both") && (it.s("id") == initial?.s("category_id") || it.s("id") !in used) }
    var categoryId by remember(itemId) { mutableStateOf(initial?.s("category_id") ?: "") }
    var amount by remember(itemId) { mutableStateOf(initial?.d("amount")?.let { String.format(Locale.ITALY, "%.2f", it) } ?: "") }
    var currency by remember(itemId) { mutableStateOf(initial?.s("currency", "EUR") ?: "EUR") }
    var open by remember { mutableStateOf(false) }
    var inputError by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, containerColor = Panel, title = { Text(if (itemId == null) "Nuovo budget mensile" else "Modifica budget", fontWeight = FontWeight.Bold) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (choices.isEmpty()) Text("Crea prima una categoria di uscita, oppure tutte le categorie hanno già un budget.", color = Muted)
            else ExposedDropdownMenuBox(expanded = open && itemId == null, onExpandedChange = { if (itemId == null) open = it }) {
                OutlinedTextField(data.categories.firstOrNull { it.s("id") == categoryId }?.s("name") ?: "Scegli una categoria", {}, Modifier.menuAnchor().fillMaxWidth(), label = { Text("Categoria di uscita") }, readOnly = true, enabled = itemId == null, trailingIcon = { if (itemId == null) ExposedDropdownMenuDefaults.TrailingIcon(open) })
                ExposedDropdownMenu(open && itemId == null, { open = false }) { choices.forEach { c -> DropdownMenuItem(text = { Text(c.s("name")) }, onClick = { categoryId = c.s("id"); open = false }) } }
            }
            OutlinedTextField(amount, { amount = it }, Modifier.fillMaxWidth(), label = { Text("Limite mensile") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Text("Valuta", color = Muted); listOf("EUR", "USD").forEach { code -> FilterChip(selected = currency == code, onClick = { currency = code }, label = { Text(code) }) } }
            Text("Il limite vale per ogni mese. La barra diventa arancione all’80% e rossa quando lo superi.", color = Muted, fontSize = 12.sp)
            if (inputError.isNotBlank()) Text(inputError, color = Color(0xFFFF8288), fontSize = 13.sp)
        }
    }, confirmButton = { TextButton(onClick = {
        // Come parseEuroAmount del sito: con la virgola i punti sono migliaia ("1.250,50"), altrimenti il punto è decimale.
        val raw = amount.trim().replace(" ", "")
        val value = (if (raw.contains(',')) raw.replace(".", "").replace(',', '.') else raw).toDoubleOrNull()
        inputError = ""
        if (categoryId.isBlank()) { inputError = "Scegli la categoria del budget."; return@TextButton }
        if (value == null || value <= 0) { inputError = "Inserisci un importo mensile maggiore di zero."; return@TextButton }
        onSave("budgets", itemId, json("category_id" to categoryId, "amount" to value, "currency" to currency))
    }, enabled = choices.isNotEmpty()) { Text("Salva", color = Mint, fontWeight = FontWeight.Bold) } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla", color = Muted) } })
}

private fun formatDate(value: String): String = runCatching { LocalDate.parse(value).format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ITALY)) }.getOrElse { value }

@Composable private fun DeleteDialog(target: DeleteTarget, data: FinanceData, onDismiss: () -> Unit, onConfirm: (DeleteTarget) -> Unit) {
    val message = when (target.table) {
        "transactions" -> "Il movimento verrà rimosso dai saldi e dai report."
        "recurring_rules" -> "La regola verrà rimossa. I movimenti già creati resteranno nello storico."
        "categories" -> "La categoria verrà rimossa. Le descrizioni già salvate nei movimenti resteranno nello storico." + if (data.budgets.any { it.s("category_id") == target.item.s("id") }) " Verrà eliminato anche il suo budget mensile." else ""
        "budgets" -> "Il budget verrà rimosso. I movimenti non vengono modificati."
        "accounts" -> if (data.transactions.any { it.s("account_id") == target.item.s("id") || it.s("to_account_id") == target.item.s("id") } || data.recurring.any { it.s("account_id") == target.item.s("id") || it.s("to_account_id") == target.item.s("id") }) "Questo conto è collegato a movimenti o ricorrenze: non potrà essere rimosso finché restano quei collegamenti." else "Il conto e il saldo iniziale verranno rimossi."
        else -> "L’elemento verrà rimosso dai dati sincronizzati."
    }
    AlertDialog(onDismissRequest = onDismiss, containerColor = Panel, title = { Text("Eliminare ${target.item.s("description", target.item.s("name", "questo elemento"))}?") }, text = { Text(message) }, confirmButton = { TextButton(onClick = { onConfirm(target) }) { Text("Elimina", color = Color(0xFFFF8288)) } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla", color = Muted) } })
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun EntryDialog(type: String, data: FinanceData, initial: JsonObject?, onDismiss: () -> Unit, onSave: (String, String?, JsonObject) -> Unit) {
    if (type == "Budget") { BudgetDialog(data, initial, onDismiss, onSave); return }
    val fields = when (type) { "Movimenti" -> "transactions"; "Conti" -> "accounts"; "Ricorrenze" -> "recurring_rules"; "Obiettivi" -> "savings_goals"; else -> "categories" }
    val itemId = initial?.s("id")
    val initialName = initial?.s(if (fields == "transactions" || fields == "recurring_rules") "description" else "name").orEmpty()
    var name by remember(itemId) { mutableStateOf(initialName) }
    var amount by remember(itemId) { mutableStateOf(initial?.d(when (fields) { "accounts" -> "opening_balance"; "savings_goals" -> "target_amount"; else -> "amount" })?.toString().orEmpty() ?: "") }
    var date by remember(itemId) { mutableStateOf(initial?.s(if (fields == "transactions") "occurred_on" else "next_due").takeUnless { it.isNullOrBlank() } ?: LocalDate.now().toString()) }
    var kind by remember(itemId) { mutableStateOf(initial?.s(if (fields == "categories") "kind" else "type").takeUnless { it.isNullOrBlank() } ?: if (type == "Movimenti" || type == "Ricorrenze") "expense" else "both") }
    var category by remember(itemId) { mutableStateOf(initial?.s("category").orEmpty()) }
    var frequency by remember(itemId) { mutableStateOf(initial?.s("frequency").takeUnless { it.isNullOrBlank() } ?: "monthly") }
    var intervalCount by remember(itemId) { mutableStateOf(initial?.d("interval_count")?.toInt()?.toString() ?: "1") }
    var account by remember(itemId) { mutableStateOf(initial?.s("account_id").takeUnless { it.isNullOrBlank() } ?: data.accounts.firstOrNull()?.s("id").orEmpty()) }
    var currency by remember(itemId) { mutableStateOf(initial?.s("currency", "EUR") ?: "EUR") }
    var destinationAccount by remember(itemId) { mutableStateOf(initial?.s("to_account_id").takeUnless { it.isNullOrBlank() } ?: data.accounts.firstOrNull { it.s("id") != account }?.s("id").orEmpty()) }
    var goalCurrent by remember(itemId) { mutableStateOf(initial?.d("current_amount")?.toString() ?: "0") }
    var notes by remember(itemId) { mutableStateOf(initial?.s("notes").orEmpty()) }
    var endDate by remember(itemId) { mutableStateOf(initial?.s("end_date").orEmpty()) }
    var targetDate by remember(itemId) { mutableStateOf(initial?.s("target_date").orEmpty()) }
    var active by remember(itemId) { mutableStateOf(initial?.b("active", true) ?: true) }
    var categoryOpen by remember { mutableStateOf(false) }
    var inputError by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, containerColor = Panel, title = { Text("${if (itemId == null) "Nuovo" else "Modifica"} ${type.lowercase()}", fontWeight = FontWeight.Bold) }, text = {
        Column(Modifier.fillMaxWidth().heightIn(max = 570.dp).imePadding()) {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                item { OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text(when (type) { "Conti" -> "Nome conto"; "Obiettivi" -> "Nome obiettivo"; "Categorie" -> "Nome categoria"; else -> "Descrizione" }) }, singleLine = true) }
                if (fields != "categories") item { OutlinedTextField(amount, { amount = it }, Modifier.fillMaxWidth(), label = { Text(if (type == "Obiettivi") "Importo obiettivo" else if (type == "Conti") "Saldo iniziale" else "Importo") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true) }
                if (type == "Obiettivi") item { OutlinedTextField(goalCurrent, { goalCurrent = it }, Modifier.fillMaxWidth(), label = { Text("Risparmi già accantonati") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true) }
                if (type == "Movimenti" || type == "Ricorrenze") item { Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { listOf("expense" to "Uscita", "income" to "Entrata", "transfer" to "Giroconto").filter { it.first != "transfer" || data.accounts.size > 1 }.forEach { (value, label) -> FilterChip(selected = kind == value, onClick = { kind = value }, label = { Text(label, fontSize = 11.sp) }) } } }
                if ((type == "Movimenti" || type == "Ricorrenze") && kind != "transfer") item { ExposedDropdownMenuBox(expanded = categoryOpen, onExpandedChange = { categoryOpen = it }) { OutlinedTextField(category, { category = it }, Modifier.menuAnchor().fillMaxWidth(), label = { Text("Categoria (facoltativa)") }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(categoryOpen) }); ExposedDropdownMenu(categoryOpen, { categoryOpen = false }) { data.categories.filter { it.s("kind") in listOf(kind, "both") }.forEach { c -> DropdownMenuItem(text = { Text(c.s("name")) }, onClick = { category = c.s("name"); categoryOpen = false }) } } } }
                if ((type == "Movimenti" || type == "Ricorrenze") && data.accounts.isNotEmpty()) item { var expanded by remember { mutableStateOf(false) }; ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) { OutlinedTextField(data.accounts.firstOrNull { it.s("id") == account }?.s("name") ?: "Nessun conto", {}, Modifier.menuAnchor().fillMaxWidth(), label = { Text("Conto") }, readOnly = true); ExposedDropdownMenu(expanded, { expanded = false }) { if (kind != "transfer") DropdownMenuItem(text = { Text("Nessun conto") }, onClick = { account = ""; expanded = false }); data.accounts.forEach { a -> DropdownMenuItem(text = { Text("${a.s("name")} · ${a.s("currency", "EUR")}") }, onClick = { account = a.s("id"); if (destinationAccount == account) destinationAccount = data.accounts.firstOrNull { it.s("id") != account }?.s("id").orEmpty(); expanded = false }) } } } }
                if (type == "Conti") item { if (itemId == null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Text("Valuta", color = Muted); listOf("EUR", "USD").forEach { code -> FilterChip(selected = currency == code, onClick = { currency = code }, label = { Text(code) }) } } else Text("Valuta conto: ${initial?.s("currency", "EUR") ?: "EUR"} (non modificabile per proteggere gli importi storici)", color = Muted, fontSize = 12.sp) }
                if ((type == "Movimenti" || type == "Ricorrenze") && account.isBlank() && kind != "transfer" || type == "Obiettivi") item { Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Text("Valuta", color = Muted); listOf("EUR", "USD").forEach { code -> FilterChip(selected = currency == code, onClick = { currency = code }, label = { Text(code) }) } } }
                if ((type == "Movimenti" || type == "Ricorrenze") && kind == "transfer" && data.accounts.size > 1) item { var expanded by remember { mutableStateOf(false) }; ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) { OutlinedTextField(data.accounts.firstOrNull { it.s("id") == destinationAccount }?.s("name") ?: "Scegli il conto di destinazione", {}, Modifier.menuAnchor().fillMaxWidth(), label = { Text("Verso il conto") }, readOnly = true); ExposedDropdownMenu(expanded, { expanded = false }) { data.accounts.filter { it.s("id") != account }.forEach { a -> DropdownMenuItem(text = { Text(a.s("name")) }, onClick = { destinationAccount = a.s("id"); expanded = false }) } } } }
                if (type == "Movimenti" || type == "Ricorrenze") item { OutlinedTextField(date, { date = it }, Modifier.fillMaxWidth(), label = { Text(if (type == "Movimenti") "Data (AAAA-MM-GG)" else "Prossima ricorrenza (AAAA-MM-GG)") }, singleLine = true) }
                if (type == "Ricorrenze") item { Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("weekly" to "Settimanale", "monthly" to "Mensile", "yearly" to "Annuale").forEach { (value, label) -> FilterChip(selected = frequency == value, onClick = { frequency = value }, label = { Text(label, fontSize = 11.sp) }) } } }
                if (type == "Ricorrenze") item { OutlinedTextField(intervalCount, { intervalCount = it.filter(Char::isDigit).take(3) }, Modifier.fillMaxWidth(), label = { Text(when (frequency) { "weekly" -> "Ogni quante settimane?"; "monthly" -> "Ogni quanti mesi?"; else -> "Ogni quanti anni?" }) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true) }
                if (type == "Ricorrenze") item { Row(verticalAlignment = Alignment.CenterVertically) { Text("Ricorrenza attiva", modifier = Modifier.weight(1f)); Switch(active, { active = it }) } }
                if (type == "Ricorrenze") item { OutlinedTextField(endDate, { endDate = it }, Modifier.fillMaxWidth(), label = { Text("Fine (facoltativa, AAAA-MM-GG)") }, singleLine = true) }
                if (type == "Obiettivi") item { OutlinedTextField(targetDate, { targetDate = it }, Modifier.fillMaxWidth(), label = { Text("Data obiettivo (facoltativa, AAAA-MM-GG)") }, singleLine = true) }
                if (type == "Categorie") item { Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("both" to "Entrambe", "expense" to "Uscite", "income" to "Entrate").forEach { (value, label) -> FilterChip(selected = kind == value, onClick = { kind = value }, label = { Text(label, fontSize = 11.sp) }) } } }
                if (type != "Categorie") item { OutlinedTextField(notes, { notes = it }, Modifier.fillMaxWidth(), label = { Text("Note (facoltative)") }, minLines = 2) }
                if (inputError.isNotBlank()) item { Text(inputError, color = Color(0xFFFF8288), fontSize = 13.sp) }
            }
        }
    }, confirmButton = { TextButton(onClick = {
        val value = amount.replace(',', '.').toDoubleOrNull()
        inputError = ""
        if (name.isBlank()) { inputError = "Inserisci un nome o una descrizione."; return@TextButton }
        val parsedDate = runCatching { LocalDate.parse(date) }.getOrNull()
        if ((type == "Movimenti" || type == "Ricorrenze") && parsedDate == null) { inputError = "La data deve essere nel formato AAAA-MM-GG."; return@TextButton }
        if (type == "Ricorrenze" && (intervalCount.toIntOrNull() == null || intervalCount.toInt() !in 1..999)) { inputError = "Inserisci un intervallo da 1 a 999."; return@TextButton }
        if (type == "Ricorrenze" && endDate.isNotBlank() && runCatching { LocalDate.parse(endDate) }.isFailure) { inputError = "La data di fine deve essere nel formato AAAA-MM-GG."; return@TextButton }
        if (type == "Obiettivi" && targetDate.isNotBlank() && runCatching { LocalDate.parse(targetDate) }.isFailure) { inputError = "La data obiettivo deve essere nel formato AAAA-MM-GG."; return@TextButton }
        if ((type == "Movimenti" || type == "Ricorrenze" || type == "Obiettivi") && (value == null || value <= 0)) { inputError = "Inserisci un importo maggiore di zero."; return@TextButton }
                if (kind == "transfer" && (account.isBlank() || destinationAccount.isBlank() || account == destinationAccount)) { inputError = "Scegli due conti diversi per il giroconto."; return@TextButton }
                if (kind == "transfer" && currencyForAccount(data, account, currency) != currencyForAccount(data, destinationAccount, currency)) { inputError = "I due conti devono avere la stessa valuta per il giroconto."; return@TextButton }
                val entryCurrency = if (account.isBlank()) currency else currencyForAccount(data, account, currency)
        val payload = when (fields) {
            "accounts" -> json("name" to name.trim(), "opening_balance" to (value ?: 0.0), "notes" to notes.trim(), "currency" to (initial?.s("currency", "EUR") ?: currency))
            "transactions" -> json("description" to name.trim(), "amount" to value, "type" to kind, "currency" to entryCurrency, "occurred_on" to date, "category" to category.ifBlank { null }.takeIf { kind != "transfer" }, "category_id" to data.categories.firstOrNull { it.s("name").equals(category, true) }?.s("id").takeIf { kind != "transfer" }, "account_id" to account.ifBlank { null }, "to_account_id" to if (kind == "transfer") destinationAccount else null, "notes" to notes.trim())
            "recurring_rules" -> json("description" to name.trim(), "amount" to value, "type" to kind, "currency" to entryCurrency, "category" to category.ifBlank { null }.takeIf { kind != "transfer" }, "account_id" to account.ifBlank { null }, "to_account_id" to if (kind == "transfer") destinationAccount else null, "frequency" to frequency, "interval_count" to intervalCount.toInt(), "next_due" to date, "active" to active, "day_of_month" to (parsedDate?.dayOfMonth ?: 1), "start_date" to initial?.s("start_date").orEmpty().ifBlank { date }.takeIf { it.isNotBlank() }, "end_date" to endDate.ifBlank { null }, "notes" to notes.trim())
            "savings_goals" -> json("name" to name.trim(), "currency" to currency, "target_amount" to value, "current_amount" to (goalCurrent.replace(',', '.').toDoubleOrNull() ?: 0.0), "target_date" to targetDate.ifBlank { null }, "notes" to notes.trim())
            else -> json("name" to name.trim(), "kind" to kind, "color" to (initial?.s("color", "#9aa7b8") ?: "#9aa7b8"))
        }
        onSave(fields, itemId, payload)
    }) { Text("Salva", color = Mint, fontWeight = FontWeight.Bold) } }, dismissButton = { TextButton(onClick = onDismiss) { Text("Annulla", color = Muted) } })
}
