package pt.sightings.app.help

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import pt.sightings.app.R
import pt.sightings.core.ui.theme.SightingsGreen

/** One line of the "what each icon means" part. */
private data class IconHelp(val icon: ImageVector, @StringRes val title: Int, @StringRes val text: Int)

/** One "how do I…" answer. */
private data class HowTo(@StringRes val title: Int, @StringRes val text: Int)

private val iconHelp = listOf(
    IconHelp(Icons.Default.Home, R.string.help_feed_title, R.string.help_feed),
    IconHelp(Icons.Default.LocationOn, R.string.help_map_title, R.string.help_map),
    IconHelp(Icons.Default.AddCircle, R.string.help_post_title, R.string.help_post),
    IconHelp(Icons.Default.Email, R.string.help_messages_title, R.string.help_messages),
    IconHelp(Icons.Default.Person, R.string.help_profile_title, R.string.help_profile),
    IconHelp(Icons.Default.Notifications, R.string.help_activity_title, R.string.help_activity),
)

private val howTos = listOf(
    HowTo(R.string.help_live_title, R.string.help_live),
    HowTo(R.string.help_find_title, R.string.help_find),
    HowTo(R.string.help_rate_title, R.string.help_rate),
    HowTo(R.string.help_share_title, R.string.help_share),
    HowTo(R.string.help_offline_title, R.string.help_offline),
    HowTo(R.string.help_badges_title, R.string.help_badges),
)

/**
 * "How Sightings works": what each icon means and how to do the main things. Opened from the
 * (i) on the Feed, and once by itself the first time the app starts. Static text, no data.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HelpScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(stringResource(R.string.help_title)) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.help_back))
                }
            },
            windowInsets = WindowInsets(0, 0, 0, 0), // the app Scaffold already handles insets
        )
        // Readable line length on a tablet or a phone held sideways.
        Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                modifier = Modifier.widthIn(max = 640.dp).fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item { Text(stringResource(R.string.help_intro), style = MaterialTheme.typography.bodyMedium) }
                item { SectionTitle(R.string.help_icons_section) }
                items(iconHelp) { help -> IconRow(help) }
                item { HorizontalDivider() }
                item { SectionTitle(R.string.help_howto_section) }
                items(howTos) { howTo -> HowToRow(howTo) }
                item {
                    Button(onClick = onBack, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                        Text(stringResource(R.string.help_done))
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(@StringRes text: Int) {
    Text(stringResource(text), style = MaterialTheme.typography.titleMedium, color = SightingsGreen)
}

@Composable
private fun IconRow(help: IconHelp) {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        // Same icon and green as the bottom bar, so it is easy to match.
        Icon(help.icon, contentDescription = null, tint = SightingsGreen, modifier = Modifier.size(28.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(stringResource(help.title), style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(help.text),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun HowToRow(howTo: HowTo) {
    Column {
        Text(stringResource(howTo.title), style = MaterialTheme.typography.titleSmall)
        Text(
            stringResource(howTo.text),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Remembers that the help screen was shown, so it opens by itself only on the first start (and
 * again after "Clear data"). One flag that nothing observes, so plain SharedPreferences.
 */
object HelpPrefs {
    private const val FILE = "help"
    private const val KEY_SEEN = "seen"

    /** True only the first time it is called on this install; marks the help as seen. */
    fun firstTime(context: Context): Boolean {
        val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_SEEN, false)) return false
        prefs.edit().putBoolean(KEY_SEEN, true).apply()
        return true
    }
}
