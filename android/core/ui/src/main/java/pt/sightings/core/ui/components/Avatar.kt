package pt.sightings.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Initial-letter avatar with a colour derived from the username (no profile photos needed). */
@Composable
fun Avatar(username: String, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val palette = listOf(
        Color(0xFF2E6B3F), Color(0xFF34659A), Color(0xFF8A5A2B), Color(0xFF7A4F8C),
        Color(0xFF1F7A72), Color(0xFF9A3B3B), Color(0xFF5B6B2E),
    )
    val color = palette[(username.lowercase().hashCode() and Int.MAX_VALUE) % palette.size]
    Box(
        modifier = modifier.size(size).clip(CircleShape).background(color),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = username.firstOrNull()?.uppercase() ?: "?",
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
            fontSize = (size.value * 0.42f).sp,
        )
    }
}
