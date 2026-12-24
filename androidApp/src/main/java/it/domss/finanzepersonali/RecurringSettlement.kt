package it.domss.finanzepersonali

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.JsonObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * "Già ricevuto / Già pagato": ricorrenze gestite in anticipo (es. stipendio arrivato prima delle feste).
 * Il lavoro lo fa il server (funzione SQL settle_recurring_occurrence).
 * Stesse regole del sito (src/lib/recurringSettlement.ts), verificate da shared-tests/upcoming-rules.json.
 */
internal fun settleLabel(type: String): String = when (type) { "income" -> "Già ricevuto"; "expense" -> "Già pagato"; else -> "Già fatto" }

/** Per quanti giorni prima "Allinea saldo" avvisa che una ricorrenza sta per essere aggiunta. */
internal const val UPCOMING_DAYS = 10L

/** Ricorrenze attive che toccano il conto nei prossimi giorni (oggi escluso), dalla più vicina. */
internal fun upcomingRules(rules: List<JsonObject>, accountId: String, today: LocalDate = LocalDate.now()): List<JsonObject> {
    val last = today.plusDays(UPCOMING_DAYS).toString()
    return rules.filter { it.b("active") && it.s("next_due") > today.toString() && it.s("next_due") <= last && (it.s("account_id") == accountId || it.s("to_account_id") == accountId) }
        .sortedBy { it.s("next_due") }
}

/** Cosa fare con la prossima data: movimento da aggiungere con data e importo reali, oppure solo da saltare. */
internal sealed interface SettleChoice {
    data class Record(val date: LocalDate, val amount: Double) : SettleChoice
    data object Skip : SettleChoice
}

/** Parametri per il server. La data prevista ("p_due") impedisce i doppioni. */
internal fun settlePayload(rule: JsonObject, choice: SettleChoice): JsonObject = json(
    "p_rule_id" to rule.s("id"), "p_due" to rule.s("next_due"), "p_record" to (choice is SettleChoice.Record),
    "p_date" to (choice as? SettleChoice.Record)?.date?.toString(), "p_amount" to (choice as? SettleChoice.Record)?.amount,
)

/** Avviso dopo il salvataggio; [next] null = la ricorrenza è finita. */
internal fun settleMessage(rule: JsonObject, choice: SettleChoice, next: String?): String =
    "${rule.s("description")}: ${if (choice is SettleChoice.Record) "movimento aggiunto" else "questa volta non verrà aggiunto"}. " +
        if (next != null) "Prossima data: ${formatDate(next)}." else "La ricorrenza è finita."

/** Finestra "Già ricevuto / Già pagato": aggiunge ora il movimento oppure salta solo questa volta. */
@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun SettleRecurringDialog(data: FinanceData, rule: JsonObject, busy: Boolean, error: String, onDismiss: () -> Unit, onSave: (SettleChoice) -> Unit) {
    val currency = currencyForAccount(data, rule.s("account_id").ifBlank { null }, rule.s("currency", "EUR"))
    val today = LocalDate.now()
    var record by remember(rule) { mutableStateOf<Boolean?>(null) }
    var date by remember(rule) { mutableStateOf(today) }
    var amount by remember(rule) { mutableStateOf(plainAmountText(rule.d("amount")).replace('.', ',')) }
    var pickingDate by remember { mutableStateOf(false) }
    val value = parseBalance(amount)?.takeIf { it > 0 }
    val next = runCatching { nextRecurringDate(LocalDate.parse(rule.s("next_due")), rule.s("frequency"), rule.s("day_of_month").toIntOrNull(), rule.s("interval_count").toDoubleOrNull()?.toInt()) }.getOrNull()
    val finished = next != null && rule.s("end_date").isNotBlank() && next.toString() > rule.s("end_date")

    @Composable fun Choice(selected: Boolean, title: String, detail: String, onClick: () -> Unit) {
        Surface(color = Ink, shape = RoundedCornerShape(12.dp)) {
            Row(Modifier.fillMaxWidth().selectable(selected, enabled = !busy, role = Role.RadioButton, onClick = onClick).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected, onClick = null, colors = RadioButtonDefaults.colors(selectedColor = Mint)); Spacer(Modifier.width(10.dp))
                Column { Text(title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp); Text(detail, color = Muted, fontSize = 12.sp) }
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() }, containerColor = Panel,
        title = { Text("${settleLabel(rule.s("type"))} · ${rule.s("description")}", fontWeight = FontWeight.Bold, fontSize = 20.sp) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Previsto il ${formatDate(rule.s("next_due"))}: ${money(rule.d("amount"), currency)}. È già nel saldo che vedi nell’app?", color = Muted, fontSize = 13.sp)
                Choice(record == true, "No, aggiungilo adesso", "Crea il movimento e aggiorna il saldo.") { record = true }
                if (record == true) {
                    OutlinedButton(onClick = { pickingDate = true }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.CalendarMonth, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Data reale: ${formatDate(date.toString())}") }
                    OutlinedTextField(amount, { amount = it }, Modifier.fillMaxWidth(), label = { Text("Importo reale ($currency)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), isError = value == null, singleLine = true)
                }
                Choice(record == false, "Sì, è già nel mio saldo", "Non aggiunge nulla: salta solo questa volta.") { record = false }
                Text(if (finished) "Era l’ultima volta prevista." else next?.let { "La prossima volta resta prevista il ${formatDate(it.toString())}." }.orEmpty(), color = Muted, fontSize = 13.sp)
                if (error.isNotBlank()) Text(error, color = Color(0xFFFF8288), fontSize = 13.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = { if (record == true) value?.let { onSave(SettleChoice.Record(date, it)) } else onSave(SettleChoice.Skip) }, enabled = !busy && (record == false || record == true && value != null)) { Text(if (busy) "Salvataggio…" else "Conferma") }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("Annulla", color = Muted) } },
    )
    if (pickingDate) {
        val picker = rememberDatePickerState(
            initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = !Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate().isAfter(today)
            },
        )
        DatePickerDialog(onDismissRequest = { pickingDate = false },
            confirmButton = { TextButton(onClick = { picker.selectedDateMillis?.let { date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }; pickingDate = false }) { Text("OK") } },
            dismissButton = { TextButton(onClick = { pickingDate = false }) { Text("Annulla", color = Muted) } }) { DatePicker(picker) }
    }
}

/** Una ricorrenza negli elenchi "Ricorrenze" e "Scadenze", con "Già ricevuto" se è attiva. */
@Composable internal fun RecurringRow(rule: JsonObject, data: FinanceData, showInterval: Boolean, onSettle: () -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    val type = rule.s("type")
    val active = rule.b("active")
    val subtitle = listOfNotNull(
        if (active) null else "In pausa",
        if (showInterval) recurringIntervalLabel(rule.s("frequency"), rule.s("interval_count", "1")) else null,
        if (active) "Prossima data: ${formatDate(rule.s("next_due"))}" else null,
    ).joinToString(" · ")
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(17.dp)) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text(rule.s("description"), fontWeight = FontWeight.SemiBold); Text(subtitle, color = Muted, fontSize = 12.sp) }
                Text(signedAmount(type, money(rule.d("amount"), currencyForAccount(data, rule.s("account_id").ifBlank { null }, rule.s("currency", "EUR")))), color = if (type == "income") Mint else if (type == "expense") Color(0xFFFF8288) else Muted, fontWeight = FontWeight.Bold)
                RecordActions(onEdit, onDelete)
            }
            if (active) TextButton(onClick = onSettle, contentPadding = PaddingValues(horizontal = 4.dp)) { Icon(Icons.Default.DoneAll, null, Modifier.size(18.dp), tint = Mint); Spacer(Modifier.width(8.dp)); Text(settleLabel(type), color = Mint) }
        }
    }
}

internal fun signedAmount(type: String, amount: String): String = (when (type) { "income" -> "+"; "expense" -> "−"; else -> "↔ " }) + amount

internal fun recurringIntervalLabel(frequency: String, count: String): String {
    val one = count == "1"
    return "Ogni $count " + when (frequency) { "weekly" -> if (one) "settimana" else "settimane"; "monthly" -> if (one) "mese" else "mesi"; else -> if (one) "anno" else "anni" }
}

/** Nome leggibile dell'ambito di una categoria. */
internal fun categoryKindLabel(kind: String): String = when (kind) { "income" -> "Entrate"; "expense" -> "Uscite"; "transfer" -> "Giroconti"; else -> "Entrate e uscite" }

/** Titolo della finestra di inserimento, con genere e numero corretti. */
internal fun entryTitle(section: String, isNew: Boolean): String {
    val (name, feminine) = when (section) { "Movimenti" -> "movimento" to false; "Conti" -> "conto" to false; "Ricorrenze" -> "ricorrenza" to true; "Obiettivi" -> "obiettivo" to false; else -> "categoria" to true }
    return if (isNew) "${if (feminine) "Nuova" else "Nuovo"} $name" else "Modifica $name"
}
