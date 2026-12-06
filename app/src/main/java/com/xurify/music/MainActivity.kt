package com.xurify.music

import android.app.Activity
import android.content.IntentSender
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.xurify.music.drive.DriveViewModel
import com.xurify.music.drive.DriveWork
import com.xurify.music.drive.LibrarySnapshot
import com.xurify.music.drive.libraryKey
import com.xurify.music.drive.DriveTrack
import android.net.Uri
import com.xurify.music.playback.PlaybackController
import com.xurify.music.playback.OfflineDownloads
import com.xurify.music.ui.player.DownloadState
import com.xurify.music.ui.player.TrackSource
import com.xurify.music.ui.XurifyApp
import com.xurify.music.ui.theme.XurifyTheme

class MainActivity : ComponentActivity() {
    private lateinit var playback: PlaybackController
    private val drive by viewModels<DriveViewModel> { DriveViewModel.factory(applicationContext) }
    private val pickAccount = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        drive.pickerResult(it.data.takeIf { _ -> it.resultCode == Activity.RESULT_OK })
    }
    private val authorizeDrive = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        drive.consentResult(it.data.takeIf { _ -> it.resultCode == Activity.RESULT_OK })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        playback = PlaybackController(applicationContext)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.BLACK),
        )
        setContent {
            val state by drive.state.collectAsStateWithLifecycle()
            val rawPlayer by playback.state.collectAsStateWithLifecycle()
            val storedLibrary by drive.library.collectAsStateWithLifecycle()
            val key = state.libraryKey()
            val library = storedLibrary.takeIf { key != null && it.accountKey == key } ?: LibrarySnapshot()
            val player = rawPlayer?.takeIf { value ->
                val uri = Uri.parse(value.track.key)
                uri.scheme == "xurify" && uri.pathSegments.size == 2 &&
                    (uri.authority == "local" || (key != null && uri.authority == "drive" && uri.pathSegments[0] == key))
            }?.let { value ->
                val uri = Uri.parse(value.track.key)
                if (uri.authority == "local") return@let value.copy(libraryActionsEnabled = false)
                val track = library.tracks.firstOrNull {
                    it.fileId == uri.pathSegments[1] && it.revision.orEmpty() == uri.getQueryParameter("revision").orEmpty()
                }
                val status = track?.let { OfflineDownloads.status(applicationContext, it).state }
                value.copy(favourite = track != null && track.fileId in library.favourites, libraryActionsEnabled = track != null,
                    track = value.track.copy(source = if (status == "Complete") TrackSource.Downloaded else TrackSource.GoogleDrive),
                    download = when {
                        status == "Complete" -> DownloadState.Complete
                        status == "Queued" || status == "Downloading" -> DownloadState.Pending
                        track?.bytes?.let { it > 0 } == true -> DownloadState.Available
                        else -> DownloadState.Unavailable
                    })
            }
            val playerReady by playback.ready.collectAsStateWithLifecycle()
            val consent by drive.consentRequest.collectAsStateWithLifecycle()
            LaunchedEffect(consent) {
                val request = consent ?: return@LaunchedEffect
                if (drive.consumeConsent(request)) {
                    try {
                        authorizeDrive.launch(IntentSenderRequest.Builder(request).build())
                    } catch (_: IntentSender.SendIntentException) {
                        drive.consentResult(null)
                    } catch (_: IllegalStateException) {
                        drive.consentResult(null)
                    }
                }
            }
            XurifyTheme {
                XurifyApp(drive = state, driveActions = drive, player = player, library = library,
                    onPlayerAction = playback::action, onQueueTrack = playback::selectQueue,
                    onPlayLocal = if (playerReady) playback::play else null,
                    onPlayTracks = if (playerReady && key != null && state.work in setOf(null, DriveWork.Loading, DriveWork.Syncing, DriveWork.Browsing)) {
                        { queue: List<DriveTrack>, track: DriveTrack ->
                            val current = drive.state.value
                            if (current.libraryKey() == track.accountKey && current.work in setOf(null, DriveWork.Loading, DriveWork.Syncing, DriveWork.Browsing)) playback.play(queue, track)
                        }
                    } else null,
                    onChooseAccount = {
                    drive.chooseAccount()?.let {
                        try {
                            pickAccount.launch(it)
                        } catch (_: RuntimeException) {
                            drive.pickerUnavailable()
                        }
                    }
                })
            }
        }
    }

    override fun onDestroy() {
        playback.close()
        super.onDestroy()
    }
}
