package com.xurify.music.ui.player

internal enum class TrackSource { GoogleDrive, Local, Downloaded }
internal enum class PlaybackPhase { Paused, Playing, Buffering, Failed }
internal enum class RepeatMode { Off, All, One }
internal enum class DownloadState { Available, Pending, Complete, Unavailable }

internal data class TrackSummary(
    val key: String,
    val title: String,
    val artist: String,
    val source: TrackSource,
)

internal data class PlaybackPosition(
    val elapsedSeconds: Long = 0,
    val durationSeconds: Long? = null,
) {
    val canSeek: Boolean get() = durationSeconds != null && durationSeconds > 0

    val displayedElapsedSeconds: Long
        get() = elapsedSeconds.coerceIn(0, durationSeconds?.takeIf { canSeek } ?: Long.MAX_VALUE)

    val fraction: Float
        get() = durationSeconds?.takeIf { canSeek }
            ?.let { (displayedElapsedSeconds.toDouble() / it).toFloat() } ?: 0f
}

internal data class PlayerState(
    val track: TrackSummary,
    val phase: PlaybackPhase = PlaybackPhase.Paused,
    val position: PlaybackPosition = PlaybackPosition(),
    val favourite: Boolean = false,
    val shuffle: Boolean = false,
    val repeat: RepeatMode = RepeatMode.Off,
    val download: DownloadState = DownloadState.Unavailable,
    val canSkipPrevious: Boolean = false,
    val canSkipNext: Boolean = false,
    val artwork: ByteArray? = null,
    val queue: List<TrackSummary> = emptyList(),
    val queueIndex: Int = 0,
    val libraryActionsEnabled: Boolean = true,
)

internal sealed interface PlayerAction {
    data object Options : PlayerAction
    data object ToggleFavourite : PlayerAction
    data object ToggleShuffle : PlayerAction
    data object CycleRepeat : PlayerAction
    data object TogglePlayback : PlayerAction
    data object Previous : PlayerAction
    data object Next : PlayerAction
    data object Download : PlayerAction
    data object Queue : PlayerAction
    data object Retry : PlayerAction
    data class Seek(val fraction: Float) : PlayerAction
}
