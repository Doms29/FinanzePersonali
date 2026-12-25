package it.domss.finanzepersonali

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

// Colori validati (skill dataviz) sullo sfondo delle card (#151F30): blu/arancione per
// entrate/uscite, due tonalità di blu per il confronto tra mesi.
private val SeriesBlue = Color(0xFF338CED)
private val SeriesOrange = Color(0xFFE76624)
private val PreviousShade get() = if (paletteState.value.dark) Color(0xFF1B64BE) else Color(0xFF84B9F3)
private val CurrentShade get() = if (paletteState.value.dark) Color(0xFF84B9F3) else Color(0xFF1B64BE)
private val ChartSurface get() = Panel
private val GridLine get() = Hairline
private val BaseLine get() = Muted.copy(alpha = .5f)
private val InkStrong get() = OnInk
private val InkMuted get() = Muted

internal fun niceTicks(minValue: Double, maxValue: Double, count: Int = 4): List<Double> {
    var lo = minValue; var hi = maxValue
    if (lo == hi) { hi = lo + 1; lo = min(0.0, lo) }
    val raw = (hi - lo) / count
    val magnitude = 10.0.pow(floor(log10(raw)))
    val step = listOf(1.0, 2.0, 2.5, 5.0, 10.0).map { it * magnitude }.firstOrNull { it >= raw } ?: raw
    val ticks = mutableListOf<Double>()
    var v = floor(lo / step) * step
    while (v <= hi + step * 0.001) { ticks += (v * 100).roundToInt() / 100.0; v += step }
    if (ticks.last() < hi) ticks += ticks.last() + step
    return ticks
}

private fun axisMoney(value: Double, currency: String): String {
    val symbol = if (currency == "USD") "$" else "€"
    if (kotlin.math.abs(value) >= 10_000) return "${NumberFormat.getNumberInstance(Locale.ITALY).apply { maximumFractionDigits = 1 }.format(value / 1000)}k $symbol"
    return "${groupedNumber(value, 0)} $symbol"
}

private fun DrawScope.label(measurer: TextMeasurer, text: String, x: Float, y: Float, alignEnd: Boolean = false, center: Boolean = false, color: Color = InkMuted, bold: Boolean = false) {
    val layout = measurer.measure(text, TextStyle(color = color, fontSize = 11.sp, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal))
    val left = when { alignEnd -> x - layout.size.width; center -> x - layout.size.width / 2f; else -> x }
    drawText(layout, topLeft = Offset(left, y - layout.size.height / 2f))
}

@Composable private fun Readout(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

@Composable private fun Key(color: Color, round: Boolean = false) {
    Box(Modifier.size(10.dp).background(color, if (round) CircleShape else RoundedCornerShape(3.dp)))
}

@Composable private fun ValuesToggle(rows: List<Pair<String, String>>) {
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = !open }, contentPadding = PaddingValues(0.dp)) { Text(if (open) "Nascondi valori" else "Mostra valori", color = InkMuted, fontSize = 12.sp) }
    if (open) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        rows.forEach { (k, v) -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text(k, color = InkMuted, fontSize = 12.sp); Text(v, color = InkStrong, fontSize = 12.sp) } }
    }
}

/** Indice del mese più vicino alla posizione orizzontale del dito. */
private fun indexAt(x: Float, left: Float, plotW: Float, count: Int): Int =
    if (count <= 1) 0 else (((x - left) / plotW) * (count - 1)).roundToInt().coerceIn(0, count - 1)

/** Saldo a fine mese: linea + leggera area, valore del mese toccato sopra il grafico. */
@Composable
fun BalanceTrendChart(rows: List<MonthBalance>, currency: String) {
    if (rows.isEmpty()) return
    var selected by remember(rows) { mutableStateOf(rows.lastIndex) }
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val leftPx = with(density) { 58.dp.toPx() }; val rightPx = with(density) { 12.dp.toPx() }
    val current = rows[selected]
    Readout {
        Box(Modifier.width(14.dp).height(2.dp).background(SeriesBlue))
        Text(money(current.balance, currency), color = InkStrong, fontWeight = FontWeight.Bold)
        Text("saldo a fine ${monthLabel(current.month)}", color = InkMuted, fontSize = 12.sp)
    }
    Canvas(Modifier.fillMaxWidth().height(190.dp)
        .semantics { contentDescription = "Grafico del saldo a fine mese. ${monthLabel(current.month)}: ${money(current.balance, currency)}. Tocca o trascina per leggere gli altri mesi." }
        .pointerInput(rows) { detectTapGestures { selected = indexAt(it.x, leftPx, size.width - leftPx - rightPx, rows.size) } }
        .pointerInput(rows) { detectHorizontalDragGestures { change, _ -> selected = indexAt(change.position.x, leftPx, size.width - leftPx - rightPx, rows.size) } }
    ) {
        val top = 8.dp.toPx(); val bottom = 22.dp.toPx()
        val plotW = size.width - leftPx - rightPx; val plotH = size.height - top - bottom
        val values = rows.map { it.balance }
        val lo = values.min(); val hi = values.max()
        val pad = ((hi - lo) * 0.08).takeIf { it > 0 } ?: (kotlin.math.abs(hi) * 0.1).takeIf { it > 0 } ?: 1.0
        val ticks = niceTicks(if (lo > 0 && lo / max(hi, 1.0) > 0.4) lo - pad else min(0.0, lo - pad), hi + pad)
        val yMin = ticks.first(); val yMax = ticks.last()
        fun x(i: Int) = leftPx + if (rows.size == 1) plotW / 2 else i * plotW / (rows.size - 1)
        fun y(v: Double) = (top + plotH - ((v - yMin) / (yMax - yMin)) * plotH).toFloat()
        ticks.forEach { t ->
            drawLine(if (t == 0.0) BaseLine else GridLine, Offset(leftPx, y(t)), Offset(leftPx + plotW, y(t)), 1f)
            label(measurer, axisMoney(t, currency), leftPx - 6.dp.toPx(), y(t), alignEnd = true)
        }
        val every = max(1, ceil(rows.size * 40.dp.toPx() / plotW).toInt())
        rows.forEachIndexed { i, r -> if (i % every == (rows.size - 1) % every) label(measurer, monthLabel(r.month, withYear = false), x(i), size.height - 8.dp.toPx(), center = true, color = if (i == selected) InkStrong else InkMuted) }
        val line = Path().apply { rows.forEachIndexed { i, r -> if (i == 0) moveTo(x(i), y(r.balance)) else lineTo(x(i), y(r.balance)) } }
        val area = Path().apply { addPath(line); lineTo(x(rows.lastIndex), top + plotH); lineTo(x(0), top + plotH); close() }
        drawPath(area, SeriesBlue.copy(alpha = 0.10f))
        drawPath(line, SeriesBlue, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawLine(InkMuted.copy(alpha = 0.5f), Offset(x(selected), top), Offset(x(selected), top + plotH), 1f)
        listOf(selected, rows.lastIndex).distinct().forEach { i ->
            drawCircle(ChartSurface, 6.5.dp.toPx(), Offset(x(i), y(rows[i].balance)))
            drawCircle(SeriesBlue, 4.5.dp.toPx(), Offset(x(i), y(rows[i].balance)))
        }
    }
    ValuesToggle(rows.map { monthLabel(it.month) to money(it.balance, currency) })
}

/** Entrate e uscite per mese: colonne affiancate, legenda sopra. */
@Composable
fun IncomeExpenseChart(rows: List<MonthTotals>, currency: String) {
    if (rows.isEmpty()) return
    var selected by remember(rows) { mutableStateOf(rows.lastIndex) }
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val leftPx = with(density) { 58.dp.toPx() }; val rightPx = with(density) { 4.dp.toPx() }
    val current = rows[selected]
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { Key(SeriesBlue); Text("Entrate", color = InkMuted, fontSize = 12.sp) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { Key(SeriesOrange); Text("Uscite", color = InkMuted, fontSize = 12.sp) }
    }
    Readout {
        Text(monthLabel(current.month), color = InkMuted, fontSize = 12.sp)
        Text(money(current.income, currency), color = InkStrong, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        Text("·", color = InkMuted)
        Text(money(current.expense, currency), color = InkStrong, fontWeight = FontWeight.Bold, fontSize = 13.sp)
    }
    fun bandIndex(x: Float, width: Float): Int { val plotW = width - leftPx - rightPx; return ((x - leftPx) / (plotW / rows.size)).toInt().coerceIn(0, rows.lastIndex) }
    Canvas(Modifier.fillMaxWidth().height(190.dp)
        .semantics { contentDescription = "Grafico di entrate e uscite per mese. ${monthLabel(current.month)}: entrate ${money(current.income, currency)}, uscite ${money(current.expense, currency)}." }
        .pointerInput(rows) { detectTapGestures { selected = bandIndex(it.x, size.width.toFloat()) } }
        .pointerInput(rows) { detectHorizontalDragGestures { change, _ -> selected = bandIndex(change.position.x, size.width.toFloat()) } }
    ) {
        val top = 8.dp.toPx(); val bottom = 22.dp.toPx()
        val plotW = size.width - leftPx - rightPx; val plotH = size.height - top - bottom
        val ticks = niceTicks(0.0, max(1.0, rows.maxOf { max(it.income, it.expense) }))
        val yMax = ticks.last()
        fun y(v: Double) = (top + plotH - (v / yMax) * plotH).toFloat()
        ticks.forEach { t ->
            drawLine(if (t == 0.0) BaseLine else GridLine, Offset(leftPx, y(t)), Offset(leftPx + plotW, y(t)), 1f)
            label(measurer, axisMoney(t, currency), leftPx - 6.dp.toPx(), y(t), alignEnd = true)
        }
        val band = plotW / rows.size
        val barW = min(24.dp.toPx(), (band - 6.dp.toPx()) / 2).coerceAtLeast(2f)
        val gap = 2.dp.toPx()
        val radius = min(4.dp.toPx(), barW / 2)
        val every = max(1, ceil(rows.size * 40.dp.toPx() / plotW).toInt())
        fun bar(left: Float, value: Double, color: Color) {
            val h = (top + plotH) - y(value)
            if (h <= 0f) return
            val r = min(radius, h)
            drawPath(Path().apply { addRoundRect(RoundRect(left, top + plotH - h, left + barW, top + plotH, topLeftCornerRadius = CornerRadius(r), topRightCornerRadius = CornerRadius(r))) }, color)
        }
        rows.forEachIndexed { i, r ->
            val center = leftPx + band * i + band / 2
            val alpha = if (i == selected) 1f else 0.55f
            bar(center - barW - gap / 2, r.income, SeriesBlue.copy(alpha = alpha))
            bar(center + gap / 2, r.expense, SeriesOrange.copy(alpha = alpha))
            if (i % every == (rows.size - 1) % every) label(measurer, monthLabel(r.month, withYear = false), center, size.height - 8.dp.toPx(), center = true, color = if (i == selected) InkStrong else InkMuted)
        }
    }
    ValuesToggle(rows.map { monthLabel(it.month) to "+${money(it.income, currency)}  −${money(it.expense, currency)}" })
}

/** Uscite per categoria: mese corrente (punto chiaro) contro il precedente (punto scuro). */
@Composable
fun CategoryComparisonChart(rows: List<CategoryComparison>, month: String, previous: String, currency: String) {
    if (rows.isEmpty()) return
    val maxValue = niceTicks(0.0, max(1.0, rows.maxOf { max(it.current, it.previous) }), 2).last()
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { Key(CurrentShade, round = true); Text(monthLabel(month), color = InkMuted, fontSize = 12.sp) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { Key(PreviousShade, round = true); Text(monthLabel(previous), color = InkMuted, fontSize = 12.sp) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        rows.forEach { r ->
            Column(Modifier.semantics { contentDescription = "${r.category}: ${money(r.current, currency)} in ${monthLabel(month)}, ${money(r.previous, currency)} in ${monthLabel(previous)}" }) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(r.category, color = InkStrong, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text(money(r.current, currency), color = InkStrong, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text("  ${monthLabel(previous, withYear = false)} ${money(r.previous, currency)}", color = InkMuted, fontSize = 11.sp)
                }
                Canvas(Modifier.fillMaxWidth().height(16.dp)) {
                    val pad = 7.dp.toPx(); val w = size.width - pad * 2; val cy = size.height / 2
                    fun x(v: Double) = pad + (v / maxValue * w).toFloat()
                    drawLine(GridLine, Offset(pad, cy), Offset(pad + w, cy), 1f)
                    drawLine(BaseLine, Offset(x(r.previous), cy), Offset(x(r.current), cy), 2.dp.toPx(), cap = StrokeCap.Round)
                    listOf(r.previous to PreviousShade, r.current to CurrentShade).forEach { (v, c) ->
                        drawCircle(ChartSurface, 6.5.dp.toPx(), Offset(x(v), cy)); drawCircle(c, 4.5.dp.toPx(), Offset(x(v), cy))
                    }
                }
            }
        }
    }
    Spacer(Modifier.height(4.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(axisMoney(0.0, currency), color = InkMuted, fontSize = 11.sp); Text(axisMoney(maxValue, currency), color = InkMuted, fontSize = 11.sp)
    }
}
