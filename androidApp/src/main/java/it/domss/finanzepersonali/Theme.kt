package it.domss.finanzepersonali

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.luminance
import java.util.Locale

internal val Ink = Color(0xFF0B1220)

internal val Panel = Color(0xFF151F30)

internal const val DEFAULT_ACCENT_HEX = "#A8F06A"

internal val accentColorState = mutableStateOf(Color(0xFFA8F06A))

internal val Mint: Color get() = accentColorState.value

internal val AccentForeground: Color get() = if (Mint.luminance() > .42f) Ink else Color(0xFFF8FAFC)

internal fun parseAccentColor(hex: String): Color = runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Color(0xFFA8F06A))

internal fun accentHex(color: Color): String = String.format(Locale.ROOT, "#%06X", 0xFFFFFF and color.toArgb())

internal val Muted = Color(0xFFA0AEC2)

internal val Hairline = Color(0xFF29374D)
