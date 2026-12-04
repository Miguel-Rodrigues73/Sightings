package pt.sightings.core.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Forest = Color(0xFF2E6B3F)
private val ForestDark = Color(0xFF9AD5A6)
private val Moss = Color(0xFF55624C)
private val Bark = Color(0xFF7A5537)

private val LightColors = lightColorScheme(
    primary = Forest,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFB6F2C1),
    onPrimaryContainer = Color(0xFF002110),
    secondary = Moss,
    tertiary = Bark,
    background = Color(0xFFF7FBF3),
    surface = Color(0xFFF7FBF3),
)

private val DarkColors = darkColorScheme(
    primary = ForestDark,
    onPrimary = Color(0xFF00391C),
    primaryContainer = Color(0xFF13522B),
    onPrimaryContainer = Color(0xFFB6F2C1),
    secondary = Color(0xFFBDCBB0),
    tertiary = Color(0xFFE7BD9B),
)

/** Fixed brand palette (no dynamic colour) so screenshots in the report look consistent. */
@Composable
fun SightingsTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}
