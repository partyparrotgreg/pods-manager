package dev.greg.pods.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Status accents that keep their meaning whatever the wallpaper-derived scheme is.
 * Low battery uses the scheme's error colour; charging needs a green the scheme does not have.
 */
object PodsAccents {
    val charging: Color
        @Composable get() = if (isSystemInDarkTheme()) Color(0xFF7DDC8C) else Color(0xFF1B873F)

    val inEar: Color
        @Composable get() = if (isSystemInDarkTheme()) Color(0xFF8AB4F8) else Color(0xFF1A73E8)

    val low: Color
        @Composable get() = MaterialTheme.colorScheme.error
}

/** At or below this level a battery counts as low. */
const val LOW_BATTERY_PERCENT = 20
