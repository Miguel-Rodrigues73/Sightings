package pt.sightings.feature.capture

import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.os.Build
import java.io.File

/** Records a short sound with the microphone. An interface so the ViewModel can be tested. */
interface SoundRecorder {
    /** False on devices without a microphone: the screen hides the sound section. */
    val isAvailable: Boolean

    /** Starts a new recording. Returns false if the microphone couldn't be opened. */
    fun start(): Boolean

    /** Current loudness, 0..1, for the level meter. */
    fun level(): Float

    /** Stops and returns the recorded file, or null if nothing usable was recorded. */
    fun stop(): File?

    /** Stops and throws the recording away. */
    fun cancel()
}

/**
 * Microphone recording with [MediaRecorder]: AAC in an .m4a file, mono, 44.1 kHz, 64 kb/s
 * (about 240 KB for the 30-second maximum). Files go to the app's cache; publishing copies the
 * one you keep into the upload queue.
 */
class MicRecorder(context: Context) : SoundRecorder {

    private val appContext = context.applicationContext
    private val dir: File get() = File(appContext.cacheDir, "recordings").apply { mkdirs() }
    private var recorder: MediaRecorder? = null
    private var output: File? = null

    override val isAvailable: Boolean =
        appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_MICROPHONE)

    override fun start(): Boolean {
        cancel()
        val file = File(dir, "sound_${System.currentTimeMillis()}.m4a")
        val newRecorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(appContext)
        } else {
            @Suppress("DEPRECATION") MediaRecorder()
        }
        return try {
            newRecorder.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioChannels(1)
                setAudioSamplingRate(44_100)
                setAudioEncodingBitRate(64_000)
                setOutputFile(file.absolutePath)
                prepare()
                start()
            }
            recorder = newRecorder
            output = file
            true
        } catch (e: Exception) { // no permission, microphone in use by another app, ...
            newRecorder.release()
            file.delete()
            false
        }
    }

    override fun level(): Float = try {
        (recorder?.maxAmplitude ?: 0) / 32_767f
    } catch (e: IllegalStateException) {
        0f
    }

    override fun stop(): File? {
        val current = recorder ?: return null
        val file = output
        recorder = null
        output = null
        return try {
            current.stop()
            file?.takeIf { it.length() > 0 }
        } catch (e: RuntimeException) { // stopped before any audio was captured
            file?.delete()
            null
        } finally {
            current.release()
        }
    }

    override fun cancel() {
        stop()?.delete()
    }
}
