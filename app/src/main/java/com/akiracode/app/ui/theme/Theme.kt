package com.akiracode.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val AkiraBg = Color(0xFF0D1117)
val AkiraSurface = Color(0xFF161B22)
val AkiraSurfaceElevated = Color(0xFF1F2630)
val AkiraBorder = Color(0xFF30363D)
val AkiraAccent = Color(0xFF58A6FF)
val AkiraGreen = Color(0xFF3FB950)
val AkiraAmber = Color(0xFFD29922)
val AkiraRed = Color(0xFFF85149)
val AkiraTextPrimary = Color(0xFFE6EDF3)
val AkiraTextSecondary = Color(0xFF8B949E)

private val AkiraColorScheme = darkColorScheme(
    primary = AkiraAccent,
    onPrimary = Color(0xFF061326),
    secondary = AkiraGreen,
    background = AkiraBg,
    onBackground = AkiraTextPrimary,
    surface = AkiraSurface,
    onSurface = AkiraTextPrimary,
    surfaceVariant = AkiraSurfaceElevated,
    onSurfaceVariant = AkiraTextSecondary,
    outline = AkiraBorder,
    error = AkiraRed
)

@Composable
fun AkiraCodeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AkiraColorScheme,
        content = content
    )
}
