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
 * ricompare su un altro dispositivo; si può rivedere da Altro → Rivedi la guida.
 */
internal data class TourStep(val page: String, val target: String?, val title: String, val text: String)

internal const val ONBOARDING_KEY = "onboarding_done"

internal val ANDROID_TOUR: List<TourStep> = listOf(
    TourStep("Panoramica", null, "Benvenuto in Finanze Personali",
        "In pochi passi ti mostro dove trovare tutto. Puoi saltare la guida quando vuoi e rivederla da Altro."),
    TourStep("Conti", "nav:Conti", "Parti dai conti",
        "Crea i tuoi conti (banca, contanti, Revolut…) con il saldo di oggi: tutti i calcoli partono da qui."),
    TourStep("Conti", "fab", "Il pulsante +",
        "In ogni sezione il + aggiunge qualcosa: qui un conto, in Movimenti un'entrata, un'uscita o un giroconto."),
    TourStep("Movimenti", "nav:Movimenti", "Movimenti",
        "Tutto ciò che entra ed esce, con ricerca e filtri. Puoi allegare la foto dello scontrino, dividere una spesa su più categorie e, se elimini per errore, toccare Annulla."),
    TourStep("Panoramica", "allowance", "Puoi spendere",
        "Quanto puoi spendere fino alla prossima entrata prevista (di solito lo stipendio), tolte le uscite già previste. Aggiungi lo stipendio tra le Ricorrenze: se arriva prima, tocca Già ricevuto."),
    TourStep("Altro", "nav:Altro", "Tutto il resto",
        "Ricorrenze (stipendio, affitto, abbonamenti), Budget per categoria, Report con i grafici, Scadenze, Obiettivi e Categorie."),
    TourStep("Altro", "settings:security", "Sicurezza e avvisi",
        "Attiva lo sblocco con impronta e le notifiche serali su scadenze, saldo e budget. Sulla schermata Home puoi aggiungere il widget Puoi spendere."),
    TourStep("Altro", "settings:updates", "Aggiornamenti e novità",
        "Da qui installi le nuove versioni; con Changelog vedi cosa porta ognuna. Questa guida la ritrovi qui in Altro: Rivedi la guida."),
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
                Text("GUIDA · ${index + 1} DI $count", color = Mint, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                Text(step.title, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(step.text, color = Color(0xFFD4DEEB), fontSize = 14.sp)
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
