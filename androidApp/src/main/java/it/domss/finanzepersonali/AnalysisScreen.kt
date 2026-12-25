package it.domss.finanzepersonali

import androidx.compose.foundation.clickable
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.YearMonth

/** Dove sono andati i soldi: un mese alla volta, per categoria e sottocategoria, e l'andamento di un anno. */
@Composable internal fun AnalysisScreen(app: AppModel, bottom: Dp) {
    val data = app.data
    val now = LocalDate.now().toString().take(7)
    var month by remember { mutableStateOf(now) }
    var income by remember { mutableStateOf(false) }
    var openId by remember { mutableStateOf<String?>(null) }
    val type = if (income) "income" else "expense"
    fun converted(row: com.google.gson.JsonObject) = convertAmount(row.d("amount"), currencyForAccount(data, row.s("account_id").ifBlank { null }, row.s("currency", "EUR")), app.currency, app.quote)
    val rows = remember(data.transactions, month) { withoutAdjustments(data.transactions).filter { it.s("occurred_on").startsWith(month) && it.s("type") != "transfer" } }
    val suspended = rows.any { converted(it) == null }
    val groups = remember(rows, data.categories, type, app.currency, app.quote) { if (suspended) emptyList() else groupByMain(expandSplits(rows.filter { it.s("type") == type }).map { CategoryPart(converted(it) ?: 0.0, it.s("category_id").ifEmpty { null }, it.s("category").ifEmpty { null }) }, data.categories) }
    val trends = remember(data, app.currency, app.quote, month) { buildTrends(data, app.currency, app.quote, month) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, bottom), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "month") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ month = YearMonth.parse(month).minusMonths(1).toString(); openId = null }) { Icon(Icons.Default.ChevronLeft, "Mese precedente") }
                Text(fullMonthName(month), Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                IconButton({ month = YearMonth.parse(month).plusMonths(1).toString(); openId = null }, enabled = month < now) { Icon(Icons.Default.ChevronRight, "Mese successivo") }
            }
        }
        if (suspended) item { Text("Manca il cambio online per sommare euro e dollari.", color = Warning) }
        else {
            val totals = listOf(false to rows.filter { it.s("type") == "expense" }.sumOf { converted(it) ?: 0.0 }, true to rows.filter { it.s("type") == "income" }.sumOf { converted(it) ?: 0.0 })
            item(key = "totals") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    totals.forEach { (isIncome, value) -> Card(onClick = { income = isIncome; openId = null }, Modifier.weight(1f), shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = if (isIncome == income) Hero else Panel, contentColor = if (isIncome == income) OnHero else OnInk)) { Column(Modifier.padding(16.dp)) { Text(if (isIncome) "Entrate" else "Uscite", fontSize = 14.sp); Text(cash(value, app.currency), fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 1) } } }
                }
            }
            item(key = "groups") {
                Panel {
                    PanelTitle(if (income) "Da dove arrivano" else "Dove vanno", "Categorie") { app.open(Page.CATEGORIES) }
                    monthRecap(data, month, app.currency, app.quote)?.let { Text(it, Modifier.padding(bottom = 8.dp), color = Muted, fontSize = 14.sp) }
                    if (groups.isEmpty()) Text(if (income) "Nessuna entrata in questo mese." else "Nessuna uscita in questo mese.", color = Muted)
                    val top = groups.maxOfOrNull { it.amount } ?: 1.0
                    groups.forEach { g ->
                        val style = styleOf(data.categories.firstOrNull { it.s("id") == g.id }, data.categories)
                        val key = g.id ?: g.name
                        val expandable = g.children.isNotEmpty()
                        Column((if (expandable) Modifier.clip(RoundedCornerShape(14.dp)).clickable(onClickLabel = "Apri le sottocategorie") { openId = if (openId == key) null else key } else Modifier).fillMaxWidth().padding(vertical = 7.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) { IconTile(style.icon, style.color, 34.dp); Text(g.name, Modifier.weight(1f).padding(horizontal = 10.dp), fontWeight = FontWeight.Medium); Text(cash(g.amount, app.currency), fontWeight = FontWeight.SemiBold); if (expandable) Icon(if (openId == key) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, tint = Muted) }
                            LinearProgressIndicator({ (g.amount / top).toFloat() }, Modifier.fillMaxWidth().padding(top = 6.dp).height(8.dp), color = style.color, trackColor = PanelHigh, strokeCap = StrokeCap.Round, gapSize = 0.dp, drawStopIndicator = {})
                            if (openId == key) g.children.forEach { c -> Row(Modifier.fillMaxWidth().padding(start = 44.dp, top = 8.dp)) { Text(c.name, Modifier.weight(1f), color = Muted); Text(cash(c.amount, app.currency)) } }
                        }
                    }
                }
            }
        }
        if (trends == null) item { Text("Grafici sospesi: manca il cambio online.", color = Warning) }
        else {
            item { TrendCard("Saldo a fine mese", "Ultimi 12 mesi. Tocca o trascina per leggere un mese.") { BalanceTrendChart(trends.balances, app.currency) } }
            item { TrendCard("Entrate e uscite", "Totale per mese, spostamenti esclusi.") { IncomeExpenseChart(trends.totals, app.currency) } }
            item { TrendCard("Rispetto al mese prima", "${monthLabel(month)} e ${monthLabel(previousMonth(month))}, per categoria.") { if (trends.categories.isEmpty()) Text("Nessuna uscita in questi due mesi.", color = Muted) else CategoryComparisonChart(trends.categories, month, previousMonth(month), app.currency) } }
        }
    }
}

/** Elenco delle categorie, con le sottocategorie sotto la loro. */
@Composable internal fun CategoriesScreen(app: AppModel, bottom: Dp) = LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, bottom), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    val data = app.data
    item { Panel(onClick = { app.open(Page.ORGANIZE) }) { ListRow("Organizza in automatico", "Categorie pronte e movimenti da ordinare: controlli tu prima di salvare.", icon = Icons.Default.AutoAwesome, iconColor = Mint.copy(alpha = .85f), chevron = true) } }
    item { FilledTonalButton({ app.editor = Editor.Category(null) }, Modifier.fillMaxWidth().height(50.dp)) { Icon(Icons.Default.Add, null); Text("  Nuova categoria") } }
    items(categoryTree(data.categories), key = { it.main.s("id") }) { branch ->
        Panel(padding = 12.dp) {
            (listOf(branch.main) + branch.children).forEachIndexed { i, c ->
                val style = styleOf(c, data.categories)
                Row(Modifier.padding(start = if (i == 0) 0.dp else 20.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconTile(style.icon, style.color, if (i == 0) 40.dp else 32.dp); Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) { Text(c.s("name"), fontWeight = if (i == 0) FontWeight.SemiBold else FontWeight.Normal); if (i == 0) Text(categoryKindLabel(c.s("kind")), color = Muted, fontSize = 13.sp) }
                    RecordActions({ app.editor = Editor.Category(c) }, { app.deleting = DeleteTarget("categories", c) })
                }
            }
            TextButton({ app.editor = Editor.Category(null, branch.main.s("id")) }) { Icon(Icons.Default.Add, null, Modifier.size(18.dp)); Text(" Sottocategoria") }
        }
    }
}
