package it.domss.finanzepersonali

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.compose
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Disegna i sei widget con dati finti, nei temi principali. */
@OptIn(ExperimentalGlanceRemoteViewsApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "xhdpi")
class WidgetsScreenTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val today = LocalDate.now()
    private val sample = WidgetState("EUR", 410.0, today.plusDays(33).toString(), "", LocalDateTime.now().toString(), WidgetAccount("c", "Contanti", 120.0, "EUR"), WidgetAccount("r", "Revolut", 860.0, "EUR"),
        listOf(WidgetExpense("Caffè", 1.2, "EUR", "c", "Contanti", null, null), WidgetExpense("Pizza", 8.0, "EUR", "c", "Contanti", null, null), WidgetExpense("Parcheggio", 2.0, "EUR", "c", "Contanti", null, null)),
        emptyList(), listOf(WidgetBudget("b", "Cibo e bar", .57, 108.0, "EUR")), listOf(WidgetDue("Internet", today.plusDays(5).toString(), 29.9, "EUR", false), WidgetDue("Telefono a rate", today.plusDays(9).toString(), 45.0, "EUR", false), WidgetDue("Stipendio", today.plusDays(33).toString(), 1200.0, "EUR", true)))

    private fun texts(view: View): List<String> = if (view is TextView) listOf(view.text.toString()) else if (view is android.view.ViewGroup) (0 until view.childCount).flatMap { texts(view.getChildAt(it)) } else emptyList()
    private fun draw(name: String, kind: WidgetKind, width: Int, height: Int): List<String> = runBlocking {
        val views = kind.widget().compose(context, size = DpSize(width.dp, height.dp))
        val density = context.resources.displayMetrics.density
        val host = FrameLayout(context)
        host.addView(views.apply(context, host))
        val w = (width * density).toInt(); val h = (height * density).toInt()
        host.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); host.layout(0, 0, w, h)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); host.draw(Canvas(bitmap))
        File("build/schermate").apply { mkdirs() }.let { File(it, "widget-$name.png").outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 90, out) } }
        texts(host)
    }
    private fun all(suffix: String) {
        val size = mapOf(WidgetKind.SPENDING to (250 to 130), WidgetKind.QUICK to (340 to 170), WidgetKind.PAYMENTS to (340 to 170), WidgetKind.CASH to (165 to 165), WidgetKind.BUDGET to (165 to 165), WidgetKind.DUE to (250 to 165))
        for ((kind, s) in size) assertTrue(kind.title, draw("${kind.name.lowercase()}$suffix", kind, s.first, s.second).isNotEmpty())
    }

    @Test fun signedOut() { FinanceWidgets.clearForTest(context); assertTrue(draw("vuoto", WidgetKind.QUICK, 340, 170).any { it.contains("accedi") }) }
    @Test fun dark() {
        FinanceWidgets.save(context, sample)
        val inbox = PaymentInbox(context)
        inbox.addIfNew(PaymentEvent("a", "k1", "expense", 18.6, "EUR", "Conad", null, today.toString(), 1L)); inbox.addIfNew(PaymentEvent("b", "k2", "expense", 20.0, "EUR", "Q8", null, today.toString(), 2L))
        FinanceWidgets.save(context, sample.copy(payments = listOf(WidgetPayment("a", "Conad", "Aggiungere in “Spesa”?", true))))
        FinanceWidgets.saveUndo(context, WidgetUndo("x", "Caffè, da Contanti", 1.2, "c", System.currentTimeMillis()))
        all("")
        assertTrue(draw("quick", WidgetKind.QUICK, 340, 170).contains("Annulla"))
    }
    @Test fun oledAndHidden() {
        FinanceWidgets.save(context, sample); Look(oled = true).save(context)
        WidgetKind.entries.forEach { FinanceWidgets.hide(context, it, true) }
        all("-oled")
        for (kind in WidgetKind.entries) assertTrue("${kind.title}: nessuna cifra", draw("${kind.name.lowercase()}-oled", kind, 340, 170).none { Regex("\\d,\\d\\d €").containsMatchIn(it) })
    }
    @Test fun light() { FinanceWidgets.save(context, sample); Look(mode = "light").save(context); all("-chiaro") }
}
