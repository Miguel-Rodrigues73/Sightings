package pt.sightings.core.ui.components

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import pt.sightings.core.data.model.Category
import pt.sightings.core.data.model.Sighting
import pt.sightings.core.data.model.SightingSource
import pt.sightings.core.ui.R
import pt.sightings.core.ui.labelRes
import pt.sightings.core.ui.theme.SightingsTheme
import java.util.Locale
import kotlin.math.roundToInt

/** One sighting in a list. Lists always load the thumbnail, never the full photo. */
@Composable
fun SightingCard(
    sighting: Sighting,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** Shown on the photo when sorting by distance. */
    distanceMeters: Double? = null,
) {
    Card(onClick = onClick, modifier = modifier.fillMaxWidth()) {
        Box {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(sighting.thumbUrl)
                    .crossfade(true)
                    .build(),
                contentDescription = stringResource(R.string.cd_sighting_photo, sighting.title),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(4f / 3f)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            )
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
            ) {
                val sourceLabel = stringResource(
                    if (sighting.source == SightingSource.LIVE) R.string.source_live else R.string.source_imported,
                )
                Text(
                    if (sighting.audioUrl != null) stringResource(R.string.source_with_sound, sourceLabel) else sourceLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
            if (distanceMeters != null) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
                ) {
                    Text(
                        distanceLabel(distanceMeters),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
        }
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                sighting.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                stringResource(
                    R.string.sighting_byline,
                    stringResource(sighting.category.labelRes()),
                    sighting.authorUsername,
                    DateUtils.getRelativeTimeSpanString(sighting.createdAtMillis).toString(),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            MetricsRow(sighting)
        }
    }
}

/** "350 m away", "1.2 km away", "48 km away". */
@Composable
private fun distanceLabel(meters: Double): String = when {
    meters < 1_000 -> stringResource(R.string.distance_m, (meters / 10).roundToInt() * 10)
    meters < 10_000 -> stringResource(R.string.distance_km, String.format(Locale.getDefault(), "%.1f", meters / 1_000))
    else -> stringResource(R.string.distance_km, (meters / 1_000).roundToInt().toString())
}

@Composable
fun MetricsRow(sighting: Sighting, modifier: Modifier = Modifier) {
    val resources = LocalContext.current.resources
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Default.Star,
                contentDescription = stringResource(R.string.cd_rating),
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(16.dp),
            )
            Text(
                if (sighting.ratingCount > 0) String.format(Locale.getDefault(), "%.1f", sighting.ratingAvg) else "–",
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(start = 2.dp),
            )
        }
        Text(
            resources.getQuantityString(R.plurals.views, sighting.viewCount, sighting.viewCount),
            style = MaterialTheme.typography.labelMedium,
        )
        Text(
            resources.getQuantityString(R.plurals.comments, sighting.commentCount, sighting.commentCount),
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

internal val PreviewSighting = Sighting(
    id = 1, authorId = 1, authorUsername = "ana_birds", title = "Little egret fishing",
    description = "Low tide at the Douro estuary.", category = Category.BIRD, source = SightingSource.LIVE,
    photoUrl = "", thumbUrl = "", latitude = 41.14, longitude = -8.66, headingDeg = 270.0,
    lightLux = 12000.0, pressureHpa = null, takenAtMillis = 0, createdAtMillis = System.currentTimeMillis(),
    viewCount = 24, commentCount = 3, likeCount = 5, ratingCount = 2, ratingAvg = 4.5, popularity = 52,
)

@Preview(showBackground = true)
@Composable
private fun SightingCardPreview() {
    SightingsTheme { SightingCard(PreviewSighting, onClick = {}, modifier = Modifier.padding(16.dp)) }
}
