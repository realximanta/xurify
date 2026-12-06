package com.xurify.music.playback

import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.xurify.music.R
import com.xurify.music.drive.DriveTrack
import com.xurify.music.ui.player.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class PlaybackController(private val context: Context) {
    private val handler = Handler(Looper.getMainLooper())
    private val future = MediaController.Builder(context,
        SessionToken(context, ComponentName(context, PlaybackService::class.java))).buildAsync()
    private var controller: MediaController? = null
    private var closed = false
    private val mutable = MutableStateFlow<PlayerState?>(null)
    val state = mutable.asStateFlow()
    private val readyMutable = MutableStateFlow(false)
    val ready = readyMutable.asStateFlow()
    private val poll = object : Runnable {
        override fun run() {
            publish()
            handler.postDelayed(this, 500)
        }
    }

    init {
        future.addListener({
            if (!closed) {
                controller = runCatching { future.get() }.getOrNull()
                readyMutable.value = controller != null
                handler.post(poll)
            }
        }, ContextCompat.getMainExecutor(context))
    }

    fun play(tracks: List<DriveTrack>, chosen: DriveTrack) {
        val player = controller ?: return
        if (PlaybackBoundary.blocked || chosen !in tracks) return
        val queue = tracks.filter { it.accountKey == chosen.accountKey }.distinctBy { it.fileId }
        val index = queue.indexOf(chosen)
        if (index < 0) return
        val items = queue.map { it.mediaItem() }
        val position = context.getSharedPreferences("playback-resume", Context.MODE_PRIVATE)
            .getLong(playbackKey(items[index].mediaId, "", null), 0)
        player.setMediaItems(items, index, position.coerceAtLeast(0))
        player.prepare()
        player.play()
        publish()
    }

    fun selectQueue(index: Int) {
        val player = controller ?: return
        if (PlaybackBoundary.blocked || index !in 0 until player.mediaItemCount) return
        player.seekToDefaultPosition(index)
        player.prepare()
        player.play()
        publish()
    }

    fun action(action: PlayerAction) {
        val player = controller ?: return
        if (PlaybackBoundary.blocked || player.currentMediaItem == null) return
        when (action) {
            PlayerAction.TogglePlayback -> if (player.playWhenReady && player.playbackState != Player.STATE_ENDED) {
                player.pause()
            } else {
                if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition()
                if (player.playbackState == Player.STATE_IDLE) player.prepare()
                player.play()
            }
            PlayerAction.Previous -> player.seekToPrevious()
            PlayerAction.Next -> player.seekToNext()
            PlayerAction.ToggleShuffle -> player.shuffleModeEnabled = !player.shuffleModeEnabled
            PlayerAction.CycleRepeat -> player.repeatMode = nextRepeat(player.repeatMode)
            PlayerAction.Retry -> { player.prepare(); player.play() }
            is PlayerAction.Seek -> {
                val duration = player.duration
                if (player.isCurrentMediaItemSeekable && duration > 0 && action.fraction.isFinite())
                    player.seekTo((duration * action.fraction.coerceIn(0f, 1f)).toLong())
            }
            else -> Unit
        }
        publish()
    }

    private fun summary(item: MediaItem, metadata: androidx.media3.common.MediaMetadata = item.mediaMetadata) =
        TrackSummary(item.mediaId, metadata.title?.toString() ?: item.mediaMetadata.title?.toString().orEmpty(),
            metadata.artist?.toString() ?: item.mediaMetadata.artist?.toString() ?: context.getString(R.string.unknown_artist), if (android.net.Uri.parse(item.mediaId).authority == "local") TrackSource.Local else TrackSource.GoogleDrive)

    private fun publish() {
        val player = controller
        val item = player?.currentMediaItem
        if (player == null || item == null || PlaybackBoundary.blocked) {
            mutable.value = null
            return
        }
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 && player.isCurrentMediaItemSeekable }
        mutable.value = PlayerState(
            track = summary(item, player.mediaMetadata),
            phase = when {
                player.playerError != null -> PlaybackPhase.Failed
                player.playbackState == Player.STATE_BUFFERING && player.playWhenReady -> PlaybackPhase.Buffering
                player.isPlaying -> PlaybackPhase.Playing
                else -> PlaybackPhase.Paused
            },
            position = PlaybackPosition(player.currentPosition.coerceAtLeast(0) / 1000, duration?.div(1000)),
            shuffle = player.shuffleModeEnabled,
            repeat = when (player.repeatMode) {
                Player.REPEAT_MODE_ONE -> RepeatMode.One
                Player.REPEAT_MODE_ALL -> RepeatMode.All
                else -> RepeatMode.Off
            },
            canSkipPrevious = player.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS),
            canSkipNext = player.hasNextMediaItem(),
            artwork = player.mediaMetadata.artworkData?.takeIf { it.size <= 4 * 1024 * 1024 },
            queue = List(player.mediaItemCount) { summary(player.getMediaItemAt(it)) },
            queueIndex = player.currentMediaItemIndex,
            libraryActionsEnabled = false,
        )
    }

    fun close() {
        closed = true
        handler.removeCallbacks(poll)
        MediaController.releaseFuture(future)
        controller = null
    }
}

internal fun nextRepeat(mode: Int): Int = when (mode) {
    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
    Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
    else -> Player.REPEAT_MODE_OFF
}
