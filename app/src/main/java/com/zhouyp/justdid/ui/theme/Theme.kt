package com.zhouyp.justdid.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color

internal val LightJournal = lightColorScheme(
    primary = Color(0xFF24558F),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDDEAFF),
    onPrimaryContainer = Color(0xFF153D6A),
    secondary = Color(0xFF4C657C),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE0EBF6),
    onSecondaryContainer = Color(0xFF2A4359),
    tertiary = Color(0xFF366450),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD4EDDF),
    onTertiaryContainer = Color(0xFF1A4935),
    background = Color(0xFFF1F5FA),
    onBackground = Color(0xFF172637),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF172637),
    surfaceVariant = Color(0xFFEAF0F7),
    onSurfaceVariant = Color(0xFF4D6074),
    outline = Color(0xFF697E92),
    outlineVariant = Color(0xFFCFDCE9),
    surfaceContainer = Color(0xFFE7EEF6),
    surfaceContainerLow = Color(0xFFF6F9FC),
    surfaceContainerHigh = Color(0xFFE0E9F4)
)

internal val DarkJournal = darkColorScheme(
    primary = Color(0xFFAFCFFF),
    onPrimary = Color(0xFF13365B),
    primaryContainer = Color(0xFF213E60),
    onPrimaryContainer = Color(0xFFDAE9FF),
    secondary = Color(0xFFB7CBDF),
    onSecondary = Color(0xFF20394E),
    secondaryContainer = Color(0xFF2B4457),
    onSecondaryContainer = Color(0xFFD9E8F5),
    tertiary = Color(0xFFA0D2B7),
    onTertiary = Color(0xFF153F2C),
    tertiaryContainer = Color(0xFF254F3C),
    onTertiaryContainer = Color(0xFFD2F0E0),
    background = Color(0xFF0F1924),
    onBackground = Color(0xFFE2EBF5),
    surface = Color(0xFF192635),
    onSurface = Color(0xFFE2EBF5),
    surfaceVariant = Color(0xFF263849),
    onSurfaceVariant = Color(0xFFBCCBDD),
    outline = Color(0xFF879AAF),
    outlineVariant = Color(0xFF3A4D5E),
    surfaceContainer = Color(0xFF223142),
    surfaceContainerLow = Color(0xFF182636),
    surfaceContainerHigh = Color(0xFF293B4E)
)

@Composable
fun JustDidTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colors=if(darkTheme) DarkJournal else LightJournal
    MaterialTheme(colorScheme=colors,typography=Typography) {
        CompositionLocalProvider(LocalJustDidTokens provides resolveJustDidTokens(colors),content=content)
    }
}
