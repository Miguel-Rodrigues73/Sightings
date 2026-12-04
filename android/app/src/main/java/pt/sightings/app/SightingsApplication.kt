package pt.sightings.app

import android.app.Application

class SightingsApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // Later: notification channels and WorkManager jobs (upload queue, notification polling).
    }
}
