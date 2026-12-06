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
import com.xurify.music.drive.DriveStatus
import com.xurify.music.playback.PlaybackController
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
            val player by playback.state.collectAsStateWithLifecycle()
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
                XurifyApp(drive = state, driveActions = drive, player = player,
                    onPlayerAction = playback::action, onQueueTrack = playback::selectQueue,
                    onDriveTrack = if (playerReady && state.work == null && state.status != DriveStatus.Reauthorize) {
                        { track -> playback.play(state.tracks, track) }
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
