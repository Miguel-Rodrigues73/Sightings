package pt.sightings.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import pt.sightings.app.navigation.SightingsApp
import pt.sightings.core.ui.theme.SightingsTheme

/** Single-activity app: every screen is a Compose destination in SightingsApp's NavHost. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as SightingsApplication).container
        setContent {
            SightingsTheme {
                SightingsApp(container)
            }
        }
    }
}
