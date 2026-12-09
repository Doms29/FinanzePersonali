package it.domss.finanzepersonali

import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.platform.LocalContext
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun BackupCard(data: FinanceData) {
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
internal fun NotificationSettingsCard() {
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
internal fun BiometricSettingCard(enabled: Boolean, onChange: (Boolean) -> Unit) {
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

@Composable internal fun AccentColorDialog(currentHex: String, onDismiss: () -> Unit, onApply: (String) -> Unit) {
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
