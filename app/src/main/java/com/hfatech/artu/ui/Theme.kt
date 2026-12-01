package com.hfatech.artu.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/** The desktop Artu palette (ui.py): deep violet background, violet and orange accents. */
object C {
    val BG = Color(0xFF1B1833)
    val CARD = Color(0xFF262248)
    val FIELD = Color(0xFF211E40)
    val LINE = Color(0xFF3A3470)
    val BTN = Color(0xFF2E2958)
    val INK = Color(0xFFF3F0FF)
    val MUTED = Color(0xFFA9A3CF)
    val ACCENT = Color(0xFF8B7DFF)
    val ORANGE = Color(0xFFF97316)
    val MINT = Color(0xFF6FE3C1)
    val PINK = Color(0xFFFF9ECB)
    val RED = Color(0xFFFF8F8F)
    val OOPS = Color(0xFF3A2338)
    val OOPS_LINE = Color(0xFF7A4460)
    val ME = Brush.linearGradient(listOf(Color(0xFF9A8BFF), Color(0xFF6A57F0)))
    val PRIMARY = Brush.linearGradient(listOf(Color(0xFFA394FF), Color(0xFF6A57F0)))
}

@Composable
fun ArtuTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = C.ACCENT, onPrimary = Color.White, secondary = C.ORANGE, onSecondary = Color.White,
            background = C.BG, onBackground = C.INK, surface = C.CARD, onSurface = C.INK, surfaceVariant = C.FIELD,
            onSurfaceVariant = C.MUTED, outline = C.LINE, error = C.RED,
        ),
        content = content,
    )
}
