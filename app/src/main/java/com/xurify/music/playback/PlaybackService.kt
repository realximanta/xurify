package com.xurify.music.playback

import android.app.PendingIntent
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

internal const val STREAM_CACHE_BYTES = 128L * 1024 * 1024

@UnstableApi
class PlaybackService : MediaSessionService() {
    private lateinit var player: ExoPlayer
    private lateinit var cache: SimpleCache
    private var session: MediaSession? = null
    private val libraryScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var recordedMediaId: String? = null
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
        val db = DriveLibraryDb.open(this)
        val library = db.library()
        val access = DrivePlaybackAccess(db.drive(), GoogleDriveAuthorization(this), DriveApi())
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(driveSource(access, cache))
                .setLoadErrorHandlingPolicy(object : DefaultLoadErrorHandlingPolicy(3) {
                    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
                        val error = loadErrorInfo.exception
                        if (error is PlaybackAuthorizationException || error is PlaybackAccessException ||
                            (error is PlaybackHttpException && !error.retryable)) return C.TIME_UNSET
                        if (loadErrorInfo.errorCount > 3) return C.TIME_UNSET
                        return (error as? PlaybackHttpException)?.retryAfterMs ?: super.getRetryDelayMsFor(loadErrorInfo)
                    }
                }))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { if (!isPlaying) savePosition() }

            override fun onEvents(player: Player, events: Player.Events) {
                if (PlaybackBoundary.blocked) return
                val id = player.currentMediaItem?.mediaId ?: run { recordedMediaId = null; return }
                if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) recordedMediaId = null
                val record = player.isPlaying && recordedMediaId != id
                val metadataChanged = events.contains(Player.EVENT_MEDIA_METADATA_CHANGED) || record
                if (!record && !metadataChanged) return
                val uri = Uri.parse(id)
                if (uri.scheme != "xurify" || uri.authority != "drive" || uri.pathSegments.size != 2) return
                val (key, file) = uri.pathSegments
                val revision = uri.getQueryParameter("revision").orEmpty()
                val metadata = player.mediaMetadata
                val artist = metadata.artist?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.take(512)
                val album = metadata.albumTitle?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.take(512)
                val generation = PlaybackBoundary.generation
                val time = System.currentTimeMillis()
                if (record) recordedMediaId = id
                libraryScope.launch {
                    if (PlaybackBoundary.blocked || generation != PlaybackBoundary.generation) return@launch
                    try {
                        if (record) library.played(key, file, revision, time)
                        if (metadataChanged) library.metadata(key, file, revision, artist, album)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // Local history failure must not interrupt audio; never log private metadata.
                    }
                }
            }
            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                val id = oldPosition.mediaItem?.mediaId ?: return
                storePosition(id, if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) 0 else oldPosition.positionMs)
            }
        })
        val activity = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaSession.Builder(this, player).setSessionActivity(activity)
            .setCallback(object : MediaSession.Callback {
                override fun onAddMediaItems(session: MediaSession, controller: MediaSession.ControllerInfo,
                    mediaItems: List<MediaItem>): ListenableFuture<List<MediaItem>> {
                    if (controller.uid != Process.myUid() || PlaybackBoundary.blocked)
                        return Futures.immediateFuture(emptyList())
                    // MediaController can send items without LocalConfiguration across the session boundary.
                    val items = mediaItems.mapNotNull { item ->
                        val uri = Uri.parse(item.mediaId)
                        if (uri.scheme != "xurify" || uri.authority != "drive" || uri.pathSegments.size != 2)
                            null
                        else item.buildUpon().setUri(uri).setCustomCacheKey(
                            playbackKey(uri.pathSegments[0], uri.pathSegments[1], uri.getQueryParameter("revision"))
                        ).build()
                    }
                    return Futures.immediateFuture(items)
                }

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
            recordedMediaId = null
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
        libraryScope.cancel()
        handler.removeCallbacks(save)
        savePosition()
        session?.release()
        player.release()
        cache.release()
        super.onDestroy()
    }
}
