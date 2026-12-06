package com.xurify.music.ui.player

import android.text.format.DateUtils
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.RepeatOne
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xurify.music.R
import com.xurify.music.ui.components.FallbackArtwork
import com.xurify.music.ui.theme.XurifyColors

@Composable
internal fun PlayerScreen(
    state: PlayerState?,
    onBack: () -> Unit,
    onAction: (PlayerAction) -> Unit,
    modifier: Modifier = Modifier,
    onReconnect: (() -> Unit)? = null,
) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 464.dp).fillMaxWidth().padding(horizontal = 16.dp)) {
            Box(Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                IconButton(onBack, Modifier.align(Alignment.CenterStart)) {
                    Icon(Icons.Outlined.KeyboardArrowDown, stringResource(R.string.collapse_player))
                }
                Text(
                    text = stringResource(R.string.now_playing),
                    style = MaterialTheme.typography.labelMedium,
                    color = XurifyColors.Muted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = 48.dp).semantics { heading() },
                )
                if (state != null) {
                    IconButton({ onAction(PlayerAction.Options) }, Modifier.align(Alignment.CenterEnd), enabled = state.libraryActionsEnabled) {
                        Icon(Icons.Outlined.MoreVert, stringResource(R.string.track_options, state.track.title))
                    }
                }
            }
            if (state == null) {
                Text(
                    stringResource(R.string.nothing_playing),
                    modifier = Modifier.padding(vertical = 16.dp),
                    color = XurifyColors.Muted,
                )
            } else {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
                    Spacer(Modifier.height(8.dp))
                    PlayerArtwork(state.artwork, Modifier.fillMaxWidth().aspectRatio(1f))
                    TrackHeading(state, onAction)
                    SeekBar(state.track.key, state.position) { onAction(PlayerAction.Seek(it)) }
                    Spacer(Modifier.height(16.dp))
                    TransportControls(state, onAction)
                    Spacer(Modifier.height(12.dp))
                    SourceControls(state, onAction)
                    if (state.phase == PlaybackPhase.Failed) {
                        Text(
                            stringResource(R.string.playback_error),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        TextButton(onClick = { onAction(PlayerAction.Retry) }) {
                            Text(stringResource(R.string.retry))
                        }
                        if (onReconnect != null) TextButton(onClick = onReconnect) {
                            Text(stringResource(R.string.drive_reauthorize))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackHeading(state: PlayerState, onAction: (PlayerAction) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 19.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(state.track.title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
            Text(state.track.artist, style = MaterialTheme.typography.bodyLarge, color = XurifyColors.Muted)
        }
        IconToggleButton(state.favourite, { onAction(PlayerAction.ToggleFavourite) }, enabled = state.libraryActionsEnabled) {
            Icon(
                if (state.favourite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                stringResource(R.string.favourite),
                tint = XurifyColors.Lime,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SeekBar(trackKey: String, position: PlaybackPosition, onSeek: (Float) -> Unit) {
    var draggedFraction by remember(trackKey, position.durationSeconds) { mutableStateOf<Float?>(null) }
    val fraction = draggedFraction ?: position.fraction
    val seekLabel = stringResource(R.string.seek)
    Slider(
        value = fraction,
        onValueChange = { draggedFraction = it },
        onValueChangeFinished = {
            draggedFraction?.let(onSeek)
            draggedFraction = null
        },
        enabled = position.canSeek,
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = seekLabel },
        thumb = {
            // Keep the slider semantics and touch area; the reference draws a rail without a knob.
            Spacer(Modifier.size(0.dp))
        },
        track = {
            Box(
                Modifier.fillMaxWidth().height(5.dp).clip(CircleShape).background(XurifyColors.Rail),
            ) {
                Box(
                    Modifier.fillMaxWidth(fraction).fillMaxHeight()
                        .clip(CircleShape).background(XurifyColors.Lime),
                )
            }
        },
    )
    val duration = position.durationSeconds
    val elapsed = draggedFraction?.let { (it.toDouble() * (duration ?: 0)).toLong() }
        ?: position.displayedElapsedSeconds
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(DateUtils.formatElapsedTime(elapsed), style = MaterialTheme.typography.bodySmall, color = XurifyColors.Muted)
        Text(
            if (position.canSeek && duration != null) DateUtils.formatElapsedTime(duration)
            else stringResource(R.string.unknown_duration),
            style = MaterialTheme.typography.bodySmall,
            color = XurifyColors.Muted,
        )
    }
}

@Composable
private fun TransportControls(state: PlayerState, onAction: (PlayerAction) -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconToggleButton(state.shuffle, { onAction(PlayerAction.ToggleShuffle) }) {
            Icon(
                Icons.Outlined.Shuffle,
                stringResource(R.string.shuffle),
                tint = if (state.shuffle) XurifyColors.Lime else XurifyColors.Text,
            )
        }
        IconButton({ onAction(PlayerAction.Previous) }, enabled = state.canSkipPrevious) {
            Icon(Icons.Filled.SkipPrevious, stringResource(R.string.previous), Modifier.size(28.dp))
        }
        PlayPause(state.phase, { onAction(PlayerAction.TogglePlayback) }, prominent = true)
        IconButton({ onAction(PlayerAction.Next) }, enabled = state.canSkipNext) {
            Icon(Icons.Filled.SkipNext, stringResource(R.string.next), Modifier.size(28.dp))
        }
        val repeatState = stringResource(when (state.repeat) {
            RepeatMode.Off -> R.string.repeat_off
            RepeatMode.All -> R.string.repeat_all
            RepeatMode.One -> R.string.repeat_one
        })
        IconButton(
            onClick = { onAction(PlayerAction.CycleRepeat) },
            modifier = Modifier.semantics { stateDescription = repeatState },
        ) {
            Icon(
                if (state.repeat == RepeatMode.One) Icons.Outlined.RepeatOne else Icons.Outlined.Repeat,
                stringResource(R.string.repeat),
                tint = if (state.repeat == RepeatMode.Off) XurifyColors.Text else XurifyColors.Lime,
            )
        }
    }
}

@Composable
private fun PlayPause(phase: PlaybackPhase, onClick: () -> Unit, prominent: Boolean) {
    val isPlaying = phase == PlaybackPhase.Playing
    val buffering = phase == PlaybackPhase.Buffering
    val label = stringResource(if (isPlaying) R.string.pause else R.string.play)
    val bufferLabel = stringResource(R.string.buffering)
    val tint = if (prominent) XurifyColors.Black else XurifyColors.Text
    val shape = if (prominent) Modifier.clip(CircleShape).background(XurifyColors.Lime) else Modifier
    Box(
        Modifier.size(if (prominent) 62.dp else 48.dp)
            .then(shape)
            .clickable(enabled = phase != PlaybackPhase.Failed, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = if (buffering) bufferLabel else label },
        contentAlignment = Alignment.Center,
    ) {
        if (buffering) {
            CircularProgressIndicator(Modifier.size(24.dp), color = tint, strokeWidth = 2.dp)
        } else {
            Icon(
                if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = null,
                modifier = Modifier.size(if (prominent) 32.dp else 24.dp),
                tint = tint,
            )
        }
    }
}

@Composable
private fun SourceControls(state: PlayerState, onAction: (PlayerAction) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(
            onClick = { onAction(PlayerAction.Download) },
            enabled = state.download == DownloadState.Available,
        ) {
            if (state.download == DownloadState.Pending) {
                val pending = stringResource(R.string.download_pending)
                CircularProgressIndicator(
                    Modifier.size(20.dp).semantics { contentDescription = pending },
                    strokeWidth = 2.dp,
                )
            } else {
                Icon(
                    Icons.Outlined.FileDownload,
                    stringResource(if (state.download == DownloadState.Complete) R.string.downloaded else R.string.download),
                )
            }
        }
        Text(
            stringResource(when (state.track.source) {
                TrackSource.GoogleDrive -> R.string.google_drive
                TrackSource.Local -> R.string.local
                TrackSource.Downloaded -> R.string.downloaded
            }),
            modifier = Modifier.weight(1f),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
            color = XurifyColors.Muted,
        )
        IconButton({ onAction(PlayerAction.Queue) }) {
            Icon(Icons.AutoMirrored.Outlined.QueueMusic, stringResource(R.string.queue))
        }
    }
}

@Composable
internal fun MiniPlayer(
    state: PlayerState,
    onExpand: () -> Unit,
    onTogglePlayback: () -> Unit,
    modifier: Modifier = Modifier,
    onToggleFavourite: (() -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(XurifyColors.Tile).padding(start = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).heightIn(min = 56.dp)
                .clickable(
                    onClickLabel = stringResource(R.string.open_now_playing),
                    role = Role.Button,
                    onClick = onExpand,
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PlayerArtwork(state.artwork, Modifier.size(36.dp))
            Column {
                Text(state.track.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    state.track.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = XurifyColors.Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (onToggleFavourite != null) {
            IconToggleButton(state.favourite, { onToggleFavourite() }, enabled = state.libraryActionsEnabled) {
                Icon(if (state.favourite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                    stringResource(R.string.favourite), tint = XurifyColors.Lime)
            }
        }
        PlayPause(state.phase, onTogglePlayback, prominent = false)
    }
}

@Composable
private fun PlayerArtwork(bytes: ByteArray?, modifier: Modifier) {
    val bitmap by produceState<ImageBitmap?>(null, bytes) {
        value = withContext(Dispatchers.Default) {
            if (bytes == null || bytes.size > 4 * 1024 * 1024) null else runCatching {
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                var sample = 1
                while (maxOf(options.outWidth, options.outHeight) / sample > 1024) sample *= 2
                options.inJustDecodeBounds = false
                options.inSampleSize = sample
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
            }.getOrNull()
        }
    }
    val image = bitmap
    if (image == null) FallbackArtwork(modifier)
    else Image(image, null, modifier.clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop)
}
