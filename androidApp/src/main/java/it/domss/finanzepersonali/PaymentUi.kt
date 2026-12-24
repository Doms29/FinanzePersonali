package it.domss.finanzepersonali

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val Warning = Color(0xFFFFD08A)

/** Elenco "Da confermare": i pagamenti letti dalle notifiche di Revolut che aspettano una risposta. */
@Composable internal fun PaymentList(events: List<PaymentEvent>, data: FinanceData, inbox: PaymentInbox, busy: Boolean, modifier: Modifier,
    onAdd: (List<Pair<PaymentEvent, PaymentProposal.Planned?>>) -> Unit, onEdit: (PaymentEvent) -> Unit, onIgnore: (PaymentEvent) -> Unit) {
    if (events.isEmpty()) { EmptyState("Niente da confermare", if (inbox.enabled) "I prossimi pagamenti Revolut appariranno qui." else "Attiva “Pagamenti Revolut” nella pagina Altro.", modifier); return }
    val account = revolutAccount(data, inbox.accountId)
    val proposals = remember(events, data) { events.associate { it.id to account?.let { a -> proposePayment(it, data, a.s("id"), inbox.learned) } } }
    val simple = events.filter { proposals[it.id] is PaymentProposal.New }
    LazyColumn(modifier, contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (account == null) item { Text("Scegli prima il conto in Altro → Pagamenti Revolut.", color = Warning, fontSize = 13.sp) }
        if (simple.size > 1) item { Button(onClick = { onAdd(simple.map { it to null }) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text(if (simple.size == events.size) "Aggiungi tutti (${simple.size})" else "Aggiungi i ${simple.size} senza dubbi") } }
        items(events, key = { it.id }) { event ->
            val proposal = proposals[event.id]
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(17.dp)) {
                Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text(event.merchant, fontWeight = FontWeight.SemiBold); Text(formatDate(event.date) + (event.pocket?.let { " · $it" } ?: ""), color = Muted, fontSize = 12.sp) }
                        Text(signedAmount(event.type, money(event.amount, event.currency)), color = if (event.type == "income") Mint else Color(0xFFFF8288), fontWeight = FontWeight.Bold)
                    }
                    Text(proposalText(event, proposal), color = if (proposal is PaymentProposal.Duplicate) Warning else Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                    if (proposal is PaymentProposal.Planned) {
                        TextButton(onClick = { onAdd(listOf(event to proposal)) }, enabled = !busy) { Text("Sì, è questa", color = Mint) }
                        Row { TextButton(onClick = { onAdd(listOf(event to null)) }, enabled = !busy) { Text("No, è un’altra") }; TextButton(onClick = { onIgnore(event) }, enabled = !busy) { Text("Ignora", color = Muted) } }
                    } else Row {
                        TextButton(onClick = { onAdd(listOf(event to null)) }, enabled = !busy && account != null) { Text("Aggiungi", color = Mint) }
                        TextButton(onClick = { onEdit(event) }, enabled = !busy) { Text("Modifica") }
                        TextButton(onClick = { onIgnore(event) }, enabled = !busy) { Text(if (proposal is PaymentProposal.Duplicate) "C’è già" else "Ignora", color = Muted) }
                    }
                }
            }
        }
    }
}

@Composable internal fun PendingPaymentsCard(count: Int, onOpen: () -> Unit) {
    Card(onClick = onOpen, colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Inbox, null, tint = Mint); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) { Text(if (count == 1) "1 pagamento da confermare" else "$count pagamenti da confermare", fontWeight = FontWeight.SemiBold); Text("Letti dalle notifiche di Revolut", color = Muted, fontSize = 12.sp) }
            Icon(Icons.Default.ChevronRight, null, tint = Muted)
        }
    }
}

private fun openListenerSettings(context: Context) {
    val component = ComponentName(context, RevolutListenerService::class.java).flattenToString()
    val general = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
    val detail = if (Build.VERSION.SDK_INT >= 30) Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component) else general
    runCatching { context.startActivity(detail) }.onFailure { runCatching { context.startActivity(general) } }
}

/** Attivazione della lettura delle notifiche di Revolut, con spiegazione prima del permesso. */
@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun PaymentSettingsCard(data: FinanceData) {
    val context = LocalContext.current
    val inbox = remember { PaymentInbox(context) }
    var enabled by remember { mutableStateOf(inbox.enabled) }
    var access by remember { mutableStateOf(PaymentNotifications.hasAccess(context)) }
    var last by remember { mutableStateOf(inbox.lastRead) }
    var account by remember { mutableStateOf(inbox.accountId) }
    var explaining by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    var canNotify by remember { mutableStateOf(FinanceNotifications.hasPermission(context)) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { canNotify = it; if (!access) openListenerSettings(context) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { access = PaymentNotifications.hasAccess(context); last = inbox.lastRead; canNotify = FinanceNotifications.hasPermission(context) }
    val target = revolutAccount(data, account)

    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Default.Bolt, null, tint = Mint)
                Column(Modifier.weight(1f)) { Text("Pagamenti Revolut", fontSize = 16.sp, fontWeight = FontWeight.SemiBold); Text("Legge le notifiche di Revolut e ti chiede se aggiungere il movimento", color = Muted, fontSize = 12.sp) }
                Switch(enabled, { if (it) explaining = true else { inbox.setEnabled(false); enabled = false } }, colors = SwitchDefaults.colors(checkedThumbColor = AccentForeground, checkedTrackColor = Mint))
            }
            if (enabled) {
                Box {
                    OutlinedButton(onClick = { choosing = true }, modifier = Modifier.fillMaxWidth()) { Text("Registra su: ${target?.s("name") ?: "scegli il conto"}", modifier = Modifier.weight(1f)); Icon(Icons.Default.ArrowDropDown, null) }
                    DropdownMenu(choosing, { choosing = false }) { data.accounts.forEach { a -> DropdownMenuItem(text = { Text("${a.s("name")} · ${a.s("currency", "EUR")}") }, onClick = { account = a.s("id"); inbox.accountId = account; choosing = false }) } }
                }
                if (!access) {
                    Text("Manca il permesso di leggere le notifiche. Se l’interruttore è grigio: Dettagli app → menu ⋮ in alto → “Consenti impostazioni con restrizioni”, poi riprova.", color = Warning, fontSize = 13.sp)
                    OutlinedButton(onClick = { openListenerSettings(context) }, modifier = Modifier.fillMaxWidth()) { Text("Dai il permesso") }
                    TextButton(onClick = { runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) } }, modifier = Modifier.fillMaxWidth()) { Text("Dettagli app") }
                } else Text(last?.let { (at, known) -> "Attivo · ultima notifica Revolut: ${Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd/MM HH:mm"))}, ${if (known) "riconosciuta" else "ignorata"}" } ?: "Attivo · nessuna notifica Revolut letta finora", color = Mint, fontSize = 12.sp)
                if (!canNotify) Text("Le notifiche di questa app sono disattivate: i pagamenti compariranno solo in “Da confermare”.", color = Warning, fontSize = 12.sp)
            }
        }
    }
    if (explaining) AlertDialog(onDismissRequest = { explaining = false }, containerColor = Panel, title = { Text("Prima di attivare", fontWeight = FontWeight.Bold) },
        text = { Text("Android dà questo permesso per le notifiche di tutte le app. Finanze Personali guarda solo quelle di Revolut e scarta subito le altre.\n\nLa lettura avviene sul telefono: il testo e il saldo non vengono salvati né inviati. Al tuo account arrivano solo i movimenti che confermi.\n\nRevolut deve essere in inglese.") },
        confirmButton = { TextButton(onClick = {
            explaining = false; inbox.setEnabled(true); enabled = true
            if (account == null) target?.let { account = it.s("id"); inbox.accountId = account }
            PaymentNotifications.reconnect(context)
            if (!canNotify && Build.VERSION.SDK_INT >= 33) permission.launch(android.Manifest.permission.POST_NOTIFICATIONS) else if (!access) openListenerSettings(context)
        }) { Text("Continua", color = Mint) } },
        dismissButton = { TextButton(onClick = { explaining = false }) { Text("Annulla", color = Muted) } })
}
