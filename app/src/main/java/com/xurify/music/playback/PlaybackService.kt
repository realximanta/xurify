package com.xurify.music.playback

import android.app.PendingIntent
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.Process
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.xurify.music.MainActivity
import com.xurify.music.drive.DriveApi
import com.xurify.music.drive.DriveLibraryDb
import com.xurify.music.drive.GoogleDriveAuthorization
import java.io.File

internal const val STREAM_CACHE_BYTES = 128L * 1024 * 1024

@UnstableApi
class PlaybackService : MediaSessionService() {
    private lateinit var player: ExoPlayer
    private lateinit var cache: SimpleCache
    private var session: MediaSession? = null
    private val handler = Handler(Looper.getMainLooper())
    private val save = object : Runnable {
        override fun run() {
            savePosition()
            handler.postDelayed(this, 5_000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        cache = SimpleCache(File(cacheDir, "drive-stream-v1"),
            LeastRecentlyUsedCacheEvictor(STREAM_CACHE_BYTES), StandaloneDatabaseProvider(this))
        val access = DrivePlaybackAccess(DriveLibraryDb.open(this).drive(), GoogleDriveAuthorization(this), DriveApi())
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(driveSource(access, cache)))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { if (!isPlaying) savePosition() }
            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                val id = oldPosition.mediaItem?.mediaId ?: return
                storePosition(id, if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) 0 else oldPosition.positionMs)
            }
        })
        val activity = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaSession.Builder(this, player).setSessionActivity(activity)
            .setCallback(object : MediaSession.Callback {
                override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
                    if (controller.uid == Process.myUid()) return super.onConnect(session, controller)
                    if (!controller.isTrusted) return MediaSession.ConnectionResult.reject()
                    // System controls can operate the existing queue, but cannot supply media URLs.
                    val commands = MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS.buildUpon()
                        .remove(Player.COMMAND_CHANGE_MEDIA_ITEMS).remove(Player.COMMAND_SET_MEDIA_ITEM).build()
                    return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                        .setAvailablePlayerCommands(commands).build()
                }
            }).build()
        PlaybackBoundary.onBlock = {
            access.clear()
            savePosition()
            player.stop()
            player.clearMediaItems()
        }
        handler.post(save)
    }

    private fun storePosition(id: String, position: Long) {
        getSharedPreferences("playback-resume", MODE_PRIVATE).edit()
            .putLong(playbackKey(id, "", null), position.coerceAtLeast(0)).apply()
    }

    private fun savePosition() {
        val item = player.currentMediaItem ?: return
        storePosition(item.mediaId, if (player.playbackState == Player.STATE_ENDED) 0 else player.currentPosition)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onDestroy() {
        PlaybackBoundary.onBlock = null
        handler.removeCallbacks(save)
        savePosition()
        session?.release()
        player.release()
        cache.release()
        super.onDestroy()
    }
}
