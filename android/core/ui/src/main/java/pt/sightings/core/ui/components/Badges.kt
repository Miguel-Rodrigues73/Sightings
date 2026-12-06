package pt.sightings.core.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pt.sightings.core.data.model.Badge
import pt.sightings.core.ui.R
import pt.sightings.core.ui.theme.SightingsTheme

/**
 * The picture for each badge. The server only sends ids and texts, so how a badge looks is
 * decided here; an id the app doesn't know yet (a newer server) gets a plain medal.
 * Only emoji from before Android 8 are used, so they show on every supported phone.
 */
fun badgeEmoji(id: String): String = when (id) {
    "FIRST_SIGHTING" -> "🔭"
    "REGULAR" -> "📓"
    "FIELD_RECORDER" -> "📸"
    "SOUND_HUNTER" -> "🎙️"
    "BIRDER" -> "🐦"
    "BOTANIST" -> "🌿"
    "ALL_ROUNDER" -> "🎯"
    "EXPLORER" -> "🗺️"
    "CROWD_FAVOURITE" -> "❤️"
    "CRITIC" -> "⭐"
    "COMMENTATOR" -> "💬"
    "WELL_FOLLOWED" -> "👥"
    else -> "🏅"
}

/**
 * A badge on the dashboard: earned ones are coloured, locked ones are faded with how far along
 * you are ("3 / 5"), or "can't check right now" when a service was down.
 */
@Composable
fun BadgeTile(badge: Badge, modifier: Modifier = Modifier) {
    val colors = if (badge.earned) {
        CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    } else {
        CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    }
    val current = badge.current
    val status = when {
        badge.earned -> stringResource(R.string.badge_earned)
        current == null -> stringResource(R.string.badge_unknown)
        else -> stringResource(R.string.badge_progress, current, badge.target)
    }
    Card(
        colors = colors,
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = "${badge.title}. ${badge.description}. $status"
        },
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BadgeMedal(badge, size = 40)
                Text(
                    badge.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clearAndSetSemantics {},
                )
            }
            Text(
                badge.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.clearAndSetSemantics {},
            )
            if (!badge.earned && current != null) {
                LinearProgressIndicator(
                    progress = { (current.toFloat() / badge.target).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Text(
                status,
                style = MaterialTheme.typography.labelMedium,
                color = if (badge.earned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.clearAndSetSemantics {},
            )
        }
    }
}

/** A small "🐦 Birder" chip, for the earned badges on a profile. */
@Composable
fun BadgeChip(badge: Badge, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = "${badge.title}. ${badge.description}"
        },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(start = 6.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
        ) {
            BadgeMedal(badge, size = 24)
            Text(
                badge.title,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.clearAndSetSemantics {},
            )
        }
    }
}

@Composable
private fun BadgeMedal(badge: Badge, size: Int) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size.dp)
            .clearAndSetSemantics {},
    ) {
        Surface(
            shape = CircleShape,
            color = if (badge.earned) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.outlineVariant,
            modifier = Modifier.size(size.dp),
        ) {}
        Text(
            badgeEmoji(badge.id),
            fontSize = (size * 0.5f).sp,
            modifier = Modifier.alpha(if (badge.earned) 1f else 0.35f),
        )
    }
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun BadgesPreview() {
    SightingsTheme {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BadgeChip(Badge("BIRDER", "Birder", "Publish 5 bird sightings", 5, 6, true))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BadgeTile(Badge("BIRDER", "Birder", "Publish 5 bird sightings", 5, 6, true), Modifier.weight(1f))
                BadgeTile(Badge("CRITIC", "Critic", "Rate 10 sightings", 10, 3, false), Modifier.weight(1f))
            }
            BadgeTile(Badge("WELL_FOLLOWED", "Well followed", "Have 5 followers", 5, null, false))
        }
    }
}
