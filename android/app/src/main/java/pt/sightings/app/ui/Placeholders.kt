package pt.sightings.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import pt.sightings.app.R
import pt.sightings.core.data.repository.AuthRepository
import pt.sightings.core.ui.components.EmptyState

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
