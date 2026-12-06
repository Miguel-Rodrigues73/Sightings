package pt.sightings.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import pt.sightings.core.data.profile.Avatars

/**
 * A user's profile photo, or their initial on a colour derived from the username. The initial
 * is drawn first and the photo on top, so it still shows while loading, offline, or when the
 * user has no photo (the server answers 404).
 */
@Composable
fun Avatar(username: String, modifier: Modifier = Modifier, size: Dp = 40.dp, userId: Long? = null) {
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
        if (userId != null) {
            val version by Avatars.version.collectAsState()
            AsyncImage(
                model = Avatars.url(userId, version),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}
