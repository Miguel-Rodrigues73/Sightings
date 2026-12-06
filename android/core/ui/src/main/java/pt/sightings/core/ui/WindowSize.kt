package pt.sightings.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration

/**
 * True when the screen is short, e.g. a phone held sideways. Screens then save vertical space:
 * the bottom bar becomes a side rail and the feed drops its title bar.
 */
@Composable
fun isCompactHeight(): Boolean = LocalConfiguration.current.screenHeightDp < 480
