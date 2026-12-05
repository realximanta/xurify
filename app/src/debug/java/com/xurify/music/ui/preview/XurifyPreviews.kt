package com.xurify.music.ui.preview

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.xurify.music.ui.BottomTabs
import com.xurify.music.ui.MainDestination
import com.xurify.music.ui.home.HomeScreen
import com.xurify.music.ui.home.HomeState
import com.xurify.music.ui.player.DownloadState
import com.xurify.music.ui.player.PlaybackPhase
import com.xurify.music.ui.player.PlaybackPosition
import com.xurify.music.ui.player.PlayerScreen
import com.xurify.music.ui.player.PlayerState
import com.xurify.music.ui.player.TrackSource
import com.xurify.music.ui.player.TrackSummary
import com.xurify.music.ui.theme.XurifyColors
import com.xurify.music.ui.theme.XurifyTheme

// Text-only reference fixtures; this source set never ships in the release app.
private val ReferenceTrack = TrackSummary("preview-1", "Mayabini", "Zubeen Garg", TrackSource.GoogleDrive)
private val ReferenceHome = HomeState(
    driveConnected = true,
    recentlyPlayed = listOf(
        ReferenceTrack,
        TrackSummary("preview-2", "Mon Mur", "", TrackSource.GoogleDrive),
        TrackSummary("preview-3", "Tum Hi Ho", "", TrackSource.GoogleDrive),
    ),
)
private val ReferencePlayer = PlayerState(
    track = ReferenceTrack,
    phase = PlaybackPhase.Playing,
    position = PlaybackPosition(elapsedSeconds = 92, durationSeconds = 265),
    shuffle = true,
    download = DownloadState.Available,
    canSkipPrevious = true,
    canSkipNext = true,
)

@Preview(name = "Home · 360dp", widthDp = 360, heightDp = 752)
@Preview(name = "Home · 393dp", widthDp = 393, heightDp = 800)
@Composable
private fun ReferenceHomePreview() = HomePreview(ReferenceHome)

@Preview(name = "Home · disconnected · large font", widthDp = 360, heightDp = 640, fontScale = 1.6f)
@Composable
private fun DisconnectedHomePreview() = HomePreview(HomeState())

@Composable
private fun HomePreview(state: HomeState) {
    XurifyTheme {
        Surface(Modifier.fillMaxSize(), color = XurifyColors.Surface) {
            Column {
                HomeScreen(state, {}, {}, {}, {}, {}, Modifier.weight(1f))
                BottomTabs(MainDestination.Home, {})
            }
        }
    }
}

@Preview(name = "Now playing · 360dp", widthDp = 360, heightDp = 752)
@Preview(name = "Now playing · 393dp", widthDp = 393, heightDp = 800)
@Preview(name = "Now playing · large font", widthDp = 360, heightDp = 640, fontScale = 1.6f)
@Composable
private fun ReferencePlayerPreview() {
    XurifyTheme {
        Surface(Modifier.fillMaxSize(), color = XurifyColors.Surface) {
            PlayerScreen(ReferencePlayer, {}, {}, Modifier.fillMaxSize())
        }
    }
}

@Preview(name = "Now playing · retry", widthDp = 360, heightDp = 752)
@Composable
private fun FailedPlayerPreview() {
    XurifyTheme {
        Surface(Modifier.fillMaxSize(), color = XurifyColors.Surface) {
            PlayerScreen(
                ReferencePlayer.copy(phase = PlaybackPhase.Failed, position = PlaybackPosition()),
                {},
                {},
                Modifier.fillMaxSize(),
            )
        }
    }
}
