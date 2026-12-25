package it.domss.finanzepersonali

import android.graphics.Bitmap
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Disegna davvero le schermate con dati finti, senza telefono: se una va in errore il test fallisce.
 * Le immagini finiscono in androidApp/build/schermate, utili per un controllo a occhio.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h860dp-xhdpi")
abstract class ScreensBase {
    @get:Rule val compose = createComposeRule()
    private val today = LocalDate.now()
    private var seq = 0
    private fun tx(text: String, amount: Number, account: String, category: String?, ago: Long = 0, type: String = "expense", vararg more: Pair<String, Any?>) =
        json("id" to "t${seq++}", "description" to text, "amount" to amount, "type" to type, "currency" to "EUR", "occurred_on" to today.minusDays(ago).toString(), "created_at" to "${today.minusDays(ago)}T10:00:0${seq % 10}", "account_id" to account, "category_id" to category, "category" to CATEGORIES.firstOrNull { it.s("id") == category }?.s("name"), *more)

    internal fun data() = FinanceData(
        accounts = listOf(json("id" to "r", "name" to "Revolut", "opening_balance" to 1200, "currency" to "EUR"), json("id" to "c", "name" to "Contanti", "opening_balance" to 160, "currency" to "EUR")),
        transactions = listOf(tx("Pizza", 11, "c", "out"), tx("Regalo", 30, "r", "gift"), tx("Caffè", 1.2, "c", "bar"), tx("Caffè", 1.2, "c", "bar", 1), tx("Conad", 23.4, "r", "shop", 1), tx("Rata telefono", 45, "r", "rate", 2), tx("Prelievo", 50, "r", null, 3, "transfer", "to_account_id" to "c"), tx("Zio", 20, "c", null, 4), tx("Benzina", 25, "r", null, 5), tx("Bar Roma", 3, "c", null, 6), tx("Stipendio", 1200, "r", "pay", 8, "income")),
        recurring = listOf(rule("Internet", 29.9, 5, "Casa e utenze"), rule("Telefono a rate", 45, 9, "Acquisti a rate", "end_date" to today.plusMonths(7).toString()), rule("Stipendio", 1200, 22, "Stipendio", type = "income"), rule("Assicurazione auto", 480, 150, "Trasporti", "frequency" to "yearly", "spread_monthly" to true)),
        goals = listOf(json("id" to "g", "name" to "Vacanza", "target_amount" to 800, "current_amount" to 320, "currency" to "EUR")),
        categories = CATEGORIES, budgets = listOf(json("id" to "b", "category_id" to "food", "amount" to 60, "currency" to "EUR")),
        debts = listOf(json("id" to "d", "person" to "Marco", "direction" to "i_owe", "amount" to 100, "currency" to "EUR", "notes" to ""), json("id" to "e", "person" to "Lucia", "direction" to "they_owe", "amount" to 40, "currency" to "EUR", "notes" to "concerto")),
        trash = listOf(json("id" to "z", "deleted_at" to "${today.minusDays(2)}T10:00:00+00:00").apply { add("payload", tx("Doppione", 4, "c", "bar", 2)) }),
    )
    private fun rule(name: String, amount: Number, days: Long, category: String, vararg more: Pair<String, Any?>, type: String = "expense") = json("id" to name, "description" to name, "amount" to amount, "type" to type, "category" to category, "account_id" to "r", "currency" to "EUR", "frequency" to "monthly", "interval_count" to 1, "day_of_month" to today.plusDays(days).dayOfMonth, "next_due" to today.plusDays(days).toString(), "active" to true, *more)

    internal lateinit var app: AppModel
    internal fun show(look: Look = Look(effects = false), data: FinanceData = data(), setup: AppModel.() -> Unit = {}) {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.getSharedPreferences("finance_onboarding", 0).edit().putBoolean("done3_me", true).commit()
        app = AppModel(context, SupabaseRepository(context), CoroutineScope(Dispatchers.Main))
        app.session = CloudSession("a", "b", "me", Long.MAX_VALUE); app.ready = true; app.data = data; app.setup()
        compose.setContent { FinanceTheme(look) { Shell(app, look, {}, mutableStateOf(null), false, {}) } }
        compose.waitForIdle()
    }
    protected fun save(name: String, node: androidx.compose.ui.test.SemanticsNodeInteraction = compose.onRoot()) {
        compose.waitForIdle()
        val dir = File("build/schermate").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { node.captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 90, it) }
    }
    protected fun tap(text: String) { compose.onAllNodesWithText(text).onFirst().performClick(); compose.waitForIdle() }

    internal companion object {
        fun c(id: String, name: String, parent: String? = null, kind: String = "expense") = json("id" to id, "name" to name, "kind" to kind, "parent_id" to parent, "color" to "#9aa7b8")
        val CATEGORIES = listOf(c("food", "Cibo e bar"), c("out", "Fuori casa", "food"), c("bar", "Bar e snack", "food"), c("shop", "Spesa", "food"), c("home", "Casa e utenze"), c("people", "Persone e regali"), c("gift", "Regali fatti", "people"), c("fin", "Rate e finanziamenti"), c("rate", "Acquisti a rate", "fin"), c("car", "Trasporti"), c("mine", "Mia categoria"), c("pay", "Stipendio", null, "income"))
    }
}

class ScreensMainTest : ScreensBase() {
    @Test fun home() { show(); save("home"); compose.onNodeWithText("Me lo posso permettere?").assertIsDisplayed() }
    @Test fun homeLight() { show(Look(mode = "light", effects = false)); save("home-chiaro") }
    @Test fun homeOled() { show(Look(oled = true, effects = false)); save("home-oled") }
    @Test @Config(qualifiers = "w400dp-h860dp-night-xhdpi") fun homePhoneColors() { show(Look(dynamic = true, effects = false)); save("home-colori-telefono") }
    @Test fun homeEmpty() { show(data = FinanceData()); save("home-vuota") }
    @Test fun movements() { show { open(Page.MOVEMENTS) }; save("movimenti") }
    @Test fun planUpcoming() { show { openPlan(PlanTab.UPCOMING) }; save("piano-arrivo") }
    @Test fun planPeople() { show { openPlan(PlanTab.PEOPLE) }; save("piano-persone") }
    @Test fun planBudgetAndGoals() { show { openPlan(PlanTab.BUDGET) }; save("piano-budget"); tap("Obiettivi"); save("piano-obiettivi") }
    @Test fun analysis() { show { open(Page.ANALYSIS) }; tap("Cibo e bar"); save("analisi") }
    @Test fun analysisLight() { show(Look(mode = "light", effects = false)) { open(Page.ANALYSIS) }; save("analisi-chiaro") }
}

class ScreensOtherTest : ScreensBase() {
    @Test fun settings() { show { open(Page.SETTINGS) }; save("impostazioni") }
    @Test fun look() { show { open(Page.LOOK) }; save("aspetto") }
    @Test fun organize() { show(data = data().copy(categories = CATEGORIES.filter { it.s("id") in listOf("food", "bar") })) { open(Page.ORGANIZE) }; save("organizza") }
    @Test fun otherPages() { show { open(Page.CATEGORIES) }; save("categorie"); compose.runOnIdle { app.open(Page.TRASH) }; save("cestino"); compose.runOnIdle { app.open(Page.ACCOUNTS) }; save("conti"); listOf(Page.ALERTS, Page.SECURITY, Page.BACKUP, Page.UPDATES, Page.REVOLUT, Page.CONFIRM).forEach { p -> compose.runOnIdle { app.open(p) }; save("pagina-${p.name.lowercase()}") } }
    @Test fun alignFindsTheWrongAccount() {
        show { aligning = "c" }
        compose.onNodeWithText("Saldo reale di oggi").assertExists()
    }
}

class ScreensFlowTest : ScreensBase() {
    /** Il percorso completo: quanto, con cosa, per cosa, conferma. */
    @Test fun guidedEntry() {
        show()
        compose.onNodeWithContentDescription("Registra un movimento").performClick(); save("inserisci-1")
        tap("1"); tap("2"); tap(","); tap("5"); save("inserisci-1b")
        compose.onNodeWithText("Avanti").performScrollTo(); tap("Avanti"); compose.onNodeWithText("Con cosa hai pagato?").assertIsDisplayed(); save("inserisci-2")
        compose.onNodeWithText("Contanti").performClick(); compose.waitForIdle(); compose.onNodeWithText("Per cosa?").assertIsDisplayed()
        tap("Cibo e bar"); tap("Fuori casa"); save("inserisci-3")
        compose.onNodeWithText("Avanti").performScrollTo(); tap("Avanti"); compose.onNodeWithText("Tutto giusto?").assertIsDisplayed(); save("inserisci-4")
        compose.onNodeWithText("Salva").performScrollTo().assertIsDisplayed()
    }
    @Test fun quickEntryFromFrequent() { show(); compose.onNodeWithContentDescription("Registra un movimento").performClick(); compose.waitForIdle(); compose.onNodeWithText("Caffè ${money(1.2)}").performScrollTo().performClick(); compose.waitForIdle(); compose.onNodeWithText("Tutto giusto?").assertIsDisplayed(); save("frequente") }
    @Test fun withdrawalSkipsTheQuestions() { show(); tap("Prelievo"); tap("5"); tap("0"); compose.onNodeWithText("Avanti").performScrollTo(); tap("Avanti"); compose.onNodeWithText("Da Revolut a Contanti.").assertIsDisplayed(); compose.runOnIdle { app.entry = null }; assertNull(app.entry); assertEquals(Page.HOME, app.page) }
}

/**
 * Finestre con campi di testo. Robolectric non arriva mai a riposo se una finestra così si apre su uno schermo
 * di misura diversa dalla predefinita (succede anche con i soli componenti standard): qui si usa quella.
 */
@Config(qualifiers = "xhdpi")
class ScreensDialogTest : ScreensBase() {
    private fun dialog(name: String, editor: AppModel.() -> Editor) {
        show { this.editor = editor() }
        compose.onNodeWithText("Salva").assertIsDisplayed(); save("finestra-$name", compose.onNode(androidx.compose.ui.test.isDialog()))
    }
    @Test fun recurring() = dialog("ricorrenza") { Editor.Recurring(data.recurring[1]) }
    @Test fun newRecurring() = dialog("nuova-ricorrenza") { Editor.Recurring(null) }
    @Test fun account() = dialog("conto") { Editor.Account(data.accounts[0]) }
    @Test fun goal() = dialog("obiettivo") { Editor.Goal(null) }
    @Test fun budget() = dialog("budget") { Editor.Budget(null) }
    @Test fun category() = dialog("categoria") { Editor.Category(CATEGORIES[1]) }
    @Test fun newCategory() = dialog("nuova-categoria") { Editor.Category(null) }
    @Test fun debt() = dialog("persona") { Editor.Debt(null) }
    @Test fun smallScreenHome() { show(); save("home-piccola") }
}
