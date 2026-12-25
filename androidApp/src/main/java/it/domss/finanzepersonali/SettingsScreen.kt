package it.domss.finanzepersonali

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private fun tint(hex: Long) = Color(hex)

@Composable internal fun SettingsScreen(app: AppModel, bottom: Dp, onTour: () -> Unit) {
    val data = app.data
    var leaving by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, bottom), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Panel(padding = 12.dp) {
            ListRow("Aspetto", "Tema, nero OLED, colori, widget", icon = Icons.Default.Palette, iconColor = tint(0xFFA657D8), chevron = true, onClick = { app.open(Page.LOOK) }); RowDivider()
            ListRow("Pagamenti Revolut", if (app.inbox.enabled) "Attivi: letti dalle notifiche" else "Leggi i pagamenti dalle notifiche", icon = Icons.Default.NotificationsActive, iconColor = tint(0xFF3F8CF0), chevron = true, onClick = { app.open(Page.REVOLUT) }); RowDivider()
            ListRow("Avvisi", "Scadenze, saldo, budget e contanti", icon = Icons.Default.Notifications, iconColor = tint(0xFFE5484D), chevron = true, onClick = { app.open(Page.ALERTS) }); RowDivider()
            ListRow("Sicurezza", "Sblocco con impronta o volto", icon = Icons.Default.Fingerprint, iconColor = tint(0xFF35A35A), chevron = true, onClick = { app.open(Page.SECURITY) })
        } }
        item { Panel(padding = 12.dp) {
            ListRow("Conti", if (data.accounts.size == 1) "1 conto" else "${data.accounts.size} conti", icon = Icons.Default.AccountBalanceWallet, iconColor = tint(0xFF2BA6A0), chevron = true, onClick = { app.open(Page.ACCOUNTS) }); RowDivider()
            ListRow("Categorie", "${data.categories.count { it.s("parent_id").isEmpty() }} principali, ${data.categories.count { it.s("parent_id").isNotEmpty() }} sottocategorie", icon = Icons.Default.Sell, iconColor = tint(0xFFE8833A), chevron = true, onClick = { app.open(Page.CATEGORIES) }); RowDivider()
            ListRow("Cestino", if (data.trash.isEmpty()) "Vuoto" else if (data.trash.size == 1) "1 movimento recuperabile" else "${data.trash.size} movimenti recuperabili", icon = Icons.Default.DeleteOutline, iconColor = tint(0xFF6B7A90), chevron = true, onClick = { app.open(Page.TRASH) }); RowDivider()
            ListRow("Backup", "Salva una copia dei tuoi dati", icon = Icons.Default.Backup, iconColor = tint(0xFF7A6CF0), chevron = true, onClick = { app.open(Page.BACKUP) })
        } }
        item { Panel(padding = 12.dp) {
            ListRow("Aggiornamenti", "Versione ${BuildConfig.VERSION_NAME} e novità", icon = Icons.Default.SystemUpdate, iconColor = tint(0xFFC08A1E), chevron = true, onClick = { app.open(Page.UPDATES) }); RowDivider()
            ListRow("Guida", "Rivedi il giro dell’app", icon = Icons.Default.School, iconColor = tint(0xFF3F8CF0), chevron = true, onClick = onTour); RowDivider()
            ListRow("Esci dall’account", icon = Icons.AutoMirrored.Filled.Logout, iconColor = tint(0xFFE5484D), onClick = { leaving = true })
        } }
    }
    val waiting = data.transactions.count(::isPending)
    if (leaving) AlertDialog({ leaving = false }, { TextButton({ leaving = false; app.signOut() }) { Text("Esci", color = Danger) } }, dismissButton = { TextButton({ leaving = false }) { Text("Annulla", color = Muted) } }, containerColor = Panel, title = { Text("Uscire dall’account?") },
        text = { Text(if (waiting > 0) "Attenzione: ${if (waiting == 1) "1 movimento non è ancora stato inviato" else "$waiting movimenti non sono ancora stati inviati"} e andrebbe perso. Collegati a internet e aggiorna prima di uscire." else "I tuoi dati restano nell’account: li ritrovi al prossimo accesso.") })
}

@Composable internal fun LookScreen(app: AppModel, look: Look, onLook: (Look) -> Unit, bottom: Dp) {
    val scope = rememberCoroutineScope()
    var accent by remember { mutableStateOf(false) }
    fun change(next: Look) { onLook(next); scope.launch { FinanceWidgets.redraw(app.context) } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, bottom), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Panel {
            PanelTitle("Tema")
            Choices(listOf("dark" to "Scuro", "light" to "Chiaro", "system" to "Come il telefono"), look.mode) { change(look.copy(mode = it)) }
            SwitchLine("Nero OLED", if (look.mode == "light") "Funziona con il tema scuro" else "Sfondo nero puro: quei punti dello schermo restano spenti", look.oled, enabled = look.mode != "light") { change(look.copy(oled = it)) }
            SwitchLine("Colori del telefono", if (dynamicColorsAvailable) "Segue i colori dello sfondo che hai scelto" else "Serve Android 12 o più recente", look.dynamic && dynamicColorsAvailable, enabled = dynamicColorsAvailable) { change(look.copy(dynamic = it)) }
            val own = !(look.dynamic && dynamicColorsAvailable)
            ListRow("Colore d’accento", if (own) "Pulsanti e dettagli" else "Ora decide il telefono", onClick = if (own) ({ accent = true }) else null, trailing = { Box(Modifier.size(28.dp).clip(CircleShape).background(Mint)) })
            SwitchLine("Vibrazioni e movimenti", "Un colpetto quando salvi, cifre che scorrono", look.effects) { change(look.copy(effects = it)) }
        } }
        item { Panel {
            PanelTitle("Importi")
            SwitchLine("Nascondi gli importi", "Come l’occhio in alto", hideAmountsState.value) { app.hideAmounts(it) }
            Text("Valuta dei totali", Modifier.padding(top = 8.dp), color = Muted, fontSize = 14.sp)
            Choices(listOf("EUR" to "Euro", "USD" to "Dollari"), app.currency) { app.showIn(it) }
            app.quote?.let { Text("1 € = ${String.format(java.util.Locale.ITALY, "%.4f", it.eurToUsd)} USD, cambio del ${formatDate(it.date)}", color = Muted, fontSize = 13.sp) }
        } }
        item { Panel {
            PanelTitle("Widget")
            Text("Aggiungili alla schermata del telefono e scegli quali mostrano le cifre.", color = Muted, fontSize = 14.sp)
            val manager = remember { AppWidgetManager.getInstance(app.context) }
            WidgetKind.entries.forEach { kind ->
                var hidden by remember { mutableStateOf(FinanceWidgets.hidden(app.context, kind)) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { SwitchLine(kind.title, if (hidden) "Cifre coperte" else "Cifre visibili", !hidden) { hidden = !it; FinanceWidgets.hide(app.context, kind, hidden); scope.launch { FinanceWidgets.redraw(app.context) } } }
                    if (manager?.isRequestPinAppWidgetSupported == true) IconButton({ manager.requestPinAppWidget(ComponentName(app.context, kind.receiver), null, null) }) { Icon(Icons.Default.AddToHomeScreen, "Aggiungi ${kind.title} alla schermata", tint = Mint) }
                }
            }
            if (app.data.budgets.isNotEmpty()) {
                var chosen by remember { mutableStateOf(FinanceWidgets.budget(app.context).orEmpty()) }
                Spacer(Modifier.height(8.dp))
                Dropdown("Budget nel widget", listOf("" to "Il più vicino al limite") + app.data.budgets.map { b -> b.s("id") to (app.data.categories.firstOrNull { it.s("id") == b.s("category_id") }?.s("name") ?: "Budget") }, chosen) { chosen = it; FinanceWidgets.chooseBudget(app.context, it.ifEmpty { null }); scope.launch { FinanceWidgets.redraw(app.context) } }
            }
            if (Build.VERSION.SDK_INT >= 24) Text("C’è anche il tasto “Nuova spesa” per la tendina: abbassala, tocca la matita e trascinalo tra i tuoi.", Modifier.padding(top = 10.dp), color = Muted, fontSize = 14.sp)
        } }
    }
    if (accent) AccentColorDialog(look.accentHex, { accent = false }) { change(look.copy(accentHex = it)); accent = false }
}

@Composable internal fun AccountsScreen(app: AppModel, bottom: Dp) = LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, bottom), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    val data = app.data
    item { FilledTonalButton({ app.editor = Editor.Account(null) }, Modifier.fillMaxWidth().height(50.dp)) { Icon(Icons.Default.Add, null); Text("  Aggiungi un conto") } }
    data.accounts.forEach { a -> item(key = a.s("id")) {
        Panel(padding = 12.dp) {
            ListRow(a.s("name"), a.s("notes").ifBlank { "Saldo iniziale ${cash(a.d("opening_balance"), a.s("currency", "EUR"))}" }, cash(accountBalance(data, a), a.s("currency", "EUR")), icon = accountIcon(a, data), iconColor = Mint.copy(alpha = .85f))
            Row(verticalAlignment = Alignment.CenterVertically) { TextButton({ app.aligning = a.s("id") }) { Icon(Icons.Default.Balance, null, Modifier.size(18.dp)); Text(" Controlla il saldo") }; Spacer(Modifier.weight(1f)); RecordActions({ app.editor = Editor.Account(a) }, { app.deleting = DeleteTarget("accounts", a) }) }
        }
    } }
}

@Composable internal fun CardsScreen(bottom: Dp, content: @Composable ColumnScope.() -> Unit) = LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, bottom)) { item { Column(verticalArrangement = Arrangement.spacedBy(12.dp), content = content) } }
