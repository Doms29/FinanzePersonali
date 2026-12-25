package it.domss.finanzepersonali

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.gson.JsonObject

/**
 * Guida interattiva al primo accesso: oscura lo schermo, illumina il punto dell'app di cui parla
 * e apre la scheda giusta. Si ricorda nell'account (user_metadata.onboarding_done), così non
 * ricompare su un altro dispositivo; si può rivedere da Impostazioni → Guida.
 */
internal data class TourStep(val page: Page, val target: String?, val title: String, val text: String)

internal const val ONBOARDING_KEY = "onboarding_done"

internal val ANDROID_TOUR: List<TourStep> = listOf(
    TourStep(Page.HOME, null, "Benvenuto in Finanze Personali", "In pochi passi ti mostro dove trovare tutto. Puoi saltare la guida e rivederla da Impostazioni."),
    TourStep(Page.HOME, "plus", "Registra in quattro domande", "Tocca + e rispondi: quanto, con cosa hai pagato, per cosa, tutto giusto? Puoi anche scrivere una riga, come “12 pizza contanti”."),
    TourStep(Page.HOME, "allowance", "Puoi spendere", "Quanto resta fino alla prossima entrata, tolte le uscite già previste, e quanto fa al giorno. Aggiungi lo stipendio in Piano, tra le voci In arrivo."),
    TourStep(Page.HOME, "accounts", "I tuoi conti", "Tocca un conto per correggere il saldo: se i soldi non tornano, l’app cerca quale movimento può essere sbagliato."),
    TourStep(Page.MOVEMENTS, "nav:MOVEMENTS", "Movimenti", "Tutto ciò che entra ed esce. Trascina un movimento verso destra per ripeterlo, verso sinistra per eliminarlo: resta 30 giorni nel cestino."),
    TourStep(Page.PLAN, "nav:PLAN", "Piano", "Stipendio, rate e abbonamenti in arrivo, i budget, gli obiettivi e i soldi da dare o da ricevere dalle persone."),
    TourStep(Page.ANALYSIS, "nav:ANALYSIS", "Analisi", "Dove vanno i soldi, mese per mese. Tocca una categoria per vedere le sue sottocategorie."),
    TourStep(Page.HOME, "settings", "Impostazioni", "Colori, nero OLED, avvisi, impronta, backup e aggiornamenti. Sulla schermata del telefono puoi aggiungere i widget."),
)

/** Logica pura (testata): la guida è già stata vista? (campo user_metadata dell'utente Supabase) */
internal fun onboardingDoneFrom(user: JsonObject): Boolean =
    user.getAsJsonObject("user_metadata")?.get(ONBOARDING_KEY)?.takeIf { it.isJsonPrimitive }?.asJsonPrimitive?.let { it.isBoolean && it.asBoolean } == true

/** Posizione sullo schermo degli elementi che la guida può illuminare. */
internal class TourTargets { val bounds = mutableStateMapOf<String, Rect>() }

internal val LocalTourTargets = staticCompositionLocalOf<TourTargets?> { null }

/** Segna un elemento come illuminabile dalla guida. */
internal fun Modifier.tourTarget(key: String): Modifier = composed {
    val targets = LocalTourTargets.current
    if (targets == null) this else onGloballyPositioned { targets.bounds[key] = it.boundsInRoot() }
}

@Composable
internal fun TourOverlay(step: TourStep, index: Int, count: Int, targets: TourTargets, onBack: () -> Unit, onNext: () -> Unit, onSkip: () -> Unit) {
    val target = step.target?.let { targets.bounds[it] }
    var screenHeight by remember { mutableStateOf(0) }
    Box(Modifier.fillMaxSize().onSizeChanged { screenHeight = it.height }.pointerInput(Unit) { detectTapGestures { } }) {
        Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
            drawRect(Color.Black.copy(alpha = 0.72f))
            if (target != null) {
                val pad = 8.dp.toPx()
                val topLeft = Offset(target.left - pad, target.top - pad)
                val size = Size(target.width + pad * 2, target.height + pad * 2)
                val radius = CornerRadius(16.dp.toPx())
                drawRoundRect(Color.Transparent, topLeft, size, radius, blendMode = BlendMode.Clear)
                drawRoundRect(Mint, topLeft, size, radius, style = Stroke(width = 2.dp.toPx()))
            }
        }
        // Il riquadro sta dalla parte opposta all'elemento illuminato, per non coprirlo.
        val alignment = when {
            target == null -> Alignment.Center
            target.center.y > screenHeight / 2f -> Alignment.TopCenter
            else -> Alignment.BottomCenter
        }
        Card(Modifier.align(alignment).padding(horizontal = 20.dp, vertical = 96.dp).fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(20.dp)) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Guida, ${index + 1} di $count", color = Mint, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(step.title, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(step.text, color = OnInk, fontSize = 14.sp)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (index < count - 1) TextButton(onClick = onSkip) { Text("Salta", color = Muted) }
                    Spacer(Modifier.weight(1f))
                    if (index > 0) TextButton(onClick = onBack) { Text("Indietro", color = Muted) }
                    Button(onClick = onNext, colors = ButtonDefaults.buttonColors(containerColor = Mint, contentColor = AccentForeground)) {
                        Text(if (index == count - 1) "Inizia" else "Avanti", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}
