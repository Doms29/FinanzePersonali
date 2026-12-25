package it.domss.finanzepersonali

import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.launch

/** Punto dell'app da aprire: arriva da widget, notifiche o tendina. */
internal data class Launch(val where: String, val account: String? = null, val payment: String? = null)

// FragmentActivity (sottoclasse di ComponentActivity) è richiesta da BiometricPrompt.
class MainActivity : FragmentActivity() {
    private val launch = mutableStateOf<Launch?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Mantiene attivo il controllo serale delle notifiche (se l'utente le ha abilitate).
        FinanceNotifications.ensureChannel(this)
        FinanceNotifications.schedule(this, replace = false)
        PaymentNotifications.reconnect(this)
        if (savedInstanceState == null) launch.value = read(intent)
        val repo = SupabaseRepository(this)
        setContent {
            var look by remember { mutableStateOf(Look.load(this)) }
            FinanceTheme(look) {
                val dark = paletteState.value.dark
                LaunchedEffect(dark) { val clear = android.graphics.Color.TRANSPARENT; val style = if (dark) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear); enableEdgeToEdge(style, style) }
                val scope = rememberCoroutineScope()
                val app = remember { AppModel(this, repo, scope) }
                FinanceApp(app, look, { look = it; it.save(this) }, launch)
            }
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); read(intent)?.let { launch.value = it } }

    private fun read(intent: Intent): Launch? = intent.getStringExtra(PaymentNotifications.EXTRA_ID)?.let { Launch("confirm", payment = it) }
        ?: intent.getStringExtra(EXTRA_OPEN)?.let { Launch(it, intent.getStringExtra(EXTRA_ACCOUNT)) }
}

@Composable
internal fun FinanceApp(app: AppModel, look: Look, onLook: (Look) -> Unit, launch: MutableState<Launch?>) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lock = remember { BiometricLock(context) }
    var lockOn by remember { mutableStateOf(lock.enabled) }
    var locked by remember { mutableStateOf(app.session != null && lock.enabled) }
    var lockMessage by remember { mutableStateOf("") }

    // Richiede di nuovo lo sblocco se l'app resta in background oltre RELOCK_AFTER_MS.
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        var stoppedAt = 0L
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) stoppedAt = System.currentTimeMillis()
            if (event == Lifecycle.Event.ON_START && stoppedAt > 0 && app.session != null) {
                if (lock.enabled && System.currentTimeMillis() - stoppedAt > BiometricLock.RELOCK_AFTER_MS) locked = true
                // Nel frattempo un widget o un altro dispositivo può aver aggiunto movimenti.
                else if (!locked) app.refresh()
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    fun usePassword() { app.signOut(); locked = false; lockMessage = "" }
    fun unlock() {
        val activity = context.findFragmentActivity() ?: run { lockMessage = "Impossibile mostrare la richiesta di sblocco."; return }
        val availability = BiometricLock.availability(context)
        if (availability != BiometricAvailability.AVAILABLE) { lockMessage = BiometricLock.availabilityMessage(availability); return }
        lockMessage = ""
        BiometricLock.authenticate(activity, "Sblocca Finanze Personali", "Usa l’impronta o il volto", "Usa email e password", onSuccess = { locked = false; lockMessage = "" }, onUsePassword = { usePassword() }, onError = { lockMessage = it ?: "" })
    }
    fun setLock(wanted: Boolean) {
        app.error = ""; app.banner = ""
        if (!wanted) { lock.enabled = false; lockOn = false; app.banner = "Sblocco con impronta disattivato."; return }
        val availability = BiometricLock.availability(context)
        if (availability != BiometricAvailability.AVAILABLE) { app.error = BiometricLock.availabilityMessage(availability); return }
        BiometricLock.authenticate(context.findFragmentActivity() ?: return, "Attiva lo sblocco con impronta", "Conferma con l’impronta o il volto", "Annulla",
            onSuccess = { lock.enabled = true; lockOn = true; app.banner = "Sblocco attivato: verrà chiesto a ogni apertura." }, onUsePassword = { }, onError = { if (it != null) app.error = it })
    }

    // Pagamenti rilevati o confermati dalla notifica mentre l'app è aperta.
    DisposableEffect(app) {
        var added = app.inbox.addedCount()
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            app.payments = app.inbox.pending()
            val now = app.inbox.addedCount()
            if (now > added && app.session != null) app.refresh()
            added = now
        }
        app.inbox.prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { app.inbox.prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    LaunchedEffect(app.session, locked) { if (app.session == null) app.ready = true else if (!locked) app.refresh() }

    Surface(Modifier.fillMaxSize(), color = Ink, contentColor = OnInk) {
        when {
            app.session == null -> SignIn(app)
            locked -> LockScreen(lockMessage, { unlock() }, { usePassword() })
            else -> Shell(app, look, onLook, launch, lockOn, { setLock(it) })
        }
    }
}

@Composable private fun SignIn(app: AppModel) {
    val scope = rememberCoroutineScope()
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var signup by remember { mutableStateOf(false) }
    fun run(block: suspend () -> Unit) { if (app.loading) return; app.error = ""; app.banner = ""; app.loading = true; scope.launch { runCatching { block() }.onFailure { app.error = it.message ?: "Accesso non riuscito." }; app.loading = false } }
    Box(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
        LoginScreen(email, { email = it }, password, { password = it }, signup, { signup = it }, app.error, app.banner, app.loading, onForgot = {
            if (email.isBlank()) app.error = "Inserisci prima il tuo indirizzo email."
            else run { app.repo.requestPasswordReset(email); app.banner = "Se l’indirizzo è registrato, riceverai un’email per reimpostare la password." }
        }) {
            run {
                if (signup) { app.banner = app.repo.signUp(email, password); app.repo.restoreSession()?.let { app.loading = false; app.session = it } }
                else { val session = app.repo.login(email, password); app.loading = false; app.session = session; password = "" }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun Shell(app: AppModel, look: Look, onLook: (Look) -> Unit, launch: MutableState<Launch?>, lockOn: Boolean, onLock: (Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val data = app.data
    val allowance = remember(data, app.currency, app.quote) { calculateAllowance(data, app.currency, app.quote) }
    val budgets = remember(data, app.quote) { budgetLinesFor(data, LocalDate.now().toString().take(7), app.quote) }
    LaunchedEffect(data, allowance, budgets, app.payments) { if (data.accounts.isNotEmpty()) FinanceWidgets.publish(context, data, allowance, app.currency, budgets) }

    // Guida al primo accesso.
    val targets = remember { TourTargets() }
    var tour by remember { mutableStateOf<Int?>(null) }
    val seen = remember { context.getSharedPreferences("finance_onboarding", 0) }
    LaunchedEffect(app.session, app.ready) {
        val active = app.session ?: return@LaunchedEffect
        if (!app.ready || data.offlineSince != null || seen.getBoolean("done3_${active.userId}", false)) return@LaunchedEffect
        // Chi usava già l'app su questo telefono rivede la guida una volta: con la 3.0 è cambiato tutto.
        if (seen.getBoolean("done_${active.userId}", false)) tour = 0
        else runCatching { app.repo.onboardingDone(active) }.onSuccess { if (it) seen.edit().putBoolean("done3_${active.userId}", true).apply() else tour = 0 }
    }
    LaunchedEffect(tour) { tour?.let { app.open(ANDROID_TOUR[it].page) } }
    fun endTour() { tour = null; app.open(Page.HOME); val active = app.session ?: return; seen.edit().putBoolean("done3_${active.userId}", true).apply(); scope.launch { runCatching { app.repo.markOnboardingDone(active) } } }

    // Widget, notifiche e tendina aprono un punto preciso.
    LaunchedEffect(launch.value, app.ready) {
        val target = launch.value ?: return@LaunchedEffect
        if (!app.ready) return@LaunchedEffect
        launch.value = null
        when (target.where) {
            "entry" -> app.newEntry(EntryDraft(accountId = target.account?.takeIf { id -> app.data.accounts.any { it.s("id") == id } }))
            "confirm" -> {
                app.open(Page.CONFIRM)
                // Una ricorrenza prevista o un possibile doppione si scelgono dall'elenco.
                val event = target.payment?.let(app.inbox::find)?.takeIf { it.status == PaymentStatus.PENDING }
                val account = revolutAccount(app.data, app.inbox.accountId)
                if (event != null && account != null && proposePayment(event, app.data, account.s("id"), app.inbox.learned) is PaymentProposal.New) app.editPayment(event)
            }
            "plan" -> app.openPlan(PlanTab.UPCOMING)
            "budget" -> app.openPlan(PlanTab.BUDGET)
            "cash" -> { app.open(Page.HOME); app.aligning = cashAccount(app.data)?.s("id") }
            else -> app.open(Page.HOME)
        }
    }

    BackHandler(app.canGoBack && app.entry == null) { app.back() }
    CompositionLocalProvider(LocalTourTargets provides targets) {
        Box(Modifier.fillMaxSize()) {
            val haze = rememberHazeState()
            val insets = WindowInsets.systemBars.asPaddingValues()
            val bottom = insets.calculateBottomPadding() + 112.dp
            // Con l'inserimento aperto la pagina sotto non si tocca e non viene letta dai lettori di schermo.
            val covered = if (app.entry != null) Modifier.clearAndSetSemantics { } else Modifier
            Column(covered.fillMaxSize().hazeSource(haze).background(Ink).padding(top = insets.calculateTopPadding())) {
                Header(app)
                if (data.offlineSince != null) Row(Modifier.padding(horizontal = 20.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Default.CloudOff, null, Modifier.size(16.dp), tint = Warning); Text("  Senza internet. ${widgetUpdatedLabel(LocalDateTime.ofInstant(Instant.ofEpochMilli(data.offlineSince), ZoneId.systemDefault()), LocalDateTime.now())}.", color = Muted, fontSize = 13.sp) }
                if (app.error.isNotBlank() && app.entry == null) NoticeCard(app.error, true) { app.error = "" }
                if (app.banner.isNotBlank()) { NoticeCard(app.banner, false) { app.banner = "" }; LaunchedEffect(app.banner) { kotlinx.coroutines.delay(6_000); app.banner = "" } }
                PullToRefreshBox(app.loading, { app.refresh(fx = true) }, Modifier.weight(1f)) {
                    AnimatedContent(app.page, transitionSpec = { if (effectsState.value) fadeIn(tween(180)) togetherWith fadeOut(tween(90)) else fadeIn(snap()) togetherWith fadeOut(snap()) }, label = "pagina") { page ->
                        when (page) {
                            Page.HOME -> HomeScreen(app, allowance, budgets, bottom)
                            Page.MOVEMENTS -> MovementsScreen(app, bottom)
                            Page.PLAN -> PlanScreen(app, budgets, bottom)
                            Page.ANALYSIS -> AnalysisScreen(app, bottom)
                            Page.ACCOUNTS -> AccountsScreen(app, bottom)
                            Page.CONFIRM -> PaymentList(app.payments, data, app.inbox, app.loading, bottom, { app.addPayments(it) }, { app.editPayment(it) }, { app.ignorePayment(it) })
                            Page.CATEGORIES -> CategoriesScreen(app, bottom)
                            Page.ORGANIZE -> OrganizeScreen(app, bottom)
                            Page.TRASH -> TrashScreen(app, bottom)
                            Page.SETTINGS -> SettingsScreen(app, bottom) { tour = 0 }
                            Page.LOOK -> LookScreen(app, look, onLook, bottom)
                            Page.REVOLUT -> CardsScreen(bottom) { PaymentSettingsCard(data) }
                            Page.ALERTS -> CardsScreen(bottom) { NotificationSettingsCard(); Panel { SwitchLine("Controllo dei contanti", "Una volta a settimana la Home chiede se la cifra è giusta", app.cashCheckOn) { app.remindCash(it) } } }
                            Page.SECURITY -> CardsScreen(bottom) { BiometricSettingCard(lockOn, onLock) }
                            Page.BACKUP -> CardsScreen(bottom) { BackupCard(data) }
                            Page.UPDATES -> CardsScreen(bottom) { AppUpdateCenter() }
                        }
                    }
                }
            }
            BottomBar(app, haze, covered.align(Alignment.BottomCenter).padding(bottom = insets.calculateBottomPadding() + 12.dp))
            SnackbarHost(app.snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = bottom)) { Snackbar(it, containerColor = PanelHigh, contentColor = OnInk, actionColor = Mint, dismissActionContentColor = Muted) }

            app.entry?.let { start -> EntryFlow(app, start.draft, start.step) { app.entry = null } }
            tour?.let { index -> TourOverlay(ANDROID_TOUR[index], index, ANDROID_TOUR.size, targets, { tour = (index - 1).coerceAtLeast(0) }, { if (index == ANDROID_TOUR.lastIndex) endTour() else tour = index + 1 }, { endTour() }) }
        }
    }
    Dialogs(app, allowance)
}

@Composable private fun Header(app: AppModel) = Row(Modifier.fillMaxWidth().padding(start = if (app.page.main) 20.dp else 12.dp, end = 16.dp, top = 12.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
    if (!app.page.main) { RoundIcon(Icons.AutoMirrored.Filled.ArrowBack, "Indietro") { app.back() }; Spacer(Modifier.width(12.dp)) }
    Text(app.page.title, Modifier.weight(1f), fontSize = if (app.page.main) 32.sp else 24.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    val hidden = hideAmountsState.value
    RoundIcon(if (hidden) Icons.Default.VisibilityOff else Icons.Default.Visibility, if (hidden) "Mostra gli importi" else "Nascondi gli importi") { app.hideAmounts(!hidden) }
    if (app.page.main) { Spacer(Modifier.width(8.dp)); RoundIcon(Icons.Default.Settings, "Impostazioni", Modifier.tourTarget("settings")) { app.open(Page.SETTINGS) } }
}

/** Barra di vetro sospesa. Prima di Android 12 la sfocatura non c'è e resta semitrasparente. */
@Composable private fun BottomBar(app: AppModel, haze: HazeState, modifier: Modifier) {
    val view = LocalView.current
    val shape = RoundedCornerShape(36.dp)
    val style = remember { HazeBlurStyle { blurRadius(22.dp) } }
    val dark = paletteState.value.dark
    val narrow = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp < 360
    Row(modifier.padding(horizontal = 14.dp).widthIn(max = 520.dp).fillMaxWidth().shadow(if (dark) 0.dp else 10.dp, shape).clip(shape).hazeBlur(HazeInput.Sources(haze), style).background(Panel.copy(alpha = if (android.os.Build.VERSION.SDK_INT >= 31) .62f else .94f)).border(1.dp, OnInk.copy(alpha = .12f), shape).padding(horizontal = 8.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        @Composable fun RowScope.Tab(page: Page, icon: ImageVector) {
            val on = app.page == page
            Column(Modifier.weight(1f).tourTarget("nav:${page.name}").clip(RoundedCornerShape(24.dp)).selectable(on, role = Role.Tab) { view.tick(); app.open(page) }.padding(vertical = 7.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(icon, null, tint = if (on) Mint else Muted); Text(page.title, color = if (on) Mint else Muted, fontSize = if (narrow) 10.sp else 12.sp, softWrap = false, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
            }
        }
        Tab(Page.HOME, Icons.Default.Home); Tab(Page.MOVEMENTS, Icons.AutoMirrored.Filled.ReceiptLong)
        Box(Modifier.padding(horizontal = 4.dp).size(58.dp).tourTarget("plus").clip(RoundedCornerShape(22.dp)).background(Mint).clickable(role = Role.Button) { view.tick(); app.newEntry() }, Alignment.Center) { Icon(Icons.Default.Add, "Registra un movimento", Modifier.size(30.dp), tint = AccentForeground) }
        Tab(Page.PLAN, Icons.Default.CalendarMonth); Tab(Page.ANALYSIS, Icons.Default.PieChart)
    }
}

@Composable private fun Dialogs(app: AppModel, allowance: Allowance) {
    val data = app.data
    fun close() { app.editor = null; app.error = "" }
    when (val e = app.editor) {
        is Editor.Account -> AccountDialog(app, e.item, ::close)
        is Editor.Recurring -> RecurringDialog(app, e.item, ::close)
        is Editor.Goal -> GoalDialog(app, e.item, ::close)
        is Editor.Budget -> BudgetDialog(app, e.item, ::close)
        is Editor.Category -> CategoryDialog(app, e.item, parent = e.parent, onDismiss = ::close)
        is Editor.Debt -> DebtDialog(app, e.item, ::close)
        null -> Unit
    }
    app.deleting?.let { DeleteDialog(it, data, { app.deleting = null }) { target -> app.delete(target) } }
    app.aligning?.let { id -> data.accounts.firstOrNull { it.s("id") == id }?.let { AlignSheet(app, it) { app.aligning = null } } }
    app.settling?.let { SettleRecurringDialog(data, it, app.loading, app.error, { app.settling = null }) { choice -> app.settle(it, choice) } }
    if (app.affording) AffordSheet(app, allowance) { app.affording = false }
    app.saving?.let { goal ->
        var amount by remember { mutableStateOf("") }
        val value = parseBalance(amount)?.takeIf { it > 0 }
        FormDialog("Aggiungi ai risparmi", app.error, app.loading, { app.saving = null }, { app.save("savings_goals", goal.s("id"), json("current_amount" to goal.d("current_amount") + value!!)) { app.saving = null } }, "Aggiungi", value != null) {
            Text("Segna quanto hai messo da parte. Non sposta soldi dai conti e non cambia il saldo.", color = Muted, fontSize = 14.sp); Field("Quanto", amount, true) { amount = it }
        }
    }
    app.receiptView?.let { (title, image) -> AlertDialog({ app.receiptView = null }, { TextButton({ app.receiptView = null }) { Text("Chiudi", color = Mint) } }, containerColor = Panel, title = { Text(title) }, text = { Image(image, "Foto dello scontrino", Modifier.fillMaxWidth().heightIn(max = 520.dp), contentScale = ContentScale.Fit) }) }
}
