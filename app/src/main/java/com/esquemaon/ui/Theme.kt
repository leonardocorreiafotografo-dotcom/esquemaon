package com.esquemaon.ui

import com.esquemaon.*

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Paleta do EsquemaOn (dark mode discreto para usar à noite). */
object Eo {
    val Bg = Color(0xFF0D0E12)
    val Card = Color(0xFF181A20)
    val Elev = Color(0xFF20232B)      // superfície elevada (folhas, diálogos, item ativo)
    val Border = Color(0xFF262932)
    val On = Color(0xFF00E676)        // destaque "ON" e botões principais (texto escuro #0D0E12)
    val Friend = Color(0xFF7C4DFF)    // destaque "Esquema de Amigo"
    val Text = Color(0xFFF4F4F6)
    val Text2 = Color(0xFF9CA3AF)
    val Danger = Color(0xFFFF5252)
}

private val EoScheme = darkColorScheme(
    primary = Eo.On,
    onPrimary = Eo.Bg,
    secondary = Eo.Friend,
    onSecondary = Color.White,
    tertiary = Eo.Friend,
    onTertiary = Color.White,
    background = Eo.Bg,
    onBackground = Eo.Text,
    surface = Eo.Card,
    onSurface = Eo.Text,
    surfaceVariant = Eo.Card,
    onSurfaceVariant = Eo.Text2,
    outline = Eo.Border,
    outlineVariant = Eo.Border,
    error = Eo.Danger,
    onError = Eo.Bg,
)

@Composable
fun EsquemaTheme(content: @Composable () -> Unit) {
    // O app é sempre escuro, de propósito: usa-se à noite, sem chamar atenção.
    @Suppress("UNUSED_VARIABLE") val ignored = isSystemInDarkTheme()
    MaterialTheme(colorScheme = EoScheme, content = content)
}
