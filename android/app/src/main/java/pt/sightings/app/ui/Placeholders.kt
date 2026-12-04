package pt.sightings.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import pt.sightings.app.R
import pt.sightings.core.ui.components.EmptyState

// Temporary screen so navigation works end to end. Replaced by :feature:capture in step 4.

@Composable
fun CapturePlaceholder() {
    EmptyState(stringResource(R.string.placeholder_capture))
}
