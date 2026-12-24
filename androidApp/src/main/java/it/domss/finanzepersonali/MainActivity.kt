package it.domss.finanzepersonali

import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import com.google.gson.JsonObject
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.google.gson.JsonNull

/** Per quanto resta visibile l'avviso "Movimento eliminato · Annulla" (come sul sito). */
private const val UNDO_DELETE_MS = 6_000L

// FragmentActivity (sottoclasse di ComponentActivity) è richiesta da BiometricPrompt.
class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Mantiene attivo il controllo serale delle notifiche (se l'utente le ha abilitate).
        FinanceNotifications.ensureChannel(this)
        FinanceNotifications.schedule(this, replace = false)
        val repo = SupabaseRepository(this)
        PaymentNotifications.reconnect(this)
        paymentToOpen.value = if (savedInstanceState == null) intent.getStringExtra(PaymentNotifications.EXTRA_ID) else null
        setContent { FinanceApp(repo, paymentToOpen) }
    }

    /** Pagamento aperto da "Modifica" o toccando la notifica. */
    private val paymentToOpen = mutableStateOf<String?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(PaymentNotifications.EXTRA_ID)?.let { paymentToOpen.value = it }
    }
}

@Composable
internal fun FinanceApp(repo: SupabaseRepository, paymentToOpen: MutableState<String?>) {
    val context = LocalContext.current
    val accentPrefs = remember { context.getSharedPreferences("finance_theme", 0) }
    var accentHexSetting by remember { mutableStateOf(accentPrefs.getString("accent_hex", DEFAULT_ACCENT_HEX) ?: DEFAULT_ACCENT_HEX) }
    LaunchedEffect(accentHexSetting) { accentColorState.value = parseAccentColor(accentHexSetting) }
    val colors = darkColorScheme(primary = Mint, onPrimary = AccentForeground, background = Ink, surface = Panel, onSurface = Color(0xFFE7ECF5), onSurfaceVariant = Muted, outline = Hairline)
    MaterialTheme(colorScheme = colors) {
        val scope = rememberCoroutineScope()
        val snackbarHost = remember { SnackbarHostState() }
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
        var movementFilters by remember { mutableStateOf(TxFilters()) }
        var pendingReceipt by remember { mutableStateOf(ReceiptChange()) }
        var receiptViewer by remember { mutableStateOf<Pair<String, ImageBitmap>?>(null) }
        val tourTargets = remember { TourTargets() }
        var tourStep by remember { mutableStateOf<Int?>(null) }
        val onboardingPrefs = remember { context.getSharedPreferences("finance_onboarding", 0) }
        var aligningAccount by remember { mutableStateOf<JsonObject?>(null) }
        var alignError by remember { mutableStateOf("") }
        var settlingRule by remember { mutableStateOf<JsonObject?>(null) }
        var settleError by remember { mutableStateOf("") }
        val inbox = remember { PaymentInbox(context) }
        var payments by remember { mutableStateOf(inbox.pending()) }
        var editingPayment by remember { mutableStateOf<PaymentEvent?>(null) }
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
                SpendingWidget.save(context, null)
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
        // Pagamenti rilevati o confermati dalla notifica mentre l'app è aperta.
        DisposableEffect(inbox) {
            var added = inbox.addedCount()
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
                payments = inbox.pending()
                val now = inbox.addedCount()
                if (now > added && !loading && session != null) refresh()
                added = now
            }
            inbox.prefs.registerOnSharedPreferenceChangeListener(listener)
            onDispose { inbox.prefs.unregisterOnSharedPreferenceChangeListener(listener) }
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
                // Il widget "Puoi spendere" mostra l'ultimo valore calcolato qui (dopo il caricamento dei dati).
                LaunchedEffect(computed, hasUnavailableFx, displayCurrency) {
                    if (data.accounts.isNotEmpty()) SpendingWidget.save(context, widgetContent(computed, displayCurrency, hasUnavailableFx))
                }
                // Scarica la foto (bucket privato, con la sessione) e la mostra in una finestra.
                fun showReceipt(path: String, title: String) {
                    val active = session ?: return
                    scope.launch {
                        loading = true
                        runCatching {
                            val bytes = repo.downloadReceipt(active, path)
                            withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) } ?: throw IllegalStateException("Foto non leggibile.")
                        }
                            .onSuccess { receiptViewer = title to it.asImageBitmap() }
                            .onFailure { error = "Scontrino non disponibile: ${it.message ?: "errore sconosciuto"}" }
                        loading = false
                    }
                }
                fun editPayment(event: PaymentEvent) {
                    val account = revolutAccount(data, inbox.accountId)
                    editingPayment = event
                    editingRecord = paymentPayload(event, data, account?.s("id").orEmpty(), suggestCategory(event, data, inbox.learned))
                    form = "Movimenti"
                }
                // Eliminazione immediata del movimento; per 6 secondi "Annulla" reinserisce la stessa riga (stesso id), come sul sito.
                fun deleteMovement(tx: JsonObject) {
                    val active = session ?: return
                    scope.launch {
                        loading = true
                        val deleted = runCatching { repo.delete(active, "transactions", tx.s("id")); repo.load(active) }
                            .onSuccess { data = it; banner = "" }
                            .onFailure { error = it.message ?: "Eliminazione non riuscita." }
                            .isSuccess
                        loading = false
                        if (!deleted) return@launch
                        snackbarHost.currentSnackbarData?.dismiss()
                        val result = withTimeoutOrNull(UNDO_DELETE_MS) {
                            snackbarHost.showSnackbar("Movimento eliminato · ${tx.s("description")}", actionLabel = "Annulla", withDismissAction = true, duration = SnackbarDuration.Indefinite)
                        }
                        if (result == SnackbarResult.ActionPerformed) {
                            loading = true
                            runCatching { repo.insert(active, "transactions", tx); repo.load(active) }
                                .onSuccess { data = it; banner = "Movimento ripristinato." }
                                .onFailure { error = "Ripristino non riuscito: ${it.message ?: "errore sconosciuto"}" }
                            loading = false
                        } else {
                            // Eliminazione definitiva: si cancella anche la foto dello scontrino.
                            tx.s("receipt_path").takeIf { it.isNotEmpty() }?.let { path -> runCatching { repo.deleteReceipt(active, path) } }
                        }
                    }
                }
                // Guida al primo accesso: parte se l'account non l'ha ancora vista (controllo locale, poi Supabase).
                LaunchedEffect(session?.userId) {
                    val active = session ?: return@LaunchedEffect
                    if (onboardingPrefs.getBoolean("done_${active.userId}", false)) return@LaunchedEffect
                    val done = runCatching { repo.onboardingDone(active) }.getOrNull() ?: return@LaunchedEffect
                    if (done) onboardingPrefs.edit().putBoolean("done_${active.userId}", true).apply() else tourStep = 0
                }
                LaunchedEffect(tourStep) { tourStep?.let { page = ANDROID_TOUR[it].page } }
                fun finishTour() {
                    tourStep = null
                    val active = session ?: return
                    onboardingPrefs.edit().putBoolean("done_${active.userId}", true).apply()
                    scope.launch { runCatching { repo.markOnboardingDone(active) } }
                }
                CompositionLocalProvider(LocalTourTargets provides tourTargets) { Box(Modifier.fillMaxSize()) {
                Scaffold(
                    containerColor = Ink,
                    snackbarHost = { SnackbarHost(snackbarHost) { Snackbar(it, containerColor = Panel, contentColor = Color.White, actionColor = Mint, dismissActionContentColor = Muted) } },
                    bottomBar = { NavigationBar(containerColor = Panel) {
                        listOf("Panoramica" to Icons.Default.Dashboard, "Movimenti" to Icons.Default.ReceiptLong, "Conti" to Icons.Default.AccountBalanceWallet, "Altro" to Icons.Default.MoreHoriz).forEach { (label, icon) ->
                            NavigationBarItem(selected = page == label || (page != "Panoramica" && page != "Movimenti" && page != "Conti" && label == "Altro"), onClick = { page = label; error = "" }, modifier = Modifier.tourTarget("nav:$label"), icon = { Icon(icon, null) }, label = { Text(label, fontSize = 11.sp) }, colors = NavigationBarItemDefaults.colors(selectedIconColor = Mint, selectedTextColor = Mint, indicatorColor = Mint.copy(alpha = .14f), unselectedIconColor = Muted, unselectedTextColor = Muted))
                        }
                    } },
                    floatingActionButton = { if (page in listOf("Movimenti", "Conti", "Ricorrenze", "Obiettivi", "Categorie", "Budget")) FloatingActionButton(onClick = { editingRecord = null; form = page }, modifier = Modifier.tourTarget("fab"), containerColor = Mint, contentColor = AccentForeground) { Icon(Icons.Default.Add, "Aggiungi") } }
                ) { pad ->
                    Column(Modifier.fillMaxSize().padding(pad)) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 13.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (page in listOf("Da confermare", "Ricorrenze", "Obiettivi", "Report", "Scadenze", "Categorie", "Budget")) IconButton(onClick = { page = "Altro" }) { Icon(Icons.Default.ArrowBack, "Indietro", tint = Muted) }
                                Column { Text("FINANZE PERSONALI", color = Mint, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.8.sp); Text(page, fontSize = 24.sp, fontWeight = FontWeight.Bold) }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                listOf("EUR", "USD").forEach { currency -> FilterChip(selected = displayCurrency == currency, onClick = { displayCurrency = currency; context.getSharedPreferences("finance_display", 0).edit().putString("currency", currency).apply() }, label = { Text(currency) }, modifier = Modifier.padding(end = 4.dp)) }
                                if (loading || fxLoading) CircularProgressIndicator(Modifier.size(18.dp), color = Mint, strokeWidth = 2.dp)
                                IconButton(onClick = { refresh(); scope.launch { runCatching { fetchFxQuote() }.onSuccess { quote -> fxQuote = quote; fxPrefs.edit().putString("eur_usd", quote.eurToUsd.toString()).putString("date", quote.date).putLong("saved_at", System.currentTimeMillis()).apply() } } }) { Icon(Icons.Default.Sync, "Sincronizza e aggiorna cambio", tint = Muted) }
                                IconButton(onClick = { scope.launch { repo.logout(session); session = null; data = FinanceData(); SpendingWidget.save(context, null) } }) { Icon(Icons.Default.Logout, "Esci", tint = Muted) }
                            }
                        }
                        if (fxQuote != null) Text("Cambio di riferimento · 1 EUR = ${String.format(Locale.ITALY, "%.4f", fxQuote!!.eurToUsd)} USD · ${fxQuote!!.date}", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(start = 20.dp, bottom = 4.dp))
                        else if (hasUnavailableFx) NoticeCard("Cambio online non disponibile. I riepiloghi in valuta mista sono sospesi; gli importi dei singoli conti restano nella loro valuta.", true) { }
                        if (error.isNotBlank()) NoticeCard(error, true) { error = "" }
                        if (banner.isNotBlank()) NoticeCard(banner, false) { banner = "" }
                        when (page) {
                            "Panoramica" -> Dashboard(data, computed, displayCurrency, hasUnavailableFx, Modifier.weight(1f), onOpen = { page = it }, onRefresh = { refresh() }, budgets = budgetLines, pendingPayments = payments.size)
                            "Da confermare" -> PaymentList(payments, data, inbox, loading, Modifier.weight(1f), onEdit = { editPayment(it) },
                                onIgnore = { inbox.mark(it.id, PaymentStatus.IGNORED); PaymentNotifications.dismiss(context, it.id) },
                                onAdd = { chosen ->
                                    val active = session
                                    if (active != null) scope.launch {
                                        loading = true; error = ""; banner = ""
                                        var done = 0; var message = ""
                                        runCatching {
                                            for ((event, planned) in chosen) {
                                                message = confirmPayment(repo, active, inbox, event, data, planned?.rule?.s("id"), planned?.rule?.s("next_due"))
                                                PaymentNotifications.dismiss(context, event.id); done++
                                            }
                                        }.onFailure { error = it.message ?: "Salvataggio non riuscito." }
                                        if (done > 0) {
                                            banner = if (chosen.size == 1) message else "$done pagamenti aggiunti."
                                            runCatching { repo.load(active) }.onSuccess { data = it }.onFailure { error = "Salvato, ma i dati non sono aggiornati: tocca Sincronizza." }
                                        }
                                        loading = false
                                    }
                                })
                            "Movimenti" -> MovementList(data, movementFilters, { movementFilters = it }, Modifier.weight(1f), onEdit = { editingRecord = it; form = "Movimenti" }, onDelete = { deleteMovement(it) }, onReceipt = { showReceipt(it.s("receipt_path"), it.s("description")) })
                            "Conti" -> AccountList(data, Modifier.weight(1f), onAlign = { alignError = ""; aligningAccount = it }, onEdit = { editingRecord = it; form = "Conti" }, onDelete = { pendingDelete = DeleteTarget("accounts", it) })
                            else -> OtherPages(page, data, displayCurrency, fxQuote, hasUnavailableFx, Modifier.weight(1f), onPage = { page = it }, onAddSaving = { savingGoal = it; savingAmount = "" }, onEdit = { table, item -> editingRecord = item; form = when (table) { "recurring_rules" -> "Ricorrenze"; "savings_goals" -> "Obiettivi"; "budgets" -> "Budget"; else -> "Categorie" } }, onDelete = { table, item -> pendingDelete = DeleteTarget(table, item) }, onAccentChange = { hex -> accentHexSetting = hex; accentPrefs.edit().putString("accent_hex", hex).apply(); SpendingWidget.render(context) }, biometricEnabled = biometricEnabled, onBiometricChange = { setBiometric(it) }, budgetLines = budgetLines, onRestartTour = { tourStep = 0 }, onSettle = { settleError = ""; settlingRule = it })
                        }
                    }
                }
                    // Guida interattiva: sopra a tutta la schermata, illumina gli elementi segnati con tourTarget().
                    tourStep?.let { index ->
                        TourOverlay(ANDROID_TOUR[index], index, ANDROID_TOUR.size, tourTargets,
                            onBack = { tourStep = (index - 1).coerceAtLeast(0) },
                            onNext = { if (index == ANDROID_TOUR.lastIndex) finishTour() else tourStep = index + 1 },
                            onSkip = { finishTour() })
                    }
                } }
                LaunchedEffect(paymentToOpen.value, ready) {
                    val id = paymentToOpen.value ?: return@LaunchedEffect
                    if (!ready) return@LaunchedEffect
                    paymentToOpen.value = null
                    page = "Da confermare"
                    // Una ricorrenza prevista o un possibile doppione si scelgono dall'elenco.
                    val event = inbox.find(id)?.takeIf { it.status == PaymentStatus.PENDING } ?: return@LaunchedEffect
                    val account = revolutAccount(data, inbox.accountId) ?: return@LaunchedEffect
                    if (proposePayment(event, data, account.s("id"), inbox.learned) is PaymentProposal.New) editPayment(event)
                }
                if (form != null) EntryDialog(form!!, data, editingRecord, onDismiss = { form = null; editingRecord = null; editingPayment = null }, onReceiptChange = { pendingReceipt = it }, onViewReceipt = { showReceipt(it, editingRecord?.s("description").orEmpty()) }, onSave = { table, id, values ->
                    val active = session ?: return@EntryDialog
                    val receipt = if (table == "transactions") pendingReceipt else ReceiptChange()
                    val oldReceipt = editingRecord?.s("receipt_path").orEmpty().takeIf { table == "transactions" && it.isNotEmpty() }
                    pendingReceipt = ReceiptChange()
                    val payment = editingPayment
                    if (payment != null) {
                        values.addProperty("external_id", PAYMENT_ID_PREFIX + payment.id)
                        values.addProperty("source_label", paymentSourceLabel(payment, data))
                    }
                    scope.launch {
                        loading = true
                        var uploaded: String? = null
                        runCatching {
                            // Prima si carica la foto nuova, poi si salva il movimento che la indica.
                            receipt.newPhoto?.let { photo -> newReceiptPath(active.userId).also { path -> repo.uploadReceipt(active, path, photo); uploaded = path; values.addProperty("receipt_path", path) } }
                            if (receipt.remove) values.add("receipt_path", JsonNull.INSTANCE)
                            if (payment != null) {
                                repo.insertPayment(active, values)
                                inbox.learn(payment, values.s("category")); inbox.mark(payment.id, PaymentStatus.ADDED); PaymentNotifications.dismiss(context, payment.id)
                            } else if (id == null) repo.insert(active, table, values)
                            else {
                                repo.update(active, table, id, values)
                                // Ricorrenze: i movimenti già registrati non si toccano, la modifica vale dalle prossime volte.
                            }
                            // Il file sostituito o rimosso non serve più.
                            if (oldReceipt != null && receipt.changed) runCatching { repo.deleteReceipt(active, oldReceipt) }
                            repo.load(active)
                        }
                            .onSuccess { data = it; banner = if (id == null) "Salvato e sincronizzato." else "Modifiche salvate."; form = null; editingRecord = null; editingPayment = null }
                            .onFailure { failure ->
                                uploaded?.let { path -> runCatching { repo.deleteReceipt(active, path) } }
                                error = failure.message ?: "Salvataggio non riuscito."
                            }
                        loading = false
                    }
                })
                receiptViewer?.let { (title, image) ->
                    AlertDialog(onDismissRequest = { receiptViewer = null }, containerColor = Panel,
                        title = { Text(title.ifBlank { "Scontrino" }, fontWeight = FontWeight.Bold) },
                        text = { Image(image, "Foto dello scontrino", Modifier.fillMaxWidth().heightIn(max = 520.dp), contentScale = ContentScale.Fit) },
                        confirmButton = { TextButton(onClick = { receiptViewer = null }) { Text("Chiudi", color = Mint) } })
                }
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
                aligningAccount?.let { account ->
                    AlignBalanceDialog(data, account, loading, alignError, onDismiss = { aligningAccount = null }, onSave = { actual ->
                        val active = session ?: return@AlignBalanceDialog
                        scope.launch {
                            loading = true; alignError = ""
                            runCatching {
                                // Rilegge prima i dati: conta anche ciò che è stato inserito da un altro dispositivo.
                                val fresh = repo.load(active)
                                val payload = adjustmentPayload(fresh, account.s("id"), actual)
                                if (payload == null) fresh else { repo.insert(active, "transactions", payload); repo.load(active) }
                            }
                                .onSuccess { data = it; aligningAccount = null; banner = "Saldo di “${account.s("name")}” allineato a ${money(actual, account.s("currency", "EUR"))}." }
                                .onFailure { alignError = it.message ?: "Salvataggio non riuscito." }
                            loading = false
                        }
                    })
                }
                settlingRule?.let { rule ->
                    SettleRecurringDialog(data, rule, loading, settleError, onDismiss = { settlingRule = null }, onSave = { choice ->
                        val active = session ?: return@SettleRecurringDialog
                        scope.launch {
                            loading = true; settleError = ""
                            runCatching { repo.settleRecurring(active, rule, choice) }
                                .onSuccess { next ->
                                    settlingRule = null; banner = settleMessage(rule, choice, next)
                                    // Il salvataggio è riuscito: se fallisce solo la rilettura, non va ripetuto.
                                    runCatching { repo.load(active) }.onSuccess { data = it }.onFailure { error = "Salvato, ma i dati non sono aggiornati: tocca Sincronizza." }
                                }
                                .onFailure { settleError = it.message ?: "Salvataggio non riuscito." }
                            loading = false
                        }
                    })
                }
                if (savingGoal != null) AlertDialog(
                    onDismissRequest = { savingGoal = null }, containerColor = Panel,
                    title = { Text("Aggiungi ai risparmi") },
                    text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { Text("Segna quanto hai messo da parte. Non sposta soldi dai conti e non cambia il saldo.", color = Muted, fontSize = 13.sp); OutlinedTextField(savingAmount, { savingAmount = it }, Modifier.fillMaxWidth(), label = { Text("Quota da accantonare") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true) } },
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
