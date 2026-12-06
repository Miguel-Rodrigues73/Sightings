package pt.sightings.core.data.upload

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import pt.sightings.core.data.error.ErrorKind
import pt.sightings.core.data.error.apiCall
import pt.sightings.core.data.error.toAppException
import pt.sightings.core.data.local.PendingUploadEntity
import pt.sightings.core.data.local.SightingDao
import pt.sightings.core.data.local.UploadDao
import pt.sightings.core.data.model.Category
import pt.sightings.core.data.model.PendingUpload
import pt.sightings.core.data.model.SightingDraft
import pt.sightings.core.data.model.UploadState
import pt.sightings.core.data.network.SightingsApi
import pt.sightings.core.data.repository.toEntity
import java.io.File
import java.time.Instant
import java.util.UUID

/** Result of one pass of the upload worker. */
data class UploadOutcome(val publishedTitles: List<String>, val retryLater: Boolean)

/**
 * Offline-first publishing: a new sighting is first saved on the phone (photo copied into app
 * storage + a row in pending_uploads), then WorkManager uploads it whenever there is a network.
 * The capture screen never waits for the server, and nothing is lost offline.
 */
interface UploadRepository {
    fun observePending(): Flow<List<PendingUpload>>

    /**
     * Saves the draft locally and schedules the upload. Returns the pending upload's id (it
     * disappears from [observePending] once published). Fails only if the photo can't be read.
     */
    suspend fun enqueue(draft: SightingDraft): Result<Long>

    suspend fun retry(id: Long)

    suspend fun discard(id: Long)

    /** Called by [UploadWorker]: uploads everything that can be uploaded right now. */
    suspend fun uploadPending(): UploadOutcome
}

class OfflineFirstUploadRepository(
    private val context: Context,
    private val uploadDao: UploadDao,
    private val sightingDao: SightingDao,
    private val api: SightingsApi,
    private val baseUrl: String,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : UploadRepository {

    private val uploadsDir: File get() = File(context.filesDir, "uploads").apply { mkdirs() }

    override fun observePending(): Flow<List<PendingUpload>> =
        uploadDao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override suspend fun enqueue(draft: SightingDraft): Result<Long> = withContext(ioDispatcher) {
        apiCall {
            // Copy the original bytes (keeps EXIF orientation; the server rotates and resizes).
            val target = File(uploadsDir, "${UUID.randomUUID()}.jpg")
            context.contentResolver.openInputStream(Uri.parse(draft.photoUri)).use { input ->
                requireNotNull(input) { "Photo not readable" }
                target.outputStream().use { output -> input.copyTo(output) }
            }
            // The recording lives in the cache, which Android may clear: keep our own copy too.
            val audio = draft.audioPath?.let(::File)?.takeIf { it.exists() && it.length() > 0 }?.let { recording ->
                File(uploadsDir, "${target.nameWithoutExtension}.m4a").also { recording.copyTo(it, overwrite = true) }
            }
            val id = uploadDao.insert(
                PendingUploadEntity(
                    title = draft.title.trim(),
                    description = draft.description.trim(),
                    category = draft.category.name,
                    source = draft.source.name,
                    photoPath = target.absolutePath,
                    latitude = draft.latitude,
                    longitude = draft.longitude,
                    headingDeg = draft.headingDeg,
                    lightLux = draft.lightLux,
                    pressureHpa = draft.pressureHpa,
                    takenAt = draft.takenAtMillis,
                    createdAt = System.currentTimeMillis(),
                    state = UploadState.QUEUED.name,
                    audioPath = audio?.absolutePath,
                ),
            )
            UploadScheduler.schedule(context)
            id
        }
    }

    override suspend fun retry(id: Long) = withContext(ioDispatcher) {
        uploadDao.setState(id, UploadState.QUEUED.name, addAttempt = 0, error = null)
        UploadScheduler.schedule(context)
    }

    override suspend fun discard(id: Long) = withContext(ioDispatcher) {
        uploadDao.get(id)?.let { row ->
            File(row.photoPath).delete()
            row.audioPath?.let { File(it).delete() }
        }
        uploadDao.delete(id)
    }

    override suspend fun uploadPending(): UploadOutcome = withContext(ioDispatcher) {
        uploadDao.resetInterrupted()
        val published = mutableListOf<String>()
        for (item in uploadDao.uploadable()) {
            val photo = File(item.photoPath)
            if (!photo.exists()) {
                uploadDao.setState(item.id, UploadState.FAILED.name, addAttempt = 1, error = "Photo file missing")
                continue
            }
            uploadDao.setState(item.id, UploadState.UPLOADING.name, addAttempt = 1, error = null)
            try {
                // A missing sound file doesn't block the sighting: it's published without it.
                val audio = item.audioPath?.let(::File)?.takeIf { it.exists() }
                val created = api.create(photoPart(photo), audio?.let(::audioPart), fields(item))
                // Show it in the feeds right away, without waiting for a refresh.
                sightingDao.upsertAll(listOf(created.toEntity(baseUrl)))
                uploadDao.delete(item.id)
                photo.delete()
                audio?.delete()
                published += item.title
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) {
                    uploadDao.setState(item.id, UploadState.QUEUED.name, addAttempt = 0, error = null)
                    throw e
                }
                val error = e.toAppException()
                when (error.kind) {
                    // Temporary: keep it queued and let WorkManager retry with backoff.
                    ErrorKind.NETWORK, ErrorKind.SERVICE_UNAVAILABLE, ErrorKind.SERVER,
                    ErrorKind.UNAUTHORIZED, ErrorKind.UNKNOWN,
                    -> {
                        uploadDao.setState(item.id, UploadState.QUEUED.name, addAttempt = 0, error = error.kind.name)
                        return@withContext UploadOutcome(published, retryLater = true)
                    }
                    // The server refused this sighting: retrying won't help, the user decides.
                    else -> uploadDao.setState(
                        item.id, UploadState.FAILED.name, addAttempt = 0, error = error.detail ?: error.kind.name,
                    )
                }
            }
        }
        UploadOutcome(published, retryLater = false)
    }

    private fun photoPart(photo: File): MultipartBody.Part =
        MultipartBody.Part.createFormData("photo", photo.name, photo.asRequestBody("image/jpeg".toMediaType()))

    private fun audioPart(audio: File): MultipartBody.Part =
        MultipartBody.Part.createFormData("audio", audio.name, audio.asRequestBody("audio/mp4".toMediaType()))

    private fun fields(item: PendingUploadEntity): Map<String, RequestBody> = buildMap {
        fun put(name: String, value: Any?) {
            if (value != null) this[name] = value.toString().toRequestBody("text/plain".toMediaType())
        }
        put("title", item.title)
        put("description", item.description)
        put("category", item.category)
        put("source", item.source)
        put("latitude", item.latitude)
        put("longitude", item.longitude)
        put("heading_deg", item.headingDeg)
        put("light_lux", item.lightLux)
        put("pressure_hpa", item.pressureHpa)
        put("taken_at", Instant.ofEpochMilli(item.takenAt).toString())
    }

    private fun PendingUploadEntity.toDomain() = PendingUpload(
        id = id,
        title = title,
        category = Category.fromCode(category),
        photoPath = photoPath,
        state = UploadState.entries.firstOrNull { it.name == state } ?: UploadState.QUEUED,
        attempts = attempts,
        lastError = lastError,
        createdAtMillis = createdAt,
        hasAudio = audioPath != null,
    )
}
