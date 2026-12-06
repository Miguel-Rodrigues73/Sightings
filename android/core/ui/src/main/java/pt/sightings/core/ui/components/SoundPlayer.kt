package pt.sightings.core.ui.components

import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import pt.sightings.core.ui.R

private enum class PlayerState { IDLE, LOADING, PLAYING, PAUSED, ERROR }

/**
 * Play / pause for a short sound: a file path (the recording on the Post screen) or a URL (a
 * published sighting; streamed, nothing is downloaded first). The player is released when this
 * leaves the screen. If it can't play (offline, server down), it says so and offers a retry.
 */
@Composable
fun SoundPlayer(source: String, modifier: Modifier = Modifier, knownDurationMillis: Long = 0) {
    var player by remember(source) { mutableStateOf<MediaPlayer?>(null) }
    var state by remember(source) { mutableStateOf(PlayerState.IDLE) }
    var positionMs by remember(source) { mutableIntStateOf(0) }
    var durationMs by remember(source) { mutableIntStateOf(knownDurationMillis.toInt()) }

    DisposableEffect(source) {
        onDispose {
            player?.release()
            player = null
        }
    }
    LaunchedEffect(state) {
        while (state == PlayerState.PLAYING) {
            positionMs = player?.currentPosition ?: 0
            delay(200)
        }
    }

    fun toggle() {
        val current = player
        when (state) {
            PlayerState.PLAYING -> {
                current?.pause()
                state = PlayerState.PAUSED
            }
            PlayerState.PAUSED -> {
                current?.start()
                state = PlayerState.PLAYING
            }
            PlayerState.LOADING -> Unit
            PlayerState.IDLE, PlayerState.ERROR -> {
                current?.release()
                state = PlayerState.LOADING
                player = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build(),
                    )
                    setOnPreparedListener { prepared ->
                        durationMs = prepared.duration.coerceAtLeast(0)
                        prepared.start()
                        state = PlayerState.PLAYING
                    }
                    setOnCompletionListener { done ->
                        done.seekTo(0)
                        positionMs = 0
                        state = PlayerState.PAUSED
                    }
                    setOnErrorListener { _, _, _ ->
                        state = PlayerState.ERROR
                        true
                    }
                    try {
                        setDataSource(source)
                        prepareAsync()
                    } catch (e: Exception) {
                        state = PlayerState.ERROR
                    }
                }
            }
        }
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FilledTonalIconButton(onClick = ::toggle) {
            when (state) {
                PlayerState.LOADING -> CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                PlayerState.PLAYING -> PauseIcon()
                PlayerState.ERROR -> Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.cd_sound_retry))
                else -> Icon(Icons.Default.PlayArrow, contentDescription = stringResource(R.string.cd_sound_play))
            }
        }
        if (state == PlayerState.ERROR) {
            Text(
                stringResource(R.string.sound_unavailable),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.weight(1f),
            )
        } else {
            LinearProgressIndicator(
                progress = { if (durationMs > 0) positionMs.toFloat() / durationMs else 0f },
                modifier = Modifier.weight(1f),
            )
            Text(
                "${formatClock(positionMs.toLong())} / ${formatClock(durationMs.toLong())}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** The core icon set has no pause icon: two bars. */
@Composable
private fun PauseIcon() {
    val color = MaterialTheme.colorScheme.onSecondaryContainer
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.width(4.dp).height(14.dp).background(color))
        Box(Modifier.width(4.dp).height(14.dp).background(color))
    }
}

/** 12_400 ms → "0:12". */
fun formatClock(millis: Long): String {
    val seconds = (millis / 1000).coerceAtLeast(0)
    return "%d:%02d".format(seconds / 60, seconds % 60)
}
