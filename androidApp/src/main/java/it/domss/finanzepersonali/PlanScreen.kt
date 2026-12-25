package it.domss.finanzepersonali

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.JsonObject
import java.time.LocalDate

/** Quello che deve ancora succedere: ricorrenze, budget, obiettivi, soldi con le persone. */
@Composable internal fun PlanScreen(app: AppModel, budgets: List<BudgetLine>, bottom: Dp) = Column(Modifier.fillMaxSize()) {
    Segments(PlanTab.entries.map { it to it.title }, app.planTab, Modifier.padding(horizontal = 16.dp)) { app.planTab = it }
    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, bottom), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val data = app.data
        fun add(text: String, editor: Editor) = item(key = "add") { FilledTonalButton({ app.editor = editor }, Modifier.fillMaxWidth().height(50.dp)) { Icon(Icons.Default.Add, null); Spacer(Modifier.width(8.dp)); Text(text) } }
        when (app.planTab) {
            PlanTab.UPCOMING -> {
                add("Aggiungi una ricorrenza", Editor.Recurring(null))
                if (data.recurring.isEmpty()) item { EmptyState("Niente in arrivo", "Aggiungi stipendio, rate e abbonamenti: l’app li registra da sola nel giorno giusto.") }
                // Prima le attive, dalla più vicina; in fondo quelle in pausa o finite.
                items(data.recurring.sortedWith(compareByDescending<JsonObject> { it.b("active") }.thenBy { it.s("next_due") }), key = { it.s("id") }) { r ->
                    RecurringRow(r, data, { app.settling = r }, { app.editor = Editor.Recurring(r) }, { app.deleting = DeleteTarget("recurring_rules", r) })
                }
            }
            PlanTab.BUDGET -> {
                add("Aggiungi un budget", Editor.Budget(null))
                if (budgets.isEmpty()) item { EmptyState("Nessun budget", "Scegli una categoria e quanto vuoi spendere al massimo ogni mese.") }
                items(budgets, key = { it.budget.id }) { line ->
                    val item = data.budgets.firstOrNull { it.s("id") == line.budget.id }
                    Panel { BudgetLineView(line) { if (item != null) RecordActions({ app.editor = Editor.Budget(item) }, { app.deleting = DeleteTarget("budgets", item) }) } }
                }
            }
            PlanTab.GOALS -> {
                add("Aggiungi un obiettivo", Editor.Goal(null))
                if (data.goals.isEmpty()) item { EmptyState("Nessun obiettivo", "Dai un nome a quello per cui stai risparmiando e segui i progressi.") }
                items(data.goals, key = { it.s("id") }) { g ->
                    val currency = g.s("currency", "EUR"); val ratio = (g.d("current_amount") / g.d("target_amount").coerceAtLeast(.01)).coerceIn(0.0, 1.0)
                    Panel {
                        Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(g.s("name"), fontWeight = FontWeight.SemiBold); Text("${cash(g.d("current_amount"), currency)} di ${cash(g.d("target_amount"), currency)}" + g.s("target_date").let { if (it.isEmpty()) "" else ", entro il ${formatDate(it)}" }, color = Muted, fontSize = 13.sp) }; RecordActions({ app.editor = Editor.Goal(g) }, { app.deleting = DeleteTarget("savings_goals", g) }) }
                        Progress(ratio)
                        TextButton({ app.saving = g }) { Icon(Icons.Default.Add, null, Modifier.size(18.dp)); Text(" Aggiungi ai risparmi") }
                    }
                }
            }
            PlanTab.PEOPLE -> {
                add("Aggiungi una persona", Editor.Debt(null))
                if (data.debts.isEmpty()) item { EmptyState("Nessun debito, nessun credito", "Segna chi ti deve dei soldi e a chi li devi. A ogni restituzione il conto si aggiorna.") }
                items(data.debts.sortedBy { debtProgress(it, data.transactions).done }, key = { it.s("id") }) { d ->
                    val p = debtProgress(d, data.transactions); val currency = d.s("currency", "EUR"); val mine = d.s("direction") == "i_owe"
                    Panel {
                        Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(d.s("person"), fontWeight = FontWeight.SemiBold); Text(when { p.done -> "Saldato"; mine -> "Devi ancora dare ${cash(p.left, currency)}"; else -> "Deve ancora darti ${cash(p.left, currency)}" }, color = if (p.done) Mint else OnInk, fontSize = 14.sp); Text("${cash(p.paid, currency)} di ${cash(d.d("amount"), currency)}" + d.s("notes").let { if (it.isEmpty()) "" else " · $it" }, color = Muted, fontSize = 13.sp) }; RecordActions({ app.editor = Editor.Debt(d) }, { app.deleting = DeleteTarget("person_debts", d) }) }
                        Progress(p.paid / d.d("amount").coerceAtLeast(.01))
                        if (!p.done) TextButton({ app.newEntry(EntryDraft(type = if (mine) "expense" else "income", debtId = d.s("id"), description = if (mine) "${d.s("person")}, restituzione" else "Da ${d.s("person")}", categoryId = suggestCategoryId("rimborso", if (mine) "expense" else "income", data.categories, emptyList()))) }) { Icon(Icons.Default.Add, null, Modifier.size(18.dp)); Text(if (mine) " Ho restituito dei soldi" else " Ho ricevuto dei soldi") }
                    }
                }
            }
        }
    }
}

@Composable internal fun Progress(ratio: Double) = LinearProgressIndicator({ ratio.coerceIn(0.0, 1.0).toFloat() }, Modifier.fillMaxWidth().padding(top = 10.dp).height(10.dp), color = Mint, trackColor = PanelHigh, strokeCap = StrokeCap.Round, gapSize = 0.dp, drawStopIndicator = {})
