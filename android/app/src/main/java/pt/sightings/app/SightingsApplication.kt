package pt.sightings.app

import android.app.Application
import pt.sightings.core.data.inbox.InboxDependencies
import pt.sightings.core.data.inbox.InboxNotifications
import pt.sightings.core.data.inbox.InboxScheduler
import pt.sightings.core.data.inbox.InboxSync
import pt.sightings.core.data.upload.UploadDependencies
import pt.sightings.core.data.upload.UploadNotifications
import pt.sightings.core.data.upload.UploadRepository
import pt.sightings.core.data.upload.UploadScheduler

class SightingsApplication : Application(), UploadDependencies, InboxDependencies {

    lateinit var container: AppContainer
        private set

    /** Lets WorkManager's UploadWorker reach the repository without a DI framework. */
    override val uploadRepository: UploadRepository get() = container.uploadRepository

    /** Same for InboxWorker, which checks for new activity while the app is closed. */
    override val inboxSync: InboxSync get() = container.inboxSync

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        UploadNotifications.createChannel(this)
        // Anything still queued from a previous session (e.g. captured offline, app closed)
        // gets uploaded as soon as there is a network.
        UploadScheduler.schedule(this)
        InboxNotifications.createChannel(this)
        InboxScheduler.schedule(this)
    }
}
