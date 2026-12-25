package it.domss.finanzepersonali

import android.content.Context
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.util.Locale

/** Aspetto scelto dall'utente su questo telefono (Impostazioni → Aspetto). */
internal data class Look(
    val mode: String = "dark",
    val oled: Boolean = false,
    /** Colori presi dallo sfondo del telefono (Material You, da Android 12). */
    val dynamic: Boolean = false,
    val accentHex: String = DEFAULT_ACCENT_HEX,
    /** Piccole vibrazioni e movimenti. */
    val effects: Boolean = true,
) {
    fun save(context: Context) = context.getSharedPreferences(PREFS, 0).edit().putString("mode", mode).putBoolean("oled", oled)
        .putBoolean("dynamic", dynamic).putString("accent_hex", accentHex).putBoolean("effects", effects).apply()

    companion object {
        private const val PREFS = "finance_theme"
        fun load(context: Context): Look = context.getSharedPreferences(PREFS, 0).run {
            Look(getString("mode", "dark") ?: "dark", getBoolean("oled", false), getBoolean("dynamic", false),
                getString("accent_hex", DEFAULT_ACCENT_HEX) ?: DEFAULT_ACCENT_HEX, getBoolean("effects", true))
        }
    }
}

internal val dynamicColorsAvailable: Boolean get() = Build.VERSION.SDK_INT >= 31

/** I colori usati da tutte le schermate. Quelli che hanno un significato (rosso, arancione) non seguono il telefono. */
internal data class Palette(
    val dark: Boolean, val ink: Color, val panel: Color, val panelHigh: Color, val onInk: Color, val muted: Color, val hairline: Color,
    val accent: Color, val onAccent: Color, val hero: Color, val onHero: Color, val onHeroMuted: Color,
    val danger: Color, val warning: Color, val dangerBox: Color, val noticeBox: Color,
)

private val DARK = Palette(true, Color(0xFF0B1220), Color(0xFF151F30), Color(0xFF1F2B40), Color(0xFFE7ECF5), Color(0xFFA0AEC2), Color(0xFF29374D),
    Color(0xFFA8F06A), Color(0xFF0B1220), Color(0xFF17362F), Color(0xFFFFFFFF), Color(0xFFD4E4D9),
    Color(0xFFFF8288), Color(0xFFFFC46B), Color(0xFF4A202A), Color(0xFF1E382E))
private val LIGHT = Palette(false, Color(0xFFF3F6F4), Color(0xFFFFFFFF), Color(0xFFE6ECE8), Color(0xFF14201B), Color(0xFF54635C), Color(0xFFD3DCD6),
    Color(0xFF2F6B10), Color(0xFFFFFFFF), Color(0xFFD5EFC4), Color(0xFF14201B), Color(0xFF3A5236),
    Color(0xFFB3261E), Color(0xFF8A5300), Color(0xFFFBE0DE), Color(0xFFDDF0D2))

private fun contrast(a: Color, b: Color): Float { val x = a.luminance() + .05f; val y = b.luminance() + .05f; return if (x > y) x / y else y / x }

/** Il colore scelto, scurito (tema chiaro) o schiarito (tema scuro) quanto basta per leggerlo su [background]. */
internal fun readableAccent(color: Color, background: Color, dark: Boolean): Color {
    var out = color
    repeat(20) { if (contrast(out, background) >= 4.5f) return out; out = lerp(out, if (dark) Color.White else Color.Black, .1f) }
    return out
}

private fun readableOn(color: Color) = if (contrast(Color(0xFF0B1220), color) >= contrast(Color.White, color)) Color(0xFF0B1220) else Color.White

/** Logica pura (testata): dai colori scelti alla tavolozza. [system] sono i colori del telefono, se richiesti e disponibili. */
internal fun buildPalette(dark: Boolean, oled: Boolean, accent: Color, system: ColorScheme? = null): Palette {
    var p = if (dark) DARK else LIGHT
    p = if (system != null) p.copy(ink = system.surface, panel = system.surfaceContainer, panelHigh = system.surfaceContainerHighest, onInk = system.onSurface, muted = system.onSurfaceVariant,
        hairline = system.outlineVariant, accent = system.primary, onAccent = system.onPrimary, hero = system.primaryContainer, onHero = system.onPrimaryContainer,
        onHeroMuted = lerp(system.onPrimaryContainer, system.primaryContainer, .2f), noticeBox = system.secondaryContainer)
    else {
        val readable = readableAccent(accent, p.panel, dark)
        p.copy(accent = readable, onAccent = readableOn(readable))
    }
    // Nero OLED: lo sfondo è nero puro (pixel spenti); i riquadri restano appena visibili.
    if (dark && oled) p = p.copy(ink = Color.Black, panel = lerp(p.panel, Color.Black, .4f), panelHigh = lerp(p.panelHigh, Color.Black, .25f), hero = lerp(p.hero, Color.Black, .35f))
    return p
}

internal fun paletteFor(context: Context, look: Look, systemDark: Boolean): Palette {
    val dark = when (look.mode) { "light" -> false; "system" -> systemDark; else -> true }
    val system = if (look.dynamic && dynamicColorsAvailable) (if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)) else null
    return buildPalette(dark, look.oled, parseAccentColor(look.accentHex), system)
}

internal val paletteState = mutableStateOf(DARK)
internal val effectsState = mutableStateOf(true)
/** Importi coperti da puntini, con l'occhio in alto. */
internal val hideAmountsState = mutableStateOf(false)

internal const val DEFAULT_ACCENT_HEX = "#A8F06A"
internal val Ink: Color get() = paletteState.value.ink
internal val Panel: Color get() = paletteState.value.panel
internal val PanelHigh: Color get() = paletteState.value.panelHigh
internal val OnInk: Color get() = paletteState.value.onInk
internal val Muted: Color get() = paletteState.value.muted
internal val Hairline: Color get() = paletteState.value.hairline
internal val Mint: Color get() = paletteState.value.accent
internal val AccentForeground: Color get() = paletteState.value.onAccent
internal val Hero: Color get() = paletteState.value.hero
internal val OnHero: Color get() = paletteState.value.onHero
internal val OnHeroMuted: Color get() = paletteState.value.onHeroMuted
internal val Danger: Color get() = paletteState.value.danger
internal val Warning: Color get() = paletteState.value.warning
internal val DangerBox: Color get() = paletteState.value.dangerBox
internal val NoticeBox: Color get() = paletteState.value.noticeBox

/** Importo da mostrare sullo schermo: come [money], ma coperto se l'utente ha scelto di nascondere le cifre. */
internal fun cash(value: Double, currency: String = "EUR"): String = if (hideAmountsState.value) "•••• " + (if (currency == "USD") "USD" else "€") else money(value, currency)

internal fun parseAccentColor(hex: String): Color = runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Color(0xFFA8F06A))
internal fun accentHex(color: Color): String = String.format(Locale.ROOT, "#%06X", 0xFFFFFF and color.toArgb())

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun FinanceTheme(look: Look, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val p = paletteFor(context, look, isSystemInDarkTheme())
    if (paletteState.value != p) paletteState.value = p
    SideEffect { effectsState.value = look.effects }
    val scheme = (if (p.dark) darkColorScheme() else lightColorScheme()).copy(
        primary = p.accent, onPrimary = p.onAccent, primaryContainer = p.hero, onPrimaryContainer = p.onHero, secondary = p.accent, onSecondary = p.onAccent,
        secondaryContainer = p.panelHigh, onSecondaryContainer = p.onInk, background = p.ink, onBackground = p.onInk, surface = p.panel, onSurface = p.onInk,
        surfaceVariant = p.panelHigh, onSurfaceVariant = p.muted, outline = p.muted, outlineVariant = p.hairline, error = p.danger,
        surfaceContainerLowest = p.ink, surfaceContainerLow = p.panel, surfaceContainer = p.panel, surfaceContainerHigh = p.panel, surfaceContainerHighest = p.panelHigh, surfaceTint = p.accent,
    )
    MaterialExpressiveTheme(
        colorScheme = scheme,
        motionScheme = if (look.effects) MotionScheme.expressive() else MotionScheme.standard(),
        shapes = Shapes(small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(18.dp), large = RoundedCornerShape(24.dp), extraLarge = RoundedCornerShape(30.dp)),
        content = { CompositionLocalProvider(LocalContentColor provides p.onInk, content = content) },
    )
}
