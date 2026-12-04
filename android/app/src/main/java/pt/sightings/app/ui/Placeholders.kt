package pt.sightings.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import pt.sightings.app.R
import pt.sightings.core.data.repository.AuthRepository
import pt.sightings.core.data.repository.SightingRepository
import pt.sightings.core.ui.components.EmptyState
import pt.sightings.core.ui.components.MetricsRow

// Temporary screens so navigation works end to end on day 1. Each one is replaced by a real
// feature module (sighting, capture, profile) in the coming days.

@Composable
fun CapturePlaceholder() {
    EmptyState(stringResource(R.string.placeholder_capture))
}

@Composable
fun ProfilePlaceholder(authRepository: AuthRepository, onLogin: () -> Unit) {
    val session by authRepository.session.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val current = session
        if (current == null) {
            Button(onClick = onLogin) { Text(stringResource(R.string.action_login)) }
        } else {
            Text(
                stringResource(R.string.placeholder_profile_logged_in, current.username),
                style = MaterialTheme.typography.titleLarge,
            )
            Text(stringResource(R.string.placeholder_profile_next))
            Button(onClick = { scope.launch { authRepository.logout() } }) {
                Text(stringResource(R.string.action_logout))
            }
        }
    }
}

/** Reads the sighting from the local cache, so it also opens offline. */
@Composable
fun SightingPlaceholder(id: Long, repository: SightingRepository, onBack: () -> Unit) {
    val sightingFlow = remember(id) { repository.observeSighting(id) }
    val sighting by sightingFlow.collectAsStateWithLifecycle(initialValue = null)
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
        }
        val current = sighting
        if (current == null) {
            EmptyState(stringResource(R.string.placeholder_detail_missing))
        } else {
            AsyncImage(
                model = current.photoUrl,
                contentDescription = current.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(4f / 3f)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            )
            Column(modifier = Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(current.title, style = MaterialTheme.typography.headlineSmall)
                Text(current.description, style = MaterialTheme.typography.bodyMedium)
                MetricsRow(current)
                Text(
                    stringResource(R.string.placeholder_detail_next),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
