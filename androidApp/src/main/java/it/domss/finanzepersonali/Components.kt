package it.domss.finanzepersonali

import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.JsonObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** Colpetto leggero, se l'utente non ha spento gli effetti. */
internal fun View.tick(strong: Boolean = false) {
    if (effectsState.value) performHapticFeedback(if (strong && android.os.Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY)
}

internal fun iconFor(key: String): ImageVector = when (key) {
    "food" -> Icons.Default.Restaurant; "cart" -> Icons.Default.ShoppingCart; "coffee" -> Icons.Default.LocalCafe; "home" -> Icons.Default.Home
    "wifi" -> Icons.Default.Wifi; "bolt" -> Icons.Default.Bolt; "repeat" -> Icons.Default.Repeat; "car" -> Icons.Default.DirectionsCar
    "fuel" -> Icons.Default.LocalGasStation; "parking" -> Icons.Default.LocalParking; "bus" -> Icons.Default.DirectionsBus; "card" -> Icons.Default.CreditCard
    "bank" -> Icons.Default.AccountBalance; "gift" -> Icons.Default.CardGiftcard; "undo" -> Icons.AutoMirrored.Filled.Undo; "people" -> Icons.Default.People
    "game" -> Icons.Default.SportsEsports; "sport" -> Icons.Default.LocalActivity; "health" -> Icons.Default.Favorite; "cut" -> Icons.Default.ContentCut
    "bag" -> Icons.Default.ShoppingBag; "shirt" -> Icons.Default.Checkroom; "device" -> Icons.Default.Devices; "work" -> Icons.Default.Work
    "pet" -> Icons.Default.Pets; "school" -> Icons.Default.School; "baby" -> Icons.Default.ChildFriendly; "flight" -> Icons.Default.Flight
    "music" -> Icons.Default.MusicNote; "tools" -> Icons.Default.Build
    else -> Icons.Default.Sell
}
internal val CATEGORY_ICONS = listOf("tag", "food", "cart", "coffee", "home", "wifi", "bolt", "repeat", "car", "fuel", "parking", "bus", "card", "bank", "gift", "undo", "people", "game", "sport", "health", "cut", "bag", "shirt", "device", "work", "pet", "school", "baby", "flight", "music", "tools")
internal val CATEGORY_COLORS = listOf("#E8833A", "#3F8CF0", "#2BA6A0", "#7A6CF0", "#E0568F", "#A657D8", "#E5484D", "#C08A1E", "#35A35A", "#6B7A90")
private const val UNSET_COLOR = "#9aa7b8"

internal data class CategoryStyle(val icon: ImageVector, val color: Color)

/** Icona e colore: quelli scelti, altrimenti quelli della categoria principale o del catalogo. */
internal fun styleOf(category: JsonObject?, categories: List<JsonObject>): CategoryStyle {
    if (category == null) return CategoryStyle(Icons.Default.Sell, Color(0xFF6B7A90))
    val main = mainCategory(categories, category.s("id")) ?: category
    val catalog = catalogStyle(category.s("name")) ?: catalogStyle(main.s("name"))
    fun chosen(c: JsonObject) = c.s("color").takeUnless { it.isEmpty() || it.equals(UNSET_COLOR, true) }
    return CategoryStyle(
        iconFor(category.s("icon").ifEmpty { catalogStyle(category.s("name"))?.first ?: main.s("icon").ifEmpty { catalog?.first ?: "tag" } }),
        parseAccentColor(chosen(main) ?: chosen(category) ?: catalog?.second ?: "#6B7A90"),
    )
}

internal fun categoryOf(tx: JsonObject, data: FinanceData): JsonObject? =
    data.categories.firstOrNull { it.s("id") == tx.s("category_id") } ?: tx.s("category").takeIf { it.isNotBlank() && tx.s("category_id").isEmpty() }?.let { name -> data.categories.firstOrNull { it.s("name").equals(name, true) } }

@Composable internal fun IconTile(icon: ImageVector, color: Color, size: Dp = 40.dp) = Box(Modifier.size(size).clip(RoundedCornerShape(size * .32f)).background(color), Alignment.Center) { Icon(icon, null, Modifier.size(size * .55f), tint = Color.White) }

@Composable internal fun Panel(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, padding: Dp = 16.dp, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    val colors = CardDefaults.cardColors(containerColor = Panel, contentColor = OnInk)
    if (onClick != null) Card(onClick, modifier.fillMaxWidth(), shape = shape, colors = colors) { Column(Modifier.fillMaxWidth().padding(padding), content = content) }
    else Card(modifier.fillMaxWidth(), shape = shape, colors = colors) { Column(Modifier.fillMaxWidth().padding(padding), content = content) }
}

@Composable internal fun PanelTitle(text: String, action: String? = null, onAction: () -> Unit = {}) = Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(text, Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    if (action != null) TextButton(onAction, contentPadding = PaddingValues(horizontal = 8.dp)) { Text(action, color = Mint, fontWeight = FontWeight.SemiBold) }
}

/** Riga di un elenco raggruppato: icona, titolo, dettaglio e valore a destra. */
@Composable internal fun ListRow(title: String, detail: String? = null, value: String? = null, valueColor: Color = OnInk, icon: ImageVector? = null, iconColor: Color = PanelHigh, onClick: (() -> Unit)? = null, chevron: Boolean = false, trailing: (@Composable () -> Unit)? = null) {
    Row((if (onClick != null) Modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick) else Modifier).fillMaxWidth().heightIn(min = 54.dp).padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { IconTile(icon, iconColor); Spacer(Modifier.width(12.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!detail.isNullOrBlank()) Text(detail, color = Muted, fontSize = 13.sp, lineHeight = 17.sp)
        }
        if (value != null) Text(value, Modifier.padding(start = 10.dp), color = valueColor, fontWeight = FontWeight.SemiBold, maxLines = 1)
        trailing?.invoke()
        if (chevron) Icon(Icons.Default.ChevronRight, null, tint = Muted)
    }
}

@Composable internal fun RowDivider(start: Dp = 52.dp) = HorizontalDivider(Modifier.padding(start = start), color = Hairline)

@Composable internal fun SwitchLine(title: String, detail: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Column(Modifier.weight(1f)) { Text(title, fontWeight = FontWeight.Medium); Text(detail, color = Muted, fontSize = 13.sp, lineHeight = 17.sp) }
    Switch(checked, onChange, Modifier.semantics { contentDescription = title }, enabled = enabled, colors = SwitchDefaults.colors(checkedThumbColor = AccentForeground, checkedTrackColor = Mint, uncheckedTrackColor = PanelHigh))
}

/** Scelta tra poche voci affiancate. */
@Composable internal fun <T> Segments(options: List<Pair<T, String>>, selected: T, modifier: Modifier = Modifier, onSelect: (T) -> Unit) {
    val view = androidx.compose.ui.platform.LocalView.current
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Panel).padding(4.dp).selectableGroup()) {
        options.forEach { (value, label) ->
            val on = value == selected
            Box(Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(14.dp)).background(if (on) Mint else Color.Transparent).selectable(on, role = Role.Tab) { view.tick(); onSelect(value) }.padding(horizontal = 4.dp), Alignment.Center) {
                Text(label, color = if (on) AccentForeground else Muted, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1)
            }
        }
    }
}

@Composable internal fun MainButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, busy: Boolean = false, onClick: () -> Unit) = Button(onClick, modifier.fillMaxWidth().height(56.dp), enabled = enabled && !busy, shape = RoundedCornerShape(20.dp), colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = AccentForeground, disabledContainerColor = PanelHigh, disabledContentColor = Muted)) {
    if (busy) CircularProgressIndicator(Modifier.size(22.dp), color = Muted, strokeWidth = 2.dp) else Text(text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
}

@Composable internal fun RoundIcon(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) = Box(modifier.size(44.dp).clip(CircleShape).background(Panel).clickable(role = Role.Button, onClickLabel = label, onClick = onClick), Alignment.Center) { Icon(icon, label, tint = OnInk, modifier = Modifier.size(22.dp)) }

@Composable internal fun Pick(text: String, selected: Boolean, onClick: () -> Unit) = FilterChip(selected, onClick, { Text(text) }, shape = RoundedCornerShape(14.dp),
    colors = FilterChipDefaults.filterChipColors(containerColor = PanelHigh, labelColor = OnInk, selectedContainerColor = Mint, selectedLabelColor = AccentForeground), border = null)

/** Cifra che scorre verso il nuovo valore (ferma se gli effetti sono spenti). */
@Composable internal fun RollingAmount(value: Double?, currency: String, style: TextStyle, color: Color) {
    if (value == null) { Text("—", style = style, color = color); return }
    val shown by animateFloatAsState(value.toFloat(), if (effectsState.value) tween(500) else snap(), label = "importo")
    // A fine corsa si mostra il valore esatto, non quello arrotondato dell'animazione.
    val exact = kotlin.math.abs(shown - value) < .01
    Text(cash(if (exact) value else shown.toDouble(), currency), style = style, color = color, maxLines = 1)
}

/** Calendario per scegliere una data. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun DatePick(initial: LocalDate, onDismiss: () -> Unit, max: LocalDate? = null, min: LocalDate? = null, onPick: (LocalDate) -> Unit) {
    fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
    val picker = rememberDatePickerState(initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), selectableDates = object : SelectableDates {
        override fun isSelectableDate(utcTimeMillis: Long) = day(utcTimeMillis).let { (max == null || it <= max) && (min == null || it >= min) }
    })
    DatePickerDialog(onDismiss, { TextButton({ picker.selectedDateMillis?.let { onPick(day(it)) }; onDismiss() }) { Text("OK", color = Mint) } }, dismissButton = { TextButton(onDismiss) { Text("Annulla", color = Muted) } },
        colors = DatePickerDefaults.colors(containerColor = Panel)) { DatePicker(picker, colors = DatePickerDefaults.colors(containerColor = Panel)) }
}

/** Campo che apre il calendario; [value] vuoto = nessuna data. */
@Composable internal fun DateField(label: String, value: String, onChange: (String) -> Unit, optional: Boolean = false, min: LocalDate? = null) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton({ open = true }, Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = RoundedCornerShape(14.dp)) {
        Icon(Icons.Default.CalendarMonth, null, Modifier.size(20.dp), tint = Mint); Spacer(Modifier.width(10.dp))
        Text(if (value.isBlank()) label else "$label: ${formatDate(value)}", Modifier.weight(1f), color = OnInk)
        if (optional && value.isNotBlank()) IconButton({ onChange("") }, Modifier.size(32.dp)) { Icon(Icons.Default.Close, "Togli la data", tint = Muted) }
    }
    if (open) DatePick(runCatching { LocalDate.parse(value) }.getOrDefault(LocalDate.now()), { open = false }, min = min) { onChange(it.toString()) }
}
