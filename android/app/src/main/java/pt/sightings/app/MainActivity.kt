package pt.sightings.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import pt.sightings.app.navigation.SightingsApp
import pt.sightings.core.data.inbox.DeepLinks
import pt.sightings.core.data.model.DeepLink
import pt.sightings.core.ui.theme.SightingsTheme

/** Single-activity app: every screen is a Compose destination in SightingsApp's NavHost. */
class MainActivity : ComponentActivity() {

    /** Set when the app is opened from a notification; SightingsApp navigates and clears it. */
    private val pendingDeepLink = mutableStateOf<DeepLink?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Only on a fresh start: after rotation the NavHost already restored the right screen.
        if (savedInstanceState == null) pendingDeepLink.value = DeepLinks.parse(intent)
        val container = (application as SightingsApplication).container
        setContent {
            SightingsTheme {
                SightingsApp(
                    container = container,
                    deepLink = pendingDeepLink.value,
                    onDeepLinkHandled = { pendingDeepLink.value = null },
                )
            }
        }
    }

    /** A notification tapped while the app is already open. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        DeepLinks.parse(intent)?.let { pendingDeepLink.value = it }
    }
}
