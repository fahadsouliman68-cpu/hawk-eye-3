package game.hawkeye.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import game.hawkeye.R

val HawkTurquoise = Color(0xFF14C8B4)
val HawkGold = Color(0xFFE8B44A)
val HawkInk = Color(0xFF05090C)
val HawkPanel = Color(0xFF0C1419)
val HawkPanelHigh = Color(0xFF15222A)
val HawkText = Color(0xFFE7EDF1)
val HawkMuted = Color(0xFF9FB0BB)
val HawkDanger = Color(0xFFE2574C)

private val HawkColors = darkColorScheme(
    primary = HawkTurquoise,
    onPrimary = Color(0xFF03110F),
    secondary = HawkGold,
    onSecondary = Color(0xFF1B1405),
    background = HawkInk,
    onBackground = HawkText,
    surface = HawkPanel,
    onSurface = HawkText,
    surfaceVariant = HawkPanelHigh,
    onSurfaceVariant = HawkMuted,
    error = HawkDanger,
    onError = Color.White
)

@Composable
fun HawkEyeTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = HawkColors, content = content)
}

/** Dark cinematic backdrop used by every screen. */
@Composable
fun CinematicBackground(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF101A20), HawkInk, Color(0xFF020507)),
                    center = Offset(500f, 450f),
                    radius = 1400f
                )
            )
    ) {
        content()
    }
}

@Suppress("unused")
internal val appLabelRes = R.string.app_name
