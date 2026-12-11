package com.miraj.paylink.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Amber = Color(0xFFF0B429)
val Mint = Color(0xFF3DD9B3)
val Danger = Color(0xFFFF5C5C)
val Ink = Color(0xFF0F1419)
val Card = Color(0xFF1A2129)
val CardHigh = Color(0xFF232C36)
val Muted = Color(0xFF8B98A5)

private val scheme = darkColorScheme(
    primary = Amber,
    onPrimary = Ink,
    secondary = Mint,
    onSecondary = Ink,
    background = Ink,
    onBackground = Color(0xFFE7ECF0),
    surface = Card,
    onSurface = Color(0xFFE7ECF0),
    surfaceVariant = CardHigh,
    onSurfaceVariant = Muted,
    surfaceContainer = Card,
    surfaceContainerHigh = CardHigh,
    error = Danger,
    outline = Color(0xFF34404C),
)

@Composable
fun PayLinkTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, content = content)
}
